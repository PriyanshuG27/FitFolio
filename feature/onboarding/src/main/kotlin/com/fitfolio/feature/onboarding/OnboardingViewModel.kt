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
import com.fitfolio.core.model.UserColorProfile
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class OnboardingStep {
    AI_MODELS_SETUP,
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
) {
    val isBackBlocked: Boolean
        get() = isCapturingPhoto || scanStage == FaceScanStage.PROCESSING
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
)

@HiltViewModel
class OnboardingViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val faceScanGateway: FaceScanGateway,
    private val modelManager: ModelManager? = null,
    private val cleanupDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        faceScanGateway: FaceScanGateway,
        modelManager: ModelManager,
    ) : this(
        repository = repository,
        faceScanGateway = faceScanGateway,
        modelManager = modelManager,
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
    ) { profiles, ctrl ->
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
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OnboardingUiState(modelsStatus = modelManager?.status?.value ?: MlModelsStatus()),
    )

    fun selectStep(step: OnboardingStep) {
        if (controls.value.isCapturingPhoto || controls.value.scanStage == FaceScanStage.PROCESSING) return
        controls.update { it.copy(step = step, errorMessage = null) }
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
        if (state.isCapturingPhoto || state.scanStage == FaceScanStage.PROCESSING) return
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
