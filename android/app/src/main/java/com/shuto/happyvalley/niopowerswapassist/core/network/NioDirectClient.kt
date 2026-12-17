package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.BuildConfig

import android.content.Context
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleBrand
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.WheelTireInfo
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class NioDirectException(override val message: String) : IOException(message)

data class NioDirectSignerParam(val key: String, val value: String)

data class NioDirectSignedRequest(
    val url: HttpUrl,
    val sign: String,
    val canonical: String,
    val body: String?
)

object NioDirectSigner {
    private data class Item(val key: String, val value: String)

    fun sign(
        base: String,
        method: String,
        path: String,
        params: List<NioDirectSignerParam>,
        form: Map<String, String>,
        config: NioDirectConfig,
        timestamp: Long = System.currentTimeMillis() / 1000,
        nioKeyCommon: Boolean = true
    ): NioDirectSignedRequest {
        val all = buildList {
            addAll(params)
            if (nioKeyCommon) {
                add(NioDirectSignerParam("lang", "zh-cn"))
                add(NioDirectSignerParam("app_channel", "samsung"))
                add(NioDirectSignerParam("app_id", config.appId))
                add(NioDirectSignerParam("region", "cn"))
                add(NioDirectSignerParam("language", "zh-CN"))
                add(NioDirectSignerParam("app_ver", config.appVer))
                if (config.deviceId.isNotBlank()) add(NioDirectSignerParam("device_id", config.deviceId))
            }
            if (none { it.key == "timestamp" }) add(NioDirectSignerParam("timestamp", timestamp.toString()))
        }
        val signItems = buildList {
            all.filter { it.value.isNotBlank() }.forEach { add(Item(it.key, it.value)) }
            form.forEach { (k, v) -> add(Item(k, v)) }
        }.sortedBy { "${it.key}=${it.value}" }
        val canonicalQuery = signItems.joinToString("&") { "${it.key}=${it.value}" }
        val canonical = buildString {
            append(method.uppercase(Locale.US))
            append(path)
            if (canonicalQuery.isNotEmpty()) append('?').append(canonicalQuery)
            append(config.appSecret)
            append("Bearer ").append(config.paddedToken)
        }
        val sign = when (config.hashType.lowercase(Locale.US)) {
            "sha256" -> sha256(canonical)
            else -> md5(canonical)
        }
        val urlBuilder = (base.trimEnd('/') + path).toHttpUrl().newBuilder()
        urlBuilder.query(null)
        all.filter { it.value.isNotBlank() }.sortedBy { it.key }.forEach {
            urlBuilder.addQueryParameter(it.key, it.value)
        }
        urlBuilder.addQueryParameter("sign", sign)
        val body = if (form.isEmpty()) null else form.entries.joinToString("&") {
            "${encode(it.key)}=${encode(it.value)}"
        }
        return NioDirectSignedRequest(urlBuilder.build(), sign, canonical, body)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun md5(s: String): String = hash("MD5", s)
    private fun sha256(s: String): String = hash("SHA-256", s)
    private fun hash(algorithm: String, s: String): String =
        MessageDigest.getInstance(algorithm).digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

data class NioSunSynthesis(
    val sunriseMillis: Long,
    val sunsetMillis: Long,
    val serverTimeMillis: Long,
    val rain: Int,
    val cloudy: Int,
    val yin: Int,
)

class NioDirectClient(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient by lazy { buildClient() }
    private val imageClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchImage(config: NioDirectConfig): ByteArray? = withContext(Dispatchers.IO) {
        val url = config.imageUrl?.trim().orEmpty()
        if (url.isEmpty()) return@withContext null
        val request = Request.Builder().url(url).get().build()
        runCatching {
            imageClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val type = response.header("Content-Type").orEmpty()
                if (!type.startsWith("image/")) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) null else bytes
            }
        }.getOrNull()
    }

    suspend fun fetchStatus(config: NioDirectConfig): VehicleDashboardUi = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        for (appId in listOf(config.appId, "10001", "10002").distinct()) {
            // The 10002 login app and 10001 vehicle app use different salts.
            val appConfig = config.copy(
                appId = appId,
                appSecret = if (appId == "10002") NIO_LOGIN_SALT else config.appSecret
            )
            for (legacy in listOf(false, true)) {
                try {
                    return@withContext if (legacy) {
                        fetchStatusLegacy(appConfig)
                    } else {
                        fetchStatusOnce(appConfig)
                    }
                } catch (error: NioDirectException) {
                    errors += "app_id=$appId${if (legacy) "(NioKey)" else ""}：${error.message}"
                    val retryable = error.message?.contains("HTTP 403") == true ||
                        error.message?.contains("sign_failed") == true ||
                        error.message?.contains("app_id not login") == true
                    if (!retryable) throw error
                }
            }
        }
        throw NioDirectException(errors.joinToString("；") .ifBlank { "NIO 云端返回失败" })
    }

    private suspend fun fetchStatusOnce(config: NioDirectConfig): VehicleDashboardUi = withContext(Dispatchers.IO) {
        // Exact NIO vehicle-widget status request from the Rust backend.
        val fields = listOf(
            "offcar_mode_status", "special", "connection", "exterior",
            "position", "soc", "hvac", "ac_status", "door", "window", "light_status", "tyre", "find_me"
        )
        val params = buildList {
            fields.forEach { add(NioDirectSignerParam("field", it)) }
            add(NioDirectSignerParam("lang", "zh-CN"))
            add(NioDirectSignerParam("app_id", config.appId))
            add(NioDirectSignerParam("device_id", config.deviceId))
            add(NioDirectSignerParam("app_ver", config.appVer))
            add(NioDirectSignerParam("region", "cn"))
        }
        val signed = NioDirectSigner.sign(
            base = BASE,
            method = "GET",
            path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
            params = params,
            form = emptyMap(),
            config = config,
            nioKeyCommon = false
        )
        val body = execute(
            signed,
            config,
            "GET",
            headers = mapOf(
                "Accept" to "application/json,text/json,text/plain",
                "Accept-Language" to "zh-CN,zh-Hans;q=0.9",
                "widget_family" to "accessoryCircular",
                "widget_identifier" to "widget.small.watch.nio.guardian"
            ),
            userAgent = "VehicleWidgetExtension/${config.appVer} (com.do1.WeiLaiApp.NIOVehicleWidget; build:2672) Alamofire/5.9.1"
        )
        parseStatus(body, config)
    }

    suspend fun fetchActiveOrder(config: NioDirectConfig): ActiveServiceOrder? =
        withContext(Dispatchers.IO) {
            val authConfig = configForAuth(config)
            val params = buildList {
                add(NioDirectSignerParam("field", "power_swap_order"))
                add(NioDirectSignerParam("lang", "zh-CN"))
                add(NioDirectSignerParam("app_id", authConfig.appId))
                add(NioDirectSignerParam("device_id", authConfig.deviceId))
                add(NioDirectSignerParam("app_ver", authConfig.appVer))
                add(NioDirectSignerParam("region", "cn"))
            }
            val signed = NioDirectSigner.sign(
                base = BASE,
                method = "GET",
                path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
                params = params,
                form = emptyMap(),
                config = authConfig,
                nioKeyCommon = false
            )
            val body = execute(
                signed,
                authConfig,
                "GET",
                headers = mapOf(
                    "Accept" to "application/json,text/json,text/plain",
                    "Accept-Language" to "zh-CN,zh-Hans;q=0.9",
                    "widget_family" to "accessoryCircular",
                    "widget_identifier" to "widget.small.watch.nio.guardian"
                ),
                userAgent = "VehicleWidgetExtension/${authConfig.appVer} (com.do1.WeiLaiApp.NIOVehicleWidget; build:2672) Alamofire/5.9.1"
            )
            parseActiveOrder(body)
        }

    private fun parseActiveOrder(body: String): ActiveServiceOrder? {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val data = root.obj("data") ?: root
        val node = findOrderObject(data) ?: return null
        if (node.bool("show") == false) return null
        val orderNo = node.string("order_no") ?: node.string("orderNo")
            ?: node.string("swap_order_no") ?: node.string("order_id") ?: return null
        val statusName = node.string("order_status_name") ?: node.string("status_name")
            ?: node.string("order_status_desc")
        val station = node.obj("station") ?: node.obj("swap_station")
        val created = node.string("created_at") ?: node.string("create_time") ?: node.string("order_time") ?: ""
        val now = java.time.Instant.now().toString()
        return ActiveServiceOrder(
            orderNo = orderNo,
            orderType = "swap",
            orderStatus = node.string("order_status") ?: node.string("status"),
            orderStatusName = statusName ?: "换电订单进行中",
            stationKey = station?.string("station_id") ?: node.string("station_id"),
            stationName = station?.string("station_name") ?: node.string("station_name"),
            targetBatteryCapLevel = node.int("target_battery_cap_level"),
            orderCreatedAt = created,
            firstSeenAt = now,
            lastSeenAt = now
        )
    }

    private fun findOrderObject(node: kotlinx.serialization.json.JsonElement?): JsonObject? {
        when (node) {
            is JsonObject -> {
                if (node.string("order_no") != null || node.string("orderNo") != null ||
                    node.string("swap_order_no") != null || node.string("order_id") != null
                ) return node
                node.values.forEach { child -> findOrderObject(child)?.let { return it } }
            }
            is kotlinx.serialization.json.JsonArray -> node.forEach { child ->
                findOrderObject(child)?.let { return it }
            }
            else -> Unit
        }
        return null
    }

    private suspend fun fetchStatusLegacy(config: NioDirectConfig): VehicleDashboardUi =
        withContext(Dispatchers.IO) {
            val fields = listOf(
                "offcar_mode_status", "special", "connection", "exterior",
                "position", "soc", "hvac", "ac_status", "door", "window", "light_status", "tyre", "find_me"
            )
            val params = fields.map { NioDirectSignerParam("field", it) }
            val signed = NioDirectSigner.sign(
                base = BASE,
                method = "GET",
                path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
                params = params,
                form = emptyMap(),
                config = config
            )
            val body = execute(signed, config, "GET")
            parseStatus(body, config)
        }

    /**
     * Validates the vehicle-control PIN through the official poseidon verify
     * endpoint. This only checks the PIN and never sends a vehicle command.
     */
    suspend fun verifyControlPin(
        config: NioDirectConfig,
        pin: String
    ): Boolean = withContext(Dispatchers.IO) {
        val normalizedPin = pin.trim().filter { it.isDigit() }
        if (normalizedPin.length !in 4..8) {
            throw NioDirectException("车控 PIN 应为 4–8 位数字")
        }
        val authConfig = configForAuth(config)
        val key = fetchPinKeyWithFallback(authConfig, config)
        val encryptedPin = runCatching { NioPinCrypto.encrypt(normalizedPin, key.publicKey) }
            .getOrElse { throw NioDirectException("车控 PIN 加密失败：${it.message ?: "公钥格式异常"}") }

        suspend fun verifyWith(verifyConfig: NioDirectConfig): String {
            val params = listOf(
                NioDirectSignerParam("app_id", verifyConfig.appId),
                NioDirectSignerParam("region", "cn"),
                NioDirectSignerParam("lang", "zh-cn"),
                NioDirectSignerParam("app_channel", "samsung"),
                NioDirectSignerParam("language", "zh-CN"),
                NioDirectSignerParam("app_ver", verifyConfig.appVer),
                NioDirectSignerParam("device_id", verifyConfig.deviceId)
            )
            val signed = NioDirectSigner.sign(
                base = CMD_BASE,
                method = "POST",
                path = "/api/1/poseidon/verify_pin",
                params = params,
                form = mapOf(
                    "key_id" to key.keyId,
                    "pin_code" to encryptedPin
                ),
                config = verifyConfig,
                nioKeyCommon = false
            )
            return execute(
                signed,
                verifyConfig,
                "POST",
                headers = mapOf(
                    "Accept" to "application/json,text/json,text/plain",
                    "Accept-Language" to "zh-CN,zh-Hans;q=0.9"
                )
            )
        }

        // The verify endpoint is on the app network. Depending on the login
        // provider, the account app_id may be 10001 or 10002; try the original
        // login app_id first and only fall back when the endpoint rejects the
        // identity (a wrong PIN is final and never retried).
        val candidates = listOf(config, authConfig).distinctBy { it.appId }
        var lastError: Throwable? = null
        for (verifyConfig in candidates) {
            val body = try {
                verifyWith(verifyConfig)
            } catch (err: Exception) {
                lastError = err
                continue
            }
            val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
            when (root?.string("result_code")) {
                "success", "ok", "0" -> return@withContext true
                "pin_code_not_correct", "pin_required" -> return@withContext false
                else -> {
                    val msg = root?.string("message") ?: root?.obj("data")?.string("message") ?: body.take(300)
                    lastError = NioDirectException("PIN 校验失败：${friendlyNioMessage(msg)}")
                }
            }
        }
        throw (lastError ?: NioDirectException("PIN 校验失败"))
    }

    suspend fun executeAction(
        config: NioDirectConfig,
        action: VehicleControlAction,
        expandMirrors: Boolean = false,
        temperatureCelsius: Double? = null,
        recirculation: Int? = null
    ): ActionOutcome = withContext(Dispatchers.IO) {
        val authConfig = configForAuth(config)
        val mapping = actionMapping(action, authConfig, temperatureCelsius, recirculation)
        val form = if (action.requiresPin) {
            val pin = config.controlPin.trim()
            if (pin.isEmpty()) {
                throw NioDirectException("车控 PIN 未设置，请先在设置中填写车控 PIN")
            }
            val key = fetchPinKeyWithFallback(authConfig, config)
            val encryptedPin = runCatching { NioPinCrypto.encrypt(pin, key.publicKey) }
                .getOrElse { throw NioDirectException("车控 PIN 加密失败：${it.message ?: "公钥格式异常"}") }
            mapping.form + mapOf(
                "key_id" to key.keyId,
                "pin_code_key_id" to key.keyId,
                "pin_code" to encryptedPin
            )
        } else {
            mapping.form
        }
        val commandParams = buildList {
            mapping.query.forEach { add(NioDirectSignerParam(it.first, it.second)) }
            // Matches the working NioKey/official command signing: vehicle
            // commands use the mTLS gateway and deliberately omit device_id.
            add(NioDirectSignerParam("lang", "zh-cn"))
            add(NioDirectSignerParam("app_channel", "samsung"))
            add(NioDirectSignerParam("app_id", authConfig.appId))
            add(NioDirectSignerParam("region", "cn"))
            add(NioDirectSignerParam("language", "zh-CN"))
            add(NioDirectSignerParam("app_ver", config.appVer))
        }
        val signed = NioDirectSigner.sign(
            base = CMD_BASE,
            method = "POST",
            path = "/api/1/vehicle/${config.vehicleId}/command/${mapping.command}",
            params = commandParams,
            form = form,
            config = authConfig,
            nioKeyCommon = false
        )
        val commandHeaders = mapOf(
            "X-Requested-Type" to "RemoveDeviceId",
            "Accept" to "application/json,text/json,text/plain",
            "Accept-Language" to "zh-CN,zh-Hans;q=0.9"
        ) + mapping.headers
        val body = execute(signed, authConfig, "POST", commandHeaders)
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
        val ok = root?.string("result_code") in setOf("success", "ok")
        if (!ok) {
            val msg = root?.string("message") ?: root?.obj("data")?.string("message") ?: body.take(300)
            throw NioDirectException("车控失败：${friendlyNioMessage(msg)}")
        }
        val commandData = root?.obj("data")
        val commandId = commandData?.string("command_id")
        val maxDuration = commandData?.long("max_duration")?.toInt() ?: 40
        val poll = if (commandId.isNullOrBlank()) null else pollCommand(authConfig, commandId, maxDuration)
        // The command acknowledgement can race the vehicle state. For guard
        // mode, trust the actual offcar_mode_status before reporting failure.
        val guardActual = if (action == VehicleControlAction.GUARD_ON || action == VehicleControlAction.GUARD_OFF) {
            runCatching { fetchGuardMode(authConfig) }.getOrNull()
        } else null
        val guardExpected = action == VehicleControlAction.GUARD_ON
        val guardConfirmed = guardActual == guardExpected
        if (poll?.failReason != null && !guardConfirmed) {
            throw NioDirectException("车控失败：${poll.failReason}")
        }
        val verified = poll?.status == "success" || guardConfirmed
        var mirrorStatus: String? = null
        if (expandMirrors && (action == VehicleControlAction.GUARD_ON || action == VehicleControlAction.GUARD_OFF)) {
            mirrorStatus = runCatching {
                val mirror = NioDirectSigner.sign(
                    base = CMD_BASE,
                    method = "POST",
                    path = "/api/1/vehicle/${config.vehicleId}/command/stretch_rearview_mirror",
                    params = emptyList(),
                    form = emptyMap(),
                    config = authConfig
                )
                val mirrorBody = execute(mirror, authConfig, "POST")
                if (mirrorBody.contains("\"result_code\":\"success\"")) "已展开" else "展开失败"
            }.getOrDefault("展开失败")
        }
        ActionOutcome(
            action = action.apiAction,
            status = if (verified) "success" else (poll?.status ?: "accepted"),
            verified = verified,
            mirrors = mirrorStatus
        )
    }

    private fun secureNonce(): String {
        val random = SecureRandom()
        return buildString {
            repeat(32) { append('A' + random.nextInt(26)) }
        }
    }

    private suspend fun fetchPinKeyWithFallback(
        authConfig: NioDirectConfig,
        originalConfig: NioDirectConfig
    ): PinKey = try {
        fetchPinKey(authConfig)
    } catch (first: Exception) {
        if (originalConfig.appId != authConfig.appId) {
            try {
                fetchPinKey(originalConfig)
            } catch (_: Exception) {
                throw first
            }
        } else {
            throw first
        }
    }

    private suspend fun fetchPinKey(config: NioDirectConfig): PinKey = withContext(Dispatchers.IO) {
        val nonce = secureNonce()
        val params = listOf(
            NioDirectSignerParam("app_id", config.appId),
            NioDirectSignerParam("region", "cn"),
            NioDirectSignerParam("lang", "zh-CN"),
            NioDirectSignerParam("app_ver", config.appVer),
            NioDirectSignerParam("device_id", config.deviceId),
            NioDirectSignerParam("nonce", nonce)
        )
        val signed = NioDirectSigner.sign(
            base = APP_BASE,
            method = "GET",
            path = "/acc/2/get_encryption",
            params = params,
            form = emptyMap(),
            config = config,
            nioKeyCommon = false
        )
        val body = execute(
            signed,
            config,
            "GET",
            headers = mapOf(
                "Accept" to "application/json,text/json,text/plain",
                "Accept-Language" to "zh-CN,zh-Hans;q=0.9"
            )
        )
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
        val data = root?.obj("data") ?: root
        val key = data?.string("key")?.takeIf { it.isNotBlank() }
        val keyId = data?.string("key_id")?.takeIf { it.isNotBlank() }
        if (key == null || keyId == null) {
            throw NioDirectException("获取车控 PIN 公钥失败，请稍后重试")
        }
        PinKey(keyId = keyId, publicKey = key)
    }

    private data class PinKey(val keyId: String, val publicKey: String)

    private suspend fun fetchGuardMode(config: NioDirectConfig): Boolean? = withContext(Dispatchers.IO) {
        val authConfig = configForAuth(config)
        val params = listOf(
            NioDirectSignerParam("field", "offcar_mode_status"),
            NioDirectSignerParam("lang", "zh-CN"),
            NioDirectSignerParam("app_id", authConfig.appId),
            NioDirectSignerParam("device_id", authConfig.deviceId),
            NioDirectSignerParam("app_ver", authConfig.appVer),
            NioDirectSignerParam("region", "cn")
        )
        val signed = NioDirectSigner.sign(
            base = BASE,
            method = "GET",
            path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
            params = params,
            form = emptyMap(),
            config = authConfig,
            nioKeyCommon = false
        )
        val body = execute(
            signed,
            authConfig,
            "GET",
            headers = mapOf(
                "Accept" to "application/json,text/json,text/plain",
                "Accept-Language" to "zh-CN,zh-Hans;q=0.9",
                "widget_family" to "accessoryCircular",
                "widget_identifier" to "widget.small.watch.nio.guardian"
            ),
            userAgent = "VehicleWidgetExtension/${authConfig.appVer} (com.do1.WeiLaiApp.NIOVehicleWidget; build:2672) Alamofire/5.9.1"
        )
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return@withContext null
        val data = root.obj("data")?.obj("offcar_mode_status") ?: root.obj("data")
        val mode = data?.int("defender_mode") ?: return@withContext null
        mode == 2
    }

    suspend fun fetchLocation(config: NioDirectConfig): LatLon? = withContext(Dispatchers.IO) {
        val authConfig = config.copy(
            appSecret = if (config.appId == "10002") NIO_LOGIN_SALT else config.appSecret
        )
        val params = listOf(
            NioDirectSignerParam("field", "position"),
            NioDirectSignerParam("lang", "zh-CN"),
            NioDirectSignerParam("app_id", authConfig.appId),
            NioDirectSignerParam("device_id", authConfig.deviceId),
            NioDirectSignerParam("app_ver", authConfig.appVer),
            NioDirectSignerParam("region", "cn")
        )
        val signed = NioDirectSigner.sign(
            base = BASE,
            method = "GET",
            path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
            params = params,
            form = emptyMap(),
            config = authConfig,
            nioKeyCommon = false
        )
        val body = execute(
            signed,
            authConfig,
            "GET",
            headers = mapOf("Accept" to "application/json,text/json,text/plain"),
            userAgent = "NextevCar/${authConfig.appVer} (independent Rust client)"
        )
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return@withContext null
        val data = root.obj("data") ?: return@withContext null
        val pos = data.obj("position_status") ?: data
        val lat = pos.double("latitude") ?: return@withContext null
        val lon = pos.double("longitude") ?: return@withContext null
        LatLon(lat, lon).takeIf { it.isValid }
    }

    private fun configForAuth(config: NioDirectConfig): NioDirectConfig =
        // Vehicle-control mTLS cert is issued for app 10001 and signs with the
        // vehicle AppSecret. Declaring 10001 is mandatory; the login app id must
        // never leak into the control query.
        config.copy(appId = "10001")

    private suspend fun pollCommand(
        config: NioDirectConfig,
        commandId: String,
        maxDurationSeconds: Int
    ): CommandPoll {
        // Official/NioKey waits for the command receipt instead of treating a
        // running command with a transient fail_reason as a hard failure.
        val intervalMs = 1_400L
        val attempts = (((maxDurationSeconds + 1).coerceIn(5, 60) * 1000L + intervalMs - 1) / intervalMs)
            .toInt().coerceIn(4, 45)
        repeat(attempts) { attempt ->
            val signed = NioDirectSigner.sign(
                base = CMD_BASE,
                method = "GET",
                path = "/api/1/vehicle/command/$commandId/ms",
                params = emptyList(),
                form = emptyMap(),
                config = config
            )
            val body = execute(signed, config, "GET")
            val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
            val data = root?.obj("data")
            val status = data?.string("status").orEmpty()
            val resultStatus = data?.string("result_status").orEmpty()
            val failReason = data?.string("fail_reason")?.takeIf { it.isNotBlank() }
            // Official CmdResBean: success="success"/result_status=3,
            // failure="failure"/"partial_success"/result_status=4,
            // running="running"/result_status in 0..2. A fail_reason can be
            // present while a command is still running and must not fail it early.
            if (status == "success" || (status.isBlank() && resultStatus == "3")) {
                return CommandPoll("success", null)
            }
            if (status == "failure" || status == "partial_success" ||
                (status.isBlank() && resultStatus == "4")) {
                return CommandPoll("failed", failReason)
            }
            if (attempt < attempts - 1) kotlinx.coroutines.delay(intervalMs)
        }
        return CommandPoll("running", null)
    }

    private data class CommandPoll(val status: String, val failReason: String?)

    suspend fun test(config: NioDirectConfig): String = withContext(Dispatchers.IO) {
        val ui = fetchStatus(config)
        "直连成功 · ${ui.title} · SOC ${ui.socPercent?.toInt() ?: "—"}%"
    }

    private fun execute(
        signed: NioDirectSignedRequest,
        config: NioDirectConfig,
        method: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = "NIO/${config.appVer} (Android)"
    ): String {
        val builder = Request.Builder()
            .url(signed.url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (method == "POST") {
            val body = signed.body.orEmpty()
            builder.post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw NioDirectException("NIO 服务暂时不可用，请稍后重试")
            }
            return text
        }
    }

    private fun friendlyNioMessage(raw: String): String = when {
        raw.contains("invalid access_token", ignoreCase = true) ->
            "访问 Token 无效或已过期，请在设置中更新 Token"
        raw.contains("permission_denied", ignoreCase = true) ||
            raw.contains("app_id mismatch", ignoreCase = true) ->
            "Token 权限不足或 app_id 不匹配（车控需要 10001 Token）"
        raw.contains("sign_failed", ignoreCase = true) ->
            "请求签名失败，请检查 AppSecret 与 app_id"
        raw.contains("pin_required", ignoreCase = true) ->
            "车控 PIN 未设置或不完整，请先在设置中填写车控 PIN"
        raw.contains("pin_code_not_correct", ignoreCase = true) ->
            "车控 PIN 不正确，请核对后重试"
        else -> raw
    }

    suspend fun fetchSunSynthesis(config: NioDirectConfig): NioSunSynthesis? = withContext(Dispatchers.IO) {
        val authConfig = configForAuth(config)
        val params = buildList {
            add(NioDirectSignerParam("vehicle_id", config.vehicleId))
            add(NioDirectSignerParam("app_id", authConfig.appId))
            add(NioDirectSignerParam("app_ver", config.appVer))
            add(NioDirectSignerParam("region", "cn"))
            add(NioDirectSignerParam("lang", "zh-CN"))
            add(NioDirectSignerParam("device_id", authConfig.deviceId))
        }
        val signed = NioDirectSigner.sign(
            base = BASE,
            method = "GET",
            path = "/api/2/rvs/weather/synthesis",
            params = params,
            form = emptyMap(),
            config = authConfig,
            nioKeyCommon = false
        )
        val body = execute(signed, authConfig, "GET")
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return@withContext null
        if (root.string("result_code") !in setOf("success", "ok")) return@withContext null
        val data = root.obj("data") ?: return@withContext null
        val sunrise = data.long("sun_rise_millis") ?: return@withContext null
        val sunset = data.long("sun_set_millis") ?: return@withContext null
        val serverSec = root.long("server_time") ?: (System.currentTimeMillis() / 1000)
        val serverMs = if (serverSec > 10_000_000_000L) serverSec else serverSec * 1000L
        NioSunSynthesis(
            sunriseMillis = sunrise,
            sunsetMillis = sunset,
            serverTimeMillis = serverMs,
            rain = data.int("rain") ?: 0,
            cloudy = data.int("cloudy") ?: 0,
            yin = data.int("local_yin") ?: data.int("yin") ?: 0,
        )
    }

    private fun openStatus(value: Int?): Boolean = value == 0
    private fun windowOpen(value: Int?): Boolean {
        val position = value ?: return false
        return position in 2..100
    }

    private fun parseTireWheel(tyre: JsonObject?, prefix: String): WheelTireInfo? {
        if (tyre == null) return null
        val pressure = tyre.double("${prefix}_wheel_press_bar")?.toFloat()
            ?.takeIf { it != Float.MIN_VALUE && it.isFinite() }
        val temperature = tyre.int("${prefix}_wheel_temp")?.takeIf { it != Int.MIN_VALUE }
        val pressureAlarm = tyre.int("${prefix}_wheel_press_alarm") == 1
        val temperatureAlarm = tyre.int("${prefix}_wheel_temp_alarm") == 1
        if (pressure == null && temperature == null && !pressureAlarm && !temperatureAlarm) return null
        return WheelTireInfo(pressure, temperature, pressureAlarm, temperatureAlarm)
    }

    private fun parseStatus(body: String, config: NioDirectConfig): VehicleDashboardUi {
        val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
            ?: throw NioDirectException("NIO 云端返回无法解析")
        val resultCode = root.string("result_code")
        if (resultCode != null && resultCode !in setOf("success", "ok")) {
            val raw = root.string("message") ?: "NIO 服务暂时不可用，请稍后重试"
            throw NioDirectException(friendlyNioMessage(raw))
        }
        val outer = root.obj("data") ?: root
        val data = outer.obj("status") ?: outer
        val soc = data.obj("soc_status")
        val ext = data.obj("exterior_status")
        val door = data.obj("door_status")
        val hvac = data.obj("hvac_status")
        val window = data.obj("window_status")
        val tyre = data.obj("tyre_status")
        val light = data.obj("light_status")
        val ac = data.obj("ac_status")
        val parking = data.obj("parking_mode_status")
        val offCar = data.obj("offcar_mode_status") ?: data.obj("off_car_mode_status")
        val pos = data.obj("position_status")
        val special = data.obj("special_status")
        val conn = data.obj("connection_status")
        val fota = data.obj("fota_status")
        val fotaCode = fota?.int("fota_status") ?: special?.int("fota_status")
        val sampleMs = listOfNotNull(
            soc?.long("sample_time"),
            ext?.long("sample_time"),
            door?.long("sample_time"),
            pos?.long("sample_time")
        ).maxOrNull()?.takeIf { it > 0 }
        val lat = pos?.double("latitude")
        val lon = pos?.double("longitude")
        return VehicleDashboardUi(
            vehicleId = config.vehicleId,
            title = config.displayName,
            brand = VehicleBrand.NIO,
            modelType = config.modelType,
            colorLabel = null,
            isConnected = conn?.bool("connected") ?: true,
            vehicleStateCode = ext?.int("vehicle_state"),
            mileageKm = ext?.double("mileage"),
            socPercent = soc?.double("soc"),
            remainingRangeKm = soc?.double("remaining_range"),
            remainingActualRangeKm = soc?.double("remaining_actual_range"),
            chargeStateCode = soc?.int("charge_state"),
            chargingPowerKw = soc?.double("charging_power"),
            chargingVoltage = soc?.double("charging_voltage"),
            chargingCurrent = soc?.double("charging_current"),
            chargeLimitPercent = soc?.double("max_soc"),
            lockStatusCode = door?.int("vehicle_lock_status"),
            insideTempC = hvac?.double("temperature"),
            outsideTempC = hvac?.double("outside_temperature"),
            location = if (lat != null && lon != null) LatLon(lat, lon).takeIf { it.isValid } else null,
            isSwapping = (special?.int("swapping") ?: 0) == 1,
            isRepairing = (special?.int("repairing") ?: special?.int("repaired") ?: 0) == 1,
            fotaStatusCode = fotaCode,
            fotaPreparingSampledAtMs = special?.long("preparing_sample_time")?.let { if (it > 10_000_000_000L) it else it * 1000 },
            fotaPreparingCountdownSeconds = special?.long("preparing_countdown_seconds")?.toInt(),
            isSvtActive = (special?.int("svt") ?: special?.int("vehl_svt") ?: 0) == 1,
            serverTimeEpochSec = sampleMs?.let { if (it > 10_000_000_000L) it / 1000 else it },
            imageAvailable = false,
            imageSha256 = null,
            doorFrontLeftOpen = openStatus(door?.int("door_ajar_front_left_status")),
            doorFrontRightOpen = openStatus(door?.int("door_ajar_front_right_status")),
            doorRearLeftOpen = openStatus(door?.int("door_ajar_rear_left_status")),
            doorRearRightOpen = openStatus(door?.int("door_ajar_rear_right_status")),
            windowFrontLeftOpen = windowOpen(window?.int("win_front_left_posn")),
            windowFrontRightOpen = windowOpen(window?.int("win_front_right_posn")),
            windowRearLeftOpen = windowOpen(window?.int("win_rear_left_posn")),
            windowRearRightOpen = windowOpen(window?.int("win_rear_right_posn")),
            windowFrontLeftPosition = window?.int("win_front_left_posn") ?: 0,
            windowFrontRightPosition = window?.int("win_front_right_posn") ?: 0,
            windowRearLeftPosition = window?.int("win_rear_left_posn") ?: 0,
            windowRearRightPosition = window?.int("win_rear_right_posn") ?: 0,
            windowTopPosition = window?.int("sun_roof_posn") ?: 0,
            tailgateOpen = openStatus(door?.int("tailgate_ajar_status")),
            engineHoodOpen = openStatus(door?.int("engine_hood_ajar_status")),
            isAcOn = hvac?.bool("air_conditioner_on") == true ||
                ac?.int("frnt_power_on") == 1 || hvac?.int("front_power_on") == 1,
            acTargetTempC = ac?.double("frnt_le_temp") ?: ac?.double("frnt_ri_temp"),
            acRecirculation = hvac?.int("hvac_rec_sts")?.let { if (it == 0 || it == 1) it else null },
            isAcAutoMode = ac?.int("frnt_auto_on") == 1,
            isAcMaxCoolingOn = ac?.int("max_ac_on") == 1 || hvac?.int("ccu_acmax_lamp_req") == 1,
            isAcMaxHeatingOn = ac?.int("max_heating_on") == 1 ||
                hvac?.int("ccu_heatg_max_lamp_req") == 1 || hvac?.int("ccu_heating_max_lamp_req") == 1,
            isAcDefrostOn = hvac?.int("ccu_max_defrst_sts") == 1,
            isGuardOn = (parking?.int("defender_mode") ?: offCar?.int("defender_mode")) == 2,
            isFindMeOn = data.bool("find_me_open") == true || data.int("find_me") == 1,
            isDaytimeRunningLightOn = (light?.int("day_ti_runng_li_sts") ?: 0) == 1,
            isElectricTowHookDeployed = (ext?.int("elec_tow_sts") ?: 0) == 1,
            rearMirrorStatus = window?.int("mirr_frnt_le_sts"),
            tireFrontLeft = parseTireWheel(tyre, "front_left"),
            tireFrontRight = parseTireWheel(tyre, "front_right"),
            tireRearLeft = parseTireWheel(tyre, "rear_left"),
            tireRearRight = parseTireWheel(tyre, "rear_right"),
        )
    }

    private data class CommandMapping(
        val command: String,
        val query: List<Pair<String, String>> = emptyList(),
        val form: Map<String, String> = emptyMap(),
        val headers: Map<String, String> = emptyMap()
    )

    private fun actionMapping(
        action: VehicleControlAction,
        config: NioDirectConfig,
        temperature: Double?,
        recirculation: Int?
    ): CommandMapping = when (action) {
        VehicleControlAction.LOCK -> CommandMapping(
            "lock_doors",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "false"),
            headers = mapOf("X-E2e-Signature-Enable" to "true")
        )
        VehicleControlAction.UNLOCK_DOORS -> CommandMapping(
            "unlock_all_doors",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf(
                "X-E2e-Signature-Enable" to "true",
                "X-Scene-Type" to "TestDrive"
            )
        )
        VehicleControlAction.UNLOCK_START -> CommandMapping(
            "unlock_all_doors",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf(
                "X-E2e-Signature-Enable" to "true",
                "X-Scene-Type" to "TestDrive"
            )
        )
        VehicleControlAction.AC_ON -> CommandMapping(
            "turn_on_air_conditioner",
            headers = mapOf("exclude-confirmed" to "false"),
            form = buildMap {
                put("device_id", config.deviceId)
                put("operation_confirmed", "true")
                put("temperature", (temperature ?: 24.0).toString())
                recirculation?.let { put("recirculation", it.toString()) }
            }
        )
        VehicleControlAction.AC_OFF -> CommandMapping(
            "turn_off_air_conditioner",
            headers = mapOf("cbn-ovr-ht-confirm" to "true"),
            form = mapOf("device_id" to config.deviceId)
        )
        VehicleControlAction.AC_SET_TEMP -> CommandMapping(
            "set_tgt_temp",
            form = mapOf(
                "device_id" to config.deviceId,
                "temperature" to (temperature ?: 24.0).toString()
            )
        )
        VehicleControlAction.AC_SET_AUTO_TEMP -> CommandMapping(
            "set_auto_temp",
            form = mapOf(
                "device_id" to config.deviceId,
                "temperature" to (temperature ?: 24.0).toString()
            )
        )
        VehicleControlAction.AC_MAX_COOLING -> CommandMapping(
            "max_cooling",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf("exclude-confirmed" to "false")
        )
        VehicleControlAction.AC_MAX_HEATING -> CommandMapping(
            "max_heating",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf("exclude-confirmed" to "false")
        )
        VehicleControlAction.AC_DEFROST -> CommandMapping(
            "turn_on_defrost",
            form = mapOf("operation_confirmed" to "true"),
            headers = mapOf("exclude-confirmed" to "false")
        )
        VehicleControlAction.SEAT_HEAT_OFF -> CommandMapping("turn_off_seats_heating")
        VehicleControlAction.GUARD_ON -> CommandMapping(
            "turn_on_defender_mode",
            query = listOf("operation_confirmed" to "true"),
            form = mapOf("vid" to config.vehicleId),
            headers = mapOf("X-Scene-Type" to "TestDrive")
        )
        VehicleControlAction.GUARD_OFF -> CommandMapping(
            "turn_off_defender_mode",
            form = mapOf("vid" to config.vehicleId)
        )
        VehicleControlAction.WINDOW_VENT -> CommandMapping(
            "set_win_mode",
            query = listOf("mode" to "ventilate"),
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf("X-E2e-Signature-Enable" to "true")
        )
        VehicleControlAction.WINDOW_CLOSE -> CommandMapping(
            "set_win_mode",
            query = listOf("mode" to "close"),
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf("X-E2e-Signature-Enable" to "true")
        )
        VehicleControlAction.TRUNK_OPEN -> CommandMapping(
            "open_tailgate",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf(
                "X-E2e-Signature-Enable" to "true",
                "X-Scene-Type" to "TestDrive"
            )
        )
        VehicleControlAction.TRUNK_CLOSE -> CommandMapping(
            "close_tailgate",
            form = mapOf("device_id" to config.deviceId, "operation_confirmed" to "true"),
            headers = mapOf("X-E2e-Signature-Enable" to "true")
        )
        VehicleControlAction.MIRROR_EXPAND -> CommandMapping("stretch_rearview_mirror")
        VehicleControlAction.MIRROR_FOLD -> CommandMapping("shrink_rearview_mirror")
        VehicleControlAction.FIND -> CommandMapping("findme", form = mapOf("device_id" to config.deviceId))
        VehicleControlAction.FIND_STOP -> CommandMapping("stop_findme", form = mapOf("device_id" to config.deviceId))
    }

    private fun buildClient(): OkHttpClient {
        val keyStore = KeyStore.getInstance("PKCS12")
        context.assets.open("client.p12").use { input: InputStream ->
            keyStore.load(input, BuildConfig.NIO_CLIENT_CERT_PASSWORD.toCharArray())
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, BuildConfig.NIO_CLIENT_CERT_PASSWORD.toCharArray())
        }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    companion object {
        private const val BASE = "https://icar.nio.com"
        private const val APP_BASE = "https://app.nio.com"
        private const val CMD_BASE = "https://icar.nio.com:4430"
        private const val NIO_LOGIN_SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.contentOrNull?.toLongOrNull() }
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() }
