package com.fitfolio.feature.scanner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierCameraPreview
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.Top3ColorOverrideBar
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.openAppSettings
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.AtelierSlidingSegmentedPill
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.atelierSharedGarment
import com.fitfolio.core.ui.theme.perspectiveTiltCard
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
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
            (uiState.stage == StoreScannerStage.REPORT && !uiState.isCapturingPhoto),
    ) {
        if (uiState.activeTab == StoreScannerTab.WISHLIST) {
            viewModel.selectTab(StoreScannerTab.SCAN)
        } else {
            viewModel.resetScan()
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
                    "${uiState.wishlistItems.size} saved • Live ${uiState.closetSize}-item closet check"
                StoreScannerTab.SCAN -> when (uiState.stage) {
                    StoreScannerStage.CAPTURE -> "${uiState.closetSize} closet items • Zero saved cutouts"
                    StoreScannerStage.ANALYZING -> "Running ephemeral scan..."
                    StoreScannerStage.REPORT -> "${uiState.selectedLane.displayName} • Whole closet simulation"
                }
            }
            AtelierTopHeader(
                eyebrow = "PURCHASE SIMULATOR",
                title = "Should I Buy This?",
                subtitle = subtitle,
                actions = {
                    when (uiState.activeTab) {
                        StoreScannerTab.WISHLIST -> {
                            Surface(
                                onClick = { onSelectTab(StoreScannerTab.SCAN) },
                                shape = CircleShape,
                                color = semantic.studioCard,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 38.dp)
                                    .pressableScale(pressedScale = 0.95f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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

                        StoreScannerTab.SCAN -> when (uiState.stage) {
                            StoreScannerStage.CAPTURE -> {
                                Surface(
                                    onClick = onPickFromGallery,
                                    shape = CircleShape,
                                    color = semantic.studioCard,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 38.dp)
                                        .pressableScale(pressedScale = 0.95f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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

                            StoreScannerStage.REPORT -> {
                                Surface(
                                    onClick = onResetScan,
                                    shape = CircleShape,
                                    color = semantic.bronzeSoft,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 38.dp)
                                        .pressableScale(pressedScale = 0.95f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Scan Another",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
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

                    StoreScannerTab.SCAN -> when (uiState.stage) {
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
                                    modifier = Modifier.fillMaxSize(),
                                )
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
    val semantic = FitFolioThemeTokens.semantic
    val selectedIndex = if (activeTab == StoreScannerTab.SCAN) 0 else 1
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        AtelierSlidingSegmentedPill(
            options = listOf("Scanner", "Wishlist"),
            selectedIndex = selectedIndex,
            onSelectIndex = { index ->
                when (index) {
                    0 -> onSelectTab(StoreScannerTab.SCAN)
                    1 -> if (wishlistEnabled) onSelectTab(StoreScannerTab.WISHLIST)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("scanner_tab_bar"),
            optionTestTag = { index ->
                if (index == 1) "scanner_tab_wishlist" else "scanner_tab_scan"
            },
            darkPill = true,
        )

        if (wishlistCount > 0) {
            val wishlistSelected = activeTab == StoreScannerTab.WISHLIST
            Surface(
                shape = CircleShape,
                color = if (wishlistSelected) semantic.bronzeAccent else semantic.bronzeSoft,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (wishlistSelected) {
                        semantic.onBronzeAccent.copy(alpha = 0.25f)
                    } else {
                        semantic.bronzeAccent.copy(alpha = 0.35f)
                    },
                ),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp),
            ) {
                EditorialRollingCounter(
                    value = wishlistCount,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (wishlistSelected) {
                        semantic.onBronzeAccent
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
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
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!modelsStatus.visionReady) {
            VisionModelDownloadCard(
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
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                ScannerCameraPermissionState.DENIED_CAN_RETRY,
                ScannerCameraPermissionState.PERMANENTLY_DENIED -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CameraPermissionDeniedCard(
                            isPermanentlyDenied = cameraPermission == ScannerCameraPermissionState.PERMANENTLY_DENIED,
                            onRequestPermissionAgain = onRequestCameraPermission,
                            onPickFromGallery = onPickFromGallery,
                            onOpenAppSettings = onOpenAppSettings,
                        )
                    }
                }

                ScannerCameraPermissionState.NOT_REQUESTED -> {
                    AtelierStudioCard(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(28.dp),
                        containerColor = semantic.studioCard,
                        contentPadding = PaddingValues(24.dp),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = semantic.cutoutStage,
                                border = BorderStroke(1.dp, semantic.cutoutBorder),
                                modifier = Modifier.size(64.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_garment),
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                            Text(
                                text = "Scan a store rack item",
                                style = MaterialTheme.typography.headlineMedium,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "See how many outfits >= 82 this piece unlocks across your whole closet (including laundry) and check for > 0.90 duplicates before buying.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = onPickFromGallery,
                                shape = CircleShape,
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
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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

@Composable
private fun VisionModelDownloadCard(
    modelsStatus: MlModelsStatus,
    onDownloadModelsOnWifi: () -> Unit,
    onCancelDownloads: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    AtelierStudioCard(
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = onCancelDownloads) {
                        Text("Cancel Download")
                    }
                }

                else -> {
                    FilledTonalButton(
                        onClick = onDownloadModelsOnWifi,
                        shape = CircleShape,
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
                .clip(RoundedCornerShape(28.dp))
                .background(semantic.cutoutStage)
                .border(1.dp, semantic.cutoutBorder, RoundedCornerShape(28.dp)),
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
                            width = 1.5.dp,
                            color = semantic.studioCard.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(20.dp),
                        ),
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp),
                    shape = CircleShape,
                    color = semantic.studioCard.copy(alpha = 0.9f),
                ) {
                    Text(
                        text = "Frame rack garment clearly",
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
                    Button(onClick = onPickFromGallery, shape = CircleShape) {
                        Text("Import via Photo Picker")
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                            contentDescription = "Scan garment photo",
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

private val SCAN_ANALYZING_CAPTIONS = listOf(
    "Isolating garment silhouette...",
    "Snapping CIELAB color tones...",
    "Checking > 0.90 closet duplicates...",
)

@Composable
private fun AnalyzingStage(modifier: Modifier = Modifier) {
    val semantic = FitFolioThemeTokens.semantic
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
    val bronzeSeam = semantic.bronzeAccent.copy(alpha = 0.42f)

    Column(
        modifier = modifier.padding(28.dp),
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
                cornerRadius = 24.dp,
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

                // Subtle studio vertical alignment seam
                drawLine(
                    color = bronzeSeam,
                    start = Offset(w * 0.50f, h * 0.24f),
                    end = Offset(w * 0.50f, h * 0.86f),
                    strokeWidth = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            AtelierScanVeil(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("scanner_analyzing_scan_veil"),
                cornerRadius = 24.dp,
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
                    style = MaterialTheme.typography.labelMedium,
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
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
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

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Ephemeral studio preview card
        AtelierStudioCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = semantic.studioCard,
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.perspectiveTiltCard(maxTiltDeg = 2.5f),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InMemoryCutoutPreview(
                    webpBytes = draft.previewCutoutWebpBytes,
                    contentDescription = report.candidate.name,
                    slotFallback = draft.selectedSlot,
                    cornerRadius = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(198.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = report.candidate.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val confPct = (draft.subcategoryConfidence * 100f).toInt().coerceIn(0, 99)
                    Text(
                        text = when {
                            draft.autoTagged && draft.subcategoryConfidence > 0f ->
                                "Auto-tagged via FashionSigLIP ($confPct%) • Ephemeral (not saved)"
                            draft.autoTagged ->
                                "Auto-tagged via FashionSigLIP • Ephemeral (not saved)"
                            else ->
                                "Ephemeral preview • Not saved to closet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 2. Editorial Verdict Hero Card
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
        AtelierStudioCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = semantic.studioCard,
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "WARDROBE IMPACT VERDICT",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                EditorialRollingCounter(
                    value = report.unlocked82PlusCount,
                    prefix = "Unlocks ",
                    suffix = " outfits >= 82",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("scanner_unlocked_counter"),
                )
                val latencyText = String.format(Locale.US, "%.1f ms", report.elapsedMs)
                Text(
                    text = "${report.totalCleanOutfitsCount} total clean outfits across your whole closet ($latencyText)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = semantic.bronzeSoft,
                    ) {
                        EditorialRollingCounter(
                            value = report.versatilityPct,
                            suffix = "% versatility",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("scanner_versatility_counter"),
                        )
                    }
                    if (report.gapFillSummary.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = if (report.isGapFill) {
                                semantic.scorePositiveContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ) {
                            Text(
                                text = report.gapFillSummary,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (report.isGapFill) {
                                    semantic.scorePositiveContent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "VERSATILITY GAUGE",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        Text(
                            text = "${report.unlocked82PlusCount} of ${report.totalCleanOutfitsCount} combos >= 82",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .testTag("scanner_versatility_gauge")
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(animatedVersatility, 0f..1f)
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedVersatility)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            semantic.bronzeAccent,
                                            semantic.scorePositiveContent,
                                        ),
                                    ),
                                ),
                        )
                    }
                }

                if (report.laundryIncludedCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = semantic.laundryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Includes ${report.laundryIncludedOutfitsCount} combos using ${report.laundryIncludedCount} owned item${if (report.laundryIncludedCount == 1) "" else "s"} currently in laundry",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.laundryContent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                val weatherText = buildString {
                    append("Weather context: ${uiState.weather.tempC.roundToInt()}°C • ")
                    if (uiState.weather.precipProb > 50.0) {
                        append("Rain ${uiState.weather.precipProb.roundToInt()}%")
                    } else {
                        append("Dry")
                    }
                }
                Text(
                    text = weatherText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                )
            }
        }

        // 3. Redundancy Check Card
        RedundancyCheckCard(
            draft = draft,
            report = report,
            modelsStatus = uiState.modelsStatus,
            onDownloadModelsOnWifi = onDownloadModelsOnWifi,
            onCancelDownloads = onCancelDownloads,
            onOpenGarmentDetail = onOpenGarmentDetail,
        )

        // 4. Save to Wishlist Card
        SaveToWishlistCard(
            brandNoteInput = uiState.brandNoteInput,
            priceNoteInput = uiState.priceNoteInput,
            isSaving = uiState.isSavingToWishlist,
            isSaved = uiState.savedWishlistItemId != null,
            onUpdateBrandNote = onUpdateBrandNote,
            onUpdatePriceNote = onUpdatePriceNote,
            onSaveToWishlist = onSaveToWishlist,
            onOpenWishlist = onOpenWishlist,
        )

        // 5. Quick Tag Overrides
        AtelierStudioCard(
            shape = RoundedCornerShape(22.dp),
            containerColor = semantic.studioCard,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    AtelierPillChip(
                        label = draft.selectedSecondaryColor?.displayName() ?: "None",
                        selected = draft.selectedSecondaryColor != null,
                        onClick = onOpenSecondaryPalette,
                        leadingIcon = draft.selectedSecondaryColor?.let { color ->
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
                        AtelierPillChip(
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
                        AtelierPillChip(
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
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Fit", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GarmentFit.entries.forEach { fit ->
                        AtelierPillChip(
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
                        AtelierPillChip(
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
                            text = "${draft.selectedFabric.displayName()} • ${draft.selectedWarmth.displayName()} • F${draft.selectedFormality}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (uiState.showMoreAttributes) {
                            Icons.Rounded.KeyboardArrowUp
                        } else {
                            Icons.Rounded.KeyboardArrowDown
                        },
                        contentDescription = if (uiState.showMoreAttributes) "Collapse attributes" else "Expand attributes",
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
                                AtelierPillChip(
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
                                AtelierPillChip(
                                    label = warmth.displayName(),
                                    selected = draft.selectedWarmth == warmth,
                                    onClick = { onUpdateWarmth(warmth) },
                                )
                            }
                        }

                        Text("Formality (1–5)", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..5).forEach { level ->
                                AtelierPillChip(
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
                                AtelierPillChip(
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

        // 6. Top Combo Previews
        Text(
            text = "Top Combo Previews",
            style = MaterialTheme.typography.headlineMedium,
        )

        if (report.topComboPreviews.isEmpty()) {
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Text(
                    text = report.emptyReason ?: "No clean outfit combinations matched this lane and weather.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            report.topComboPreviews.forEachIndexed { comboIndex, outfit ->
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

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SaveToWishlistCard(
    brandNoteInput: String,
    priceNoteInput: String,
    isSaving: Boolean,
    isSaved: Boolean,
    onUpdateBrandNote: (String) -> Unit,
    onUpdatePriceNote: (String) -> Unit,
    onSaveToWishlist: () -> Unit,
    onOpenWishlist: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val focusManager = LocalFocusManager.current
    AtelierStudioCard(
        shape = RoundedCornerShape(22.dp),
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "SAVE FOR COMPARISON",
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
            )
            Text(
                text = "Keep in private Wishlist to compare against other store finds without adding to your closet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = brandNoteInput,
                    onValueChange = onUpdateBrandNote,
                    label = { Text("Brand (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scanner_brand_note_input"),
                )
                OutlinedTextField(
                    value = priceNoteInput,
                    onValueChange = onUpdatePriceNote,
                    label = { Text("Price (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(0.75f)
                        .testTag("scanner_price_note_input"),
                )
            }
            if (isSaved) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onOpenWishlist,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("scanner_saved_view_wishlist_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Saved • View Wishlist")
                    }
                }
            } else {
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onSaveToWishlist()
                    },
                    enabled = !isSaving,
                    shape = CircleShape,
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
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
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
private fun RedundancyCheckCard(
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
            AtelierStudioCard(containerColor = semantic.studioCard) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = semantic.bronzeAccent,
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
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TextButton(onClick = onCancelDownloads) {
                                    Text("Cancel Download")
                                }
                            }

                            else -> {
                                FilledTonalButton(
                                    onClick = onDownloadModelsOnWifi,
                                    shape = CircleShape,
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
            AtelierStudioCard(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.25f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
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
            AtelierStudioCard(
                containerColor = semantic.laundryContainer,
                borderColor = semantic.laundryContent.copy(alpha = 0.2f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = semantic.laundryContent,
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

        else -> {
            AtelierStudioCard(
                containerColor = semantic.scorePositiveContainer,
                borderColor = semantic.scorePositiveContent.copy(alpha = 0.2f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = semantic.scorePositiveContent,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Unique addition",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = semantic.scorePositiveContent,
                        )
                        Text(
                            text = "No owned $colorLabel $slotSingular exceeds 90% cosine similarity.",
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
private fun RedundantMatchRow(
    match: RedundantClosetMatch,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = FitFolioThemeTokens.semantic.studioCard.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .perspectiveTiltCard(maxTiltDeg = 2.5f),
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
                cornerRadius = 10.dp,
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
                    text = match.garment.subCategory,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    text = "${(match.cosineSimilarity * 100f).roundToInt()}% match",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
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

    AtelierStudioCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isHighScore) {
                            semantic.scorePositiveContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    ) {
                        EditorialRollingCounter(
                            value = outfit.score.roundToInt(),
                            suffix = " Match",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isHighScore) {
                                semantic.scorePositiveContent
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    if (usesLaundry) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.laundryContainer,
                        ) {
                            Text(
                                text = "Includes Laundry",
                                style = MaterialTheme.typography.labelSmall,
                                color = semantic.laundryContent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "${pieces.size} pieces",
                    style = MaterialTheme.typography.labelSmall,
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
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(4.dp),
        ) {
            when {
                isCandidate && candidateWishlistItem != null && wishlistDir != null -> {
                    WishlistCutoutPreview(
                        item = candidateWishlistItem,
                        wishlistDir = wishlistDir,
                        cornerRadius = 12.dp,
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
                        sharedKey = sharedKey,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                    )
                }
            }
            Text(
                text = when {
                    isCandidate -> "New • ${garment.slot.displayName()}"
                    isLaundry -> "Laundry"
                    else -> garment.slot.displayName()
                },
                style = MaterialTheme.typography.labelSmall,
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
            modifier = modifier.perspectiveTiltCard(maxTiltDeg = 2.5f, pressedScale = 0.97f),
            color = FitFolioThemeTokens.semantic.studioCard,
            shape = RoundedCornerShape(14.dp),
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
    cornerRadius: Dp = 18.dp,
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
    )
}

@Composable
internal fun CutoutPreviewFrame(
    imageBitmap: ImageBitmap?,
    contentDescription: String?,
    slotFallback: GarmentSlot,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    sharedKey: String? = null,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val semantic = FitFolioThemeTokens.semantic
    val studioGradient = remember(semantic.studioCard, semantic.cutoutStage) {
        Brush.verticalGradient(
            colors = listOf(
                semantic.studioCard.copy(alpha = 0.72f),
                semantic.cutoutStage,
            ),
        )
    }

    val sharedModifier = if (!sharedKey.isNullOrBlank()) {
        modifier.atelierSharedGarment(sharedKey = sharedKey)
    } else {
        modifier
    }

    Box(
        modifier = sharedModifier
            .clip(shape)
            .background(studioGradient)
            .border(1.dp, semantic.cutoutBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (imageBitmap != null) {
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
