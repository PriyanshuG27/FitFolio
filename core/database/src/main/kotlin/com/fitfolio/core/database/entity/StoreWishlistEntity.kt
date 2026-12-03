package com.fitfolio.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.WarmthTier

/**
 * Room 3 representation of the `store_wishlist` table (Schema v5).
 */
@Entity(tableName = "store_wishlist")
data class StoreWishlistEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "slot")
    val slot: GarmentSlot,
    @ColumnInfo(name = "sub_category")
    val subCategory: String,
    @ColumnInfo(name = "primary_color")
    val primaryColor: ColorBucket,
    @ColumnInfo(name = "lightness_tier")
    val lightnessTier: LightnessTier,
    @ColumnInfo(name = "formality_level")
    val formalityLevel: Int,
    @ColumnInfo(name = "warmth_tier")
    val warmthTier: WarmthTier,
    @ColumnInfo(name = "fit")
    val fit: GarmentFit,
    @ColumnInfo(name = "fabric")
    val fabric: FabricClass,
    @ColumnInfo(name = "occasions_json")
    val occasionsJson: String,
    @ColumnInfo(name = "cutout_path")
    val cutoutPath: String,
    @ColumnInfo(name = "embedding_fp16")
    val embeddingFp16: ByteArray,
    @ColumnInfo(name = "price_note")
    val priceNote: String? = null,
    @ColumnInfo(name = "brand_note")
    val brandNote: String? = null,
    @ColumnInfo(name = "added_epoch_ms")
    val addedEpochMs: Long,
    @ColumnInfo(name = "last_versatility_pct")
    val lastVersatilityPct: Int,
    @ColumnInfo(name = "last_new_outfits_count")
    val lastNewOutfitsCount: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StoreWishlistEntity) return false
        return id == other.id &&
            slot == other.slot &&
            subCategory == other.subCategory &&
            primaryColor == other.primaryColor &&
            lightnessTier == other.lightnessTier &&
            formalityLevel == other.formalityLevel &&
            warmthTier == other.warmthTier &&
            fit == other.fit &&
            fabric == other.fabric &&
            occasionsJson == other.occasionsJson &&
            cutoutPath == other.cutoutPath &&
            embeddingFp16.contentEquals(other.embeddingFp16) &&
            priceNote == other.priceNote &&
            brandNote == other.brandNote &&
            addedEpochMs == other.addedEpochMs &&
            lastVersatilityPct == other.lastVersatilityPct &&
            lastNewOutfitsCount == other.lastNewOutfitsCount
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + slot.hashCode()
        result = 31 * result + subCategory.hashCode()
        result = 31 * result + primaryColor.hashCode()
        result = 31 * result + lightnessTier.hashCode()
        result = 31 * result + formalityLevel
        result = 31 * result + warmthTier.hashCode()
        result = 31 * result + fit.hashCode()
        result = 31 * result + fabric.hashCode()
        result = 31 * result + occasionsJson.hashCode()
        result = 31 * result + cutoutPath.hashCode()
        result = 31 * result + embeddingFp16.contentHashCode()
        result = 31 * result + (priceNote?.hashCode() ?: 0)
        result = 31 * result + (brandNote?.hashCode() ?: 0)
        result = 31 * result + addedEpochMs.hashCode()
        result = 31 * result + lastVersatilityPct
        result = 31 * result + lastNewOutfitsCount
        return result
    }
}
