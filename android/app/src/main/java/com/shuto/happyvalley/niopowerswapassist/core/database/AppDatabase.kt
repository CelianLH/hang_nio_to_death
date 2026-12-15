package com.shuto.happyvalley.niopowerswapassist.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CachedPayloadEntity::class, SavedPoiEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cachedPayloadDao(): CachedPayloadDao
    abstract fun savedPoiDao(): SavedPoiDao

    companion object {
        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "nio_assist_cache.db"
        )
            .fallbackToDestructiveMigration(true)
            .build()
    }
}
