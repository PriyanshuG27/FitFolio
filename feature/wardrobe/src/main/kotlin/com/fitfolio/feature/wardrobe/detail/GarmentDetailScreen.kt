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
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.MannequinGarmentLayer
import com.fitfolio.core.ui.components.MannequinSilhouetteCanvas
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.components.mannequinSlotAnchorFor
import com.fitfolio.core.ui.components.rememberCutoutRotationVariants
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(42.dp)
                                .pressableScale(enabled = !uiState.isSaving, pressedScale = 0.92f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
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
                Surface(
                    color = semantic.studioCard.copy(alpha = 0.97f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 8.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onBuildOutfitWithThis,
                            enabled = !uiState.isSaving,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .pressableScale(enabled = !uiState.isSaving),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lock & Build", maxLines = 1)
                        }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSaveChanges()
                            },
                            enabled = !uiState.isSaving,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .pressableScale(enabled = !uiState.isSaving),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Changes", maxLines = 1)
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
                    Button(onClick = onBackClick, shape = CircleShape) {
                        Text("Back to Closet")
                    }
                }
            }

            else -> {
                val garment: Garment = uiState.garment
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AtelierNoticeBanner(
                        text = uiState.statusMessage,
                        onDismiss = onDismissStatus,
                    )

                    CutoutImage(
                        imageCutoutPath = garment.imageCutoutPath,
                        contentDescription = garment.name,
                        slotFallback = garment.slot,
                        cornerRadius = 24.dp,
                        sharedKey = atelierGarmentSharedKey(garment.id, "garment_hero"),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(246.dp),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = onOpenMannequinFitModal,
                            enabled = !uiState.isSaving,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .pressableScale(enabled = !uiState.isSaving),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_layers),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Adjust Mannequin Fit", maxLines = 1)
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
                                style = MaterialTheme.typography.bodySmall,
                                color = semantic.bronzeAccent,
                                modifier = Modifier.padding(horizontal = 4.dp),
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

                    AtelierStudioCard(
                        containerColor = laundryCardBg,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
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
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    if (uiState.isInLaundry) {
                                        EditorialRollingCounter(
                                            value = uiState.daysRemainingInLaundry,
                                            prefix = "In Laundry (",
                                            suffix = "d left)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = semantic.laundryContent,
                                        )
                                    } else {
                                        Text(
                                            text = "Clean & In Rotation",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    val rotationSummary = if (garment.wearLimit <= 0) {
                                        "Logged ${garment.totalWears} total wears • Unlimited clean cycle"
                                    } else {
                                        "Worn ${garment.wearsSinceWash}/${garment.totalCleanWearsCapacity} since wash • ${garment.totalWears} total"
                                    }
                                    Text(
                                        text = rotationSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (uiState.isInLaundry) {
                                            semantic.laundryContent.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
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
                                        modifier = Modifier.pressableScale(enabled = !uiState.isSaving),
                                    ) {
                                        Text("Clean Now")
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val badgeContainer = if (uiState.isInLaundry) {
                                    semantic.studioCard.copy(alpha = 0.72f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = badgeContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.testTag("detail_wear_count_badge"),
                                ) {
                                    EditorialRollingCounter(
                                        value = garment.totalWears,
                                        suffix = if (garment.totalWears == 1) " wear" else " wears",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                                if (garment.wearLimit > 0) {
                                    val cleanRemaining = (garment.totalCleanWearsCapacity - garment.wearsSinceWash)
                                        .coerceAtLeast(0)
                                    Surface(
                                        shape = CircleShape,
                                        color = semantic.bronzeSoft.copy(alpha = 0.7f),
                                        border = BorderStroke(1.dp, semantic.bronzeAccent.copy(alpha = 0.35f)),
                                        modifier = Modifier.testTag("detail_cycle_badge"),
                                    ) {
                                        EditorialRollingCounter(
                                            value = cleanRemaining,
                                            suffix = "/${garment.totalCleanWearsCapacity} clean",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = badgeContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.testTag("detail_stock_badge"),
                                ) {
                                    EditorialRollingCounter(
                                        value = garment.stockCount,
                                        suffix = "x stock",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
                                val barStart = semantic.bronzeAccent
                                val barEnd = if (uiState.isInLaundry) {
                                    semantic.laundryContent
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .drawBehind {
                                            drawRect(color = trackColor)
                                            val fillW = size.width * animatedCycleFraction.coerceIn(0f, 1f)
                                            if (fillW > 0f) {
                                                drawRect(
                                                    brush = Brush.horizontalGradient(
                                                        colors = listOf(barStart, barEnd),
                                                        startX = 0f,
                                                        endX = fillW,
                                                    ),
                                                    size = Size(fillW, size.height),
                                                )
                                            }
                                        },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = garment.name,
                        onValueChange = onUpdateName,
                        label = { Text("Garment label") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    StockCountStepper(
                        stockCount = garment.stockCount,
                        onStockCountChange = onUpdateStockCount,
                        min = 1,
                        max = IngestionResult.MAX_STOCK_COUNT,
                        wearLimit = garment.wearLimit,
                    )

                    AtelierStudioCard(containerColor = semantic.studioCard) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "COLOR PROFILE",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AtelierPillChip(
                                    label = "Primary: ${garment.primaryColor.displayName()}",
                                    selected = true,
                                    onClick = { paletteTarget = DetailPaletteTarget.PRIMARY },
                                    leadingIcon = { ColorDot(garment.primaryColor, size = 14.dp) },
                                    modifier = Modifier.weight(1f),
                                )
                                AtelierPillChip(
                                    label = "2nd: ${garment.secondaryColor?.displayName() ?: "None"}",
                                    selected = garment.secondaryColor != null,
                                    onClick = { paletteTarget = DetailPaletteTarget.SECONDARY },
                                    leadingIcon = garment.secondaryColor?.let {
                                        { ColorDot(it, size = 14.dp) }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    AtelierStudioCard(containerColor = semantic.studioCard) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "STYLING ATTRIBUTES",
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )

                            if (onUpdateSlot != null) {
                                Text("Slot", style = MaterialTheme.typography.labelLarge)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    GarmentSlot.entries.forEach { slot ->
                                        AtelierPillChip(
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
                                    AtelierPillChip(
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
                                        AtelierPillChip(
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
                                    AtelierPillChip(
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
                                    AtelierPillChip(
                                        label = warmth.displayName(),
                                        selected = garment.warmth == warmth,
                                        onClick = { onUpdateWarmth(warmth) },
                                    )
                                }
                            }

                            Text("Formality (1–5)", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (1..5).forEach { level ->
                                    AtelierPillChip(
                                        label = "$level",
                                        selected = garment.formality == level,
                                        onClick = { onUpdateFormality(level) },
                                    )
                                }
                            }

                            Text("Occasion Lanes", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OccasionLane.entries.forEach { lane ->
                                    AtelierPillChip(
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
                                        checked = garment.rainSensitive,
                                        onCheckedChange = { onToggleRainSensitive() },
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
                                        onCheckedChange = { onToggleVersatileBridge() },
                                    )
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
                    shape = CircleShape,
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                shape = RoundedCornerShape(22.dp),
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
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
                        showProportionGuides = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("mannequin_fit_preview_canvas"),
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val bandW = size.width * anchor.widthFraction
                        val bandLeft = (size.width - bandW) * 0.5f
                        val bandTop = size.height * anchor.yTop
                        val bandHeight = size.height * (anchor.yBottom - anchor.yTop)
                        val guideEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                        drawRoundRect(
                            color = semantic.bronzeAccent.copy(alpha = 0.10f),
                            topLeft = Offset(bandLeft, bandTop),
                            size = Size(bandW, bandHeight),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        )
                        drawRoundRect(
                            color = semantic.bronzeAccent.copy(alpha = 0.42f),
                            topLeft = Offset(bandLeft, bandTop),
                            size = Size(bandW, bandHeight),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx(), pathEffect = guideEffect),
                        )
                    }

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
                AtelierStudioCard(
                    containerColor = semantic.studioCard,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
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
                            AtelierPillChip(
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
                                AtelierPillChip(
                                    label = chipLabel,
                                    selected = isSelected,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        syncedInitialAutoRotation = true
                                        draftRotationDegrees = variant.rotationDegrees
                                    },
                                )
                            }
                        }
                    }
                }
            }

            AtelierStudioCard(
                containerColor = semantic.studioCard,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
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
                modifier = Modifier.fillMaxWidth(),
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
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isSaving),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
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
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .pressableScale(enabled = !isSaving),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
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

@Composable
private fun MannequinFitSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    sliderTestTag: String,
    onValueChange: (Float) -> Unit,
) {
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
                style = MaterialTheme.typography.labelMedium,
                color = FitFolioThemeTokens.semantic.bronzeAccent,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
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
