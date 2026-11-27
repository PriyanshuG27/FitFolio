package com.fitfolio.feature.wardrobe.add

import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.components.displayName

enum class CameraPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED,
}

enum class AddGarmentStage {
    CAPTURE_OR_PICK,
    PROCESSING,
    REVIEW,
}

/**
 * Editable draft state for a single segmented garment prior to saving in Room.
 */
data class DraftGarmentReview(
    val garmentId: String,
    val imageCutoutPath: String,
    val detectedPrimaryColor: ColorBucket,
    val detectedLightnessTier: LightnessTier,
    val top3ColorCandidates: List<ColorBucket>,
    val selectedPrimaryColor: ColorBucket,
    val selectedSecondaryColor: ColorBucket?,
    val selectedLightnessTier: LightnessTier,
    val selectedPreset: CategoryDefault,
    val availablePresets: List<CategoryDefault>,
    val selectedSlot: GarmentSlot,
    val name: String,
    val hasCustomName: Boolean,
    val stockCount: Int,
    val selectedFit: GarmentFit,
    val selectedPattern: GarmentPattern,
    val selectedWarmth: WarmthTier,
    val selectedFabric: FabricClass,
    val selectedFormality: Int,
    val selectedOccasions: Set<OccasionLane>,
    val isVersatileBridge: Boolean,
    val rainSensitive: Boolean,
) {
    fun toGarment(nowEpochMs: Long): Garment {
        val fallbackName = "${selectedPrimaryColor.displayName()} ${selectedPreset.subCategory}"
        val safeName = sanitizeGarmentNameInput(name)
            .trim()
            .ifBlank { sanitizeGarmentNameInput(fallbackName).trim() }
            .take(MAX_GARMENT_NAME_LENGTH)
        val safeOccasions = selectedOccasions.ifEmpty { selectedPreset.occasions }
        return Garment(
            id = garmentId,
            name = safeName,
            slot = selectedSlot,
            subCategory = selectedPreset.subCategory,
            primaryColor = selectedPrimaryColor,
            lightnessTier = selectedLightnessTier,
            formality = selectedFormality.coerceIn(1, 5),
            fit = selectedFit,
            pattern = selectedPattern,
            fabric = selectedFabric,
            warmth = selectedWarmth,
            occasions = safeOccasions,
            secondaryColor = selectedSecondaryColor,
            isVersatileBridge = isVersatileBridge,
            rainSensitive = rainSensitive,
            imageCutoutPath = imageCutoutPath,
            stockCount = stockCount.coerceIn(1, IngestionResult.MAX_STOCK_COUNT),
            wearsSinceWash = 0,
            wearLimit = selectedPreset.wearLimit,
            cooldownUntilEpochMs = 0L,
            isAvailable = true,
            inLaundry = false,
            totalWears = 0,
            createdAtEpochMs = nowEpochMs,
        )
    }

    companion object {
        fun fromIngestionResult(result: IngestionResult): DraftGarmentReview {
            val preset = result.suggestedPreset
            val autoName = sanitizeGarmentNameInput(
                "${result.primaryColor.displayName()} ${preset.subCategory}",
            )
            return DraftGarmentReview(
                garmentId = result.garmentId,
                imageCutoutPath = result.imageCutoutPath,
                detectedPrimaryColor = result.primaryColor,
                detectedLightnessTier = result.lightnessTier,
                top3ColorCandidates = result.top3ColorCandidates,
                selectedPrimaryColor = result.primaryColor,
                selectedSecondaryColor = result.secondaryColor,
                selectedLightnessTier = result.lightnessTier,
                selectedPreset = preset,
                availablePresets = result.availablePresets,
                selectedSlot = preset.slot,
                name = autoName,
                hasCustomName = false,
                stockCount = 1,
                selectedFit = preset.fit,
                selectedPattern = GarmentPattern.SOLID,
                selectedWarmth = preset.warmth,
                selectedFabric = preset.fabric,
                selectedFormality = preset.formality,
                selectedOccasions = preset.occasions,
                isVersatileBridge = preset.isVersatileBridge,
                rainSensitive = preset.rainSensitive,
            )
        }
    }
}

data class AddGarmentUiState(
    val stage: AddGarmentStage = AddGarmentStage.CAPTURE_OR_PICK,
    val cameraPermission: CameraPermissionState = CameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val processingCount: Int = 0,
    val reviewQueue: List<DraftGarmentReview> = emptyList(),
    val currentReviewIndex: Int = 0,
    val savedCount: Int = 0,
    val isSaving: Boolean = false,
    val showMoreAttributes: Boolean = false,
    val errorMessage: String? = null,
) {
    val currentDraft: DraftGarmentReview?
        get() = reviewQueue.getOrNull(currentReviewIndex)
}

internal const val MAX_GARMENT_NAME_LENGTH = 80

internal fun sanitizeGarmentNameInput(raw: String): String =
    raw.filterNot { it.isISOControl() }.take(MAX_GARMENT_NAME_LENGTH)
