package com.shuto.happyvalley.niopowerswapassist.data

import com.shuto.happyvalley.niopowerswapassist.core.database.VehicleSnapshotDao
import com.shuto.happyvalley.niopowerswapassist.core.database.VehicleSnapshotEntity
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSample
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSamplePage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSession
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTrip
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripPage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripTrack
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripTrackPoint
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapEvent
import java.time.Instant
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 无后端时的本地历史聚合。数据来源是直连状态轮询写入的车辆快照；
 * 不伪造上游订单/金额，能算的用功率积分或 SOC × 电池容量估算，不能算的保持未知。
 */
class LocalHistoryStore(private val dao: VehicleSnapshotDao) {

    suspend fun record(ui: VehicleDashboardUi?, originalImageStation: String? = null) {
        val dashboard = ui ?: return
        val now = System.currentTimeMillis()
        dao.insert(
            VehicleSnapshotEntity(
                capturedAtMs = now,
                soc = dashboard.socPercent,
                remainingRangeKm = dashboard.remainingRangeKm,
                actualRangeKm = dashboard.remainingActualRangeKm,
                chargeState = dashboard.chargeStateCode,
                chargingPowerKw = dashboard.chargingPowerKw,
                latitude = dashboard.location?.latitude,
                longitude = dashboard.location?.longitude,
                mileageKm = dashboard.mileageKm,
                vehicleState = dashboard.vehicleStateCode,
                locked = dashboard.lockStatusCode?.let { it == 1 },
                isSwapping = dashboard.isSwapping,
                stationName = originalImageStation
            )
        )
        // Keep a bounded local history: 90 days is enough for the UI.
        dao.deleteBefore(now - 90L * 24 * 60 * 60 * 1000)
    }

    suspend fun currentCharging(): VehicleChargingSamplePage {
        val rows = dao.latest(120).filter { it.chargeState == 1 }
        return VehicleChargingSamplePage(
            items = rows.map { it.toSample() },
            energyKwh = chargingEnergy(rows),
            energyFinalized = false
        )
    }

    suspend fun chargingSessions(limit: Int = 50): List<VehicleChargingSession> {
        val since = System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000
        return splitCharging(dao.between(since, System.currentTimeMillis()))
            .takeLast(limit)
            .reversed()
            .map { rows ->
                val start = rows.first()
                val end = rows.last()
                VehicleChargingSession(
                    id = "local-${start.capturedAtMs}",
                    startedAt = iso(start.capturedAtMs),
                    endedAt = iso(end.capturedAtMs),
                    durationSeconds = ((end.capturedAtMs - start.capturedAtMs) / 1000).toInt().coerceAtLeast(0),
                    startSoc = start.soc,
                    endSoc = end.soc,
                    energyKwh = chargingEnergy(rows),
                    peakPowerWatts = rows.mapNotNull { it.chargingPowerKw }.maxOrNull()?.times(1000),
                    sampleCount = rows.size
                )
            }
    }

    suspend fun sessionSamples(sessionId: String): VehicleChargingSamplePage {
        val start = sessionId.removePrefix("local-").toLongOrNull() ?: return VehicleChargingSamplePage()
        val sinceStart = System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000
        val rows = dao.between(sinceStart, System.currentTimeMillis())
            .dropWhile { it.capturedAtMs < start }
            .takeWhile { it.chargeState == 1 }
        return VehicleChargingSamplePage(
            items = rows.map { it.toSample() },
            energyKwh = chargingEnergy(rows),
            energyFinalized = rows.lastOrNull()?.chargeState != 1
        )
    }

    suspend fun energyStats(fromIso: String, toIso: String): EnergyStats {
        val fromJs = runCatching { Instant.parse(fromIso).toEpochMilli() }.getOrDefault(0L)
        val toJs = runCatching { Instant.parse(toIso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        val rows = dao.between(fromJs, toJs)
        val charging = splitCharging(rows)
        val chargingPerSession = charging.mapNotNull { chargingEnergy(it) }
        val chargingEnergyValue = chargingPerSession.sum()
        val swaps = swapEvents(rows)
        val swapEnergy = swaps.sumOf { it.estimatedEnergyKwh ?: 0.0 }
        val total = chargingEnergyValue + swapEnergy
        return EnergyStats(
            from = fromIso,
            to = toIso,
            swapCount = swaps.size,
            currentMonthSwapCount = swaps.count {
                runCatching { Instant.parse(it.occurredAt).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate() }
                    .getOrNull()?.let { d -> d.year == java.time.LocalDate.now().year && d.monthValue == java.time.LocalDate.now().monthValue } == true
            },
            currentMonthTimezone = "Asia/Shanghai",
            actualPaidCnyKnown = 0.0,
            feeBreakdownCoveredCount = 0,
            paidAmountCoveredCount = 0,
            couponDiscountCnyKnown = 0.0,
            swapElectricityFeeCnyKnown = 0.0,
            swapServiceFeeCnyKnown = 0.0,
            swapTotalFeeCnyKnown = 0.0,
            swapEnergyKwhKnown = swapEnergy,
            swapEnergyCoveredCount = swaps.size,
            chargingEnergyKwhEstimated = chargingEnergyValue.takeIf { it > 0 },
            chargingEnergyKwhFromPower = chargingEnergyValue,
            chargingEnergyKwhFromSoc = charging.sumOf { sessionSocEnergy(it, rows) },
            chargingSegmentsFromPower = charging.count { session -> session.any { it.chargingPowerKw != null } },
            chargingSegmentsFromSoc = charging.count { session -> session.all { it.chargingPowerKw == null } },
            chargingSegmentsUncovered = 0,
            totalEnergyKwhKnown = total,
            swapEnergySharePercentOfKnown = if (total > 0) swapEnergy / total * 100 else null,
            chargingEnergySharePercentOfKnown = if (total > 0) chargingEnergyValue / total * 100 else null,
            energyCoverageComplete = false,
            chargingSampleCount = rows.count { it.chargeState == 1 }
        )
    }

    suspend fun trips(limit: Int): VehicleTripPage {
        val rows = dao.latest(2000).sortedBy { it.capturedAtMs }
        val trips = mutableListOf<VehicleTrip>()
        var current = mutableListOf<VehicleSnapshotEntity>()
        fun flush() {
            if (current.size >= 2) {
                val start = current.first()
                val end = current.last()
                val distance = current.zipWithNext().sumOf { (a, b) -> distanceKm(a, b) }
                if (distance > 0.3) {
                    val startSoc = start.soc
                    val endSoc = end.soc
                    val energy = if (startSoc != null && endSoc != null) (startSoc - endSoc).coerceAtLeast(0.0) * 0.75 else null
                    trips += VehicleTrip(
                        id = "local-trip-${start.capturedAtMs}",
                        tripId = "local-trip-${start.capturedAtMs}",
                        startedAt = iso(start.capturedAtMs),
                        endedAt = iso(end.capturedAtMs),
                        distanceKilometers = round(distance * 10) / 10,
                        durationMinutes = ((end.capturedAtMs - start.capturedAtMs) / 60000).toInt(),
                        averageSpeedKph = if (end.capturedAtMs > start.capturedAtMs) distance / ((end.capturedAtMs - start.capturedAtMs) / 3600000.0) else null,
                        energyConsumedKwh = energy,
                        odometerKilometers = end.mileageKm,
                        startLocation = com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripLocation(address = "本地轨迹采样"),
                        endLocation = com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripLocation(address = "本地轨迹采样")
                    )
                }
            }
            current = mutableListOf()
        }
        rows.forEach { row ->
            if (row.latitude == null || row.longitude == null) return@forEach
            if (current.isNotEmpty()) {
                val prev = current.last()
                val gap = row.capturedAtMs - prev.capturedAtMs
                if (gap > 20 * 60_000L) flush()
            }
            current += row
        }
        flush()
        return VehicleTripPage(items = trips.takeLast(limit).reversed(), hasMore = false)
    }

    suspend fun tripTrack(tripId: String): VehicleTripTrack {
        val start = tripId.removePrefix("local-trip-").toLongOrNull() ?: return VehicleTripTrack()
        val rows = dao.latest(2000).filter { it.capturedAtMs >= start && it.latitude != null && it.longitude != null }
        return VehicleTripTrack(
            journeyId = tripId,
            points = rows.map {
                VehicleTripTrackPoint(
                    latitude = it.latitude!!,
                    longitude = it.longitude!!,
                    sampledAt = iso(it.capturedAtMs),
                    speedKph = null
                )
            }
        )
    }

    suspend fun swaps(limit: Int, offset: Int): List<SwapEvent> {
        val since = System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000
        return swapEvents(dao.between(since, System.currentTimeMillis()))
            .sortedByDescending { it.occurredAt }
            .drop(offset)
            .take(limit)
    }

    private fun swapEvents(rows: List<VehicleSnapshotEntity>): List<SwapEvent> {
        val events = mutableListOf<SwapEvent>()
        var previous: VehicleSnapshotEntity? = null
        rows.forEach { row ->
            if (row.isSwapping && previous?.isSwapping != true) {
                val energy = if (previous?.soc != null && row.soc != null) {
                    (row.soc - previous.soc).coerceAtLeast(0.0) * 0.75
                } else null
                events += SwapEvent(
                    id = "local-swap-${row.capturedAtMs}",
                    status = "confirmed",
                    confidence = "local_observation",
                    occurredAt = iso(row.capturedAtMs),
                    stationName = row.stationName,
                    estimatedEnergyKwh = energy,
                    energySource = "soc_estimate",
                    batterySource = "local_observation",
                    createdAt = iso(row.capturedAtMs),
                    updatedAt = iso(row.capturedAtMs)
                )
            }
            previous = row
        }
        return events
    }

    private fun splitCharging(rows: List<VehicleSnapshotEntity>): List<List<VehicleSnapshotEntity>> {
        val sessions = mutableListOf<List<VehicleSnapshotEntity>>()
        var current = mutableListOf<VehicleSnapshotEntity>()
        rows.forEach { row ->
            if (row.chargeState == 1) {
                if (current.isNotEmpty() && row.capturedAtMs - current.last().capturedAtMs > 30 * 60_000L) {
                    sessions += current
                    current = mutableListOf()
                }
                current += row
            } else if (current.isNotEmpty()) {
                sessions += current
                current = mutableListOf()
            }
        }
        if (current.isNotEmpty()) sessions += current
        return sessions
    }

    private fun chargingSessionsFor(rows: List<VehicleSnapshotEntity>): List<List<VehicleSnapshotEntity>> =
        splitCharging(rows)

    private fun chargingEnergy(rows: List<VehicleSnapshotEntity>): Double? {
        if (rows.size < 2) return if (rows.firstOrNull()?.soc != null) 0.0 else null
        var powerEnergy = 0.0
        var powerUsed = false
        rows.zipWithNext().forEach { (a, b) ->
            val kw = a.chargingPowerKw
            if (kw != null && kw > 0) {
                powerEnergy += kw * ((b.capturedAtMs - a.capturedAtMs) / 3_600_000.0)
                powerUsed = true
            }
        }
        if (powerUsed) return round(powerEnergy * 100) / 100
        val startSoc = rows.first().soc ?: return null
        val endSoc = rows.last().soc ?: return null
        return round((endSoc - startSoc).coerceAtLeast(0.0) * 0.75 * 100) / 100
    }

    private fun sessionSocEnergy(session: List<VehicleSnapshotEntity>, all: List<VehicleSnapshotEntity>): Double {
        val start = session.firstOrNull()?.soc ?: return 0.0
        val end = session.lastOrNull()?.soc ?: return 0.0
        return (end - start).coerceAtLeast(0.0) * 0.75
    }

    private fun VehicleSnapshotEntity.toSample(): VehicleChargingSample = VehicleChargingSample(
        sampledAt = iso(capturedAtMs),
        chargeState = chargeState ?: 0,
        soc = soc,
        chargingPower = chargingPowerKw
    )

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun distanceKm(a: VehicleSnapshotEntity, b: VehicleSnapshotEntity): Double {
        val lat1 = a.latitude ?: return 0.0
        val lon1 = a.longitude ?: return 0.0
        val lat2 = b.latitude ?: return 0.0
        val lon2 = b.longitude ?: return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 6371.0088 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}
