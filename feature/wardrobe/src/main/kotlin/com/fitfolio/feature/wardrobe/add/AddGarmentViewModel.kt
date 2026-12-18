package com.fitfolio.feature.wardrobe.add

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.ingestion.GarmentIngestionException
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GarmentTagFallbackRequest
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.batch.BatchIngestionStatus
import com.fitfolio.feature.wardrobe.batch.BatchIngestionWorker
import com.fitfolio.feature.wardrobe.di.GarmentIngestionGateway
import com.fitfolio.feature.wardrobe.di.WardrobeSpeechGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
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
    private val modelManager: ModelManager?,
    private val edgeAiAdvisor: EdgeAiAdvisor?,
    private val batchGateway: BatchIngestionGateway?,
    private val speechGateway: WardrobeSpeechGateway?,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        ingestionGateway: GarmentIngestionGateway,
        modelManager: ModelManager,
        edgeAiAdvisor: EdgeAiAdvisor,
        batchGateway: BatchIngestionGateway,
        speechGateway: WardrobeSpeechGateway,
    ) : this(
        repository = repository,
        ingestionGateway = ingestionGateway,
        clockMs = System::currentTimeMillis,
        cleanupDispatcher = Dispatchers.IO,
        modelManager = modelManager,
        edgeAiAdvisor = edgeAiAdvisor,
        batchGateway = batchGateway,
        speechGateway = speechGateway,
    )

    internal constructor(
        repository: WardrobeRepository,
        ingestionGateway: GarmentIngestionGateway,
        clockMs: () -> Long,
        modelManager: ModelManager? = null,
        edgeAiAdvisor: EdgeAiAdvisor? = null,
        batchGateway: BatchIngestionGateway? = null,
        speechGateway: WardrobeSpeechGateway? = null,
    ) : this(
        repository = repository,
        ingestionGateway = ingestionGateway,
        clockMs = clockMs,
        cleanupDispatcher = Dispatchers.IO,
        modelManager = modelManager,
        edgeAiAdvisor = edgeAiAdvisor,
        batchGateway = batchGateway,
        speechGateway = speechGateway,
    )

    private val _uiState = MutableStateFlow(AddGarmentUiState())
    val uiState: StateFlow<AddGarmentUiState> = _uiState.asStateFlow()

    private val unsavedCutoutPaths: MutableSet<String> =
        Collections.synchronizedSet(LinkedHashSet())

    @Volatile
    private var pendingCaptureFile: File? = null

    @Volatile
    private var pendingCareTagFile: File? = null

    private var ingestionJob: Job? = null
    private var careTagJob: Job? = null
    private var speechJob: Job? = null

    init {
        if (modelManager != null) {
            modelManager.refreshStatus()
            _uiState.update { it.copy(modelsStatus = modelManager.status.value) }
            viewModelScope.launch {
                modelManager.status.collect { status ->
                    _uiState.update { it.copy(modelsStatus = status) }
                }
            }
        }
        if (edgeAiAdvisor != null) {
            viewModelScope.launch {
                val available = runCatching {
                    edgeAiAdvisor.checkCapability() == EdgeAiCapability.AVAILABLE
                }.getOrDefault(false)
                _uiState.update { it.copy(edgeAiAvailable = available) }
            }
        }
        if (batchGateway != null) {
            viewModelScope.launch {
                batchGateway.observeBatchProgress().collect { progress ->
                    _uiState.update { it.copy(batchProgress = progress) }
                }
            }
        }
        if (speechGateway != null) {
            _uiState.update {
                it.copy(speechStatus = it.speechStatus.copy(engine = speechGateway.activeEngine))
            }
            viewModelScope.launch {
                val available = runCatching { speechGateway.isAvailable() }.getOrDefault(false)
                _uiState.update { state ->
                    state.copy(
                        speechAvailable = available,
                        speechStatus = state.speechStatus.copy(engine = speechGateway.activeEngine),
                    )
                }
            }
        }
    }

    fun requestEdgeAiTagFallback() {
        val state = _uiState.value
        val draft = state.currentDraft ?: return
        val advisor = edgeAiAdvisor ?: return
        if (!state.edgeAiAvailable || state.isRunningEdgeAiTagFallback) return
        if (!DefaultEdgeAiAdvisor.isLowConfidence(draft.subcategoryConfidence, draft.subcategoryMargin, calibrated = true)) return

        _uiState.update { it.copy(isRunningEdgeAiTagFallback = true, edgeAiTagNotice = null, errorMessage = null) }
        viewModelScope.launch {
            try {
                val suggestion = advisor.suggestLowConfidenceTags(
                    GarmentTagFallbackRequest(
                        primaryColor = draft.selectedPrimaryColor,
                        detectedSlot = draft.selectedSlot,
                        candidateSubCategory = draft.customSubCategory,
                        confidence = draft.subcategoryConfidence,
                        hintText = draft.name,
                        confidenceMargin = draft.subcategoryMargin,
                        isCalibratedConfidence = true,
                        imageCutoutPath = draft.imageCutoutPath,
                    ),
                )
                if (suggestion == null) {
                    _uiState.update {
                        it.copy(
                            isRunningEdgeAiTagFallback = false,
                            edgeAiTagNotice = "Edge-AI could not suggest a confident tag override.",
                        )
                    }
                    return@launch
                }
                updateCurrentDraft { current ->
                    val matchedPreset = suggestion.subCategory
                        ?.let { CategoryDefaults.findBySubCategory(it) }
                        ?: current.selectedPreset
                    val nextSub = suggestion.subCategory?.takeIf { it.isNotBlank() } ?: matchedPreset.subCategory
                    val nextSlot = suggestion.slot ?: matchedPreset.slot
                    val nextName = if (current.hasCustomName) {
                        current.name
                    } else {
                        sanitizeGarmentNameInput("${current.selectedPrimaryColor.displayName()} $nextSub")
                    }
                    current.copy(
                        selectedPreset = matchedPreset,
                        selectedSlot = nextSlot,
                        customSubCategory = nextSub,
                        name = nextName,
                        selectedFit = suggestion.fit ?: matchedPreset.fit,
                        selectedFabric = suggestion.fabric ?: matchedPreset.fabric,
                        selectedWarmth = suggestion.warmth ?: matchedPreset.warmth,
                        selectedPattern = suggestion.pattern ?: current.selectedPattern,
                        selectedFormality = suggestion.formality?.coerceIn(1, 5) ?: matchedPreset.formality,
                        selectedOccasions = suggestion.occasions.ifEmpty { matchedPreset.occasions },
                        isVersatileBridge = matchedPreset.isVersatileBridge,
                        rainSensitive = matchedPreset.rainSensitive,
                    )
                }
                _uiState.update {
                    it.copy(
                        isRunningEdgeAiTagFallback = false,
                        edgeAiTagNotice = suggestion.rationale.ifBlank {
                            "Edge-AI updated tags (${suggestion.subCategory ?: "attributes"})."
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isRunningEdgeAiTagFallback = false,
                        edgeAiTagNotice = "Edge-AI fallback unavailable right now.",
                    )
                }
            }
        }
    }

    fun selectCaptureMode(mode: CaptureIngestionMode) {
        val current = _uiState.value
        if (current.stage == AddGarmentStage.PROCESSING || current.isCapturingPhoto) return
        _uiState.update { it.copy(captureMode = mode, errorMessage = null) }
    }

    fun downloadModelsOnWifi() {
        val manager = modelManager ?: return
        runCatching {
            manager.enqueueWifiModelDownload(includeOutfitSplitter = true)
        }.onFailure {
            _uiState.update {
                it.copy(errorMessage = "Could not schedule model download.")
            }
        }
    }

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
        _uiState.update { it.copy(isCapturingPhoto = false) }
        onImagesSelected(listOf(contentUri))
    }

    fun onBatchImportSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val gateway = batchGateway ?: run {
            _uiState.update {
                it.copy(errorMessage = "Batch import is unavailable in this configuration.")
            }
            return
        }
        val capped = uris.take(BatchIngestionWorker.MAX_BATCH_SIZE)
        val capNotice = if (uris.size > BatchIngestionWorker.MAX_BATCH_SIZE) {
            "Selected ${uris.size} photos — importing the first ${BatchIngestionWorker.MAX_BATCH_SIZE}."
        } else {
            null
        }
        _uiState.update {
            it.copy(
                errorMessage = null,
                batchNotice = capNotice,
                batchProgress = BatchIngestionProgress(
                    status = BatchIngestionStatus.QUEUED,
                    completedCount = 0,
                    totalCount = capped.size,
                    failedCount = 0,
                    succeededCount = 0,
                ),
            )
        }
        viewModelScope.launch {
            try {
                val workId = gateway.enqueueBatch(capped)
                _uiState.update { state ->
                    if (state.batchProgress.workId == null) {
                        state.copy(batchProgress = state.batchProgress.copy(workId = workId))
                    } else {
                        state
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        batchProgress = BatchIngestionProgress(status = BatchIngestionStatus.FAILED),
                        errorMessage = "Could not start batch photo import. Please try again.",
                    )
                }
            }
        }
    }

    fun importSharedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val gateway = batchGateway ?: run {
            _uiState.update {
                it.copy(errorMessage = "Share import is unavailable in this configuration.")
            }
            return
        }

        val capped = uris.take(BatchIngestionWorker.MAX_BATCH_SIZE)
        val contentUris = capped.filter { it.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) }
        val nonContentCount = (capped.size - contentUris.size).coerceAtLeast(0)
        if (contentUris.isEmpty()) {
            _uiState.update {
                it.copy(
                    batchProgress = BatchIngestionProgress(status = BatchIngestionStatus.FAILED),
                    errorMessage = "Only content:// image shares up to 25 MiB can be imported.",
                )
            }
            return
        }

        val initialNotice = when {
            uris.size > BatchIngestionWorker.MAX_BATCH_SIZE ->
                "Shared ${uris.size} items — importing first ${BatchIngestionWorker.MAX_BATCH_SIZE}."
            nonContentCount > 0 ->
                "Skipped $nonContentCount unsupported item${if (nonContentCount == 1) "" else "s"}; importing ${contentUris.size}."
            else -> null
        }

        _uiState.update {
            it.copy(
                errorMessage = null,
                batchNotice = initialNotice,
                batchProgress = BatchIngestionProgress(
                    status = BatchIngestionStatus.QUEUED,
                    completedCount = 0,
                    totalCount = contentUris.size,
                    failedCount = 0,
                    succeededCount = 0,
                ),
            )
        }

        viewModelScope.launch {
            try {
                val result = gateway.enqueueSharedBatch(contentUris)
                if (result.acceptedCount == 0 || result.workId == null) {
                    _uiState.update {
                        it.copy(
                            batchProgress = BatchIngestionProgress(status = BatchIngestionStatus.FAILED),
                            errorMessage = result.rejectionReason
                                ?: "Shared files must be image/* content:// URIs up to 25 MiB.",
                        )
                    }
                    return@launch
                }
                val totalRejected = nonContentCount + result.rejectedCount
                val mergedNotice = when {
                    totalRejected > 0 ->
                        "Skipped $totalRejected invalid or >25 MiB photo${if (totalRejected == 1) "" else "s"}; queued ${result.acceptedCount}."
                    else -> result.rejectionReason ?: initialNotice
                }
                _uiState.update { state ->
                    state.copy(
                        batchNotice = mergedNotice,
                        batchProgress = if (state.batchProgress.workId == null) {
                            state.batchProgress.copy(
                                workId = result.workId,
                                totalCount = result.acceptedCount,
                            )
                        } else {
                            state.batchProgress
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        batchProgress = BatchIngestionProgress(status = BatchIngestionStatus.FAILED),
                        errorMessage = "Could not import shared photos. Please verify they are images under 25 MiB.",
                    )
                }
            }
        }
    }

    fun cancelBatchImport() {
        batchGateway?.cancelBatch()
        _uiState.update {
            it.copy(
                batchProgress = it.batchProgress.copy(status = BatchIngestionStatus.CANCELLED),
                batchNotice = "Batch import cancelled.",
            )
        }
    }

    fun dismissBatchNotice() {
        _uiState.update { it.copy(batchNotice = null) }
    }

    fun onImagesSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val currentState = _uiState.value
        if (currentState.stage == AddGarmentStage.PROCESSING) return
        val mode = currentState.captureMode
        val captureFileForJob = pendingCaptureFile

        _uiState.update {
            it.copy(
                stage = AddGarmentStage.PROCESSING,
                isCapturingPhoto = false,
                processingCount = if (mode == CaptureIngestionMode.OUTFIT_PHOTO) 1 else uris.size,
                isOutfitSplitResult = false,
                errorMessage = null,
            )
        }

        ingestionJob = viewModelScope.launch {
            try {
                val drafts = ArrayList<DraftGarmentReview>()
                var errorNotice: String? = null
                var isSplitResult = false

                if (mode == CaptureIngestionMode.OUTFIT_PHOTO) {
                    isSplitResult = true
                    var splitError: String? = null
                    val splitResults: List<IngestionResult> = try {
                        ingestionGateway.processOutfitPhoto(uris.first())
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ge: GarmentIngestionException) {
                        splitError = ge.message?.takeIf { it.isNotBlank() }
                            ?: "Could not split garments from this outfit photo."
                        emptyList()
                    } catch (_: Throwable) {
                        splitError = "Could not split garments from the outfit photo. Try even lighting or Single Item mode."
                        emptyList()
                    }

                    for (ingestion in splitResults) {
                        unsavedCutoutPaths.add(ingestion.imageCutoutPath)
                        drafts.add(DraftGarmentReview.fromIngestionResult(ingestion))
                    }

                    errorNotice = when {
                        drafts.isEmpty() -> splitError ?: "Could not detect distinct clothing items in this outfit photo."
                        uris.size > 1 -> "Outfit Split processed the first photo (${drafts.size} item${if (drafts.size == 1) "" else "s"} detected)."
                        else -> null
                    }
                } else if (mode == CaptureIngestionMode.AUTO) {
                    val autoResults = ingestionGateway.processAutoBatch(uris)
                    var failureCount = 0

                    for (result in autoResults) {
                        val autoOutcome = result.getOrNull()
                        if (autoOutcome != null && autoOutcome.items.isNotEmpty()) {
                            if (autoOutcome.isOutfitSplit) {
                                isSplitResult = true
                            }
                            for (ingestion in autoOutcome.items) {
                                unsavedCutoutPaths.add(ingestion.imageCutoutPath)
                                drafts.add(DraftGarmentReview.fromIngestionResult(ingestion))
                            }
                        } else {
                            failureCount++
                        }
                    }

                    errorNotice = when {
                        drafts.isEmpty() -> "Could not isolate a garment from the selected photo. Try even lighting or another photo."
                        failureCount > 0 -> "$failureCount photo${if (failureCount == 1) "" else "s"} could not be processed and ${if (failureCount == 1) "was" else "were"} skipped."
                        else -> null
                    }
                } else {
                    val batchResults = ingestionGateway.processBatch(uris)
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

                    errorNotice = when {
                        drafts.isEmpty() -> "Could not isolate a garment from the selected photo. Try even lighting or another photo."
                        failureCount > 0 -> "$failureCount photo${if (failureCount == 1) "" else "s"} could not be processed and ${if (failureCount == 1) "was" else "were"} skipped."
                        else -> null
                    }
                }

                if (drafts.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            stage = AddGarmentStage.CAPTURE_OR_PICK,
                            processingCount = 0,
                            isOutfitSplitResult = false,
                            errorMessage = errorNotice,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            stage = AddGarmentStage.REVIEW,
                            processingCount = 0,
                            reviewQueue = drafts,
                            currentReviewIndex = 0,
                            isOutfitSplitResult = isSplitResult,
                            showMoreAttributes = false,
                            edgeAiTagNotice = null,
                            isScanningCareTag = false,
                            careTagNotice = null,
                            errorMessage = errorNotice,
                        )
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingCaptureFile === captureFileForJob) {
                        pendingCaptureFile = null
                        runCatching { ingestionGateway.deleteTempFile(captureFileForJob) }
                    }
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
            val subLabel = draft.customSubCategory.trim().ifBlank { draft.selectedPreset.subCategory }
            val nextName = if (draft.hasCustomName) {
                draft.name
            } else {
                sanitizeGarmentNameInput("${color.displayName()} $subLabel")
            }
            val nextSecondary = if (draft.selectedSecondaryColor == color) null else draft.selectedSecondaryColor
            draft.copy(
                selectedPrimaryColor = color,
                selectedSecondaryColor = nextSecondary,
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
            ?: CategoryDefaults.forSlot(slot).firstOrNull()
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
                sanitizeGarmentNameInput("${draft.selectedPrimaryColor.displayName()} ${preset.subCategory}")
            }
            draft.copy(
                selectedPreset = preset,
                selectedSlot = preset.slot,
                customSubCategory = preset.subCategory,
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

    fun updateCustomSubCategory(subCategory: String) {
        val sanitized = sanitizeGarmentNameInput(subCategory)
        updateCurrentDraft { draft ->
            val resolvedSub = sanitized.trim().ifBlank { draft.selectedPreset.subCategory }
            val nextName = if (draft.hasCustomName) {
                draft.name
            } else {
                sanitizeGarmentNameInput("${draft.selectedPrimaryColor.displayName()} $resolvedSub")
            }
            draft.copy(
                customSubCategory = sanitized,
                name = nextName,
            )
        }
    }

    fun updateFabric(fabric: FabricClass) {
        updateCurrentDraft { it.copy(selectedFabric = fabric) }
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

    fun onCareTagCaptureStarted(tempFile: File? = null) {
        pendingCareTagFile = tempFile
        _uiState.update { it.copy(careTagNotice = null, errorMessage = null) }
    }

    fun onCareTagCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingCareTagFile
        pendingCareTagFile = null
        ingestionGateway.deleteTempFile(fileToDelete)
        _uiState.update {
            it.copy(
                isScanningCareTag = false,
                careTagNotice = "Could not capture care label photo. Try again or pick from Gallery.",
            )
        }
    }

    fun scanCareTag(sourceUri: Uri) {
        val currentState = _uiState.value
        if (currentState.currentDraft == null || currentState.isScanningCareTag) return
        val captureFileForJob = pendingCareTagFile

        _uiState.update {
            it.copy(
                isScanningCareTag = true,
                careTagNotice = null,
                errorMessage = null,
            )
        }
        careTagJob?.cancel()
        careTagJob = viewModelScope.launch {
            try {
                val careTag = ingestionGateway.scanCareTag(sourceUri)
                applyCareTagResult(careTag)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isScanningCareTag = false,
                        careTagNotice = "Could not read care label — check lighting or select fabric manually.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingCareTagFile === captureFileForJob) {
                        pendingCareTagFile = null
                        runCatching { ingestionGateway.deleteTempFile(captureFileForJob) }
                    }
                }
            }
        }
    }

    fun applyCareTagResult(careTag: CareTagInfo) {
        updateCurrentDraft { current ->
            current.copy(
                selectedFabric = careTag.inferredFabric ?: current.selectedFabric,
                rainSensitive = if (careTag.inferredRainSensitive == true) true else current.rainSensitive,
                careTagInfo = careTag,
            )
        }
        _uiState.update {
            it.copy(
                isScanningCareTag = false,
                careTagNotice = formatCareTagSummary(careTag),
            )
        }
    }

    fun dismissCareTagNotice() {
        _uiState.update { it.copy(careTagNotice = null) }
    }

    fun toggleSpeechDictation() {
        val state = _uiState.value
        val gateway = speechGateway
        if (gateway == null || !state.speechAvailable || gateway.activeEngine == AtelierSpeechEngineKind.UNAVAILABLE) {
            _uiState.update {
                it.copy(
                    speechStatus = it.speechStatus.copy(
                        isListening = false,
                        errorMessage = "Voice input unavailable on this device.",
                    ),
                )
            }
            return
        }
        if (state.speechStatus.isListening) {
            stopSpeechDictation()
            return
        }
        speechJob?.cancel()
        _uiState.update {
            it.copy(
                speechStatus = AtelierSpeechStatus(
                    engine = gateway.activeEngine,
                    isListening = true,
                    partialTranscript = "",
                    finalTranscript = null,
                    errorMessage = null,
                ),
            )
        }
        speechJob = viewModelScope.launch {
            try {
                gateway.listen().collect { nextStatus ->
                    _uiState.update { it.copy(speechStatus = nextStatus) }
                }
                _uiState.update {
                    it.copy(speechStatus = it.speechStatus.copy(isListening = false))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        speechStatus = it.speechStatus.copy(
                            isListening = false,
                            errorMessage = "Speech recognition failed. Try again.",
                        ),
                    )
                }
            }
        }
    }

    fun stopSpeechDictation() {
        speechJob?.cancel()
        speechJob = null
        speechGateway?.stop()
        _uiState.update {
            it.copy(speechStatus = it.speechStatus.copy(isListening = false))
        }
    }

    fun applyVoiceTranscriptToName(transcript: String) {
        val cleaned = sanitizeGarmentNameInput(transcript).trim()
        if (cleaned.isBlank()) return
        updateName(cleaned)
    }

    fun clearSpeechTranscript() {
        _uiState.update {
            it.copy(
                speechStatus = it.speechStatus.copy(
                    partialTranscript = "",
                    finalTranscript = null,
                    errorMessage = null,
                ),
            )
        }
    }

    private fun formatCareTagSummary(careTag: CareTagInfo): String {
        val parts = ArrayList<String>(4)
        if (careTag.fibers.isNotEmpty()) {
            parts.add(careTag.fibers.joinToString(" · ") { "${it.percentage}% ${it.material}" })
        } else if (careTag.inferredFabric != null) {
            parts.add(careTag.inferredFabric!!.displayName())
        }
        careTag.brandName?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        if (careTag.inferredRainSensitive == true) {
            parts.add("Rain-sensitive")
        }
        if (careTag.careWarnings.isNotEmpty()) {
            parts.addAll(careTag.careWarnings)
        }
        return if (parts.isEmpty()) {
            "No fiber details recognized — try a closer care label photo."
        } else {
            "Care label: ${parts.joinToString(" · ")}"
        }
    }

    fun saveCurrentGarment(onAllFinished: () -> Unit) {
        val state = _uiState.value
        val draft = state.currentDraft ?: return
        if (state.isSaving) return

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val garment = draft.toGarment(nowEpochMs = clockMs())
            try {
                repository.upsertGarment(garment, embeddingFp16 = draft.embeddingFp16)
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
        careTagJob?.cancel()
        careTagJob = null
        stopSpeechDictation()
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        val careTagToDelete = pendingCareTagFile
        pendingCareTagFile = null
        val pathsToDelete = synchronized(unsavedCutoutPaths) {
            val copy = unsavedCutoutPaths.toList()
            unsavedCutoutPaths.clear()
            copy
        }
        viewModelScope.launch {
            ingestionGateway.deleteTempFile(captureToDelete)
            ingestionGateway.deleteTempFile(careTagToDelete)
            for (path in pathsToDelete) {
                ingestionGateway.discardCutout(path)
            }
            _uiState.update {
                it.copy(
                    stage = AddGarmentStage.CAPTURE_OR_PICK,
                    reviewQueue = emptyList(),
                    currentReviewIndex = 0,
                    isOutfitSplitResult = false,
                    isSaving = false,
                    isScanningCareTag = false,
                    careTagNotice = null,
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
        ingestionJob?.cancel()
        ingestionJob = null
        careTagJob?.cancel()
        careTagJob = null
        speechJob?.cancel()
        speechJob = null
        speechGateway?.stop()
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        val careTagToDelete = pendingCareTagFile
        pendingCareTagFile = null
        val leftover = synchronized(unsavedCutoutPaths) {
            val copy = unsavedCutoutPaths.toList()
            unsavedCutoutPaths.clear()
            copy
        }
        if (captureToDelete != null || careTagToDelete != null || leftover.isNotEmpty()) {
            CoroutineScope(SupervisorJob() + cleanupDispatcher).launch {
                runCatching { ingestionGateway.deleteTempFile(captureToDelete) }
                runCatching { ingestionGateway.deleteTempFile(careTagToDelete) }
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
                    edgeAiTagNotice = null,
                    isScanningCareTag = false,
                    careTagNotice = null,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    stage = AddGarmentStage.CAPTURE_OR_PICK,
                    reviewQueue = emptyList(),
                    currentReviewIndex = 0,
                    isOutfitSplitResult = false,
                    savedCount = nextSavedCount,
                    isSaving = false,
                    isScanningCareTag = false,
                    careTagNotice = null,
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
