package com.shuto.happyvalley.niopowerswapassist.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CachedPayloadEntity::class, SavedPoiEntity::class, ManualStationEntity::class, VehicleSnapshotEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cachedPayloadDao(): CachedPayloadDao
    abstract fun savedPoiDao(): SavedPoiDao
    abstract fun manualStationDao(): ManualStationDao
    abstract fun vehicleSnapshotDao(): VehicleSnapshotDao

    companion object {
        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "nio_assist_cache.db"
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration(true)
            .build()

        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS vehicle_snapshots (
                        capturedAtMs INTEGER NOT NULL PRIMARY KEY,
                        soc REAL,
                        remainingRangeKm REAL,
                        actualRangeKm REAL,
                        chargeState INTEGER,
                        chargingPowerKw REAL,
                        latitude REAL,
                        longitude REAL,
                        mileageKm REAL,
                        vehicleState INTEGER,
                        locked INTEGER,
                        isSwapping INTEGER NOT NULL,
                        stationName TEXT
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_snapshots_capturedAtMs ON vehicle_snapshots(capturedAtMs)")
            }
        }

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS manual_stations (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        url TEXT NOT NULL,
                        headersJson TEXT NOT NULL,
                        stationId TEXT,
                        selected INTEGER NOT NULL,
                        sortIndex INTEGER NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )"""
                )
            }
        }
    }
}
