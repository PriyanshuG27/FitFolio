package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.FavoriteOutfitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteOutfitDao {
    @Query("SELECT * FROM favorite_outfits ORDER BY created_at_epoch_ms DESC")
    fun observeAll(): Flow<List<FavoriteOutfitEntity>>

    @Query("SELECT * FROM favorite_outfits ORDER BY created_at_epoch_ms DESC")
    suspend fun getAll(): List<FavoriteOutfitEntity>

    @Query("SELECT * FROM favorite_outfits WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FavoriteOutfitEntity?

    @Upsert
    suspend fun upsert(entity: FavoriteOutfitEntity)

    @Query("DELETE FROM favorite_outfits WHERE id = :id")
    suspend fun deleteById(id: String)
}
