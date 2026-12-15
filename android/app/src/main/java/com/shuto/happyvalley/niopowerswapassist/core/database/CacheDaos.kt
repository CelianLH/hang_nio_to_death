package com.shuto.happyvalley.niopowerswapassist.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedPayloadDao {
    @Query("SELECT * FROM cached_payloads WHERE cacheKey = :key LIMIT 1")
    suspend fun getByKey(key: String): CachedPayloadEntity?

    @Query("SELECT * FROM cached_payloads WHERE cacheKey = :key LIMIT 1")
    fun observeByKey(key: String): Flow<CachedPayloadEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CachedPayloadEntity)

    @Query("DELETE FROM cached_payloads")
    suspend fun clearAll()
}

@Dao
interface SavedPoiDao {
    @Query("SELECT * FROM saved_pois ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<SavedPoiEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedPoiEntity)

    @Query("DELETE FROM saved_pois WHERE id = :id")
    suspend fun deleteById(id: String)
}
