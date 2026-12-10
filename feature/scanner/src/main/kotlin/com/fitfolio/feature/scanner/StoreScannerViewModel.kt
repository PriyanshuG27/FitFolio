package com.fitfolio.feature.scanner

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.feature.scanner.di.ScannerSpeechGateway
import com.fitfolio.feature.scanner.di.StoreScannerGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

private data class ScannerControlsState(
    val activeTab: StoreScannerTab = StoreScannerTab.SCAN,
    val stage: StoreScannerStage = StoreScannerStage.CAPTURE,
    val cameraPermission: ScannerCameraPermissionState = ScannerCameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val draft: CandidateScanDraft? = null,
    val showMoreAttributes: Boolean = false,
    val brandNoteInput: String = "",
    val priceNoteInput: String = "",
    val savedWishlistItemId: String? = null,
    val isSavingToWishlist: Boolean = false,
    val promotingWishlistId: String? = null,
    val compareCandidateAId: String? = null,
    val compareCandidateBId: String? = null,
    val isScanningHangTag: Boolean = false,
    val scannedHangTag: CareTagInfo? = null,
    val mirrorStage: MirrorCheckStage = MirrorCheckStage.PREVIEW_FRAMING,
    val mirrorStillness: MirrorStillnessState = MirrorStillnessState(),
    val mirrorCheckResult: LiveMirrorCheckResult? = null,
    val speechAvailable: Boolean = false,
    val speechStatus: AtelierSpeechStatus = AtelierSpeechStatus(),
    val statusMessage: String? = null,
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

private data class LiveClosetContext(
    val garments: List<Garment>,
    val embeddings: List<GarmentEmbedding>,
    val weather: WeatherContext,
    val scoringContext: ScoringContext,
)

internal object WishlistCutoutStorage {
    fun writeCutoutWebp(
        wishlistDir: File,
        fileName: String,
        webpBytes: ByteArray,
    ): String {
        require(webpBytes.isNotEmpty()) { "Wishlist cutout bytes must not be empty" }
        val relativePath = CutoutPathValidator.validateRelativeWishlistPath(
            rawPath = "${CutoutPathValidator.WISHLIST_SUBDIR_PREFIX}$fileName",
            allowEmpty = false,
        )
        wishlistDir.mkdirs()
        val destination = CutoutPathValidator.resolveWishlistFile(wishlistDir, relativePath)
        val tmpFile = File(destination.parentFile, ".${destination.name}.tmp_${UUID.randomUUID()}")
        try {
            FileOutputStream(tmpFile).use { out ->
                out.write(webpBytes)
                out.fd.sync()
            }
            if (!tmpFile.renameTo(destination)) {
                if (destination.exists()) {
                    destination.delete()
                }
                check(tmpFile.renameTo(destination)) {
                    "Failed to move staged wishlist cutout into ${destination.name}"
                }
            }
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        }
        return relativePath
    }

    fun deleteCutoutIfPresent(wishlistDir: File, rawPath: String) {
        if (rawPath.isBlank()) return
        val file = runCatching {
            CutoutPathValidator.resolveWishlistFile(wishlistDir, rawPath)
        }.getOrNull()
        if (file != null && file.exists()) {
            file.delete()
        }
    }
}

@HiltViewModel
class StoreScannerViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scannerGateway: StoreScannerGateway,
    private val modelManager: ModelManager? = null,
    private val weatherRepository: WeatherRepository? = null,
    private val simulator: StoreScannerSimulator = StoreScannerSimulator(),
    private val storagePaths: StoragePaths? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
    initialLane: OccasionLane = OccasionLane.COLLEGE,
    private val speechGateway: ScannerSpeechGateway? = null,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        scannerGateway: StoreScannerGateway,
        modelManager: ModelManager,
        weatherRepository: WeatherRepository,
        neuralScorer: NeuralCompatibilityScorer,
        storagePaths: StoragePaths,
        speechGateway: ScannerSpeechGateway,
    ) : this(
        repository = repository,
        scannerGateway = scannerGateway,
        modelManager = modelManager,
        weatherRepository = weatherRepository,
        simulator = StoreScannerSimulator(OutfitScoringEngine(neuralScorer = neuralScorer)),
        storagePaths = storagePaths,
        ioDispatcher = Dispatchers.IO,
        clockMs = System::currentTimeMillis,
        initialLane = OccasionLane.COLLEGE,
        speechGateway = speechGateway,
    )

    private val controls = MutableStateFlow(ScannerControlsState(selectedLane = initialLane))
    private val closetEmbeddingsFlow = MutableStateFlow<List<GarmentEmbedding>>(emptyList())
    private val modelsStatusFlow: StateFlow<MlModelsStatus> =
        modelManager?.status ?: MutableStateFlow(MlModelsStatus())

    private val _uiState = MutableStateFlow(StoreScannerUiState(selectedLane = initialLane))
    val uiState: StateFlow<StoreScannerUiState> = _uiState.asStateFlow()

    @Volatile
    private var pendingCaptureFile: File? = null

    @Volatile
    private var pendingHangTagFile: File? = null

    @Volatile
    private var pendingMirrorCaptureFile: File? = null

    private var analyzeJob: Job? = null
    private var hangTagJob: Job? = null
    private var mirrorJob: Job? = null
    private var speechJob: Job? = null
    private val mirrorFrameBusy = AtomicBoolean(false)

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

    private val selectedLaneFlow = controls
        .map { it.selectedLane }
        .distinctUntilChanged()

    private val liveClosetContextFlow = combine(
        wardrobeSnapshotFlow,
        closetEmbeddingsFlow,
        selectedLaneFlow,
    ) { snapshot, embeddings, lane ->
        val scoringContext = ScoringContext.fromProfiles(
            lane = lane,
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
        LiveClosetContext(
            garments = snapshot.garments,
            embeddings = embeddings,
            weather = snapshot.weather,
            scoringContext = scoringContext,
        )
    }

    private val liveContextAndWishlistFlow = combine(
        liveClosetContextFlow,
        repository.observeWishlistItems(),
    ) { liveCtx, wishlistItems ->
        val evaluated = wishlistItems.map { item ->
            simulator.evaluateWishlistItem(
                item = item,
                closet = liveCtx.garments,
                closetEmbeddings = liveCtx.embeddings,
                scoringContext = liveCtx.scoringContext,
                includeLaneBreakdown = true,
            )
        }
        liveCtx to evaluated
    }

    init {
        viewModelScope.launch {
            if (speechGateway != null) {
                controls.update {
                    it.copy(speechStatus = it.speechStatus.copy(engine = speechGateway.activeEngine))
                }
                val available = runCatching { speechGateway.isAvailable() }.getOrDefault(false)
                controls.update { state ->
                    state.copy(
                        speechAvailable = available,
                        speechStatus = state.speechStatus.copy(engine = speechGateway.activeEngine),
                    )
                }
            }
        }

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
                liveContextAndWishlistFlow,
                modelsStatusFlow,
                controls,
            ) { (liveCtx, evaluatedWishlist), modelsStatus, ctrl ->
                val activeDraft = ctrl.draft
                val effectiveScoringContext = if (ctrl.selectedLane == liveCtx.scoringContext.lane) {
                    liveCtx.scoringContext
                } else {
                    liveCtx.scoringContext.copy(lane = ctrl.selectedLane)
                }
                val report = if (ctrl.stage == StoreScannerStage.REPORT && activeDraft != null) {
                    simulator.simulate(
                        candidate = activeDraft.toCandidateGarment(),
                        candidateNormalizedEmbedding = activeDraft.normalizedEmbedding,
                        closet = liveCtx.garments,
                        closetEmbeddings = liveCtx.embeddings,
                        scoringContext = effectiveScoringContext,
                        retailPriceAmount = StoreScannerSimulator.parseRetailPriceAmount(ctrl.priceNoteInput)
                            ?: ctrl.scannedHangTag?.retailPriceAmount,
                        careTagInfo = ctrl.scannedHangTag,
                    )
                } else {
                    null
                }

                val wishlistIds = evaluatedWishlist.map { it.id }
                val resolvedAId: String?
                val resolvedBId: String?
                val comparison: WishlistComparisonResult?
                if (evaluatedWishlist.size >= 2) {
                    val aId = ctrl.compareCandidateAId?.takeIf { it in wishlistIds } ?: wishlistIds[0]
                    val bId = ctrl.compareCandidateBId?.takeIf { it in wishlistIds && it != aId }
                        ?: wishlistIds.first { it != aId }
                    val evalA = evaluatedWishlist.first { it.id == aId }
                    val evalB = evaluatedWishlist.first { it.id == bId }
                    resolvedAId = aId
                    resolvedBId = bId
                    comparison = simulator.compareWishlistItems(
                        evalA = evalA,
                        evalB = evalB,
                        selectedLane = effectiveScoringContext.lane,
                    )
                } else {
                    resolvedAId = wishlistIds.firstOrNull()
                    resolvedBId = null
                    comparison = null
                }

                StoreScannerUiState(
                    activeTab = ctrl.activeTab,
                    stage = ctrl.stage,
                    cameraPermission = ctrl.cameraPermission,
                    isCapturingPhoto = ctrl.isCapturingPhoto,
                    selectedLane = ctrl.selectedLane,
                    weather = liveCtx.weather,
                    closetSize = liveCtx.garments.count { !it.isDraft && it.isAvailable },
                    modelsStatus = modelsStatus,
                    draft = activeDraft,
                    report = report,
                    showMoreAttributes = ctrl.showMoreAttributes,
                    brandNoteInput = ctrl.brandNoteInput,
                    priceNoteInput = ctrl.priceNoteInput,
                    savedWishlistItemId = ctrl.savedWishlistItemId,
                    isSavingToWishlist = ctrl.isSavingToWishlist,
                    promotingWishlistId = ctrl.promotingWishlistId,
                    evaluatedWishlist = evaluatedWishlist,
                    compareCandidateAId = resolvedAId,
                    compareCandidateBId = resolvedBId,
                    comparison = comparison,
                    isScanningHangTag = ctrl.isScanningHangTag,
                    scannedHangTag = ctrl.scannedHangTag,
                    mirrorStage = ctrl.mirrorStage,
                    mirrorStillness = ctrl.mirrorStillness,
                    mirrorCheckResult = ctrl.mirrorCheckResult,
                    speechAvailable = ctrl.speechAvailable,
                    speechStatus = ctrl.speechStatus,
                    statusMessage = ctrl.statusMessage,
                    errorMessage = ctrl.errorMessage,
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    fun selectTab(tab: StoreScannerTab) {
        if (controls.value.stage == StoreScannerStage.ANALYZING && tab == StoreScannerTab.WISHLIST) return
        controls.update { it.copy(activeTab = tab, errorMessage = null) }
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
        controls.update { it.copy(isCapturingPhoto = true, errorMessage = null, statusMessage = null) }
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
                activeTab = StoreScannerTab.SCAN,
                stage = StoreScannerStage.ANALYZING,
                isCapturingPhoto = false,
                draft = null,
                showMoreAttributes = false,
                brandNoteInput = "",
                priceNoteInput = "",
                savedWishlistItemId = null,
                scannedHangTag = null,
                statusMessage = null,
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
                        activeTab = StoreScannerTab.SCAN,
                        stage = StoreScannerStage.REPORT,
                        draft = draft,
                        showMoreAttributes = false,
                        savedWishlistItemId = null,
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

    fun updateBrandNote(note: String) {
        val sanitized = sanitizeNoteInput(note, MAX_BRAND_NOTE_LENGTH)
        controls.update { it.copy(brandNoteInput = sanitized, savedWishlistItemId = null) }
    }

    fun updatePriceNote(note: String) {
        val sanitized = sanitizeNoteInput(note, MAX_PRICE_NOTE_LENGTH)
        controls.update { it.copy(priceNoteInput = sanitized, savedWishlistItemId = null) }
    }

    fun onHangTagCaptureStarted(tempFile: File? = null) {
        pendingHangTagFile = tempFile
        controls.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun onHangTagCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingHangTagFile
        pendingHangTagFile = null
        runCatching { scannerGateway.deleteTempFile(fileToDelete) }
        controls.update {
            it.copy(
                isScanningHangTag = false,
                errorMessage = "Could not capture hang tag photo. Try again or pick from Gallery.",
            )
        }
    }

    fun scanHangTag(sourceUri: Uri) {
        if (controls.value.isScanningHangTag) return
        val captureFileForJob = pendingHangTagFile
        controls.update { it.copy(isScanningHangTag = true, errorMessage = null, statusMessage = null) }

        hangTagJob?.cancel()
        hangTagJob = viewModelScope.launch {
            try {
                val info = scannerGateway.scanHangTag(sourceUri)
                applyHangTagResult(info)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isScanningHangTag = false,
                        errorMessage = "Could not read hang tag — adjust lighting or enter brand/price manually.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingHangTagFile === captureFileForJob) {
                        pendingHangTagFile = null
                        runCatching { scannerGateway.deleteTempFile(captureFileForJob) }
                    }
                }
            }
        }
    }

    fun applyHangTagResult(careTag: CareTagInfo) {
        val parsedBrand = careTag.brandName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { sanitizeNoteInput(it, MAX_BRAND_NOTE_LENGTH) }
        val parsedPrice = careTag.retailPriceAmount
            ?.let { formatHangTagPrice(it, careTag.retailCurrencyCode) }
            ?.let { sanitizeNoteInput(it, MAX_PRICE_NOTE_LENGTH) }

        controls.update { state ->
            val updatedDraft = state.draft?.let { current ->
                current.copy(
                    selectedFabric = careTag.inferredFabric ?: current.selectedFabric,
                    rainSensitive = if (careTag.inferredRainSensitive == true) true else current.rainSensitive,
                )
            }
            state.copy(
                isScanningHangTag = false,
                scannedHangTag = careTag,
                brandNoteInput = parsedBrand ?: state.brandNoteInput,
                priceNoteInput = parsedPrice ?: state.priceNoteInput,
                draft = updatedDraft,
                savedWishlistItemId = null,
                statusMessage = buildHangTagStatusMessage(careTag, parsedBrand, parsedPrice),
                errorMessage = null,
            )
        }
    }

    /**
     * Pure-Kotlin 800 ms stillness tick for Live Mirror Outfit Check.
     * Resets when full-body framing drops or movement exceeds threshold; returns true at >= 800 ms.
     */
    fun updateMirrorFramingTick(
        isFullBodyVisible: Boolean,
        confidence: Float,
        motionDelta: Float = 0f,
        nowEpochMs: Long = clockMs(),
        message: String = "",
    ): Boolean {
        val currentCtrl = controls.value
        if (currentCtrl.mirrorStage != MirrorCheckStage.PREVIEW_FRAMING) {
            return false
        }
        val nextStillness = MirrorStillnessTracker.onFramingTick(
            current = currentCtrl.mirrorStillness,
            isFullBodyVisible = isFullBodyVisible,
            confidence = confidence,
            motionDelta = motionDelta,
            nowEpochMs = nowEpochMs,
            message = message,
        )
        controls.update { it.copy(mirrorStillness = nextStillness) }
        return nextStillness.shouldTriggerCapture
    }

    fun processMirrorPreviewFrame(
        bitmap: Bitmap,
        motionDelta: Float = 0f,
        nowEpochMs: Long = clockMs(),
    ) {
        val ctrl = controls.value
        if (ctrl.activeTab != StoreScannerTab.MIRROR_CHECK ||
            ctrl.mirrorStage != MirrorCheckStage.PREVIEW_FRAMING
        ) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }
        if (!mirrorFrameBusy.compareAndSet(false, true)) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }
        viewModelScope.launch {
            var handedOffToAnalyzer = false
            try {
                val assessment = scannerGateway.assessMirrorFraming(bitmap)
                val shouldTrigger = updateMirrorFramingTick(
                    isFullBodyVisible = assessment.isFullBodyVisible,
                    confidence = assessment.confidence,
                    motionDelta = motionDelta,
                    nowEpochMs = nowEpochMs,
                    message = assessment.message,
                )
                if (shouldTrigger) {
                    handedOffToAnalyzer = true
                    analyzeMirrorBitmap(bitmap)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep live preview responsive even if a single frame fails assessment.
            } finally {
                mirrorFrameBusy.set(false)
                if (!handedOffToAnalyzer && !bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    fun captureMirrorBitmap(bitmap: Bitmap) {
        if (controls.value.mirrorStage == MirrorCheckStage.ANALYZING) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }
        analyzeMirrorBitmap(bitmap)
    }

    fun onMirrorCaptureStarted(tempFile: File? = null) {
        pendingMirrorCaptureFile = tempFile
        controls.update { it.copy(isCapturingPhoto = true, errorMessage = null, statusMessage = null) }
    }

    fun onMirrorCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingMirrorCaptureFile
        pendingMirrorCaptureFile = null
        runCatching { scannerGateway.deleteTempFile(fileToDelete) }
        controls.update {
            it.copy(
                isCapturingPhoto = false,
                mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                errorMessage = "Could not capture mirror photo. Try again or pick an image.",
            )
        }
    }

    fun onMirrorPhotoSelected(uri: Uri) {
        if (controls.value.mirrorStage == MirrorCheckStage.ANALYZING) return
        val captureFileForJob = pendingMirrorCaptureFile
        controls.update {
            it.copy(
                activeTab = StoreScannerTab.MIRROR_CHECK,
                mirrorStage = MirrorCheckStage.ANALYZING,
                isCapturingPhoto = false,
                mirrorCheckResult = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
        mirrorJob?.cancel()
        mirrorJob = viewModelScope.launch {
            try {
                val (garments, embeddings, ctx) = loadMirrorClosetAndContext()
                val result = scannerGateway.analyzeMirrorCheckFromUri(
                    sourceUri = uri,
                    closetGarments = garments,
                    closetEmbeddings = embeddings,
                    scoringContext = ctx,
                )
                applyMirrorCheckResult(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                        mirrorStillness = MirrorStillnessTracker.reset(),
                        errorMessage = "Could not analyze mirror outfit photo. Try clear full-body framing.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingMirrorCaptureFile === captureFileForJob) {
                        pendingMirrorCaptureFile = null
                        runCatching { scannerGateway.deleteTempFile(captureFileForJob) }
                    }
                }
            }
        }
    }

    fun applyMirrorCheckResult(result: LiveMirrorCheckResult) {
        controls.update {
            it.copy(
                activeTab = StoreScannerTab.MIRROR_CHECK,
                mirrorStage = MirrorCheckStage.RESULT,
                isCapturingPhoto = false,
                mirrorCheckResult = result,
                errorMessage = null,
            )
        }
    }

    fun resetMirrorCheck() {
        mirrorJob?.cancel()
        mirrorJob = null
        val captureToDelete = pendingMirrorCaptureFile
        pendingMirrorCaptureFile = null
        if (captureToDelete != null) {
            runCatching { scannerGateway.deleteTempFile(captureToDelete) }
        }
        controls.update {
            it.copy(
                mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                isCapturingPhoto = false,
                mirrorStillness = MirrorStillnessTracker.reset(),
                mirrorCheckResult = null,
                errorMessage = null,
            )
        }
    }

    fun toggleSpeechDictation() {
        val state = controls.value
        val gateway = speechGateway
        if (gateway == null || !state.speechAvailable || gateway.activeEngine == AtelierSpeechEngineKind.UNAVAILABLE) {
            controls.update {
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
        controls.update {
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
                    controls.update { it.copy(speechStatus = nextStatus) }
                }
                controls.update {
                    it.copy(speechStatus = it.speechStatus.copy(isListening = false))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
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
        controls.update {
            it.copy(speechStatus = it.speechStatus.copy(isListening = false))
        }
    }

    fun applyVoiceTranscriptToBrandNote(transcript: String) {
        val cleaned = sanitizeNoteInput(transcript.trim(), MAX_BRAND_NOTE_LENGTH)
        if (cleaned.isBlank()) return
        updateBrandNote(cleaned)
    }

    fun applyVoiceTranscriptToMirrorQuery(transcript: String) {
        val normalized = transcript.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return
        val matchedLane = when {
            normalized.contains("gym") || normalized.contains("workout") || normalized.contains("run") -> OccasionLane.GYM
            normalized.contains("date") || normalized.contains("dinner") || normalized.contains("evening") -> OccasionLane.DATE
            normalized.contains("outing") || normalized.contains("friend") || normalized.contains("weekend") -> OccasionLane.OUTING
            normalized.contains("college") || normalized.contains("class") || normalized.contains("campus") -> OccasionLane.COLLEGE
            normalized.contains("regular") || normalized.contains("casual") || normalized.contains("everyday") -> OccasionLane.REGULAR
            else -> null
        }
        if (matchedLane != null) {
            selectLane(matchedLane)
            controls.update {
                it.copy(statusMessage = "Mirror lane set to ${matchedLane.displayName}")
            }
        } else {
            controls.update {
                it.copy(statusMessage = "Voice note: ${transcript.trim()}")
            }
        }
    }

    fun clearSpeechTranscript() {
        controls.update {
            it.copy(
                speechStatus = it.speechStatus.copy(
                    partialTranscript = "",
                    finalTranscript = null,
                    errorMessage = null,
                ),
            )
        }
    }

    private fun analyzeMirrorBitmap(bitmap: Bitmap) {
        controls.update {
            it.copy(
                activeTab = StoreScannerTab.MIRROR_CHECK,
                mirrorStage = MirrorCheckStage.ANALYZING,
                isCapturingPhoto = false,
                mirrorCheckResult = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
        mirrorJob?.cancel()
        mirrorJob = viewModelScope.launch {
            try {
                val (garments, embeddings, ctx) = loadMirrorClosetAndContext()
                val result = scannerGateway.analyzeMirrorCheck(
                    bitmap = bitmap,
                    closetGarments = garments,
                    closetEmbeddings = embeddings,
                    scoringContext = ctx,
                )
                applyMirrorCheckResult(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                        mirrorStillness = MirrorStillnessTracker.reset(),
                        errorMessage = "Could not analyze mirror outfit photo. Try clear full-body framing.",
                    )
                }
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    private suspend fun loadMirrorClosetAndContext(): Triple<List<Garment>, List<GarmentEmbedding>, ScoringContext> {
        val now = clockMs()
        val garments = repository.getAllGarments(now).filter { !it.isDraft && it.isAvailable }
        val embeddings = repository.getAllEmbeddings()
        val edges = repository.getAllPairEdges()
        val profiles = repository.getColorProfiles()
        val weather = repository.getWeather() ?: WeatherContext()
        val totalWore = repository.getTotalWoreCount()
        val taste = repository.getUserTasteModel()
        val ctx = ScoringContext.fromProfiles(
            lane = controls.value.selectedLane,
            weather = weather,
            nowEpochMs = now,
            profiles = profiles,
            pairEdges = edges,
            totalLoggedWears = totalWore,
            embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
            preferenceFeedbackCount = maxOf(
                TasteGraphEngine.estimatePreferenceFeedbackCount(edges),
                taste?.updateCount ?: 0,
            ),
            banditState = taste,
        )
        return Triple(garments, embeddings, ctx)
    }

    private fun formatHangTagPrice(amount: Double, currencyCode: String?): String {
        val numeric = if (amount % 1.0 == 0.0) {
            amount.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", amount)
        }
        val code = currencyCode?.trim()?.uppercase(Locale.US).orEmpty()
        return when (code) {
            "", "USD", "$" -> "$$numeric"
            "EUR", "€" -> "€$numeric"
            "GBP", "£" -> "£$numeric"
            "INR", "₹" -> "₹$numeric"
            else -> "$code $numeric"
        }
    }

    private fun buildHangTagStatusMessage(
        careTag: CareTagInfo,
        brand: String?,
        price: String?,
    ): String {
        val parts = ArrayList<String>(4)
        brand?.let { parts.add(it) }
        price?.let { parts.add(it) }
        if (careTag.fibers.isNotEmpty()) {
            parts.add(careTag.fibers.joinToString(" · ") { "${it.percentage}% ${it.material}" })
        } else {
            careTag.inferredFabric?.let { parts.add(it.displayName()) }
        }
        if (careTag.inferredRainSensitive == true) {
            parts.add("Rain-sensitive")
        }
        return if (parts.isEmpty()) {
            "No hang-tag details detected — try closer focus."
        } else {
            "Hang tag: ${parts.joinToString(" · ")}"
        }
    }

    /**
     * Persists the active ephemeral store scan to `store_wishlist` + `filesDir/wishlist/<id>.webp`
     * without touching `garments` or `filesDir/cutouts/`.
     */
    fun saveCurrentScanToWishlist(
        priceNoteOverride: String? = null,
        brandNoteOverride: String? = null,
    ) {
        val currentCtrl = controls.value
        val draft = currentCtrl.draft ?: return
        if (currentCtrl.stage != StoreScannerStage.REPORT || currentCtrl.isSavingToWishlist) return

        val candidate = draft.toCandidateGarment()
        val currentState = _uiState.value
        val currentReport = currentState.report
        val cleanPrice = sanitizeNoteInput(priceNoteOverride ?: currentCtrl.priceNoteInput, MAX_PRICE_NOTE_LENGTH)
            .trim()
            .ifBlank { null }
        val cleanBrand = sanitizeNoteInput(brandNoteOverride ?: currentCtrl.brandNoteInput, MAX_BRAND_NOTE_LENGTH)
            .trim()
            .ifBlank { null }

        controls.update { it.copy(isSavingToWishlist = true, errorMessage = null, statusMessage = null) }

        viewModelScope.launch {
            val wishlistId = "wish_${UUID.randomUUID().toString().replace("-", "").take(24)}"
            var writtenRelativePath = ""
            try {
                val webpBytes = draft.previewCutoutWebpBytes
                if (webpBytes != null && webpBytes.isNotEmpty()) {
                    val paths = storagePaths
                        ?: throw IllegalStateException("Wishlist storage directory is not configured")
                    writtenRelativePath = withContext(ioDispatcher) {
                        WishlistCutoutStorage.writeCutoutWebp(
                            wishlistDir = paths.wishlistDir,
                            fileName = "$wishlistId.webp",
                            webpBytes = webpBytes,
                        )
                    }
                }

                val embeddingBytes = resolveValidEmbeddingBytes(draft)
                val reportSnapshot = currentReport ?: run {
                    val garments = repository.getAllGarments(clockMs())
                    val embeddings = repository.getAllEmbeddings()
                    val edges = repository.getAllPairEdges()
                    val profiles = repository.getColorProfiles()
                    val weather = repository.getWeather() ?: WeatherContext()
                    val totalWore = repository.getTotalWoreCount()
                    val taste = repository.getUserTasteModel()
                    val ctx = ScoringContext.fromProfiles(
                        lane = currentCtrl.selectedLane,
                        weather = weather,
                        nowEpochMs = clockMs(),
                        profiles = profiles,
                        pairEdges = edges,
                        totalLoggedWears = totalWore,
                        embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
                        preferenceFeedbackCount = maxOf(
                            TasteGraphEngine.estimatePreferenceFeedbackCount(edges),
                            taste?.updateCount ?: 0,
                        ),
                        banditState = taste,
                    )
                    simulator.simulate(
                        candidate = candidate,
                        candidateNormalizedEmbedding = draft.normalizedEmbedding,
                        closet = garments,
                        closetEmbeddings = embeddings,
                        scoringContext = ctx,
                    )
                }

                val wishlistItem = StoreWishlistItem(
                    id = wishlistId,
                    slot = candidate.slot,
                    subCategory = candidate.subCategory,
                    primaryColor = candidate.primaryColor,
                    lightnessTier = candidate.lightnessTier,
                    formality = candidate.formality,
                    warmth = candidate.warmth,
                    fit = candidate.fit,
                    fabric = candidate.fabric,
                    occasions = candidate.occasions,
                    cutoutPath = writtenRelativePath,
                    embeddingFp16 = embeddingBytes,
                    priceNote = cleanPrice,
                    brandNote = cleanBrand,
                    addedEpochMs = clockMs(),
                    lastVersatilityPct = reportSnapshot.versatilityPct.coerceIn(0, 100),
                    lastNewOutfitsCount = reportSnapshot.unlocked82PlusCount.coerceAtLeast(0),
                )

                repository.upsertWishlistItem(wishlistItem)

                controls.update {
                    it.copy(
                        isSavingToWishlist = false,
                        savedWishlistItemId = wishlistId,
                        statusMessage = "Saved ${candidate.name} to Wishlist",
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                if (writtenRelativePath.isNotEmpty() && storagePaths != null) {
                    withContext(NonCancellable) {
                        WishlistCutoutStorage.deleteCutoutIfPresent(storagePaths.wishlistDir, writtenRelativePath)
                    }
                }
                throw ce
            } catch (_: Throwable) {
                if (writtenRelativePath.isNotEmpty() && storagePaths != null) {
                    withContext(NonCancellable) {
                        WishlistCutoutStorage.deleteCutoutIfPresent(storagePaths.wishlistDir, writtenRelativePath)
                    }
                }
                controls.update {
                    it.copy(
                        isSavingToWishlist = false,
                        errorMessage = "Could not save item to wishlist.",
                    )
                }
            }
        }
    }

    fun selectCompareCandidateA(wishlistId: String) {
        val validIds = _uiState.value.evaluatedWishlist.mapTo(HashSet()) { it.id }
        if (wishlistId !in validIds) return
        val currentA = _uiState.value.compareCandidateAId
        val currentB = _uiState.value.compareCandidateBId
        controls.update { ctrl ->
            if (wishlistId == currentB) {
                ctrl.copy(compareCandidateAId = wishlistId, compareCandidateBId = currentA)
            } else {
                ctrl.copy(compareCandidateAId = wishlistId, compareCandidateBId = currentB)
            }
        }
    }

    fun selectCompareCandidateB(wishlistId: String) {
        val validIds = _uiState.value.evaluatedWishlist.mapTo(HashSet()) { it.id }
        if (wishlistId !in validIds) return
        val currentA = _uiState.value.compareCandidateAId
        val currentB = _uiState.value.compareCandidateBId
        controls.update { ctrl ->
            if (wishlistId == currentA) {
                ctrl.copy(compareCandidateAId = currentB, compareCandidateBId = wishlistId)
            } else {
                ctrl.copy(compareCandidateAId = currentA, compareCandidateBId = wishlistId)
            }
        }
    }

    /**
     * 1-tap `"Bought This"`: atomically moves cutout `wishlist/` -> `cutouts/`, inserts confirmed
     * [Garment] into `garments`, and deletes the `store_wishlist` row.
     */
    fun promoteWishlistItemToCloset(
        wishlistId: String,
        nameOverride: String? = null,
    ) {
        if (wishlistId.isBlank() || controls.value.promotingWishlistId != null) return
        controls.update { it.copy(promotingWishlistId = wishlistId, errorMessage = null, statusMessage = null) }

        viewModelScope.launch {
            try {
                val item = _uiState.value.wishlistItems.firstOrNull { it.id == wishlistId }
                    ?: repository.getWishlistItem(wishlistId)
                if (item == null) {
                    controls.update {
                        it.copy(
                            promotingWishlistId = null,
                            errorMessage = "Wishlist item could not be found.",
                        )
                    }
                    return@launch
                }
                val defaultName = listOfNotNull(
                    item.brandNote?.takeIf { it.isNotBlank() },
                    "${item.primaryColor.displayLabel()} ${item.subCategory}",
                ).joinToString(" ")
                val finalName = sanitizeSubCategoryInput(nameOverride ?: defaultName)
                    .trim()
                    .ifBlank { item.subCategory }

                val promoted = withContext(ioDispatcher) {
                    repository.promoteWishlistItemToCloset(wishlistId = wishlistId, name = finalName)
                }
                if (promoted == null) {
                    controls.update {
                        it.copy(
                            promotingWishlistId = null,
                            errorMessage = "Could not move item to your closet.",
                        )
                    }
                } else {
                    controls.update { ctrl ->
                        ctrl.copy(
                            promotingWishlistId = null,
                            savedWishlistItemId = if (ctrl.savedWishlistItemId == wishlistId) null else ctrl.savedWishlistItemId,
                            statusMessage = "Added \"${promoted.name}\" to your Closet",
                            errorMessage = null,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        promotingWishlistId = null,
                        errorMessage = "Could not move item to your closet.",
                    )
                }
            }
        }
    }

    /**
     * Removes a candidate from `store_wishlist` and deletes its `filesDir/wishlist/` file.
     */
    fun deleteWishlistItem(wishlistId: String) {
        if (wishlistId.isBlank()) return
        viewModelScope.launch {
            try {
                val cutoutPath = _uiState.value.wishlistItems.firstOrNull { it.id == wishlistId }?.cutoutPath
                    ?: repository.getWishlistItem(wishlistId)?.cutoutPath.orEmpty()
                withContext(ioDispatcher) {
                    repository.deleteWishlistItem(wishlistId)
                    if (cutoutPath.isNotEmpty() && storagePaths != null) {
                        WishlistCutoutStorage.deleteCutoutIfPresent(storagePaths.wishlistDir, cutoutPath)
                    }
                }
                controls.update { ctrl ->
                    ctrl.copy(
                        savedWishlistItemId = if (ctrl.savedWishlistItemId == wishlistId) null else ctrl.savedWishlistItemId,
                        statusMessage = "Removed from Wishlist",
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(errorMessage = "Could not delete item from wishlist.")
                }
            }
        }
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

    fun dismissStatusMessage() {
        controls.update { it.copy(statusMessage = null) }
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

    private fun resolveValidEmbeddingBytes(draft: CandidateScanDraft): ByteArray {
        val fp16 = draft.embeddingFp16
        if (fp16 != null && fp16.size == Float16Codec.EMBEDDING_BYTE_SIZE) {
            return fp16
        }
        val norm = draft.normalizedEmbedding
        if (norm != null && norm.size == Float16Codec.EMBEDDING_DIMENSIONS && norm.all { it.isFinite() }) {
            return Float16Codec.encodeEmbedding(norm)
        }
        return ByteArray(0)
    }

    private fun clearEphemeralStateAndTempFiles() {
        analyzeJob?.cancel()
        analyzeJob = null
        hangTagJob?.cancel()
        hangTagJob = null
        mirrorJob?.cancel()
        mirrorJob = null
        speechJob?.cancel()
        speechJob = null
        speechGateway?.stop()
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        val hangTagToDelete = pendingHangTagFile
        pendingHangTagFile = null
        val mirrorToDelete = pendingMirrorCaptureFile
        pendingMirrorCaptureFile = null
        if (captureToDelete != null) {
            runCatching { scannerGateway.deleteTempFile(captureToDelete) }
        }
        if (hangTagToDelete != null) {
            runCatching { scannerGateway.deleteTempFile(hangTagToDelete) }
        }
        if (mirrorToDelete != null) {
            runCatching { scannerGateway.deleteTempFile(mirrorToDelete) }
        }
        controls.update { current ->
            current.copy(
                stage = StoreScannerStage.CAPTURE,
                isCapturingPhoto = false,
                draft = null,
                showMoreAttributes = false,
                brandNoteInput = "",
                priceNoteInput = "",
                savedWishlistItemId = null,
                isSavingToWishlist = false,
                isScanningHangTag = false,
                scannedHangTag = null,
                mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                mirrorStillness = MirrorStillnessTracker.reset(),
                mirrorCheckResult = null,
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
                brandNoteInput = "",
                priceNoteInput = "",
                savedWishlistItemId = null,
                isSavingToWishlist = false,
                isScanningHangTag = false,
                scannedHangTag = null,
                mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                mirrorStillness = MirrorStillnessTracker.reset(),
                mirrorCheckResult = null,
                errorMessage = null,
            )
        }
    }

    private inline fun updateDraft(transform: (CandidateScanDraft) -> CandidateScanDraft) {
        controls.update { state ->
            val currentDraft = state.draft ?: return@update state
            state.copy(
                draft = transform(currentDraft),
                savedWishlistItemId = null,
            )
        }
    }
}
