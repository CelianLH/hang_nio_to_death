package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class NioDirectRouteException(override val message: String) : IOException(message)

class NioDirectRouteClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private data class PendingConfirm(
        val body: String,
        val allowedActions: Set<Int>,
        val createdAtMs: Long
    )
    private val pending = mutableMapOf<String, PendingConfirm>()

    suspend fun fetchSwitch(config: NioDirectConfig): SendRouteSwitchOutcome = withContext(Dispatchers.IO) {
        val query = commonQuery(config) + ("vehicle_id" to config.vehicleId)
        val canonical = query.entries.sortedWith(compareBy({ it.key }, { it.value }))
            .joinToString("&") { "${it.key}=${it.value}" }
        val sign = md5("GET$SWITCH_PATH?$canonical${routeSalt(config)}" + "Bearer ${config.paddedToken}")
        val url = signedUrl(SWITCH_PATH, query, null, sign)
        val root = execute(url, config, null)
        val data = decode(root, config)
        SendRouteSwitchOutcome(
            enabled = data.bool("expose_send_vehicle_button") == true,
            exposeSendVehicleButton = data.bool("expose_send_vehicle_button"),
            requestId = root.string("request_id"),
            serverTime = root.long("server_time")
        )
    }

    suspend fun plan(
        config: NioDirectConfig,
        pois: List<SendRoutePoiInput>,
        includeChargeStops: Boolean,
        vehicleLat: Double?,
        vehicleLon: Double?
    ): PlanRouteOutcome = withContext(Dispatchers.IO) {
        if (!includeChargeStops) {
            throw NioDirectRouteException("直连模式暂不支持关闭沿途补能站，请保持开启或使用远程后端")
        }
        if (pois.isEmpty()) throw NioDirectRouteException("请先选择目的地")
        val hasOrigin = pois.size >= 2 && pois.first().stationType == "orig"
        val points = buildJsonArray {
            if (!hasOrigin) {
                val lat = vehicleLat ?: throw NioDirectRouteException("车辆位置不可用，无法规划路线")
                val lon = vehicleLon ?: throw NioDirectRouteException("车辆位置不可用，无法规划路线")
                add(buildJsonObject {
                    put("location", "$lon,$lat")
                    put("poi_name", "当前位置")
                    put("poi_address", "当前位置")
                })
            }
            pois.forEach { poi ->
                add(buildJsonObject {
                    put("location", "${poi.longitude},${poi.latitude}")
                    put("poi_name", poi.name)
                    put("poi_address", poi.address ?: poi.name)
                    poi.resourceId?.let { put("resource_id", it) }
                    poi.stationType?.let { put("sub_type", it) }
                    if (poi.cloneLatitude != null && poi.cloneLongitude != null) put("swap_use_clone", true)
                })
            }
        }
        val body = buildJsonObject {
            put("points", points)
            put("vehicle", buildJsonObject {
                put("vehicle_id", config.vehicleId)
                put("model_type", config.modelType ?: "ET5T")
                put("restriction_switch", false)
            })
            put("filter", buildJsonObject {})
        }.toString()
        val root = postJson(config, PLAN_PATH, body)
        val data = decode(root, config)
        val plans = data.arr("plans").orEmpty().mapNotNull { element ->
            val plan = element as? JsonObject ?: return@mapNotNull null
            val summary = plan.obj("summary")
            val steps = plan.arr("card_steps").orEmpty().mapNotNull { s ->
                val step = s as? JsonObject ?: return@mapNotNull null
                val title = step.string("title") ?: return@mapNotNull null
                PlannedRouteStep(
                    title = title,
                    subtitle = step.string("subtitle"),
                    distanceDesc = step.string("distance_desc"),
                    isPoi = step.bool("poi") == true,
                    isPowerSwapClone = step.bool("power_swap_clone") == true,
                    remainSoc = step.int("remain_soc"),
                    resourceId = step.string("resource_id"),
                    resourceType = step.string("resource_type"),
                    riskMsg = step.string("risk_msg") ?: step.string("terminal_power_risk_msg")
                )
            }
            val routeId = plan.string("route_id")
            if (routeId.isNullOrBlank()) return@mapNotNull null
            PlannedRouteOption(
                routeId = routeId,
                tagDesc = summary?.string("tag_desc"),
                driveDistanceDesc = summary?.string("drive_distance_desc"),
                driveDurationDesc = summary?.string("plan_drive_duration_desc"),
                planDurationDesc = summary?.string("plan_duration_desc"),
                chargeDesc = summary?.string("plan_charge_desc"),
                chargeDuration = summary?.int("plan_charge_duration"),
                chargeDurationDesc = summary?.string("plan_charge_duration_desc"),
                tollChargeDesc = summary?.string("toll_charge_desc"),
                hasRisk = summary?.bool("has_risk"),
                driver = SendRouteDriverInput(
                    chargeTimes = summary?.int("plan_charge_count"),
                    routeDistance = summary?.int("drive_distance"),
                    routeDriverDuration = summary?.int("plan_driver_duration")
                ),
                poiList = pois,
                steps = steps
            )
        }
        if (plans.isEmpty()) throw NioDirectRouteException(data.string("toast_msg") ?: "未找到可用规划路线")
        PlanRouteOutcome(
            plans = plans,
            requestId = root.string("request_id"),
            serverTime = root.long("server_time"),
            toastMsg = data.string("toast_msg")
        )
    }

    suspend fun send(config: NioDirectConfig, input: SendRouteInput, vehicleLat: Double?, vehicleLon: Double?): SendRouteOutcome =
        withContext(Dispatchers.IO) {
            val routeId = input.routeId?.takeIf { it.isNotBlank() }
                ?: throw NioDirectRouteException("缺少官方 route_id，请先规划路线")
            val body = buildJsonObject {
                put("poi_list", buildJsonArray {
                    input.poiList.forEach { poi ->
                        add(buildJsonObject {
                            put("location", "${poi.longitude},${poi.latitude}")
                            put("name", poi.name)
                            put("address", poi.address ?: poi.name)
                            poi.resourceId?.let { put("resource_id", it) }
                            poi.stationType?.let { put("station_type", it) }
                            poi.nextPointDistance?.let { put("next_point_distance", it) }
                        })
                    }
                })
                put("vehicle", buildJsonObject {
                    put("vehicle_id", config.vehicleId)
                    if (vehicleLat != null && vehicleLon != null) put("location", "$vehicleLon,$vehicleLat")
                })
                input.driver?.let { driver ->
                    put("driver", buildJsonObject {
                        driver.routeDriverDuration?.let { put("route_driver_duration", it) }
                        driver.chargeTimes?.let { put("charge_times", it) }
                        driver.routeDistance?.let { put("route_distance", it) }
                    })
                }
                put("route_id", routeId)
            }.toString()
            val root = postJson(config, SEND_PATH, body)
            val data = decode(root, config)
            val popup = data.obj("popup_message")?.let { p ->
                SendRoutePopup(
                    content = p.string("content"),
                    leftBtnText = p.string("left_btn_text"),
                    leftBtnAction = p.int("left_btn_action"),
                    rightBtnText = p.string("right_btn_text"),
                    rightBtnAction = p.int("right_btn_action")
                )
            }
            val token = if (popup != null) {
                val allowed = setOfNotNull(popup.leftBtnAction, popup.rightBtnAction)
                val value = UUID.randomUUID().toString()
                synchronized(pending) {
                    pending[value] = PendingConfirm(body, allowed, System.currentTimeMillis())
                    if (pending.size > 16) {
                        pending.entries.sortedBy { it.value.createdAtMs }.take(pending.size - 16)
                            .forEach { pending.remove(it.key) }
                    }
                }
                value
            } else null
            SendRouteOutcome(
                status = root.string("result_code").orEmpty(),
                resultCode = root.string("result_code").orEmpty(),
                requestId = root.string("request_id"),
                serverTime = root.long("server_time"),
                toastMsg = data.string("toast_msg"),
                popupMessage = popup,
                confirmationToken = token,
                confirmationExpiresInSeconds = if (popup != null) 300 else null
            )
        }

    suspend fun confirm(config: NioDirectConfig, token: String, btnAction: Int): SendRouteOutcome =
        withContext(Dispatchers.IO) {
            val pendingValue = synchronized(pending) { pending.remove(token) }
                ?: throw NioDirectRouteException("确认已过期或已使用，请重新发送路线")
            if (System.currentTimeMillis() - pendingValue.createdAtMs > 300_000L) {
                throw NioDirectRouteException("确认已过期，请重新发送路线")
            }
            if (btnAction !in pendingValue.allowedActions) {
                throw NioDirectRouteException("该确认按钮不属于当前路线弹窗")
            }
            val bodyObject = json.parseToJsonElement(pendingValue.body) as JsonObject
            val confirmBody = JsonObject(bodyObject + ("btn_action" to JsonPrimitive(btnAction))).toString()
            val root = postJson(config, SEND_PATH, confirmBody)
            val data = decode(root, config)
            SendRouteOutcome(
                status = root.string("result_code").orEmpty(),
                resultCode = root.string("result_code").orEmpty(),
                requestId = root.string("request_id"),
                serverTime = root.long("server_time"),
                toastMsg = data.string("toast_msg")
            )
        }

    private fun postJson(config: NioDirectConfig, path: String, body: String): JsonObject {
        val query = commonQuery(config)
        val canonical = (query.map { "${encode(it.key)}=${encode(it.value)}" } + "jsonBody=$body").sorted().joinToString("&")
        val sign = md5("POST$path?$canonical${routeSalt(config)}" + "Bearer ${config.paddedToken}")
        val url = signedUrl(path, query, body, sign)
        return execute(url, config, body)
    }

    private fun signedUrl(path: String, query: Map<String, String>, body: String?, sign: String): HttpUrl {
        val builder = ("https://app.nio.com$path").toHttpUrl().newBuilder()
        builder.query(null)
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        builder.addQueryParameter("sign", sign)
        return builder.build()
    }

    private fun execute(url: HttpUrl, config: NioDirectConfig, body: String?): JsonObject {
        val builder = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json,text/json,text/plain")
            .header("User-Agent", "NextevCar/${config.appVer} (iPad; iOS)")
            .header("x-request-session-id", UUID.randomUUID().toString().uppercase(Locale.US))
        if (body != null) builder.post(body.toRequestBody("application/json".toMediaType())) else builder.get()
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectRouteException("NIO 路线服务 HTTP ${response.code}")
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectRouteException("NIO 路线服务响应格式异常")
        }
    }

    private fun decode(root: JsonObject, config: NioDirectConfig): JsonObject {
        val code = root.string("result_code")
        if (code != "success" && code != "0") {
            throw NioDirectRouteException(root.string("display_msg") ?: "路线服务暂时不可用，请稍后重试")
        }
        val type = root.int("encrypt_type") ?: 0
        val data = root["data"] ?: throw NioDirectRouteException("NIO 路线响应缺少 data")
        if (type == 0) return data as? JsonObject ?: JsonObject(emptyMap())
        val encrypted = (data as? JsonPrimitive)?.contentOrNull ?: throw NioDirectRouteException("NIO 路线密文缺失")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec("kc1$[41_fpqxeg70".toByteArray(Charsets.US_ASCII), "AES"),
            IvParameterSpec("g3QNdti5qCEoFVCj".toByteArray(Charsets.US_ASCII))
        )
        val plain = runCatching { cipher.doFinal(java.util.Base64.getDecoder().decode(encrypted)) }
            .getOrElse { throw NioDirectRouteException("NIO 路线数据解密失败") }
        return json.parseToJsonElement(String(plain, Charsets.UTF_8)) as? JsonObject
            ?: throw NioDirectRouteException("NIO 路线数据格式异常")
    }

    private fun commonQuery(config: NioDirectConfig): LinkedHashMap<String, String> = linkedMapOf(
        "app_id" to config.appId,
        "region" to "cn",
        "lang" to "zh-CN",
        "app_ver" to config.appVer,
        "timestamp" to (System.currentTimeMillis() / 1000).toString(),
        "device_id" to config.deviceId
    )

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun routeSalt(config: NioDirectConfig): String =
        if (config.appId == "10002") SALT else config.appSecret

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
        private const val SWITCH_PATH = "/app/api/pe/v1/route/send-vehicle/switch"
        private const val PLAN_PATH = "/app/api/pe/v6/power/energymap-multi"
        private const val SEND_PATH = "/app/api/pe/v1/route/send-vehicle"
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
