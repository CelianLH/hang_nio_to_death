package com.shuto.happyvalley.niopowerswapassist.core.domain

import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamVehicleStatusResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamWidgetInfoResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleProfile
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleSnapshot
import java.time.Instant
import kotlin.math.max

enum class VehicleBrand(val displayLabel: String, val fallbackTitle: String) {
    NIO("蔚来 NIO", "我的蔚来"),
    ONVO("乐道 ONVO", "我的乐道"),
    UNKNOWN("智能电动车", "我的爱车")
}

data class VehicleDashboardUi(
    val vehicleId: String,
    val title: String,
    val brand: VehicleBrand,
    val modelType: String?,
    val colorLabel: String?,
    val isConnected: Boolean,
    val vehicleStateCode: Int?,
    val mileageKm: Double?,
    val socPercent: Double?,
    val remainingRangeKm: Double?,
    val remainingActualRangeKm: Double?,
    val chargeStateCode: Int?,
    val chargingPowerKw: Double?,
    val chargingVoltage: Double?,
    val chargingCurrent: Double?,
    val chargeLimitPercent: Double?,
    val lockStatusCode: Int?,
    val insideTempC: Double?,
    val outsideTempC: Double?,
    val location: LatLon?,
    val isSwapping: Boolean,
    val isRepairing: Boolean,
    val fotaStatusCode: Int?,
    val isSvtActive: Boolean,
    val serverTimeEpochSec: Long?,
    val imageAvailable: Boolean,
    val imageSha256: String?
) {
    val isCharging: Boolean get() = chargeStateCode == 1

    val specialStatusTags: List<String>
        get() = buildList {
            if (isSwapping) add("换电中")
            if (isRepairing) add("维修保养中")
            if ((fotaStatusCode ?: 0) > 0) add("FOTA 升级")
            if (isSvtActive) add("SVT 追踪")
        }

    val hasActiveSpecialStatus: Boolean get() = specialStatusTags.isNotEmpty()

    val isDriving: Boolean
        get() = !hasActiveSpecialStatus && vehicleStateCode == 1

    val primaryStatusLabel: String
        get() = when {
            isSwapping -> "换电进行中"
            isRepairing -> "维修模式"
            (fotaStatusCode ?: 0) > 0 -> "系统升级中"
            isSvtActive -> "防盗追踪"
            isCharging -> "正在充电"
            isDriving -> "行驶中"
            isConnected -> "车辆在线"
            else -> "车辆离线"
        }

    val lockStatusLabel: String
        get() = when (lockStatusCode) {
            1 -> "已锁车"
            0 -> "未锁车"
            else -> "锁态未知"
        }
}

object VehicleDashboardMapper {

    fun detectBrand(modelType: String?, displayName: String?): VehicleBrand {
        val m = modelType.orEmpty().trim().lowercase()
        val d = displayName.orEmpty().trim().lowercase()
        if (m.startsWith("l60") || m.startsWith("l90") ||
            m.contains("onvo") || m.contains("alps") ||
            d.contains("乐道") || d.contains("onvo")
        ) {
            return VehicleBrand.ONVO
        }
        if (m.isNotBlank() || d.contains("蔚来") || d.contains("nio")) {
            return VehicleBrand.NIO
        }
        return VehicleBrand.UNKNOWN
    }

    fun map(
        statusResponse: UpstreamVehicleStatusResponse?,
        widgetResponse: UpstreamWidgetInfoResponse?,
        profile: VehicleProfile?
    ): VehicleDashboardUi? {
        val primary = statusResponse?.data
        val fallback = widgetResponse?.data?.status
        if (primary == null && fallback == null) return null

        val vehicleId = primary?.vehicleId?.takeIf { it.isNotBlank() }
            ?: fallback?.vehicleId?.takeIf { it.isNotBlank() }
            ?: profile?.vehicleId.orEmpty()

        val soc = primary?.socStatus ?: fallback?.socStatus
        val ext = primary?.exteriorStatus ?: fallback?.exteriorStatus
        val conn = primary?.connectionStatus ?: fallback?.connectionStatus
        val spec = primary?.specialStatus ?: fallback?.specialStatus
        val pos = primary?.positionStatus
        val hvac = primary?.hvacStatus
        val door = primary?.doorStatus ?: fallback?.doorStatus

        val brand = detectBrand(profile?.modelType, profile?.displayName)
        val rawTitle = profile?.displayName?.takeIf { it.isNotBlank() }
            ?: profile?.modelType?.takeIf { it.isNotBlank() }
            ?: brand.fallbackTitle

        val powerWatts = soc?.chargingPower ?: fallback?.socStatus?.chargingPower
        val powerKw = powerWatts?.takeIf { it.isFinite() }?.let { it / 1_000.0 }

        val lat = pos?.latitude
        val lon = pos?.longitude
        val coord = if (lat != null && lon != null) LatLon(lat, lon).takeIf { it.isValid } else null

        val fotaCode = listOfNotNull(spec?.fotaStatus, spec?.fota, fallback?.specialStatus?.fotaStatus)
            .firstOrNull { it > 0 }

        return VehicleDashboardUi(
            vehicleId = vehicleId,
            title = rawTitle,
            brand = brand,
            modelType = profile?.modelType?.takeIf { it.isNotBlank() },
            colorLabel = mapColorLabel(profile?.color),
            isConnected = conn?.connected ?: false,
            vehicleStateCode = ext?.vehicleState,
            mileageKm = ext?.mileage,
            socPercent = soc?.soc ?: fallback?.socStatus?.soc,
            remainingRangeKm = soc?.remainingRange ?: fallback?.socStatus?.remainingRange,
            remainingActualRangeKm = soc?.remainingActualRange ?: fallback?.socStatus?.remainingActualRange,
            chargeStateCode = soc?.chargeState ?: fallback?.socStatus?.chargeState,
            chargingPowerKw = powerKw,
            chargingVoltage = soc?.chargingVoltage ?: fallback?.socStatus?.chargingVoltage,
            chargingCurrent = soc?.chargingCurrent ?: fallback?.socStatus?.chargingCurrent,
            chargeLimitPercent = if (soc?.maxSocEnabled == true) soc.maxSoc else fallback?.socStatus?.let {
                if (it.maxSocEnabled == true) it.maxSoc else null
            },
            lockStatusCode = door?.vehicleLockStatus,
            insideTempC = hvac?.temperature,
            outsideTempC = hvac?.outsideTemperature,
            location = coord,
            isSwapping = (spec?.swapping ?: fallback?.specialStatus?.swapping ?: 0) == 1,
            isRepairing = listOfNotNull(spec?.repairing, spec?.repaired, spec?.vehlRepaired)
                .any { it == 1 },
            fotaStatusCode = fotaCode,
            isSvtActive = (spec?.svt ?: spec?.vehlSvt ?: 0) == 1,
            serverTimeEpochSec = statusResponse?.serverTime ?: widgetResponse?.serverTime,
            imageAvailable = profile?.imageAvailable == true,
            imageSha256 = profile?.imageSha256?.takeIf { it.isNotBlank() }
        )
    }

    fun mapColorLabel(raw: String?): String? = when (raw?.trim()?.lowercase()) {
        null, "" -> null
        "white" -> "云白"
        "black" -> "深空黑"
        "grey", "gray", "tech_grey" -> "星灰"
        "silver" -> "银河银"
        "moon_silver" -> "辰辉银"
        "blue" -> "深空蓝"
        "red" -> "宇航红"
        else -> raw
    }
}

data class VehiclePathSegment(
    val id: String,
    val points: List<VehicleSnapshot>,
    val distanceKm: Double
)

object VehiclePathBuilder {
    private const val SAME_PLACE_RADIUS_METERS = 80.0
    private const val MISSING_GAP_SECONDS = 30 * 60L

    fun buildSegments(history: List<VehicleSnapshot>): List<VehiclePathSegment> {
        val valid = history.filter { LatLon(it.latitude, it.longitude).isValid }
            .sortedBy { parseEpochSec(it.sampledAt) ?: 0L }
        if (valid.size < 2) return emptyList()

        val batches = mutableListOf<MutableList<VehicleSnapshot>>()
        var current = mutableListOf<VehicleSnapshot>()
        var prevSec: Long? = null
        for (point in valid) {
            val sec = parseEpochSec(point.sampledAt)
            if (prevSec != null && sec != null && (sec - prevSec) >= MISSING_GAP_SECONDS && current.isNotEmpty()) {
                batches.add(current)
                current = mutableListOf()
            }
            current.add(point)
            prevSec = sec
        }
        if (current.isNotEmpty()) batches.add(current)

        return batches.mapIndexedNotNull { index, points ->
            if (points.size < 2) return@mapIndexedNotNull null
            var distanceMeters = 0.0
            for (i in 1 until points.size) {
                distanceMeters += CoordTransform.haversineMeters(
                    points[i - 1].latitude, points[i - 1].longitude,
                    points[i].latitude, points[i].longitude
                )
            }
            if (distanceMeters < SAME_PLACE_RADIUS_METERS) return@mapIndexedNotNull null
            VehiclePathSegment(
                id = "${points.first().vehicleId}-$index-${points.first().sampledAt}",
                points = points,
                distanceKm = max(0.0, distanceMeters / 1000.0)
            )
        }
    }

    private fun parseEpochSec(iso: String): Long? = try {
        Instant.parse(iso).epochSecond
    } catch (_: Throwable) {
        null
    }
}
