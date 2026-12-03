package com.fitfolio.feature.onboarding

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.face.FaceScanOutcome
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.scoring.StyleQuizArchetype
import com.fitfolio.core.scoring.StyleQuizResponse
import com.fitfolio.core.scoring.StyleQuizSeeder
import com.fitfolio.feature.onboarding.di.FaceScanGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class OnboardingStep {
    WELCOME,
    AI_MODELS_SETUP,
    STYLE_QUIZ,
    FACE_SCAN,
    COLOR_CALIBRATION,
}

enum class FaceScanStage {
    CAPTURE_OR_PICK,
    PROCESSING,
    RESULT,
}

enum class FaceCameraPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED,
}

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.FACE_SCAN,
    val scanStage: FaceScanStage = FaceScanStage.CAPTURE_OR_PICK,
    val cameraPermission: FaceCameraPermissionState = FaceCameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val derivedProfile: FaceUndertoneProfile? = null,
    val colorProfilesByBucket: Map<ColorBucket, UserColorProfile> = emptyMap(),
    val overrideCount: Int = 0,
    val autoScanCount: Int = 0,
    val modelsStatus: MlModelsStatus = MlModelsStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val quizDeck: List<StyleQuizArchetype> = StyleQuizSeeder.defaultDeck,
    val quizCurrentIndex: Int = 0,
    val quizResponsesCount: Int = 0,
    val isSavingQuiz: Boolean = false,
    val isQuizCompleted: Boolean = false,
    val seededTasteUpdateCount: Int? = null,
    val hasCompletedOnboarding: Boolean = false,
) {
    val currentQuizCard: StyleQuizArchetype?
        get() = quizDeck.getOrNull(quizCurrentIndex)

    val isBackBlocked: Boolean
        get() = isCapturingPhoto || scanStage == FaceScanStage.PROCESSING || isSavingQuiz
}

private data class OnboardingControlsState(
    val step: OnboardingStep = OnboardingStep.FACE_SCAN,
    val scanStage: FaceScanStage = FaceScanStage.CAPTURE_OR_PICK,
    val cameraPermission: FaceCameraPermissionState = FaceCameraPermissionState.NOT_REQUESTED,
    val isCapturingPhoto: Boolean = false,
    val derivedProfile: FaceUndertoneProfile? = null,
    val modelsStatus: MlModelsStatus = MlModelsStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val quizDeck: List<StyleQuizArchetype> = StyleQuizSeeder.defaultDeck,
    val quizHistory: List<StyleQuizResponse?> = emptyList(),
    val isSavingQuiz: Boolean = false,
    val isQuizCompleted: Boolean = false,
    val seededTasteUpdateCount: Int? = null,
)

@HiltViewModel
class OnboardingViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val faceScanGateway: FaceScanGateway,
    private val modelManager: ModelManager? = null,
    private val onboardingPreferences: FitFolioOnboardingPreferences? = null,
    private val cleanupDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        faceScanGateway: FaceScanGateway,
        modelManager: ModelManager,
        onboardingPreferences: FitFolioOnboardingPreferences,
    ) : this(
        repository = repository,
        faceScanGateway = faceScanGateway,
        modelManager = modelManager,
        onboardingPreferences = onboardingPreferences,
        cleanupDispatcher = Dispatchers.IO,
    )

    private val controls = MutableStateFlow(
        OnboardingControlsState(
            modelsStatus = modelManager?.status?.value ?: MlModelsStatus(),
        ),
    )

    @Volatile
    private var pendingCaptureFile: File? = null
    private var scanJob: Job? = null

    init {
        if (modelManager != null) {
            modelManager.refreshStatus()
            controls.update { it.copy(modelsStatus = modelManager.status.value) }
            viewModelScope.launch {
                modelManager.status.collect { status ->
                    if (status.allFullStackReady) {
                        modelManager.setModelOnboardingCompleted(true)
                    }
                    controls.update { it.copy(modelsStatus = status) }
                }
            }
        }
    }

    val uiState: StateFlow<OnboardingUiState> = combine(
        repository.observeColorProfiles(),
        controls,
        onboardingPreferences?.hasCompletedOnboardingFlow ?: flowOf(false),
    ) { profiles, ctrl, onboardingDone ->
        val byBucket = profiles.associateBy { it.colorBucket }
        OnboardingUiState(
            step = ctrl.step,
            scanStage = ctrl.scanStage,
            cameraPermission = ctrl.cameraPermission,
            isCapturingPhoto = ctrl.isCapturingPhoto,
            derivedProfile = ctrl.derivedProfile,
            colorProfilesByBucket = byBucket,
            overrideCount = profiles.count { it.source == ColorProfileSource.USER_OVERRIDE },
            autoScanCount = profiles.count { it.source == ColorProfileSource.AUTO_SCAN },
            modelsStatus = ctrl.modelsStatus,
            statusMessage = ctrl.statusMessage,
            errorMessage = ctrl.errorMessage,
            quizDeck = ctrl.quizDeck,
            quizCurrentIndex = ctrl.quizHistory.size,
            quizResponsesCount = ctrl.quizHistory.count { it != null },
            isSavingQuiz = ctrl.isSavingQuiz,
            isQuizCompleted = ctrl.isQuizCompleted,
            seededTasteUpdateCount = ctrl.seededTasteUpdateCount,
            hasCompletedOnboarding = onboardingDone,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OnboardingUiState(
            modelsStatus = modelManager?.status?.value ?: MlModelsStatus(),
            hasCompletedOnboarding = onboardingPreferences?.hasCompletedOnboarding ?: false,
        ),
    )

    fun selectStep(step: OnboardingStep) {
        val current = controls.value
        if (current.isCapturingPhoto || current.scanStage == FaceScanStage.PROCESSING || current.isSavingQuiz) return
        controls.update { it.copy(step = step, errorMessage = null) }
    }

    fun getStartedFromWelcome() {
        val current = controls.value
        if (current.isCapturingPhoto || current.scanStage == FaceScanStage.PROCESSING || current.isSavingQuiz) return
        controls.update {
            it.copy(
                step = OnboardingStep.STYLE_QUIZ,
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun skipOnboarding(onExit: (() -> Unit)? = null) {
        val current = controls.value
        if (current.isCapturingPhoto || current.scanStage == FaceScanStage.PROCESSING || current.isSavingQuiz) return
        completeOnboarding()
        controls.update {
            it.copy(
                statusMessage = "Onboarding skipped — customize preferences anytime in Settings.",
                errorMessage = null,
            )
        }
        if (onExit != null) {
            cleanupAndExit(onExit)
        }
    }

    fun completeOnboarding() {
        onboardingPreferences?.markOnboardingCompleted()
        modelManager?.setModelOnboardingCompleted(true)
    }

    fun rateStyleQuizCard(rating: OutfitRatingLevel) {
        advanceStyleQuizCard(rating = rating)
    }

    fun skipStyleQuizCard() {
        advanceStyleQuizCard(rating = null)
    }

    fun undoLastQuizCard() {
        val current = controls.value
        if (current.isSavingQuiz || current.isQuizCompleted || current.quizHistory.isEmpty()) return
        controls.update {
            it.copy(
                quizHistory = it.quizHistory.dropLast(1),
                errorMessage = null,
            )
        }
    }

    fun skipStyleQuiz() {
        val current = controls.value
        if (current.isSavingQuiz) return
        controls.update {
            it.copy(
                step = OnboardingStep.FACE_SCAN,
                statusMessage = "Skipped style quiz — FitFolio will learn from your daily outfit ratings.",
                errorMessage = null,
            )
        }
    }

    fun retakeStyleQuiz() {
        if (controls.value.isSavingQuiz) return
        controls.update {
            it.copy(
                step = OnboardingStep.STYLE_QUIZ,
                quizHistory = emptyList(),
                isQuizCompleted = false,
                seededTasteUpdateCount = null,
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    private fun advanceStyleQuizCard(rating: OutfitRatingLevel?) {
        val current = controls.value
        if (current.isSavingQuiz || current.isQuizCompleted) return
        val card = current.quizDeck.getOrNull(current.quizHistory.size) ?: return
        val previousHistory = current.quizHistory
        val nextHistory = previousHistory + rating?.let { StyleQuizResponse(card, it) }

        if (nextHistory.size < current.quizDeck.size) {
            controls.update {
                it.copy(
                    quizHistory = nextHistory,
                    errorMessage = null,
                )
            }
            return
        }

        val responses = nextHistory.filterNotNull()
        if (responses.isEmpty()) {
            controls.update {
                it.copy(
                    quizHistory = nextHistory,
                    isSavingQuiz = false,
                    isQuizCompleted = true,
                    seededTasteUpdateCount = 0,
                    statusMessage = "Style quiz skipped — FitFolio will learn as you rate daily looks.",
                    errorMessage = null,
                )
            }
            return
        }

        controls.update {
            it.copy(
                quizHistory = nextHistory,
                isSavingQuiz = true,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val existingState = repository.getUserTasteModel() ?: UserTasteModelState.initial()
                val seeded = PersonalTasteBandit.seedFromStyleQuiz(
                    initialState = existingState,
                    responses = responses,
                )
                repository.saveUserTasteModel(seeded)
                controls.update {
                    it.copy(
                        isSavingQuiz = false,
                        isQuizCompleted = true,
                        seededTasteUpdateCount = seeded.updateCount,
                        statusMessage = "Style DNA saved (${seeded.updateCount} offline taste updates).",
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        quizHistory = previousHistory,
                        isSavingQuiz = false,
                        errorMessage = "Could not save style quiz preferences locally. Please retry.",
                    )
                }
            }
        }
    }

    fun syncInitialCameraPermission(granted: Boolean, shouldShowRationale: Boolean) {
        controls.update { state ->
            val next = when {
                granted -> FaceCameraPermissionState.GRANTED
                state.cameraPermission == FaceCameraPermissionState.PERMANENTLY_DENIED ->
                    FaceCameraPermissionState.PERMANENTLY_DENIED
                shouldShowRationale -> FaceCameraPermissionState.DENIED_CAN_RETRY
                else -> state.cameraPermission
            }
            state.copy(cameraPermission = next)
        }
    }

    fun onCameraPermissionResult(granted: Boolean, shouldShowRationale: Boolean) {
        controls.update { state ->
            val next = when {
                granted -> FaceCameraPermissionState.GRANTED
                shouldShowRationale -> FaceCameraPermissionState.DENIED_CAN_RETRY
                else -> FaceCameraPermissionState.PERMANENTLY_DENIED
            }
            state.copy(cameraPermission = next)
        }
    }

    fun onResumeCameraPermissionCheck(granted: Boolean, shouldShowRationale: Boolean = false) {
        controls.update { state ->
            val next = when {
                granted -> FaceCameraPermissionState.GRANTED
                state.cameraPermission == FaceCameraPermissionState.GRANTED -> {
                    if (shouldShowRationale) {
                        FaceCameraPermissionState.DENIED_CAN_RETRY
                    } else {
                        FaceCameraPermissionState.PERMANENTLY_DENIED
                    }
                }
                else -> state.cameraPermission
            }
            if (next == state.cameraPermission) state else state.copy(cameraPermission = next)
        }
    }

    fun downloadFaceLandmarkerOnWifi() {
        val manager = modelManager ?: return
        runCatching {
            manager.enqueueFaceLandmarkerDownload()
        }.onFailure {
            controls.update {
                it.copy(errorMessage = "Could not queue Face Landmarker download.")
            }
        }
    }

    fun downloadAllRecommendedModels() {
        val manager = modelManager ?: return
        runCatching {
            manager.enqueueAllRecommendedDownloads()
        }.onSuccess {
            controls.update {
                it.copy(
                    statusMessage = "Downloading full AI suite (~524 MB) for best accuracy...",
                    errorMessage = null,
                )
            }
        }.onFailure {
            controls.update {
                it.copy(errorMessage = "Could not queue AI suite download. Check storage/network.")
            }
        }
    }

    fun markModelOnboardingCompleted() {
        modelManager?.setModelOnboardingCompleted(true)
    }

    fun confirmSkipModelDownloads() {
        modelManager?.setModelOnboardingCompleted(true)
        controls.update {
            it.copy(
                step = OnboardingStep.FACE_SCAN,
                statusMessage = "Skipped full AI downloads — camera scanning & outfit results will be limited.",
                errorMessage = null,
            )
        }
    }

    fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
        faceScanGateway.createCameraCaptureTarget()

    fun onCaptureStarted(tempFile: File? = null) {
        pendingCaptureFile = tempFile
        controls.update {
            it.copy(
                isCapturingPhoto = true,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun onCaptureFailed(tempFile: File? = null) {
        val fileToDelete = tempFile ?: pendingCaptureFile
        pendingCaptureFile = null
        faceScanGateway.deleteTempFile(fileToDelete)
        controls.update {
            it.copy(
                isCapturingPhoto = false,
                errorMessage = "Could not capture selfie. Try again or use Photo Picker.",
            )
        }
    }

    fun onSelfieCaptured(contentUri: Uri) {
        controls.update { it.copy(isCapturingPhoto = false) }
        onSelfieSelected(contentUri)
    }

    fun onSelfieSelected(uri: Uri) {
        val current = controls.value
        if (current.scanStage == FaceScanStage.PROCESSING) return
        val captureFileForJob = pendingCaptureFile

        controls.update {
            it.copy(
                step = OnboardingStep.FACE_SCAN,
                scanStage = FaceScanStage.PROCESSING,
                isCapturingPhoto = false,
                errorMessage = null,
                statusMessage = null,
            )
        }

        scanJob = viewModelScope.launch {
            try {
                when (val outcome = faceScanGateway.processSelfieUri(uri)) {
                    is FaceScanOutcome.Success -> {
                        repository.saveAutoScanColorProfiles(outcome.colorProfiles)
                        controls.update {
                            it.copy(
                                scanStage = FaceScanStage.RESULT,
                                derivedProfile = outcome.profile,
                                statusMessage = "Daylight scan complete (temp image deleted). Existing manual overrides were preserved.",
                                errorMessage = null,
                            )
                        }
                    }

                    FaceScanOutcome.NoFaceDetected -> {
                        controls.update {
                            it.copy(
                                scanStage = FaceScanStage.CAPTURE_OR_PICK,
                                errorMessage = "No clear face detected. Face a daylight window directly and retry.",
                            )
                        }
                    }

                    FaceScanOutcome.ModelUnavailable -> {
                        controls.update {
                            it.copy(
                                scanStage = FaceScanStage.CAPTURE_OR_PICK,
                                errorMessage = "Face Landmarker model is not downloaded yet. Download the model or use 2-minute Visual Calibration below.",
                            )
                        }
                    }

                    is FaceScanOutcome.Error -> {
                        controls.update {
                            it.copy(
                                scanStage = FaceScanStage.CAPTURE_OR_PICK,
                                errorMessage = "Unable to analyze selfie locally. Try another daylight photo or manual calibration.",
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        scanStage = FaceScanStage.CAPTURE_OR_PICK,
                        errorMessage = "Face scan interrupted. No image was stored.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (captureFileForJob != null && pendingCaptureFile === captureFileForJob) {
                        pendingCaptureFile = null
                        runCatching { faceScanGateway.deleteTempFile(captureFileForJob) }
                    }
                }
            }
        }
    }

    fun rescanFace() {
        if (controls.value.isCapturingPhoto || controls.value.scanStage == FaceScanStage.PROCESSING) return
        controls.update {
            it.copy(
                step = OnboardingStep.FACE_SCAN,
                scanStage = FaceScanStage.CAPTURE_OR_PICK,
                errorMessage = null,
            )
        }
    }

    fun setUserColorOverride(bucket: ColorBucket, modifier: Double) {
        val clamped = modifier.coerceIn(-1.0, 1.0)
        viewModelScope.launch {
            runCatching { repository.saveUserColorOverride(bucket, clamped) }
                .onSuccess {
                    controls.update {
                        it.copy(
                            statusMessage = "Saved manual override — S_face updated immediately.",
                            errorMessage = null,
                        )
                    }
                }
                .onFailure {
                    controls.update {
                        it.copy(errorMessage = "Could not save color override.")
                    }
                }
        }
    }

    fun resetAllProfiles(clearOverrides: Boolean = false) {
        viewModelScope.launch {
            runCatching { repository.resetAutoScan(clearOverrides = clearOverrides) }
                .onSuccess {
                    controls.update {
                        it.copy(
                            derivedProfile = if (clearOverrides) null else it.derivedProfile,
                            statusMessage = if (clearOverrides) {
                                "Cleared all face scan & manual color overrides."
                            } else {
                                "Cleared auto-scan values while keeping manual overrides."
                            },
                        )
                    }
                }
        }
    }

    fun cleanupAndExit(onExit: () -> Unit) {
        val state = controls.value
        if (state.isCapturingPhoto || state.scanStage == FaceScanStage.PROCESSING || state.isSavingQuiz) return
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        viewModelScope.launch {
            withContext(NonCancellable) {
                runCatching { faceScanGateway.deleteTempFile(captureToDelete) }
            }
            onExit()
        }
    }

    fun dismissBanner() {
        controls.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        scanJob?.cancel()
        scanJob = null
        val captureToDelete = pendingCaptureFile
        pendingCaptureFile = null
        if (captureToDelete != null) {
            CoroutineScope(SupervisorJob() + cleanupDispatcher).launch {
                runCatching { faceScanGateway.deleteTempFile(captureToDelete) }
            }
        }
    }
}
