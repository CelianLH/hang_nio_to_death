package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotModel
import com.shuto.happyvalley.niopowerswapassist.core.domain.FeeItemUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.FeePeriodUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ParsedCurlRequest(val url: HttpUrl, val headers: Map<String, String>)

object CurlCommandParser {
    private val urlRegex = Regex("""https?://[^\s'"]+""", RegexOption.IGNORE_CASE)
    private val headerRegex = Regex("""(?:-H|--header)\s+(?:'([^']*)'|"([^"]*)"|([^\s]+))""", RegexOption.IGNORE_CASE)

    fun parse(command: String): ParsedCurlRequest {
        val normalized = command.replace("\\\n", " ").trim()
        if (!normalized.lowercase(Locale.US).startsWith("curl ")) {
            throw ManualStationException("内容不是有效的 cURL 命令")
        }
        val rawUrl = urlRegex.find(normalized)?.value?.trimEnd(',', ';')
            ?: throw ManualStationException("未找到请求 URL")
        val url = rawUrl.toHttpUrlOrNull() ?: throw ManualStationException("请求 URL 无法解析")
        if (!url.isHttps) throw ManualStationException("仅支持 HTTPS 地址")
        val headers = linkedMapOf<String, String>()
        headerRegex.findAll(normalized).forEach { match ->
            val value = (1..3).mapNotNull { match.groups[it]?.value }.firstOrNull() ?: return@forEach
            val separator = value.indexOf(':')
            if (separator <= 0) return@forEach
            val name = value.substring(0, separator).trim()
            val headerValue = value.substring(separator + 1).trim()
            if (name.isNotEmpty()) headers[name] = headerValue
        }
        return ParsedCurlRequest(url, headers)
    }
}

object NioSwapRequestSigner {
    private const val HOST = "app.nio.com"
    private const val PATH_PREFIX = "/nio/app/bff/map/resources/v1/swap/"
    private const val SALT = "2bc9b00fdcf8f7ded6d77afdd7077e79"
    private val stationIdRegex = Regex("^PS-NIO-[A-Za-z0-9_-]{1,121}$")

    fun stationIdFrom(url: HttpUrl?): String? {
        val u = url ?: return null
        if (u.host.lowercase(Locale.US) != HOST || !u.encodedPath.startsWith(PATH_PREFIX)) return null
        val id = u.encodedPath.removePrefix(PATH_PREFIX).substringBefore('/')
        return id.takeIf { stationIdRegex.matches(it) }
    }

    fun signedUrl(url: HttpUrl, headers: Map<String, String>, timestamp: Long = Instant.now().epochSecond): HttpUrl {
        if (url.host.lowercase(Locale.US) != HOST || !url.encodedPath.startsWith(PATH_PREFIX)) return url
        if (!url.isHttps) throw ManualStationException("该换电站请求不是 HTTPS，拒绝签名")
        val auth = headers.entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value
            ?: throw ManualStationException("该换电站请求缺少 Authorization，无法自动更新签名")
        val parts = auth.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size != 2 || !parts[0].equals("Bearer", ignoreCase = true) || parts[1].isBlank()) {
            throw ManualStationException("Authorization 不是有效的 Bearer Token")
        }
        data class Item(val name: String, val value: String, val index: Int)
        val items = buildList {
            for (i in 0 until url.querySize) {
                val name = url.queryParameterName(i)
                if (name.equals("sign", ignoreCase = true) || name.equals("timestamp", ignoreCase = true)) continue
                add(Item(name, url.queryParameterValue(i).orEmpty(), i))
            }
            add(Item("timestamp", timestamp.toString(), Int.MAX_VALUE))
        }
        if (items.any { it.name.contains('&') || it.name.contains('=') || it.value.contains('&') }) {
            throw ManualStationException("换电站请求参数包含无法签名的字符")
        }
        val canonical = items.sortedWith(compareBy<Item> { it.name }.thenBy { it.index })
            .joinToString("&") { "${it.name}=${it.value}" }
        val signText = "GET${url.encodedPath}?$canonical$SALT" + "Bearer ${parts[1]}"
        val sign = md5Hex(signText)
        val builder = url.newBuilder()
        builder.query(null)
        items.forEach { builder.addQueryParameter(it.name, it.value) }
        builder.addQueryParameter("sign", sign)
        return builder.build()
    }

    private fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

class ManualStationException(override val message: String) : IOException(message)

class ManualStationClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetch(url: HttpUrl, headers: Map<String, String>, name: String): StationSnapshotUi {
        val signed = NioSwapRequestSigner.signedUrl(url, headers)
        val builder = Request.Builder().url(signed).get().header("Accept", "application/json")
        headers.forEach { (key, value) -> builder.header(key, value) }
        val body = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw ManualStationException("换电站请求失败（HTTP ${resp.code}）")
                resp.body?.string().orEmpty()
            }
        }
        val envelope = runCatching { json.parseToJsonElement(body) as JsonObject }.getOrNull()
            ?: throw ManualStationException("接口响应格式已发生变化")
        val payload = when (val raw = envelope["data"]) {
            is JsonObject -> raw
            is kotlinx.serialization.json.JsonPrimitive -> {
                val decrypted = decrypt(raw.contentOrNull ?: throw ManualStationException("接口返回的数据不完整"))
                runCatching { json.parseToJsonElement(decrypted) as JsonObject }.getOrNull()
                    ?: throw ManualStationException("换电站数据格式无法解析")
            }
            else -> throw ManualStationException("接口返回的数据不完整")
        }
        return parsePayload(payload, name, NioSwapRequestSigner.stationIdFrom(url))
    }

    private fun decrypt(cipherTextBase64: String): String {
        val key = hex("6b6331245b34315f6670717865673730")
        val iv = hex("6733514e647469357143456f4656436a")
        val encrypted = java.util.Base64.getDecoder().decode(cipherTextBase64)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return runCatching { String(cipher.doFinal(encrypted), Charsets.UTF_8) }
            .getOrElse { throw ManualStationException("换电站数据解密失败") }
    }

    private fun hex(value: String): ByteArray = ByteArray(value.length / 2) {
        value.substring(it * 2, it * 2 + 2).toInt(16).toByte()
    }

    private fun parsePayload(payload: JsonObject, name: String, stationId: String?): StationSnapshotUi {
        val battery = payload.obj("battery") ?: JsonObject(emptyMap())
        val groups = battery.arr("battery_cap_level_sort_list").orEmpty()
        val raw = groups.flatMap { (it as? JsonObject)?.arr("battery_list").orEmpty() }
            .ifEmpty { battery.arr("battery_list").orEmpty() }
        val batteries = raw.mapIndexed { index, element ->
            val b = element as? JsonObject ?: JsonObject(emptyMap())
            val batteryId = b.string("battery_id").orEmpty()
            val slot = b.int("slot_id") ?: (index + 1)
            val cap = capLabel(b.int("battery_cap_series"), batteryId, b.string("lower_case_desc").orEmpty())
            BatterySlotModel(
                id = batteryId.ifBlank { "slot-$slot" },
                slotId = slot,
                groupName = cap,
                chargingProgress = (b.double("progress") ?: 0.0).coerceIn(0.0, 100.0),
                remainingMinutes = b.int("charging_time_desc")?.takeIf { it > 0 },
                chargingTimeDesc = null,
                isOccupied = b.bool("battery_occupied") ?: false,
                batteryId = batteryId.ifBlank { null },
                productionDate = manufactureDate(batteryId)
            )
        }.sortedBy { it.slotId }
        val feeInfo = payload.obj("fee_info")
        val currentFees = feeInfo?.arr("current_fee").orEmpty().mapNotNull { fee(it) }
        val periods = feeInfo?.arr("detail").orEmpty().mapNotNull { element ->
            val p = element as? JsonObject ?: return@mapNotNull null
            val time = p.string("time_period").orEmpty()
            val fees = p.arr("fee").orEmpty().mapNotNull { fee(it) }
            if (time.isBlank() || fees.isEmpty()) null else {
                val (start, end) = parseTimePeriod(time)
                FeePeriodUi(timePeriod = time, startMinute = start, endMinute = end, fees = fees)
            }
        }
        val tags = payload.arr("rich_tags").orEmpty().mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            o.string("text")?.takeIf(String::isNotBlank)
        }
        val statusText = payload.arr("rich_tags").orEmpty().firstOrNull {
            val o = it as? JsonObject
            o?.string("type")?.equals("negative", ignoreCase = true) == true
        }?.let { (it as? JsonObject)?.string("text") }
        val location = payload.string("location")?.split(",")
        val stationLat = location?.getOrNull(1)?.trim()?.toDoubleOrNull()
        val stationLon = location?.getOrNull(0)?.trim()?.toDoubleOrNull()
        return StationSnapshotUi(
            stationId = stationId.orEmpty(),
            stationName = name,
            distanceKm = null,
            capturedAt = Instant.now().toString(),
            isScannable = payload.bool("is_scannable") != false,
            statusText = statusText,
            statusTags = tags,
            notification = payload.string("notification")?.takeIf(String::isNotBlank),
            vehiclesAhead = null,
            estimatedWaitMinutes = null,
            navigationCount = null,
            waitingDescription = null,
            batteries = batteries,
            currentFees = currentFees,
            feePeriods = periods,
            feeNotices = payload.obj("fee_info")?.arr("fee_special_desc_array").orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) },
            feeTimezone = null,
            latitude = stationLat,
            longitude = stationLon
        )
    }

    private fun fee(element: JsonElement): FeeItemUi? {
        val o = element as? JsonObject ?: return null
        val type = o.string("type").orEmpty()
        val name = o.string("name").orEmpty()
        return FeeItemUi(
            name = name,
            fee = o.string("fee") ?: o.double("fee")?.toString().orEmpty(),
            unit = o.string("unit").orEmpty(),
            currency = o.string("currency").orEmpty().ifBlank { "¥" },
            isTotal = type.contains("total", true) || name.contains("合计")
        )
    }

    private fun capLabel(series: Int?, batteryId: String, description: String): String {
        when (series) {
            0 -> return "70 kWh"
            3 -> return "75 kWh"
            2 -> return "100 kWh"
        }
        val compact = description.lowercase(Locale.US).replace(" ", "")
        if (compact.contains("70") && compact.contains("75")) {
            return if (batteryId.startsWith("P007")) "70 kWh" else "75 kWh"
        }
        if (compact.contains("150")) return "150 kWh"
        if (compact.contains("102")) return "102 kWh"
        if (compact.contains("100")) return "100 kWh"
        if (compact.contains("75")) return if (batteryId.startsWith("P007")) "70 kWh" else "75 kWh"
        if (compact.contains("70")) return "70 kWh"
        return description.ifBlank { "未知规格" }
    }

    private fun manufactureDate(batteryId: String): String? {
        if (batteryId.length < 15) return null
        val raw = batteryId.substring(10, 15)
        return "20${raw.takeLast(2)}-${raw.take(3)}"
    }

    private fun parseTimePeriod(value: String): Pair<Int?, Int?> {
        val parts = value.split("-", "–").map { it.trim() }
        if (parts.size != 2) return null to null
        fun minute(s: String): Int? {
            val p = s.split(":")
            if (p.size != 2) return null
            return (p[0].toIntOrNull() ?: return null) * 60 + (p[1].toIntOrNull() ?: return null)
        }
        return minute(parts[0]) to minute(parts[1])
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): List<JsonElement>? = (this[key] as? JsonArray)
private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonObject.double(key: String): Double? =
    (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
private fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() }
