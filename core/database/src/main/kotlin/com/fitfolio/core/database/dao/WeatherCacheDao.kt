package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.WeatherCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WeatherCacheDao {
    @Query("SELECT * FROM weather_cache WHERE id = :id LIMIT 1")
    fun observeLatest(id: Int = WeatherCacheEntity.SINGLETON_ID): Flow<WeatherCacheEntity?>

    @Query("SELECT * FROM weather_cache WHERE id = :id LIMIT 1")
    suspend fun getLatest(id: Int = WeatherCacheEntity.SINGLETON_ID): WeatherCacheEntity?

    @Upsert
    suspend fun upsert(entity: WeatherCacheEntity)
}
