package com.fitfolio.feature.morningfeed

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.SwapOnePieceBottomSheet
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.pressableScale
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@Composable
fun MorningFeedRoute(
    onAddGarment: () -> Unit,
    onOpenWardrobe: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MorningFeedViewModel = hiltViewModel(),
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshEdgeAiCapability()
    }

    MorningFeedScreen(
        uiState = uiState,
        modifier = modifier,
        onAddGarment = onAddGarment,
        onOpenWardrobe = onOpenWardrobe,
        onOpenGarmentDetail = onOpenGarmentDetail,
        onSelectLane = viewModel::selectLane,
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
        onOpenStoreScanner = onOpenStoreScanner,
        onOpenSettings = onOpenSettings,
        onInstantSwapSuggestion = viewModel::onInstantSwapSuggestion,
        onRequestStylingTip = viewModel::requestStylingTip,
        onWildcardQueryChange = viewModel::updateWildcardQuery,
        onApplyWildcardFilter = viewModel::applyWildcardFilter,
        onClearWildcardFilter = viewModel::clearWildcardFilter,
        onRateSwap = viewModel::rateSwap,
    )
}

@Composable
fun MorningFeedScreen(
    uiState: MorningFeedUiState,
    onAddGarment: () -> Unit,
    onOpenWardrobe: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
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
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onInstantSwapSuggestion: ((OutfitCandidate, GarmentSlot, String) -> Unit)? = null,
    onRequestStylingTip: ((OutfitCandidate) -> Unit)? = null,
    onWildcardQueryChange: ((String) -> Unit)? = null,
    onApplyWildcardFilter: (() -> Unit)? = null,
    onClearWildcardFilter: (() -> Unit)? = null,
    onRateSwap: ((OutfitCandidate, Boolean) -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val stats = uiState.stats
            val subtitle = if (stats != null && uiState.totalGarments > 0) {
                val latency = String.format(Locale.US, "%.1f ms", stats.elapsedMs)
                "${uiState.selectedLane.displayName} • ${stats.passed} clean in $latency"
            } else {
                "5 daily lanes • Local wardrobe engine"
            }
            AtelierTopHeader(
                eyebrow = "FITFOLIO",
                title = "Today's Outfits",
                subtitle = subtitle,
                actions = {
                    Surface(
                        onClick = onOpenStoreScanner,
                        shape = CircleShape,
                        color = semantic.bronzeSoft,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .pressableScale(pressedScale = 0.95f),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Buy Check",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                    WeatherPill(
                        weather = uiState.weather,
                        onClick = onOpenWeatherSheet,
                    )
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
            OccasionLaneSelector(
                selectedLane = uiState.selectedLane,
                onSelectLane = onSelectLane,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )

            if (uiState.edgeAiAvailable && onWildcardQueryChange != null && onApplyWildcardFilter != null) {
                EdgeAiWildcardFilterBar(
                    query = uiState.wildcardQuery,
                    isApplying = uiState.isApplyingWildcard,
                    hasActiveFilter = uiState.activeWildcardFilter != null,
                    onQueryChange = onWildcardQueryChange,
                    onApply = onApplyWildcardFilter,
                    onClear = { onClearWildcardFilter?.invoke() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                )
            }

            AtelierNoticeBanner(
                text = uiState.feedbackBanner,
                onDismiss = onDismissBanner,
            )

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierPulseIndicator()
                    }
                }

                uiState.totalGarments == 0 -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "YOUR PRIVATE ATELIER",
                            title = "No garments in your closet yet",
                            body = "Add a few tops, bottoms, and shoes as you wear them — FitFolio evaluates every clean combination locally in under 30ms.",
                            primaryLabel = "Add Garment",
                            onPrimaryClick = onAddGarment,
                            iconRes = CoreUiR.drawable.ic_fitfolio_garment,
                        )
                    }
                }

                uiState.outfits.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = uiState.selectedLane.displayName,
                            title = "No outfits ready for ${uiState.selectedLane.displayName}",
                            body = uiState.emptyReason
                                ?: "Add items to this lane or check laundry status in Closet.",
                            primaryLabel = "Add Garment",
                            onPrimaryClick = onAddGarment,
                            secondaryLabel = "Open Closet",
                            onSecondaryClick = onOpenWardrobe,
                            iconRes = CoreUiR.drawable.ic_fitfolio_sparkles,
                        )
                    }
                }

                else -> {
                    val pagerState = rememberPagerState(
                        initialPage = 0,
                        pageCount = { uiState.outfits.size },
                    )
                    LaunchedEffect(uiState.selectedLane, uiState.outfits.size) {
                        if (pagerState.currentPage >= uiState.outfits.size && uiState.outfits.isNotEmpty()) {
                            pagerState.scrollToPage(0)
                        }
                    }

                    LookbookFeedContent(
                        uiState = uiState,
                        pagerState = pagerState,
                        onWoreThis = onWoreThis,
                        onOpenSwapSheet = onOpenSwapSheet,
                        onOpenNeverPair = onOpenNeverPair,
                        onOpenGarmentDetail = onOpenGarmentDetail,
                        onInstantSwapSuggestion = onInstantSwapSuggestion,
                        onRequestStylingTip = onRequestStylingTip,
                        onRateSwap = onRateSwap,
                    )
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

@Composable
private fun LookbookFeedContent(
    uiState: MorningFeedUiState,
    pagerState: PagerState,
    onWoreThis: (OutfitCandidate) -> Unit,
    onOpenSwapSheet: (OutfitCandidate, GarmentSlot) -> Unit,
    onOpenNeverPair: (OutfitCandidate) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onInstantSwapSuggestion: ((OutfitCandidate, GarmentSlot, String) -> Unit)?,
    onRequestStylingTip: ((OutfitCandidate) -> Unit)?,
    onRateSwap: ((OutfitCandidate, Boolean) -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    val semantic = FitFolioThemeTokens.semantic
    val outfits = uiState.outfits

    LazyColumn(
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Editorial Lookbook Carousel Controls Row
        if (outfits.size > 1) {
            item(key = "lookbook_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LOOK ${pagerState.currentPage + 1} OF ${outfits.size}",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PagerStepButton(
                            enabled = pagerState.currentPage > 0,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                                }
                            },
                            isNext = false,
                        )
                        PagerStepButton(
                            enabled = pagerState.currentPage < outfits.lastIndex,
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(outfits.lastIndex))
                                }
                            },
                            isNext = true,
                        )
                    }
                }
            }
        }

        // Swipeable Hero Lookbook Pager (beyondViewportPageCount = 0 prevents duplicate semantics)
        item(key = "lookbook_pager") {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 0,
                contentPadding = PaddingValues(horizontal = 16.dp),
                pageSpacing = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val outfit = outfits[page]
                val key = MorningFeedViewModel.outfitKey(outfit)
                val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    .absoluteValue
                    .coerceIn(0f, 1f)

                StaggeredEntrance(key = key) {
                    OutfitCandidateCard(
                        outfit = outfit,
                        isFeedbackBusy = uiState.isSubmittingFeedback,
                        onWoreThis = { onWoreThis(outfit) },
                        onSwapOnePiece = { slot -> onOpenSwapSheet(outfit, slot) },
                        onNeverPair = { onOpenNeverPair(outfit) },
                        onGarmentClick = { garment -> onOpenGarmentDetail(garment.id) },
                        swapCandidateLabels = uiState.garmentNamesById,
                        onInstantSwapSuggestion = { slot, swapId ->
                            onInstantSwapSuggestion?.invoke(outfit, slot, swapId)
                                ?: onOpenSwapSheet(outfit, slot)
                        },
                        edgeAiAvailable = uiState.edgeAiAvailable,
                        stylingTip = uiState.stylingTipsByOutfitKey[key],
                        isLoadingStylingTip = uiState.loadingTipOutfitKey == key,
                        onRequestStylingTip = onRequestStylingTip?.let { req -> { req(outfit) } },
                        laneHint = uiState.selectedLane,
                        swapComparison = uiState.swapComparisonsByOutfitKey[key],
                        onRateSwap = onRateSwap?.let { rate -> { better -> rate(outfit, better) } },
                        modifier = Modifier.graphicsLayer {
                            val scale = 1f - (pageOffset * 0.04f)
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - (pageOffset * 0.25f)
                        },
                    )
                }
            }
        }

        // Pagination dots + "Show different look" shuffle row + quick jump look index
        if (outfits.size > 1) {
            item(key = "lookbook_dots") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val visibleDots = outfits.size.coerceAtMost(8)
                        val activeDot = pagerState.currentPage.coerceAtMost(visibleDots - 1)
                        repeat(visibleDots) { index ->
                            val selected = index == activeDot
                            val dotWidth by animateDpAsState(
                                targetValue = if (selected) 20.dp else 6.dp,
                                animationSpec = tween(200),
                                label = "dotW",
                            )
                            val dotColor by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                animationSpec = tween(200),
                                label = "dotColor",
                            )
                            Surface(
                                shape = CircleShape,
                                color = dotColor,
                                modifier = Modifier
                                    .width(dotWidth)
                                    .height(6.dp),
                            ) {}
                        }
                    }

                    Surface(
                        onClick = {
                            val next = (pagerState.currentPage + 1) % outfits.size
                            scope.launch { pagerState.animateScrollToPage(next) }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.pressableScale(pressedScale = 0.96f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_swap),
                                contentDescription = null,
                                tint = semantic.bronzeAccent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Show different look",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    // Horizontal look index jump pills (no duplicate garment name text)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        outfits.forEachIndexed { index, candidate ->
                            val selected = index == pagerState.currentPage
                            Surface(
                                onClick = {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    semantic.studioCard
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.pressableScale(pressedScale = 0.95f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ColorDot(colorBucket = candidate.top.primaryColor, size = 10.dp)
                                    ColorDot(colorBucket = candidate.bottom.primaryColor, size = 10.dp)
                                    Text(
                                        text = "#${index + 1} • ${candidate.score.roundToInt()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PagerStepButton(
    enabled: Boolean,
    onClick: () -> Unit,
    isNext: Boolean,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) semantic.studioCard else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(34.dp)
            .pressableScale(enabled = enabled, pressedScale = 0.9f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isNext) {
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                } else {
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft
                },
                contentDescription = if (isNext) "Next look" else "Previous look",
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun EdgeAiWildcardFilterBar(
    query: String,
    isApplying: Boolean,
    hasActiveFilter: Boolean,
    onQueryChange: (String) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    text = "Edge-AI mood/occasion filter...",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            leadingIcon = {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_sparkles),
                    contentDescription = null,
                    tint = FitFolioThemeTokens.semantic.bronzeAccent,
                    modifier = Modifier.size(16.dp),
                )
            },
            trailingIcon = if (query.isNotEmpty() || hasActiveFilter) {
                {
                    IconButton(onClick = onClear) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear AI filter",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                null
            },
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(
            onClick = onApply,
            enabled = !isApplying && query.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            if (isApplying) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Text("Filter", maxLines = 1)
            }
        }
    }
}
