package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.DailyWeatherCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyWeatherCacheDao {
    @Query("SELECT * FROM daily_weather_cache ORDER BY date_iso ASC")
    fun observeAll(): Flow<List<DailyWeatherCacheEntity>>

    @Query("SELECT * FROM daily_weather_cache ORDER BY date_iso ASC")
    suspend fun getAll(): List<DailyWeatherCacheEntity>

    @Upsert
    suspend fun upsertAll(entities: List<DailyWeatherCacheEntity>)

    @Query("DELETE FROM daily_weather_cache")
    suspend fun deleteAll()
}
