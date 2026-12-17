package com.shuto.happyvalley.niopowerswapassist.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface VehicleSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: VehicleSnapshotEntity)

    @Query("SELECT * FROM vehicle_snapshots WHERE capturedAtMs >= :fromMs AND capturedAtMs <= :toMs ORDER BY capturedAtMs ASC")
    suspend fun between(fromMs: Long, toMs: Long): List<VehicleSnapshotEntity>

    @Query("SELECT * FROM vehicle_snapshots ORDER BY capturedAtMs DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<VehicleSnapshotEntity>

    @Query("SELECT * FROM vehicle_snapshots WHERE capturedAtMs = (SELECT MAX(capturedAtMs) FROM vehicle_snapshots)")
    suspend fun latestOne(): VehicleSnapshotEntity?

    @Query("DELETE FROM vehicle_snapshots WHERE capturedAtMs < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)
}
