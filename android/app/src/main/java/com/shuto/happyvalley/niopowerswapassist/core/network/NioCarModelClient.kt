package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class NioCarModelException(override val message: String) : IOException(message)

/**
 * Resolves and downloads NIO's official 3D vehicle bundle. The bundle is kept
 * in memory for the on-device converter; it is never shipped in the APK.
 */
class NioCarModelClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun download(config: NioDirectConfig): ByteArray = downloadScene(config, "3D")

    /** Official 2D vehicle plugin APK (resources contain the exact official 2D car). */
    suspend fun download2d(config: NioDirectConfig): ByteArray = downloadScene(config, "2D")

    private suspend fun downloadScene(config: NioDirectConfig, scene: String): ByteArray = withContext(Dispatchers.IO) {
        val auth = config.copy(appId = "10001")
        val candidates = listOf("0.4.0", "0.4.7", "0.4.6", "0.3.0")
        var last: Exception? = null
        for (unityVer in candidates) {
            try {
                val link = resolveLink(auth, unityVer, scene) ?: continue
                val url = link.string("url") ?: continue
                val expected = link.string("md5")
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "NioApp/6.11.1 (Android)")
                    .get()
                    .build()
                val bytes = http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw NioCarModelException("车模下载 HTTP ${response.code}")
                    response.body?.bytes() ?: throw NioCarModelException("车模下载为空")
                }
                if (!expected.isNullOrBlank()) {
                    val actual = MessageDigest.getInstance("MD5").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expected, ignoreCase = true)) {
                        throw NioCarModelException("车模 MD5 校验失败")
                    }
                }
                android.util.Log.i("NioCarModel", "scene=$scene unity_ver=$unityVer bytes=${bytes.size}")
                return@withContext bytes
            } catch (e: Exception) {
                last = e
            }
        }
        throw NioCarModelException("无法获取官方 3D 车模：${last?.message ?: "无可用版本"}")
    }

    private fun resolveLink(config: NioDirectConfig, unityVer: String, scene: String): JsonObject? {
        val params = listOf(
            NioDirectSignerParam("scene", scene),
            NioDirectSignerParam("vehicle_id", config.vehicleId),
            NioDirectSignerParam("unity_ver", unityVer),
            NioDirectSignerParam("target_app_id", "10001"),
            NioDirectSignerParam("app_id", "10001"),
            NioDirectSignerParam("region", "cn"),
            NioDirectSignerParam("lang", "zh-CN"),
            NioDirectSignerParam("app_ver", "6.11.1"),
            NioDirectSignerParam("device_id", config.deviceId)
        )
        val signed = NioDirectSigner.sign(
            base = "https://icar.nio.com",
            method = "GET",
            path = "/api/2/rvs/cdn/link",
            params = params,
            form = emptyMap(),
            config = config,
            nioKeyCommon = false
        )
        val request = Request.Builder()
            .url(signed.url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json")
            .header("User-Agent", "NioApp/6.11.1 (Android)")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) return null
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            if (root.string("result_code") != "success") return null
            return root.obj("data")
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
}
