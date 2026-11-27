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
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefault
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.Top3ColorOverrideBar
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.openAppSettings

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
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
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
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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
) {
    var activePaletteTarget by remember { mutableStateOf<PaletteTarget?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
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
                    Text(title)
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        enabled = !uiState.isCapturingPhoto && uiState.stage != AddGarmentStage.PROCESSING,
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_back),
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (uiState.stage == AddGarmentStage.CAPTURE_OR_PICK) {
                        TextButton(onClick = onPickFromGallery) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Photo Picker")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (uiState.stage == AddGarmentStage.REVIEW && uiState.currentDraft != null) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDiscardDraft,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Discard")
                        }
                        val hasNext = uiState.currentReviewIndex + 1 < uiState.reviewQueue.size
                        Button(
                            onClick = onSaveDraft,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1.6f),
                        ) {
                            if (uiState.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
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
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.errorMessage != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss message",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            when (uiState.stage) {
                AddGarmentStage.CAPTURE_OR_PICK -> {
                    CaptureOrPickStage(
                        cameraPermission = uiState.cameraPermission,
                        isCapturingPhoto = uiState.isCapturingPhoto,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onOpenAppSettings = onOpenAppSettings,
                        onPickFromGallery = onPickFromGallery,
                        onCapturePhoto = onCapturePhoto,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                AddGarmentStage.PROCESSING -> {
                    ProcessingStage(
                        count = uiState.processingCount,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                AddGarmentStage.REVIEW -> {
                    val draft = uiState.currentDraft
                    if (draft != null) {
                        ReviewGarmentStage(
                            draft = draft,
                            showMoreAttributes = uiState.showMoreAttributes,
                            onSelectPrimaryColor = onSelectPrimaryColor,
                            onOpenPrimaryPalette = { activePaletteTarget = PaletteTarget.PRIMARY },
                            onOpenSecondaryPalette = { activePaletteTarget = PaletteTarget.SECONDARY },
                            onSelectSlotFilter = onSelectSlotFilter,
                            onSelectCategoryPreset = onSelectCategoryPreset,
                            onUpdateName = onUpdateName,
                            onUpdateStockCount = onUpdateStockCount,
                            onUpdateFit = onUpdateFit,
                            onUpdatePattern = onUpdatePattern,
                            onUpdateWarmth = onUpdateWarmth,
                            onUpdateFormality = onUpdateFormality,
                            onToggleOccasion = onToggleOccasion,
                            onToggleVersatileBridge = onToggleVersatileBridge,
                            onToggleRainSensitive = onToggleRainSensitive,
                            onToggleMoreAttributes = onToggleMoreAttributes,
                            modifier = Modifier.fillMaxSize(),
                        )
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
private fun CaptureOrPickStage(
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
                isCapturingPhoto = isCapturingPhoto,
                onCapturePhoto = onCapturePhoto,
                onPickFromGallery = onPickFromGallery,
                modifier = modifier,
            )
        }

        CameraPermissionState.DENIED_CAN_RETRY,
        CameraPermissionState.PERMANENTLY_DENIED -> {
            Column(
                modifier = modifier.padding(20.dp),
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
                modifier = modifier.padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Snap as you wear or fold",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Allow Camera for live flat-lay capture, or import directly using the Android Photo Picker.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onPickFromGallery,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_photo_library),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Import via Photo Picker")
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRequestCameraPermission,
                    modifier = Modifier.fillMaxWidth(),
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

@Composable
private fun LiveCameraCaptureView(
    isCapturingPhoto: Boolean,
    onCapturePhoto: (ImageCapture) -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBindFailed by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, previewView) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null
        val executor = ContextCompat.getMainExecutor(context)

        cameraProviderFuture.addListener(
            {
                runCatching {
                    val provider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().apply {
                        surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture,
                    )
                    boundProvider = provider
                    imageCapture = capture
                    cameraBindFailed = false
                }.onFailure {
                    cameraBindFailed = true
                }
            },
            executor,
        )

        onDispose {
            boundProvider?.unbindAll()
        }
    }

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
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (!cameraBindFailed) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(18.dp),
                        ),
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                ) {
                    Text(
                        text = "Center garment in neutral light",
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
                    Button(onClick = onPickFromGallery) {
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
            FilledTonalButton(onClick = onPickFromGallery) {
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
                color = MaterialTheme.colorScheme.primary,
                border = BorderStroke(4.dp, MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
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
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_camera),
                            contentDescription = "Capture garment photo",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(28.dp),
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (count > 1) {
                "Processing $count garments sequentially..."
            } else {
                "Removing background & snapping CIELAB colors..."
            },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "All cutouts stay private on-device with EXIF metadata stripped.",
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
    showMoreAttributes: Boolean,
    onSelectPrimaryColor: (ColorBucket) -> Unit,
    onOpenPrimaryPalette: () -> Unit,
    onOpenSecondaryPalette: () -> Unit,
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
    modifier: Modifier = Modifier,
) {
    val slotPresets = remember(draft.availablePresets, draft.selectedSlot) {
        draft.availablePresets.filter { it.slot == draft.selectedSlot }
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CutoutImage(
            imageCutoutPath = draft.imageCutoutPath,
            contentDescription = draft.name,
            slotFallback = draft.selectedSlot,
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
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
            FilterChip(
                selected = draft.selectedSecondaryColor != null,
                onClick = onOpenSecondaryPalette,
                leadingIcon = draft.selectedSecondaryColor?.let { color ->
                    { ColorDot(colorBucket = color, size = 14.dp) }
                },
                label = {
                    Text(draft.selectedSecondaryColor?.displayName() ?: "None (tap to set)")
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Category Smart Defaults",
                style = MaterialTheme.typography.labelLarge,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                GarmentSlot.entries.forEachIndexed { index, slot ->
                    SegmentedButton(
                        selected = draft.selectedSlot == slot,
                        onClick = { onSelectSlotFilter(slot) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = GarmentSlot.entries.size,
                        ),
                    ) {
                        Text(slot.displayName(), maxLines = 1)
                    }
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
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectCategoryPreset(preset) },
                        label = { Text(preset.subCategory) },
                    )
                }
            }
        }

        StockCountStepper(
            stockCount = draft.stockCount,
            onStockCountChange = onUpdateStockCount,
            min = 1,
            max = IngestionResult.MAX_STOCK_COUNT,
            wearLimit = draft.selectedPreset.wearLimit,
        )

        OutlinedTextField(
            value = draft.name,
            onValueChange = onUpdateName,
            label = { Text("Garment label") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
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
                            text = "${draft.selectedFit.displayName()} • ${draft.selectedWarmth.displayName()} • F${draft.selectedFormality} • ${draft.selectedOccasions.joinToString { it.displayName }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (showMoreAttributes) {
                            Icons.Rounded.KeyboardArrowUp
                        } else {
                            Icons.Rounded.KeyboardArrowDown
                        },
                        contentDescription = if (showMoreAttributes) "Collapse details" else "Expand details",
                    )
                }

                AnimatedVisibility(visible = showMoreAttributes) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Fit", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            GarmentFit.entries.forEach { fit ->
                                FilterChip(
                                    selected = draft.selectedFit == fit,
                                    onClick = { onUpdateFit(fit) },
                                    label = { Text(fit.displayName()) },
                                )
                            }
                        }

                        Text("Pattern", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GarmentPattern.entries.forEach { pattern ->
                                FilterChip(
                                    selected = draft.selectedPattern == pattern,
                                    onClick = { onUpdatePattern(pattern) },
                                    label = { Text(pattern.displayName()) },
                                )
                            }
                        }

                        Text("Warmth", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WarmthTier.entries.forEach { warmth ->
                                FilterChip(
                                    selected = draft.selectedWarmth == warmth,
                                    onClick = { onUpdateWarmth(warmth) },
                                    label = { Text(warmth.displayName()) },
                                )
                            }
                        }

                        Text("Formality (1 Gym – 5 Formal)", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..5).forEach { level ->
                                FilterChip(
                                    selected = draft.selectedFormality == level,
                                    onClick = { onUpdateFormality(level) },
                                    label = { Text("$level") },
                                )
                            }
                        }

                        Text("Occasion Lanes", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OccasionLane.entries.forEach { lane ->
                                FilterChip(
                                    selected = lane in draft.selectedOccasions,
                                    onClick = { onToggleOccasion(lane) },
                                    label = { Text(lane.displayName) },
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
                                )
                                Switch(
                                    checked = draft.rainSensitive,
                                    onCheckedChange = { onToggleRainSensitive() },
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
