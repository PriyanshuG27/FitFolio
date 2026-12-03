package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction

/**
 * Room 3 representation of the `outfit_logs` table (Doc 05 Section 3).
 */
@Entity(
    tableName = "outfit_logs",
    indices = [
        Index(value = ["logged_at"]),
        Index(value = ["action"]),
    ],
)
data class OutfitLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "top_id")
    val topId: String? = null,
    @ColumnInfo(name = "bottom_id")
    val bottomId: String? = null,
    @ColumnInfo(name = "footwear_id")
    val footwearId: String,
    @ColumnInfo(name = "layer_id")
    val layerId: String? = null,
    @ColumnInfo(name = "one_piece_id")
    val onePieceId: String? = null,
    @ColumnInfo(name = "accessory_ids_json", defaultValue = "'[]'")
    val accessoryIdsJson: String = "[]",
    @ColumnInfo(name = "lane")
    val lane: OccasionLane,
    @ColumnInfo(name = "temp_c")
    val tempC: Double? = null,
    @ColumnInfo(name = "action")
    val action: OutfitAction,
    @ColumnInfo(name = "swapped_slot")
    val swappedSlot: GarmentSlot? = null,
    @ColumnInfo(name = "rule_score")
    val ruleScore: Double? = null,
    @ColumnInfo(name = "neural_score")
    val neuralScore: Double? = null,
    @ColumnInfo(name = "personal_score")
    val personalScore: Double? = null,
    @ColumnInfo(name = "logged_at")
    val loggedAtEpochMs: Long,
    @ColumnInfo(name = "rating_value")
    val ratingValue: Double? = null,
)
