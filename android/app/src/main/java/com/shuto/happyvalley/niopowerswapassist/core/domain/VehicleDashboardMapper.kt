package com.shuto.happyvalley.niopowerswapassist.core.domain

import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamVehicleStatusResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamWidgetInfoResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleProfile
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleSnapshot
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlin.math.max

@Serializable
enum class VehicleBrand(val displayLabel: String, val fallbackTitle: String) {
    NIO("蔚来 NIO", "我的蔚来"),
    ONVO("乐道 ONVO", "我的乐道"),
    UNKNOWN("智能电动车", "我的爱车")
}

@Serializable
data class WheelTireInfo(
    val pressureBar: Float? = null,
    val temperatureC: Int? = null,
    val pressureAlarm: Boolean = false,
    val temperatureAlarm: Boolean = false,
)

@Serializable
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
    val fotaPreparingSampledAtMs: Long? = null,
    val fotaPreparingCountdownSeconds: Int? = null,
    val isSvtActive: Boolean,
    val serverTimeEpochSec: Long?,
    val imageAvailable: Boolean,
    val imageSha256: String?,
    val doorFrontLeftOpen: Boolean = false,
    val doorFrontRightOpen: Boolean = false,
    val doorRearLeftOpen: Boolean = false,
    val doorRearRightOpen: Boolean = false,
    val windowFrontLeftOpen: Boolean = false,
    val windowFrontRightOpen: Boolean = false,
    val windowRearLeftOpen: Boolean = false,
    val windowRearRightOpen: Boolean = false,
    val windowFrontLeftPosition: Int = 0,
    val windowFrontRightPosition: Int = 0,
    val windowRearLeftPosition: Int = 0,
    val windowRearRightPosition: Int = 0,
    val windowTopPosition: Int = 0,
    val tailgateOpen: Boolean = false,
    val engineHoodOpen: Boolean = false,
    val isAcOn: Boolean = false,
    val acTargetTempC: Double? = null,
    val acRecirculation: Int? = null,
    val isAcAutoMode: Boolean = false,
    val isAcMaxCoolingOn: Boolean = false,
    val isAcMaxHeatingOn: Boolean = false,
    val isAcDefrostOn: Boolean = false,
    val isGuardOn: Boolean = false,
    val isFindMeOn: Boolean = false,
    val isDaytimeRunningLightOn: Boolean = false,
    val isElectricTowHookDeployed: Boolean = false,
    val rearMirrorStatus: Int? = null,
    val tireFrontLeft: WheelTireInfo? = null,
    val tireFrontRight: WheelTireInfo? = null,
    val tireRearLeft: WheelTireInfo? = null,
    val tireRearRight: WheelTireInfo? = null,
) {
    val isCharging: Boolean get() = chargeStateCode == 1

    val specialStatusTags: List<String>
        get() = buildList {
            if (isSvtActive) add("SVT 追踪")
            if (isRepairing) add("维修保养中")
            if ((fotaStatusCode ?: 0) > 0) add("FOTA 升级")
            if (isSwapping) add("换电中")
        }

    val hasActiveSpecialStatus: Boolean get() = specialStatusTags.isNotEmpty()

    val isDriving: Boolean
        get() = !hasActiveSpecialStatus && vehicleStateCode == 1

    val primaryStatusLabel: String
        get() = when {
            isSvtActive -> "防盗追踪"
            isRepairing -> "维修模式"
            (fotaStatusCode ?: 0) > 0 -> "系统升级中"
            isSwapping -> "换电进行中"
            isCharging -> "正在充电"
            isDriving -> "行驶中"
            vehicleStateCode == 2 -> "已驻车"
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
        val window = primary?.windowStatus ?: fallback?.windowStatus
        val light = primary?.lightStatus ?: fallback?.lightStatus
        val tyre = primary?.tyreStatus ?: fallback?.tyreStatus
        val ac = primary?.acStatus ?: fallback?.acStatus
        val parking = primary?.parkingModeStatus ?: fallback?.parkingModeStatus
        val offCar = primary?.offCarModeStatus ?: primary?.offCarModeStatusAlt
            ?: fallback?.offCarModeStatus ?: fallback?.offCarModeStatusAlt
        fun open(value: Int?): Boolean = value == 0
        fun windowOpen(value: Int?): Boolean {
            val position = value ?: return false
            return position in 2..100
        }
        fun tireInfo(
            pressureBar: Float?,
            temperatureC: Int?,
            pressureAlarm: Int?,
            temperatureAlarm: Int?,
        ): WheelTireInfo? {
            val pressure = pressureBar?.takeIf { it != Float.MIN_VALUE && it.isFinite() }
            val temperature = temperatureC?.takeIf { it != Int.MIN_VALUE }
            if (pressure == null && temperature == null &&
                pressureAlarm != 1 && temperatureAlarm != 1
            ) return null
            return WheelTireInfo(
                pressureBar = pressure,
                temperatureC = temperature,
                pressureAlarm = pressureAlarm == 1,
                temperatureAlarm = temperatureAlarm == 1,
            )
        }

        val frontLeftWindow = window?.frontLeftPosition ?: 0
        val frontRightWindow = window?.frontRightPosition ?: 0
        val rearLeftWindow = window?.rearLeftPosition ?: 0
        val rearRightWindow = window?.rearRightPosition ?: 0
        val sunRoofWindow = window?.sunRoofPosition ?: 0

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
            fotaPreparingSampledAtMs = spec?.preparingSampleTime?.let { if (it > 10_000_000_000L) it else it * 1000 },
            fotaPreparingCountdownSeconds = spec?.preparingCountdownSeconds?.toInt(),
            isSvtActive = (spec?.svt ?: spec?.vehlSvt ?: 0) == 1,
            serverTimeEpochSec = statusResponse?.serverTime ?: widgetResponse?.serverTime,
            imageAvailable = profile?.imageAvailable == true,
            imageSha256 = profile?.imageSha256?.takeIf { it.isNotBlank() },
            doorFrontLeftOpen = open(door?.doorAjarFrontLeft),
            doorFrontRightOpen = open(door?.doorAjarFrontRight),
            doorRearLeftOpen = open(door?.doorAjarRearLeft),
            doorRearRightOpen = open(door?.doorAjarRearRight),
            windowFrontLeftOpen = windowOpen(frontLeftWindow),
            windowFrontRightOpen = windowOpen(frontRightWindow),
            windowRearLeftOpen = windowOpen(rearLeftWindow),
            windowRearRightOpen = windowOpen(rearRightWindow),
            windowFrontLeftPosition = frontLeftWindow,
            windowFrontRightPosition = frontRightWindow,
            windowRearLeftPosition = rearLeftWindow,
            windowRearRightPosition = rearRightWindow,
            windowTopPosition = sunRoofWindow,
            tailgateOpen = open(door?.tailgateAjar),
            engineHoodOpen = open(door?.engineHoodAjar),
            isAcOn = ac?.frontPowerOn == 1 ||
                (primary?.hvacStatus?.airConditionerOn ?: fallback?.hvacStatus?.airConditionerOn) == true,
            acTargetTempC = ac?.frontLeftTemp ?: ac?.frontRightTemp,
            acRecirculation = (primary?.hvacStatus?.hvacRecSts ?: fallback?.hvacStatus?.hvacRecSts)
                ?.let { if (it == 0 || it == 1) it else null },
            isAcAutoMode = ac?.frontAutoOn == 1,
            isAcMaxCoolingOn = ac?.maxAcOn == 1 ||
                (primary?.hvacStatus?.ccuAcMaxLampReq ?: fallback?.hvacStatus?.ccuAcMaxLampReq) == 1,
            isAcMaxHeatingOn = ac?.maxHeatingOn == 1 ||
                (primary?.hvacStatus?.ccuHeatgMaxLampReq ?: primary?.hvacStatus?.ccuHeatingMaxLampReq
                    ?: fallback?.hvacStatus?.ccuHeatgMaxLampReq ?: fallback?.hvacStatus?.ccuHeatingMaxLampReq) == 1,
            isAcDefrostOn = (primary?.hvacStatus?.ccuMaxDefrstSts ?: fallback?.hvacStatus?.ccuMaxDefrstSts) == 1,
            isGuardOn = (parking?.defenderMode ?: offCar?.defenderMode) == 2,
            isFindMeOn = (primary?.findMeOpen ?: fallback?.findMeOpen) == true ||
                (primary?.findMe ?: fallback?.findMe) == 1,
            isDaytimeRunningLightOn = (light?.dayTiRunLiOn ?: 0) == 1,
            isElectricTowHookDeployed = (ext?.elecTowSts ?: 0) == 1,
            rearMirrorStatus = window?.mirrorFrontLeftStatus,
            tireFrontLeft = tyre?.let {
                tireInfo(it.frontLeftPressBar, it.frontLeftTemp, it.frontLeftPressAlarm, it.frontLeftTempAlarm)
            },
            tireFrontRight = tyre?.let {
                tireInfo(it.frontRightPressBar, it.frontRightTemp, it.frontRightPressAlarm, it.frontRightTempAlarm)
            },
            tireRearLeft = tyre?.let {
                tireInfo(it.rearLeftPressBar, it.rearLeftTemp, it.rearLeftPressAlarm, it.rearLeftTempAlarm)
            },
            tireRearRight = tyre?.let {
                tireInfo(it.rearRightPressBar, it.rearRightTemp, it.rearRightPressAlarm, it.rearRightTempAlarm)
            },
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
    private const val STATIONARY_RADIUS_METERS = 150.0
    private const val MISSING_GAP_SECONDS = 30 * 60L
    private const val STATIONARY_SPLIT_SECONDS = 15 * 60L

    fun buildSegments(history: List<VehicleSnapshot>): List<VehiclePathSegment> {
        val valid = history.filter { LatLon(it.latitude, it.longitude).isValid }
            .sortedBy { parseEpochSec(it.sampledAt) ?: 0L }
        if (valid.size < 2) return emptyList()

        val batches = mutableListOf<MutableList<VehicleSnapshot>>()
        var current = mutableListOf<VehicleSnapshot>()
        var prevSec: Long? = null
        var segmentStartSec: Long? = null
        var anchorLat = valid.first().latitude
        var anchorLon = valid.first().longitude
        for (point in valid) {
            val sec = parseEpochSec(point.sampledAt)
            val missingGap = prevSec != null && sec != null && (sec - prevSec) >= MISSING_GAP_SECONDS
            val parked = sec != null && segmentStartSec != null &&
                (sec - segmentStartSec) >= STATIONARY_SPLIT_SECONDS &&
                CoordTransform.haversineMeters(anchorLat, anchorLon, point.latitude, point.longitude) <= SAME_PLACE_RADIUS_METERS
            val drift = CoordTransform.haversineMeters(anchorLat, anchorLon, point.latitude, point.longitude) > STATIONARY_RADIUS_METERS
            if ((missingGap || parked) && current.isNotEmpty()) {
                batches.add(current)
                current = mutableListOf()
                segmentStartSec = null
            }
            if (current.isEmpty()) {
                segmentStartSec = sec
                anchorLat = point.latitude
                anchorLon = point.longitude
            } else if (drift) {
                anchorLat = point.latitude
                anchorLon = point.longitude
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
