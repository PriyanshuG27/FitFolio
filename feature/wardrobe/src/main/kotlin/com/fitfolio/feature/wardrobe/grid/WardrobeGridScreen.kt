package com.fitfolio.feature.wardrobe.grid

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.FitFolioThemeTokens

@Composable
fun WardrobeGridRoute(
    onAddGarment: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenLockBuilder: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WardrobeGridViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    WardrobeGridScreen(
        uiState = uiState,
        modifier = modifier,
        onAddGarment = onAddGarment,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onOpenLockBuilder = onOpenLockBuilder,
        onSelectSlotFilter = viewModel::selectSlotFilter,
        onSelectLaneFilter = viewModel::selectLaneFilter,
        onToggleLaundryOnly = viewModel::toggleLaundryOnly,
        onClearFilters = viewModel::clearFilters,
        onDidLaundry = viewModel::markDidLaundry,
        onCleanNow = viewModel::markCleanNow,
        onDismissStatus = viewModel::dismissStatusMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WardrobeGridScreen(
    uiState: WardrobeGridUiState,
    onAddGarment: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenLockBuilder: (String) -> Unit,
    onSelectSlotFilter: (GarmentSlot?) -> Unit,
    onSelectLaneFilter: (OccasionLane?) -> Unit,
    onToggleLaundryOnly: () -> Unit,
    onClearFilters: () -> Unit,
    onDidLaundry: () -> Unit,
    onCleanNow: (String) -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Closet")
                        val subtitle = "${uiState.allItems.size} items • ${uiState.totalStockUnits} total units"
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = onDidLaundry,
                        enabled = !uiState.isUpdatingLaundry && uiState.allItems.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_laundry),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.inLaundryCount > 0) {
                                "Did Laundry (${uiState.inLaundryCount})"
                            } else {
                                "Did Laundry"
                            },
                            maxLines = 1,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddGarment) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add garment",
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.statusMessage != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = uiState.selectedSlot == null && !uiState.laundryOnly && uiState.selectedLane == null,
                    onClick = onClearFilters,
                    label = { Text("All") },
                )
                GarmentSlot.entries.forEach { slot ->
                    FilterChip(
                        selected = uiState.selectedSlot == slot,
                        onClick = { onSelectSlotFilter(slot) },
                        label = { Text(slot.displayName()) },
                    )
                }
                FilterChip(
                    selected = uiState.laundryOnly,
                    onClick = onToggleLaundryOnly,
                    label = {
                        Text(
                            if (uiState.inLaundryCount > 0) {
                                "In Laundry (${uiState.inLaundryCount})"
                            } else {
                                "In Laundry"
                            },
                        )
                    },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    OccasionLane.COLLEGE,
                    OccasionLane.REGULAR,
                    OccasionLane.GYM,
                    OccasionLane.DATE,
                    OccasionLane.OUTING,
                ).forEach { lane ->
                    FilterChip(
                        selected = uiState.selectedLane == lane,
                        onClick = { onSelectLaneFilter(lane) },
                        label = { Text(lane.displayName) },
                    )
                }
            }

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                uiState.allItems.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Start your 14-day lazy closet",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Snap clothes as you wear or fold them — ~10 seconds per piece, 100% private on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(onClick = onAddGarment) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add First Garment")
                        }
                    }
                }

                uiState.filteredItems.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No garments match these filters",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(onClick = onClearFilters) {
                            Text("Reset Filters")
                        }
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 88.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            items = uiState.filteredItems,
                            key = { it.garment.id },
                        ) { item ->
                            GarmentGridCard(
                                item = item,
                                onCardClick = { onOpenGarmentDetail(item.garment.id) },
                                onLockClick = { onOpenLockBuilder(item.garment.id) },
                                onCleanNowClick = { onCleanNow(item.garment.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GarmentGridCard(
    item: WardrobeGridItemUi,
    onCardClick: () -> Unit,
    onLockClick: () -> Unit,
    onCleanNowClick: () -> Unit,
) {
    val garment = item.garment
    val semantic = FitFolioThemeTokens.semantic

    ElevatedCard(
        onClick = onCardClick,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            ) {
                CutoutImage(
                    imageCutoutPath = garment.imageCutoutPath,
                    contentDescription = garment.name,
                    slotFallback = garment.slot,
                    cornerRadius = 14.dp,
                    modifier = Modifier.fillMaxSize(),
                )

                if (garment.stockCount > 1) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "${garment.stockCount}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (item.isInLaundry) {
                    Surface(
                        shape = CircleShape,
                        color = semantic.laundryContainer,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = if (item.daysRemainingInLaundry > 0) {
                                "Laundry ${item.daysRemainingInLaundry}d"
                            } else {
                                "In Laundry"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.laundryContent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Surface(
                    onClick = onLockClick,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Build outfit with ${garment.name}",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(16.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ColorDot(colorBucket = garment.primaryColor, size = 12.dp)
                    Text(
                        text = "${garment.subCategory} • F${garment.formality}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item.isInLaundry) {
                TextButton(
                    onClick = onCleanNowClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Clean Now")
                }
            } else if (item.cleanWearsRemaining != null) {
                val capacity = garment.totalCleanWearsCapacity
                Text(
                    text = "${item.cleanWearsRemaining}/$capacity clean wears left",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Text(
                    text = "Always ready",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
