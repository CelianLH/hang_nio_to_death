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
