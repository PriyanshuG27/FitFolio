package com.fitfolio.core.database

import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.fitfolio.core.database.converter.FitFolioTypeConverters
import com.fitfolio.core.database.dao.GarmentDao
import com.fitfolio.core.database.dao.ItemPairDao
import com.fitfolio.core.database.dao.OutfitLogDao
import com.fitfolio.core.database.dao.TripPackDao
import com.fitfolio.core.database.dao.UserColorProfileDao
import com.fitfolio.core.database.dao.UserTasteModelDao
import com.fitfolio.core.database.dao.WeatherCacheDao
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.entity.TripPackEntity
import com.fitfolio.core.database.entity.UserColorProfileEntity
import com.fitfolio.core.database.entity.UserTasteModelEntity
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
        UserTasteModelEntity::class,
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
    abstract fun userTasteModelDao(): UserTasteModelDao

    companion object {
        const val DATABASE_NAME = "fitfolio.db"
        const val SCHEMA_VERSION = 4

        val V1_REQUIRED_TABLES: Set<String> = setOf(
            "garments",
            "item_pair_graph",
            "outfit_logs",
            "user_color_profile",
            "weather_cache",
            "trip_packs",
        )

        val REQUIRED_TABLES: Set<String> = V1_REQUIRED_TABLES + "user_taste_model"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE outfit_logs ADD COLUMN rating_value REAL")
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_taste_model` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`theta_blob` BLOB NOT NULL, " +
                        "`cov_inv_blob` BLOB NOT NULL, " +
                        "`update_count` INTEGER NOT NULL DEFAULT 0, " +
                        "`updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE garments ADD COLUMN mannequin_offset_x REAL NOT NULL DEFAULT 0.0")
                connection.execSQL("ALTER TABLE garments ADD COLUMN mannequin_offset_y REAL NOT NULL DEFAULT 0.0")
                connection.execSQL("ALTER TABLE garments ADD COLUMN mannequin_scale REAL NOT NULL DEFAULT 1.0")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE garments ADD COLUMN mannequin_rotation_deg REAL NOT NULL DEFAULT 0.0")
            }
        }
    }
}
