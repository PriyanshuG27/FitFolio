package com.fitfolio.feature.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorGroup
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierCameraPreview
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.openAppSettings
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OnboardingRoute(
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    startInCalibration: Boolean = false,
    startWithAiSetup: Boolean = false,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(startInCalibration, startWithAiSetup) {
        when {
            startWithAiSetup -> viewModel.selectStep(OnboardingStep.AI_MODELS_SETUP)
            startInCalibration -> viewModel.selectStep(OnboardingStep.COLOR_CALIBRATION)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onSelfieSelected(uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
        } ?: false
        viewModel.onCameraPermissionResult(granted = granted, shouldShowRationale = showRationale)
    }

    LaunchedEffect(context, activity) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
        } ?: false
        viewModel.syncInitialCameraPermission(granted = granted, shouldShowRationale = showRationale)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                val showRationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
                } ?: false
                viewModel.onResumeCameraPermissionCheck(granted = granted, shouldShowRationale = showRationale)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = true) {
        if (!uiState.isBackBlocked) {
            viewModel.cleanupAndExit(onBack)
        }
    }

    OnboardingScreen(
        uiState = uiState,
        onBackClick = {
            if (!uiState.isBackBlocked) {
                viewModel.cleanupAndExit(onBack)
            }
        },
        onDoneClick = {
            if (!uiState.isBackBlocked) {
                viewModel.markModelOnboardingCompleted()
                viewModel.cleanupAndExit(onDone)
            }
        },
        onSelectStep = viewModel::selectStep,
        onRequestCameraPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
        onOpenAppSettings = { openAppSettings(context) },
        onPickFromGallery = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onCapturePhoto = { imageCapture ->
            val target = viewModel.createCameraCaptureTarget()
            viewModel.onCaptureStarted(target.file)
            val outputOptions = ImageCapture.OutputFileOptions.Builder(target.file).build()
            runCatching {
                imageCapture.takePicture(
                    outputOptions,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            viewModel.onSelfieCaptured(target.contentUri)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            viewModel.onCaptureFailed(target.file)
                        }
                    },
                )
            }.onFailure {
                viewModel.onCaptureFailed(target.file)
            }
        },
        onDownloadFaceModel = viewModel::downloadFaceLandmarkerOnWifi,
        onRescan = viewModel::rescanFace,
        onSetColorOverride = viewModel::setUserColorOverride,
        onResetProfiles = viewModel::resetAllProfiles,
        onDismissBanner = viewModel::dismissBanner,
        onDownloadAllModels = viewModel::downloadAllRecommendedModels,
        onConfirmSkipAiSetup = viewModel::confirmSkipModelDownloads,
        modifier = modifier,
    )
}

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onBackClick: () -> Unit,
    onDoneClick: () -> Unit,
    onSelectStep: (OnboardingStep) -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    onDownloadFaceModel: () -> Unit,
    onRescan: () -> Unit,
    onSetColorOverride: (ColorBucket, Double) -> Unit,
    onResetProfiles: (Boolean) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
    onDownloadAllModels: () -> Unit = {},
    onConfirmSkipAiSetup: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "COLOR CALIBRATION",
                title = "Face & Color Profile",
                subtitle = "Processed 100% locally — photo never saved",
                onBackClick = onBackClick,
                backEnabled = !uiState.isBackBlocked,
                actions = {
                    Surface(
                        onClick = onDoneClick,
                        enabled = !uiState.isBackBlocked,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 38.dp)
                            .pressableScale(enabled = !uiState.isBackBlocked, pressedScale = 0.95f),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Done",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            StepToggleRow(
                currentStep = uiState.step,
                enabled = !uiState.isBackBlocked,
                onSelectStep = onSelectStep,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            AtelierNoticeBanner(
                text = uiState.statusMessage,
                isError = false,
                onDismiss = onDismissBanner,
            )
            AtelierNoticeBanner(
                text = uiState.errorMessage,
                isError = true,
                onDismiss = onDismissBanner,
            )

            when (uiState.step) {
                OnboardingStep.AI_MODELS_SETUP -> {
                    AiModelsSetupStepContent(
                        modelsStatus = uiState.modelsStatus,
                        onDownloadAllModels = onDownloadAllModels,
                        onContinueToFaceScan = { onSelectStep(OnboardingStep.FACE_SCAN) },
                        onConfirmSkipAiSetup = onConfirmSkipAiSetup,
                        modifier = Modifier.weight(1f),
                    )
                }

                OnboardingStep.FACE_SCAN -> {
                    FaceScanStepContent(
                        uiState = uiState,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onOpenAppSettings = onOpenAppSettings,
                        onPickFromGallery = onPickFromGallery,
                        onCapturePhoto = onCapturePhoto,
                        onDownloadFaceModel = onDownloadFaceModel,
                        onRescan = onRescan,
                        onProceedToCalibration = { onSelectStep(OnboardingStep.COLOR_CALIBRATION) },
                        modifier = Modifier.weight(1f),
                    )
                }

                OnboardingStep.COLOR_CALIBRATION -> {
                    VisualCalibrationStepContent(
                        profilesByBucket = uiState.colorProfilesByBucket,
                        overrideCount = uiState.overrideCount,
                        autoScanCount = uiState.autoScanCount,
                        onSetColorOverride = onSetColorOverride,
                        onResetOverrides = { onResetProfiles(true) },
                        onDoneClick = onDoneClick,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepToggleRow(
    currentStep: OnboardingStep,
    enabled: Boolean,
    onSelectStep: (OnboardingStep) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = if (currentStep == OnboardingStep.AI_MODELS_SETUP) {
        listOf(
            OnboardingStep.AI_MODELS_SETUP to "1. AI Models",
            OnboardingStep.FACE_SCAN to "2. Face Scan",
            OnboardingStep.COLOR_CALIBRATION to "3. Colors",
        )
    } else {
        listOf(
            OnboardingStep.FACE_SCAN to "1. Daylight Scan",
            OnboardingStep.COLOR_CALIBRATION to "2. Color Calibration",
        )
    }
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        options.forEachIndexed { index, (step, label) ->
            SegmentedButton(
                selected = currentStep == step,
                onClick = { onSelectStep(step) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size,
                ),
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun AiModelsSetupStepContent(
    modelsStatus: MlModelsStatus,
    onDownloadAllModels: () -> Unit,
    onContinueToFaceScan: () -> Unit,
    onConfirmSkipAiSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    var showSkipWarningDialog by remember { mutableStateOf(false) }
    val isDownloading = modelsStatus.downloadState == ModelDownloadState.QUEUED_WIFI ||
        modelsStatus.downloadState == ModelDownloadState.DOWNLOADING

    if (showSkipWarningDialog) {
        AlertDialog(
            onDismissRequest = { showSkipWarningDialog = false },
            title = { Text("Skip AI Model Downloads?") },
            text = {
                Text(
                    "If you don't download these models, you will get poor results — garment scanning, clean cutouts, outfit splitting, face color analysis, and local Edge-AI styling will be disabled or fall back to basic heuristics.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSkipWarningDialog = false
                        onDownloadAllModels()
                    },
                ) {
                    Text("Download All Now")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSkipWarningDialog = false
                        onConfirmSkipAiSetup()
                    },
                ) {
                    Text(
                        text = "Skip Anyway (Poor Results)",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AtelierStudioCard(
            shape = RoundedCornerShape(26.dp),
            containerColor = semantic.studioCard,
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = CircleShape,
                    color = semantic.bronzeSoft,
                ) {
                    Text(
                        text = "REQUIRED FOR BEST RESULTS",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
                Text(
                    text = "Download Full On-Device AI Suite",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "FitFolio runs vision tagging, background cutouts, outfit splitting, face-undertone scanning, and multimodal Edge-AI 100% locally on your phone. Download all AI models once for best results (~524 MB on Wi-Fi or mobile data).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                AiModelRow("YOLOv8s-Seg + SegFormer-B3 + Matcher", "Bundled Ready", ready = true)
                AiModelRow("Marqo-FashionSigLIP Vision (INT8 · 94 MB)", if (modelsStatus.visionReady) "Ready" else "Required", ready = modelsStatus.visionReady)
                AiModelRow("Lumen Cutout High-Res (64 MB)", if (modelsStatus.lumenCutoutReady) "Ready" else "Required", ready = modelsStatus.lumenCutoutReady)
                AiModelRow("MediaPipe Face Landmarker (3.8 MB)", if (modelsStatus.faceLandmarkerReady) "Ready" else "Required", ready = modelsStatus.faceLandmarkerReady)
                AiModelRow("SmolVLM2-500M Edge-VLM (346 MB)", if (modelsStatus.smolVlmReady) "Ready" else "Required", ready = modelsStatus.smolVlmReady)

                when (modelsStatus.downloadState) {
                    ModelDownloadState.QUEUED_WIFI -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = modelsStatus.statusMessage ?: "Queued full AI model download...",
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.bronzeAccent,
                        )
                    }
                    ModelDownloadState.DOWNLOADING -> {
                        LinearProgressIndicator(
                            progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Downloading full AI suite (${(modelsStatus.progressFraction * 100f).roundToInt()}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.bronzeAccent,
                        )
                    }
                    else -> Unit
                }

                Spacer(modifier = Modifier.height(4.dp))

                if (modelsStatus.allFullStackReady) {
                    Button(
                        onClick = onContinueToFaceScan,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(),
                    ) {
                        Text("Continue to Daylight Face Scan")
                    }
                } else {
                    Button(
                        onClick = onDownloadAllModels,
                        enabled = !isDownloading,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(enabled = !isDownloading),
                    ) {
                        Text(
                            if (isDownloading) {
                                "Downloading Required AI Models..."
                            } else {
                                "Download All AI Models (Required)"
                            },
                        )
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(onClick = { showSkipWarningDialog = true }) {
                            Text(
                                text = "Skip for now",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiModelRow(
    title: String,
    badge: String,
    ready: Boolean,
) {
    val semantic = FitFolioThemeTokens.semantic
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = CircleShape,
            color = if (ready) semantic.bronzeSoft else MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (ready) semantic.bronzeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun FaceScanStepContent(
    uiState: OnboardingUiState,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    onDownloadFaceModel: () -> Unit,
    onRescan: () -> Unit,
    onProceedToCalibration: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    when (uiState.scanStage) {
        FaceScanStage.PROCESSING -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AtelierPulseIndicator()
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Analyzing skin undertone & contrast in RAM...",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Processed 100% locally — photo never saved. Temporary capture is deleted immediately after analysis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        FaceScanStage.RESULT -> {
            val profile = uiState.derivedProfile
            FaceScanResultView(
                profile = profile,
                profilesByBucket = uiState.colorProfilesByBucket,
                onRescan = onRescan,
                onProceedToCalibration = onProceedToCalibration,
                modifier = modifier,
            )
        }

        FaceScanStage.CAPTURE_OR_PICK -> {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrivacyAndDaylightBanner()

                if (!uiState.modelsStatus.faceLandmarkerReady) {
                    FaceLandmarkerDownloadCard(
                        modelsStatus = uiState.modelsStatus,
                        onDownloadFaceModel = onDownloadFaceModel,
                        onSkipToCalibration = onProceedToCalibration,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when (uiState.cameraPermission) {
                        FaceCameraPermissionState.GRANTED -> {
                            FrontCameraSelfieView(
                                isCapturingPhoto = uiState.isCapturingPhoto,
                                onCapturePhoto = onCapturePhoto,
                                onPickFromGallery = onPickFromGallery,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        FaceCameraPermissionState.DENIED_CAN_RETRY,
                        FaceCameraPermissionState.PERMANENTLY_DENIED -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CameraPermissionDeniedCard(
                                    isPermanentlyDenied = uiState.cameraPermission == FaceCameraPermissionState.PERMANENTLY_DENIED,
                                    onRequestPermissionAgain = onRequestCameraPermission,
                                    onPickFromGallery = onPickFromGallery,
                                    onOpenAppSettings = onOpenAppSettings,
                                )
                            }
                        }

                        FaceCameraPermissionState.NOT_REQUESTED -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AtelierStudioCard(
                                    shape = RoundedCornerShape(26.dp),
                                    containerColor = semantic.studioCard,
                                    contentPadding = PaddingValues(24.dp),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = semantic.cutoutStage,
                                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                                            modifier = Modifier.size(62.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_face),
                                                    contentDescription = null,
                                                    tint = semantic.bronzeAccent,
                                                    modifier = Modifier.size(30.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Daylight Face Undertone Scan",
                                            style = MaterialTheme.typography.headlineMedium,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = "Stand facing a natural daylight window without harsh indoor yellow lights. FitFolio derives your skin depth, undertone, and value contrast in RAM, then deletes the photo.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Button(
                                            onClick = onRequestCameraPermission,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp)
                                                .pressableScale(),
                                        ) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Use Front Camera")
                                        }
                                        OutlinedButton(
                                            onClick = onPickFromGallery,
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp)
                                                .pressableScale(),
                                        ) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Pick Selfie via Photo Picker")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyAndDaylightBanner() {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = semantic.bronzeSoft,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = semantic.bronzeAccent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Processed 100% locally — photo never saved",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Tip: Face a natural daylight window for accurate CIELAB undertone readings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun FaceLandmarkerDownloadCard(
    modelsStatus: MlModelsStatus,
    onDownloadFaceModel: () -> Unit,
    onSkipToCalibration: () -> Unit,
) {
    AtelierStudioCard(
        containerColor = FitFolioThemeTokens.semantic.studioCard,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = when (modelsStatus.downloadState) {
                    ModelDownloadState.QUEUED_WIFI -> "Face Landmarker queued for download"
                    ModelDownloadState.DOWNLOADING ->
                        "Downloading Face Landmarker (${(modelsStatus.progressFraction * 100f).roundToInt()}%)"
                    else -> "MediaPipe Face Landmarker (~3.8 MB · Wi-Fi or mobile data) required for selfie scan"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            when (modelsStatus.downloadState) {
                ModelDownloadState.QUEUED_WIFI -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                ModelDownloadState.DOWNLOADING -> LinearProgressIndicator(
                    progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onDownloadFaceModel, shape = CircleShape) {
                            Text("Download Model", maxLines = 1)
                        }
                        TextButton(onClick = onSkipToCalibration) {
                            Text("Skip to Visual Calibration", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FrontCameraSelfieView(
    isCapturingPhoto: Boolean,
    onCapturePhoto: (ImageCapture) -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBindFailed by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(semantic.cutoutStage)
                .border(1.dp, semantic.cutoutBorder, RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (!cameraBindFailed) {
                AtelierCameraPreview(
                    lensFacing = CameraSelector.LENS_FACING_FRONT,
                    onImageCaptureReady = { imageCapture = it },
                    onBindFailed = { cameraBindFailed = it },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .size(width = 210.dp, height = 270.dp)
                        .border(
                            width = 2.dp,
                            color = semantic.studioCard.copy(alpha = 0.78f),
                            shape = CircleShape,
                        ),
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp),
                    shape = CircleShape,
                    color = semantic.studioCard.copy(alpha = 0.9f),
                ) {
                    Text(
                        text = "Face a daylight window directly",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Front camera preview unavailable on this device",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = onPickFromGallery, shape = CircleShape) {
                        Text("Pick Selfie via Photo Picker")
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onPickFromGallery,
                shape = CircleShape,
                modifier = Modifier.pressableScale(),
            ) {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gallery")
            }

            Surface(
                shape = CircleShape,
                color = semantic.bronzeAccent,
                border = BorderStroke(4.dp, semantic.bronzeSoft),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(74.dp)
                    .clip(CircleShape)
                    .pressableScale(enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed, pressedScale = 0.9f)
                    .clickable(
                        enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed,
                    ) {
                        imageCapture?.let(onCapturePhoto)
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isCapturingPhoto) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = semantic.onBronzeAccent,
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = "Capture daylight selfie",
                            tint = semantic.onBronzeAccent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(88.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FaceScanResultView(
    profile: FaceUndertoneProfile?,
    profilesByBucket: Map<ColorBucket, UserColorProfile>,
    onRescan: () -> Unit,
    onProceedToCalibration: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AtelierStudioCard(containerColor = semantic.studioCard) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "UNDERTONE ANALYSIS",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Derived Face Traits",
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (profile != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TraitPill("Skin Depth: ${profile.skinDepth.displayName()}")
                        TraitPill("Undertone: ${profile.undertone.displayName()}")
                        TraitPill("Contrast: ${profile.valueContrast.displayName()}")
                    }
                }
                Text(
                    text = "Applied strictly to face-adjacent Tops and Outer Layers via S_face. Temp photo was deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onRescan,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 46.dp),
                    ) {
                        Text("Re-scan")
                    }
                    Button(
                        onClick = onProceedToCalibration,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1.4f)
                            .defaultMinSize(minHeight = 46.dp),
                    ) {
                        Text("2-Min Calibration")
                    }
                }
            }
        }

        AtelierStudioCard(containerColor = semantic.studioCard) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Auto-Populated 20-Color Modifiers",
                    style = MaterialTheme.typography.titleMedium,
                )
                ColorBucket.entries.forEach { bucket ->
                    val entry = profilesByBucket[bucket]
                    val modifierVal = entry?.faceModifier ?: 0.0
                    val sourceLabel = when (entry?.source) {
                        ColorProfileSource.USER_OVERRIDE -> "Override"
                        ColorProfileSource.AUTO_SCAN -> "Auto"
                        null -> "Default"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            ColorDot(colorBucket = bucket, size = 14.dp)
                            Text(
                                text = bucket.displayName(),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${formatSignedModifier(modifierVal)} ($sourceLabel)",
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                modifierVal > 0.05 -> semantic.scorePositiveContent
                                modifierVal < -0.05 -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TraitPill(text: String) {
    Surface(
        shape = CircleShape,
        color = FitFolioThemeTokens.semantic.bronzeSoft,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualCalibrationStepContent(
    profilesByBucket: Map<ColorBucket, UserColorProfile>,
    overrideCount: Int,
    autoScanCount: Int,
    onSetColorOverride: (ColorBucket, Double) -> Unit,
    onResetOverrides: () -> Unit,
    onDoneClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AtelierStudioCard(
            containerColor = semantic.studioCard,
            contentPadding = PaddingValues(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "VISUAL DRAPE CALIBRATION",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "2-Minute Visual Color Calibration",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Tap how each color looks near your face. Manual overrides persist as USER_OVERRIDE, take precedence over Auto-Scan, and immediately affect S_face for Tops & Layers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$overrideCount manual • $autoScanCount auto-scan",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (overrideCount > 0 || autoScanCount > 0) {
                        TextButton(onClick = onResetOverrides) {
                            Text("Reset All")
                        }
                    }
                }
            }
        }

        ColorGroup.entries.forEach { group ->
            val buckets = remember(group) { ColorBucket.entries.filter { it.group == group } }
            Text(
                text = group.displayName().uppercase(),
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
            )
            buckets.forEach { bucket ->
                val profile = profilesByBucket[bucket]
                val currentValue = profile?.faceModifier ?: 0.0
                val isOverride = profile?.source == ColorProfileSource.USER_OVERRIDE

                AtelierStudioCard(
                    containerColor = semantic.studioCard,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(bucket.argbHex))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline,
                                        RoundedCornerShape(10.dp),
                                    ),
                            )
                            Column {
                                Text(
                                    text = bucket.displayName(),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (isOverride) {
                                        "User Override (${formatSignedModifier(currentValue)})"
                                    } else if (profile != null) {
                                        "Auto-Scan (${formatSignedModifier(currentValue)})"
                                    } else {
                                        "Default (0.00)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AtelierPillChip(
                                label = "+1 Flatters me",
                                selected = isOverride && currentValue >= 0.5,
                                onClick = { onSetColorOverride(bucket, 1.0) },
                            )
                            AtelierPillChip(
                                label = "0 Neutral",
                                selected = isOverride && currentValue in -0.25..0.25,
                                onClick = { onSetColorOverride(bucket, 0.0) },
                            )
                            AtelierPillChip(
                                label = "-1 Washes me out",
                                selected = isOverride && currentValue <= -0.5,
                                onClick = { onSetColorOverride(bucket, -1.0) },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        Button(
            onClick = onDoneClick,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .pressableScale(),
        ) {
            Text("Apply & Return to Outfits")
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

private fun formatSignedModifier(value: Double): String =
    String.format(Locale.US, "%+.2f", value)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
