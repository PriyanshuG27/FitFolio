package com.fitfolio.core.ml.ingestion

import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier

enum class MlModelAvailability {
    READY_AUTO_TAGGED,
    FALLBACK_NO_MODEL,
    FALLBACK_INFERENCE_ERROR,
}

/**
 * Output of the sequential capture, segmentation, EXIF-stripped WebP persistence,
 * CIELAB 20-color extraction, and Phase 2 `Marqo-FashionSigLIP` auto-tagging pipeline.
 */
data class IngestionResult(
    val garmentId: String,
    val imageCutoutPath: String,
    val primaryColor: ColorBucket,
    val secondaryColor: ColorBucket?,
    val top3ColorCandidates: List<ColorBucket>,
    val lightnessTier: LightnessTier,
    val suggestedPreset: CategoryDefault,
    val availablePresets: List<CategoryDefault> = CategoryDefaults.all,
    val embeddingFp16: ByteArray? = null,
    val suggestedPattern: GarmentPattern = GarmentPattern.SOLID,
    val suggestedFabric: FabricClass = suggestedPreset.fabric,
    val suggestedFit: GarmentFit = suggestedPreset.fit,
    val suggestedSlot: GarmentSlot = suggestedPreset.slot,
    val suggestedFormality: Int = suggestedPreset.formality,
    val suggestedWarmth: WarmthTier = suggestedPreset.warmth,
    val suggestedOccasions: Set<OccasionLane> = suggestedPreset.occasions,
    val suggestedVersatileBridge: Boolean = suggestedPreset.isVersatileBridge,
    val suggestedRainSensitive: Boolean = suggestedPreset.rainSensitive,
    val autoTagged: Boolean = false,
    val subcategoryConfidence: Float = 0f,
    val subcategoryMargin: Float = 1f,
    val modelStatus: MlModelAvailability = MlModelAvailability.FALLBACK_NO_MODEL,
    val detectedRegionHint: GarmentSlot? = null,
) {
    /**
     * Converts this ingestion output + 1-tap UI overrides into a persistable [Garment].
     */
    fun toDraftGarment(
        preset: CategoryDefault = suggestedPreset,
        name: String = "${primaryColor.displayLabel()} ${preset.subCategory}",
        primaryColorOverride: ColorBucket = primaryColor,
        secondaryColorOverride: ColorBucket? = secondaryColor,
        lightnessOverride: LightnessTier = if (primaryColorOverride == primaryColor) {
            lightnessTier
        } else {
            primaryColorOverride.defaultLightness
        },
        stockCount: Int = 1,
        nowEpochMs: Long = System.currentTimeMillis(),
        isDraft: Boolean = false,
    ): Garment {
        val useSuggestedOverrides = preset == suggestedPreset && autoTagged
        return Garment(
            id = garmentId,
            name = name.trim().ifBlank { preset.subCategory },
            slot = if (useSuggestedOverrides) suggestedSlot else preset.slot,
            subCategory = preset.subCategory,
            primaryColor = primaryColorOverride,
            lightnessTier = lightnessOverride,
            formality = if (useSuggestedOverrides) suggestedFormality else preset.formality,
            fit = if (useSuggestedOverrides) suggestedFit else preset.fit,
            pattern = suggestedPattern,
            fabric = if (useSuggestedOverrides) suggestedFabric else preset.fabric,
            warmth = if (useSuggestedOverrides) suggestedWarmth else preset.warmth,
            occasions = if (useSuggestedOverrides) suggestedOccasions else preset.occasions,
            secondaryColor = secondaryColorOverride,
            isVersatileBridge = if (useSuggestedOverrides) suggestedVersatileBridge else preset.isVersatileBridge,
            rainSensitive = if (useSuggestedOverrides) suggestedRainSensitive else preset.rainSensitive,
            imageCutoutPath = imageCutoutPath,
            stockCount = stockCount.coerceIn(1, MAX_STOCK_COUNT),
            wearsSinceWash = 0,
            wearLimit = preset.wearLimit,
            cooldownUntilEpochMs = 0L,
            isAvailable = true,
            inLaundry = false,
            totalWears = 0,
            createdAtEpochMs = nowEpochMs,
            isDraft = isDraft,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IngestionResult) return false
        return garmentId == other.garmentId &&
            imageCutoutPath == other.imageCutoutPath &&
            primaryColor == other.primaryColor &&
            secondaryColor == other.secondaryColor &&
            top3ColorCandidates == other.top3ColorCandidates &&
            lightnessTier == other.lightnessTier &&
            suggestedPreset == other.suggestedPreset &&
            availablePresets == other.availablePresets &&
            (embeddingFp16 contentEquals other.embeddingFp16) &&
            suggestedPattern == other.suggestedPattern &&
            suggestedFabric == other.suggestedFabric &&
            suggestedFit == other.suggestedFit &&
            suggestedSlot == other.suggestedSlot &&
            suggestedFormality == other.suggestedFormality &&
            suggestedWarmth == other.suggestedWarmth &&
            suggestedOccasions == other.suggestedOccasions &&
            suggestedVersatileBridge == other.suggestedVersatileBridge &&
            suggestedRainSensitive == other.suggestedRainSensitive &&
            autoTagged == other.autoTagged &&
            subcategoryConfidence == other.subcategoryConfidence &&
            subcategoryMargin == other.subcategoryMargin &&
            modelStatus == other.modelStatus &&
            detectedRegionHint == other.detectedRegionHint
    }

    override fun hashCode(): Int {
        var result = garmentId.hashCode()
        result = 31 * result + imageCutoutPath.hashCode()
        result = 31 * result + primaryColor.hashCode()
        result = 31 * result + (secondaryColor?.hashCode() ?: 0)
        result = 31 * result + top3ColorCandidates.hashCode()
        result = 31 * result + lightnessTier.hashCode()
        result = 31 * result + suggestedPreset.hashCode()
        result = 31 * result + availablePresets.hashCode()
        result = 31 * result + (embeddingFp16?.contentHashCode() ?: 0)
        result = 31 * result + suggestedPattern.hashCode()
        result = 31 * result + suggestedFabric.hashCode()
        result = 31 * result + suggestedFit.hashCode()
        result = 31 * result + suggestedSlot.hashCode()
        result = 31 * result + suggestedFormality
        result = 31 * result + suggestedWarmth.hashCode()
        result = 31 * result + suggestedOccasions.hashCode()
        result = 31 * result + suggestedVersatileBridge.hashCode()
        result = 31 * result + suggestedRainSensitive.hashCode()
        result = 31 * result + autoTagged.hashCode()
        result = 31 * result + subcategoryConfidence.hashCode()
        result = 31 * result + subcategoryMargin.hashCode()
        result = 31 * result + modelStatus.hashCode()
        result = 31 * result + (detectedRegionHint?.hashCode() ?: 0)
        return result
    }

    companion object {
        const val MAX_STOCK_COUNT = 10
    }
}

/**
 * Ephemeral in-memory garment analysis for the Store Rack Scanner ("Should I Buy This?").
 * Never persists any image into `filesDir/cutouts/`.
 */
data class EphemeralGarmentAnalysis(
    val primaryColor: ColorBucket,
    val secondaryColor: ColorBucket?,
    val top3ColorCandidates: List<ColorBucket>,
    val lightnessTier: LightnessTier,
    val suggestedPreset: CategoryDefault,
    val availablePresets: List<CategoryDefault> = CategoryDefaults.all,
    val embeddingFp16: ByteArray? = null,
    val normalizedEmbedding: FloatArray? = null,
    val suggestedPattern: GarmentPattern = GarmentPattern.SOLID,
    val suggestedFabric: FabricClass = suggestedPreset.fabric,
    val suggestedFit: GarmentFit = suggestedPreset.fit,
    val suggestedSlot: GarmentSlot = suggestedPreset.slot,
    val suggestedFormality: Int = suggestedPreset.formality,
    val suggestedWarmth: WarmthTier = suggestedPreset.warmth,
    val suggestedOccasions: Set<OccasionLane> = suggestedPreset.occasions,
    val suggestedVersatileBridge: Boolean = suggestedPreset.isVersatileBridge,
    val suggestedRainSensitive: Boolean = suggestedPreset.rainSensitive,
    val autoTagged: Boolean = false,
    val subcategoryConfidence: Float = 0f,
    val subcategoryMargin: Float = 1f,
    val modelStatus: MlModelAvailability = MlModelAvailability.FALLBACK_NO_MODEL,
    val previewCutoutWebpBytes: ByteArray? = null,
) {
    fun toCandidateGarment(
        id: String = "scanner_candidate",
        preset: CategoryDefault = suggestedPreset,
        primaryColorOverride: ColorBucket = primaryColor,
        secondaryColorOverride: ColorBucket? = secondaryColor,
        lightnessOverride: LightnessTier = if (primaryColorOverride == primaryColor) {
            lightnessTier
        } else {
            primaryColorOverride.defaultLightness
        },
        patternOverride: GarmentPattern = suggestedPattern,
        fabricOverride: FabricClass = if (preset == suggestedPreset && autoTagged) suggestedFabric else preset.fabric,
        fitOverride: GarmentFit = if (preset == suggestedPreset && autoTagged) suggestedFit else preset.fit,
        formalityOverride: Int = if (preset == suggestedPreset && autoTagged) suggestedFormality else preset.formality,
        warmthOverride: WarmthTier = if (preset == suggestedPreset && autoTagged) suggestedWarmth else preset.warmth,
        occasionsOverride: Set<OccasionLane> = if (preset == suggestedPreset && autoTagged) suggestedOccasions else preset.occasions,
    ): Garment = Garment(
        id = id,
        name = "${primaryColorOverride.displayLabel()} ${preset.subCategory}",
        slot = preset.slot,
        subCategory = preset.subCategory,
        primaryColor = primaryColorOverride,
        lightnessTier = lightnessOverride,
        formality = formalityOverride.coerceIn(1, 5),
        fit = fitOverride,
        pattern = patternOverride,
        fabric = fabricOverride,
        warmth = warmthOverride,
        occasions = occasionsOverride.ifEmpty { preset.occasions },
        secondaryColor = secondaryColorOverride,
        isVersatileBridge = preset.isVersatileBridge,
        rainSensitive = preset.rainSensitive ||
            (preset.slot == GarmentSlot.FOOTWEAR &&
                (fabricOverride == FabricClass.LEATHER_SUEDE || fabricOverride == FabricClass.CANVAS)),
        imageCutoutPath = "",
        stockCount = 1,
        wearLimit = preset.wearLimit,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EphemeralGarmentAnalysis) return false
        return primaryColor == other.primaryColor &&
            secondaryColor == other.secondaryColor &&
            top3ColorCandidates == other.top3ColorCandidates &&
            lightnessTier == other.lightnessTier &&
            suggestedPreset == other.suggestedPreset &&
            availablePresets == other.availablePresets &&
            (embeddingFp16 contentEquals other.embeddingFp16) &&
            (normalizedEmbedding contentEquals other.normalizedEmbedding) &&
            suggestedPattern == other.suggestedPattern &&
            suggestedFabric == other.suggestedFabric &&
            suggestedFit == other.suggestedFit &&
            suggestedSlot == other.suggestedSlot &&
            suggestedFormality == other.suggestedFormality &&
            suggestedWarmth == other.suggestedWarmth &&
            suggestedOccasions == other.suggestedOccasions &&
            suggestedVersatileBridge == other.suggestedVersatileBridge &&
            suggestedRainSensitive == other.suggestedRainSensitive &&
            autoTagged == other.autoTagged &&
            subcategoryConfidence == other.subcategoryConfidence &&
            subcategoryMargin == other.subcategoryMargin &&
            modelStatus == other.modelStatus &&
            (previewCutoutWebpBytes contentEquals other.previewCutoutWebpBytes)
    }

    override fun hashCode(): Int {
        var result = primaryColor.hashCode()
        result = 31 * result + (secondaryColor?.hashCode() ?: 0)
        result = 31 * result + top3ColorCandidates.hashCode()
        result = 31 * result + lightnessTier.hashCode()
        result = 31 * result + suggestedPreset.hashCode()
        result = 31 * result + availablePresets.hashCode()
        result = 31 * result + (embeddingFp16?.contentHashCode() ?: 0)
        result = 31 * result + (normalizedEmbedding?.contentHashCode() ?: 0)
        result = 31 * result + suggestedPattern.hashCode()
        result = 31 * result + suggestedFabric.hashCode()
        result = 31 * result + suggestedFit.hashCode()
        result = 31 * result + suggestedSlot.hashCode()
        result = 31 * result + suggestedFormality
        result = 31 * result + suggestedWarmth.hashCode()
        result = 31 * result + suggestedOccasions.hashCode()
        result = 31 * result + suggestedVersatileBridge.hashCode()
        result = 31 * result + suggestedRainSensitive.hashCode()
        result = 31 * result + autoTagged.hashCode()
        result = 31 * result + subcategoryConfidence.hashCode()
        result = 31 * result + subcategoryMargin.hashCode()
        result = 31 * result + modelStatus.hashCode()
        result = 31 * result + (previewCutoutWebpBytes?.contentHashCode() ?: 0)
        return result
    }
}

class GarmentIngestionException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

private fun ColorBucket.displayLabel(): String =
    name.split('_').joinToString(" ") { part ->
        part.lowercase().replaceFirstChar { it.uppercase() }
    }
