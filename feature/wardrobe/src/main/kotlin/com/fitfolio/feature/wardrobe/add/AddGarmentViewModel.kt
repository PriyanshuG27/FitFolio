package com.fitfolio.feature.wardrobe.add

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.feature.wardrobe.di.GarmentIngestionGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Collections
import javax.inject.Inject

@HiltViewModel
class AddGarmentViewModel private constructor(
    private val repository: WardrobeRepository,
    private val ingestionGateway: GarmentIngestionGateway,
    private val clockMs: () -> Long,
    private val cleanupDispatcher: CoroutineDispatcher,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        ingestionGateway: GarmentIngestionGateway,
    ) : this(
        repository = repository,
        ingestionGateway = ingestionGateway,
        clockMs = System::currentTimeMillis,
        cleanupDispatcher = Dispatchers.IO,
    )

    internal constructor(
        repository: WardrobeRepository,
        ingestionGateway: GarmentIngestionGateway,
        clockMs: () -> Long,
    ) : this(
        repository = repository,
        ingestionGateway = ingestionGateway,
        clockMs = clockMs,
        cleanupDispatcher = Dispatchers.IO,
    )

    private val _uiState = MutableStateFlow(AddGarmentUiState())
    val uiState: StateFlow<AddGarmentUiState> = _uiState.asStateFlow()

    private val unsavedCutoutPaths: MutableSet<String> =
        Collections.synchronizedSet(LinkedHashSet())

    @Volatile
    private var pendingCaptureFile: File? = null

    fun syncInitialCameraPermission(granted: Boolean, shouldShowRationale: Boolean) {
        _uiState.update { state ->
            val nextPermission = when {
                granted -> CameraPermissionState.GRANTED
                state.cameraPermission == CameraPermissionState.PERMANENTLY_DENIED ->
                    CameraPermissionState.PERMANENTLY_DENIED
                shouldShowRationale -> CameraPermissionState.DENIED_CAN_RETRY
                else -> state.cameraPermission
            }
            state.copy(cameraPermission = nextPermission)
        }
    }

    fun onCameraPermissionResult(granted: Boolean, shouldShowRationale: Boolean) {
        _uiState.update { state ->
            val nextPermission = when {
                granted -> CameraPermissionState.GRANTED
                shouldShowRationale -> CameraPermissionState.DENIED_CAN_RETRY
                else -> CameraPermissionState.PERMANENTLY_DENIED
            }
            state.copy(cameraPermission = nextPermission)
        }
    }

    fun onResumeCameraPermissionCheck(granted: Boolean, shouldShowRationale: Boolean = false) {
        _uiState.update { state ->
            val nextPermission = when {
                granted -> CameraPermissionState.GRANTED
                state.cameraPermission == CameraPermissionState.GRANTED -> {
                    if (shouldShowRationale) {
                        CameraPermissionState.DENIED_CAN_RETRY
                    } else {
                        CameraPermissionState.PERMANENTLY_DENIED
                    }
                }
                else -> state.cameraPermission
            }
            if (nextPermission == state.cameraPermission) state else state.copy(cameraPermission = nextPermission)
        }
    }

    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        ingestionGateway.createCameraCaptureTarget()

    fun onCaptureStarted(tempFile: File? = null) {
        pendingCaptureFile = tempFile
        _uiState.update { it.copy(isCapturingPhoto = true, errorMessage = null) }
    }

    fun onCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingCaptureFile
        pendingCaptureFile = null
        ingestionGateway.deleteTempFile(fileToDelete)
        _uiState.update {
            it.copy(
                isCapturingPhoto = false,
                errorMessage = "Could not capture photo. Try again or import via Photo Picker.",
            )
        }
    }

    fun onImageCaptured(contentUri: Uri) {
        pendingCaptureFile = null
        _uiState.update { it.copy(isCapturingPhoto = false) }
        onImagesSelected(listOf(contentUri))
    }

    fun onImagesSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_uiState.value.stage == AddGarmentStage.PROCESSING) return

        _uiState.update {
            it.copy(
                stage = AddGarmentStage.PROCESSING,
                isCapturingPhoto = false,
                processingCount = uris.size,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            val batchResults = ingestionGateway.processBatch(uris)
            val drafts = ArrayList<DraftGarmentReview>(batchResults.size)
            var failureCount = 0

            for (result in batchResults) {
                val ingestion = result.getOrNull()
                if (ingestion != null) {
                    unsavedCutoutPaths.add(ingestion.imageCutoutPath)
                    drafts.add(DraftGarmentReview.fromIngestionResult(ingestion))
                } else {
                    failureCount++
                }
            }

            if (drafts.isEmpty()) {
                _uiState.update {
                    it.copy(
                        stage = AddGarmentStage.CAPTURE_OR_PICK,
                        processingCount = 0,
                        errorMessage = "Could not isolate a garment from the selected photo. Try even lighting or another photo.",
                    )
                }
            } else {
                val warning = if (failureCount > 0) {
                    "$failureCount photo${if (failureCount == 1) "" else "s"} could not be processed and ${if (failureCount == 1) "was" else "were"} skipped."
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        stage = AddGarmentStage.REVIEW,
                        processingCount = 0,
                        reviewQueue = drafts,
                        currentReviewIndex = 0,
                        showMoreAttributes = false,
                        errorMessage = warning,
                    )
                }
            }
        }
    }

    fun selectPrimaryColor(color: ColorBucket) {
        updateCurrentDraft { draft ->
            val nextLightness = if (color == draft.detectedPrimaryColor) {
                draft.detectedLightnessTier
            } else {
                color.defaultLightness
            }
            val nextName = if (draft.hasCustomName) {
                draft.name
            } else {
                "${color.displayName()} ${draft.selectedPreset.subCategory}"
            }
            draft.copy(
                selectedPrimaryColor = color,
                selectedLightnessTier = nextLightness,
                name = nextName,
            )
        }
    }

    fun selectSecondaryColor(color: ColorBucket?) {
        updateCurrentDraft { draft ->
            val sanitized = if (color == draft.selectedPrimaryColor) null else color
            draft.copy(selectedSecondaryColor = sanitized)
        }
    }

    fun selectSlotFilter(slot: GarmentSlot) {
        val draft = _uiState.value.currentDraft ?: return
        if (draft.selectedSlot == slot) return
        val firstForSlot = draft.availablePresets.firstOrNull { it.slot == slot }
        if (firstForSlot != null) {
            selectCategoryPreset(firstForSlot)
        } else {
            updateCurrentDraft { it.copy(selectedSlot = slot) }
        }
    }

    fun selectCategoryPreset(preset: CategoryDefault) {
        updateCurrentDraft { draft ->
            val nextName = if (draft.hasCustomName) {
                draft.name
            } else {
                "${draft.selectedPrimaryColor.displayName()} ${preset.subCategory}"
            }
            draft.copy(
                selectedPreset = preset,
                selectedSlot = preset.slot,
                name = nextName,
                selectedFit = preset.fit,
                selectedWarmth = preset.warmth,
                selectedFabric = preset.fabric,
                selectedFormality = preset.formality,
                selectedOccasions = preset.occasions,
                isVersatileBridge = preset.isVersatileBridge,
                rainSensitive = preset.rainSensitive,
            )
        }
    }

    fun updateName(name: String) {
        val sanitized = sanitizeGarmentNameInput(name)
        updateCurrentDraft { draft ->
            draft.copy(
                name = sanitized,
                hasCustomName = sanitized.isNotBlank(),
            )
        }
    }

    fun updateStockCount(stockCount: Int) {
        updateCurrentDraft { draft ->
            draft.copy(stockCount = stockCount.coerceIn(1, IngestionResult.MAX_STOCK_COUNT))
        }
    }

    fun updateFit(fit: GarmentFit) {
        updateCurrentDraft { it.copy(selectedFit = fit) }
    }

    fun updatePattern(pattern: GarmentPattern) {
        updateCurrentDraft { it.copy(selectedPattern = pattern) }
    }

    fun updateWarmth(warmth: WarmthTier) {
        updateCurrentDraft { it.copy(selectedWarmth = warmth) }
    }

    fun updateFormality(formality: Int) {
        updateCurrentDraft { it.copy(selectedFormality = formality.coerceIn(1, 5)) }
    }

    fun toggleOccasion(lane: OccasionLane) {
        updateCurrentDraft { draft ->
            val updated = draft.selectedOccasions.toMutableSet()
            if (updated.contains(lane)) {
                if (updated.size > 1) {
                    updated.remove(lane)
                }
            } else {
                updated.add(lane)
            }
            draft.copy(selectedOccasions = updated)
        }
    }

    fun toggleVersatileBridge() {
        updateCurrentDraft { it.copy(isVersatileBridge = !it.isVersatileBridge) }
    }

    fun toggleRainSensitive() {
        updateCurrentDraft { it.copy(rainSensitive = !it.rainSensitive) }
    }

    fun toggleShowMoreAttributes() {
        _uiState.update { it.copy(showMoreAttributes = !it.showMoreAttributes) }
    }

    fun saveCurrentGarment(onAllFinished: () -> Unit) {
        val state = _uiState.value
        val draft = state.currentDraft ?: return
        if (state.isSaving) return

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val garment = draft.toGarment(nowEpochMs = clockMs())
            try {
                repository.upsertGarment(garment)
                unsavedCutoutPaths.remove(draft.imageCutoutPath)
                advanceOrFinish(
                    incrementSaved = true,
                    onAllFinished = onAllFinished,
                )
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = "Failed to save garment locally. Please try again.",
                    )
                }
            }
        }
    }

    fun discardCurrentAndProceed(onAllFinished: () -> Unit) {
        val state = _uiState.value
        val draft = state.currentDraft ?: run {
            onAllFinished()
            return
        }
        if (state.isSaving) return

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            unsavedCutoutPaths.remove(draft.imageCutoutPath)
            ingestionGateway.discardCutout(draft.imageCutoutPath)
            advanceOrFinish(
                incrementSaved = false,
                onAllFinished = onAllFinished,
            )
        }
    }

    fun discardAllAndExit(onExit: () -> Unit) {
        if (_uiState.value.isCapturingPhoto || _uiState.value.stage == AddGarmentStage.PROCESSING) {
            return
        }
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        val pathsToDelete = synchronized(unsavedCutoutPaths) {
            val copy = unsavedCutoutPaths.toList()
            unsavedCutoutPaths.clear()
            copy
        }
        viewModelScope.launch {
            ingestionGateway.deleteTempFile(captureToDelete)
            for (path in pathsToDelete) {
                ingestionGateway.discardCutout(path)
            }
            _uiState.update {
                it.copy(
                    stage = AddGarmentStage.CAPTURE_OR_PICK,
                    reviewQueue = emptyList(),
                    currentReviewIndex = 0,
                    isSaving = false,
                    errorMessage = null,
                )
            }
            onExit()
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        val leftover = synchronized(unsavedCutoutPaths) {
            val copy = unsavedCutoutPaths.toList()
            unsavedCutoutPaths.clear()
            copy
        }
        if (captureToDelete != null || leftover.isNotEmpty()) {
            CoroutineScope(SupervisorJob() + cleanupDispatcher).launch {
                runCatching { ingestionGateway.deleteTempFile(captureToDelete) }
                for (path in leftover) {
                    runCatching { ingestionGateway.discardCutout(path) }
                }
            }
        }
    }

    private fun advanceOrFinish(
        incrementSaved: Boolean,
        onAllFinished: () -> Unit,
    ) {
        val current = _uiState.value
        val nextIndex = current.currentReviewIndex + 1
        val nextSavedCount = if (incrementSaved) current.savedCount + 1 else current.savedCount
        if (nextIndex < current.reviewQueue.size) {
            _uiState.update {
                it.copy(
                    currentReviewIndex = nextIndex,
                    savedCount = nextSavedCount,
                    isSaving = false,
                    showMoreAttributes = false,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    stage = AddGarmentStage.CAPTURE_OR_PICK,
                    reviewQueue = emptyList(),
                    currentReviewIndex = 0,
                    savedCount = nextSavedCount,
                    isSaving = false,
                )
            }
            onAllFinished()
        }
    }

    private inline fun updateCurrentDraft(transform: (DraftGarmentReview) -> DraftGarmentReview) {
        _uiState.update { state ->
            val idx = state.currentReviewIndex
            val draft = state.reviewQueue.getOrNull(idx) ?: return@update state
            val updatedList = state.reviewQueue.toMutableList()
            updatedList[idx] = transform(draft)
            state.copy(reviewQueue = updatedList)
        }
    }
}
