package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.TasteRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TasteRuleDao {
    @Query("SELECT * FROM taste_rules ORDER BY updated_at_epoch_ms DESC")
    fun observeAll(): Flow<List<TasteRuleEntity>>

    @Query("SELECT * FROM taste_rules WHERE is_active = 1 ORDER BY updated_at_epoch_ms DESC")
    fun observeActive(): Flow<List<TasteRuleEntity>>

    @Query("SELECT * FROM taste_rules ORDER BY updated_at_epoch_ms DESC")
    suspend fun getAll(): List<TasteRuleEntity>

    @Query("SELECT * FROM taste_rules WHERE is_active = 1 ORDER BY updated_at_epoch_ms DESC")
    suspend fun getActive(): List<TasteRuleEntity>

    @Query("SELECT * FROM taste_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TasteRuleEntity?

    @Query("SELECT * FROM taste_rules WHERE rule_key = :ruleKey LIMIT 1")
    suspend fun getByRuleKey(ruleKey: String): TasteRuleEntity?

    @Upsert
    suspend fun upsert(entity: TasteRuleEntity)

    @Query("UPDATE taste_rules SET is_active = :isActive, updated_at_epoch_ms = :updatedAtEpochMs WHERE id = :id")
    suspend fun setActive(id: String, isActive: Boolean, updatedAtEpochMs: Long)

    @Query("DELETE FROM taste_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM taste_rules")
    suspend fun deleteAll()
}
