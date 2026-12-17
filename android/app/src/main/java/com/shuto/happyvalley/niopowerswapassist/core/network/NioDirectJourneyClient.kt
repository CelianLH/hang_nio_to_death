package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

class NioDirectJourneyException(override val message: String) : IOException(message)

/** Read-only official NIO journeys; mirrors backend/src/vehicle.rs. */
class NioDirectJourneyClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun trips(config: NioDirectConfig, count: Int, queryTime: Long?): VehicleTripPage =
        withContext(Dispatchers.IO) {
            val query = linkedMapOf(
                "count" to count.coerceIn(1, 100).toString(),
                "query_order" to "-1",
                "lang" to "zh-CN",
                "app_id" to config.appId,
                "device_id" to config.deviceId,
                "app_ver" to config.appVer,
                "region" to "cn",
                "query_time" to (queryTime ?: System.currentTimeMillis() / 1000).toString()
            )
            val root = get(config, "/api/1/vehicle/${config.vehicleId}/journey_merge/timing_journeys", query)
            val data = root.obj("data") ?: throw NioDirectJourneyException("行程响应缺少 data")
            val details = data.arr("detail").orEmpty()
            val items = details.mapNotNull { element ->
                runCatching { parseTrip(element as JsonObject) }.getOrNull()
            }
            VehicleTripPage(
                items = items,
                hasMore = data.bool("has_more") ?: false,
                nextQueryTime = data.long("next_query_time"),
                serverTime = root.long("server_time")
            )
        }

    suspend fun track(config: NioDirectConfig, journeyId: String): VehicleTripTrack =
        withContext(Dispatchers.IO) {
            if (journeyId.isBlank() || journeyId.length > 128 ||
                !journeyId.matches(Regex("[A-Za-z0-9_-]+"))
            ) throw NioDirectJourneyException("行程 ID 无效")
            val query = linkedMapOf(
                "lang" to "zh-CN",
                "app_id" to config.appId,
                "device_id" to config.deviceId,
                "app_ver" to config.appVer,
                "region" to "cn"
            )
            val root = get(config, "/api/1/vehicle/${config.vehicleId}/journey_merge/$journeyId", query)
            val data = root.obj("data") ?: root
            val points = data.arr("track").orEmpty().mapNotNull { item ->
                val point = item as? JsonObject ?: return@mapNotNull null
                val lat = point.double("latitude") ?: return@mapNotNull null
                val lon = point.double("longitude") ?: return@mapNotNull null
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
                val ts = point.long("timestamp") ?: return@mapNotNull null
                VehicleTripTrackPoint(
                    latitude = lat,
                    longitude = lon,
                    sampledAt = Instant.ofEpochSecond(ts).toString(),
                    speedKph = point.double("speed"),
                    powerConsumption = point.double("power_consumption"),
                    npStatus = point.int("np_status")
                )
            }.sortedBy { it.sampledAt }
            VehicleTripTrack(journeyId, points)
        }

    private fun get(config: NioDirectConfig, path: String, query: Map<String, String>): JsonObject {
        val timestamp = System.currentTimeMillis() / 1000
        val pairs = LinkedHashMap(query).apply { put("timestamp", timestamp.toString()) }
        val canonical = pairs.entries.sortedWith(compareBy({ it.key }, { it.value }))
            .joinToString("&") { "${it.key}=${it.value}" }
        val salt = if (config.appId == "10002") LOGIN_SALT else config.appSecret
        val sign = md5("GET$path?$canonical$salt" + "Bearer ${config.token.trim()}")
        val url = ("https://icar.nio.com$path").toHttpUrl().newBuilder().apply {
            pairs.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.token.trim()}")
            .header("Accept", "application/json,text/json,text/plain")
            .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            .header("User-Agent", "VehicleWidgetExtension/${config.appVer} (com.do1.WeiLaiApp.NIOVehicleWidget; build:2672) Alamofire/5.9.1")
            .get().build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectJourneyException("NIO 行程 HTTP ${response.code}")
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectJourneyException("NIO 行程响应格式异常")
            val code = root.string("result_code")
            if (code != null && code !in setOf("success", "0")) {
                throw NioDirectJourneyException("行程服务暂时不可用，请稍后重试")
            }
            return root
        }
    }

    private fun parseTrip(car: JsonObject): VehicleTrip {
        val start = car.long("start_time") ?: 0L
        val end = car.long("end_time") ?: 0L
        return VehicleTrip(
            id = car.string("journey_id").orEmpty(),
            tripId = car.string("trip_id"),
            startedAt = Instant.ofEpochSecond(start).toString(),
            endedAt = Instant.ofEpochSecond(end).toString(),
            distanceKilometers = car.double("distance") ?: 0.0,
            durationMinutes = (car.double("journey_duration_by_minutes") ?: 0.0).toInt(),
            averageSpeedKph = car.double("avg_speed"),
            maximumSpeedKph = car.double("max_speed"),
            odometerKilometers = car.double("trip_odometer"),
            rapidAccelerationCount = car.int("rapid_acceleration"),
            rapidDecelerationCount = car.int("rapid_deceleration"),
            rapidSwerveCount = car.int("rapid_swerve"),
            isCombined = car.bool("is_comb") ?: false,
            startLocation = parseLocation(car.obj("start_location")),
            endLocation = parseLocation(car.obj("end_location"))
        )
    }

    private fun parseLocation(location: JsonObject?): VehicleTripLocation = VehicleTripLocation(
        address = location?.string("address"),
        city = location?.string("city"),
        district = location?.string("district"),
        province = location?.string("province"),
        roadName = location?.string("road_name"),
        town = location?.string("town"),
        poi = location?.string("poi"),
        latitude = location?.double("poi_latitude"),
        longitude = location?.double("poi_longitude")
    )

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val LOGIN_SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.let { it.contentOrNull?.toBooleanStrictOrNull() }
