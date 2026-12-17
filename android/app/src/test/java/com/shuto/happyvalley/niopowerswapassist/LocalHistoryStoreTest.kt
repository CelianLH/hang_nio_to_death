package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.database.VehicleSnapshotDao
import com.shuto.happyvalley.niopowerswapassist.core.database.VehicleSnapshotEntity
import com.shuto.happyvalley.niopowerswapassist.data.LocalHistoryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHistoryStoreTest {
    private class FakeDao : VehicleSnapshotDao {
        val rows = mutableListOf<VehicleSnapshotEntity>()
        override suspend fun insert(snapshot: VehicleSnapshotEntity) { rows += snapshot }
        override suspend fun between(fromMs: Long, toMs: Long) = rows.filter { it.capturedAtMs in fromMs..toMs }.sortedBy { it.capturedAtMs }
        override suspend fun latest(limit: Int) = rows.sortedByDescending { it.capturedAtMs }.take(limit)
        override suspend fun latestOne() = rows.maxByOrNull { it.capturedAtMs }
        override suspend fun deleteBefore(beforeMs: Long) { rows.removeAll { it.capturedAtMs < beforeMs } }
    }

    @Test
    fun derivesChargingSessionAndEnergyFromPower() = runBlocking {
        val dao = FakeDao()
        val base = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        repeat(11) { i ->
            dao.rows += VehicleSnapshotEntity(
                capturedAtMs = base + i * 60_000L,
                soc = 20.0 + i,
                remainingRangeKm = 100.0,
                actualRangeKm = 90.0,
                chargeState = 1,
                chargingPowerKw = 60.0,
                latitude = 31.2 + i * 0.001,
                longitude = 121.4 + i * 0.001,
                mileageKm = 1000.0,
                vehicleState = 2,
                locked = true,
                isSwapping = false,
                stationName = null
            )
        }
        val store = LocalHistoryStore(dao)
        val sessions = store.chargingSessions()
        assertEquals(1, sessions.size)
        assertEquals(10.0, sessions.first().energyKwh ?: 0.0, 0.01)
        val stats = store.energyStats("2025-01-01T00:00:00Z", "2027-01-01T00:00:00Z")
        assertTrue((stats.chargingEnergyKwhEstimated ?: 0.0) > 9.0)
        assertEquals(11, stats.chargingSampleCount)
    }

    @Test
    fun derivesLocalTripAndTrack() = runBlocking {
        val dao = FakeDao()
        val base = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        repeat(4) { i ->
            dao.rows += VehicleSnapshotEntity(
                capturedAtMs = base + i * 5 * 60_000L,
                soc = 80.0 - i,
                remainingRangeKm = 300.0,
                actualRangeKm = 280.0,
                chargeState = 0,
                chargingPowerKw = 0.0,
                latitude = 31.2 + i * 0.01,
                longitude = 121.4 + i * 0.01,
                mileageKm = 2000.0 + i,
                vehicleState = 1,
                locked = true,
                isSwapping = false,
                stationName = null
            )
        }
        val store = LocalHistoryStore(dao)
        val trips = store.trips(10)
        assertEquals(1, trips.items.size)
        val track = store.tripTrack(trips.items.first().id)
        assertEquals(4, track.points.size)
    }
}
