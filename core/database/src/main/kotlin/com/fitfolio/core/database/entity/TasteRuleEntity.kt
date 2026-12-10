package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane

/**
 * Room 3 representation of the `taste_rules` table (Schema v6).
 */
@Entity(
    tableName = "taste_rules",
    indices = [
        Index(value = ["rule_key"]),
        Index(value = ["is_active"]),
    ],
)
data class TasteRuleEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "rule_key")
    val ruleKey: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "scope_lane")
    val scopeLane: OccasionLane? = null,
    @ColumnInfo(name = "target_slot")
    val targetSlot: GarmentSlot? = null,
    @ColumnInfo(name = "target_garment_id")
    val targetGarmentId: String? = null,
    @ColumnInfo(name = "is_exclusion", defaultValue = "0")
    val isExclusion: Boolean = false,
    @ColumnInfo(name = "weight", defaultValue = "1.0")
    val weight: Double = 1.0,
    @ColumnInfo(name = "is_active", defaultValue = "1")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)
