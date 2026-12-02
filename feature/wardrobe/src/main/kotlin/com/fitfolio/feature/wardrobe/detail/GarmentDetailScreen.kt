package com.fitfolio.feature.wardrobe.detail

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.ColorBucket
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
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.pressableScale
import java.util.Locale
import kotlin.math.abs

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
        onSaveMannequinFit = viewModel::saveMannequinFit,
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
) {
    var paletteTarget by remember { mutableStateOf<DetailPaletteTarget?>(null) }
    val semantic = FitFolioThemeTokens.semantic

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
                            onClick = onSaveChanges,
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
                        if (garment.mannequinOffset != MannequinAnchorOffset.IDENTITY) {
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

                    AtelierStudioCard(
                        containerColor = if (uiState.isInLaundry) {
                            semantic.laundryContainer
                        } else {
                            semantic.studioCard
                        },
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (uiState.isInLaundry) {
                                        "In Laundry (${uiState.daysRemainingInLaundry}d left)"
                                    } else {
                                        "Clean & In Rotation"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (uiState.isInLaundry) semantic.laundryContent else MaterialTheme.colorScheme.onSurface,
                                )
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
                            if (uiState.isInLaundry || garment.wearsSinceWash > 0) {
                                FilledTonalButton(
                                    onClick = onCleanNow,
                                    enabled = !uiState.isSaving,
                                    shape = CircleShape,
                                ) {
                                    Text("Clean Now")
                                }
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
            onSaveFit = onSaveMannequinFit,
        )
    }
}

private data class SlotMannequinBand(
    val yTop: Float,
    val yBottom: Float,
    val widthFraction: Float,
    val contentAlignment: Alignment,
)

private fun slotBandFor(garment: Garment): SlotMannequinBand = when (garment.slot) {
    GarmentSlot.TOP -> SlotMannequinBand(
        yTop = 0.17f,
        yBottom = 0.50f,
        widthFraction = if (garment.fit == GarmentFit.RELAXED_OVERSIZED) 0.56f else 0.50f,
        contentAlignment = Alignment.TopCenter,
    )
    GarmentSlot.BOTTOM -> SlotMannequinBand(
        yTop = 0.42f,
        yBottom = 0.87f,
        widthFraction = 0.44f,
        contentAlignment = Alignment.TopCenter,
    )
    GarmentSlot.FOOTWEAR -> SlotMannequinBand(
        yTop = 0.83f,
        yBottom = 0.96f,
        widthFraction = 0.34f,
        contentAlignment = Alignment.BottomCenter,
    )
    GarmentSlot.LAYER -> SlotMannequinBand(
        yTop = 0.16f,
        yBottom = 0.54f,
        widthFraction = 0.58f,
        contentAlignment = Alignment.TopCenter,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustMannequinFitModal(
    garment: Garment,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSaveFit: (offsetX: Float, offsetY: Float, scale: Float) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val semantic = FitFolioThemeTokens.semantic
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val silhouetteColor = if (isDark) Color(0xFF2E2822) else Color(0xFFE6DDD0)
    val guideColor = if (isDark) Color(0xFF4B4239) else Color(0xFFCBBFAD)
    val band = remember(garment.slot, garment.fit) { slotBandFor(garment) }

    var draftOffsetX by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.offsetX)
    }
    var draftOffsetY by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.offsetY)
    }
    var draftScale by remember(garment.id, garment.mannequinOffset) {
        mutableFloatStateOf(garment.mannequinOffset.scale)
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    text = "Pinch or drag on the silhouette, or fine-tune nudge & scale below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = semantic.cutoutStage,
                border = BorderStroke(1.dp, semantic.cutoutBorder),
                modifier = Modifier
                    .width(168.dp)
                    .aspectRatio(2f / 3f)
                    .align(Alignment.CenterHorizontally),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .pointerInput(garment.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val stageW = size.width.toFloat().coerceAtLeast(1f)
                                val stageH = size.height.toFloat().coerceAtLeast(1f)
                                val coerced = MannequinAnchorOffset.coerce(
                                    offsetX = draftOffsetX + (pan.x / stageW),
                                    offsetY = draftOffsetY + (pan.y / stageH),
                                    scale = draftScale * zoom,
                                )
                                draftOffsetX = coerced.offsetX
                                draftOffsetY = coerced.offsetY
                                draftScale = coerced.scale
                            }
                        },
                ) {
                    val density = LocalDensity.current
                    val stageWidthPx = with(density) { maxWidth.toPx() }
                    val stageHeightPx = with(density) { maxHeight.toPx() }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("mannequin_fit_preview_canvas"),
                    ) {
                        drawMannequinFitPreview(
                            silhouetteColor = silhouetteColor,
                            guideColor = guideColor,
                            activeBandTop = band.yTop,
                            activeBandBottom = band.yBottom,
                            activeBandWidthFraction = band.widthFraction,
                            activeBandFill = semantic.bronzeAccent.copy(alpha = 0.12f),
                            activeBandStroke = semantic.bronzeAccent.copy(alpha = 0.42f),
                        )
                    }

                    val bandWidth = maxWidth * band.widthFraction
                    val bandHeight = maxHeight * (band.yBottom - band.yTop)
                    val bandTopOffset = maxHeight * band.yTop

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = bandTopOffset)
                            .width(bandWidth)
                            .height(bandHeight)
                            .graphicsLayer {
                                translationX = draftOffsetX * stageWidthPx
                                translationY = draftOffsetY * stageHeightPx
                                scaleX = draftScale
                                scaleY = draftScale
                            }
                            .testTag("mannequin_fit_garment_layer"),
                        contentAlignment = band.contentAlignment,
                    ) {
                        CutoutImage(
                            imageCutoutPath = garment.imageCutoutPath,
                            contentDescription = garment.name,
                            slotFallback = garment.slot,
                            cornerRadius = 8.dp,
                            showFrame = false,
                            modifier = Modifier.fillMaxSize(),
                        )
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
                            ).scale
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
                        draftOffsetX = MannequinAnchorOffset.IDENTITY.offsetX
                        draftOffsetY = MannequinAnchorOffset.IDENTITY.offsetY
                        draftScale = MannequinAnchorOffset.IDENTITY.scale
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
                    onClick = { onSaveFit(draftOffsetX, draftOffsetY, draftScale) },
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

private fun DrawScope.drawMannequinFitPreview(
    silhouetteColor: Color,
    guideColor: Color,
    activeBandTop: Float,
    activeBandBottom: Float,
    activeBandWidthFraction: Float,
    activeBandFill: Color,
    activeBandStroke: Color,
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Head (0.03H .. 0.115H)
    drawOval(
        color = silhouetteColor,
        topLeft = Offset(cx - w * 0.065f, h * 0.03f),
        size = Size(w * 0.13f, h * 0.085f),
    )

    // Neck (0.112H .. 0.172H)
    drawRoundRect(
        color = silhouetteColor,
        topLeft = Offset(cx - w * 0.038f, h * 0.112f),
        size = Size(w * 0.076f, h * 0.06f),
        cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
    )

    // Torso + hips + legs within 0.48W and 0.17H..0.96H
    val bodyPath = Path().apply {
        moveTo(cx - w * 0.055f, h * 0.168f)
        quadraticTo(cx - w * 0.16f, h * 0.17f, cx - w * 0.24f, h * 0.205f)
        cubicTo(
            cx - w * 0.22f,
            h * 0.30f,
            cx - w * 0.15f,
            h * 0.38f,
            cx - w * 0.13f,
            h * 0.43f,
        )
        cubicTo(
            cx - w * 0.16f,
            h * 0.47f,
            cx - w * 0.185f,
            h * 0.50f,
            cx - w * 0.17f,
            h * 0.56f,
        )
        lineTo(cx - w * 0.115f, h * 0.88f)
        lineTo(cx - w * 0.135f, h * 0.96f)
        lineTo(cx - w * 0.045f, h * 0.96f)
        lineTo(cx - w * 0.038f, h * 0.88f)
        lineTo(cx - w * 0.02f, h * 0.56f)
        lineTo(cx + w * 0.02f, h * 0.56f)
        lineTo(cx + w * 0.038f, h * 0.88f)
        lineTo(cx + w * 0.045f, h * 0.96f)
        lineTo(cx + w * 0.135f, h * 0.96f)
        lineTo(cx + w * 0.115f, h * 0.88f)
        lineTo(cx + w * 0.17f, h * 0.56f)
        cubicTo(
            cx + w * 0.185f,
            h * 0.50f,
            cx + w * 0.16f,
            h * 0.47f,
            cx + w * 0.13f,
            h * 0.43f,
        )
        cubicTo(
            cx + w * 0.15f,
            h * 0.38f,
            cx + w * 0.22f,
            h * 0.30f,
            cx + w * 0.24f,
            h * 0.205f,
        )
        quadraticTo(cx + w * 0.16f, h * 0.17f, cx + w * 0.055f, h * 0.168f)
        close()
    }
    drawPath(path = bodyPath, color = silhouetteColor)

    // Subtle anatomical proportion guides: shoulder (0.18H), waist (0.43H), hip (0.50H), ankle (0.88H)
    val guideEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    listOf(0.18f, 0.43f, 0.50f, 0.88f).forEach { yFraction ->
        drawLine(
            color = guideColor,
            start = Offset(w * 0.12f, h * yFraction),
            end = Offset(w * 0.88f, h * yFraction),
            strokeWidth = 1.dp.toPx(),
            pathEffect = guideEffect,
        )
    }

    // Active slot band highlight box
    val bandW = w * activeBandWidthFraction
    val bandLeft = cx - bandW * 0.5f
    val bandTop = h * activeBandTop
    val bandHeight = h * (activeBandBottom - activeBandTop)
    drawRoundRect(
        color = activeBandFill,
        topLeft = Offset(bandLeft, bandTop),
        size = Size(bandW, bandHeight),
        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
    )
    drawRoundRect(
        color = activeBandStroke,
        topLeft = Offset(bandLeft, bandTop),
        size = Size(bandW, bandHeight),
        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
        style = Stroke(width = 1.dp.toPx(), pathEffect = guideEffect),
    )
}

private fun formatSignedOffset(value: Float): String {
    val clean = if (abs(value) < 0.005f) 0f else value
    return if (clean == 0f) "0.00" else String.format(Locale.US, "%+.2f", clean)
}

private fun formatScaleLabel(value: Float): String =
    String.format(Locale.US, "%.2fx", value)
