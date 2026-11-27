package com.fitfolio.core.database

import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import com.fitfolio.core.database.converter.FitFolioTypeConverters
import com.fitfolio.core.database.dao.GarmentDao
import com.fitfolio.core.database.dao.ItemPairDao
import com.fitfolio.core.database.dao.OutfitLogDao
import com.fitfolio.core.database.dao.TripPackDao
import com.fitfolio.core.database.dao.UserColorProfileDao
import com.fitfolio.core.database.dao.WeatherCacheDao
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.entity.TripPackEntity
import com.fitfolio.core.database.entity.UserColorProfileEntity
import com.fitfolio.core.database.entity.WeatherCacheEntity

/**
 * Room 3 (`androidx.room3`) local SQLite database for FitFolio.
 */
@Database(
    entities = [
        GarmentEntity::class,
        ItemPairEntity::class,
        OutfitLogEntity::class,
        UserColorProfileEntity::class,
        WeatherCacheEntity::class,
        TripPackEntity::class,
    ],
    version = FitFolioDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
@ColumnTypeConverters(FitFolioTypeConverters::class)
abstract class FitFolioDatabase : RoomDatabase() {
    abstract fun garmentDao(): GarmentDao
    abstract fun itemPairDao(): ItemPairDao
    abstract fun outfitLogDao(): OutfitLogDao
    abstract fun userColorProfileDao(): UserColorProfileDao
    abstract fun weatherCacheDao(): WeatherCacheDao
    abstract fun tripPackDao(): TripPackDao

    companion object {
        const val DATABASE_NAME = "fitfolio.db"
        const val SCHEMA_VERSION = 1

        val REQUIRED_TABLES: Set<String> = setOf(
            "garments",
            "item_pair_graph",
            "outfit_logs",
            "user_color_profile",
            "weather_cache",
            "trip_packs",
        )
    }
}
