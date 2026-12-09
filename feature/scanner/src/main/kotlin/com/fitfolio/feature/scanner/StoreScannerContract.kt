package com.fitfolio.feature.scanner

import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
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
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.displayName

enum class ScannerCameraPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED,
}

enum class StoreScannerStage {
    CAPTURE,
    ANALYZING,
    REPORT,
}

enum class StoreScannerTab {
    SCAN,
    MIRROR_CHECK,
    WISHLIST,
}

enum class MirrorCheckStage {
    PREVIEW_FRAMING,
    ANALYZING,
    RESULT,
}

data class MirrorFramingAssessment(
    val isFullBodyVisible: Boolean = false,
    val confidence: Float = 0f,
    val message: String = "",
)

/**
 * Pure-Kotlin 800 ms stillness state machine for Live Mirror Outfit Check auto-capture.
 * Resets immediately whenever full-body framing drops or motion exceeds [DEFAULT_MAX_MOTION_DELTA].
 */
data class MirrorStillnessState(
    val isFullBodyVisible: Boolean = false,
    val framingConfidence: Float = 0f,
    val framingMessage: String = DEFAULT_FRAMING_HINT,
    val holdStartEpochMs: Long? = null,
    val elapsedStillMs: Long = 0L,
    val triggeredAtEpochMs: Long? = null,
    val requiredHoldMs: Long = DEFAULT_REQUIRED_HOLD_MS,
) {
    val progress: Float
        get() = if (requiredHoldMs <= 0L) {
            if (isFullBodyVisible) 1f else 0f
        } else {
            (elapsedStillMs.toFloat() / requiredHoldMs.toFloat()).coerceIn(0f, 1f)
        }

    val shouldTriggerCapture: Boolean
        get() = isFullBodyVisible && elapsedStillMs >= requiredHoldMs && triggeredAtEpochMs != null

    companion object {
        const val DEFAULT_REQUIRED_HOLD_MS: Long = 800L
        const val DEFAULT_MAX_MOTION_DELTA: Float = 0.08f
        const val DEFAULT_FRAMING_HINT: String = "Step back so head to ankles are visible"
    }
}

object MirrorStillnessTracker {
    fun onFramingTick(
        current: MirrorStillnessState,
        isFullBodyVisible: Boolean,
        confidence: Float,
        motionDelta: Float = 0f,
        nowEpochMs: Long,
        message: String = "",
        maxMotionDelta: Float = MirrorStillnessState.DEFAULT_MAX_MOTION_DELTA,
    ): MirrorStillnessState {
        val safeConfidence = if (confidence.isFinite()) confidence.coerceIn(0f, 1f) else 0f
        val safeMotion = if (motionDelta.isFinite()) motionDelta.coerceAtLeast(0f) else Float.MAX_VALUE
        if (!isFullBodyVisible) {
            return current.copy(
                isFullBodyVisible = false,
                framingConfidence = safeConfidence,
                framingMessage = message.ifBlank { MirrorStillnessState.DEFAULT_FRAMING_HINT },
                holdStartEpochMs = null,
                elapsedStillMs = 0L,
                triggeredAtEpochMs = null,
            )
        }
        if (safeMotion > maxMotionDelta) {
            return current.copy(
                isFullBodyVisible = true,
                framingConfidence = safeConfidence,
                framingMessage = message.ifBlank { "Hold steady for capture" },
                holdStartEpochMs = null,
                elapsedStillMs = 0L,
                triggeredAtEpochMs = null,
            )
        }
        val start = current.holdStartEpochMs ?: nowEpochMs
        val elapsed = (nowEpochMs - start).coerceAtLeast(0L)
        val triggered = if (elapsed >= current.requiredHoldMs) {
            current.triggeredAtEpochMs ?: nowEpochMs
        } else {
            null
        }
        val resolvedMessage = message.ifBlank {
            if (triggered != null) {
                "Full body steady — capturing outfit"
            } else {
                "Hold still (${elapsed.coerceAtMost(current.requiredHoldMs)} / ${current.requiredHoldMs} ms)"
            }
        }
        return current.copy(
            isFullBodyVisible = true,
            framingConfidence = safeConfidence,
            framingMessage = resolvedMessage,
            holdStartEpochMs = start,
            elapsedStillMs = elapsed,
            triggeredAtEpochMs = triggered,
        )
    }

    fun reset(requiredHoldMs: Long = MirrorStillnessState.DEFAULT_REQUIRED_HOLD_MS): MirrorStillnessState =
        MirrorStillnessState(requiredHoldMs = requiredHoldMs)
}

/**
 * In-memory ephemeral candidate state derived from [EphemeralGarmentAnalysis] plus 1-tap tag edits.
 */
data class CandidateScanDraft(
    val analysis: EphemeralGarmentAnalysis,
    val selectedPrimaryColor: ColorBucket,
    val selectedSecondaryColor: ColorBucket?,
    val selectedLightnessTier: LightnessTier,
    val selectedPreset: CategoryDefault,
    val availablePresets: List<CategoryDefault>,
    val selectedSlot: GarmentSlot,
    val customSubCategory: String,
    val selectedFit: GarmentFit,
    val selectedPattern: GarmentPattern,
    val selectedWarmth: WarmthTier,
    val selectedFabric: FabricClass,
    val selectedFormality: Int,
    val selectedOccasions: Set<OccasionLane>,
    val isVersatileBridge: Boolean,
    val rainSensitive: Boolean,
) {
    val previewCutoutWebpBytes: ByteArray?
        get() = analysis.previewCutoutWebpBytes

    val normalizedEmbedding: FloatArray?
        get() = analysis.normalizedEmbedding

    val embeddingFp16: ByteArray?
        get() = analysis.embeddingFp16

    val hasEmbedding: Boolean
        get() = analysis.normalizedEmbedding != null

    val top3ColorCandidates: List<ColorBucket>
        get() = analysis.top3ColorCandidates

    val autoTagged: Boolean
        get() = analysis.autoTagged

    val modelStatus: MlModelAvailability
        get() = analysis.modelStatus

    val subcategoryConfidence: Float
        get() = analysis.subcategoryConfidence

    val subcategoryMargin: Float
        get() = analysis.subcategoryMargin

    fun toCandidateGarment(id: String = CANDIDATE_GARMENT_ID): Garment {
        val effectiveSubCategory = sanitizeSubCategoryInput(customSubCategory)
            .trim()
            .ifBlank { selectedPreset.subCategory }
        val base = analysis.toCandidateGarment(
            id = id,
            preset = selectedPreset,
            primaryColorOverride = selectedPrimaryColor,
            secondaryColorOverride = selectedSecondaryColor,
            lightnessOverride = selectedLightnessTier,
            patternOverride = selectedPattern,
            fabricOverride = selectedFabric,
            fitOverride = selectedFit,
            formalityOverride = selectedFormality,
            warmthOverride = selectedWarmth,
            occasionsOverride = selectedOccasions,
        )
        val effectiveRainSensitive = rainSensitive ||
            (selectedSlot == GarmentSlot.FOOTWEAR &&
                (selectedFabric == FabricClass.LEATHER_SUEDE || selectedFabric == FabricClass.CANVAS))
        return base.copy(
            name = "${selectedPrimaryColor.displayName()} $effectiveSubCategory",
            slot = selectedSlot,
            subCategory = effectiveSubCategory,
            isVersatileBridge = isVersatileBridge,
            rainSensitive = effectiveRainSensitive,
        )
    }

    companion object {
        const val CANDIDATE_GARMENT_ID = "scanner_candidate"

        fun fromAnalysis(analysis: EphemeralGarmentAnalysis): CandidateScanDraft {
            val preset = analysis.suggestedPreset
            val useAuto = analysis.autoTagged
            return CandidateScanDraft(
                analysis = analysis,
                selectedPrimaryColor = analysis.primaryColor,
                selectedSecondaryColor = analysis.secondaryColor,
                selectedLightnessTier = analysis.lightnessTier,
                selectedPreset = preset,
                availablePresets = analysis.availablePresets,
                selectedSlot = if (useAuto) analysis.suggestedSlot else preset.slot,
                customSubCategory = preset.subCategory,
                selectedFit = if (useAuto) analysis.suggestedFit else preset.fit,
                selectedPattern = analysis.suggestedPattern,
                selectedWarmth = if (useAuto) analysis.suggestedWarmth else preset.warmth,
                selectedFabric = if (useAuto) analysis.suggestedFabric else preset.fabric,
                selectedFormality = if (useAuto) analysis.suggestedFormality else preset.formality,
                selectedOccasions = if (useAuto) analysis.suggestedOccasions else preset.occasions,
                isVersatileBridge = if (useAuto) analysis.suggestedVersatileBridge else preset.isVersatileBridge,
                rainSensitive = if (useAuto) analysis.suggestedRainSensitive else preset.rainSensitive,
            )
        }
    }
}

data class StoreScannerUiState(
    val activeTab: StoreScannerTab = StoreScannerTab.SCAN,
    val stage: StoreScannerStage = StoreScannerStage.CAPTURE,
    val cameraPermission: ScannerCameraPermissionState = ScannerCameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val weather: WeatherContext = WeatherContext(),
    val closetSize: Int = 0,
    val modelsStatus: MlModelsStatus = MlModelsStatus(),
    val draft: CandidateScanDraft? = null,
    val report: StoreScanSimulationReport? = null,
    val showMoreAttributes: Boolean = false,
    val brandNoteInput: String = "",
    val priceNoteInput: String = "",
    val savedWishlistItemId: String? = null,
    val isSavingToWishlist: Boolean = false,
    val promotingWishlistId: String? = null,
    val evaluatedWishlist: List<WishlistEvaluatedItem> = emptyList(),
    val compareCandidateAId: String? = null,
    val compareCandidateBId: String? = null,
    val comparison: WishlistComparisonResult? = null,
    val isScanningHangTag: Boolean = false,
    val scannedHangTag: CareTagInfo? = null,
    val mirrorStage: MirrorCheckStage = MirrorCheckStage.PREVIEW_FRAMING,
    val mirrorStillness: MirrorStillnessState = MirrorStillnessState(),
    val mirrorCheckResult: LiveMirrorCheckResult? = null,
    val speechAvailable: Boolean = false,
    val speechStatus: AtelierSpeechStatus = AtelierSpeechStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val previewCutoutWebpBytes: ByteArray?
        get() = draft?.previewCutoutWebpBytes

    val normalizedEmbedding: FloatArray?
        get() = draft?.normalizedEmbedding

    val embeddingFp16: ByteArray?
        get() = draft?.embeddingFp16

    val wishlistItems: List<StoreWishlistItem>
        get() = evaluatedWishlist.map { it.item }
}

internal const val MAX_SUBCATEGORY_LENGTH = 60
internal const val MAX_BRAND_NOTE_LENGTH = 40
internal const val MAX_PRICE_NOTE_LENGTH = 24

internal fun sanitizeSubCategoryInput(raw: String): String =
    raw.filterNot { it.isISOControl() }.take(MAX_SUBCATEGORY_LENGTH)

internal fun sanitizeNoteInput(raw: String, maxLength: Int): String =
    raw.filterNot { it.isISOControl() }.take(maxLength)
