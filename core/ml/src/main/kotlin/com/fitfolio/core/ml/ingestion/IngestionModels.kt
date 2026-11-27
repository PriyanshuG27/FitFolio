package com.fitfolio.core.ml.ingestion

import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.LightnessTier

/**
 * Output of the Layer 1 sequential capture, segmentation, EXIF-stripped WebP persistence,
 * and CIELAB 20-color extraction pipeline.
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
    ): Garment = Garment(
        id = garmentId,
        name = name.trim().ifBlank { preset.subCategory },
        slot = preset.slot,
        subCategory = preset.subCategory,
        primaryColor = primaryColorOverride,
        lightnessTier = lightnessOverride,
        formality = preset.formality,
        fit = preset.fit,
        pattern = com.fitfolio.core.model.GarmentPattern.SOLID,
        fabric = preset.fabric,
        warmth = preset.warmth,
        occasions = preset.occasions,
        secondaryColor = secondaryColorOverride,
        isVersatileBridge = preset.isVersatileBridge,
        rainSensitive = preset.rainSensitive,
        imageCutoutPath = imageCutoutPath,
        stockCount = stockCount.coerceIn(1, MAX_STOCK_COUNT),
        wearsSinceWash = 0,
        wearLimit = preset.wearLimit,
        cooldownUntilEpochMs = 0L,
        isAvailable = true,
        inLaundry = false,
        totalWears = 0,
        createdAtEpochMs = nowEpochMs,
    )

    companion object {
        const val MAX_STOCK_COUNT = 10
    }
}

class GarmentIngestionException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

private fun ColorBucket.displayLabel(): String =
    name.split('_').joinToString(" ") { part ->
        part.lowercase().replaceFirstChar { it.uppercase() }
    }
