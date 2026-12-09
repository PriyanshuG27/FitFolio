package com.fitfolio.feature.wardrobe.add

import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.model.CareTagInfo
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
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress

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

enum class CaptureIngestionMode {
    SINGLE_GARMENT,
    OUTFIT_PHOTO,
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
    val selectedFabric: FabricClass = selectedPreset.fabric,
    val selectedFormality: Int,
    val selectedOccasions: Set<OccasionLane>,
    val isVersatileBridge: Boolean,
    val rainSensitive: Boolean,
    val customSubCategory: String = selectedPreset.subCategory,
    val embeddingFp16: ByteArray? = null,
    val autoTagged: Boolean = false,
    val modelStatus: MlModelAvailability = MlModelAvailability.FALLBACK_NO_MODEL,
    val subcategoryConfidence: Float = 0f,
    val subcategoryMargin: Float = 1f,
    val detectedRegionHint: GarmentSlot? = null,
    val careTagInfo: CareTagInfo? = null,
) {
    fun toGarment(nowEpochMs: Long): Garment {
        val resolvedSubCategory = sanitizeGarmentNameInput(customSubCategory)
            .trim()
            .ifBlank { selectedPreset.subCategory }
        val fallbackName = "${selectedPrimaryColor.displayName()} $resolvedSubCategory"
        val safeName = sanitizeGarmentNameInput(name)
            .trim()
            .ifBlank { sanitizeGarmentNameInput(fallbackName).trim() }
            .take(MAX_GARMENT_NAME_LENGTH)
        val safeOccasions = selectedOccasions.ifEmpty { selectedPreset.occasions }
        return Garment(
            id = garmentId,
            name = safeName,
            slot = selectedSlot,
            subCategory = resolvedSubCategory,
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

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DraftGarmentReview) return false
        return garmentId == other.garmentId &&
            imageCutoutPath == other.imageCutoutPath &&
            detectedPrimaryColor == other.detectedPrimaryColor &&
            detectedLightnessTier == other.detectedLightnessTier &&
            top3ColorCandidates == other.top3ColorCandidates &&
            selectedPrimaryColor == other.selectedPrimaryColor &&
            selectedSecondaryColor == other.selectedSecondaryColor &&
            selectedLightnessTier == other.selectedLightnessTier &&
            selectedPreset == other.selectedPreset &&
            availablePresets == other.availablePresets &&
            selectedSlot == other.selectedSlot &&
            name == other.name &&
            hasCustomName == other.hasCustomName &&
            stockCount == other.stockCount &&
            selectedFit == other.selectedFit &&
            selectedPattern == other.selectedPattern &&
            selectedWarmth == other.selectedWarmth &&
            selectedFabric == other.selectedFabric &&
            selectedFormality == other.selectedFormality &&
            selectedOccasions == other.selectedOccasions &&
            isVersatileBridge == other.isVersatileBridge &&
            rainSensitive == other.rainSensitive &&
            customSubCategory == other.customSubCategory &&
            (embeddingFp16 contentEquals other.embeddingFp16) &&
            autoTagged == other.autoTagged &&
            modelStatus == other.modelStatus &&
            subcategoryConfidence == other.subcategoryConfidence &&
            subcategoryMargin == other.subcategoryMargin &&
            detectedRegionHint == other.detectedRegionHint &&
            careTagInfo == other.careTagInfo
    }

    override fun hashCode(): Int {
        var result = garmentId.hashCode()
        result = 31 * result + imageCutoutPath.hashCode()
        result = 31 * result + detectedPrimaryColor.hashCode()
        result = 31 * result + detectedLightnessTier.hashCode()
        result = 31 * result + top3ColorCandidates.hashCode()
        result = 31 * result + selectedPrimaryColor.hashCode()
        result = 31 * result + (selectedSecondaryColor?.hashCode() ?: 0)
        result = 31 * result + selectedLightnessTier.hashCode()
        result = 31 * result + selectedPreset.hashCode()
        result = 31 * result + availablePresets.hashCode()
        result = 31 * result + selectedSlot.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + hasCustomName.hashCode()
        result = 31 * result + stockCount
        result = 31 * result + selectedFit.hashCode()
        result = 31 * result + selectedPattern.hashCode()
        result = 31 * result + selectedWarmth.hashCode()
        result = 31 * result + selectedFabric.hashCode()
        result = 31 * result + selectedFormality
        result = 31 * result + selectedOccasions.hashCode()
        result = 31 * result + isVersatileBridge.hashCode()
        result = 31 * result + rainSensitive.hashCode()
        result = 31 * result + customSubCategory.hashCode()
        result = 31 * result + (embeddingFp16?.contentHashCode() ?: 0)
        result = 31 * result + autoTagged.hashCode()
        result = 31 * result + modelStatus.hashCode()
        result = 31 * result + subcategoryConfidence.hashCode()
        result = 31 * result + subcategoryMargin.hashCode()
        result = 31 * result + (detectedRegionHint?.hashCode() ?: 0)
        result = 31 * result + (careTagInfo?.hashCode() ?: 0)
        return result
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
                selectedSlot = result.suggestedSlot,
                name = autoName,
                hasCustomName = false,
                stockCount = 1,
                selectedFit = result.suggestedFit,
                selectedPattern = result.suggestedPattern,
                selectedWarmth = result.suggestedWarmth,
                selectedFabric = result.suggestedFabric,
                selectedFormality = result.suggestedFormality,
                selectedOccasions = result.suggestedOccasions,
                isVersatileBridge = result.suggestedVersatileBridge,
                rainSensitive = result.suggestedRainSensitive,
                customSubCategory = preset.subCategory,
                embeddingFp16 = result.embeddingFp16,
                autoTagged = result.autoTagged,
                modelStatus = result.modelStatus,
                subcategoryConfidence = result.subcategoryConfidence,
                subcategoryMargin = result.subcategoryMargin,
                detectedRegionHint = result.detectedRegionHint,
            )
        }
    }
}

data class AddGarmentUiState(
    val stage: AddGarmentStage = AddGarmentStage.CAPTURE_OR_PICK,
    val captureMode: CaptureIngestionMode = CaptureIngestionMode.SINGLE_GARMENT,
    val cameraPermission: CameraPermissionState = CameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val processingCount: Int = 0,
    val reviewQueue: List<DraftGarmentReview> = emptyList(),
    val currentReviewIndex: Int = 0,
    val isOutfitSplitResult: Boolean = false,
    val savedCount: Int = 0,
    val isSaving: Boolean = false,
    val showMoreAttributes: Boolean = false,
    val modelsStatus: MlModelsStatus = MlModelsStatus(),
    val edgeAiAvailable: Boolean = false,
    val isRunningEdgeAiTagFallback: Boolean = false,
    val edgeAiTagNotice: String? = null,
    val batchProgress: BatchIngestionProgress = BatchIngestionProgress(),
    val batchNotice: String? = null,
    val isScanningCareTag: Boolean = false,
    val careTagNotice: String? = null,
    val speechAvailable: Boolean = false,
    val speechStatus: AtelierSpeechStatus = AtelierSpeechStatus(),
    val errorMessage: String? = null,
) {
    val currentDraft: DraftGarmentReview?
        get() = reviewQueue.getOrNull(currentReviewIndex)
}

internal const val MAX_GARMENT_NAME_LENGTH = 80

internal fun sanitizeGarmentNameInput(raw: String): String =
    raw.filterNot { it.isISOControl() }.take(MAX_GARMENT_NAME_LENGTH)
