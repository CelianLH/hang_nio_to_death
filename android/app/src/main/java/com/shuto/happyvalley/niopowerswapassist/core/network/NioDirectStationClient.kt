package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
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
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class NioDirectStationException(override val message: String) : IOException(message)

class NioDirectStationClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val manual: ManualStationClient = ManualStationClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun nearby(config: NioDirectConfig, latitude: Double, longitude: Double): NearbyStationResult =
        withContext(Dispatchers.IO) {
            val body = """{"latitude":$latitude,"longitude":$longitude,"recall_latitude":$latitude,"recall_longitude":$longitude,"zoom_level":14,"screen_ratio":1.4586666666666666,"with_recall":true,"filter":{"resource_types":"PS"},"vehicle_info":{"vehicle_id":"${config.vehicleId}","model_type":"${config.modelType ?: "ET5T"}","model_type_year":"${config.modelTypeYear}","vehicle_latitude":$latitude,"vehicle_longitude":$longitude}}"""
            val query = linkedMapOf(
                "app_id" to config.appId,
                "region" to "cn",
                "lang" to "zh_cn",
                "app_ver" to config.appVer,
                "timestamp" to (System.currentTimeMillis() / 1000).toString(),
                "device_id" to config.deviceId,
                "scene" to "resource",
                "biz_type" to "around_detail",
                "scene_info" to "auto"
            )
            val canonical = (query.map { "${encode(it.key)}=${encode(it.value)}" } + "jsonBody=$body").sorted().joinToString("&")
            val sign = md5("POST${NEARBY_PATH}?$canonical${stationSalt(config)}" + "Bearer ${config.paddedToken}")
            val url = signedUrl(NEARBY_PATH, query, sign)
            val data = executeJson(url, config, body)
            val decoded = decode(data, config)
            parseNearby(decoded, latitude, longitude, config)
        }

    suspend fun search(config: NioDirectConfig, name: String): SwapStationSearchResult =
        withContext(Dispatchers.IO) {
            val keyword = name.trim()
            if (keyword.isBlank()) throw NioDirectStationException("搜索关键字不能为空")
            val query = linkedMapOf(
                "app_id" to config.appId,
                "region" to "cn",
                "lang" to "zh-CN",
                "app_ver" to config.appVer,
                "timestamp" to (System.currentTimeMillis() / 1000).toString(),
                "device_id" to config.deviceId,
                "keywords" to keyword,
                "biz_type" to "front_page"
            )
            val canonical = query.entries.sortedWith(compareBy({ it.key }, { it.value }))
                .joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
            val sign = md5("GET${SEARCH_PATH}?$canonical${stationSalt(config)}" + "Bearer ${config.paddedToken}")
            val url = signedUrl(SEARCH_PATH, query, sign)
            val raw = executeJson(url, config, null)
            val data = decode(raw, config)
            parseSearch(data, keyword)
        }

    suspend fun live(config: NioDirectConfig, stationId: String, name: String): StationSnapshotUi =
        withContext(Dispatchers.IO) {
            val url = ("https://app.nio.com$STATION_PATH$stationId").toHttpUrl().newBuilder()
                .addQueryParameter("app_id", "10002")
                .addQueryParameter("region", "cn")
                .addQueryParameter("lang", "zh-CN")
                .addQueryParameter("app_ver", config.appVer)
                .addQueryParameter("device_id", config.deviceId)
                .addQueryParameter("vehicle_id", config.vehicleId)
                .build()
            manual.fetch(
                url = url,
                headers = mapOf("Authorization" to "Bearer ${config.paddedToken}"),
                name = name.ifBlank { stationId }
            )
        }


    suspend fun createSwapOrder(
        config: NioDirectConfig,
        stationId: String,
        latitude: Double,
        longitude: Double
    ): CreateSwapOrderOutcome = withContext(Dispatchers.IO) {
        if (!stationId.startsWith("PS-NIO-")) throw NioDirectStationException("站点 ID 格式不正确")
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            throw NioDirectStationException("站点坐标无效")
        }
        val common = linkedMapOf(
            "app_id" to config.appId,
            "region" to "cn",
            "lang" to "zh-CN",
            "app_ver" to config.appVer,
            "timestamp" to (System.currentTimeMillis() / 1000).toString(),
            "device_id" to config.deviceId
        )
        val scanForm = linkedMapOf("spot_id" to stationId, "vehicle_id" to config.vehicleId)
        val scan = postFormSigned(config, common, "/app/api/pe/v1/swap/scan", scanForm)
        val scanRequestId = scan.string("request_id")
        val createForm = linkedMapOf(
            "action" to "",
            "service_type" to "",
            "vehicleId" to config.vehicleId,
            "swapId" to stationId,
            "latitude" to latitude.toString(),
            "longitude" to longitude.toString(),
            "target_battery_cap_level" to config.targetBatteryCapLevel.toString(),
            "model_type" to (config.modelType ?: "ET5T"),
            "scene" to "swap_pop_ups",
            "model_type_year" to config.modelTypeYear
        )
        val created = postFormSigned(config, common, "/app/api/pe/v1/swap", createForm)
        val data = decode(created, config)
        val orderId = data.string("order_id") ?: throw NioDirectStationException("下单响应缺少 order_id")
        CreateSwapOrderOutcome(
            orderId = orderId,
            stationId = stationId,
            requestedBatteryCapLevel = config.targetBatteryCapLevel,
            batteryCapLevel = data.int("battery_cap_level"),
            targetBatteryCapLevel = data.int("target_battery_cap_level"),
            psResourceModel = data.string("ps_resource_model"),
            latitude = latitude,
            longitude = longitude,
            requestId = created.string("request_id"),
            scanRequestId = scanRequestId,
            serverTime = created.long("server_time")
        )
    }

    private fun postFormSigned(
        config: NioDirectConfig,
        query: Map<String, String>,
        path: String,
        form: Map<String, String>
    ): JsonObject {
        val encodedQuery = query.map { "${encode(it.key)}=${encode(it.value)}" }
        val canonical = (encodedQuery + form.filterValues { it.isNotEmpty() }
            .map { "${it.key}=${it.value}" }).sorted().joinToString("&")
        val sign = md5("POST$path?$canonical${stationSalt(config)}" + "Bearer ${config.paddedToken}")
        val url = signedUrl(path, query, sign)
        val body = form.entries.filter { it.key.isNotEmpty() }
            .joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("User-Agent", "NextevCar/${config.appVer} (iPad; iOS)")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectStationException("NIO 换电请求 HTTP ${response.code}")
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectStationException("NIO 换电响应格式异常")
            val code = root.string("result_code")
            if (code != "success" && code != "0") {
                throw NioDirectStationException(root.string("display_msg") ?: "换电服务暂时不可用，请稍后重试")
            }
            return root
        }
    }
    private fun signedUrl(path: String, query: Map<String, String>, sign: String): HttpUrl {
        val builder = ("https://app.nio.com$path").toHttpUrl().newBuilder()
        builder.query(null)
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        builder.addQueryParameter("sign", sign)
        return builder.build()
    }

    private fun executeJson(url: HttpUrl, config: NioDirectConfig, body: String?): JsonObject {
        val builder = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.paddedToken}")
            .header("Accept", "application/json,text/json,text/plain")
            .header("User-Agent", "NextevCar/${config.appVer} (iPad; iOS)")
        if (body != null) {
            builder.post(body.toRequestBody("application/json".toMediaType()))
        } else {
            builder.get()
        }
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw NioDirectStationException("NIO 地图服务 HTTP ${response.code}")
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw NioDirectStationException("NIO 地图服务响应格式异常")
        }
    }

    private fun decode(root: JsonObject, config: NioDirectConfig): JsonObject {
        val code = root.string("result_code")
        if (code != "success" && code != "0") {
            throw NioDirectStationException(root.string("display_msg") ?: "地图服务暂时不可用，请稍后重试")
        }
        val type = (root["encrypt_type"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
        val data = root["data"] ?: throw NioDirectStationException("NIO 地图服务缺少 data")
        if (type == 0) return data as? JsonObject ?: JsonObject(emptyMap())
        val encrypted = (data as? JsonPrimitive)?.contentOrNull ?: throw NioDirectStationException("NIO 地图密文缺失")
        val key = "kc1$[41_fpqxeg70".toByteArray(Charsets.US_ASCII)
        val iv = "g3QNdti5qCEoFVCj".toByteArray(Charsets.US_ASCII)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val plain = runCatching { cipher.doFinal(java.util.Base64.getDecoder().decode(encrypted)) }
            .getOrElse { throw NioDirectStationException("NIO 地图数据解密失败") }
        return json.parseToJsonElement(String(plain, Charsets.UTF_8)) as? JsonObject
            ?: throw NioDirectStationException("NIO 地图数据格式异常")
    }

    private fun parseNearby(data: JsonObject, lat: Double, lon: Double, config: NioDirectConfig): NearbyStationResult {
        val names = mutableMapOf<String, String>()
        val modules = data.obj("recall_result")?.arr("content_modules").orEmpty()
        modules.forEach { module ->
            val text = (module as? JsonObject)?.string("module_data") ?: return@forEach
            val detail = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
                ?.obj("detail") ?: return@forEach
            if (detail.string("sub_type") != "PowerSwap") return@forEach
            val id = detail.string("id") ?: return@forEach
            val name = detail.string("name") ?: return@forEach
            names[id] = name
        }
        val result = linkedMapOf<String, NearbyStation>()
        listOf("map_pins", "open_pin_list").forEach { key ->
            data.arr(key).orEmpty().forEach { element ->
                val pin = element as? JsonObject ?: return@forEach
                val id = pin.string("id") ?: return@forEach
                val plat = pin.double("latitude") ?: return@forEach
                val plon = pin.double("longitude") ?: return@forEach
                if (pin.string("sub_type") != "PowerSwap" || !id.startsWith("PS-NIO-")) return@forEach
                if (plat !in -90.0..90.0 || plon !in -180.0..180.0) return@forEach
                val distance = haversineKm(lat, lon, plat, plon)
                val displayName = pin.string("name")?.takeIf { it.isNotBlank() }
                    ?: names[id]?.takeIf { it.isNotBlank() }
                result.putIfAbsent(id, NearbyStation(id, displayName, plat, plon, (distance * 10).toInt() / 10.0))
            }
        }
        return NearbyStationResult(
            source = "nio_cn_around_recall",
            coverage = "upstream_viewport_results_not_a_radius_complete_list",
            fetchedAt = Instant.now().toString(),
            viewportZoomLevel = 14,
            viewportScreenRatio = 1.4586666666666666,
            stations = result.values.sortedWith(compareBy({ it.straightLineDistanceKm }, { it.stationId }))
        )
    }

    private fun parseSearch(data: JsonObject, keyword: String): SwapStationSearchResult {
        val stations = mutableListOf<SwapStationSearchItem>()
        data.arr("search_tabs").orEmpty().forEach { tabElement ->
            val tab = tabElement as? JsonObject ?: return@forEach
            if (tab.string("tab_type") != "recharge") return@forEach
            tab.arr("tab_data").orEmpty().forEach { itemElement ->
                val item = itemElement as? JsonObject ?: return@forEach
                if (item.string("sub_type") != "PowerSwap") return@forEach
                val id = item.string("id") ?: return@forEach
                if (!id.startsWith("PS-NIO-")) return@forEach
                val loc = item.string("location")?.split(",") ?: return@forEach
                if (loc.size != 2) return@forEach
                val lon = loc[0].toDoubleOrNull() ?: return@forEach
                val lat = loc[1].toDoubleOrNull() ?: return@forEach
                stations += SwapStationSearchItem(
                    stationId = id,
                    name = item.string("title").orEmpty(),
                    address = item.string("sub_title")?.takeIf { it.isNotBlank() },
                    iconUrl = item.string("icon"),
                    latitude = lat,
                    longitude = lon
                )
            }
        }
        return SwapStationSearchResult(query = keyword, source = "remote", stations = stations)
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0088
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2).let { it * it } +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2).let { it * it }
        return 2 * r * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun stationSalt(config: NioDirectConfig): String =
        if (config.appId == "10002") SALT else config.appSecret

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
        private const val NEARBY_PATH = "/app/api/pe/map/resources/v1/scene/around/recall"
        private const val SEARCH_PATH = "/app/api/pe/map/resources/v1/scene/search"
        private const val STATION_PATH = "/nio/app/bff/map/resources/v1/swap/"
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
