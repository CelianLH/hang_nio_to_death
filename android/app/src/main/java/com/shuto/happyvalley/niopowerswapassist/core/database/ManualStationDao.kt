package com.shuto.happyvalley.niopowerswapassist.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ManualStationDao {
    @Query("SELECT * FROM manual_stations ORDER BY sortIndex ASC")
    fun observeAll(): Flow<List<ManualStationEntity>>

    @Query("SELECT * FROM manual_stations WHERE selected = 1 LIMIT 1")
    fun observeSelected(): Flow<ManualStationEntity?>

    @Query("SELECT * FROM manual_stations WHERE selected = 1 LIMIT 1")
    suspend fun getSelected(): ManualStationEntity?

    @Query("SELECT * FROM manual_stations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ManualStationEntity?

    @Query("SELECT * FROM manual_stations ORDER BY sortIndex ASC")
    suspend fun getAll(): List<ManualStationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ManualStationEntity)

    @Query("UPDATE manual_stations SET selected = 0")
    suspend fun clearSelection()

    @Query("UPDATE manual_stations SET selected = 1, updatedAtMs = :now WHERE id = :id")
    suspend fun select(id: String, now: Long)

    @Query("DELETE FROM manual_stations WHERE id = :id")
    suspend fun delete(id: String)
}
