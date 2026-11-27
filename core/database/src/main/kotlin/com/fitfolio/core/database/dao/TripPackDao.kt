package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.TripPackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TripPackDao {
    @Query("SELECT * FROM trip_packs ORDER BY created_at DESC")
    fun observeAll(): Flow<List<TripPackEntity>>

    @Query("SELECT * FROM trip_packs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TripPackEntity?

    @Upsert
    suspend fun upsert(entity: TripPackEntity)

    @Query("DELETE FROM trip_packs WHERE id = :id")
    suspend fun deleteById(id: String)
}
