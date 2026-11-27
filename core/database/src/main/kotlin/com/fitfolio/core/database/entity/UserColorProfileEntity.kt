package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource

/**
 * Room 3 representation of the `user_color_profile` table (Doc 05 Section 3).
 */
@Entity(tableName = "user_color_profile")
data class UserColorProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "color_bucket")
    val colorBucket: ColorBucket,
    @ColumnInfo(name = "face_modifier", defaultValue = "0.0")
    val faceModifier: Double = 0.0,
    @ColumnInfo(name = "source")
    val source: ColorProfileSource,
)
