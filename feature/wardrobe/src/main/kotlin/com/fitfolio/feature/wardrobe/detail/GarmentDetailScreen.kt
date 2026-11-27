package com.fitfolio.feature.wardrobe.detail

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.FitFolioThemeTokens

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
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
) {
    var paletteTarget by remember { mutableStateOf<DetailPaletteTarget?>(null) }

    BackHandler(enabled = uiState.isSaving) {}

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(uiState.garment?.subCategory ?: "Garment Details") },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        enabled = !uiState.isSaving,
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_back),
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (uiState.garment != null) {
                        IconButton(
                            onClick = onRequestDelete,
                            enabled = !uiState.isSaving,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete garment",
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (uiState.garment != null) {
                Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onBuildOutfitWithThis,
                            enabled = !uiState.isSaving,
                            modifier = Modifier.weight(1f),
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
                            modifier = Modifier.weight(1f),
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
                    CircularProgressIndicator()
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
                    Button(onClick = onBackClick) {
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
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (uiState.statusMessage != null) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = uiState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = onDismissStatus,
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    CutoutImage(
                        imageCutoutPath = garment.imageCutoutPath,
                        contentDescription = garment.name,
                        slotFallback = garment.slot,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                    )

                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = if (uiState.isInLaundry) {
                                FitFolioThemeTokens.semantic.laundryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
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
                                )
                                val rotationSummary = if (garment.wearLimit <= 0) {
                                    "Logged ${garment.totalWears} total wears • Unlimited clean cycle"
                                } else {
                                    "Worn ${garment.wearsSinceWash}/${garment.totalCleanWearsCapacity} since wash • ${garment.totalWears} total"
                                }
                                Text(
                                    text = rotationSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (uiState.isInLaundry || garment.wearsSinceWash > 0) {
                                FilledTonalButton(
                                    onClick = onCleanNow,
                                    enabled = !uiState.isSaving,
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
                        modifier = Modifier.fillMaxWidth(),
                    )

                    StockCountStepper(
                        stockCount = garment.stockCount,
                        onStockCountChange = onUpdateStockCount,
                        min = 1,
                        max = IngestionResult.MAX_STOCK_COUNT,
                        wearLimit = garment.wearLimit,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilterChip(
                            selected = true,
                            onClick = { paletteTarget = DetailPaletteTarget.PRIMARY },
                            leadingIcon = { ColorDot(garment.primaryColor, size = 14.dp) },
                            label = { Text("Primary: ${garment.primaryColor.displayName()}") },
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(
                            selected = garment.secondaryColor != null,
                            onClick = { paletteTarget = DetailPaletteTarget.SECONDARY },
                            leadingIcon = garment.secondaryColor?.let {
                                { ColorDot(it, size = 14.dp) }
                            },
                            label = {
                                Text("2nd: ${garment.secondaryColor?.displayName() ?: "None"}")
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Text("Fit", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GarmentFit.entries.forEach { fit ->
                            FilterChip(
                                selected = garment.fit == fit,
                                onClick = { onUpdateFit(fit) },
                                label = { Text(fit.displayName()) },
                            )
                        }
                    }

                    Text("Pattern", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GarmentPattern.entries.forEach { pattern ->
                            FilterChip(
                                selected = garment.pattern == pattern,
                                onClick = { onUpdatePattern(pattern) },
                                label = { Text(pattern.displayName()) },
                            )
                        }
                    }

                    Text("Warmth", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WarmthTier.entries.forEach { warmth ->
                            FilterChip(
                                selected = garment.warmth == warmth,
                                onClick = { onUpdateWarmth(warmth) },
                                label = { Text(warmth.displayName()) },
                            )
                        }
                    }

                    Text("Formality (1–5)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..5).forEach { level ->
                            FilterChip(
                                selected = garment.formality == level,
                                onClick = { onUpdateFormality(level) },
                                label = { Text("$level") },
                            )
                        }
                    }

                    Text("Occasion Lanes", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OccasionLane.entries.forEach { lane ->
                            FilterChip(
                                selected = lane in garment.occasions,
                                onClick = { onToggleOccasion(lane) },
                                label = { Text(lane.displayName) },
                            )
                        }
                    }

                    if (garment.slot == GarmentSlot.FOOTWEAR) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Versatile bridge sneaker (levels 2–4)")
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
                            Text("Rain-sensitive (suede / canvas)")
                            Switch(
                                checked = garment.rainSensitive,
                                onCheckedChange = { onToggleRainSensitive() },
                            )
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
            title = { Text("Delete garment?") },
            text = {
                Text("This permanently removes \"${garment.name}\", its local cutout image, and pairwise history.")
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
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
}
