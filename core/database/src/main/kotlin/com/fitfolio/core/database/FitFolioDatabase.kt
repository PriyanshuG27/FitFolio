package com.fitfolio.core.database

import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.fitfolio.core.database.converter.FitFolioTypeConverters
import com.fitfolio.core.database.dao.AgentBriefingDao
import com.fitfolio.core.database.dao.DailyWeatherCacheDao
import com.fitfolio.core.database.dao.FavoriteOutfitDao
import com.fitfolio.core.database.dao.GarmentDao
import com.fitfolio.core.database.dao.ItemPairDao
import com.fitfolio.core.database.dao.OutfitLogDao
import com.fitfolio.core.database.dao.PlannedOutfitDao
import com.fitfolio.core.database.dao.StoreWishlistDao
import com.fitfolio.core.database.dao.TasteRuleDao
import com.fitfolio.core.database.dao.TripPackDao
import com.fitfolio.core.database.dao.UserColorProfileDao
import com.fitfolio.core.database.dao.UserTasteModelDao
import com.fitfolio.core.database.dao.WeatherCacheDao
import com.fitfolio.core.database.entity.AgentBriefingEntity
import com.fitfolio.core.database.entity.DailyWeatherCacheEntity
import com.fitfolio.core.database.entity.FavoriteOutfitEntity
import com.fitfolio.core.database.entity.GarmentEntity
import com.fitfolio.core.database.entity.ItemPairEntity
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.database.entity.PlannedOutfitEntity
import com.fitfolio.core.database.entity.StoreWishlistEntity
import com.fitfolio.core.database.entity.TasteRuleEntity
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
        PlannedOutfitEntity::class,
        FavoriteOutfitEntity::class,
        StoreWishlistEntity::class,
        DailyWeatherCacheEntity::class,
        TasteRuleEntity::class,
        AgentBriefingEntity::class,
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
    abstract fun plannedOutfitDao(): PlannedOutfitDao
    abstract fun favoriteOutfitDao(): FavoriteOutfitDao
    abstract fun storeWishlistDao(): StoreWishlistDao
    abstract fun dailyWeatherCacheDao(): DailyWeatherCacheDao
    abstract fun tasteRuleDao(): TasteRuleDao
    abstract fun agentBriefingDao(): AgentBriefingDao

    companion object {
        const val DATABASE_NAME = "fitfolio.db"
        const val SCHEMA_VERSION = 6

        val V1_REQUIRED_TABLES: Set<String> = setOf(
            "garments",
            "item_pair_graph",
            "outfit_logs",
            "user_color_profile",
            "weather_cache",
            "trip_packs",
        )

        val V2_REQUIRED_TABLES: Set<String> = V1_REQUIRED_TABLES + "user_taste_model"

        val V5_REQUIRED_TABLES: Set<String> = V2_REQUIRED_TABLES + setOf(
            "planned_outfits",
            "favorite_outfits",
            "store_wishlist",
            "daily_weather_cache",
        )

        val V6_REQUIRED_TABLES: Set<String> = V5_REQUIRED_TABLES + setOf(
            "taste_rules",
            "agent_briefings",
        )

        val REQUIRED_TABLES: Set<String> = V6_REQUIRED_TABLES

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

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE garments ADD COLUMN is_draft INTEGER NOT NULL DEFAULT 0")
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_garments_is_draft` ON `garments` (`is_draft`)",
                )

                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `outfit_logs_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`top_id` TEXT, " +
                        "`bottom_id` TEXT, " +
                        "`footwear_id` TEXT NOT NULL, " +
                        "`layer_id` TEXT, " +
                        "`one_piece_id` TEXT, " +
                        "`accessory_ids_json` TEXT NOT NULL DEFAULT '[]', " +
                        "`lane` TEXT NOT NULL, " +
                        "`temp_c` REAL, " +
                        "`action` TEXT NOT NULL, " +
                        "`swapped_slot` TEXT, " +
                        "`rule_score` REAL, " +
                        "`neural_score` REAL, " +
                        "`personal_score` REAL, " +
                        "`logged_at` INTEGER NOT NULL, " +
                        "`rating_value` REAL, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
                connection.execSQL(
                    "INSERT INTO `outfit_logs_new` (" +
                        "`id`, `top_id`, `bottom_id`, `footwear_id`, `layer_id`, " +
                        "`one_piece_id`, `accessory_ids_json`, `lane`, `temp_c`, `action`, " +
                        "`swapped_slot`, `rule_score`, `neural_score`, `personal_score`, " +
                        "`logged_at`, `rating_value`" +
                        ") SELECT " +
                        "`id`, `top_id`, `bottom_id`, `footwear_id`, `layer_id`, " +
                        "NULL, '[]', `lane`, `temp_c`, `action`, " +
                        "`swapped_slot`, `rule_score`, `neural_score`, `personal_score`, " +
                        "`logged_at`, `rating_value` " +
                        "FROM `outfit_logs`",
                )
                connection.execSQL("DROP TABLE `outfit_logs`")
                connection.execSQL("ALTER TABLE `outfit_logs_new` RENAME TO `outfit_logs`")
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_logged_at` ON `outfit_logs` (`logged_at`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_outfit_logs_action` ON `outfit_logs` (`action`)",
                )

                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `planned_outfits` (" +
                        "`date_iso` TEXT NOT NULL, " +
                        "`lane` TEXT NOT NULL, " +
                        "`top_id` TEXT, " +
                        "`bottom_id` TEXT, " +
                        "`one_piece_id` TEXT, " +
                        "`footwear_id` TEXT NOT NULL, " +
                        "`layer_id` TEXT, " +
                        "`accessory_ids_json` TEXT NOT NULL DEFAULT '[]', " +
                        "`notes` TEXT, " +
                        "`created_at_epoch_ms` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`date_iso`)" +
                        ")",
                )
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorite_outfits` (" +
                        "`id` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`lane` TEXT NOT NULL, " +
                        "`top_id` TEXT, " +
                        "`bottom_id` TEXT, " +
                        "`one_piece_id` TEXT, " +
                        "`footwear_id` TEXT NOT NULL, " +
                        "`layer_id` TEXT, " +
                        "`accessory_ids_json` TEXT NOT NULL DEFAULT '[]', " +
                        "`created_at_epoch_ms` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `store_wishlist` (" +
                        "`id` TEXT NOT NULL, " +
                        "`slot` TEXT NOT NULL, " +
                        "`sub_category` TEXT NOT NULL, " +
                        "`primary_color` TEXT NOT NULL, " +
                        "`lightness_tier` TEXT NOT NULL, " +
                        "`formality_level` INTEGER NOT NULL, " +
                        "`warmth_tier` TEXT NOT NULL, " +
                        "`fit` TEXT NOT NULL, " +
                        "`fabric` TEXT NOT NULL, " +
                        "`occasions_json` TEXT NOT NULL, " +
                        "`cutout_path` TEXT NOT NULL, " +
                        "`embedding_fp16` BLOB NOT NULL, " +
                        "`price_note` TEXT, " +
                        "`brand_note` TEXT, " +
                        "`added_epoch_ms` INTEGER NOT NULL, " +
                        "`last_versatility_pct` INTEGER NOT NULL, " +
                        "`last_new_outfits_count` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `daily_weather_cache` (" +
                        "`date_iso` TEXT NOT NULL, " +
                        "`temp_min_c` REAL NOT NULL, " +
                        "`temp_max_c` REAL NOT NULL, " +
                        "`precip_prob_pct` INTEGER NOT NULL, " +
                        "`weather_code` INTEGER NOT NULL, " +
                        "`condition_summary` TEXT NOT NULL, " +
                        "`fetched_epoch_ms` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`date_iso`)" +
                        ")",
                )
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `taste_rules` (" +
                        "`id` TEXT NOT NULL, " +
                        "`rule_key` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, " +
                        "`scope_lane` TEXT, " +
                        "`target_slot` TEXT, " +
                        "`target_garment_id` TEXT, " +
                        "`is_exclusion` INTEGER NOT NULL DEFAULT 0, " +
                        "`weight` REAL NOT NULL DEFAULT 1.0, " +
                        "`is_active` INTEGER NOT NULL DEFAULT 1, " +
                        "`created_at_epoch_ms` INTEGER NOT NULL, " +
                        "`updated_at_epoch_ms` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_taste_rules_rule_key` ON `taste_rules` (`rule_key`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_taste_rules_is_active` ON `taste_rules` (`is_active`)",
                )

                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `agent_briefings` (" +
                        "`id` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL DEFAULT 'PENDING', " +
                        "`title` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, " +
                        "`action_label` TEXT, " +
                        "`target_date_iso` TEXT, " +
                        "`target_garment_ids_json` TEXT NOT NULL DEFAULT '[]', " +
                        "`diff_mutations_json` TEXT NOT NULL DEFAULT '[]', " +
                        "`score_impact` REAL, " +
                        "`created_at_epoch_ms` INTEGER NOT NULL, " +
                        "`updated_at_epoch_ms` INTEGER NOT NULL, " +
                        "`expires_at_epoch_ms` INTEGER, " +
                        "PRIMARY KEY(`id`)" +
                        ")",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_agent_briefings_status_created_at_epoch_ms` " +
                        "ON `agent_briefings` (`status`, `created_at_epoch_ms`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_agent_briefings_type` ON `agent_briefings` (`type`)",
                )
            }
        }
    }
}
