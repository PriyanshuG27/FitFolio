package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.PlannedOutfitEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlannedOutfitDao {
    @Query("SELECT * FROM planned_outfits ORDER BY date_iso ASC")
    fun observeAll(): Flow<List<PlannedOutfitEntity>>

    @Query("SELECT * FROM planned_outfits ORDER BY date_iso ASC")
    suspend fun getAll(): List<PlannedOutfitEntity>

    @Query("SELECT * FROM planned_outfits WHERE date_iso = :dateIso LIMIT 1")
    suspend fun getByDateIso(dateIso: String): PlannedOutfitEntity?

    @Upsert
    suspend fun upsert(entity: PlannedOutfitEntity)

    @Query("DELETE FROM planned_outfits WHERE date_iso = :dateIso")
    suspend fun deleteByDateIso(dateIso: String)
}
