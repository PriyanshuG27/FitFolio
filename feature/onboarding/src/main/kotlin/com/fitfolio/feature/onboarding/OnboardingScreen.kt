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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag as semanticsTestTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.scoring.StyleQuizArchetype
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
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.perspectiveTiltCard
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun OnboardingRoute(
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    startInCalibration: Boolean = false,
    startWithAiSetup: Boolean = false,
    startWithWelcome: Boolean = false,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(startInCalibration, startWithAiSetup, startWithWelcome) {
        when {
            startWithWelcome -> viewModel.selectStep(OnboardingStep.WELCOME)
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
                viewModel.completeOnboarding()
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
        onGetStarted = viewModel::getStartedFromWelcome,
        onSkipOnboarding = {
            if (!uiState.isBackBlocked) {
                viewModel.skipOnboarding(onDone)
            }
        },
        onQuizRateCard = viewModel::rateStyleQuizCard,
        onQuizSkipCard = viewModel::skipStyleQuizCard,
        onQuizSkipAll = viewModel::skipStyleQuiz,
        onQuizUndoCard = viewModel::undoLastQuizCard,
        onQuizRetake = viewModel::retakeStyleQuiz,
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
    onGetStarted: () -> Unit = { onSelectStep(OnboardingStep.STYLE_QUIZ) },
    onSkipOnboarding: () -> Unit = onDoneClick,
    onQuizRateCard: (OutfitRatingLevel) -> Unit = {},
    onQuizSkipCard: () -> Unit = {},
    onQuizSkipAll: () -> Unit = { onSelectStep(OnboardingStep.FACE_SCAN) },
    onQuizUndoCard: () -> Unit = {},
    onQuizRetake: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val (eyebrow, title, subtitle) = when (uiState.step) {
                OnboardingStep.WELCOME -> Triple(
                    "FITFOLIO ATELIER",
                    "Private Wardrobe AI",
                    "$0 · 100% offline · zero uploads",
                )
                OnboardingStep.STYLE_QUIZ -> Triple(
                    "STEP 1 · STYLE QUIZ",
                    "Your Style DNA",
                    "Rate 10 archetypes locally — no closet photos needed",
                )
                OnboardingStep.AI_MODELS_SETUP,
                OnboardingStep.FACE_SCAN,
                OnboardingStep.COLOR_CALIBRATION -> Triple(
                    "COLOR CALIBRATION",
                    "Face & Color Profile",
                    "Processed 100% locally — photo never saved",
                )
            }
            AtelierTopHeader(
                eyebrow = eyebrow,
                title = title,
                subtitle = subtitle,
                onBackClick = onBackClick,
                backEnabled = !uiState.isBackBlocked,
                actions = {
                    if (uiState.step != OnboardingStep.WELCOME) {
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
                OnboardingStep.WELCOME -> {
                    WelcomeStepContent(
                        modelsStatus = uiState.modelsStatus,
                        onDownloadWifiModels = onDownloadAllModels,
                        onGetStarted = onGetStarted,
                        onSkip = onSkipOnboarding,
                        modifier = Modifier.weight(1f),
                    )
                }

                OnboardingStep.AI_MODELS_SETUP -> {
                    AiModelsSetupStepContent(
                        modelsStatus = uiState.modelsStatus,
                        onDownloadAllModels = onDownloadAllModels,
                        onContinueToFaceScan = { onSelectStep(OnboardingStep.FACE_SCAN) },
                        onConfirmSkipAiSetup = onConfirmSkipAiSetup,
                        modifier = Modifier.weight(1f),
                    )
                }

                OnboardingStep.STYLE_QUIZ -> {
                    StyleQuizStepContent(
                        uiState = uiState,
                        onRateCard = onQuizRateCard,
                        onSkipCard = onQuizSkipCard,
                        onSkipQuiz = onQuizSkipAll,
                        onUndoCard = onQuizUndoCard,
                        onRetakeQuiz = onQuizRetake,
                        onContinueToFaceScan = { onSelectStep(OnboardingStep.FACE_SCAN) },
                        onFinishOnboarding = onDoneClick,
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
    val options = when (currentStep) {
        OnboardingStep.WELCOME -> emptyList()
        OnboardingStep.AI_MODELS_SETUP -> listOf(
            OnboardingStep.AI_MODELS_SETUP to "AI Models",
            OnboardingStep.STYLE_QUIZ to "Style Quiz",
            OnboardingStep.FACE_SCAN to "Face Scan",
            OnboardingStep.COLOR_CALIBRATION to "Colors",
        )
        OnboardingStep.STYLE_QUIZ,
        OnboardingStep.FACE_SCAN,
        OnboardingStep.COLOR_CALIBRATION -> listOf(
            OnboardingStep.STYLE_QUIZ to "1. Style Quiz",
            OnboardingStep.FACE_SCAN to "2. Face Scan",
            OnboardingStep.COLOR_CALIBRATION to "3. Colors",
        )
    }
    if (options.isEmpty()) return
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
private fun WelcomeStepContent(
    modelsStatus: MlModelsStatus,
    onDownloadWifiModels: () -> Unit,
    onGetStarted: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val isDownloading = modelsStatus.downloadState == ModelDownloadState.QUEUED_WIFI ||
        modelsStatus.downloadState == ModelDownloadState.DOWNLOADING

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StaggeredEntrance(key = "welcome_pledge", index = 0) {
                AtelierStudioCard(
                    shape = RoundedCornerShape(26.dp),
                    containerColor = semantic.studioCard,
                    borderColor = semantic.bronzeAccent.copy(alpha = 0.30f),
                    elevation = 2.dp,
                    contentPadding = PaddingValues(20.dp),
                    modifier = Modifier
                        .perspectiveTiltCard(maxTiltDeg = 2.0f)
                        .editorialCornerTicks(semantic.bronzeAccent.copy(alpha = 0.36f)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier.clip(CircleShape),
                            ) {
                                AtelierShimmerSurface(
                                    modifier = Modifier.matchParentSize(),
                                    cornerRadius = 999.dp,
                                    baseColor = semantic.bronzeSoft,
                                    highlightColor = semantic.studioCard,
                                    borderColor = semantic.bronzeAccent.copy(alpha = 0.35f),
                                )
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "OFFLINE PRIVACY PLEDGE",
                                        style = FitFolioEditorialText.eyebrow,
                                        color = semantic.bronzeAccent,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Your wardrobe intelligence, 100% on-device.",
                            style = MaterialTheme.typography.headlineMedium,
                        )

                        Text(
                            text = "FitFolio styles your closet with zero cloud accounts, zero subscriptions, and zero photo uploads.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        PrivacyPledgeRow(
                            badge = "$0",
                            title = "Free forever — no paywalls or subscriptions",
                            detail = "Every feature, style quiz, and AI advisor works with no subscription.",
                        )
                        PrivacyPledgeRow(
                            badge = "Offline",
                            title = "Runs locally on your phone",
                            detail = "Outfit scoring, LinUCB taste learning, and face tone calibration execute on-device.",
                        )
                        PrivacyPledgeRow(
                            badge = "Zero Uploads",
                            title = "Photos never leave your device",
                            detail = "Garment cutouts and face scans stay strictly in app-private storage.",
                        )
                    }
                }
            }

            StaggeredEntrance(key = "welcome_ai_wifi", index = 1) {
                AtelierStudioCard(
                    shape = RoundedCornerShape(22.dp),
                    containerColor = semantic.studioCard,
                    contentPadding = PaddingValues(18.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "OPTIONAL WI-FI AI SUITE",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        Text(
                            text = "Pre-download Local AI Models on Wi-Fi",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Queue SigLIP Vision, Lumen Cutout, Face Landmarker, and SmolVLM2 (~524 MB) in the background, or skip and download later from Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        when {
                            modelsStatus.allFullStackReady -> {
                                Surface(
                                    shape = CircleShape,
                                    color = semantic.scorePositiveContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = semantic.scorePositiveContent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Full Local AI Suite Ready",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = semantic.scorePositiveContent,
                                        )
                                    }
                                }
                            }

                            modelsStatus.downloadState == ModelDownloadState.QUEUED_WIFI -> {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = modelsStatus.statusMessage ?: "Queued local AI download...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.bronzeAccent,
                                )
                            }

                            modelsStatus.downloadState == ModelDownloadState.DOWNLOADING -> {
                                LinearProgressIndicator(
                                    progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "Downloading local AI (${(modelsStatus.progressFraction * 100f).roundToInt()}%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.bronzeAccent,
                                )
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = onDownloadWifiModels,
                                    enabled = !isDownloading,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .pressableScale(enabled = !isDownloading),
                                ) {
                                    Text("Download Local AI on Wi-Fi")
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onGetStarted,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .pressableScale(),
                ) {
                    Text("Get Started")
                }
                OutlinedButton(
                    onClick = onSkip,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(),
                ) {
                    Text("Skip")
                }
            }
        }
    }
}

@Composable
private fun PrivacyPledgeRow(
    badge: String,
    title: String,
    detail: String,
) {
    val semantic = FitFolioThemeTokens.semantic
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = CircleShape,
            color = semantic.bronzeSoft,
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = semantic.bronzeAccent,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StyleQuizStepContent(
    uiState: OnboardingUiState,
    onRateCard: (OutfitRatingLevel) -> Unit,
    onSkipCard: () -> Unit,
    onSkipQuiz: () -> Unit,
    onUndoCard: () -> Unit,
    onRetakeQuiz: () -> Unit,
    onContinueToFaceScan: () -> Unit,
    onFinishOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 84.dp.toPx() } }

    when {
        uiState.isSavingQuiz -> {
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
                    text = "Seeding your local taste model...",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Updating on-device LinUCB weights without touching your closet or wear logs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        uiState.isQuizCompleted -> {
            StyleQuizCompletedContent(
                responsesCount = uiState.quizResponsesCount,
                seededTasteUpdateCount = uiState.seededTasteUpdateCount ?: 0,
                onContinueToFaceScan = onContinueToFaceScan,
                onFinishOnboarding = onFinishOnboarding,
                onRetakeQuiz = onRetakeQuiz,
                modifier = modifier,
            )
        }

        else -> {
            val card = uiState.currentQuizCard
            if (card == null) {
                StyleQuizCompletedContent(
                    responsesCount = uiState.quizResponsesCount,
                    seededTasteUpdateCount = uiState.seededTasteUpdateCount ?: 0,
                    onContinueToFaceScan = onContinueToFaceScan,
                    onFinishOnboarding = onFinishOnboarding,
                    onRetakeQuiz = onRetakeQuiz,
                    modifier = modifier,
                )
                return
            }

            val prefersReducedMotion = rememberPrefersReducedMotion()
            val haptics = LocalHapticFeedback.current
            val scope = rememberCoroutineScope()
            val dragOffsetX = remember(card.id) { Animatable(0f) }
            var crossedThreshold by remember(card.id) { mutableStateOf(false) }
            val nextCard = uiState.quizDeck.getOrNull(uiState.quizCurrentIndex + 1)

            LaunchedEffect(card.id, uiState.isSavingQuiz) {
                if (!uiState.isSavingQuiz && dragOffsetX.value != 0f && !dragOffsetX.isRunning) {
                    dragOffsetX.snapTo(0f)
                }
            }

            val rawProgress = ((uiState.quizCurrentIndex + 1).toFloat() /
                uiState.quizDeck.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = rawProgress,
                animationSpec = if (prefersReducedMotion) {
                    snap()
                } else {
                    tween(durationMillis = 320, easing = FitFolioMotion.EditorialEase)
                },
                label = "quizProgress",
            )

            Column(
                modifier = modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EditorialRollingCounter(
                            value = uiState.quizCurrentIndex + 1,
                            prefix = "Card ",
                            suffix = " of ${uiState.quizDeck.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = semantic.bronzeAccent,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (uiState.quizCurrentIndex > 0) {
                                TextButton(onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUndoCard()
                                }) {
                                    Text("Undo")
                                }
                            }
                            TextButton(onClick = onSkipQuiz) {
                                Text("Skip Quiz")
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(animatedProgress, 0f..1f)
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedProgress)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary,
                                            semantic.bronzeAccent,
                                        ),
                                    ),
                                ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 18.dp),
                        ) {
                            if (nextCard != null) {
                                AtelierStudioCard(
                                    shape = RoundedCornerShape(26.dp),
                                    containerColor = semantic.studioCard,
                                    borderColor = semantic.cutoutBorder,
                                    elevation = 1.dp,
                                    contentPadding = PaddingValues(18.dp),
                                    modifier = Modifier
                                        .matchParentSize()
                                        .zIndex(0f)
                                        .clearAndSetSemantics {
                                            semanticsTestTag = "quiz_next_card_peek"
                                        }
                                        .graphicsLayer {
                                            val p = (abs(dragOffsetX.value) / swipeThresholdPx).coerceIn(0f, 1f)
                                            val s = 0.93f + 0.07f * p
                                            scaleX = s
                                            scaleY = s
                                            transformOrigin = TransformOrigin(0.5f, 1f)
                                            translationY = (1f - p) * 14.dp.toPx()
                                            alpha = 0.62f + 0.38f * p
                                        },
                                ) {
                                    StyleQuizArchetypeCardBody(
                                        card = nextCard,
                                        dragHint = null,
                                    )
                                }
                            }

                            val swipeStampAlpha = ((abs(dragOffsetX.value) / (swipeThresholdPx * 0.65f))).coerceIn(0f, 1f)
                            val isPositiveDrag = dragOffsetX.value > 0f

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(1f)
                                    .testTag("quiz_active_card")
                                    .graphicsLayer {
                                        val offset = dragOffsetX.value
                                        translationX = offset
                                        if (!prefersReducedMotion) {
                                            rotationZ = (offset / 32f).coerceIn(-9f, 9f)
                                            rotationY = ((offset / swipeThresholdPx) * 4.5f).coerceIn(-4.5f, 4.5f)
                                            cameraDistance = 14f * this.density
                                        }
                                    }
                                    .pointerInput(card.id, swipeThresholdPx, prefersReducedMotion) {
                                        detectHorizontalDragGestures(
                                            onDragStart = {
                                                crossedThreshold = false
                                                scope.launch { dragOffsetX.stop() }
                                            },
                                            onDragEnd = {
                                                crossedThreshold = false
                                                val offset = dragOffsetX.value
                                                when {
                                                    offset > swipeThresholdPx -> {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        onRateCard(OutfitRatingLevel.GOOD)
                                                    }
                                                    offset < -swipeThresholdPx -> {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        onRateCard(OutfitRatingLevel.PASS)
                                                    }
                                                    else -> {
                                                        scope.launch {
                                                            if (prefersReducedMotion) {
                                                                dragOffsetX.snapTo(0f)
                                                            } else {
                                                                dragOffsetX.animateTo(0f, FitFolioMotion.TactileSpring)
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                crossedThreshold = false
                                                scope.launch {
                                                    if (prefersReducedMotion) {
                                                        dragOffsetX.snapTo(0f)
                                                    } else {
                                                        dragOffsetX.animateTo(0f, FitFolioMotion.TactileSpring)
                                                    }
                                                }
                                            },
                                            onHorizontalDrag = { _, dragAmount ->
                                                val next = dragOffsetX.value + dragAmount
                                                if (!crossedThreshold && abs(next) >= swipeThresholdPx) {
                                                    crossedThreshold = true
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                } else if (crossedThreshold && abs(next) < swipeThresholdPx * 0.85f) {
                                                    crossedThreshold = false
                                                }
                                                scope.launch {
                                                    dragOffsetX.snapTo(next)
                                                }
                                            },
                                        )
                                    },
                            ) {
                                AtelierStudioCard(
                                    shape = RoundedCornerShape(26.dp),
                                    containerColor = semantic.studioCard,
                                    borderColor = when {
                                        swipeStampAlpha > 0.12f && isPositiveDrag ->
                                            semantic.scorePositiveContent.copy(alpha = 0.25f + 0.4f * swipeStampAlpha)
                                        swipeStampAlpha > 0.12f && !isPositiveDrag ->
                                            MaterialTheme.colorScheme.error.copy(alpha = 0.25f + 0.4f * swipeStampAlpha)
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    },
                                    elevation = 3.dp,
                                    contentPadding = PaddingValues(18.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    StyleQuizArchetypeCardBody(
                                        card = card,
                                        dragHint = null,
                                    )
                                }

                                if (swipeStampAlpha > 0.02f) {
                                    val stampBg = if (isPositiveDrag) {
                                        semantic.scorePositiveContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    }
                                    val stampFg = if (isPositiveDrag) {
                                        semantic.scorePositiveContent
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                    val stampScale = 0.86f + 0.14f * swipeStampAlpha
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = stampBg.copy(alpha = 0.94f),
                                        border = BorderStroke(2.dp, stampFg.copy(alpha = 0.85f)),
                                        shadowElevation = 2.dp,
                                        modifier = Modifier
                                            .align(if (isPositiveDrag) Alignment.TopStart else Alignment.TopEnd)
                                            .padding(16.dp)
                                            .clearAndSetSemantics {}
                                            .graphicsLayer {
                                                alpha = swipeStampAlpha
                                                rotationZ = if (isPositiveDrag) -12f else 12f
                                                scaleX = stampScale
                                                scaleY = stampScale
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isPositiveDrag) Icons.Rounded.Check else Icons.Rounded.Close,
                                                contentDescription = null,
                                                tint = stampFg,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = if (isPositiveDrag) "LIKE" else "PASS",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 2.sp,
                                                ),
                                                color = stampFg,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Swipe left to pass · right to like, or tap below",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRateCard(OutfitRatingLevel.PASS)
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(),
                            ) {
                                Text(
                                    text = "Pass",
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSkipCard()
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(),
                            ) {
                                Text(
                                    text = "Skip",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRateCard(OutfitRatingLevel.GOOD)
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(),
                            ) {
                                Text(
                                    text = "Like",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRateCard(OutfitRatingLevel.LOVE)
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(),
                            ) {
                                Text(
                                    text = "Love",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleQuizArchetypeCardBody(
    card: StyleQuizArchetype,
    dragHint: String?,
) {
    val semantic = FitFolioThemeTokens.semantic
    val pieces = remember(card.id) { card.outfit.garments() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    shape = CircleShape,
                    color = semantic.bronzeSoft,
                ) {
                    Text(
                        text = card.context.lane.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = semantic.bronzeAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = "${card.context.weather.tempC.roundToInt()}°C",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (card.outfit.isOnePiece) {
                    Surface(
                        shape = CircleShape,
                        color = semantic.untriedBadgeContainer,
                    ) {
                        Text(
                            text = "One-Piece",
                            style = MaterialTheme.typography.labelMedium,
                            color = semantic.untriedBadgeContent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (dragHint != null) {
                val isPositive = dragHint == "LIKE"
                Surface(
                    shape = CircleShape,
                    color = if (isPositive) {
                        semantic.scorePositiveContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isPositive) Icons.Rounded.Check else Icons.Rounded.Close,
                            contentDescription = null,
                            tint = if (isPositive) {
                                semantic.scorePositiveContent
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = dragHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPositive) {
                                semantic.scorePositiveContent
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                        )
                    }
                }
            }
        }

        Text(
            text = card.title,
            style = FitFolioEditorialText.lookTitle,
        )
        Text(
            text = card.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = semantic.cutoutStage,
            border = BorderStroke(1.dp, semantic.cutoutBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PALETTE & PIECES",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pieces.map { it.primaryColor }.distinct().forEach { bucket ->
                            ColorDot(colorBucket = bucket, size = 16.dp)
                        }
                    }
                }

                HorizontalDivider(color = semantic.cutoutBorder)

                pieces.forEach { garment ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ColorDot(colorBucket = garment.primaryColor, size = 18.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${slotLabel(garment.slot)} · ${garment.name}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${garment.primaryColor.displayName()} · ${garment.fit.displayName()} · ${garment.fabric.displayName()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleQuizCompletedContent(
    responsesCount: Int,
    seededTasteUpdateCount: Int,
    onContinueToFaceScan: () -> Unit,
    onFinishOnboarding: () -> Unit,
    onRetakeQuiz: () -> Unit,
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
        StaggeredEntrance(key = "style_dna_completed", index = 0) {
            AtelierStudioCard(
                shape = RoundedCornerShape(26.dp),
                containerColor = semantic.studioCard,
                borderColor = semantic.bronzeAccent.copy(alpha = 0.34f),
                elevation = 2.dp,
                contentPadding = PaddingValues(22.dp),
                modifier = Modifier
                    .perspectiveTiltCard(maxTiltDeg = 2.0f)
                    .editorialCornerTicks(semantic.bronzeAccent.copy(alpha = 0.36f)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(modifier = Modifier.clip(CircleShape)) {
                        AtelierShimmerSurface(
                            modifier = Modifier.matchParentSize(),
                            cornerRadius = 999.dp,
                            baseColor = if (seededTasteUpdateCount > 0) {
                                semantic.scorePositiveContainer
                            } else {
                                semantic.bronzeSoft
                            },
                            highlightColor = semantic.studioCard,
                            borderColor = semantic.bronzeAccent.copy(alpha = 0.4f),
                        )
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (seededTasteUpdateCount > 0) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_sparkles),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Text(
                                text = if (seededTasteUpdateCount > 0) "STYLE DNA SEEDED" else "QUIZ SKIPPED",
                                style = FitFolioEditorialText.eyebrow,
                                color = if (seededTasteUpdateCount > 0) {
                                    semantic.scorePositiveContent
                                } else {
                                    semantic.bronzeAccent
                                },
                            )
                        }
                    }

                    Text(
                        text = if (seededTasteUpdateCount > 0) {
                            "Your Personal Taste Model is Ready"
                        } else {
                            "Ready to Explore FitFolio"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )

                    Text(
                        text = if (seededTasteUpdateCount > 0) {
                            "Seeded from $responsesCount style choices ($seededTasteUpdateCount local LinUCB updates saved). Zero garments or wear logs were added to your closet."
                        } else {
                            "You skipped all style cards. FitFolio will still personalize recommendations automatically as you rate daily outfits."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = onContinueToFaceScan,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(),
                    ) {
                        Text("Continue to Face Scan")
                    }

                    OutlinedButton(
                        onClick = onFinishOnboarding,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .pressableScale(),
                    ) {
                        Text("Finish & Open Outfits")
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(onClick = onRetakeQuiz) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retake Style Quiz")
                        }
                    }
                }
            }
        }
    }
}

private fun slotLabel(slot: GarmentSlot): String = when (slot) {
    GarmentSlot.TOP -> "Top"
    GarmentSlot.BOTTOM -> "Bottom"
    GarmentSlot.LAYER -> "Layer"
    GarmentSlot.FOOTWEAR -> "Footwear"
    GarmentSlot.ONE_PIECE -> "One-Piece"
    GarmentSlot.ACCESSORY -> "Accessory"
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

private fun Modifier.editorialCornerTicks(tickColor: Color): Modifier = drawWithContent {
    drawContent()
    val inset = 12.dp.toPx()
    val arm = 10.dp.toPx()
    val stroke = 1.25.dp.toPx()
    drawLine(
        color = tickColor,
        start = Offset(inset, inset),
        end = Offset(inset + arm, inset),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = tickColor,
        start = Offset(inset, inset),
        end = Offset(inset, inset + arm),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = tickColor,
        start = Offset(size.width - inset, size.height - inset),
        end = Offset(size.width - inset - arm, size.height - inset),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = tickColor,
        start = Offset(size.width - inset, size.height - inset),
        end = Offset(size.width - inset, size.height - inset - arm),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
}

private fun formatSignedModifier(value: Double): String =
    String.format(Locale.US, "%+.2f", value)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
