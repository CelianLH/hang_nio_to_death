package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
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

data class NioAssets(
    val credit: Int? = null,
    val coupon: Int? = null,
    val nioValue: Int? = null,
    val chargingSubsidy: Double? = null
)

class NioDirectAssetsException(override val message: String) : IOException(message)

private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"

class NioDirectAssetsClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetch(config: NioDirectConfig): NioAssets = withContext(Dispatchers.IO) {
        val query = linkedMapOf(
            "codes" to "my_credit,my_coupon,my_rights,my_orders,nio_value,my_bill,my_activity,my_wallet,my_publish,content_interaction,charging_subsidy",
            "app_id" to "10002",
            "device_id" to config.deviceId,
            "app_ver" to config.appVer,
            "region" to "cn",
            "lang" to "zh-CN",
            "timestamp" to (System.currentTimeMillis() / 1000).toString()
        )
        val canonical = query.entries.sortedWith(compareBy({ it.key }, { it.value }))
            .joinToString("&") { "${it.key}=${it.value}" }
        val material = "GET/n/c/lifestyle/my-assets-rights?$canonical$SALT" + "Bearer ${config.paddedToken}"
        val sign = java.security.MessageDigest.getInstance("MD5")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val url = ("https://app.nio.com/n/c/lifestyle/my-assets-rights").toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json")
            .header("User-Agent", "NIO/${config.appVer} (Android)")
            .get().build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectAssetsException("NIO 资产接口 HTTP ${response.code}")
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectAssetsException("NIO 资产响应格式异常")
            val code = (root["result_code"] as? JsonPrimitive)?.contentOrNull
            if (code != "success" && code != "0") {
                throw NioDirectAssetsException((root["message"] as? JsonPrimitive)?.contentOrNull ?: "NIO 资产请求被拒绝")
            }
            val data = root["data"] as? JsonArray ?: throw NioDirectAssetsException("NIO 资产数据缺失")
            var credit: Int? = null
            var coupon: Int? = null
            var nioValue: Int? = null
            var subsidy: Double? = null
            data.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                val c = (item["code"] as? JsonPrimitive)?.contentOrNull
                val value = item["value"] as? JsonPrimitive
                when (c) {
                    "my_credit" -> credit = value?.contentOrNull?.toDoubleOrNull()?.toInt()
                    "my_coupon" -> coupon = value?.contentOrNull?.toDoubleOrNull()?.toInt()
                    "nio_value" -> nioValue = value?.contentOrNull?.toDoubleOrNull()?.toInt()
                    "charging_subsidy" -> subsidy = value?.contentOrNull?.toDoubleOrNull()
                }
            }
            NioAssets(credit, coupon, nioValue, subsidy)
        }
    }
}
