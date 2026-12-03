package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.WarmthTier

/**
 * Room 3 representation of the `garments` table (Doc 05 Section 3).
 */
@Entity(
    tableName = "garments",
    indices = [
        Index(value = ["slot", "is_available", "cooldown_until_epoch"]),
        Index(value = ["is_draft"]),
    ],
)
data class GarmentEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "image_cutout_path")
    val imageCutoutPath: String,
    @ColumnInfo(name = "slot")
    val slot: GarmentSlot,
    @ColumnInfo(name = "subcategory")
    val subcategory: String,
    @ColumnInfo(name = "primary_color")
    val primaryColor: ColorBucket,
    @ColumnInfo(name = "secondary_color")
    val secondaryColor: ColorBucket? = null,
    @ColumnInfo(name = "lightness_tier")
    val lightnessTier: LightnessTier,
    @ColumnInfo(name = "is_neutral")
    val isNeutral: Boolean,
    @ColumnInfo(name = "is_denim")
    val isDenim: Boolean,
    @ColumnInfo(name = "formality")
    val formality: Int,
    @ColumnInfo(name = "is_versatile_bridge", defaultValue = "0")
    val isVersatileBridge: Boolean = false,
    @ColumnInfo(name = "fit")
    val fit: GarmentFit,
    @ColumnInfo(name = "pattern")
    val pattern: GarmentPattern,
    @ColumnInfo(name = "fabric")
    val fabric: FabricClass,
    @ColumnInfo(name = "warmth")
    val warmth: WarmthTier,
    @ColumnInfo(name = "rain_sensitive", defaultValue = "0")
    val rainSensitive: Boolean = false,
    @ColumnInfo(name = "lanes_bitmask")
    val lanesBitmask: Int,
    @ColumnInfo(name = "stock_count", defaultValue = "1")
    val stockCount: Int = 1,
    @ColumnInfo(name = "embedding_fp16")
    val embeddingFp16: ByteArray? = null,
    @ColumnInfo(name = "wears_since_wash", defaultValue = "0")
    val wearsSinceWash: Int = 0,
    @ColumnInfo(name = "wear_limit", defaultValue = "1")
    val wearLimit: Int = 1,
    @ColumnInfo(name = "cooldown_until_epoch", defaultValue = "0")
    val cooldownUntilEpochMs: Long = 0L,
    @ColumnInfo(name = "is_available", defaultValue = "1")
    val isAvailable: Boolean = true,
    @ColumnInfo(name = "total_wears", defaultValue = "0")
    val totalWears: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "mannequin_offset_x", defaultValue = "0.0")
    val mannequinOffsetX: Float = 0f,
    @ColumnInfo(name = "mannequin_offset_y", defaultValue = "0.0")
    val mannequinOffsetY: Float = 0f,
    @ColumnInfo(name = "mannequin_scale", defaultValue = "1.0")
    val mannequinScale: Float = 1f,
    @ColumnInfo(name = "mannequin_rotation_deg", defaultValue = "0.0")
    val mannequinRotationDeg: Float = 0f,
    @ColumnInfo(name = "is_draft", defaultValue = "0")
    val isDraft: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Garment id must not be blank" }
        require(formality in 1..5) { "formality must be in 1..5, got $formality" }
        require(stockCount >= 1) { "stockCount must be >= 1, got $stockCount" }
        require(wearsSinceWash >= 0) { "wearsSinceWash must be >= 0, got $wearsSinceWash" }
        require(wearLimit >= 0) { "wearLimit must be >= 0, got $wearLimit" }
        require(totalWears >= 0) { "totalWears must be >= 0, got $totalWears" }
        require(
            mannequinOffsetX.isFinite() &&
                mannequinOffsetX in MannequinAnchorOffset.MIN_OFFSET..MannequinAnchorOffset.MAX_OFFSET,
        ) {
            "mannequinOffsetX must be finite and in [${MannequinAnchorOffset.MIN_OFFSET}, ${MannequinAnchorOffset.MAX_OFFSET}], got $mannequinOffsetX"
        }
        require(
            mannequinOffsetY.isFinite() &&
                mannequinOffsetY in MannequinAnchorOffset.MIN_OFFSET..MannequinAnchorOffset.MAX_OFFSET,
        ) {
            "mannequinOffsetY must be finite and in [${MannequinAnchorOffset.MIN_OFFSET}, ${MannequinAnchorOffset.MAX_OFFSET}], got $mannequinOffsetY"
        }
        require(
            mannequinScale.isFinite() &&
                mannequinScale in MannequinAnchorOffset.MIN_SCALE..MannequinAnchorOffset.MAX_SCALE,
        ) {
            "mannequinScale must be finite and in [${MannequinAnchorOffset.MIN_SCALE}, ${MannequinAnchorOffset.MAX_SCALE}], got $mannequinScale"
        }
        require(
            mannequinRotationDeg.isFinite() &&
                mannequinRotationDeg in MannequinAnchorOffset.MIN_ROTATION..MannequinAnchorOffset.MAX_ROTATION,
        ) {
            "mannequinRotationDeg must be finite and in [${MannequinAnchorOffset.MIN_ROTATION}, ${MannequinAnchorOffset.MAX_ROTATION}], got $mannequinRotationDeg"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GarmentEntity) return false
        return id == other.id &&
            name == other.name &&
            imageCutoutPath == other.imageCutoutPath &&
            slot == other.slot &&
            subcategory == other.subcategory &&
            primaryColor == other.primaryColor &&
            secondaryColor == other.secondaryColor &&
            lightnessTier == other.lightnessTier &&
            isNeutral == other.isNeutral &&
            isDenim == other.isDenim &&
            formality == other.formality &&
            isVersatileBridge == other.isVersatileBridge &&
            fit == other.fit &&
            pattern == other.pattern &&
            fabric == other.fabric &&
            warmth == other.warmth &&
            rainSensitive == other.rainSensitive &&
            lanesBitmask == other.lanesBitmask &&
            stockCount == other.stockCount &&
            embeddingFp16.contentEqualsNullable(other.embeddingFp16) &&
            wearsSinceWash == other.wearsSinceWash &&
            wearLimit == other.wearLimit &&
            cooldownUntilEpochMs == other.cooldownUntilEpochMs &&
            isAvailable == other.isAvailable &&
            totalWears == other.totalWears &&
            createdAtEpochMs == other.createdAtEpochMs &&
            mannequinOffsetX.compareTo(other.mannequinOffsetX) == 0 &&
            mannequinOffsetY.compareTo(other.mannequinOffsetY) == 0 &&
            mannequinScale.compareTo(other.mannequinScale) == 0 &&
            mannequinRotationDeg.compareTo(other.mannequinRotationDeg) == 0 &&
            isDraft == other.isDraft
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + imageCutoutPath.hashCode()
        result = 31 * result + slot.hashCode()
        result = 31 * result + subcategory.hashCode()
        result = 31 * result + primaryColor.hashCode()
        result = 31 * result + (secondaryColor?.hashCode() ?: 0)
        result = 31 * result + lightnessTier.hashCode()
        result = 31 * result + isNeutral.hashCode()
        result = 31 * result + isDenim.hashCode()
        result = 31 * result + formality
        result = 31 * result + isVersatileBridge.hashCode()
        result = 31 * result + fit.hashCode()
        result = 31 * result + pattern.hashCode()
        result = 31 * result + fabric.hashCode()
        result = 31 * result + warmth.hashCode()
        result = 31 * result + rainSensitive.hashCode()
        result = 31 * result + lanesBitmask
        result = 31 * result + stockCount
        result = 31 * result + (embeddingFp16?.contentHashCode() ?: 0)
        result = 31 * result + wearsSinceWash
        result = 31 * result + wearLimit
        result = 31 * result + cooldownUntilEpochMs.hashCode()
        result = 31 * result + isAvailable.hashCode()
        result = 31 * result + totalWears
        result = 31 * result + createdAtEpochMs.hashCode()
        result = 31 * result + mannequinOffsetX.hashCode()
        result = 31 * result + mannequinOffsetY.hashCode()
        result = 31 * result + mannequinScale.hashCode()
        result = 31 * result + mannequinRotationDeg.hashCode()
        result = 31 * result + isDraft.hashCode()
        return result
    }
}

private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean = when {
    this === other -> true
    this == null || other == null -> false
    else -> this.contentEquals(other)
}

/**
 * Lightweight projection omitting the 1.5 KB `embedding_fp16` BLOB for hot-path daily scoring.
 */
data class GarmentRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "image_cutout_path") val imageCutoutPath: String,
    @ColumnInfo(name = "slot") val slot: GarmentSlot,
    @ColumnInfo(name = "subcategory") val subcategory: String,
    @ColumnInfo(name = "primary_color") val primaryColor: ColorBucket,
    @ColumnInfo(name = "secondary_color") val secondaryColor: ColorBucket?,
    @ColumnInfo(name = "lightness_tier") val lightnessTier: LightnessTier,
    @ColumnInfo(name = "is_neutral") val isNeutral: Boolean,
    @ColumnInfo(name = "is_denim") val isDenim: Boolean,
    @ColumnInfo(name = "formality") val formality: Int,
    @ColumnInfo(name = "is_versatile_bridge") val isVersatileBridge: Boolean,
    @ColumnInfo(name = "fit") val fit: GarmentFit,
    @ColumnInfo(name = "pattern") val pattern: GarmentPattern,
    @ColumnInfo(name = "fabric") val fabric: FabricClass,
    @ColumnInfo(name = "warmth") val warmth: WarmthTier,
    @ColumnInfo(name = "rain_sensitive") val rainSensitive: Boolean,
    @ColumnInfo(name = "lanes_bitmask") val lanesBitmask: Int,
    @ColumnInfo(name = "stock_count") val stockCount: Int,
    @ColumnInfo(name = "wears_since_wash") val wearsSinceWash: Int,
    @ColumnInfo(name = "wear_limit") val wearLimit: Int,
    @ColumnInfo(name = "cooldown_until_epoch") val cooldownUntilEpochMs: Long,
    @ColumnInfo(name = "is_available") val isAvailable: Boolean,
    @ColumnInfo(name = "total_wears") val totalWears: Int,
    @ColumnInfo(name = "created_at") val createdAtEpochMs: Long,
    @ColumnInfo(name = "mannequin_offset_x") val mannequinOffsetX: Float = 0f,
    @ColumnInfo(name = "mannequin_offset_y") val mannequinOffsetY: Float = 0f,
    @ColumnInfo(name = "mannequin_scale") val mannequinScale: Float = 1f,
    @ColumnInfo(name = "mannequin_rotation_deg") val mannequinRotationDeg: Float = 0f,
    @ColumnInfo(name = "is_draft") val isDraft: Boolean = false,
)

/**
 * Projection fetching only garment IDs and cached 768-dim float16 embeddings (1536 bytes).
 */
data class GarmentEmbeddingRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "embedding_fp16") val embeddingFp16: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GarmentEmbeddingRow) return false
        return id == other.id && embeddingFp16.contentEquals(other.embeddingFp16)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + embeddingFp16.contentHashCode()
        return result
    }
}
