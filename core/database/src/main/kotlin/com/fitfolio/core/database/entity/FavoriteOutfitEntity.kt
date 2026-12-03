package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.OccasionLane

/**
 * Room 3 representation of the `favorite_outfits` table (Schema v5).
 */
@Entity(tableName = "favorite_outfits")
data class FavoriteOutfitEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "lane")
    val lane: OccasionLane,
    @ColumnInfo(name = "top_id")
    val topId: String? = null,
    @ColumnInfo(name = "bottom_id")
    val bottomId: String? = null,
    @ColumnInfo(name = "one_piece_id")
    val onePieceId: String? = null,
    @ColumnInfo(name = "footwear_id")
    val footwearId: String,
    @ColumnInfo(name = "layer_id")
    val layerId: String? = null,
    @ColumnInfo(name = "accessory_ids_json", defaultValue = "'[]'")
    val accessoryIdsJson: String = "[]",
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)
