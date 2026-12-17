package com.shuto.happyvalley.niopowerswapassist.core.domain

import com.shuto.happyvalley.niopowerswapassist.core.network.StationBatteryReadinessDto
import com.shuto.happyvalley.niopowerswapassist.core.network.StationFeeItemDto
import com.shuto.happyvalley.niopowerswapassist.core.network.StationFeePeriodDto
import com.shuto.happyvalley.niopowerswapassist.core.network.StationLiveResponse
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

enum class BatterySlotStatus(val label: String) {
    READY("可换电"),
    CHARGING("充电中"),
    OCCUPIED("占用中")
}

data class BatterySlotModel(
    val id: String,
    val slotId: Int,
    val groupName: String,
    val chargingProgress: Double,
    val remainingMinutes: Int?,
    val chargingTimeDesc: String?,
    val isOccupied: Boolean,
    val batteryId: String?,
    val productionDate: String?
) {
    val status: BatterySlotStatus
        get() = when {
            isOccupied -> BatterySlotStatus.OCCUPIED
            chargingProgress >= 92.0 -> BatterySlotStatus.READY
            else -> BatterySlotStatus.CHARGING
        }

    val progressText: String
        get() = "${chargingProgress.coerceIn(0.0, 100.0).roundToInt()}%"
}

data class FeeItemUi(
    val name: String,
    val fee: String,
    val unit: String,
    val currency: String,
    val isTotal: Boolean
)

data class FeePeriodUi(
    val timePeriod: String,
    val startMinute: Int?,
    val endMinute: Int?,
    val fees: List<FeeItemUi>
) {
    val totalItem: FeeItemUi? get() = fees.firstOrNull { it.isTotal }
    val componentFees: List<FeeItemUi> get() = fees.filterNot { it.isTotal }

    val totalValue: Double?
        get() {
            totalItem?.fee?.toDoubleOrNull()?.let { return it }
            val parts = componentFees.mapNotNull { it.fee.toDoubleOrNull() }
            return if (parts.isEmpty()) null else parts.sum()
        }

    fun contains(minuteOfDay: Int): Boolean {
        val start = startMinute ?: return false
        val end = endMinute ?: return false
        return if (end == start) {
            true // A 00:00-00:00 period means all day.
        } else if (end > start) {
            minuteOfDay in start until end
        } else {
            minuteOfDay >= start || minuteOfDay < end
        }
    }
}

data class StationSnapshotUi(
    val stationId: String,
    val stationName: String,
    val distanceKm: Double?,
    val capturedAt: String,
    val isScannable: Boolean,
    val statusText: String?,
    val statusTags: List<String>,
    val notification: String?,
    val vehiclesAhead: Int?,
    val estimatedWaitMinutes: Int?,
    val navigationCount: Int?,
    val waitingDescription: String?,
    val batteries: List<BatterySlotModel>,
    val currentFees: List<FeeItemUi>,
    val feePeriods: List<FeePeriodUi>,
    val feeNotices: List<String>,
    val feeTimezone: String?,
    val latitude: Double? = null,
    val longitude: Double? = null
) {
    fun currentPeriod(now: ZonedDateTime = ZonedDateTime.now(resolveZone())): FeePeriodUi? {
        val minute = now.hour * 60 + now.minute
        return feePeriods.firstOrNull { it.contains(minute) }
    }

    fun nextPeriod(after: FeePeriodUi): FeePeriodUi? {
        if (feePeriods.size <= 1) return null
        val afterStart = after.startMinute ?: return null
        return feePeriods
            .filter { it.startMinute != null }
            .minByOrNull { period ->
                val delta = ((period.startMinute!! - afterStart) % 1440 + 1440) % 1440
                if (delta == 0) 1440 else delta
            }
    }

    private fun resolveZone(): ZoneId = try {
        if (!feeTimezone.isNullOrBlank()) ZoneId.of(feeTimezone) else ZoneId.systemDefault()
    } catch (_: Throwable) {
        ZoneId.systemDefault()
    }
}

object BatteryReadinessMapper {
    const val ALL_BATTERY_TYPES = "全部"

    private val priority = mapOf(
        "60 kWh" to 0,
        "85 kWh" to 1,
        "75 kWh" to 2,
        "70 kWh" to 3,
        "70/75 kWh" to 4,
        "100 kWh" to 5,
        "102 kWh" to 6,
        "150 kWh" to 7
    )

    val defaultFilterOptions = listOf(
        ALL_BATTERY_TYPES,
        "60 kWh",
        "85 kWh",
        "75 kWh",
        "70 kWh",
        "70/75 kWh",
        "100 kWh",
        "102 kWh",
        "150 kWh"
    )

    fun mapCapacityLabel(capacityKwh: Double?, capSeries: Int? = null): String {
        val rounded = capacityKwh?.takeIf { it.isFinite() && it > 0.0 }?.roundToInt()
        if (rounded != null) {
            return when (rounded) {
                60 -> "60 kWh"
                70 -> "70 kWh"
                75 -> "75 kWh"
                85 -> "85 kWh"
                100 -> "100 kWh"
                102 -> "102 kWh"
                150 -> "150 kWh"
                else -> "$rounded kWh"
            }
        }
        return when (capSeries) {
            1 -> "70/75 kWh"
            2 -> "100 kWh"
            else -> "其他电池"
        }
    }

    fun sortGroupNames(names: Collection<String>): List<String> = names.sortedWith { a, b ->
        val pa = priority[a] ?: 99
        val pb = priority[b] ?: 99
        if (pa != pb) pa.compareTo(pb) else a.compareTo(b)
    }

    fun availableFilterOptions(batteries: List<BatterySlotModel>, preferred: String): List<String> {
        val set = batteries.mapTo(mutableSetOf()) { it.groupName }
        if (preferred.isNotBlank() && preferred != ALL_BATTERY_TYPES) {
            set.add(preferred)
        }
        return listOf(ALL_BATTERY_TYPES) + sortGroupNames(set)
    }

    fun filterBatteries(batteries: List<BatterySlotModel>, preferred: String): List<BatterySlotModel> {
        if (preferred.isBlank() || preferred == ALL_BATTERY_TYPES) return batteries
        return batteries.filter { it.groupName == preferred }
    }

    fun toSnapshotUi(response: StationLiveResponse): StationSnapshotUi {
        val availBySlot = response.available75Batteries.associateBy { it.slotId }
        val slots = response.batteryReadiness.mapIndexed { idx, entry: StationBatteryReadinessDto ->
            val slotId = entry.slotId ?: (idx + 1)
            val fallbackAvail = entry.slotId?.let { availBySlot[it] }
            val resolvedId = entry.batteryId?.takeIf { it.isNotBlank() }
                ?: fallbackAvail?.batteryId?.takeIf { it.isNotBlank() }
            val prodDate = entry.productionDate?.takeIf { it.isNotBlank() }
                ?: fallbackAvail?.productionDate?.takeIf { it.isNotBlank() }
            val group = mapCapacityLabel(
                capacityKwh = entry.capacityKwh ?: fallbackAvail?.capacityKwh,
                capSeries = entry.batteryCapSeries ?: fallbackAvail?.batteryCapSeries
            )
            BatterySlotModel(
                id = resolvedId ?: "slot-$slotId-$idx",
                slotId = slotId,
                groupName = group,
                chargingProgress = (entry.progressPercent ?: fallbackAvail?.socPercent ?: 0.0)
                    .coerceIn(0.0, 100.0),
                remainingMinutes = entry.chargingRemainingMinutes,
                chargingTimeDesc = entry.chargingTimeDescription,
                isOccupied = entry.batteryOccupied == true || fallbackAvail?.occupied == true,
                batteryId = resolvedId,
                productionDate = prodDate
            )
        }

        val currentFees = response.currentFees.map(::mapFeeItem)
        val periods = response.feePeriods.map { mapFeePeriod(it) }
            .sortedBy { it.startMinute ?: Int.MAX_VALUE }

        return StationSnapshotUi(
            stationId = response.stationId,
            stationName = response.stationName,
            distanceKm = response.straightLineDistanceKm,
            capturedAt = response.capturedAt,
            isScannable = response.isScannable != false,
            statusText = response.statusText?.takeIf { it.isNotBlank() },
            statusTags = response.statusTags.mapNotNull { it.text.takeIf(String::isNotBlank) },
            notification = response.notification?.takeIf { it.isNotBlank() },
            vehiclesAhead = response.queue?.vehiclesAhead,
            estimatedWaitMinutes = response.queue?.estimatedWaitMinutes,
            navigationCount = response.queue?.navigationCount,
            waitingDescription = response.queue?.waitingDescription?.takeIf { it.isNotBlank() },
            batteries = slots,
            currentFees = currentFees,
            feePeriods = periods,
            feeNotices = response.feeNotices.filter { it.isNotBlank() },
            feeTimezone = response.feeTimezone
        )
    }

    private fun mapFeeItem(dto: StationFeeItemDto): FeeItemUi {
        val norm = dto.name.trim().replace(" ", "").lowercase()
        val inferredTotal = dto.isTotal ||
            dto.feeType?.lowercase()?.contains("total_fee") == true ||
            norm in setOf("合计", "总计", "total", "totalfee") ||
            norm.contains("总费用")
        return FeeItemUi(
            name = dto.name,
            fee = dto.fee,
            unit = dto.unit,
            currency = dto.currency.ifBlank { "¥" },
            isTotal = inferredTotal
        )
    }

    private fun mapFeePeriod(dto: StationFeePeriodDto): FeePeriodUi {
        val parts = dto.timePeriod.split("-", limit = 2)
        val startMin = parts.getOrNull(0)?.let(::parseMinuteOfDay)
        val endMin = parts.getOrNull(1)?.let(::parseMinuteOfDay)
        return FeePeriodUi(
            timePeriod = dto.timePeriod,
            startMinute = startMin,
            endMinute = endMin,
            fees = dto.fees.map(::mapFeeItem)
        )
    }

    private fun parseMinuteOfDay(raw: String): Int? {
        val comps = raw.trim().split(":", limit = 2)
        if (comps.size != 2) return null
        val h = comps[0].toIntOrNull() ?: return null
        val m = comps[1].toIntOrNull() ?: return null
        if (h !in 0..24 || m !in 0..59 || (h == 24 && m != 0)) return null
        return h * 60 + m
    }
}
