package com.shuto.happyvalley.niopowerswapassist.core.network

import android.os.Build
import com.shuto.happyvalley.niopowerswapassist.BuildConfig
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Registers the same NIO MQTT client identity the official app uses before
 * account login. The returned client_id is a non-secret install identifier and
 * is persisted locally; no root or access to the official app is required.
 */
class NioPushClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun registerClient(deviceId: String): String = withContext(Dispatchers.IO) {
        val device = deviceId.trim().filter { it.isLetterOrDigit() }
        require(device.length == 32) { "Device ID 必须为 32 位" }
        val timestamp = System.currentTimeMillis() / 1000
        val query = linkedMapOf(
            "app_id" to "10001",
            "region" to "cn",
            "lang" to "zh-CN",
            "app_ver" to APP_VER,
            "timestamp" to timestamp.toString(),
            "device_id" to device
        )
        val form = linkedMapOf(
            "app_version" to APP_VER,
            "brand" to Build.BRAND.lowercase(),
            "model" to Build.MODEL,
            "manufacturer" to Build.MANUFACTURER.lowercase(),
            "device_id" to device,
            "os" to "android",
            "os_version" to Build.VERSION.RELEASE,
            "device_type" to "android",
            "nonce" to (1..32).map { ('A'..'Z').random() }.joinToString("")
        )
        val canonical = (
            query.map { "${encode(it.key)}=${encode(it.value)}" } +
                form.map { "${it.key}=${it.value}" }
            ).sorted().joinToString("&")
        val sign = md5("POST$PATH?$canonical${BuildConfig.NIO_APP_SECRET}")
        val url = ("$ORIGIN$PATH").toHttpUrlBuilder()
            .apply {
                query.forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("sign", sign)
            }.build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json,text/json,text/plain")
            .header("User-Agent", "NioApp/$APP_VER ${System.getProperty("http.agent") ?: "Android"}")
            .post(FormBody.Builder().apply {
                form.forEach { (k, v) -> add(k, v) }
            }.build())
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw NioLoginException("NIO 推送身份注册 HTTP ${response.code}")
            }
            val root = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
                ?: throw NioLoginException("NIO 推送身份响应格式异常")
            if (root.string("result_code") != "success") {
                throw NioLoginException(root.string("message") ?: "NIO 推送身份注册失败")
            }
            root.obj("data")?.string("client_id")?.takeIf { it.isNotBlank() }
                ?: throw NioLoginException("NIO 推送身份缺少 client_id")
        }
    }

    private fun kotlinx.serialization.json.JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun kotlinx.serialization.json.JsonObject.obj(key: String): kotlinx.serialization.json.JsonObject? =
        this[key] as? kotlinx.serialization.json.JsonObject

    private fun String.toHttpUrlBuilder() =
        ("$ORIGIN$PATH").toHttpUrl().newBuilder()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val ORIGIN = "https://app.nio.com"
        private const val PATH = "/api/1/message/register_client"
        private const val APP_VER = "6.11.1"
    }
}
