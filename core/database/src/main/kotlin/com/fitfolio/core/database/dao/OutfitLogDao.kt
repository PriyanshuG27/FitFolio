package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.fitfolio.core.database.entity.OutfitLogEntity
import com.fitfolio.core.model.OutfitAction
import kotlinx.coroutines.flow.Flow

@Dao
interface OutfitLogDao {
    @Query("SELECT * FROM outfit_logs ORDER BY logged_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<OutfitLogEntity>>

    @Query("SELECT * FROM outfit_logs ORDER BY logged_at DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<OutfitLogEntity>

    @Query("SELECT COUNT(*) FROM outfit_logs WHERE action = :action")
    fun observeCountByAction(action: OutfitAction = OutfitAction.WORE): Flow<Int>

    @Query("SELECT COUNT(*) FROM outfit_logs WHERE action = :action")
    suspend fun getCountByAction(action: OutfitAction = OutfitAction.WORE): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: OutfitLogEntity)
}
