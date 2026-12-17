package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class NioDirectProfile(
    val vehicleId: String,
    val displayName: String,
    val modelType: String?,
    val imageUrl: String?,
    val modelTypeYear: String? = null,
    val modelSeries: String? = null,
    val optionListJson: String? = null,
)

class NioDirectProfileException(override val message: String) : IOException(message)

/** Reads switch/cars for profile/model/image, mirroring backend/src/vehicle.rs. */
class NioDirectProfileClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetch(config: NioDirectConfig): NioDirectProfile =
        withContext(Dispatchers.IO) {
            val timestamp = System.currentTimeMillis() / 1000
            val query = linkedMapOf(
                "app_id" to config.appId,
                "app_ver" to config.appVer,
                "region" to "cn",
                "lang" to "zh-CN",
                "device_id" to config.deviceId,
                "timestamp" to timestamp.toString()
            )
            val canonical = query.entries.sortedWith(compareBy({ it.key }, { it.value }))
                .joinToString("&") { "${it.key}=${it.value}" }
            val salt = if (config.appId == "10002") LOGIN_SALT else config.appSecret
            val sign = md5("GET/app/api/icar/v2/switch/cars?$canonical$salt" + "Bearer ${config.token.trim()}")
            val url = "https://app.nio.com/app/api/icar/v2/switch/cars".toHttpUrl().newBuilder().apply {
                query.forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("sign", sign)
            }.build()
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer ${config.token.trim()}")
                .header("Accept", "application/json,text/json,text/plain")
                .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
                .header("User-Agent", "NioApp/${config.appVer} (Android)")
                .get().build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw NioDirectProfileException("NIO 车辆资料 HTTP ${response.code}")
                val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    ?: throw NioDirectProfileException("NIO 车辆资料格式异常")
                val code = root.string("result_code")
                if (code != null && code !in setOf("success", "0")) {
                    throw NioDirectProfileException("车辆资料暂时无法获取，请稍后重试")
                }
                val cars = collectCars(root["data"])
                val selected = cars.firstOrNull {
                    (it["vehicle_profile"] as? JsonObject)?.string("vehicle_id") == config.vehicleId ||
                        it.string("vehicle_id") == config.vehicleId
                } ?: cars.singleOrNull()
                ?: throw NioDirectProfileException("账号下没有可用车辆")
                val profile = selected["vehicle_profile"] as? JsonObject
                val modelTypeYear = selected.string("model_type_year") ?: profile?.string("model_type_year")
                val modelSeries = selected.string("model_series") ?: profile?.string("model_series")
                val optionListJson = selected.string("option_list") ?: profile?.string("option_list")
                NioDirectProfile(
                    vehicleId = config.vehicleId,
                    displayName = selected.string("display_name")
                        ?: selected.string("auth_display_name")
                        ?: profile?.string("nick_name")
                        ?: config.displayName,
                    modelType = selected.string("model_type") ?: config.modelType,
                    imageUrl = selected.string("image") ?: selected.string("resource") ?: config.imageUrl,
                    modelTypeYear = modelTypeYear,
                    modelSeries = modelSeries,
                    optionListJson = optionListJson,
                )
            }
        }

    private fun collectCars(node: kotlinx.serialization.json.JsonElement?): List<JsonObject> {
        when (node) {
            is JsonObject -> {
                (node["cars"] as? JsonArray)?.let { return it.mapNotNull { c -> c as? JsonObject } }
                node["data"]?.let { return collectCars(it) }
            }
            is JsonArray -> return node.mapNotNull { it as? JsonObject }
            else -> Unit
        }
        return emptyList()
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val LOGIN_SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
    }
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
