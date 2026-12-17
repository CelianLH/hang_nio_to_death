package com.shuto.happyvalley.niopowerswapassist.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_payloads")
data class CachedPayloadEntity(
    @PrimaryKey val cacheKey: String,
    val jsonBody: String,
    val updatedAtMs: Long
)

@Entity(tableName = "saved_pois")
data class SavedPoiEntity(
    @PrimaryKey val id: String,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val resourceId: String?,
    val stationType: String?,
    val createdAtMs: Long
)

@Entity(tableName = "manual_stations")
data class ManualStationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val headersJson: String,
    val stationId: String?,
    val selected: Boolean,
    val sortIndex: Int,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "vehicle_snapshots", indices = [androidx.room.Index("capturedAtMs")])
data class VehicleSnapshotEntity(
    @PrimaryKey val capturedAtMs: Long,
    val soc: Double?,
    val remainingRangeKm: Double?,
    val actualRangeKm: Double?,
    val chargeState: Int?,
    val chargingPowerKw: Double?,
    val latitude: Double?,
    val longitude: Double?,
    val mileageKm: Double?,
    val vehicleState: Int?,
    val locked: Boolean?,
    val isSwapping: Boolean,
    val stationName: String?
)
