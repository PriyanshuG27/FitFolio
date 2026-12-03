package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * Room 3 representation of the `daily_weather_cache` table (Schema v5).
 */
@Entity(tableName = "daily_weather_cache")
data class DailyWeatherCacheEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "temp_min_c")
    val tempMinC: Double,
    @ColumnInfo(name = "temp_max_c")
    val tempMaxC: Double,
    @ColumnInfo(name = "precip_prob_pct")
    val precipProbPct: Int,
    @ColumnInfo(name = "weather_code")
    val weatherCode: Int,
    @ColumnInfo(name = "condition_summary")
    val conditionSummary: String,
    @ColumnInfo(name = "fetched_epoch_ms")
    val fetchedEpochMs: Long,
)
