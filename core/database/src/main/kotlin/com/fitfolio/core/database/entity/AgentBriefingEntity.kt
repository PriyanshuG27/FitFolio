package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType

/**
 * Room 3 representation of the `agent_briefings` table (Schema v6).
 */
@Entity(
    tableName = "agent_briefings",
    indices = [
        Index(value = ["status", "created_at_epoch_ms"]),
        Index(value = ["type"]),
    ],
)
data class AgentBriefingEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "type")
    val type: AgentBriefingType,
    @ColumnInfo(name = "status", defaultValue = "'PENDING'")
    val status: AgentBriefingStatus = AgentBriefingStatus.PENDING,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "action_label")
    val actionLabel: String? = null,
    @ColumnInfo(name = "target_date_iso")
    val targetDateIso: String? = null,
    @ColumnInfo(name = "target_garment_ids_json", defaultValue = "'[]'")
    val targetGarmentIdsJson: String = "[]",
    @ColumnInfo(name = "diff_mutations_json", defaultValue = "'[]'")
    val diffMutationsJson: String = "[]",
    @ColumnInfo(name = "score_impact")
    val scoreImpact: Double? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "expires_at_epoch_ms")
    val expiresAtEpochMs: Long? = null,
)
