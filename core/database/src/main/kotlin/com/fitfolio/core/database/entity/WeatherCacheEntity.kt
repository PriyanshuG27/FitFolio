package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * Room 3 singleton representation of the `weather_cache` table (Doc 05 Section 3).
 */
@Entity(tableName = "weather_cache")
data class WeatherCacheEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "temp_c")
    val tempC: Double,
    @ColumnInfo(name = "apparent_temp_c")
    val apparentTempC: Double,
    @ColumnInfo(name = "precip_prob")
    val precipProb: Double,
    @ColumnInfo(name = "humidity")
    val humidity: Double,
    @ColumnInfo(name = "fetched_at_epoch")
    val fetchedAtEpochMs: Long,
) {
    init {
        require(id == SINGLETON_ID) { "WeatherCacheEntity must use singleton id = $SINGLETON_ID" }
    }

    companion object {
        const val SINGLETON_ID = 1
    }
}
