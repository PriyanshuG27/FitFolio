package com.fitfolio.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.fitfolio.core.database.entity.AgentBriefingEntity
import com.fitfolio.core.model.AgentBriefingStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentBriefingDao {
    @Query("SELECT * FROM agent_briefings ORDER BY created_at_epoch_ms DESC")
    fun observeAll(): Flow<List<AgentBriefingEntity>>

    @Query("SELECT * FROM agent_briefings WHERE status = :status ORDER BY created_at_epoch_ms DESC")
    fun observeByStatus(status: AgentBriefingStatus): Flow<List<AgentBriefingEntity>>

    @Query("SELECT * FROM agent_briefings ORDER BY created_at_epoch_ms DESC")
    suspend fun getAll(): List<AgentBriefingEntity>

    @Query("SELECT * FROM agent_briefings WHERE status = :status ORDER BY created_at_epoch_ms DESC")
    suspend fun getByStatus(status: AgentBriefingStatus): List<AgentBriefingEntity>

    @Query("SELECT * FROM agent_briefings WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AgentBriefingEntity?

    @Upsert
    suspend fun upsert(entity: AgentBriefingEntity)

    @Upsert
    suspend fun upsertAll(entities: List<AgentBriefingEntity>)

    @Query("UPDATE agent_briefings SET status = :status, updated_at_epoch_ms = :updatedAtEpochMs WHERE id = :id")
    suspend fun updateStatus(id: String, status: AgentBriefingStatus, updatedAtEpochMs: Long)

    @Query("DELETE FROM agent_briefings WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "DELETE FROM agent_briefings " +
            "WHERE expires_at_epoch_ms IS NOT NULL " +
            "AND expires_at_epoch_ms <= :nowEpochMs " +
            "AND status = 'PENDING'",
    )
    suspend fun deleteExpiredPending(nowEpochMs: Long)
}
