package com.fitfolio.feature.wardrobe.lock

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.ColorDot
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.SwapOnePieceBottomSheet
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.feature.wardrobe.components.EditorialChoiceButton
import java.util.Locale

@Composable
fun LockItemBuilderRoute(
    garmentId: String,
    onBack: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LockItemBuilderViewModel = hiltViewModel(),
    onOpenMannequinStudio: (String, GarmentSlot?) -> Unit = { _, _ -> },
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
        onRefreshLiveWeather = viewModel::refreshLiveWeather,
        onSelectPresetCity = viewModel::selectPresetCity,
        onCitySearchQueryChange = viewModel::updateCitySearchQuery,
        onSelectSearchedCity = viewModel::selectSearchedCity,
        onRateSwap = viewModel::rateSwap,
        onOpenMannequinStudio = {
            val locked = uiState.lockedGarment
            onOpenMannequinStudio(locked?.id ?: garmentId, locked?.slot)
        },
    )
}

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
    onRefreshLiveWeather: (() -> Unit)? = null,
    onSelectPresetCity: ((String) -> Unit)? = null,
    onCitySearchQueryChange: ((String) -> Unit)? = null,
    onSelectSearchedCity: ((Int) -> Unit)? = null,
    onRateSwap: ((OutfitCandidate, Boolean) -> Unit)? = null,
    onOpenMannequinStudio: (() -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AtelierTopHeader(
                eyebrow = "ANCHOR STYLING",
                title = "Lock-One-Item Builder",
                onBackClick = onBackClick,
                actions = {
                    WeatherPill(
                        weather = uiState.weather,
                        onClick = onOpenWeatherSheet,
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
                    AtelierPulseIndicator()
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
                    Button(
                        onClick = onBackClick,
                        shape = RoundedCornerShape(4.dp),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                        ),
                    ) {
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
                    AtelierNoticeBanner(
                        text = uiState.feedbackBanner,
                        onDismiss = onDismissBanner,
                    )

                    EditorialSection(
                        containerColor = semantic.studioCard,
                        showTopDivider = false,
                        showBottomDivider = true,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(66.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(semantic.cutoutStage),
                            ) {
                                CutoutImage(
                                    imageCutoutPath = locked.imageCutoutPath,
                                    contentDescription = locked.name,
                                    slotFallback = locked.slot,
                                    cornerRadius = 2.dp,
                                    showFrame = false,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "Locked ${locked.slot.displayName()}",
                                    style = FitFolioEditorialText.eyebrow,
                                    color = semantic.bronzeAccent,
                                )
                                Text(
                                    text = locked.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ColorDot(colorBucket = locked.primaryColor, size = 11.dp)
                                    Text(
                                        text = "${locked.primaryColor.displayName()} · ${locked.fit.displayName()} · F${locked.formality}",
                                        style = FitFolioEditorialText.tabularSpec,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (onOpenMannequinStudio != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = onOpenMannequinStudio,
                                shape = RoundedCornerShape(4.dp),
                                elevation = ButtonDefaults.buttonElevation(
                                    defaultElevation = 0.dp,
                                    pressedElevation = 0.dp,
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 38.dp)
                                    .pressableScale(),
                            ) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_layers),
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Open in Mannequin Studio",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    OccasionLaneSelector(
                        selectedLane = uiState.selectedLane,
                        onSelectLane = onSelectLane,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        uiState.stats?.let { stats ->
                            val latencyLabel = String.format(Locale.US, "%.1f ms", stats.elapsedMs)
                            Text(
                                text = "${stats.passed} clean outfits in $latencyLabel",
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (uiState.lockedInLaundry) {
                            EditorialChoiceButton(
                                label = "Include in laundry",
                                selected = uiState.ignoreLockedCooldown,
                                onClick = onToggleIgnoreCooldown,
                                textStyle = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    if (uiState.outfits.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            AtelierEmptyState(
                                eyebrow = uiState.selectedLane.displayName,
                                title = "No matching completions for ${uiState.selectedLane.displayName}",
                                body = uiState.emptyReason
                                    ?: "Try switching the occasion lane or adding matching pieces in Closet.",
                                primaryLabel = "Back to Closet",
                                onPrimaryClick = onBackClick,
                                iconRes = CoreUiR.drawable.ic_fitfolio_layers,
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(
                                items = uiState.outfits,
                                key = { _, it -> OutfitActionHelper.outfitKey(it) },
                            ) { index, outfit ->
                                val outfitKey = OutfitActionHelper.outfitKey(outfit)
                                StaggeredEntrance(key = outfitKey, index = index) {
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
                                        laneHint = uiState.selectedLane,
                                        swapComparison = uiState.swapComparisonsByOutfitKey[outfitKey],
                                        onRateSwap = onRateSwap?.let { rate -> { better -> rate(outfit, better) } },
                                    )
                                }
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
            cityName = uiState.weatherLocationName,
            presetCities = uiState.presetCities,
            citySearchQuery = uiState.citySearchQuery,
            citySearchResults = uiState.citySearchResults,
            isRefreshingWeather = uiState.isRefreshingWeather,
            isSearchingCity = uiState.isSearchingCity,
            weatherStatusMessage = uiState.weatherStatusMessage,
            onRefreshLiveWeather = onRefreshLiveWeather,
            onSelectPresetCity = onSelectPresetCity,
            onCitySearchQueryChange = onCitySearchQueryChange,
            onSelectSearchedCity = onSelectSearchedCity,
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
