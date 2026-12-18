package com.fitfolio.feature.scanner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FittingRoomVerdictTier
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierCameraPreview
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierSpeechInputBar
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialLedgerRow
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.Top3ColorOverrideBar
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.openAppSettings
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierMatchScoreGauge
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.InstrumentSerifFontFamily
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.atelierSharedGarment
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private enum class ScannerPaletteTarget {
    PRIMARY,
    SECONDARY,
}

@Composable
fun StoreScannerRoute(
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StoreScannerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val wishlistDir = remember(context) { StoragePaths.wishlistDir(context) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImageSelected(uri)
        }
    }

    val hangTagGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.scanHangTag(uri)
        }
    }

    var pendingHangTagTarget by remember { mutableStateOf<CameraTempFileHelper.CameraCaptureTarget?>(null) }
    val hangTagCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { captured ->
        val target = pendingHangTagTarget
        pendingHangTagTarget = null
        if (captured && target != null) {
            viewModel.scanHangTag(target.contentUri)
        } else {
            viewModel.onHangTagCaptureFailed(target?.file)
        }
    }

    val mirrorPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onMirrorPhotoSelected(uri)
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

    BackHandler(
        enabled = uiState.activeTab == StoreScannerTab.WISHLIST ||
            (uiState.activeTab == StoreScannerTab.MIRROR_CHECK && uiState.mirrorStage == MirrorCheckStage.RESULT) ||
            (uiState.activeTab == StoreScannerTab.SCAN && uiState.stage == StoreScannerStage.REPORT && !uiState.isCapturingPhoto),
    ) {
        when (uiState.activeTab) {
            StoreScannerTab.WISHLIST -> viewModel.selectTab(StoreScannerTab.SCAN)
            StoreScannerTab.MIRROR_CHECK -> viewModel.resetMirrorCheck()
            StoreScannerTab.SCAN -> viewModel.resetScan()
        }
    }

    val launchPhotoPicker: () -> Unit = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    StoreScannerScreen(
        uiState = uiState,
        wishlistDir = wishlistDir,
        modifier = modifier,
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
        onSelectTab = viewModel::selectTab,
        onSelectLane = viewModel::selectLane,
        onSelectPrimaryColor = viewModel::selectPrimaryColor,
        onSelectSecondaryColor = viewModel::selectSecondaryColor,
        onSelectSlotFilter = viewModel::selectSlotFilter,
        onSelectCategoryPreset = viewModel::selectCategoryPreset,
        onUpdateCustomSubCategory = viewModel::updateCustomSubCategory,
        onUpdateFit = viewModel::updateFit,
        onUpdatePattern = viewModel::updatePattern,
        onUpdateFabric = viewModel::updateFabric,
        onUpdateWarmth = viewModel::updateWarmth,
        onUpdateFormality = viewModel::updateFormality,
        onToggleOccasion = viewModel::toggleOccasion,
        onToggleMoreAttributes = viewModel::toggleShowMoreAttributes,
        onUpdateBrandNote = viewModel::updateBrandNote,
        onUpdatePriceNote = viewModel::updatePriceNote,
        onSaveToWishlist = { viewModel.saveCurrentScanToWishlist() },
        onSelectCompareCandidateA = viewModel::selectCompareCandidateA,
        onSelectCompareCandidateB = viewModel::selectCompareCandidateB,
        onBoughtThis = { id -> viewModel.promoteWishlistItemToCloset(id) },
        onDeleteWishlistItem = viewModel::deleteWishlistItem,
        onDownloadModelsOnWifi = viewModel::downloadModelsOnWifi,
        onCancelDownloads = viewModel::cancelModelDownloads,
        onResetScan = viewModel::resetScan,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onDismissError = viewModel::dismissError,
        onDismissStatusMessage = viewModel::dismissStatusMessage,
        onScanHangTag = {
            if (uiState.cameraPermission == ScannerCameraPermissionState.GRANTED) {
                val target = viewModel.createCameraCaptureTarget()
                pendingHangTagTarget = target
                viewModel.onHangTagCaptureStarted(target.file)
                runCatching {
                    hangTagCameraLauncher.launch(target.contentUri)
                }.onFailure {
                    pendingHangTagTarget = null
                    viewModel.onHangTagCaptureFailed(target.file)
                }
            } else {
                hangTagGalleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
        },
        onPickHangTagFromGallery = {
            hangTagGalleryLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onMirrorPreviewFrame = viewModel::processMirrorPreviewFrame,
        onMirrorManualCapture = { imageCapture ->
            val target = viewModel.createCameraCaptureTarget()
            viewModel.onMirrorCaptureStarted(target.file)
            val outputOptions = ImageCapture.OutputFileOptions.Builder(target.file).build()
            runCatching {
                imageCapture.takePicture(
                    outputOptions,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            viewModel.onMirrorPhotoSelected(target.contentUri)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            viewModel.onMirrorCaptureFailed(target.file)
                        }
                    },
                )
            }.onFailure {
                viewModel.onMirrorCaptureFailed(target.file)
            }
        },
        onPickMirrorPhoto = {
            mirrorPhotoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onResetMirrorCheck = viewModel::resetMirrorCheck,
        onToggleSpeechDictation = viewModel::toggleSpeechDictation,
        onApplySpeechToBrand = viewModel::applyVoiceTranscriptToBrandNote,
        onApplySpeechToMirrorQuery = viewModel::applyVoiceTranscriptToMirrorQuery,
        onClearSpeechTranscript = viewModel::clearSpeechTranscript,
    )
}

@Composable
fun StoreScannerScreen(
    uiState: StoreScannerUiState,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onSelectSecondaryColor: (ColorBucket?) -> Unit,
    onSelectSlotFilter: (GarmentSlot) -> Unit,
    onSelectCategoryPreset: (CategoryDefault) -> Unit,
    onUpdateCustomSubCategory: (String) -> Unit,
    onUpdateFit: (GarmentFit) -> Unit,
    onUpdatePattern: (GarmentPattern) -> Unit,
    onUpdateFabric: (FabricClass) -> Unit,
    onUpdateWarmth: (WarmthTier) -> Unit,
    onUpdateFormality: (Int) -> Unit,
    onToggleOccasion: (OccasionLane) -> Unit,
    onToggleMoreAttributes: () -> Unit,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
    onResetScan: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onDismissError: () -> Unit,
    onSelectTab: (StoreScannerTab) -> Unit = {},
    onUpdateBrandNote: (String) -> Unit = {},
    onUpdatePriceNote: (String) -> Unit = {},
    onSaveToWishlist: () -> Unit = {},
    onSelectCompareCandidateA: (String) -> Unit = {},
    onSelectCompareCandidateB: (String) -> Unit = {},
    onBoughtThis: (String) -> Unit = {},
    onDeleteWishlistItem: (String) -> Unit = {},
    onDismissStatusMessage: () -> Unit = {},
    onScanHangTag: () -> Unit = {},
    onPickHangTagFromGallery: () -> Unit = {},
    onMirrorPreviewFrame: (Bitmap) -> Unit = {},
    onMirrorManualCapture: (ImageCapture) -> Unit = {},
    onPickMirrorPhoto: () -> Unit = {},
    onResetMirrorCheck: () -> Unit = {},
    onToggleSpeechDictation: () -> Unit = {},
    onApplySpeechToBrand: (String) -> Unit = {},
    onApplySpeechToMirrorQuery: (String) -> Unit = {},
    onClearSpeechTranscript: () -> Unit = {},
    wishlistDir: File? = null,
    modifier: Modifier = Modifier,
) {
    var activePaletteTarget by remember { mutableStateOf<ScannerPaletteTarget?>(null) }
    val semantic = FitFolioThemeTokens.semantic
    val context = LocalContext.current
    val resolvedWishlistDir = remember(wishlistDir, context) {
        wishlistDir ?: StoragePaths.wishlistDir(context)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val subtitle = when (uiState.activeTab) {
                StoreScannerTab.WISHLIST ->
                    "${uiState.wishlistItems.size} saved · Live ${uiState.closetSize}-item closet check"
                StoreScannerTab.MIRROR_CHECK -> when (uiState.mirrorStage) {
                    MirrorCheckStage.PREVIEW_FRAMING -> "Full-body mirror framing · 800 ms hold"
                    MirrorCheckStage.ANALYZING -> "Matching outfit pieces..."
                    MirrorCheckStage.RESULT -> "${uiState.selectedLane.displayName} · Live mirror result"
                }
                StoreScannerTab.SCAN -> when (uiState.stage) {
                    StoreScannerStage.CAPTURE -> "${uiState.closetSize} closet items · Zero saved cutouts"
                    StoreScannerStage.ANALYZING -> "Evaluating garment..."
                    StoreScannerStage.REPORT -> "${uiState.selectedLane.displayName} · Whole closet check"
                }
            }
            AtelierTopHeader(
                eyebrow = if (uiState.activeTab == StoreScannerTab.MIRROR_CHECK) "MIRROR CHECK" else "BUY CHECK",
                title = if (uiState.activeTab == StoreScannerTab.MIRROR_CHECK) "Mirror Check" else "Should I Buy This?",
                subtitle = subtitle,
                actions = {
                    when (uiState.activeTab) {
                        StoreScannerTab.WISHLIST -> {
                            Surface(
                                onClick = { onSelectTab(StoreScannerTab.SCAN) },
                                shape = RoundedCornerShape(4.dp),
                                color = semantic.studioCard,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 0.dp,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 38.dp)
                                    .pressableScale(pressedScale = 0.95f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text("Scan Item", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }

                        StoreScannerTab.MIRROR_CHECK -> {
                            if (uiState.mirrorStage == MirrorCheckStage.RESULT) {
                                Surface(
                                    onClick = onResetMirrorCheck,
                                    shape = RoundedCornerShape(4.dp),
                                    color = semantic.studioCard,
                                    border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.6f)),
                                    shadowElevation = 0.dp,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 38.dp)
                                        .pressableScale(pressedScale = 0.95f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                                            contentDescription = null,
                                            tint = semantic.bronzeAccent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text("Check Another", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        StoreScannerTab.SCAN -> when (uiState.stage) {
                            StoreScannerStage.CAPTURE -> {
                                if (uiState.cameraPermission != ScannerCameraPermissionState.GRANTED) {
                                    Surface(
                                        onClick = onPickFromGallery,
                                        shape = CircleShape,
                                        color = semantic.studioCard,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                        shadowElevation = 1.dp,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 38.dp)
                                            .pressableScale(pressedScale = 0.95f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                                                contentDescription = null,
                                                tint = semantic.bronzeAccent,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text("Photo Picker", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }

                            StoreScannerStage.REPORT -> {
                                Surface(
                                    onClick = onResetScan,
                                    shape = CircleShape,
                                    color = semantic.studioCard,
                                    border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.45f)),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 38.dp)
                                        .pressableScale(pressedScale = 0.95f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                                            contentDescription = null,
                                            tint = semantic.bronzeAccent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Scan Another",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }

                            StoreScannerStage.ANALYZING -> Unit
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
            ScannerTabBar(
                activeTab = uiState.activeTab,
                wishlistCount = uiState.wishlistItems.size,
                wishlistEnabled = !(uiState.activeTab == StoreScannerTab.SCAN &&
                    uiState.stage == StoreScannerStage.ANALYZING),
                onSelectTab = onSelectTab,
            )

            AtelierNoticeBanner(
                text = uiState.errorMessage,
                isError = true,
                onDismiss = onDismissError,
            )
            AtelierNoticeBanner(
                text = uiState.statusMessage,
                isError = false,
                onDismiss = onDismissStatusMessage,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (uiState.activeTab) {
                    StoreScannerTab.WISHLIST -> {
                        WishlistStage(
                            uiState = uiState,
                            wishlistDir = resolvedWishlistDir,
                            onSelectLane = onSelectLane,
                            onSwitchToScanner = { onSelectTab(StoreScannerTab.SCAN) },
                            onSelectCompareCandidateA = onSelectCompareCandidateA,
                            onSelectCompareCandidateB = onSelectCompareCandidateB,
                            onBoughtThis = onBoughtThis,
                            onDeleteWishlistItem = onDeleteWishlistItem,
                            onOpenGarmentDetail = onOpenGarmentDetail,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    StoreScannerTab.MIRROR_CHECK -> {
                        MirrorCheckStageView(
                            uiState = uiState,
                            onSelectLane = onSelectLane,
                            onRequestCameraPermission = onRequestCameraPermission,
                            onOpenAppSettings = onOpenAppSettings,
                            onMirrorPreviewFrame = onMirrorPreviewFrame,
                            onMirrorManualCapture = onMirrorManualCapture,
                            onPickMirrorPhoto = onPickMirrorPhoto,
                            onResetMirrorCheck = onResetMirrorCheck,
                            onOpenGarmentDetail = onOpenGarmentDetail,
                            onToggleSpeechDictation = onToggleSpeechDictation,
                            onApplySpeechToMirrorQuery = onApplySpeechToMirrorQuery,
                            onClearSpeechTranscript = onClearSpeechTranscript,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    StoreScannerTab.SCAN -> {
                        val prefersReducedMotion = rememberPrefersReducedMotion()
                        AnimatedContent(
                            targetState = uiState.stage,
                            transitionSpec = {
                                if (prefersReducedMotion) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    (fadeIn(tween(240, easing = FitFolioMotion.EditorialEase)) +
                                        slideInVertically(tween(260, easing = FitFolioMotion.EditorialEase)) { it / 14 }) togetherWith
                                        fadeOut(tween(160, easing = FitFolioMotion.EditorialEase))
                                }
                            },
                            label = "scannerStageTransition",
                            modifier = Modifier.fillMaxSize(),
                        ) { activeStage ->
                            when (activeStage) {
                                StoreScannerStage.CAPTURE -> {
                                    CaptureRackStage(
                                        cameraPermission = uiState.cameraPermission,
                                        isCapturingPhoto = uiState.isCapturingPhoto,
                                        modelsStatus = uiState.modelsStatus,
                                        onRequestCameraPermission = onRequestCameraPermission,
                                        onOpenAppSettings = onOpenAppSettings,
                                        onPickFromGallery = onPickFromGallery,
                                        onCapturePhoto = onCapturePhoto,
                                        onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                                        onCancelDownloads = onCancelDownloads,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                StoreScannerStage.ANALYZING -> {
                                    AnalyzingStage(modifier = Modifier.fillMaxSize())
                                }

                                StoreScannerStage.REPORT -> {
                                    val draft = uiState.draft
                                    val report = uiState.report
                                    if (draft != null && report != null) {
                                        ScannerReportStage(
                                            uiState = uiState,
                                            draft = draft,
                                            report = report,
                                            onSelectLane = onSelectLane,
                                            onSelectPrimaryColor = onSelectPrimaryColor,
                                            onOpenPrimaryPalette = { activePaletteTarget = ScannerPaletteTarget.PRIMARY },
                                            onOpenSecondaryPalette = { activePaletteTarget = ScannerPaletteTarget.SECONDARY },
                                            onSelectSlotFilter = onSelectSlotFilter,
                                            onSelectCategoryPreset = onSelectCategoryPreset,
                                            onUpdateCustomSubCategory = onUpdateCustomSubCategory,
                                            onUpdateFit = onUpdateFit,
                                            onUpdatePattern = onUpdatePattern,
                                            onUpdateFabric = onUpdateFabric,
                                            onUpdateWarmth = onUpdateWarmth,
                                            onUpdateFormality = onUpdateFormality,
                                            onToggleOccasion = onToggleOccasion,
                                            onToggleMoreAttributes = onToggleMoreAttributes,
                                            onUpdateBrandNote = onUpdateBrandNote,
                                            onUpdatePriceNote = onUpdatePriceNote,
                                            onSaveToWishlist = onSaveToWishlist,
                                            onOpenWishlist = { onSelectTab(StoreScannerTab.WISHLIST) },
                                            onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                                            onCancelDownloads = onCancelDownloads,
                                            onOpenGarmentDetail = onOpenGarmentDetail,
                                            onScanHangTag = onScanHangTag,
                                            onPickHangTagFromGallery = onPickHangTagFromGallery,
                                            onToggleSpeechDictation = onToggleSpeechDictation,
                                            onApplySpeechToBrand = onApplySpeechToBrand,
                                            onClearSpeechTranscript = onClearSpeechTranscript,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val draft = uiState.draft
    if (activePaletteTarget != null && draft != null) {
        val isPrimary = activePaletteTarget == ScannerPaletteTarget.PRIMARY
        FullColorPaletteBottomSheet(
            title = if (isPrimary) "Candidate Primary Color" else "Candidate Secondary Color",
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
private fun ScannerTabBar(
    activeTab: StoreScannerTab,
    wishlistCount: Int,
    wishlistEnabled: Boolean,
    onSelectTab: (StoreScannerTab) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()

    val wishlistLabel = if (wishlistCount > 0) "WISHLIST ($wishlistCount)" else "WISHLIST"
    val tabs = listOf(
        Triple(StoreScannerTab.SCAN, "STORE BUY", "scanner_tab_scan"),
        Triple(StoreScannerTab.MIRROR_CHECK, "MIRROR CHECK", "scanner_tab_mirror_check"),
        Triple(StoreScannerTab.WISHLIST, wishlistLabel, "scanner_tab_wishlist"),
    )
    val selectedIndex = tabs.indexOfFirst { it.first == activeTab }.coerceAtLeast(0)

    val tabBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var initialized by remember { mutableStateOf(false) }
    var lastIndex by remember { mutableIntStateOf(selectedIndex) }
    val animX = remember { Animatable(0f) }
    val animW = remember { Animatable(0f) }

    val targetBounds = tabBounds[selectedIndex]
    LaunchedEffect(selectedIndex, targetBounds, prefersReducedMotion) {
        val bounds = targetBounds ?: return@LaunchedEffect
        val changed = lastIndex != selectedIndex
        lastIndex = selectedIndex
        if (!initialized || prefersReducedMotion || !changed) {
            animX.snapTo(bounds.first)
            animW.snapTo(bounds.second)
            initialized = true
        } else {
            launch { animX.animateTo(bounds.first, FitFolioMotion.MagneticSpring) }
            launch { animW.animateTo(bounds.second, FitFolioMotion.MagneticSpring) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanner_tab_bar"),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val activeX = if (initialized) animX.value else (targetBounds?.first ?: 0f)
            val activeW = if (initialized) animW.value else (targetBounds?.second ?: 0f)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, (tab, label, tag) ->
                    val isSelected = index == selectedIndex
                    val enabled = tab != StoreScannerTab.WISHLIST || wishlistEnabled
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = if (prefersReducedMotion) {
                            snap()
                        } else {
                            tween(durationMillis = 180, easing = FitFolioMotion.EditorialEase)
                        },
                        label = "scannerTabText_$index",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag(tag)
                            .onPlaced { coords ->
                                tabBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
                            }
                            .selectable(
                                selected = isSelected,
                                enabled = enabled,
                                role = Role.Tab,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                },
                            )
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = FitFolioEditorialText.eyebrow.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (activeW > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset { IntOffset(activeX.roundToInt(), 0) }
                        .width(with(density) { activeW.toDp() })
                        .height(2.dp)
                        .background(semantic.bronzeAccent),
                )
            }
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun CaptureRackStage(
    cameraPermission: ScannerCameraPermissionState,
    isCapturingPhoto: Boolean,
    modelsStatus: MlModelsStatus,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onCapturePhoto: (ImageCapture) -> Unit,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        if (!modelsStatus.visionReady) {
            VisionModelDownloadSection(
                modelsStatus = modelsStatus,
                onDownloadModelsOnWifi = onDownloadModelsOnWifi,
                onCancelDownloads = onCancelDownloads,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when (cameraPermission) {
                ScannerCameraPermissionState.GRANTED -> {
                    LiveRackCameraView(
                        isCapturingPhoto = isCapturingPhoto,
                        onCapturePhoto = onCapturePhoto,
                        onPickFromGallery = onPickFromGallery,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                ScannerCameraPermissionState.DENIED_CAN_RETRY,
                ScannerCameraPermissionState.PERMANENTLY_DENIED -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 6.dp, bottom = 124.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CameraPermissionDeniedCard(
                            isPermanentlyDenied = cameraPermission == ScannerCameraPermissionState.PERMANENTLY_DENIED,
                            onRequestPermissionAgain = onRequestCameraPermission,
                            onPickFromGallery = onPickFromGallery,
                            onOpenAppSettings = onOpenAppSettings,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }

                ScannerCameraPermissionState.NOT_REQUESTED -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 6.dp, bottom = 124.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EditorialSection(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            containerColor = semantic.studioCard,
                            showTopDivider = true,
                            showBottomDivider = true,
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 24.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = semantic.cutoutStage,
                                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                                    shadowElevation = 0.dp,
                                    modifier = Modifier.size(52.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_garment),
                                            contentDescription = null,
                                            tint = semantic.bronzeAccent,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = "STORE RACK CHECK",
                                    style = FitFolioEditorialText.eyebrow,
                                    color = semantic.bronzeAccent,
                                )
                                Text(
                                    text = "Scan a store rack item",
                                    style = MaterialTheme.typography.displaySmall,
                                    textAlign = TextAlign.Start,
                                )
                                Text(
                                    text = "See how many outfits >= 82 this piece unlocks across your whole closet (including laundry) and check for > 0.90 duplicates before buying.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Start,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = onPickFromGallery,
                                    shape = RoundedCornerShape(16.dp),
                                    elevation = ButtonDefaults.buttonElevation(
                                        defaultElevation = 1.5.dp,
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
                                    shape = RoundedCornerShape(16.dp),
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
    }
}

@Composable
private fun VisionModelDownloadSection(
    modelsStatus: MlModelsStatus,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_info),
                    contentDescription = null,
                    tint = semantic.bronzeAccent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = when (modelsStatus.downloadState) {
                        ModelDownloadState.QUEUED_WIFI -> "Queued for model download"
                        ModelDownloadState.DOWNLOADING -> "Downloading FashionSigLIP (${(modelsStatus.progressFraction * 100f).roundToInt()}%)"
                        ModelDownloadState.FAILED -> "Model download paused — retry download"
                        else -> "AI vision model optional for >90% duplicate checks"
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = modelsStatus.statusMessage
                    ?: "Download Marqo-FashionSigLIP (Wi-Fi or mobile data) for automatic garment tagging and > 0.90 visual similarity alerts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (modelsStatus.downloadState) {
                ModelDownloadState.QUEUED_WIFI,
                ModelDownloadState.DOWNLOADING -> {
                    LinearProgressIndicator(
                        progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        strokeCap = StrokeCap.Round,
                    )
                    TextButton(
                        onClick = onCancelDownloads,
                        shape = CircleShape,
                    ) {
                        Text("Cancel Download")
                    }
                }

                else -> {
                    FilledTonalButton(
                        onClick = onDownloadModelsOnWifi,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Download AI Models")
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveRackCameraView(
    isCapturingPhoto: Boolean,
    onCapturePhoto: (ImageCapture) -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val context = LocalContext.current
    val view = LocalView.current
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBindFailed by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                ) {
                    val cornerLen = 26.dp.toPx()
                    val strokePx = 2.dp.toPx()
                    val reticleColor = Color(0xFFFDFBF8).copy(alpha = 0.85f)
                    val w = size.width
                    val h = size.height
                    // Top-left bracket
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(cornerLen, 0f), strokePx, StrokeCap.Round)
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, cornerLen), strokePx, StrokeCap.Round)
                    // Top-right bracket
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(w - cornerLen, 0f), androidx.compose.ui.geometry.Offset(w, 0f), strokePx, StrokeCap.Round)
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(w, 0f), androidx.compose.ui.geometry.Offset(w, cornerLen), strokePx, StrokeCap.Round)
                    // Bottom-left bracket
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(0f, h - cornerLen), androidx.compose.ui.geometry.Offset(0f, h), strokePx, StrokeCap.Round)
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(0f, h), androidx.compose.ui.geometry.Offset(cornerLen, h), strokePx, StrokeCap.Round)
                    // Bottom-right bracket
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(w, h - cornerLen), androidx.compose.ui.geometry.Offset(w, h), strokePx, StrokeCap.Round)
                    drawLine(reticleColor, androidx.compose.ui.geometry.Offset(w - cornerLen, h), androidx.compose.ui.geometry.Offset(w, h), strokePx, StrokeCap.Round)
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp),
                    shape = CircleShape,
                    color = Color(0xFF171412).copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, Color(0xFFFDFBF8).copy(alpha = 0.22f)),
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = "Frame rack garment clearly",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFDFBF8),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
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
                        shape = RoundedCornerShape(16.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 1.5.dp,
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
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onPickFromGallery,
                shape = RoundedCornerShape(14.dp),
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
                border = BorderStroke(2.5.dp, semantic.bronzeSoft),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .pressableScale(enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed, pressedScale = 0.92f)
                    .clickable(
                        enabled = !isCapturingPhoto && imageCapture != null && !cameraBindFailed,
                    ) {
                        AtelierHaptics.playScanLockSymphony(context, view)
                        imageCapture?.let(onCapturePhoto)
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isCapturingPhoto) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = semantic.onBronzeAccent,
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = "Scan garment photo",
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

private val SCAN_ANALYZING_CAPTIONS = listOf(
    "Isolating garment silhouette...",
    "Snapping CIELAB color tones...",
    "Checking > 0.90 closet duplicates...",
)

@Composable
private fun AnalyzingStage(modifier: Modifier = Modifier) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val captionIndex: Int = if (prefersReducedMotion) {
        0
    } else {
        val infinite = rememberInfiniteTransition(label = "scannerAnalyzingSteps")
        val stepPhase by infinite.animateFloat(
            initialValue = 0f,
            targetValue = SCAN_ANALYZING_CAPTIONS.size.toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "analyzingStepPhase",
        )
        stepPhase.toInt().coerceIn(0, SCAN_ANALYZING_CAPTIONS.lastIndex)
    }

    val silhouetteContour = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val silhouetteFill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(width = 216.dp, height = 228.dp),
            contentAlignment = Alignment.Center,
        ) {
            AtelierShimmerSurface(
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 20.dp,
                baseColor = semantic.cutoutStage,
                highlightColor = semantic.studioCard,
                borderColor = semantic.cutoutBorder,
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(26.dp)
                    .clearAndSetSemantics {},
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                // Minimalist atelier garment silhouette + hanger neckline
                val garmentPath = Path().apply {
                    moveTo(w * 0.38f, h * 0.14f)
                    quadraticTo(w * 0.50f, h * 0.22f, w * 0.62f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.28f)
                    lineTo(w * 0.94f, h * 0.56f)
                    lineTo(w * 0.78f, h * 0.60f)
                    lineTo(w * 0.74f, h * 0.42f)
                    lineTo(w * 0.74f, h * 0.90f)
                    lineTo(w * 0.26f, h * 0.90f)
                    lineTo(w * 0.26f, h * 0.42f)
                    lineTo(w * 0.22f, h * 0.60f)
                    lineTo(w * 0.06f, h * 0.56f)
                    lineTo(w * 0.14f, h * 0.28f)
                    close()
                }
                drawPath(path = garmentPath, color = silhouetteFill)
                drawPath(
                    path = garmentPath,
                    color = silhouetteContour,
                    style = Stroke(
                        width = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            AtelierScanVeil(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("scanner_analyzing_scan_veil"),
                cornerRadius = 20.dp,
            )

            AtelierPulseIndicator(
                size = 56.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Surface(
            shape = CircleShape,
            color = semantic.bronzeSoft,
            border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.28f)),
            shadowElevation = 0.dp,
            modifier = Modifier.testTag("scanner_analyzing_caption"),
        ) {
            AnimatedContent(
                targetState = SCAN_ANALYZING_CAPTIONS[captionIndex],
                transitionSpec = {
                    if (prefersReducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInVertically(
                            animationSpec = tween(260, easing = FitFolioMotion.EditorialEase),
                        ) { it / 2 } + fadeIn(tween(220))) togetherWith
                            (slideOutVertically(
                                animationSpec = tween(220, easing = FitFolioMotion.EditorialEase),
                            ) { -it / 2 } + fadeOut(tween(180)))
                    }
                },
                label = "scannerAnalyzingCaption",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            ) { caption ->
                Text(
                    text = caption,
                    style = FitFolioEditorialText.tabularSpec,
                    color = semantic.bronzeAccent,
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Evaluating against your whole closet...",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Isolating subject, snapping CIELAB colors, and checking > 0.90 visual similarity purely in memory.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScannerReportStage(
    uiState: StoreScannerUiState,
    draft: CandidateScanDraft,
    report: StoreScanSimulationReport,
    onSelectLane: (OccasionLane) -> Unit,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onOpenPrimaryPalette: () -> Unit,
    onOpenSecondaryPalette: () -> Unit,
    onSelectSlotFilter: (GarmentSlot) -> Unit,
    onSelectCategoryPreset: (CategoryDefault) -> Unit,
    onUpdateCustomSubCategory: (String) -> Unit,
    onUpdateFit: (GarmentFit) -> Unit,
    onUpdatePattern: (GarmentPattern) -> Unit,
    onUpdateFabric: (FabricClass) -> Unit,
    onUpdateWarmth: (WarmthTier) -> Unit,
    onUpdateFormality: (Int) -> Unit,
    onToggleOccasion: (OccasionLane) -> Unit,
    onToggleMoreAttributes: () -> Unit,
    onUpdateBrandNote: (String) -> Unit,
    onUpdatePriceNote: (String) -> Unit,
    onSaveToWishlist: () -> Unit,
    onOpenWishlist: () -> Unit,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onScanHangTag: () -> Unit,
    onPickHangTagFromGallery: () -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToBrand: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val slotPresets = remember(draft.availablePresets, draft.selectedSlot) {
        draft.availablePresets.filter { it.slot == draft.selectedSlot }
    }
    val firstComboIndexByGarmentId = remember(report.topComboPreviews, report.redundantMatches) {
        val redundantIds = report.redundantMatches.mapTo(mutableSetOf()) { it.garment.id }
        buildMap {
            report.topComboPreviews.forEachIndexed { comboIndex, outfit ->
                listOfNotNull(
                    outfit.onePiece,
                    outfit.top,
                    outfit.layer,
                    outfit.bottom,
                    outfit.footwear,
                    outfit.accessory,
                ).forEach { garment ->
                    if (garment.id != report.candidate.id && garment.id !in redundantIds) {
                        putIfAbsent(garment.id, comboIndex)
                    }
                }
            }
        }
    }

    val versatilityTarget = (report.versatilityPct / 100f).coerceIn(0f, 1f)
    val animatedVersatility by animateFloatAsState(
        targetValue = versatilityTarget,
        animationSpec = if (prefersReducedMotion) {
            snap()
        } else {
            tween(durationMillis = 480, easing = FitFolioMotion.EditorialEase)
        },
        label = "scannerVersatilityGauge",
    )
    val criticVerdict = report.fittingRoomVerdict
    val verdictTier = criticVerdict?.tier ?: when (report.verdict) {
        StoreCheckVerdict.BUY -> FittingRoomVerdictTier.BUY
        StoreCheckVerdict.SLEEP_ON_IT -> FittingRoomVerdictTier.SLEEP_ON_IT
        StoreCheckVerdict.SKIP -> FittingRoomVerdictTier.SKIP
    }
    val verdictColor = when (verdictTier) {
        FittingRoomVerdictTier.BUY -> semantic.scorePositiveContent
        FittingRoomVerdictTier.SLEEP_ON_IT -> semantic.bronzeAccent
        FittingRoomVerdictTier.SKIP -> MaterialTheme.colorScheme.error
    }
    LaunchedEffect(report.candidate.name, verdictTier, report.elapsedMs) {
        when (verdictTier) {
            FittingRoomVerdictTier.BUY -> AtelierHaptics.confirm(view)
            FittingRoomVerdictTier.SLEEP_ON_IT -> AtelierHaptics.segmentTick(view)
            FittingRoomVerdictTier.SKIP -> AtelierHaptics.reject(view)
        }
    }
    val latencyText = String.format(Locale.US, "%.1f ms", report.elapsedMs)
    val confPct = (draft.subcategoryConfidence * 100f).toInt().coerceIn(0, 99)
    val twinStat = when {
        report.closestOwnedMatch != null ->
            "${(report.closestOwnedMatch.cosineSimilarity.coerceIn(0f, 1f) * 100f).roundToInt()}% Twin"
        report.hasCandidateEmbedding -> "0% Twin"
        else -> "Twin Offline"
    }
    val rainStat = if (report.candidate.rainSensitive) "Rain Risk" else "Rain Safe"
    val bluntStatsLine = "+${report.totalCleanOutfitsCount} Clean Outfits · $twinStat · $rainStat"
    val weatherText = buildString {
        append("${uiState.weather.tempC.roundToInt()}°C · ")
        if (uiState.weather.precipProb > 50.0) {
            append("Rain ${uiState.weather.precipProb.roundToInt()}%")
        } else {
            append("Dry")
        }
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(top = 6.dp),
    ) {
        // 1. Editorial Verdict + Asymmetric Store Piece vs Owned Match Comparison
        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "STORE CHECK VERDICT",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "${uiState.selectedLane.displayName} · $latencyText",
                        style = FitFolioEditorialText.tabularSpec,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = verdictTier.headline,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontFamily = InstrumentSerifFontFamily,
                                fontWeight = FontWeight.Normal,
                                lineHeight = 40.sp,
                            ),
                            color = verdictColor,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scanner_verdict_headline"),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                AtelierMatchScoreGauge(
                                    scoreFraction = animatedVersatility,
                                    size = 44.dp,
                                    strokeWidth = 3.5.dp,
                                    activeColor = verdictColor,
                                )
                                Text(
                                    text = "${report.versatilityPct}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    EditorialRollingCounter(
                        value = report.unlocked82PlusCount,
                        prefix = "Unlocks ",
                        suffix = " outfits >= 82",
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("scanner_unlocked_counter"),
                    )
                    if (!criticVerdict?.rationale.isNullOrBlank()) {
                        Text(
                            text = criticVerdict.rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("scanner_verdict_rationale"),
                        )
                    }
                    Text(
                        text = when {
                            draft.autoTagged && draft.subcategoryConfidence > 0f ->
                                "Auto-tagged via FashionSigLIP ($confPct%) · In-memory only"
                            draft.autoTagged ->
                                "Auto-tagged via FashionSigLIP · In-memory only"
                            else ->
                                "Ephemeral preview · Not saved to closet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Asymmetric Side-by-Side Comparison: Store Piece vs Closest Owned Match
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1.35f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "STORE PIECE",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        InMemoryCutoutPreview(
                            webpBytes = draft.previewCutoutWebpBytes,
                            contentDescription = report.candidate.name,
                            slotFallback = draft.selectedSlot,
                            cornerRadius = 18.dp,
                            castShadow = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp),
                        )
                        Text(
                            text = report.candidate.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${draft.selectedSlot.displayName()} · ${draft.selectedWarmth.displayName()} · F${draft.selectedFormality}",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(0.85f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "OWNED MATCH",
                            style = FitFolioEditorialText.eyebrow,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val closestEmbeddingMatch = report.closestOwnedMatch
                        val fallbackOwned = report.closestSameSlotGarment
                        when {
                            closestEmbeddingMatch != null -> {
                                val twinPct = (closestEmbeddingMatch.cosineSimilarity.coerceIn(0f, 1f) * 100f).roundToInt()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenGarmentDetail(closestEmbeddingMatch.garment.id) },
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CutoutImage(
                                        imageCutoutPath = closestEmbeddingMatch.garment.imageCutoutPath,
                                        contentDescription = closestEmbeddingMatch.garment.name,
                                        slotFallback = closestEmbeddingMatch.garment.slot,
                                        cornerRadius = 18.dp,
                                        castShadow = true,
                                        autoTrim = true,
                                        sharedKey = atelierGarmentSharedKey(closestEmbeddingMatch.garment.id, "garment_hero"),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(136.dp),
                                    )
                                    Text(
                                        text = closestEmbeddingMatch.garment.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "$twinPct% Twin · ${closestEmbeddingMatch.garment.totalWears} wears",
                                        style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                                        color = if (closestEmbeddingMatch.cosineSimilarity > NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("scanner_owned_match_wears"),
                                    )
                                }
                            }

                            fallbackOwned != null -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenGarmentDetail(fallbackOwned.id) },
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CutoutImage(
                                        imageCutoutPath = fallbackOwned.imageCutoutPath,
                                        contentDescription = fallbackOwned.name,
                                        slotFallback = fallbackOwned.slot,
                                        cornerRadius = 18.dp,
                                        castShadow = true,
                                        autoTrim = true,
                                        sharedKey = atelierGarmentSharedKey(fallbackOwned.id, "garment_hero"),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(136.dp),
                                    )
                                    Text(
                                        text = fallbackOwned.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (report.hasCandidateEmbedding) {
                                            "0% Twin · Same slot"
                                        } else {
                                            "Same slot · Twin off"
                                        },
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            else -> {
                                val slotLabel = draft.selectedSlot.displayName().lowercase()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(136.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(semantic.cutoutStage)
                                        .border(1.dp, semantic.cutoutBorder, RoundedCornerShape(18.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_garment),
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent.copy(alpha = 0.55f),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                                Text(
                                    text = "No owned $slotLabel",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "0% Twin · First in slot",
                                    style = FitFolioEditorialText.tabularSpec,
                                    color = semantic.scorePositiveContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                // Blunt tabular ledger summary
                Text(
                    text = bluntStatsLine,
                    style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("scanner_blunt_ledger"),
                )

                // Flat solid 2.dp versatility bar
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "VERSATILITY",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        EditorialRollingCounter(
                            value = report.versatilityPct,
                            suffix = "% versatility",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("scanner_versatility_counter"),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant)
                            .testTag("scanner_versatility_gauge")
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(animatedVersatility, 0f..1f)
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedVersatility)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (report.versatilityPct >= 60) {
                                        semantic.scorePositiveContent
                                    } else {
                                        semantic.bronzeAccent
                                    },
                                ),
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    if (report.gapFillSummary.isNotBlank()) {
                        EditorialLedgerRow(
                            label = "Wardrobe Gap",
                            value = report.gapFillSummary,
                            valueColor = if (report.isGapFill) {
                                semantic.scorePositiveContent
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    EditorialLedgerRow(
                        label = "Combos >= 82",
                        value = "${report.unlocked82PlusCount} of ${report.totalCleanOutfitsCount}",
                    )
                    criticVerdict?.projectedCostPerWear?.let { cpw ->
                        val wearsPerYearSuffix = criticVerdict.projectedWearsPerYear?.let { " · ~$it wears/yr" }.orEmpty()
                        EditorialLedgerRow(
                            label = "Cost / Wear",
                            value = String.format(Locale.US, "$%.2f / wear%s", cpw, wearsPerYearSuffix),
                            modifier = Modifier.testTag("scanner_cost_per_wear_row"),
                        )
                    }
                    val singlePointDependency = criticVerdict?.singlePointDependency
                    val careWarnings = criticVerdict?.careRiskWarnings.orEmpty()
                    val hasWeatherTail = report.laundryIncludedCount > 0 ||
                        singlePointDependency != null ||
                        careWarnings.isNotEmpty()
                    EditorialLedgerRow(
                        label = "Weather",
                        value = weatherText,
                        showBottomDivider = hasWeatherTail,
                    )
                    if (report.laundryIncludedCount > 0) {
                        val itemWord = if (report.laundryIncludedCount == 1) "item" else "items"
                        EditorialLedgerRow(
                            label = "Laundry",
                            value = "${report.laundryIncludedOutfitsCount} combos use ${report.laundryIncludedCount} $itemWord in laundry",
                            valueColor = semantic.laundryContent,
                            showBottomDivider = singlePointDependency != null || careWarnings.isNotEmpty(),
                        )
                    }
                    if (singlePointDependency != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenGarmentDetail(singlePointDependency.bottleneckGarment.id) }
                                .padding(vertical = 10.dp)
                                .testTag("scanner_single_point_dependency_row"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "SINGLE-POINT DEPENDENCY",
                                    style = FitFolioEditorialText.eyebrow,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = "${singlePointDependency.dependencySharePct.roundToInt()}% · ${singlePointDependency.dependentOutfitCount}/${singlePointDependency.totalUnlockedOutfitsCount}",
                                    style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Text(
                                text = singlePointDependency.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (careWarnings.isNotEmpty()) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                    if (careWarnings.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                                .testTag("scanner_care_risk_row"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "CARE TAG WARNING",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.laundryContent,
                            )
                            Text(
                                text = careWarnings.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                )
            }
        }

        // 2. Redundancy Check Band
        RedundancyCheckSection(
            draft = draft,
            report = report,
            modelsStatus = uiState.modelsStatus,
            onDownloadModelsOnWifi = onDownloadModelsOnWifi,
            onCancelDownloads = onCancelDownloads,
            onOpenGarmentDetail = onOpenGarmentDetail,
        )

        // 3. Save to Wishlist + Hang-Tag OCR Band
        SaveToWishlistSection(
            uiState = uiState,
            draft = draft,
            brandNoteInput = uiState.brandNoteInput,
            priceNoteInput = uiState.priceNoteInput,
            isSaving = uiState.isSavingToWishlist,
            isSaved = uiState.savedWishlistItemId != null,
            onUpdateBrandNote = onUpdateBrandNote,
            onUpdatePriceNote = onUpdatePriceNote,
            onSaveToWishlist = onSaveToWishlist,
            onOpenWishlist = onOpenWishlist,
            onScanHangTag = onScanHangTag,
            onPickHangTagFromGallery = onPickHangTagFromGallery,
            onToggleSpeechDictation = onToggleSpeechDictation,
            onApplySpeechToBrand = onApplySpeechToBrand,
            onClearSpeechTranscript = onClearSpeechTranscript,
        )

        // 4. Quick Tag Overrides Band
        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "TAG OVERRIDES",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Quick Tag Overrides",
                    style = MaterialTheme.typography.titleMedium,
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
                        text = "Secondary Color",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    EditorialOptionButton(
                        label = draft.selectedSecondaryColor?.displayName() ?: "None",
                        selected = draft.selectedSecondaryColor != null,
                        onClick = onOpenSecondaryPalette,
                        leadingContent = draft.selectedSecondaryColor?.let { color ->
                            { ColorDot(colorBucket = color, size = 14.dp) }
                        },
                    )
                }

                Text("Slot", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GarmentSlot.entries.forEach { slot ->
                        EditorialOptionButton(
                            label = slot.displayName(),
                            selected = draft.selectedSlot == slot,
                            onClick = { onSelectSlotFilter(slot) },
                        )
                    }
                }

                Text("Category Preset", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    slotPresets.forEach { preset ->
                        EditorialOptionButton(
                            label = preset.subCategory,
                            selected = preset.subCategory == draft.selectedPreset.subCategory,
                            onClick = { onSelectCategoryPreset(preset) },
                        )
                    }
                }

                OutlinedTextField(
                    value = draft.customSubCategory,
                    onValueChange = onUpdateCustomSubCategory,
                    label = { Text("Custom Subcategory") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Fit", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GarmentFit.entries.forEach { fit ->
                        EditorialOptionButton(
                            label = fit.displayName(),
                            selected = draft.selectedFit == fit,
                            onClick = { onUpdateFit(fit) },
                        )
                    }
                }

                Text("Pattern", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GarmentPattern.entries.forEach { pattern ->
                        EditorialOptionButton(
                            label = pattern.displayName(),
                            selected = draft.selectedPattern == pattern,
                            onClick = { onUpdatePattern(pattern) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleMoreAttributes() },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Fabric, warmth, formality & lanes",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "${draft.selectedFabric.displayName()} · ${draft.selectedWarmth.displayName()} · F${draft.selectedFormality}",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        painter = painterResource(
                            if (uiState.showMoreAttributes) {
                                CoreUiR.drawable.ic_fitfolio_chevron_up
                            } else {
                                CoreUiR.drawable.ic_fitfolio_chevron_down
                            },
                        ),
                        contentDescription = if (uiState.showMoreAttributes) "Collapse attributes" else "Expand attributes",
                        modifier = Modifier.size(20.dp),
                    )
                }

                AnimatedVisibility(visible = uiState.showMoreAttributes) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Fabric", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FabricClass.entries.forEach { fabric ->
                                EditorialOptionButton(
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
                                EditorialOptionButton(
                                    label = warmth.displayName(),
                                    selected = draft.selectedWarmth == warmth,
                                    onClick = { onUpdateWarmth(warmth) },
                                )
                            }
                        }

                        Text("Formality (1–5)", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..5).forEach { level ->
                                EditorialOptionButton(
                                    label = "$level",
                                    selected = draft.selectedFormality == level,
                                    onClick = { onUpdateFormality(level) },
                                )
                            }
                        }

                        Text("Occasion Lanes", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OccasionLane.entries.forEach { lane ->
                                EditorialOptionButton(
                                    label = lane.displayName,
                                    selected = lane in draft.selectedOccasions,
                                    onClick = { onToggleOccasion(lane) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Top Combo Previews
        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "OUTFIT PROOFS",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Text(
                        text = "Top Combo Previews",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = InstrumentSerifFontFamily,
                            fontWeight = FontWeight.Normal,
                        ),
                    )
                }
                val proofCombos = if (report.topComboPreviews.isNotEmpty()) {
                    report.topComboPreviews
                } else {
                    criticVerdict?.proofOutfits.orEmpty()
                }
                Text(
                    text = "${proofCombos.size} shown",
                    style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val renderedProofCombos = if (report.topComboPreviews.isNotEmpty()) {
            report.topComboPreviews
        } else {
            criticVerdict?.proofOutfits.orEmpty()
        }
        if (renderedProofCombos.isEmpty()) {
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Text(
                    text = report.emptyReason ?: "No clean outfit combinations matched this lane and weather.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            renderedProofCombos.forEachIndexed { comboIndex, outfit ->
                val sharedIdsForCombo = remember(outfit, firstComboIndexByGarmentId, comboIndex) {
                    listOfNotNull(
                        outfit.onePiece,
                        outfit.top,
                        outfit.layer,
                        outfit.bottom,
                        outfit.footwear,
                        outfit.accessory,
                    )
                        .map { it.id }
                        .filter { firstComboIndexByGarmentId[it] == comboIndex }
                        .toSet()
                }
                ScannerComboPreviewCard(
                    outfit = outfit,
                    candidateId = report.candidate.id,
                    candidatePreviewBytes = draft.previewCutoutWebpBytes,
                    candidateWishlistItem = null,
                    wishlistDir = null,
                    laundryGarmentIds = report.laundryGarmentIds,
                    onOpenGarmentDetail = onOpenGarmentDetail,
                    sharedGarmentIds = sharedIdsForCombo,
                )
            }
        }

        Spacer(modifier = Modifier.height(124.dp))
    }
}

@Composable
internal fun EditorialOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else semantic.cutoutStage,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else semantic.cutoutBorder,
        ),
        shadowElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .semantics { this.selected = selected }
            .pressableScale(pressedScale = 0.96f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingContent != null) {
                leadingContent()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SaveToWishlistSection(
    uiState: StoreScannerUiState,
    draft: CandidateScanDraft,
    brandNoteInput: String,
    priceNoteInput: String,
    isSaving: Boolean,
    isSaved: Boolean,
    onUpdateBrandNote: (String) -> Unit,
    onUpdatePriceNote: (String) -> Unit,
    onSaveToWishlist: () -> Unit,
    onOpenWishlist: () -> Unit,
    onScanHangTag: () -> Unit,
    onPickHangTagFromGallery: () -> Unit,
    onToggleSpeechDictation: () -> Unit,
    onApplySpeechToBrand: (String) -> Unit,
    onClearSpeechTranscript: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val focusManager = LocalFocusManager.current
    val hangTag: CareTagInfo? = uiState.scannedHangTag
    val fiberSummary = hangTag?.fibers
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(" · ") { "${it.percentage}% ${it.material}" }

    EditorialSection(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        containerColor = semantic.studioCard,
        showTopDivider = false,
        showBottomDivider = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "HANG TAG & WISHLIST",
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
            )
            Text(
                text = "Scan the price/care hang tag to auto-fill brand, price, fabric & rain risk, or keep in your private Wishlist.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onScanHangTag,
                    enabled = !uiState.isScanningHangTag,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 42.dp)
                        .testTag("scanner_scan_hang_tag_button"),
                ) {
                    if (uiState.isScanningHangTag) {
                        AtelierLoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reading Tag...", style = FitFolioEditorialText.tabularSpec)
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Hang Tag", style = MaterialTheme.typography.labelLarge)
                    }
                }
                OutlinedButton(
                    onClick = onPickHangTagFromGallery,
                    enabled = !uiState.isScanningHangTag,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .defaultMinSize(minHeight = 42.dp)
                        .testTag("scanner_pick_hang_tag_button"),
                ) {
                    Text("Pick Tag", maxLines = 1)
                }
            }
            if (hangTag != null) {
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
                            modifier = Modifier.testTag("scanner_hang_tag_fibers_row"),
                        )
                    }
                    EditorialLedgerRow(
                        label = "Fabric",
                        value = draft.selectedFabric.displayName(),
                        showBottomDivider = draft.rainSensitive,
                    )
                    if (draft.rainSensitive) {
                        EditorialLedgerRow(
                            label = "Weather Care",
                            value = "Rain-sensitive material",
                            valueColor = semantic.laundryContent,
                            showBottomDivider = false,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = brandNoteInput,
                    onValueChange = onUpdateBrandNote,
                    label = { Text("Brand (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scanner_brand_note_input"),
                )
                OutlinedTextField(
                    value = priceNoteInput,
                    onValueChange = onUpdatePriceNote,
                    label = { Text("Price (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .weight(0.75f)
                        .testTag("scanner_price_note_input"),
                )
            }
            AtelierSpeechInputBar(
                status = uiState.speechStatus,
                isAvailable = uiState.speechAvailable,
                onToggleListening = onToggleSpeechDictation,
                placeholder = "Dictate brand or store note...",
                applyLabel = "Use as Brand",
                onApplyTranscript = onApplySpeechToBrand,
                onClearTranscript = onClearSpeechTranscript,
            )
            if (isSaved) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onOpenWishlist,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("scanner_saved_view_wishlist_button"),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Saved · View Wishlist")
                    }
                }
            } else {
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onSaveToWishlist()
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.5.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .testTag("scanner_save_to_wishlist_button")
                        .pressableScale(enabled = !isSaving),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_plus),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Save to Wishlist")
                }
            }
        }
    }
}

@Composable
private fun RedundancyCheckSection(
    draft: CandidateScanDraft,
    report: StoreScanSimulationReport,
    modelsStatus: MlModelsStatus,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val colorLabel = draft.selectedPrimaryColor.displayName().lowercase()
    val slotPlural = slotPluralLabel(draft.selectedSlot)
    val slotSingular = draft.selectedSlot.displayName().lowercase()

    when {
        !report.hasCandidateEmbedding -> {
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.cutoutStage,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_info),
                            contentDescription = null,
                            tint = semantic.bronzeAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Redundancy Check Offline",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "Download vision model for cosine similarity check",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!modelsStatus.visionReady) {
                        when (modelsStatus.downloadState) {
                            ModelDownloadState.QUEUED_WIFI,
                            ModelDownloadState.DOWNLOADING -> {
                                LinearProgressIndicator(
                                    progress = { modelsStatus.progressFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.dp),
                                    strokeCap = StrokeCap.Butt,
                                )
                                TextButton(
                                    onClick = onCancelDownloads,
                                    shape = RoundedCornerShape(4.dp),
                                ) {
                                    Text("Cancel Download")
                                }
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = onDownloadModelsOnWifi,
                                    shape = RoundedCornerShape(4.dp),
                                ) {
                                    Text("Download AI Models")
                                }
                            }
                        }
                    }
                }
            }
        }

        report.isStrongSkipWarning -> {
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_warning),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Skip unless replacing",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Text(
                        text = "You already own ${report.redundantMatches.size} similar $colorLabel $slotPlural (> 90% cosine similarity).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    report.redundantMatches.forEach { match ->
                        RedundantMatchRow(
                            match = match,
                            onClick = { onOpenGarmentDetail(match.garment.id) },
                        )
                    }
                }
            }
        }

        report.redundantMatches.size == 1 -> {
            val match = report.redundantMatches.single()
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.laundryContainer,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_warning),
                            contentDescription = null,
                            tint = semantic.laundryContent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "1 similar item already in closet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = semantic.laundryContent,
                        )
                    }
                    Text(
                        text = "Overlaps with an owned $colorLabel $slotSingular (> 90% similarity):",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.laundryContent,
                    )
                    RedundantMatchRow(
                        match = match,
                        onClick = { onOpenGarmentDetail(match.garment.id) },
                    )
                }
            }
        }

        report.nearDuplicates.isNotEmpty() -> {
            val noun = if (report.nearDuplicates.size == 1) "near-duplicate" else "near-duplicates"
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.laundryContainer,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier.testTag("scanner_near_duplicates_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${report.nearDuplicates.size} $noun in closet (> 85%)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = semantic.laundryContent,
                    )
                    report.nearDuplicates.forEachIndexed { idx, match ->
                        NearDuplicateMatchRow(
                            match = match,
                            showBottomDivider = idx < report.nearDuplicates.lastIndex,
                            onClick = { onOpenGarmentDetail(match.garment.id) },
                        )
                    }
                }
            }
        }

        else -> {
            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                containerColor = semantic.scorePositiveContainer,
                showTopDivider = false,
                showBottomDivider = true,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                        contentDescription = null,
                        tint = semantic.scorePositiveContent,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Unique addition",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = semantic.scorePositiveContent,
                        )
                        Text(
                            text = "No owned $colorLabel $slotSingular exceeds 85% cosine similarity.",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.scorePositiveContent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NearDuplicateMatchRow(
    match: NearDuplicateMatch,
    showBottomDivider: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("scanner_near_duplicate_row_${match.garment.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CutoutImage(
                imageCutoutPath = match.garment.imageCutoutPath,
                contentDescription = match.garment.name,
                slotFallback = match.garment.slot,
                cornerRadius = 4.dp,
                castShadow = false,
                autoTrim = true,
                sharedKey = atelierGarmentSharedKey(match.garment.id, "garment_hero"),
                modifier = Modifier.size(44.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = match.garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${match.garment.subCategory} · ${match.totalWears} wears",
                    style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${(match.cosineSimilarity * 100f).roundToInt()}% match",
                style = FitFolioEditorialText.tabularSpec.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (showBottomDivider) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun RedundantMatchRow(
    match: RedundantClosetMatch,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        color = FitFolioThemeTokens.semantic.studioCard,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .pressableScale(pressedScale = 0.98f),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CutoutImage(
                imageCutoutPath = match.garment.imageCutoutPath,
                contentDescription = match.garment.name,
                slotFallback = match.garment.slot,
                cornerRadius = 4.dp,
                castShadow = false,
                autoTrim = true,
                sharedKey = atelierGarmentSharedKey(match.garment.id, "garment_hero"),
                modifier = Modifier.size(48.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = match.garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${match.garment.subCategory} · ${match.garment.totalWears} wears",
                    style = FitFolioEditorialText.tabularSpec.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${(match.cosineSimilarity * 100f).roundToInt()}% match",
                style = FitFolioEditorialText.tabularSpec.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
internal fun ScannerComboPreviewCard(
    outfit: OutfitCandidate,
    candidateId: String,
    candidatePreviewBytes: ByteArray?,
    candidateWishlistItem: StoreWishlistItem?,
    wishlistDir: File?,
    laundryGarmentIds: Set<String>,
    onOpenGarmentDetail: (String) -> Unit,
    sharedGarmentIds: Set<String>? = null,
    inline: Boolean = false,
) {
    val semantic = FitFolioThemeTokens.semantic
    val pieces = remember(outfit) {
        buildList {
            outfit.onePiece?.let { add(it) }
            outfit.top?.let { add(it) }
            outfit.layer?.let { add(it) }
            outfit.bottom?.let { add(it) }
            add(outfit.footwear)
            outfit.accessory?.let { add(it) }
        }
    }
    val usesLaundry = remember(pieces, laundryGarmentIds) {
        pieces.any { it.id in laundryGarmentIds }
    }
    val isHighScore = outfit.score >= StoreScannerSimulator.HIGH_SCORE_THRESHOLD

    val comboBody: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    EditorialRollingCounter(
                        value = outfit.score.roundToInt(),
                        suffix = " Match",
                        style = FitFolioEditorialText.tabularSpec.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isHighScore) {
                            semantic.scorePositiveContent
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    if (usesLaundry) {
                        Text(
                            text = " · ",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Includes Laundry",
                            style = FitFolioEditorialText.tabularSpec,
                            color = semantic.laundryContent,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "${pieces.size} pieces",
                    style = FitFolioEditorialText.tabularSpec,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pieces.forEach { garment ->
                    val isCandidate = garment.id == candidateId
                    val isLaundry = !isCandidate && garment.id in laundryGarmentIds
                    val sharedKey = if (!isCandidate && (sharedGarmentIds == null || garment.id in sharedGarmentIds)) {
                        atelierGarmentSharedKey(garment.id, "garment_hero")
                    } else {
                        null
                    }
                    ScannerPieceTile(
                        garment = garment,
                        isCandidate = isCandidate,
                        isLaundry = isLaundry,
                        candidatePreviewBytes = if (isCandidate) candidatePreviewBytes else null,
                        candidateWishlistItem = if (isCandidate) candidateWishlistItem else null,
                        wishlistDir = wishlistDir,
                        sharedKey = sharedKey,
                        onClick = if (isCandidate) null else ({ onOpenGarmentDetail(garment.id) }),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (inline) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = semantic.cutoutStage,
            border = BorderStroke(1.dp, semantic.cutoutBorder.copy(alpha = 0.7f)),
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(12.dp)) {
                comboBody()
            }
        }
    } else {
        EditorialSection(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            containerColor = semantic.studioCard,
            showTopDivider = false,
            showBottomDivider = true,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            comboBody()
        }
    }
}

@Composable
private fun ScannerPieceTile(
    garment: Garment,
    isCandidate: Boolean,
    isLaundry: Boolean,
    candidatePreviewBytes: ByteArray?,
    candidateWishlistItem: StoreWishlistItem?,
    wishlistDir: File?,
    sharedKey: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val content: @Composable () -> Unit = {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.Start,
            modifier = Modifier.padding(2.dp),
        ) {
            when {
                isCandidate && candidateWishlistItem != null && wishlistDir != null -> {
                    WishlistCutoutPreview(
                        item = candidateWishlistItem,
                        wishlistDir = wishlistDir,
                        cornerRadius = 12.dp,
                        castShadow = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                    )
                }
                isCandidate -> {
                    InMemoryCutoutPreview(
                        webpBytes = candidatePreviewBytes,
                        contentDescription = garment.name,
                        slotFallback = garment.slot,
                        cornerRadius = 12.dp,
                        castShadow = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                    )
                }
                else -> {
                    CutoutImage(
                        imageCutoutPath = garment.imageCutoutPath,
                        contentDescription = garment.name,
                        slotFallback = garment.slot,
                        cornerRadius = 12.dp,
                        castShadow = true,
                        autoTrim = true,
                        sharedKey = sharedKey,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                    )
                }
            }
            Text(
                text = when {
                    isCandidate -> "New · ${garment.slot.displayName()}"
                    isLaundry -> "Laundry"
                    else -> garment.slot.displayName()
                },
                style = FitFolioEditorialText.tabularSpec,
                color = if (isCandidate) {
                    FitFolioThemeTokens.semantic.bronzeAccent
                } else if (isLaundry) {
                    FitFolioThemeTokens.semantic.laundryContent
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = garment.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.pressableScale(pressedScale = 0.97f),
            color = Color.Transparent,
            shape = RoundedCornerShape(14.dp),
            shadowElevation = 0.dp,
        ) {
            content()
        }
    } else {
        Column(modifier = modifier) {
            content()
        }
    }
}

/**
 * Purely in-memory cutout preview decoded directly from [webpBytes] via [BitmapFactory.decodeByteArray].
 * Never writes or caches bytes to disk.
 */
@Composable
private fun InMemoryCutoutPreview(
    webpBytes: ByteArray?,
    contentDescription: String?,
    slotFallback: GarmentSlot,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    castShadow: Boolean = false,
) {
    val imageBitmap = remember(webpBytes) {
        if (webpBytes == null || webpBytes.isEmpty()) {
            null
        } else {
            runCatching {
                BitmapFactory.decodeByteArray(webpBytes, 0, webpBytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    CutoutPreviewFrame(
        imageBitmap = imageBitmap,
        contentDescription = contentDescription,
        slotFallback = slotFallback,
        modifier = modifier,
        cornerRadius = cornerRadius,
        castShadow = castShadow,
    )
}

@Composable
internal fun CutoutPreviewFrame(
    imageBitmap: ImageBitmap?,
    contentDescription: String?,
    slotFallback: GarmentSlot,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    sharedKey: String? = null,
    castShadow: Boolean = false,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val semantic = FitFolioThemeTokens.semantic

    val sharedModifier = if (!sharedKey.isNullOrBlank()) {
        modifier.atelierSharedGarment(sharedKey = sharedKey)
    } else {
        modifier
    }

    Box(
        modifier = sharedModifier
            .clip(shape)
            .background(semantic.cutoutStage)
            .border(1.dp, semantic.cutoutBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (imageBitmap != null) {
            if (castShadow) {
                val shadowAlpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                    0.34f
                } else {
                    0.16f
                }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(Color(0xFF1B1815), BlendMode.SrcIn),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                        .graphicsLayer {
                            translationX = 5f
                            translationY = 10f
                            scaleX = 1.015f
                            scaleY = 1.015f
                            alpha = shadowAlpha
                        },
                )
            }
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
            )
        } else {
            val fallbackIcon = when (slotFallback) {
                GarmentSlot.LAYER -> CoreUiR.drawable.ic_fitfolio_layers
                GarmentSlot.TOP,
                GarmentSlot.BOTTOM,
                GarmentSlot.FOOTWEAR,
                GarmentSlot.ONE_PIECE,
                GarmentSlot.ACCESSORY -> CoreUiR.drawable.ic_fitfolio_garment
            }
            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = contentDescription,
                tint = semantic.bronzeAccent.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
