package com.fitfolio.feature.wardrobe.add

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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.batch.BatchIngestionStatus
import com.fitfolio.feature.wardrobe.batch.BatchIngestionWorker
import com.fitfolio.core.ui.components.AtelierCameraPreview
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierSpeechInputBar
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialLedgerRow
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.Top3ColorOverrideBar
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.openAppSettings
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.wardrobe.components.EditorialChoiceButton
import kotlin.math.roundToInt

private enum class PaletteTarget {
    PRIMARY,
    SECONDARY,
}

/**
 * Stateful Navigation 3 entry point for the ~10s Add-Garment ingestion flow.
 */
@Composable
fun AddGarmentRoute(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AddGarmentViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onImagesSelected(uris)
        }
    }

    val singlePhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImagesSelected(listOf(uri))
        }
    }

    val batchPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = BatchIngestionWorker.MAX_BATCH_SIZE,
        ),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onBatchImportSelected(uris)
        }
    }

    val careTagGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.scanCareTag(uri)
        }
    }

    var pendingCareTagTarget by remember { mutableStateOf<CameraTempFileHelper.CameraCaptureTarget?>(null) }
    val careTagCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { captured ->
        val target = pendingCareTagTarget
        pendingCareTagTarget = null
        if (captured && target != null) {
            viewModel.scanCareTag(target.contentUri)
        } else {
            viewModel.onCareTagCaptureFailed(target?.file)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
        } ?: false
        viewModel.onCameraPermissionResult(
            granted = granted,
            shouldShowRationale = showRationale,
        )
    }

    LaunchedEffect(context, activity) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
        } ?: false
        viewModel.syncInitialCameraPermission(
            granted = granted,
            shouldShowRationale = showRationale,
        )
        if (!granted && !showRationale &&
            viewModel.uiState.value.cameraPermission == CameraPermissionState.NOT_REQUESTED
        ) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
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
                viewModel.onResumeCameraPermissionCheck(
                    granted = granted,
                    shouldShowRationale = showRationale,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isBackBlocked = uiState.isCapturingPhoto || uiState.stage == AddGarmentStage.PROCESSING
    BackHandler(enabled = true) {
        if (!isBackBlocked) {
            viewModel.discardAllAndExit(onBack)
        }
    }

    val launchPhotoPicker: () -> Unit = {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (uiState.captureMode == CaptureIngestionMode.OUTFIT_PHOTO) {
            singlePhotoPickerLauncher.launch(request)
        } else {
            photoPickerLauncher.launch(request)
        }
    }

    AddGarmentScreen(
        uiState = uiState,
        modifier = modifier,
        onBackClick = {
            if (!isBackBlocked) {
                viewModel.discardAllAndExit(onBack)
            }
        },
        onRequestCameraPermission = {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        },
        onOpenAppSettings = { openAppSettings(context) },
        onPickFromGallery = launchPhotoPicker,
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
                            viewModel.onImageCaptured(target.contentUri)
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
        onSelectPrimaryColor = viewModel::selectPrimaryColor,
        onSelectSecondaryColor = viewModel::selectSecondaryColor,
        onSelectSlotFilter = viewModel::selectSlotFilter,
        onSelectCategoryPreset = viewModel::selectCategoryPreset,
        onUpdateName = viewModel::updateName,
        onUpdateStockCount = viewModel::updateStockCount,
        onUpdateFit = viewModel::updateFit,
        onUpdatePattern = viewModel::updatePattern,
        onUpdateWarmth = viewModel::updateWarmth,
        onUpdateFormality = viewModel::updateFormality,
        onToggleOccasion = viewModel::toggleOccasion,
        onToggleVersatileBridge = viewModel::toggleVersatileBridge,
        onToggleRainSensitive = viewModel::toggleRainSensitive,
        onToggleMoreAttributes = viewModel::toggleShowMoreAttributes,
        onSaveDraft = { viewModel.saveCurrentGarment(onSaved) },
        onDiscardDraft = { viewModel.discardCurrentAndProceed(onBack) },
        onDismissError = viewModel::dismissError,
        onSelectCaptureMode = viewModel::selectCaptureMode,
        onDownloadModelsOnWifi = viewModel::downloadModelsOnWifi,
        onUpdateCustomSubCategory = viewModel::updateCustomSubCategory,
        onUpdateFabric = viewModel::updateFabric,
        onRequestEdgeAiTagFallback = viewModel::requestEdgeAiTagFallback,
        onBatchImport = {
            batchPhotoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onCancelBatchImport = viewModel::cancelBatchImport,
        onOpenDraftReview = onSaved,
        onDismissBatchNotice = viewModel::dismissBatchNotice,
        onScanCareLabel = {
            if (uiState.cameraPermission == CameraPermissionState.GRANTED) {
                val target = viewModel.createCameraCaptureTarget()
                pendingCareTagTarget = target
                viewModel.onCareTagCaptureStarted(target.file)
                runCatching {
                    careTagCameraLauncher.launch(target.contentUri)
                }.onFailure {
                    pendingCareTagTarget = null
                    viewModel.onCareTagCaptureFailed(target.file)
                }
            } else {
                careTagGalleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
        },
        onPickCareLabelFromGallery = {
            careTagGalleryLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onToggleSpeechDictation = viewModel::toggleSpeechDictation,
        onApplySpeechToName = viewModel::applyVoiceTranscriptToName,
        onClearSpeechTranscript = viewModel::clearSpeechTranscript,
    )
}

@Composable
fun AddGarmentScreen(
    uiState: AddGarmentUiState,
    onBackClick: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onSelectSecondaryColor: (ColorBucket?) -> Unit,
    onSelectSlotFilter: (GarmentSlot) -> Unit,
    onSelectCategoryPreset: (CategoryDefault) -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdateStockCount: (Int) -> Unit,
    onUpdateFit: (GarmentFit) -> Unit,
    onUpdatePattern: (GarmentPattern) -> Unit,
    onUpdateWarmth: (WarmthTier) -> Unit,
    onUpdateFormality: (Int) -> Unit,
    onToggleOccasion: (OccasionLane) -> Unit,
    onToggleVersatileBridge: () -> Unit,
    onToggleRainSensitive: () -> Unit,
    onToggleMoreAttributes: () -> Unit,
    onSaveDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectCaptureMode: (CaptureIngestionMode) -> Unit = {},
    onDownloadModelsOnWifi: () -> Unit = {},
    onUpdateCustomSubCategory: (String) -> Unit = {},
    onUpdateFabric: (FabricClass) -> Unit = {},
    onRequestEdgeAiTagFallback: () -> Unit = {},
    onBatchImport: () -> Unit = {},
    onCancelBatchImport: () -> Unit = {},
    onOpenDraftReview: () -> Unit = {},
    onDismissBatchNotice: () -> Unit = {},
    onScanCareLabel: () -> Unit = {},
    onPickCareLabelFromGallery: () -> Unit = {},
    onToggleSpeechDictation: () -> Unit = {},
    onApplySpeechToName: (String) -> Unit = {},
    onClearSpeechTranscript: () -> Unit = {},
) {
    var activePaletteTarget by remember { mutableStateOf<PaletteTarget?>(null) }
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val title = when (uiState.stage) {
                AddGarmentStage.CAPTURE_OR_PICK -> "Add Garment"
                AddGarmentStage.PROCESSING -> "Isolating Cutout"
                AddGarmentStage.REVIEW -> {
                    val total = uiState.reviewQueue.size
                    if (total > 1) {
                        "Confirm Item ${uiState.currentReviewIndex + 1} of $total"
                    } else {
                        "Confirm Details (~10s)"
                    }
                }
            }
            val eyebrow = when (uiState.stage) {
                AddGarmentStage.CAPTURE_OR_PICK -> "GARMENT CAPTURE"
                AddGarmentStage.PROCESSING -> "ON-DEVICE VISION"
                AddGarmentStage.REVIEW -> "TAG REVIEW"
            }
            AtelierTopHeader(
                eyebrow = eyebrow,
                title = title,
                onBackClick = onBackClick,
                backEnabled = !uiState.isCapturingPhoto && uiState.stage != AddGarmentStage.PROCESSING,
                actions = {
                    if (uiState.stage == AddGarmentStage.CAPTURE_OR_PICK) {
                        Surface(
                            onClick = onPickFromGallery,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 38.dp)
                                .pressableScale(pressedScale = 0.95f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                                    contentDescription = null,
                                    tint = semantic.bronzeAccent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Photo Picker",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (uiState.stage == AddGarmentStage.REVIEW && uiState.currentDraft != null) {
                Surface(
                    color = semantic.studioCard,
                    shadowElevation = 0.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDiscardDraft()
                                },
                                enabled = !uiState.isSaving,
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(enabled = !uiState.isSaving),
                            ) {
                                Text("Discard")
                            }
                            val hasNext = uiState.currentReviewIndex + 1 < uiState.reviewQueue.size
                            Button(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSaveDraft()
                                },
                                enabled = !uiState.isSaving,
                                shape = RoundedCornerShape(4.dp),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                                modifier = Modifier
                                    .weight(1.6f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .pressableScale(enabled = !uiState.isSaving),
                            ) {
                                if (uiState.isSaving) {
                                    AtelierLoadingIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (hasNext) "Save & Next" else "Save Garment")
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            AtelierNoticeBanner(
                text = uiState.errorMessage,
                isError = true,
                onDismiss = onDismissError,
            )
            AtelierNoticeBanner(
                text = uiState.batchNotice,
                onDismiss = onDismissBatchNotice,
            )

            AnimatedContent(
                targetState = uiState.stage,
                transitionSpec = {
                    if (prefersReducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val enter = fadeIn(
                            animationSpec = tween(
                                durationMillis = 260,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        ) + scaleIn(
                            initialScale = 0.97f,
                            animationSpec = tween(
                                durationMillis = 260,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        )
                        val exit = fadeOut(
                            animationSpec = tween(
                                durationMillis = 180,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        ) + scaleOut(
                            targetScale = 0.985f,
                            animationSpec = tween(
                                durationMillis = 180,
                                easing = FitFolioMotion.EditorialEase,
                            ),
                        )
                        enter togetherWith exit
                    }
                },
                label = "addGarmentStageTransition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { stage ->
                when (stage) {
                    AddGarmentStage.CAPTURE_OR_PICK -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CaptureModeToggleRow(
                                captureMode = uiState.captureMode,
                                enabled = !uiState.isCapturingPhoto,
                                onSelectCaptureMode = onSelectCaptureMode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            BatchImportStatusCard(
                                batchProgress = uiState.batchProgress,
                                onBatchImport = onBatchImport,
                                onCancelBatchImport = onCancelBatchImport,
                                onOpenDraftReview = onOpenDraftReview,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            )
                            if (!uiState.modelsStatus.allRequiredReady) {
                                ModelDownloadStatusBanner(
                                    modelsStatus = uiState.modelsStatus,
                                    onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                )
                            }
                            CaptureOrPickStage(
                                captureMode = uiState.captureMode,
                                cameraPermission = uiState.cameraPermission,
                                isCapturingPhoto = uiState.isCapturingPhoto,
                                onRequestCameraPermission = onRequestCameraPermission,
                                onOpenAppSettings = onOpenAppSettings,
                                onPickFromGallery = onPickFromGallery,
                                onCapturePhoto = onCapturePhoto,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                    }

                    AddGarmentStage.PROCESSING -> {
                        ProcessingStage(
                            count = uiState.processingCount,
                            captureMode = uiState.captureMode,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    AddGarmentStage.REVIEW -> {
                        val draft = uiState.currentDraft
                        if (draft != null) {
                            ReviewGarmentStage(
                                draft = draft,
                                currentIndex = uiState.currentReviewIndex,
                                totalCount = uiState.reviewQueue.size,
                                isSaving = uiState.isSaving,
                                modelsStatus = uiState.modelsStatus,
                                edgeAiAvailable = uiState.edgeAiAvailable,
                                isRunningEdgeAiTagFallback = uiState.isRunningEdgeAiTagFallback,
                                edgeAiTagNotice = uiState.edgeAiTagNotice,
                                isScanningCareTag = uiState.isScanningCareTag,
                                careTagNotice = uiState.careTagNotice,
                                speechAvailable = uiState.speechAvailable,
                                speechStatus = uiState.speechStatus,
                                showMoreAttributes = uiState.showMoreAttributes,
                                onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                                onRequestEdgeAiTagFallback = onRequestEdgeAiTagFallback,
                                onScanCareLabel = onScanCareLabel,
                                onPickCareLabelFromGallery = onPickCareLabelFromGallery,
                                onToggleSpeechDictation = onToggleSpeechDictation,
                                onApplySpeechToName = onApplySpeechToName,
                                onClearSpeechTranscript = onClearSpeechTranscript,
                                onSelectPrimaryColor = onSelectPrimaryColor,
                                onOpenPrimaryPalette = { activePaletteTarget = PaletteTarget.PRIMARY },
                                onOpenSecondaryPalette = { activePaletteTarget = PaletteTarget.SECONDARY },
                                onSelectSlotFilter = onSelectSlotFilter,
                                onSelectCategoryPreset = onSelectCategoryPreset,
                                onUpdateCustomSubCategory = onUpdateCustomSubCategory,
                                onUpdateName = onUpdateName,
                                onUpdateStockCount = onUpdateStockCount,
                                onUpdateFit = onUpdateFit,
                                onUpdateFabric = onUpdateFabric,
                                onUpdatePattern = onUpdatePattern,
                                onUpdateWarmth = onUpdateWarmth,
                                onUpdateFormality = onUpdateFormality,
                                onToggleOccasion = onToggleOccasion,
                                onToggleVersatileBridge = onToggleVersatileBridge,
                                onToggleRainSensitive = onToggleRainSensitive,
                                onToggleMoreAttributes = onToggleMoreAttributes,
                                onSwipeSaveDraft = onSaveDraft,
                                onSwipeDiscardDraft = onDiscardDraft,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }

    val draft = uiState.currentDraft
    if (activePaletteTarget != null && draft != null) {
        val isPrimary = activePaletteTarget == PaletteTarget.PRIMARY
        FullColorPaletteBottomSheet(
            title = if (isPrimary) "Choose Primary Color" else "Choose Secondary Color",
            selectedColor = if (isPrimary) draft.selectedPrimaryColor else draft.selectedSecondaryColor,
            allowClear = !isPrimary,
            onSelectColor = { picked ->
                if (isPrimary) {
                    if (picked != null) onSelectPrimaryColor(picked)
                } else {
                    onSelectSecondaryColor(picked)
                }
            },
            onDismiss = { activePaletteTarget = null },
        )
    }
}

@Composable
private fun CaptureModeToggleRow(
    captureMode: CaptureIngestionMode,
    enabled: Boolean,
    onSelectCaptureMode: (CaptureIngestionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember {
        listOf(
            CaptureIngestionMode.AUTO to "Auto Detect",
            CaptureIngestionMode.SINGLE_GARMENT to "Single Item",
            CaptureIngestionMode.OUTFIT_PHOTO to "Outfit Split (1-4)",
        )
    }
    val selectedIndex = options.indexOfFirst { it.first == captureMode }.coerceAtLeast(0)
    EditorialUnderlinedTabs(
        options = options.map { it.second },
        selectedIndex = selectedIndex,
        onSelectIndex = { index ->
            if (enabled) {
                options.getOrNull(index)?.first?.let(onSelectCaptureMode)
            }
        },
        scrollable = true,
        modifier = modifier,
    )
}

@Composable
private fun BatchImportStatusCard(
    batchProgress: BatchIngestionProgress,
    onBatchImport: () -> Unit,
    onCancelBatchImport: () -> Unit,
    onOpenDraftReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val animatedBatchFraction by animateFloatAsState(
        targetValue = batchProgress.progressFraction.coerceIn(0f, 1f),
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 260, easing = FitFolioMotion.EditorialEase)
        },
        label = "addBatchImportProgress",
    )
    val title = when (batchProgress.status) {
        BatchIngestionStatus.QUEUED ->
            "Batch import queued (${batchProgress.totalCount} photos)"
        BatchIngestionStatus.RUNNING ->
            "Batch importing ${batchProgress.completedCount}/${batchProgress.totalCount}..."
        BatchIngestionStatus.SUCCEEDED -> buildString {
            append("Imported ${batchProgress.succeededCount} draft")
            if (batchProgress.succeededCount != 1) append("s")
            if (batchProgress.splitPhotoCount > 0) {
                append(" · ${batchProgress.splitPhotoCount} outfit")
                if (batchProgress.splitPhotoCount != 1) append("s")
                append(" split")
            }
            if (batchProgress.deduplicatedCount > 0) {
                append(" · ${batchProgress.deduplicatedCount} duplicate")
                if (batchProgress.deduplicatedCount != 1) append("s")
                append(" merged")
            }
            if (batchProgress.failedCount > 0) {
                append(" · ${batchProgress.failedCount} failed")
            }
        }
        BatchIngestionStatus.FAILED ->
            batchProgress.errorMessage ?: "Batch import failed"
        BatchIngestionStatus.CANCELLED ->
            "Batch import cancelled (${batchProgress.succeededCount} drafts saved)"
        BatchIngestionStatus.IDLE ->
            "Batch Gallery Import (up to ${BatchIngestionWorker.MAX_BATCH_SIZE})"
    }

    val subtitle = when (batchProgress.status) {
        BatchIngestionStatus.QUEUED,
        BatchIngestionStatus.RUNNING ->
            "Auto-detecting single items & outfits on-device; drafts stay isolated until reviewed."
        BatchIngestionStatus.SUCCEEDED ->
            "Ready to review & confirm in your Closet."
        BatchIngestionStatus.FAILED,
        BatchIngestionStatus.CANCELLED,
        BatchIngestionStatus.IDLE ->
            "Select up to ${BatchIngestionWorker.MAX_BATCH_SIZE} photos — single pieces or full outfits, split automatically."
    }

    Box(modifier = modifier) {
        EditorialSection(
            modifier = Modifier.fillMaxWidth(),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = if (prefersReducedMotion) {
                            snap()
                        } else {
                            spring(
                                dampingRatio = FitFolioMotion.WeightedSpring.dampingRatio,
                                stiffness = FitFolioMotion.WeightedSpring.stiffness,
                            )
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    when {
                        batchProgress.isActive -> {
                            OutlinedButton(
                                onClick = onCancelBatchImport,
                                shape = RoundedCornerShape(4.dp),
                            ) {
                                Text("Cancel", maxLines = 1)
                            }
                        }
                        batchProgress.status == BatchIngestionStatus.SUCCEEDED && batchProgress.succeededCount > 0 -> {
                            FilledTonalButton(
                                onClick = onOpenDraftReview,
                                shape = RoundedCornerShape(4.dp),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                            ) {
                                Text("Review Drafts", maxLines = 1)
                            }
                        }
                        else -> {
                            FilledTonalButton(
                                onClick = onBatchImport,
                                shape = RoundedCornerShape(4.dp),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                            ) {
                                Text("Batch Import", maxLines = 1)
                            }
                        }
                    }
                }

                if (batchProgress.isActive) {
                    if (batchProgress.totalCount > 0 && batchProgress.status == BatchIngestionStatus.RUNNING) {
                        LinearProgressIndicator(
                            progress = { animatedBatchFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        )
                    }
                } else if (batchProgress.status == BatchIngestionStatus.SUCCEEDED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onBatchImport) {
                            Text("Import More Batch", maxLines = 1)
                        }
                    }
                }
            }
        }
        if (batchProgress.isActive) {
            AtelierScanVeil(
                cornerRadius = 20.dp,
                modifier = Modifier
                    .matchParentSize()
                    .testTag("add_batch_scan_veil"),
            )
        }
    }
}

@Composable
private fun ModelDownloadStatusBanner(
    modelsStatus: MlModelsStatus,
    onDownloadModelsOnWifi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canTriggerDownload = modelsStatus.downloadState != ModelDownloadState.QUEUED_WIFI &&
        modelsStatus.downloadState != ModelDownloadState.DOWNLOADING
    val headline = when (modelsStatus.downloadState) {
        ModelDownloadState.QUEUED_WIFI -> "Queued for model download"
        ModelDownloadState.DOWNLOADING ->
            "Downloading on-device AI models (${(modelsStatus.progressFraction * 100).roundToInt()}%)"
        ModelDownloadState.FAILED -> "AI model download failed"
        ModelDownloadState.NOT_DOWNLOADED,
        ModelDownloadState.READY -> when {
            !modelsStatus.visionReady && !modelsStatus.outfitSplitterReady ->
                "Download on-device AI models (~58 MB · Wi-Fi or mobile data) for auto-tagging & outfit splitting"
            !modelsStatus.visionReady ->
                "Download FashionSigLIP (~54 MB · Wi-Fi or mobile data) for auto-tagging"
            else ->
                "Download Outfit Splitter (~4 MB · Wi-Fi or mobile data) for multi-item photos"
        }
    }

    EditorialSection(
        modifier = modifier,
        containerColor = FitFolioThemeTokens.semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    modelsStatus.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            text = msg,
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (canTriggerDownload) {
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onDownloadModelsOnWifi,
                        shape = RoundedCornerShape(12.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                    ) {
                        Text(
                            text = if (modelsStatus.downloadState == ModelDownloadState.FAILED) {
                                "Retry Download"
                            } else {
                                "Download Models"
                            },
                            maxLines = 1,
                        )
                    }
                }
            }

            when (modelsStatus.downloadState) {
                ModelDownloadState.QUEUED_WIFI -> {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    )
                }
                ModelDownloadState.DOWNLOADING -> {
                    LinearProgressIndicator(
                        progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun CaptureOrPickStage(
    captureMode: CaptureIngestionMode,
    cameraPermission: CameraPermissionState,
    isCapturingPhoto: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (cameraPermission) {
        CameraPermissionState.GRANTED -> {
            LiveCameraCaptureView(
                captureMode = captureMode,
                isCapturingPhoto = isCapturingPhoto,
                onCapturePhoto = onCapturePhoto,
                onPickFromGallery = onPickFromGallery,
                modifier = modifier,
            )
        }

        CameraPermissionState.DENIED_CAN_RETRY,
        CameraPermissionState.PERMANENTLY_DENIED -> {
            Column(
                modifier = modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CameraPermissionDeniedCard(
                    isPermanentlyDenied = cameraPermission == CameraPermissionState.PERMANENTLY_DENIED,
                    onRequestPermissionAgain = onRequestCameraPermission,
                    onPickFromGallery = onPickFromGallery,
                    onOpenAppSettings = onOpenAppSettings,
                )
            }
        }

        CameraPermissionState.NOT_REQUESTED -> {
            Column(
                modifier = modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EditorialSection(
                    containerColor = FitFolioThemeTokens.semantic.studioCard,
                    showTopDivider = false,
                    showBottomDivider = false,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = when (captureMode) {
                                CaptureIngestionMode.AUTO -> "Snap items or full outfits"
                                CaptureIngestionMode.OUTFIT_PHOTO -> "Split a full-body outfit photo"
                                CaptureIngestionMode.SINGLE_GARMENT -> "Snap as you wear or fold"
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Start,
                        )
                        Text(
                            text = when (captureMode) {
                                CaptureIngestionMode.AUTO ->
                                    "Allow Camera or pick up to 10 photos — Fitfolio auto-classifies single items vs. outfits to split."
                                CaptureIngestionMode.OUTFIT_PHOTO ->
                                    "Capture or pick a full-body outfit photo to detect and tag up to 4 pieces at once."
                                CaptureIngestionMode.SINGLE_GARMENT ->
                                    "Allow Camera for live flat-lay capture, or import directly using the Android Photo Picker."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Start,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onPickFromGallery,
                            shape = RoundedCornerShape(14.dp),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 1.dp,
                                pressedElevation = 0.dp,
                            ),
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
                            Text("Import via Photo Picker")
                        }
                        OutlinedButton(
                            onClick = onRequestCameraPermission,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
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
                            Text("Enable Camera")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveCameraCaptureView(
    captureMode: CaptureIngestionMode,
    isCapturingPhoto: Boolean,
    onCapturePhoto: (ImageCapture) -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBindFailed by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(semantic.cutoutStage)
                .border(1.dp, semantic.cutoutBorder, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (!cameraBindFailed) {
                AtelierCameraPreview(
                    lensFacing = CameraSelector.LENS_FACING_BACK,
                    onImageCaptureReady = { imageCapture = it },
                    onBindFailed = { cameraBindFailed = it },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .border(
                            width = 1.dp,
                            color = semantic.studioCard.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(14.dp),
                        ),
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp),
                    shape = CircleShape,
                    color = semantic.studioCard.copy(alpha = 0.92f),
                    shadowElevation = 1.dp,
                ) {
                    Text(
                        text = when (captureMode) {
                            CaptureIngestionMode.AUTO -> "Auto-detects single item or full outfit"
                            CaptureIngestionMode.OUTFIT_PHOTO -> "Frame full-body outfit head to toe"
                            CaptureIngestionMode.SINGLE_GARMENT -> "Center garment in neutral light"
                        },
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
                        text = "Camera preview unavailable on this device",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onPickFromGallery,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 1.dp,
                            pressedElevation = 0.dp,
                        ),
                    ) {
                        Text("Import via Photo Picker")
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
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                ),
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
                border = BorderStroke(3.dp, semantic.bronzeSoft),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .size(68.dp)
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
                        AtelierLoadingIndicator(
                            modifier = Modifier.size(24.dp),
                            color = semantic.onBronzeAccent,
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = "Capture garment photo",
                            tint = semantic.onBronzeAccent,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(88.dp))
        }
    }
}

@Composable
private fun ProcessingStage(
    count: Int,
    captureMode: CaptureIngestionMode,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(width = 236.dp, height = 216.dp),
            contentAlignment = Alignment.Center,
        ) {
            AtelierShimmerSurface(
                cornerRadius = 20.dp,
                modifier = Modifier.fillMaxSize(),
            )
            AtelierScanVeil(
                cornerRadius = 20.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("processing_scan_veil"),
            )
            AtelierPulseIndicator()
        }
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = when {
                captureMode == CaptureIngestionMode.OUTFIT_PHOTO ->
                    "Splitting outfit photo & auto-tagging pieces..."
                captureMode == CaptureIngestionMode.AUTO && count > 1 ->
                    "Classifying & splitting $count photos sequentially..."
                captureMode == CaptureIngestionMode.AUTO ->
                    "Detecting single item or outfit & extracting tags..."
                count > 1 ->
                    "Processing $count garments sequentially..."
                else ->
                    "Removing background & snapping CIELAB colors..."
            },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Processing locally on-device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewGarmentStage(
    draft: DraftGarmentReview,
    currentIndex: Int,
    totalCount: Int,
    isSaving: Boolean,
    modelsStatus: MlModelsStatus,
    edgeAiAvailable: Boolean,
    isRunningEdgeAiTagFallback: Boolean,
    edgeAiTagNotice: String?,
    isScanningCareTag: Boolean,
    careTagNotice: String?,
    speechAvailable: Boolean,
    speechStatus: AtelierSpeechStatus,
    showMoreAttributes: Boolean,
    onDownloadModelsOnWifi: () -> Unit,
    onRequestEdgeAiTagFallback: () -> Unit,
    onScanCareLabel: () -> Unit,
    onPickCareLabelFromGallery: () -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToName: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onOpenPrimaryPalette: () -> Unit,
    onOpenSecondaryPalette: () -> Unit,
    onSelectSlotFilter: (GarmentSlot) -> Unit,
    onSelectCategoryPreset: (CategoryDefault) -> Unit,
    onUpdateCustomSubCategory: (String) -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdateStockCount: (Int) -> Unit,
    onUpdateFit: (GarmentFit) -> Unit,
    onUpdateFabric: (FabricClass) -> Unit,
    onUpdatePattern: (GarmentPattern) -> Unit,
    onUpdateWarmth: (WarmthTier) -> Unit,
    onUpdateFormality: (Int) -> Unit,
    onToggleOccasion: (OccasionLane) -> Unit,
    onToggleVersatileBridge: () -> Unit,
    onToggleRainSensitive: () -> Unit,
    onToggleMoreAttributes: () -> Unit,
    onSwipeSaveDraft: () -> Unit,
    onSwipeDiscardDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val slotPresets = remember(draft.availablePresets, draft.selectedSlot) {
        draft.availablePresets.filter { it.slot == draft.selectedSlot }
            .ifEmpty { CategoryDefaults.forSlot(draft.selectedSlot) }
    }
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 84.dp.toPx() }
    var dragOffsetX by remember(draft.garmentId) { mutableFloatStateOf(0f) }
    val prefersReducedMotion = rememberPrefersReducedMotion()

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AnimatedContent(
            targetState = draft,
            contentKey = { it.garmentId },
            transitionSpec = {
                if (prefersReducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(240, easing = FitFolioMotion.EditorialEase)) togetherWith
                        fadeOut(tween(180, easing = FitFolioMotion.EditorialEase))
                }
            },
            label = "reviewDraftCutoutTransition",
        ) { shownDraft ->
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                        .testTag("add_review_swipe_card")
                        .pointerInput(shownDraft.garmentId, isSaving) {
                            if (isSaving) return@pointerInput
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragOffsetX >= swipeThresholdPx -> {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragOffsetX = 0f
                                            onSwipeSaveDraft()
                                        }
                                        dragOffsetX <= -swipeThresholdPx -> {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            dragOffsetX = 0f
                                            onSwipeDiscardDraft()
                                        }
                                        else -> dragOffsetX = 0f
                                    }
                                },
                                onDragCancel = { dragOffsetX = 0f },
                            ) { change, dragAmount ->
                                change.consume()
                                dragOffsetX += dragAmount
                            }
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = dragOffsetX
                                rotationZ = (dragOffsetX / 36f).coerceIn(-6f, 6f)
                            }
                            .clip(RoundedCornerShape(6.dp))
                            .background(semantic.cutoutStage)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
                    ) {
                    CutoutImage(
                        imageCutoutPath = shownDraft.imageCutoutPath,
                        contentDescription = shownDraft.name,
                        slotFallback = shownDraft.selectedSlot,
                        cornerRadius = 6.dp,
                        showFrame = false,
                        innerPadding = 10.dp,
                        castShadow = false,
                        autoTrim = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (kotlin.math.abs(dragOffsetX) > 24f) {
                        val isApprove = dragOffsetX > 0f
                        Text(
                            text = if (isApprove) "KEEP" else "DISCARD",
                            style = FitFolioEditorialText.eyebrow,
                            color = if (isApprove) semantic.scorePositiveContent else MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .align(if (isApprove) Alignment.TopStart else Alignment.TopEnd)
                                .padding(12.dp),
                        )
                    }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Swipe left: Discard",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (totalCount > 1) {
                        Text(
                            text = "Draft ${currentIndex + 1} of $totalCount",
                            style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                            color = semantic.bronzeAccent,
                        )
                    }
                    Text(
                        text = "Swipe right: Save",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        AtelierStudioCard(
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = semantic.studioCard,
            cornerRadius = 20.dp,
            shadowElevation = 1.5.dp,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AiTagStatusBar(
                    draft = draft,
                    modelsStatus = modelsStatus,
                    edgeAiAvailable = edgeAiAvailable,
                    isRunningEdgeAiTagFallback = isRunningEdgeAiTagFallback,
                    edgeAiTagNotice = edgeAiTagNotice,
                    onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                    onRequestEdgeAiTagFallback = onRequestEdgeAiTagFallback,
                )

                Top3ColorOverrideBar(
                    top3Candidates = draft.top3ColorCandidates,
                    selectedPrimary = draft.selectedPrimaryColor,
                    onSelectPrimary = onSelectPrimaryColor,
                    onOpenFullPalette = onOpenPrimaryPalette,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Secondary / Two-Tone Color",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    EditorialChoiceButton(
                        label = draft.selectedSecondaryColor?.displayName() ?: "None (tap to set)",
                        selected = draft.selectedSecondaryColor != null,
                        onClick = onOpenSecondaryPalette,
                        leadingIcon = draft.selectedSecondaryColor?.let { color ->
                            { ColorDot(colorBucket = color, size = 14.dp) }
                        },
                    )
                }
            }
        }

        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = false,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "CATEGORY DEFAULTS",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GarmentSlot.entries.forEach { slot ->
                        EditorialChoiceButton(
                            label = slot.displayName(),
                            selected = draft.selectedSlot == slot,
                            onClick = { onSelectSlotFilter(slot) },
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    slotPresets.forEach { preset ->
                        val isSelected = preset.subCategory == draft.selectedPreset.subCategory
                        EditorialChoiceButton(
                            label = preset.subCategory,
                            selected = isSelected,
                            onClick = { onSelectCategoryPreset(preset) },
                        )
                    }
                }
                OutlinedTextField(
                    value = draft.customSubCategory,
                    onValueChange = onUpdateCustomSubCategory,
                    label = { Text("Custom Subcategory") },
                    placeholder = { Text(draft.selectedPreset.subCategory) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        StockCountStepper(
            stockCount = draft.stockCount,
            onStockCountChange = onUpdateStockCount,
            min = 1,
            max = IngestionResult.MAX_STOCK_COUNT,
            wearLimit = draft.selectedPreset.wearLimit,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        AtelierStudioCard(
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = semantic.studioCard,
            cornerRadius = 20.dp,
            shadowElevation = 1.5.dp,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = onUpdateName,
                    label = { Text("Garment label") },
                    singleLine = true,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_garment_name_input"),
                )
                AtelierSpeechInputBar(
                    status = speechStatus,
                    isAvailable = speechAvailable,
                    onToggleListening = onToggleSpeechDictation,
                    placeholder = "Dictate custom garment label...",
                    applyLabel = "Use as Label",
                    onApplyTranscript = onApplySpeechToName,
                    onClearTranscript = onClearSpeechTranscript,
                )
            }
        }

        CareLabelOcrSection(
            draft = draft,
            isScanningCareTag = isScanningCareTag,
            careTagNotice = careTagNotice,
            onScanCareLabel = onScanCareLabel,
            onPickCareLabelFromGallery = onPickCareLabelFromGallery,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = false,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleMoreAttributes() },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smart defaults & lanes",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "${draft.selectedFit.displayName()} · ${draft.selectedFabric.displayName()} · ${draft.selectedWarmth.displayName()} · F${draft.selectedFormality} · ${draft.selectedOccasions.joinToString { it.displayName }}",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        painter = painterResource(
                            if (showMoreAttributes) {
                                CoreUiR.drawable.ic_fitfolio_chevron_up
                            } else {
                                CoreUiR.drawable.ic_fitfolio_chevron_down
                            },
                        ),
                        contentDescription = if (showMoreAttributes) "Collapse details" else "Expand details",
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(
                    visible = showMoreAttributes,
                    enter = if (prefersReducedMotion) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(220, easing = FitFolioMotion.EditorialEase)) + expandVertically(
                            animationSpec = tween(240, easing = FitFolioMotion.EditorialEase),
                        )
                    },
                    exit = if (prefersReducedMotion) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(160)) + shrinkVertically(
                            animationSpec = tween(200, easing = FitFolioMotion.EditorialEase),
                        )
                    },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Fit", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GarmentFit.entries.forEach { fit ->
                                EditorialChoiceButton(
                                    label = fit.displayName(),
                                    selected = draft.selectedFit == fit,
                                    onClick = { onUpdateFit(fit) },
                                )
                            }
                        }

                        Text("Pattern", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GarmentPattern.entries.forEach { pattern ->
                                EditorialChoiceButton(
                                    label = pattern.displayName(),
                                    selected = draft.selectedPattern == pattern,
                                    onClick = { onUpdatePattern(pattern) },
                                )
                            }
                        }

                        Text("Fabric", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FabricClass.entries.forEach { fabric ->
                                EditorialChoiceButton(
                                    label = fabric.displayName(),
                                    selected = draft.selectedFabric == fabric,
                                    onClick = { onUpdateFabric(fabric) },
                                )
                            }
                        }

                        Text("Warmth", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WarmthTier.entries.forEach { warmth ->
                                EditorialChoiceButton(
                                    label = warmth.displayName(),
                                    selected = draft.selectedWarmth == warmth,
                                    onClick = { onUpdateWarmth(warmth) },
                                )
                            }
                        }

                        Text("Formality (1 Gym – 5 Formal)", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..5).forEach { level ->
                                EditorialChoiceButton(
                                    label = "$level",
                                    selected = draft.selectedFormality == level,
                                    onClick = { onUpdateFormality(level) },
                                    textStyle = FitFolioEditorialText.tabularSpec,
                                )
                            }
                        }

                        Text("Occasion Lanes", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OccasionLane.entries.forEach { lane ->
                                EditorialChoiceButton(
                                    label = lane.displayName,
                                    selected = lane in draft.selectedOccasions,
                                    onClick = { onToggleOccasion(lane) },
                                )
                            }
                        }

                        if (draft.selectedSlot == GarmentSlot.FOOTWEAR) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Versatile bridge sneaker (levels 2–4)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = draft.isVersatileBridge,
                                    onCheckedChange = { onToggleVersatileBridge() },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Rain-sensitive (suede / canvas)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = draft.rainSensitive,
                                    onCheckedChange = { onToggleRainSensitive() },
                                )
                            }
                        } else if (draft.selectedSlot == GarmentSlot.ACCESSORY) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Versatile bridge accessory (levels 2–4)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = draft.isVersatileBridge,
                                    onCheckedChange = { onToggleVersatileBridge() },
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiTagStatusBar(
    draft: DraftGarmentReview,
    modelsStatus: MlModelsStatus,
    edgeAiAvailable: Boolean,
    isRunningEdgeAiTagFallback: Boolean,
    edgeAiTagNotice: String?,
    onDownloadModelsOnWifi: () -> Unit,
    onRequestEdgeAiTagFallback: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (draft.autoTagged || draft.detectedRegionHint != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                var needsDot = false
                if (draft.autoTagged) {
                    Text(
                        text = "Auto-tagged via FashionSigLIP",
                        style = FitFolioEditorialText.tabularSpec,
                        color = semantic.bronzeAccent,
                    )
                    needsDot = true
                    if (draft.subcategoryConfidence > 0f) {
                        Text(
                            text = " · ",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${(draft.subcategoryConfidence * 100).roundToInt()}% confidence",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                draft.detectedRegionHint?.let { region ->
                    if (needsDot) {
                        Text(
                            text = " · ",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Region: ${region.displayName()}",
                        style = FitFolioEditorialText.tabularSpec,
                        color = semantic.untriedBadgeContent,
                    )
                }
            }
        }

        if (!draft.autoTagged) {
            val canDownload = !modelsStatus.visionReady &&
                modelsStatus.downloadState != ModelDownloadState.QUEUED_WIFI &&
                modelsStatus.downloadState != ModelDownloadState.DOWNLOADING
            val fallbackMessage = when {
                modelsStatus.downloadState == ModelDownloadState.QUEUED_WIFI ->
                    "AI models queued for download — edit tags below."
                modelsStatus.downloadState == ModelDownloadState.DOWNLOADING ->
                    "Downloading AI models (${(modelsStatus.progressFraction * 100).roundToInt()}%) — edit tags below."
                !modelsStatus.visionReady ->
                    "Offline smart defaults active. Download AI models (Wi-Fi or mobile data) for auto-tagging."
                else ->
                    "Could not auto-tag this cutout — verify smart defaults below."
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = fallbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (canDownload) {
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = onDownloadModelsOnWifi) {
                            Text("Download", maxLines = 1)
                        }
                    }
                }
            }
        }

        if (edgeAiAvailable && DefaultEdgeAiAdvisor.isLowConfidence(
                confidence = draft.subcategoryConfidence,
                margin = draft.subcategoryMargin,
                calibrated = true,
            )
        ) {
            FilledTonalButton(
                onClick = onRequestEdgeAiTagFallback,
                enabled = !isRunningEdgeAiTagFallback,
                shape = RoundedCornerShape(12.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isRunningEdgeAiTagFallback) {
                    AtelierLoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = LocalContentColor.current,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Running Edge-AI Tag Fallback...")
                } else {
                    Text("Low Confidence — Ask Edge-AI to Tag")
                }
            }
        }

        if (!edgeAiTagNotice.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = semantic.bronzeSoft,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = edgeAiTagNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CareLabelOcrSection(
    draft: DraftGarmentReview,
    isScanningCareTag: Boolean,
    careTagNotice: String?,
    onScanCareLabel: () -> Unit,
    onPickCareLabelFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val careTag = draft.careTagInfo
    val fiberSummary = careTag?.fibers
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(" · ") { "${it.percentage}% ${it.material}" }
    val brandSummary = careTag?.brandName?.trim()?.takeIf { it.isNotEmpty() }
    val warningsSummary = careTag?.careWarnings
        ?.filter { it.isNotBlank() }
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(" · ")

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(4.dp),
        color = semantic.studioCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "CARE LABEL",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Extract fibers, rain sensitivity & brand on-device",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onScanCareLabel,
                    enabled = !isScanningCareTag,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("add_scan_care_label_button"),
                ) {
                    if (isScanningCareTag) {
                        AtelierLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Reading Label...",
                            style = FitFolioEditorialText.tabularSpec,
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Scan Care Label",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onPickCareLabelFromGallery,
                    enabled = !isScanningCareTag,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("add_pick_care_label_button"),
                ) {
                    Text(
                        text = "Pick Tag",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }

            if (careTag != null) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (fiberSummary != null) {
                        EditorialLedgerRow(
                            label = "Fibers",
                            value = fiberSummary,
                            showBottomDivider = true,
                            modifier = Modifier.testTag("add_care_tag_fibers_row"),
                        )
                    }
                    EditorialLedgerRow(
                        label = "Fabric",
                        value = draft.selectedFabric.displayName(),
                        showBottomDivider = brandSummary != null || draft.rainSensitive || warningsSummary != null,
                    )
                    if (brandSummary != null) {
                        EditorialLedgerRow(
                            label = "Brand",
                            value = brandSummary,
                            showBottomDivider = draft.rainSensitive || warningsSummary != null,
                            modifier = Modifier.testTag("add_care_tag_brand_row"),
                        )
                    }
                    if (draft.rainSensitive) {
                        EditorialLedgerRow(
                            label = "Weather Care",
                            value = "Rain-sensitive material",
                            valueColor = semantic.laundryContent,
                            showBottomDivider = warningsSummary != null,
                            modifier = Modifier.testTag("add_care_tag_rain_row"),
                        )
                    }
                    if (warningsSummary != null) {
                        EditorialLedgerRow(
                            label = "Care Notes",
                            value = warningsSummary,
                            showBottomDivider = false,
                        )
                    }
                }
            }

            if (!careTagNotice.isNullOrBlank()) {
                Text(
                    text = careTagNotice,
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("add_care_tag_notice"),
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
