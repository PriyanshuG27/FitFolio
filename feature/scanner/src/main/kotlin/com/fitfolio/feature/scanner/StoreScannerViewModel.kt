package com.fitfolio.feature.scanner

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.feature.scanner.di.StoreScannerGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

private data class ScannerControlsState(
    val stage: StoreScannerStage = StoreScannerStage.CAPTURE,
    val cameraPermission: ScannerCameraPermissionState = ScannerCameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val draft: CandidateScanDraft? = null,
    val showMoreAttributes: Boolean = false,
    val errorMessage: String? = null,
)

private data class ScannerClosetSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
    val tasteModel: UserTasteModelState? = null,
)

@HiltViewModel
class StoreScannerViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scannerGateway: StoreScannerGateway,
    private val modelManager: ModelManager? = null,
    private val weatherRepository: WeatherRepository? = null,
    private val simulator: StoreScannerSimulator = StoreScannerSimulator(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    initialLane: OccasionLane = OccasionLane.COLLEGE,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        scannerGateway: StoreScannerGateway,
        modelManager: ModelManager,
        weatherRepository: WeatherRepository,
        neuralScorer: NeuralCompatibilityScorer,
    ) : this(
        repository = repository,
        scannerGateway = scannerGateway,
        modelManager = modelManager,
        weatherRepository = weatherRepository,
        simulator = StoreScannerSimulator(OutfitScoringEngine(neuralScorer = neuralScorer)),
        clockMs = System::currentTimeMillis,
        initialLane = OccasionLane.COLLEGE,
    )

    private val controls = MutableStateFlow(ScannerControlsState(selectedLane = initialLane))
    private val closetEmbeddingsFlow = MutableStateFlow<List<GarmentEmbedding>>(emptyList())
    private val modelsStatusFlow: StateFlow<MlModelsStatus> =
        modelManager?.status ?: MutableStateFlow(MlModelsStatus())

    private val _uiState = MutableStateFlow(StoreScannerUiState(selectedLane = initialLane))
    val uiState: StateFlow<StoreScannerUiState> = _uiState.asStateFlow()

    @Volatile
    private var pendingCaptureFile: File? = null

    private var analyzeJob: Job? = null

    private val wardrobeSnapshotFlow = combine(
        combine(
            repository.observeGarments(),
            repository.observePairEdges(),
            repository.observeColorProfiles(),
            repository.observeWeather(),
            repository.observeTotalWoreCount(),
        ) { garments, edges, profiles, weather, totalWore ->
            ScannerClosetSnapshot(
                garments = garments,
                edges = edges,
                profiles = profiles,
                weather = weather ?: WeatherContext(),
                totalWoreCount = totalWore,
            )
        },
        repository.observeUserTasteModel(),
    ) { snapshot, tasteModel ->
        snapshot.copy(tasteModel = tasteModel)
    }

    init {
        viewModelScope.launch {
            try {
                weatherRepository?.syncIfStale(forceRefresh = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Offline or transient weather failures fall back safely to cached/default weather.
            }
        }

        viewModelScope.launch {
            repository.observeGarments().collect {
                val embeddings = try {
                    repository.getAllEmbeddings()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
                closetEmbeddingsFlow.value = embeddings
            }
        }

        viewModelScope.launch {
            combine(
                wardrobeSnapshotFlow,
                closetEmbeddingsFlow,
                modelsStatusFlow,
                controls,
            ) { snapshot, embeddings, modelsStatus, ctrl ->
                val activeDraft = ctrl.draft
                val report = if (ctrl.stage == StoreScannerStage.REPORT && activeDraft != null) {
                    val scoringContext = ScoringContext.fromProfiles(
                        lane = ctrl.selectedLane,
                        weather = snapshot.weather,
                        nowEpochMs = clockMs(),
                        profiles = snapshot.profiles,
                        pairEdges = snapshot.edges,
                        totalLoggedWears = snapshot.totalWoreCount,
                        embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
                        preferenceFeedbackCount = maxOf(
                            TasteGraphEngine.estimatePreferenceFeedbackCount(snapshot.edges),
                            snapshot.tasteModel?.updateCount ?: 0,
                        ),
                        banditState = snapshot.tasteModel,
                    )
                    simulator.simulate(
                        candidate = activeDraft.toCandidateGarment(),
                        candidateNormalizedEmbedding = activeDraft.normalizedEmbedding,
                        closet = snapshot.garments,
                        closetEmbeddings = embeddings,
                        scoringContext = scoringContext,
                    )
                } else {
                    null
                }

                StoreScannerUiState(
                    stage = ctrl.stage,
                    cameraPermission = ctrl.cameraPermission,
                    isCapturingPhoto = ctrl.isCapturingPhoto,
                    selectedLane = ctrl.selectedLane,
                    weather = snapshot.weather,
                    closetSize = snapshot.garments.count { it.isAvailable },
                    modelsStatus = modelsStatus,
                    draft = activeDraft,
                    report = report,
                    showMoreAttributes = ctrl.showMoreAttributes,
                    errorMessage = ctrl.errorMessage,
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    fun syncInitialCameraPermission(granted: Boolean, shouldShowRationale: Boolean) {
        controls.update { state ->
            val nextPermission = when {
                granted -> ScannerCameraPermissionState.GRANTED
                state.cameraPermission == ScannerCameraPermissionState.PERMANENTLY_DENIED ->
                    ScannerCameraPermissionState.PERMANENTLY_DENIED
                shouldShowRationale -> ScannerCameraPermissionState.DENIED_CAN_RETRY
                else -> state.cameraPermission
            }
            state.copy(cameraPermission = nextPermission)
        }
    }

    fun onCameraPermissionResult(granted: Boolean, shouldShowRationale: Boolean) {
        controls.update { state ->
            val nextPermission = when {
                granted -> ScannerCameraPermissionState.GRANTED
                shouldShowRationale -> ScannerCameraPermissionState.DENIED_CAN_RETRY
                else -> ScannerCameraPermissionState.PERMANENTLY_DENIED
            }
            state.copy(cameraPermission = nextPermission)
        }
    }

    fun onResumeCameraPermissionCheck(granted: Boolean, shouldShowRationale: Boolean = false) {
        controls.update { state ->
            val nextPermission = when {
                granted -> ScannerCameraPermissionState.GRANTED
                state.cameraPermission == ScannerCameraPermissionState.GRANTED -> {
                    if (shouldShowRationale) {
                        ScannerCameraPermissionState.DENIED_CAN_RETRY
                    } else {
                        ScannerCameraPermissionState.PERMANENTLY_DENIED
                    }
                }
                else -> state.cameraPermission
            }
            if (nextPermission == state.cameraPermission) state else state.copy(cameraPermission = nextPermission)
        }
    }

    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        scannerGateway.createCameraCaptureTarget()

    fun onCaptureStarted(tempFile: File? = null) {
        pendingCaptureFile = tempFile
        controls.update { it.copy(isCapturingPhoto = true, errorMessage = null) }
    }

    fun onCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingCaptureFile
        pendingCaptureFile = null
        runCatching { scannerGateway.deleteTempFile(fileToDelete) }
        controls.update {
            it.copy(
                isCapturingPhoto = false,
                errorMessage = "Could not capture photo. Try again or pick an image from Gallery.",
            )
        }
    }

    fun onImageCaptured(contentUri: Uri) {
        controls.update { it.copy(isCapturingPhoto = false) }
        onImageSelected(contentUri)
    }

    fun onImageSelected(uri: Uri) {
        if (controls.value.stage == StoreScannerStage.ANALYZING) return

        val captureFileForJob = pendingCaptureFile
        controls.update {
            it.copy(
                stage = StoreScannerStage.ANALYZING,
                isCapturingPhoto = false,
                draft = null,
                showMoreAttributes = false,
                errorMessage = null,
            )
        }

        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch {
            try {
                val analysis = scannerGateway.analyzeEphemeralGarment(uri)
                val refreshedEmbeddings = try {
                    repository.getAllEmbeddings()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    closetEmbeddingsFlow.value
                }
                closetEmbeddingsFlow.value = refreshedEmbeddings

                val draft = CandidateScanDraft.fromAnalysis(analysis)
                controls.update {
                    it.copy(
                        stage = StoreScannerStage.REPORT,
                        draft = draft,
                        showMoreAttributes = false,
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        stage = StoreScannerStage.CAPTURE,
                        draft = null,
                        errorMessage = "Could not isolate garment from photo. Try even lighting or another photo.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingCaptureFile === captureFileForJob) {
                        pendingCaptureFile = null
                        runCatching { scannerGateway.deleteTempFile(captureFileForJob) }
                    }
                }
            }
        }
    }

    fun selectLane(lane: OccasionLane) {
        controls.update { it.copy(selectedLane = lane) }
    }

    fun selectPrimaryColor(color: ColorBucket) {
        updateDraft { draft ->
            val nextLightness = if (color == draft.analysis.primaryColor) {
                draft.analysis.lightnessTier
            } else {
                color.defaultLightness
            }
            val clearedSecondary = if (draft.selectedSecondaryColor == color) {
                null
            } else {
                draft.selectedSecondaryColor
            }
            draft.copy(
                selectedPrimaryColor = color,
                selectedSecondaryColor = clearedSecondary,
                selectedLightnessTier = nextLightness,
            )
        }
    }

    fun selectSecondaryColor(color: ColorBucket?) {
        updateDraft { draft ->
            val sanitized = if (color == draft.selectedPrimaryColor) null else color
            draft.copy(selectedSecondaryColor = sanitized)
        }
    }

    fun selectSlotFilter(slot: GarmentSlot) {
        val draft = controls.value.draft ?: return
        if (draft.selectedSlot == slot) return
        val firstForSlot = draft.availablePresets.firstOrNull { it.slot == slot }
        if (firstForSlot != null) {
            selectCategoryPreset(firstForSlot)
        } else {
            updateDraft { it.copy(selectedSlot = slot) }
        }
    }

    fun selectCategoryPreset(preset: CategoryDefault) {
        updateDraft { draft ->
            draft.copy(
                selectedPreset = preset,
                selectedSlot = preset.slot,
                customSubCategory = preset.subCategory,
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
        val sanitized = sanitizeSubCategoryInput(subCategory)
        updateDraft { it.copy(customSubCategory = sanitized) }
    }

    fun updateFit(fit: GarmentFit) {
        updateDraft { it.copy(selectedFit = fit) }
    }

    fun updatePattern(pattern: GarmentPattern) {
        updateDraft { it.copy(selectedPattern = pattern) }
    }

    fun updateFabric(fabric: FabricClass) {
        updateDraft { it.copy(selectedFabric = fabric) }
    }

    fun updateWarmth(warmth: WarmthTier) {
        updateDraft { it.copy(selectedWarmth = warmth) }
    }

    fun updateFormality(formality: Int) {
        updateDraft { it.copy(selectedFormality = formality.coerceIn(1, 5)) }
    }

    fun toggleOccasion(lane: OccasionLane) {
        updateDraft { draft ->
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

    fun toggleShowMoreAttributes() {
        controls.update { it.copy(showMoreAttributes = !it.showMoreAttributes) }
    }

    fun downloadModelsOnWifi() {
        modelManager?.enqueueWifiModelDownload(includeOutfitSplitter = true)
    }

    fun cancelModelDownloads() {
        modelManager?.cancelDownloads()
    }

    fun dismissError() {
        controls.update { it.copy(errorMessage = null) }
    }

    /**
     * Explicitly clears all ephemeral in-memory bytes & embeddings and deletes any pending temp capture.
     */
    fun resetScan() {
        clearEphemeralStateAndTempFiles()
    }

    override fun onCleared() {
        clearEphemeralStateAndTempFiles()
        super.onCleared()
    }

    private fun clearEphemeralStateAndTempFiles() {
        analyzeJob?.cancel()
        analyzeJob = null
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        if (captureToDelete != null) {
            runCatching { scannerGateway.deleteTempFile(captureToDelete) }
        }
        controls.update { current ->
            current.copy(
                stage = StoreScannerStage.CAPTURE,
                isCapturingPhoto = false,
                draft = null,
                showMoreAttributes = false,
                errorMessage = null,
            )
        }
        _uiState.update { current ->
            current.copy(
                stage = StoreScannerStage.CAPTURE,
                isCapturingPhoto = false,
                draft = null,
                report = null,
                showMoreAttributes = false,
                errorMessage = null,
            )
        }
    }

    private inline fun updateDraft(transform: (CandidateScanDraft) -> CandidateScanDraft) {
        controls.update { state ->
            val currentDraft = state.draft ?: return@update state
            state.copy(draft = transform(currentDraft))
        }
    }
}
