package com.fitfolio.feature.wardrobe.lock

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.SwapOnePieceBottomSheet
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.components.displayName
import java.util.Locale

@Composable
fun LockItemBuilderRoute(
    garmentId: String,
    onBack: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LockItemBuilderViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(garmentId) {
        viewModel.loadLockedGarment(garmentId)
    }

    LockItemBuilderScreen(
        uiState = uiState,
        modifier = modifier,
        onBackClick = onBack,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onSelectLane = viewModel::selectLane,
        onToggleIgnoreCooldown = viewModel::toggleIgnoreLockedCooldown,
        onOpenWeatherSheet = viewModel::openWeatherSheet,
        onDismissWeatherSheet = viewModel::dismissWeatherSheet,
        onApplyWeather = viewModel::updateWeather,
        onWoreThis = viewModel::onWoreThis,
        onOpenSwapSheet = viewModel::openSwapSheet,
        onDismissSwapSheet = viewModel::dismissSwapSheet,
        onConfirmSwap = viewModel::confirmSwap,
        onOpenNeverPair = viewModel::openNeverPairDialog,
        onDismissNeverPair = viewModel::dismissNeverPairDialog,
        onConfirmNeverPair = viewModel::confirmNeverPair,
        onDismissBanner = viewModel::dismissBanner,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockItemBuilderScreen(
    uiState: LockItemBuilderUiState,
    onBackClick: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
    onToggleIgnoreCooldown: () -> Unit,
    onOpenWeatherSheet: () -> Unit,
    onDismissWeatherSheet: () -> Unit,
    onApplyWeather: (tempC: Double, precipProb: Double) -> Unit,
    onWoreThis: (OutfitCandidate) -> Unit,
    onOpenSwapSheet: (OutfitCandidate, GarmentSlot) -> Unit,
    onDismissSwapSheet: () -> Unit,
    onConfirmSwap: (OutfitCandidate, GarmentSlot, OutfitCandidate) -> Unit,
    onOpenNeverPair: (OutfitCandidate) -> Unit,
    onDismissNeverPair: () -> Unit,
    onConfirmNeverPair: (OutfitCandidate, String, String) -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Lock-One-Item Builder") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_back),
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    WeatherPill(
                        weather = uiState.weather,
                        onClick = onOpenWeatherSheet,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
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

            uiState.notFound || uiState.lockedGarment == null -> {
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
                        Text("Back")
                    }
                }
            }

            else -> {
                val locked = uiState.lockedGarment
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (uiState.feedbackBanner != null) {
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
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = uiState.feedbackBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = onDismissBanner,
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

                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CutoutImage(
                                imageCutoutPath = locked.imageCutoutPath,
                                contentDescription = locked.name,
                                slotFallback = locked.slot,
                                modifier = Modifier.size(64.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Locked ${locked.slot.displayName()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = locked.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${locked.primaryColor.displayName()} • ${locked.fit.displayName()} • F${locked.formality}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OccasionLaneSelector(
                        selectedLane = uiState.selectedLane,
                        onSelectLane = onSelectLane,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        uiState.stats?.let { stats ->
                            val latencyLabel = String.format(Locale.US, "%.1f ms", stats.elapsedMs)
                            Text(
                                text = "${stats.passed} clean outfits in $latencyLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (uiState.lockedInLaundry) {
                            FilterChip(
                                selected = uiState.ignoreLockedCooldown,
                                onClick = onToggleIgnoreCooldown,
                                label = { Text("Include in laundry") },
                            )
                        }
                    }

                    if (uiState.outfits.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(28.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "No matching completions for ${uiState.selectedLane.displayName}",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = uiState.emptyReason
                                    ?: "Try switching the occasion lane or adding matching pieces in Closet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = uiState.outfits,
                                key = { "${it.top.id}_${it.bottom.id}_${it.footwear.id}_${it.layer?.id.orEmpty()}" },
                            ) { outfit ->
                                OutfitCandidateCard(
                                    outfit = outfit,
                                    isFeedbackBusy = uiState.isSubmittingFeedback,
                                    onWoreThis = { onWoreThis(outfit) },
                                    onSwapOnePiece = { slot -> onOpenSwapSheet(outfit, slot) },
                                    onNeverPair = { onOpenNeverPair(outfit) },
                                    onGarmentClick = { garment ->
                                        if (garment.id != locked.id) {
                                            onOpenGarmentDetail(garment.id)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.showWeatherSheet) {
        WeatherOverrideSheet(
            currentWeather = uiState.weather,
            onApplyWeather = onApplyWeather,
            onDismiss = onDismissWeatherSheet,
        )
    }

    uiState.activeSwapState?.let { swapState ->
        SwapOnePieceBottomSheet(
            slot = swapState.slot,
            candidates = swapState.candidates,
            onSelectCandidate = { replacement ->
                onConfirmSwap(swapState.originalOutfit, swapState.slot, replacement)
            },
            onDismiss = onDismissSwapSheet,
        )
    }

    uiState.neverPairTarget?.let { outfit ->
        NeverPairDialog(
            outfit = outfit,
            onConfirmNeverPair = { id1, id2 -> onConfirmNeverPair(outfit, id1, id2) },
            onDismiss = onDismissNeverPair,
        )
    }
}
