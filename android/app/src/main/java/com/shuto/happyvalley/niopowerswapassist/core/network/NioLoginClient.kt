package com.shuto.happyvalley.niopowerswapassist.core.network

import android.os.Build
import android.util.Base64
import com.shuto.happyvalley.niopowerswapassist.BuildConfig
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
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

open class NioLoginException(override val message: String) : IOException(message)

enum class NioCaptchaAction { SEND_SMS, LOGIN }

data class NioCaptchaProof(
    val captchaId: String,
    val captchaType: String = "netease",
    val ticket: String
)

class NioCaptchaRequiredException(
    val action: NioCaptchaAction,
    val captchaId: String,
    val captchaType: String,
    message: String = "需要完成人机验证"
) : NioLoginException(message)

internal object NioLoginSigner {
    fun sign(
        path: String,
        query: Map<String, String>,
        form: Map<String, String>,
        salt: String = LOGIN_SALT
    ): String {
        val canonical = (query.map { "${encode(it.key)}=${encode(it.value)}" } +
            form.map { "${it.key}=${it.value}" }).sorted().joinToString("&")
        return md5("POST$path?$canonical$salt")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private const val LOGIN_SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
}

data class NioLoginChallenge(val challengeId: String, val expiresInSeconds: Int = 600)
data class NioLoginSuccess(
    val token: String,
    val vehicleId: String,
    val displayName: String,
    val modelType: String?,
    val imageUrl: String?,
    val appId: String
)

/**
 * 内嵌 NIO 账号短信登录。协议来自 iOS 后端 `nio_login.rs`：
 * AES-256-CBC 加密手机号，登录请求的 query + form 一起参与 MD5 签名，
 * Set-Cookie 的 tgw_l7_route 必须带回验证码登录请求。
 */
class NioLoginClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
) {
    private data class LoginProvider(
        val appId: String,
        val smsPath: String,
        val loginPath: String,
        val encryptedMobile: Boolean,
        val salt: String
    )

    private data class Pending(
        val challengeId: String,
        val mobile: String,
        val cookie: String,
        val sessionId: String,
        val appId: String,
        val loginPath: String,
        val encryptedMobile: Boolean,
        val salt: String,
        val loginClientId: String = "",
        val createdAtMs: Long
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var pending: Pending? = null

    suspend fun sendSms(
        deviceId: String,
        mobile: String,
        loginClientId: String = "",
        captcha: NioCaptchaProof? = null
    ): NioLoginChallenge = withContext(Dispatchers.IO) {
        val device = normalizeDevice(deviceId)
        val phone = mobile.trim()
        if (!Regex("^1[3-9]\\d{9}$").matches(phone)) throw NioLoginException("请输入有效的 11 位手机号")
        if (device.length != 32) throw NioLoginException("Device ID 必须为 32 位")
        val session = UUID.randomUUID().toString()
        var lastError: NioLoginException? = null
        for (provider in loginProviders()) {
            try {
                val mobileValue = if (provider.encryptedMobile) encryptMobile(phone) else phone
                // The official HTTP layer injects these common account fields
                // in addition to AccountRetrofitApi's map.
                val providerForm = linkedMapOf(
                    "classifier" to "login",
                    "client_id" to loginClientId.trim().ifBlank { device },
                    "country_code" to "86",
                    "device_id" to device,
                    "mobile" to mobileValue,
                    "terminal" to androidTerminal()
                )
                if (captcha != null) {
                    providerForm["captcha_id"] = captcha.captchaId
                    providerForm["captcha_type"] = captcha.captchaType
                    providerForm["captcha_ticket"] = captcha.ticket
                }
                val response = postForm(
                    provider.smsPath,
                    device,
                    session,
                    providerForm,
                    null,
                    provider.appId,
                    provider.salt
                )
                val body = response.first
                val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
                    ?: throw NioLoginException("NIO 登录服务响应格式异常")
                val resultCode = root.string("result_code")
                if (resultCode == "require_captcha") {
                    throw captchaRequired(root, NioCaptchaAction.SEND_SMS, "7dbe434c7764491daa9aea89c26f4836")
                }
                if (resultCode != "success") {
                    throw NioLoginException(root.string("display_msg") ?: "发送验证码失败，请稍后重试")
                }
                val cookie = response.second
                if (cookie.isNullOrBlank()) throw NioLoginException("NIO 登录服务未返回路由 Cookie")
                val challenge = UUID.randomUUID().toString()
                pending = Pending(
                    challengeId = challenge,
                    mobile = phone,
                    cookie = cookie,
                    sessionId = session,
                    appId = provider.appId,
                    loginPath = provider.loginPath,
                    encryptedMobile = provider.encryptedMobile,
                    salt = provider.salt,
                    loginClientId = loginClientId.trim(),
                    createdAtMs = System.currentTimeMillis()
                )
                return@withContext NioLoginChallenge(challenge, 600)
            } catch (error: NioCaptchaRequiredException) {
                throw error
            } catch (error: NioLoginException) {
                lastError = error
                android.util.Log.w(
                    "NioLogin",
                    "provider app_id=${provider.appId} sms failed: ${error.message}"
                )
                val message = error.message.orEmpty()
                // Rate-limit / risk / captcha responses are not provider
                // compatibility errors. Retrying other app ids would only
                // multiply the upstream requests and extend the lockout.
                if (message.contains("操作频繁") ||
                    message.contains("次数过多") ||
                    message.contains("安全风险") ||
                    message.contains("captcha", ignoreCase = true)
                ) break
            }
        }
        throw lastError ?: NioLoginException("NIO 拒绝发送验证码")
    }

    private fun loginProviders(): List<LoginProvider> = listOf(
        // Official Android app 6.11 path: encrypted account API.
        LoginProvider("10001", SMS_PATH, LOGIN_PATH, encryptedMobile = true, salt = BuildConfig.NIO_APP_SECRET),
        // Keep the plaintext 10001 endpoint as a compatibility fallback.
        LoginProvider("10001", SMS_PATH_PLAIN, LOGIN_PATH_PLAIN, encryptedMobile = false, salt = BuildConfig.NIO_APP_SECRET)
    )

    suspend fun login(
        challengeId: String,
        code: String,
        deviceId: String,
        loginClientId: String = "",
        captcha: NioCaptchaProof? = null
    ): NioLoginSuccess =
        withContext(Dispatchers.IO) {
            val current = pending
            if (current == null || current.challengeId != challengeId ||
                System.currentTimeMillis() - current.createdAtMs > 600_000L
            ) {
                throw NioLoginException("验证码挑战已过期，请重新获取")
            }
            if (!Regex("^\\d{6}$").matches(code)) throw NioLoginException("请输入 6 位验证码")
            val form = linkedMapOf(
                "client_id" to current.loginClientId.trim().ifBlank {
                    loginClientId.trim().ifBlank { normalizeDevice(deviceId) }
                },
                "country_code" to "86",
                "device_id" to normalizeDevice(deviceId),
                "mobile" to if (current.encryptedMobile) encryptMobile(current.mobile) else current.mobile,
                "terminal" to androidTerminal(),
                "verification_code" to code
            )
            if (captcha != null) {
                form["captcha_id"] = captcha.captchaId
                form["captcha_type"] = captcha.captchaType
                form["captcha_ticket"] = captcha.ticket
            }
            val (body, _) = postForm(
                current.loginPath,
                normalizeDevice(deviceId),
                current.sessionId,
                form,
                current.cookie,
                current.appId,
                current.salt
            )
            val root = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
                ?: throw NioLoginException("NIO 登录服务响应格式异常")
            val resultCode = root.string("result_code")
            if (resultCode == "require_captcha") {
                throw captchaRequired(root, NioCaptchaAction.LOGIN, "0864cd7412204e18917be338385f53b8")
            }
            if (resultCode != "success") {
                throw NioLoginException(root.string("display_msg") ?: "登录失败，请稍后重试")
            }
            pending = null
            val data = root.obj("data") ?: throw NioLoginException("NIO 登录响应缺少 token")
            val token = data.string("access_token") ?: throw NioLoginException("NIO 登录响应缺少 access_token")
            if (data.string("token_type")?.equals("bearer", true) != true) {
                throw NioLoginException("NIO 登录 token 类型异常")
            }
            val car = fetchFirstCar(token, normalizeDevice(deviceId), current.appId)
            NioLoginSuccess(
                token = token,
                vehicleId = car[0],
                displayName = car[1],
                modelType = car[2].takeIf { it.isNotBlank() },
                imageUrl = car[3].takeIf { it.isNotBlank() },
                appId = car[4]
            )
        }

    private fun captchaRequired(
        root: JsonObject,
        action: NioCaptchaAction,
        fallbackId: String
    ): NioCaptchaRequiredException {
        val data = root.obj("data")
        val id = data?.string("captcha_id")?.takeIf { it.isNotBlank() } ?: fallbackId
        val type = data?.string("captcha_type")?.takeIf { it.isNotBlank() } ?: "netease"
        return NioCaptchaRequiredException(action, id, type)
    }

    private fun androidTerminal(): String =
        """{"name":"${Build.MANUFACTURER}","model":"${Build.MODEL}","deviceType":"android"}"""

    private fun loginNonce(): String = md5((0..31).random().toString())

    private fun userAgent(): String {
        val system = System.getProperty("http.agent") ?: "Android"
        return "NioApp/$APP_VER $system"
    }

    private fun postForm(
        path: String,
        deviceId: String,
        sessionId: String,
        form: Map<String, String>,
        cookie: String?,
        appId: String,
        salt: String
    ): Pair<String, String?> {
        val timestamp = System.currentTimeMillis() / 1000
        val query = linkedMapOf(
            "app_id" to appId,
            "region" to "cn",
            "lang" to "zh-CN",
            "app_ver" to APP_VER,
            "timestamp" to timestamp.toString(),
            "device_id" to deviceId,
            "nonce" to loginNonce()
        )
        val sign = NioLoginSigner.sign(path, query, form, salt)
        val url = ("$ORIGIN$path").toHttpUrl().newBuilder().apply {
            query(null)
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json,text/json,text/plain")
            .header("Accept-Language", "zh-CN")
            .header("User-Agent", userAgent())
            .header("x-request-session-id", sessionId)
            .apply { cookie?.let { header("Cookie", it) } }
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw NioLoginException("NIO 登录服务暂时不可用，请稍后重试")
            }
            val route = response.headers("Set-Cookie")
                .mapNotNull { it.substringBefore(';').takeIf { c -> c.startsWith("tgw_l7_route=") } }
                .distinct()
                .singleOrNull()
            return text to route
        }
    }

    private fun fetchFirstCar(token: String, deviceId: String, preferredAppId: String): List<String> {
        var lastError: NioLoginException? = null
        // A token issued by the login app (10002) and an older vehicle-app
        // token (10001) can require different app_id values on switch/cars.
        // Prefer the saved login app id, then the official 10001 identity.
        for (appId in listOf(preferredAppId, "10002", "10001").distinct()) {
            try {
                return fetchFirstCarOnce(token, deviceId, appId)
            } catch (error: NioCaptchaRequiredException) {
                throw error
            } catch (error: NioLoginException) {
                lastError = error
                val retryable = error.message?.contains("HTTP 403") == true ||
                    error.message?.contains("sign_failed") == true ||
                    error.message?.contains("没有可用车辆") == true
                if (!retryable) throw error
            }
        }
        throw lastError ?: NioLoginException("读取车辆列表失败")
    }

    private fun fetchFirstCarOnce(
        token: String,
        deviceId: String,
        appId: String
    ): List<String> {
        val timestamp = System.currentTimeMillis() / 1000
        val query = linkedMapOf(
            "app_id" to appId,
            "app_ver" to APP_VER,
            "region" to "cn",
            "lang" to "zh-CN",
            "device_id" to deviceId,
            "timestamp" to timestamp.toString()
        )
        val canonical = query.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }
        val salt = if (appId == "10001") BuildConfig.NIO_APP_SECRET else SALT
        val sign = md5("GET/app/api/icar/v2/switch/cars?$canonical$salt" + "Bearer $token")
        val url = ("$ORIGIN/app/api/icar/v2/switch/cars").toHttpUrl().newBuilder().apply {
            query(null)
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json,text/json,text/plain")
            .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            .header("widget_family", "accessoryCircular")
            .header("widget_identifier", "widget.small.watch.nio.guardian")
            .header("User-Agent", "NextevCar/$APP_VER (iPad; iOS)")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw NioLoginException("读取车辆列表失败，请稍后重试")
            }
            val root = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
                ?: throw NioLoginException("车辆列表格式异常：${text.take(120)}")
            if (root.string("result_code") != "success") {
                throw NioLoginException(root.string("display_msg") ?: "读取车辆列表失败，请稍后重试")
            }
            val car = root.findFirstCar() ?: throw NioLoginException("账号下没有可用车辆")
            return listOf(car[0], car[1], car[2], car[3], appId)
        }
    }

    private fun JsonObject.findFirstCar(): List<String>? {
        fun walk(node: kotlinx.serialization.json.JsonElement?): List<String>? {
            when (node) {
                is JsonObject -> {
                    val profile = node.obj("vehicle_profile")
                    val id = profile?.string("vehicle_id") ?: node.string("vehicle_id")
                    if (!id.isNullOrBlank()) {
                        val name = node.string("display_name") ?: node.string("auth_display_name")
                            ?: profile?.string("nick_name") ?: "我的蔚来"
                        return listOf(
                            id,
                            name,
                            node.string("model_type").orEmpty(),
                            node.string("image").orEmpty()
                        )
                    }
                    node.values.forEach { child -> walk(child)?.let { return it } }
                }
                is JsonArray -> node.forEach { child -> walk(child)?.let { return it } }
                else -> Unit
            }
            return null
        }
        return walk(this["data"]) ?: walk(this)
    }

    private fun normalizeDevice(raw: String): String =
        raw.trim().filter { it.isLetterOrDigit() }

    private fun encryptMobile(mobile: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(MOBILE_KEY.toByteArray(Charsets.US_ASCII), "AES"),
            IvParameterSpec(MOBILE_IV.toByteArray(Charsets.US_ASCII))
        )
        return Base64.encodeToString(cipher.doFinal(mobile.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val ORIGIN = "https://app.nio.com"
        private const val SMS_PATH = "/n/a/user/encryption/access/verification_code"
        private const val LOGIN_PATH = "/n/a/user/encryption/access/app/login"
        private const val APP_ID = "10002"
        private const val SMS_PATH_PLAIN = "/n/a/user/access/verification_code"
        private const val LOGIN_PATH_PLAIN = "/n/a/user/access/app/login"
        private const val APP_VER = "6.11.1"
        private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
        private const val LOGIN_SALT = SALT
        private const val MOBILE_KEY = "13579bdf02468ace13579bdf02468ace"
        private const val MOBILE_IV = "2468ace13579bdf0"
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
