package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * Room 3 representation of the `trip_packs` table (Doc 05 Section 3).
 */
@Entity(tableName = "trip_packs")
data class TripPackEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "days")
    val days: Int,
    @ColumnInfo(name = "target_temp_c")
    val targetTempC: Double,
    @ColumnInfo(name = "garment_ids_json")
    val garmentIdsJson: String,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long,
)
