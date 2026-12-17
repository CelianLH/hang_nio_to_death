package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType

class NioDirectRewardsClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun coupons(config: NioDirectConfig, limit: Int, offset: Int): AvailableCouponsPage =
        withContext(Dispatchers.IO) {
            val url = ("https://gateway-front-external.nio.com/moat/10086/n/c/uds/api/coupon/list").toHttpUrl()
                .newBuilder()
                .addQueryParameter("hash_type", "sha256")
                .addQueryParameter("status", "available")
                .addQueryParameter("merge", "true")
                .addQueryParameter("biz_category", "all")
                .addQueryParameter("sort_type", "receive_new")
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("count", limit.toString())
                .addQueryParameter("app_ver", config.appVer)
                .build()
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer ${config.paddedToken}")
                .header("Accept", "application/json")
                .header("User-Agent", "NIO/${config.appVer} (Android)")
                .get().build()
            val data = readData(request)
            val coupons = data.arr("coupons").orEmpty().mapNotNull { it as? JsonObject }
            AvailableCouponsPage(
                amount = data.int("amount") ?: coupons.size,
                limit = limit,
                offset = offset,
                hasMore = data.bool("has_more") ?: false,
                pageCouponCount = coupons.size,
                totalCouponCount = data.int("amount"),
                couponGroups = emptyList(),
                coupons = coupons
            )
        }

    suspend fun checkIn(config: NioDirectConfig): CheckInOutcome = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis() / 1000
        val pairs = linkedMapOf(
            "hash_type" to "sha256",
            "lang" to "zh_cn",
            "timestamp" to timestamp.toString(),
            "app_ver" to config.appVer,
            "region" to "cn",
            "device_id" to config.deviceId,
            "app_id" to "10002"
        )
        val signing = (pairs.map { "${it.key}=${it.value}" } + "event=checkin").sorted().joinToString("&")
        val sign = sha256("POST/c/award_cn/checkin?$signing$SALT" + "Bearer ${config.paddedToken}")
        val url = ("https://app.nio.com/c/award_cn/checkin").toHttpUrl().newBuilder().apply {
            pairs.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post("event=checkin".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val data = readData(request)
        val stats = data.obj("stats") ?: JsonObject(emptyMap())
        CheckInOutcome(
            checkedIn = data.bool("checked_in") ?: false,
            checkinTime = stats.long("checkin_time") ?: 0,
            continuousDays = stats.long("continuous_days")?.toInt() ?: 0,
            credit = stats.long("credit")?.toInt() ?: 0,
            creditAmount = stats.long("credit_amount")?.toInt() ?: 0,
            serverTime = data.long("server_time") ?: 0,
            tip = data.string("tip").orEmpty()
        )
    }

    private fun readData(request: Request): JsonObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectRewardsException("NIO 权益请求 HTTP ${response.code}")
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectRewardsException("NIO 权益响应格式异常")
            val code = root.string("result_code")
            if (code != "success" && code != "0") {
                throw NioDirectRewardsException(root.string("display_msg") ?: "权益服务暂时不可用，请稍后重试")
            }
            return root.obj("data") ?: JsonObject(emptyMap())
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
    }
}

class NioDirectRewardsException(override val message: String) : java.io.IOException(message)

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
