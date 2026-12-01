package com.fitfolio.feature.wardrobe.grid

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierPillChip
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.pressableScale

@Composable
fun WardrobeGridRoute(
    onAddGarment: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onOpenLockBuilder: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WardrobeGridViewModel = hiltViewModel(),
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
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
        onOpenStoreScanner = onOpenStoreScanner,
        onOpenSettings = onOpenSettings,
    )
}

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
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "PRIVATE ARCHIVE",
                title = "Closet",
                subtitle = "${uiState.allItems.size} items • ${uiState.totalStockUnits} total units",
                actions = {
                    Surface(
                        onClick = onOpenStoreScanner,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(pressedScale = 0.95f),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Scan",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onDidLaundry,
                        enabled = !uiState.isUpdatingLaundry && uiState.allItems.isNotEmpty(),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_laundry),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (uiState.inLaundryCount > 0) {
                                "Did Laundry (${uiState.inLaundryCount})"
                            } else {
                                "Did Laundry"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Surface(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        color = semantic.studioCard,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .size(38.dp)
                            .pressableScale(pressedScale = 0.92f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp),
                            )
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
            AtelierNoticeBanner(
                text = uiState.statusMessage,
                onDismiss = onDismissStatus,
            )

            // Primary slot & laundry capsules
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AtelierPillChip(
                    label = "All",
                    selected = uiState.selectedSlot == null && !uiState.laundryOnly && uiState.selectedLane == null,
                    onClick = onClearFilters,
                )
                GarmentSlot.entries.forEach { slot ->
                    AtelierPillChip(
                        label = slot.displayName(),
                        selected = uiState.selectedSlot == slot,
                        onClick = { onSelectSlotFilter(slot) },
                    )
                }
                AtelierPillChip(
                    label = if (uiState.inLaundryCount > 0) {
                        "In Laundry (${uiState.inLaundryCount})"
                    } else {
                        "In Laundry"
                    },
                    selected = uiState.laundryOnly,
                    onClick = onToggleLaundryOnly,
                )
            }

            // Secondary occasion lane pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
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
                    AtelierPillChip(
                        label = lane.displayName,
                        selected = uiState.selectedLane == lane,
                        onClick = { onSelectLaneFilter(lane) },
                    )
                }
            }

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierPulseIndicator()
                    }
                }

                uiState.allItems.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "CURATE YOUR WARDROBE",
                            title = "Start your 14-day lazy closet",
                            body = "Snap clothes as you wear or fold them — ~10 seconds per piece, 100% private on this device.",
                            primaryLabel = "Add First Garment",
                            onPrimaryClick = onAddGarment,
                            iconRes = CoreUiR.drawable.ic_fitfolio_garment,
                        )
                    }
                }

                uiState.filteredItems.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "FILTERED VIEW",
                            title = "No garments match these filters",
                            body = "Try clearing the active slot, lane, or laundry filters to view your full collection.",
                            primaryLabel = "Reset Filters",
                            onPrimaryClick = onClearFilters,
                        )
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 158.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 24.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = uiState.filteredItems,
                            key = { _, item -> item.garment.id },
                        ) { index, item ->
                            StaggeredEntrance(key = item.garment.id, index = index) {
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

    AtelierStudioCard(
        onClick = onCardClick,
        shape = RoundedCornerShape(20.dp),
        containerColor = semantic.studioCard,
        contentPadding = PaddingValues(10.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(164.dp),
            ) {
                CutoutImage(
                    imageCutoutPath = garment.imageCutoutPath,
                    contentDescription = garment.name,
                    slotFallback = garment.slot,
                    cornerRadius = 15.dp,
                    modifier = Modifier.fillMaxSize(),
                )

                if (garment.stockCount > 1) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp),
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
                            .padding(7.dp),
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
                    color = semantic.studioCard.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .size(34.dp)
                        .pressableScale(pressedScale = 0.9f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Build outfit with ${garment.name}",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = garment.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${garment.subCategory} • F${garment.formality}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    ColorDot(colorBucket = garment.primaryColor, size = 11.dp)
                    garment.secondaryColor?.let { second ->
                        ColorDot(colorBucket = second, size = 11.dp)
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    if (!item.isInLaundry && item.cleanWearsRemaining != null) {
                        val capacity = garment.totalCleanWearsCapacity
                        Text(
                            text = "${item.cleanWearsRemaining}/$capacity clean",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    } else if (!item.isInLaundry) {
                        Text(
                            text = "Always ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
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
            }
        }
    }
}
