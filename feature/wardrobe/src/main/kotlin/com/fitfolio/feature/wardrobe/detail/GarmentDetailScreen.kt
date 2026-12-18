package com.fitfolio.feature.wardrobe.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.MannequinGarmentLayer
import com.fitfolio.core.ui.components.MannequinSilhouetteCanvas
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.mannequinSlotAnchorFor
import com.fitfolio.core.ui.components.rememberCutoutRotationVariants
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.ProvideAtelierHazeState
import com.fitfolio.core.ui.theme.atelierContainerBounds
import com.fitfolio.core.ui.theme.atelierGarmentCardSharedKey
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.atelierGlassContentSource
import com.fitfolio.core.ui.theme.atelierGlassSurface
import com.fitfolio.core.ui.theme.editorialBottomEdgeFade
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberAtelierScreenHazeState
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.wardrobe.components.EditorialChoiceButton
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class DetailPaletteTarget {
    PRIMARY,
    SECONDARY,
}

@Composable
fun GarmentDetailRoute(
    garmentId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onBuildOutfitWithThis: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GarmentDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(garmentId) {
        viewModel.loadGarment(garmentId)
    }

    GarmentDetailScreen(
        uiState = uiState,
        modifier = modifier,
        onBackClick = onBack,
        onBuildOutfitWithThis = { onBuildOutfitWithThis(garmentId) },
        onCleanNow = viewModel::markCleanNow,
        onUpdateName = viewModel::updateName,
        onUpdateStockCount = viewModel::updateStockCount,
        onUpdatePrimaryColor = viewModel::updatePrimaryColor,
        onUpdateSecondaryColor = viewModel::updateSecondaryColor,
        onUpdateFit = viewModel::updateFit,
        onUpdatePattern = viewModel::updatePattern,
        onUpdateWarmth = viewModel::updateWarmth,
        onUpdateFormality = viewModel::updateFormality,
        onToggleOccasion = viewModel::toggleOccasion,
        onToggleVersatileBridge = viewModel::toggleVersatileBridge,
        onToggleRainSensitive = viewModel::toggleRainSensitive,
        onSaveChanges = viewModel::saveChanges,
        onRequestDelete = viewModel::requestDeleteConfirmation,
        onDismissDelete = viewModel::dismissDeleteConfirmation,
        onConfirmDelete = { viewModel.confirmDelete(onDeleted) },
        onDismissStatus = viewModel::dismissStatusMessage,
        onOpenMannequinFitModal = viewModel::openMannequinFitModal,
        onDismissMannequinFitModal = viewModel::dismissMannequinFitModal,
        onSaveMannequinFit = { x, y, scale -> viewModel.saveMannequinFit(x, y, scale) },
        onSaveMannequinFitWithRotation = viewModel::saveMannequinFit,
        onUpdateSlot = viewModel::updateSlot,
        onUpdateFabric = viewModel::updateFabric,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GarmentDetailScreen(
    uiState: GarmentDetailUiState,
    onBackClick: () -> Unit,
    onBuildOutfitWithThis: () -> Unit,
    onCleanNow: () -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdateStockCount: (Int) -> Unit,
    onUpdatePrimaryColor: (ColorBucket) -> Unit,
    onUpdateSecondaryColor: (ColorBucket?) -> Unit,
    onUpdateFit: (GarmentFit) -> Unit,
    onUpdatePattern: (GarmentPattern) -> Unit,
    onUpdateWarmth: (WarmthTier) -> Unit,
    onUpdateFormality: (Int) -> Unit,
    onToggleOccasion: (OccasionLane) -> Unit,
    onToggleVersatileBridge: () -> Unit,
    onToggleRainSensitive: () -> Unit,
    onSaveChanges: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMannequinFitModal: () -> Unit = {},
    onDismissMannequinFitModal: () -> Unit = {},
    onSaveMannequinFit: (offsetX: Float, offsetY: Float, scale: Float) -> Unit = { _, _, _ -> },
    onSaveMannequinFitWithRotation: ((offsetX: Float, offsetY: Float, scale: Float, rotationDegrees: Float) -> Unit)? = null,
    onUpdateSlot: ((GarmentSlot) -> Unit)? = null,
    onUpdateFabric: ((FabricClass) -> Unit)? = null,
) {
    var paletteTarget by remember { mutableStateOf<DetailPaletteTarget?>(null) }
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val detailHazeState = rememberAtelierScreenHazeState()
    val prefersReducedMotion = rememberPrefersReducedMotion()

    BackHandler(enabled = uiState.isSaving) {}

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = uiState.garment?.slot?.displayName() ?: "GARMENT",
                title = uiState.garment?.subCategory ?: "Garment Details",
                onBackClick = onBackClick,
                backEnabled = !uiState.isSaving,
                actions = {
                    if (uiState.garment != null) {
                        Surface(
                            onClick = onRequestDelete,
                            enabled = !uiState.isSaving,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .size(44.dp)
                                .pressableScale(enabled = !uiState.isSaving, pressedScale = 0.92f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_delete),
                                    contentDescription = "Delete garment",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (uiState.garment != null) {
                ProvideAtelierHazeState(detailHazeState) {
                    val bottomBarShape = RoundedCornerShape(24.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(6.dp, bottomBarShape, clip = false)
                                .atelierGlassSurface(
                                    shape = bottomBarShape,
                                    tintColor = semantic.studioCard.copy(alpha = 0.72f),
                                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        AtelierHaptics.segmentTick(view)
                                        onBuildOutfitWithThis()
                                    },
                                    enabled = !uiState.isSaving,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .pressableScale(enabled = !uiState.isSaving),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_lock),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Lock & Build", maxLines = 1)
                                }
                                Button(
                                    onClick = {
                                        AtelierHaptics.confirm(view)
                                        onSaveChanges()
                                    },
                                    enabled = !uiState.isSaving,
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = ButtonDefaults.buttonElevation(
                                        defaultElevation = 1.dp,
                                        pressedElevation = 0.dp,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .pressableScale(enabled = !uiState.isSaving),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Save Changes", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    AtelierPulseIndicator()
                }
            }

            uiState.notFound || uiState.garment == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Garment not found", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onBackClick,
                        shape = RoundedCornerShape(14.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 1.dp,
                            pressedElevation = 0.dp,
                        ),
                    ) {
                        Text("Back to Closet")
                    }
                }
            }

            else -> {
                val garment: Garment = uiState.garment
                var loupeScale by remember(garment.id) { mutableFloatStateOf(1f) }
                var loupeOffset by remember(garment.id) { mutableStateOf(Offset.Zero) }
                val animatedLoupeScale by animateFloatAsState(
                    targetValue = loupeScale,
                    animationSpec = if (prefersReducedMotion) snap() else FitFolioMotion.ExpressiveSpring,
                    label = "detailLoupeScale",
                )
                var stylingExpanded by remember(garment.id) { mutableStateOf(false) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding())
                        .atelierGlassContentSource(detailHazeState)
                        .editorialBottomEdgeFade(fadeHeight = 32.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 12.dp, bottom = innerPadding.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AtelierNoticeBanner(
                        text = uiState.statusMessage,
                        onDismiss = onDismissStatus,
                    )

                    // 1. Hero Studio Showcase + Interactive Fabric Loupe
                    AtelierStudioCard(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .atelierContainerBounds(
                                sharedKey = atelierGarmentCardSharedKey(garment.id),
                                clipCornerRadius = 24.dp,
                            ),
                        containerColor = semantic.studioCard,
                        cornerRadius = 24.dp,
                        shadowElevation = 2.dp,
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(296.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(semantic.cutoutStage)
                                .border(
                                    1.dp,
                                    semantic.cutoutBorder.copy(alpha = 0.65f),
                                    RoundedCornerShape(18.dp),
                                )
                                .pointerInput(garment.id) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            AtelierHaptics.gestureStart(view)
                                            if (loupeScale > 1.05f) {
                                                loupeScale = 1f
                                                loupeOffset = Offset.Zero
                                            } else {
                                                loupeScale = 2.35f
                                            }
                                        },
                                    )
                                }
                                .pointerInput(garment.id) {
                                    awaitEachGesture {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pointerCount = event.changes.count { it.pressed }
                                            if (pointerCount == 0) break
                                            val zoom = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            if (pointerCount >= 2 || loupeScale > 1.05f) {
                                                val nextScale = (loupeScale * zoom).coerceIn(1f, 3.2f)
                                                loupeScale = nextScale
                                                if (nextScale <= 1.05f) {
                                                    loupeOffset = Offset.Zero
                                                } else {
                                                    val maxX = size.width * (nextScale - 1f) * 0.45f
                                                    val maxY = size.height * (nextScale - 1f) * 0.45f
                                                    loupeOffset = Offset(
                                                        x = (loupeOffset.x + pan.x).coerceIn(-maxX, maxX),
                                                        y = (loupeOffset.y + pan.y).coerceIn(-maxY, maxY),
                                                    )
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                },
                        ) {
                            CutoutImage(
                                imageCutoutPath = garment.imageCutoutPath,
                                contentDescription = garment.name,
                                slotFallback = garment.slot,
                                cornerRadius = 18.dp,
                                showFrame = false,
                                innerPadding = 14.dp,
                                castShadow = true,
                                autoTrim = true,
                                sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = animatedLoupeScale
                                        scaleY = animatedLoupeScale
                                        translationX = loupeOffset.x
                                        translationY = loupeOffset.y
                                    },
                            )

                            if (loupeScale > 1.05f) {
                                Surface(
                                    onClick = {
                                        AtelierHaptics.segmentTick(view)
                                        loupeScale = 1f
                                        loupeOffset = Offset.Zero
                                    },
                                    shape = CircleShape,
                                    color = semantic.studioCard.copy(alpha = 0.90f),
                                    border = BorderStroke(
                                        1.dp,
                                        semantic.bronzeAccent.copy(alpha = 0.45f),
                                    ),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp)
                                        .testTag("detail_loupe_reset"),
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.1fx Loupe · Reset", loupeScale),
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = semantic.bronzeAccent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }

                            Surface(
                                onClick = onOpenMannequinFitModal,
                                enabled = !uiState.isSaving,
                                shape = CircleShape,
                                color = semantic.studioCard.copy(alpha = 0.94f),
                                border = BorderStroke(
                                    1.dp,
                                    semantic.bronzeAccent.copy(alpha = 0.45f),
                                ),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                                    .defaultMinSize(minHeight = 36.dp)
                                    .pressableScale(enabled = !uiState.isSaving, pressedScale = 0.95f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_layers),
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Adjust Mannequin Fit",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = garment.mannequinOffset != MannequinAnchorOffset.IDENTITY,
                            enter = if (prefersReducedMotion) {
                                EnterTransition.None
                            } else {
                                fadeIn(tween(200, easing = FitFolioMotion.EditorialEase)) + expandVertically()
                            },
                            exit = if (prefersReducedMotion) {
                                ExitTransition.None
                            } else {
                                fadeOut(tween(150)) + shrinkVertically()
                            },
                        ) {
                            Text(
                                text = "Custom mannequin anchor: X ${formatSignedOffset(garment.mannequinOffset.offsetX)}, " +
                                    "Y ${formatSignedOffset(garment.mannequinOffset.offsetY)}, " +
                                    "Scale ${formatScaleLabel(garment.mannequinOffset.scale)}",
                                style = FitFolioEditorialText.tabularSpec,
                                color = semantic.bronzeAccent,
                                modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
                            )
                        }
                    }

                    val laundryCardBg by animateColorAsState(
                        targetValue = if (uiState.isInLaundry) {
                            semantic.laundryContainer
                        } else {
                            semantic.studioCard
                        },
                        animationSpec = if (prefersReducedMotion) {
                            snap()
                        } else {
                            tween(durationMillis = 260, easing = FitFolioMotion.EditorialEase)
                        },
                        label = "detailLaundryCardBg",
                    )

                    // 2. Compact Wear & Clean Summary Card
                    AtelierStudioCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        containerColor = laundryCardBg,
                        cornerRadius = 20.dp,
                        shadowElevation = 1.5.dp,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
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
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "CARE & WEAR",
                                            style = FitFolioEditorialText.eyebrow,
                                            color = if (uiState.isInLaundry) {
                                                semantic.laundryContent
                                            } else {
                                                semantic.bronzeAccent
                                            },
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = semantic.cutoutStage,
                                            border = BorderStroke(
                                                1.dp,
                                                semantic.cutoutBorder.copy(alpha = 0.7f),
                                            ),
                                            shadowElevation = 0.dp,
                                            modifier = Modifier.testTag("detail_stock_badge"),
                                        ) {
                                            EditorialRollingCounter(
                                                value = garment.stockCount,
                                                suffix = "x stock",
                                                style = FitFolioEditorialText.tabularSpec,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (uiState.isInLaundry) {
                                        EditorialRollingCounter(
                                            value = uiState.daysRemainingInLaundry,
                                            prefix = "In Laundry (",
                                            suffix = "d left)",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = semantic.laundryContent,
                                        )
                                    } else {
                                        Text(
                                            text = "Clean & In Rotation",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    val careNote = when {
                                        garment.rainSensitive -> "Avoid rain (suede / canvas)"
                                        garment.wearLimit <= 0 -> "Unlimited clean cycle"
                                        else -> "${garment.wearLimit} wear${if (garment.wearLimit == 1) "" else "s"} per wash"
                                    }
                                    Text(
                                        text = "${garment.fabric.displayName()} · $careNote",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (uiState.isInLaundry) {
                                            semantic.laundryContent.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                AnimatedVisibility(
                                    visible = uiState.isInLaundry || garment.wearsSinceWash > 0,
                                    enter = if (prefersReducedMotion) {
                                        EnterTransition.None
                                    } else {
                                        fadeIn(tween(200, easing = FitFolioMotion.EditorialEase))
                                    },
                                    exit = if (prefersReducedMotion) {
                                        ExitTransition.None
                                    } else {
                                        fadeOut(tween(150))
                                    },
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onCleanNow()
                                        },
                                        enabled = !uiState.isSaving,
                                        shape = CircleShape,
                                        elevation = ButtonDefaults.buttonElevation(
                                            defaultElevation = 0.dp,
                                            pressedElevation = 0.dp,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.pressableScale(enabled = !uiState.isSaving),
                                    ) {
                                        Text("Clean Now", maxLines = 1)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DetailTelemetryTile(
                                    label = "WEARS",
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_wear_count_badge"),
                                ) {
                                    EditorialRollingCounter(
                                        value = garment.totalWears,
                                        suffix = if (garment.totalWears == 1) " wear" else " wears",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                if (garment.wearLimit > 0) {
                                    val cleanRemaining = (garment.totalCleanWearsCapacity - garment.wearsSinceWash)
                                        .coerceAtLeast(0)
                                    DetailTelemetryTile(
                                        label = "CYCLE",
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("detail_cycle_badge"),
                                    ) {
                                        EditorialRollingCounter(
                                            value = cleanRemaining,
                                            suffix = "/${garment.totalCleanWearsCapacity} clean",
                                            style = FitFolioEditorialText.tabularSpec,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                                DetailTelemetryTile(
                                    label = "FORMALITY",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = "F${garment.formality} / 5",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }

                            if (garment.wearLimit > 0) {
                                val capacity = garment.totalCleanWearsCapacity.coerceAtLeast(1)
                                val targetCycleFraction = if (uiState.isInLaundry) {
                                    0f
                                } else {
                                    (capacity - garment.wearsSinceWash).coerceIn(0, capacity).toFloat() /
                                        capacity.toFloat()
                                }
                                val animatedCycleFraction by animateFloatAsState(
                                    targetValue = targetCycleFraction,
                                    animationSpec = if (prefersReducedMotion) {
                                        snap()
                                    } else {
                                        tween(durationMillis = 340, easing = FitFolioMotion.EditorialEase)
                                    },
                                    label = "detailCleanCycleBar",
                                )
                                val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                val fillColor = if (uiState.isInLaundry) {
                                    semantic.laundryContent
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .drawBehind {
                                            val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                            drawRoundRect(color = trackColor, cornerRadius = radius)
                                            val fillW = size.width * animatedCycleFraction.coerceIn(0f, 1f)
                                            if (fillW > 0f) {
                                                drawRoundRect(
                                                    color = fillColor,
                                                    size = Size(fillW, size.height),
                                                    cornerRadius = radius,
                                                )
                                            }
                                        },
                                )
                            }
                        }
                    }

                    // 3. Consolidated Editorial Specification Sheet (Identity + Color Profile + Styling Accordion)
                    EditorialSection(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        containerColor = semantic.studioCard,
                        showTopDivider = false,
                        showBottomDivider = false,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "IDENTITY",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                            OutlinedTextField(
                                value = garment.name,
                                onValueChange = onUpdateName,
                                label = { Text("Garment label") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            )

                            Text(
                                text = "COLOR PROFILE",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                EditorialChoiceButton(
                                    label = "Primary · ${garment.primaryColor.displayName()}",
                                    selected = true,
                                    onClick = { paletteTarget = DetailPaletteTarget.PRIMARY },
                                    leadingIcon = { ColorDot(garment.primaryColor, size = 14.dp) },
                                )
                                EditorialChoiceButton(
                                    label = "Secondary · ${garment.secondaryColor?.displayName() ?: "None"}",
                                    selected = garment.secondaryColor != null,
                                    onClick = { paletteTarget = DetailPaletteTarget.SECONDARY },
                                    leadingIcon = garment.secondaryColor?.let {
                                        { ColorDot(it, size = 14.dp) }
                                    },
                                )
                            }
                        }
                    }

                    StockCountStepper(
                        stockCount = garment.stockCount,
                        onStockCountChange = onUpdateStockCount,
                        min = 1,
                        max = IngestionResult.MAX_STOCK_COUNT,
                        wearLimit = garment.wearLimit,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    EditorialSection(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        containerColor = semantic.studioCard,
                        showTopDivider = false,
                        showBottomDivider = false,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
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
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) {
                                        val nextExpanded = !stylingExpanded
                                        AtelierHaptics.toggle(view, checked = nextExpanded)
                                        stylingExpanded = nextExpanded
                                    }
                                    .padding(vertical = 2.dp)
                                    .testTag("detail_styling_toggle"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = "STYLING ATTRIBUTES",
                                        style = FitFolioEditorialText.eyebrow,
                                        color = semantic.bronzeAccent,
                                    )
                                    Text(
                                        text = "${garment.slot.displayName()} · ${garment.fit.displayName()} · ${garment.warmth.displayName()} · F${garment.formality}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = semantic.cutoutStage,
                                    border = BorderStroke(
                                        1.dp,
                                        semantic.cutoutBorder.copy(alpha = 0.7f),
                                    ),
                                ) {
                                    Text(
                                        text = if (stylingExpanded) "Hide" else "Edit",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = semantic.bronzeAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = stylingExpanded,
                                enter = if (prefersReducedMotion) {
                                    EnterTransition.None
                                } else {
                                    fadeIn(tween(200, easing = FitFolioMotion.EditorialEase)) + expandVertically()
                                },
                                exit = if (prefersReducedMotion) {
                                    ExitTransition.None
                                } else {
                                    fadeOut(tween(150)) + shrinkVertically()
                                },
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

                            if (onUpdateSlot != null) {
                                Text("Slot", style = MaterialTheme.typography.labelLarge)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    GarmentSlot.entries.forEach { slot ->
                                        EditorialChoiceButton(
                                            label = slot.displayName(),
                                            selected = garment.slot == slot,
                                            onClick = { onUpdateSlot(slot) },
                                        )
                                    }
                                }
                            }

                            Text("Fit", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GarmentFit.entries.forEach { fit ->
                                    EditorialChoiceButton(
                                        label = fit.displayName(),
                                        selected = garment.fit == fit,
                                        onClick = { onUpdateFit(fit) },
                                    )
                                }
                            }

                            if (onUpdateFabric != null) {
                                Text("Fabric", style = MaterialTheme.typography.labelLarge)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FabricClass.entries.forEach { fabric ->
                                        EditorialChoiceButton(
                                            label = fabric.displayName(),
                                            selected = garment.fabric == fabric,
                                            onClick = { onUpdateFabric(fabric) },
                                        )
                                    }
                                }
                            }

                            Text("Pattern", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GarmentPattern.entries.forEach { pattern ->
                                    EditorialChoiceButton(
                                        label = pattern.displayName(),
                                        selected = garment.pattern == pattern,
                                        onClick = { onUpdatePattern(pattern) },
                                    )
                                }
                            }

                            Text("Warmth", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WarmthTier.entries.forEach { warmth ->
                                    EditorialChoiceButton(
                                        label = warmth.displayName(),
                                        selected = garment.warmth == warmth,
                                        onClick = { onUpdateWarmth(warmth) },
                                    )
                                }
                            }

                            Text("Formality (1–5)", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (1..5).forEach { level ->
                                    EditorialChoiceButton(
                                        label = "$level",
                                        selected = garment.formality == level,
                                        onClick = { onUpdateFormality(level) },
                                        textStyle = FitFolioEditorialText.tabularSpec,
                                    )
                                }
                            }

                            Text("Occasion Lanes", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OccasionLane.entries.forEach { lane ->
                                    EditorialChoiceButton(
                                        label = lane.displayName,
                                        selected = lane in garment.occasions,
                                        onClick = { onToggleOccasion(lane) },
                                    )
                                }
                            }

                            if (garment.slot == GarmentSlot.FOOTWEAR) {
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
                                        checked = garment.isVersatileBridge,
                                        onCheckedChange = { checked ->
                                            AtelierHaptics.toggle(view, checked)
                                            onToggleVersatileBridge()
                                        },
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
                                        checked = garment.rainSensitive,
                                        onCheckedChange = { checked ->
                                            AtelierHaptics.toggle(view, checked)
                                            onToggleRainSensitive()
                                        },
                                    )
                                }
                            } else if (garment.slot == GarmentSlot.ACCESSORY) {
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
                                        checked = garment.isVersatileBridge,
                                        onCheckedChange = { checked ->
                                            AtelierHaptics.toggle(view, checked)
                                            onToggleVersatileBridge()
                                        },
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
        }
    }

    val garment = uiState.garment
    if (paletteTarget != null && garment != null) {
        val isPrimary = paletteTarget == DetailPaletteTarget.PRIMARY
        FullColorPaletteBottomSheet(
            title = if (isPrimary) "Primary Color" else "Secondary Color",
            selectedColor = if (isPrimary) garment.primaryColor else garment.secondaryColor,
            allowClear = !isPrimary,
            onSelectColor = { picked ->
                if (isPrimary) {
                    if (picked != null) onUpdatePrimaryColor(picked)
                } else {
                    onUpdateSecondaryColor(picked)
                }
            },
            onDismiss = { paletteTarget = null },
        )
    }

    if (uiState.showDeleteConfirmation && garment != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.background,
            title = {
                Text(
                    text = "Delete garment?",
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            text = {
                Text(
                    text = "This permanently removes \"${garment.name}\", its local cutout image, and pairwise history.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    shape = RoundedCornerShape(14.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.dp,
                        pressedElevation = 0.dp,
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text("Cancel")
                }
            },
        )
    }

    if (uiState.showMannequinFitModal && garment != null) {
        AdjustMannequinFitModal(
            garment = garment,
            isSaving = uiState.isSaving,
            onDismiss = onDismissMannequinFitModal,
            onSaveFit = { x, y, scale, rotationDeg ->
                onSaveMannequinFitWithRotation?.invoke(x, y, scale, rotationDeg)
                    ?: onSaveMannequinFit(x, y, scale)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustMannequinFitModal(
    garment: Garment,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSaveFit: (offsetX: Float, offsetY: Float, scale: Float, rotationDegrees: Float) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val semantic = FitFolioThemeTokens.semantic
    val haptics = LocalHapticFeedback.current
    val anchor = remember(garment.slot, garment.fit) { mannequinSlotAnchorFor(garment.slot, garment.fit) }
    val slotAspect = remember(anchor) {
        (anchor.widthFraction * (2f / 3f)) / (anchor.yBottom - anchor.yTop).coerceAtLeast(0.05f)
    }
    val rotationVariants = rememberCutoutRotationVariants(
        imageCutoutPath = garment.imageCutoutPath,
        slot = garment.slot,
        slotBoxAspect = slotAspect,
    )
    val autoRecommendedDeg = remember(rotationVariants) {
        rotationVariants.firstOrNull { it.isRecommended }?.rotationDegrees ?: 0f
    }

    var draftOffsetX by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.offsetX)
    }
    var draftOffsetY by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.offsetY)
    }
    var draftScale by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.scale)
    }
    var draftRotationDegrees by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.rotationDegrees)
    }
    var syncedInitialAutoRotation by remember(garment.id, garment.mannequinOffset) {
        mutableStateOf(garment.mannequinOffset != MannequinAnchorOffset.IDENTITY)
    }

    LaunchedEffect(rotationVariants, garment.id) {
        if (!syncedInitialAutoRotation && rotationVariants.isNotEmpty()) {
            draftRotationDegrees = autoRecommendedDeg
            syncedInitialAutoRotation = true
        }
    }

    val draftAnchor = remember(draftOffsetX, draftOffsetY, draftScale, draftRotationDegrees) {
        MannequinAnchorOffset.coerce(
            offsetX = draftOffsetX,
            offsetY = draftOffsetY,
            scale = draftScale,
            rotationDegrees = draftRotationDegrees,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "MANNEQUIN CALIBRATION",
                    style = FitFolioEditorialText.eyebrow,
                    color = semantic.bronzeAccent,
                )
                Text(
                    text = "Adjust Mannequin Fit",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Pinch, twist, or drag on the silhouette — or pick an auto-matched cutout rotation below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .width(148.dp)
                    .aspectRatio(2f / 3f)
                    .align(Alignment.CenterHorizontally),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .pointerInput(garment.id) {
                            detectTransformGestures { _, pan, zoom, rotationChange ->
                                syncedInitialAutoRotation = true
                                val stageW = size.width.toFloat().coerceAtLeast(1f)
                                val stageH = size.height.toFloat().coerceAtLeast(1f)
                                val coerced = MannequinAnchorOffset.coerce(
                                    offsetX = draftOffsetX + (pan.x / stageW),
                                    offsetY = draftOffsetY + (pan.y / stageH),
                                    scale = draftScale * zoom,
                                    rotationDegrees = draftRotationDegrees + rotationChange,
                                )
                                draftOffsetX = coerced.offsetX
                                draftOffsetY = coerced.offsetY
                                draftScale = coerced.scale
                                draftRotationDegrees = coerced.rotationDegrees
                            }
                        },
                ) {
                    val density = LocalDensity.current
                    val stageW = maxWidth
                    val stageH = maxHeight
                    val stageWidthPx = with(density) { stageW.toPx() }
                    val stageHeightPx = with(density) { stageH.toPx() }

                    MannequinSilhouetteCanvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("mannequin_fit_preview_canvas"),
                    )

                    MannequinGarmentLayer(
                        garment = garment,
                        stageW = stageW,
                        stageH = stageH,
                        stageWPx = stageWidthPx,
                        stageHPx = stageHeightPx,
                        openLayerOverlay = false,
                        manualOverrideOffset = draftAnchor,
                        preferAutoBestWhenIdentity = false,
                        layerTestTag = "mannequin_fit_garment_layer",
                        onClick = null,
                    )
                }
            }

            if (rotationVariants.isNotEmpty()) {
                EditorialSection(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    containerColor = semantic.studioCard,
                    showTopDivider = false,
                    showBottomDivider = false,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Cutout Rotation Picker",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            EditorialChoiceButton(
                                label = "Auto Fit (${formatRotationLabel(autoRecommendedDeg)})",
                                selected = abs(draftRotationDegrees - autoRecommendedDeg) < 0.25f &&
                                    abs(draftOffsetX) < 0.005f &&
                                    abs(draftOffsetY) < 0.005f &&
                                    abs(draftScale - 1f) < 0.005f,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    syncedInitialAutoRotation = true
                                    draftOffsetX = 0f
                                    draftOffsetY = 0f
                                    draftScale = 1f
                                    draftRotationDegrees = autoRecommendedDeg
                                },
                                textStyle = FitFolioEditorialText.tabularSpec,
                                modifier = Modifier.testTag("mannequin_auto_fit_chip"),
                            )
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(
                                items = rotationVariants,
                                key = { it.rotationDegrees },
                            ) { variant ->
                                val isSelected = abs(draftRotationDegrees - variant.rotationDegrees) < 0.6f
                                val chipLabel = if (variant.isRecommended) {
                                    "${formatRotationLabel(variant.rotationDegrees)} Auto"
                                } else {
                                    formatRotationLabel(variant.rotationDegrees)
                                }
                                EditorialChoiceButton(
                                    label = chipLabel,
                                    selected = isSelected,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        syncedInitialAutoRotation = true
                                        draftRotationDegrees = variant.rotationDegrees
                                    },
                                    textStyle = FitFolioEditorialText.tabularSpec,
                                )
                            }
                        }
                    }
                }
            }

            EditorialSection(
                modifier = Modifier.padding(horizontal = 16.dp),
                containerColor = semantic.studioCard,
                showTopDivider = false,
                showBottomDivider = false,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MannequinFitSliderRow(
                        label = "Horizontal Nudge",
                        valueLabel = formatSignedOffset(draftOffsetX),
                        value = draftOffsetX,
                        valueRange = MannequinAnchorOffset.MIN_OFFSET..MannequinAnchorOffset.MAX_OFFSET,
                        sliderTestTag = "mannequin_slider_x",
                        onValueChange = { next ->
                            draftOffsetX = MannequinAnchorOffset.coerce(
                                offsetX = next,
                                offsetY = draftOffsetY,
                                scale = draftScale,
                                rotationDegrees = draftRotationDegrees,
                            ).offsetX
                        },
                    )
                    MannequinFitSliderRow(
                        label = "Vertical Nudge",
                        valueLabel = formatSignedOffset(draftOffsetY),
                        value = draftOffsetY,
                        valueRange = MannequinAnchorOffset.MIN_OFFSET..MannequinAnchorOffset.MAX_OFFSET,
                        sliderTestTag = "mannequin_slider_y",
                        onValueChange = { next ->
                            draftOffsetY = MannequinAnchorOffset.coerce(
                                offsetX = draftOffsetX,
                                offsetY = next,
                                scale = draftScale,
                                rotationDegrees = draftRotationDegrees,
                            ).offsetY
                        },
                    )
                    MannequinFitSliderRow(
                        label = "Scale",
                        valueLabel = formatScaleLabel(draftScale),
                        value = draftScale,
                        valueRange = MannequinAnchorOffset.MIN_SCALE..MannequinAnchorOffset.MAX_SCALE,
                        sliderTestTag = "mannequin_slider_scale",
                        onValueChange = { next ->
                            draftScale = MannequinAnchorOffset.coerce(
                                offsetX = draftOffsetX,
                                offsetY = draftOffsetY,
                                scale = next,
                                rotationDegrees = draftRotationDegrees,
                            ).scale
                        },
                    )
                    MannequinFitSliderRow(
                        label = "Rotation",
                        valueLabel = formatRotationLabel(draftRotationDegrees),
                        value = draftRotationDegrees,
                        valueRange = MannequinAnchorOffset.MIN_ROTATION..MannequinAnchorOffset.MAX_ROTATION,
                        sliderTestTag = "mannequin_slider_rotation",
                        onValueChange = { next ->
                            syncedInitialAutoRotation = true
                            draftRotationDegrees = MannequinAnchorOffset.coerce(
                                offsetX = draftOffsetX,
                                offsetY = draftOffsetY,
                                scale = draftScale,
                                rotationDegrees = next,
                            ).rotationDegrees
                        },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        syncedInitialAutoRotation = true
                        draftOffsetX = MannequinAnchorOffset.IDENTITY.offsetX
                        draftOffsetY = MannequinAnchorOffset.IDENTITY.offsetY
                        draftScale = MannequinAnchorOffset.IDENTITY.scale
                        draftRotationDegrees = MannequinAnchorOffset.IDENTITY.rotationDegrees
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isSaving),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset Fit", maxLines = 1)
                }
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSaveFit(draftOffsetX, draftOffsetY, draftScale, draftRotationDegrees)
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(14.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 1.dp,
                        pressedElevation = 0.dp,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isSaving),
                ) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_check),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Fit", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MannequinFitSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    sliderTestTag: String,
    onValueChange: (Float) -> Unit,
) {
    val view = LocalView.current
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val sliderSpan = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    var lastDetentBucket by remember(sliderTestTag) {
        mutableIntStateOf(((clampedValue - valueRange.start) / sliderSpan * 40f).roundToInt())
    }
    val sliderState = rememberSliderState(
        value = clampedValue,
        trackRange = valueRange,
    )
    LaunchedEffect(clampedValue) {
        if (sliderState.value != clampedValue) {
            sliderState.value = clampedValue
        }
        lastDetentBucket = ((clampedValue - valueRange.start) / sliderSpan * 40f).roundToInt()
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueLabel,
                style = FitFolioEditorialText.tabularSpec,
                color = FitFolioThemeTokens.semantic.bronzeAccent,
                modifier = Modifier.testTag("${sliderTestTag}_value"),
            )
        }
        Slider(
            state = sliderState,
            onValueChange = { next ->
                val bucket = ((next - valueRange.start) / sliderSpan * 40f).roundToInt()
                if (bucket != lastDetentBucket) {
                    lastDetentBucket = bucket
                    AtelierHaptics.segmentTick(view)
                }
                sliderState.value = next
                onValueChange(next)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(sliderTestTag),
        )
    }
}

private fun formatSignedOffset(value: Float): String {
    val clean = if (abs(value) < 0.005f) 0f else value
    return if (clean == 0f) "0.00" else String.format(Locale.US, "%+.2f", clean)
}

private fun formatScaleLabel(value: Float): String =
    String.format(Locale.US, "%.2fx", value)

private fun formatRotationLabel(value: Float): String {
    val rounded = value.roundToInt()
    return if (rounded == 0) "0°" else String.format(Locale.US, "%+d°", rounded)
}

@Composable
private fun DetailTelemetryTile(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = semantic.cutoutStage,
        border = BorderStroke(1.dp, semantic.cutoutBorder.copy(alpha = 0.65f)),
        shadowElevation = 0.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = FitFolioEditorialText.eyebrow,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            content()
        }
    }
}
