package com.fitfolio.feature.morningfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.SwapOnePieceBottomSheet
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierLoadingIndicator
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.EditorialPageCounter
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioThemePreferences
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.editorialScrollEdgeBlur
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPanel
import com.fitfolio.feature.morningfeed.agent.MorningFeedBriefingStrip
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@Composable
fun MorningFeedRoute(
    onAddGarment: () -> Unit,
    onOpenWardrobe: () -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MorningFeedViewModel = hiltViewModel(),
    onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenMannequinStudio: (OutfitCandidate) -> Unit = {},
    onOpenCalendar: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val displayStageMode by FitFolioThemePreferences.displayStageMode.collectAsStateWithLifecycle()
    val context = LocalContext.current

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
        onRateOutfit = viewModel::onRateOutfit,
        displayStageMode = displayStageMode,
        onSelectDisplayStageMode = { mode ->
            FitFolioThemePreferences.setDisplayStageMode(context, mode)
        },
        onOpenStudio = onOpenMannequinStudio,
        onToggleFavorite = viewModel::toggleFavorite,
        onOpenCalendar = onOpenCalendar,
        onConstraintRepairQueryChange = viewModel::updateConstraintRepairQuery,
        onSubmitConstraintRepair = viewModel::submitConstraintRepair,
        onAnchorConstraintRepair = viewModel::anchorConstraintRepairToOutfit,
        onDismissConstraintRepair = viewModel::dismissConstraintRepair,
        onSaveRepairRule = viewModel::saveRepairTasteRule,
        onRunLaundryUnblockCheck = viewModel::runLaundryUnblockCheck,
        onMarkBriefingClean = viewModel::markBriefingGarmentsClean,
        onResolveWeatherBriefingOutfit = viewModel::resolveWeatherBriefingOutfit,
        onUpdateWeatherBriefingPlan = viewModel::applyWeatherBriefingToPlan,
        onDismissBriefing = viewModel::dismissAgentBriefing,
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
    @Suppress("UNUSED_PARAMETER") onOpenStoreScanner: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onInstantSwapSuggestion: ((OutfitCandidate, GarmentSlot, String) -> Unit)? = null,
    onRequestStylingTip: ((OutfitCandidate) -> Unit)? = null,
    onWildcardQueryChange: ((String) -> Unit)? = null,
    onApplyWildcardFilter: (() -> Unit)? = null,
    onClearWildcardFilter: (() -> Unit)? = null,
    onRateSwap: ((OutfitCandidate, Boolean) -> Unit)? = null,
    onRateOutfit: ((OutfitCandidate, OutfitRatingLevel) -> Unit)? = null,
    displayStageMode: DisplayStageMode = DisplayStageMode.FLAT_LAY,
    onSelectDisplayStageMode: ((DisplayStageMode) -> Unit)? = null,
    onOpenStudio: ((OutfitCandidate) -> Unit)? = null,
    onToggleFavorite: ((OutfitCandidate) -> Unit)? = null,
    onOpenCalendar: (() -> Unit)? = null,
    onConstraintRepairQueryChange: ((String) -> Unit)? = null,
    onSubmitConstraintRepair: ((OutfitCandidate?) -> Unit)? = null,
    onAnchorConstraintRepair: ((OutfitCandidate?) -> Unit)? = null,
    onDismissConstraintRepair: (() -> Unit)? = null,
    onSaveRepairRule: (() -> Unit)? = null,
    onRunLaundryUnblockCheck: (() -> Unit)? = null,
    onMarkBriefingClean: ((AgentBriefing) -> Unit)? = null,
    onResolveWeatherBriefingOutfit: ((AgentBriefing) -> OutfitCandidate?)? = null,
    onUpdateWeatherBriefingPlan: ((AgentBriefing) -> Unit)? = null,
    onDismissBriefing: ((AgentBriefing) -> Unit)? = null,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxHeadlineScrollPx = remember(density) { with(density) { 72.dp.toPx() }.coerceAtLeast(1f) }
    val feedListState = rememberLazyListState()
    val hasFeedContent = !uiState.isLoading && uiState.totalGarments > 0 && uiState.outfits.isNotEmpty()
    val headlineScrollFraction by remember(feedListState, hasFeedContent, maxHeadlineScrollPx) {
        derivedStateOf {
            if (!hasFeedContent) {
                0f
            } else if (feedListState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (feedListState.firstVisibleItemScrollOffset / maxHeadlineScrollPx).coerceIn(0f, 1f)
            }
        }
    }
    val showWildcardToggle = uiState.edgeAiAvailable &&
        onWildcardQueryChange != null &&
        onApplyWildcardFilter != null
    var showWildcardDrawer by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val headerTypography = MaterialTheme.typography.copy(
                bodySmall = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
            MaterialTheme(typography = headerTypography) {
                AtelierTopHeader(
                    eyebrow = if (uiState.totalGarments > 0) {
                        "TODAY · ${uiState.selectedLane.displayName.uppercase()}"
                    } else {
                        "TODAY"
                    },
                    title = "Today's Outfits",
                    headlineScrollFraction = headlineScrollFraction,
                    actions = {
                        WeatherPill(
                            weather = uiState.weather,
                            onClick = onOpenWeatherSheet,
                        )
                        if (onOpenCalendar != null) {
                            Surface(
                                onClick = onOpenCalendar,
                                shape = CircleShape,
                                color = semantic.studioCard,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                ),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("morning_feed_calendar_button")
                                    .pressableScale(pressedScale = 0.92f),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_calendar),
                                        contentDescription = "Outfit Calendar",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = onOpenSettings,
                            shape = CircleShape,
                            color = semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .size(40.dp)
                                .pressableScale(pressedScale = 0.92f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_settings),
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isWildcardActive = showWildcardDrawer || uiState.activeWildcardFilter != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showWildcardToggle) {
                    Surface(
                        selected = isWildcardActive,
                        onClick = { showWildcardDrawer = !showWildcardDrawer },
                        shape = CircleShape,
                        color = if (isWildcardActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            semantic.studioCard
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isWildcardActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            },
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .size(40.dp)
                            .pressableScale(pressedScale = 0.95f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_search),
                                contentDescription = "Context filter",
                                tint = if (isWildcardActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    semantic.bronzeAccent
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                    modifier = Modifier.weight(1f),
                )
            }

            if (uiState.edgeAiAvailable && onWildcardQueryChange != null && onApplyWildcardFilter != null) {
                AnimatedVisibility(
                    visible = showWildcardDrawer || uiState.activeWildcardFilter != null,
                    enter = fadeIn(tween(180)) + expandVertically(),
                    exit = fadeOut(tween(150)) + shrinkVertically(),
                ) {
                    EdgeAiWildcardFilterBar(
                        query = uiState.wildcardQuery,
                        isApplying = uiState.isApplyingWildcard,
                        hasActiveFilter = uiState.activeWildcardFilter != null,
                        onQueryChange = onWildcardQueryChange,
                        onApply = onApplyWildcardFilter,
                        onClear = {
                            showWildcardDrawer = false
                            onClearWildcardFilter?.invoke()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }

            AtelierNoticeBanner(
                text = uiState.feedbackBanner,
                onDismiss = onDismissBanner,
            )

            when {
                uiState.isLoading -> {
                    LookbookLoadingSkeleton(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("morning_feed_loading_skeleton"),
                    )
                }

                uiState.totalGarments == 0 -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        AtelierEmptyState(
                            eyebrow = "CLOSET",
                            title = "No garments in your closet yet",
                            body = "Add tops, bottoms, and shoes as you wear them — FitFolio evaluates clean combinations locally.",
                            primaryLabel = "Add Garment",
                            onPrimaryClick = onAddGarment,
                            iconRes = CoreUiR.drawable.ic_fitfolio_garment,
                        )
                    }
                }

                uiState.outfits.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        uiState.pendingBriefings.forEach { briefing ->
                            FeedBriefingItem(
                                briefing = briefing,
                                isBusy = uiState.isSubmittingFeedback,
                                onOpenStudio = onOpenStudio,
                                onResolveWeatherBriefingOutfit = onResolveWeatherBriefingOutfit,
                                onUpdateWeatherBriefingPlan = onUpdateWeatherBriefingPlan,
                                onMarkBriefingClean = onMarkBriefingClean,
                                onDismissBriefing = onDismissBriefing,
                            )
                        }
                        if (onSubmitConstraintRepair != null || onRunLaundryUnblockCheck != null || uiState.activeRepairPlan != null) {
                            FeedConstraintRepairItem(
                                uiState = uiState,
                                anchorOutfit = null,
                                onOpenStudio = onOpenStudio,
                                onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                                onSubmitConstraintRepair = onSubmitConstraintRepair,
                                onDismissConstraintRepair = onDismissConstraintRepair,
                                onSaveRepairRule = onSaveRepairRule,
                                onRunLaundryUnblockCheck = onRunLaundryUnblockCheck,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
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
                                iconRes = CoreUiR.drawable.ic_fitfolio_layers,
                            )
                        }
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
                        listState = feedListState,
                        scrollFraction = headlineScrollFraction,
                        pagerState = pagerState,
                        displayStageMode = displayStageMode,
                        onSelectDisplayStageMode = onSelectDisplayStageMode,
                        onOpenStudio = onOpenStudio,
                        onWoreThis = onWoreThis,
                        onOpenSwapSheet = onOpenSwapSheet,
                        onOpenNeverPair = onOpenNeverPair,
                        onOpenGarmentDetail = onOpenGarmentDetail,
                        onInstantSwapSuggestion = onInstantSwapSuggestion,
                        onRequestStylingTip = onRequestStylingTip,
                        onRateSwap = onRateSwap,
                        onRateOutfit = onRateOutfit,
                        onToggleFavorite = onToggleFavorite,
                        onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                        onSubmitConstraintRepair = onSubmitConstraintRepair,
                        onAnchorConstraintRepair = { outfit ->
                            onAnchorConstraintRepair?.invoke(outfit)
                            scope.launch { feedListState.animateScrollToItem(0) }
                        },
                        onDismissConstraintRepair = onDismissConstraintRepair,
                        onSaveRepairRule = onSaveRepairRule,
                        onRunLaundryUnblockCheck = onRunLaundryUnblockCheck,
                        onMarkBriefingClean = onMarkBriefingClean,
                        onResolveWeatherBriefingOutfit = onResolveWeatherBriefingOutfit,
                        onUpdateWeatherBriefingPlan = onUpdateWeatherBriefingPlan,
                        onDismissBriefing = onDismissBriefing,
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
                AtelierHaptics.confirm(view)
                onConfirmSwap(swapState.originalOutfit, swapState.slot, replacement)
            },
            onDismiss = onDismissSwapSheet,
        )
    }

    uiState.neverPairTarget?.let { outfit ->
        NeverPairDialog(
            outfit = outfit,
            onConfirmNeverPair = { id1, id2 ->
                AtelierHaptics.reject(view)
                onConfirmNeverPair(outfit, id1, id2)
            },
            onDismiss = onDismissNeverPair,
        )
    }
}

@Composable
private fun LookbookFeedContent(
    uiState: MorningFeedUiState,
    listState: LazyListState,
    scrollFraction: Float,
    pagerState: PagerState,
    displayStageMode: DisplayStageMode,
    onSelectDisplayStageMode: ((DisplayStageMode) -> Unit)?,
    onOpenStudio: ((OutfitCandidate) -> Unit)?,
    onWoreThis: (OutfitCandidate) -> Unit,
    onOpenSwapSheet: (OutfitCandidate, GarmentSlot) -> Unit,
    onOpenNeverPair: (OutfitCandidate) -> Unit,
    onOpenGarmentDetail: (String) -> Unit,
    onInstantSwapSuggestion: ((OutfitCandidate, GarmentSlot, String) -> Unit)?,
    onRequestStylingTip: ((OutfitCandidate) -> Unit)?,
    onRateSwap: ((OutfitCandidate, Boolean) -> Unit)?,
    onRateOutfit: ((OutfitCandidate, OutfitRatingLevel) -> Unit)?,
    onToggleFavorite: ((OutfitCandidate) -> Unit)?,
    onConstraintRepairQueryChange: ((String) -> Unit)? = null,
    onSubmitConstraintRepair: ((OutfitCandidate?) -> Unit)? = null,
    onAnchorConstraintRepair: ((OutfitCandidate) -> Unit)? = null,
    onDismissConstraintRepair: (() -> Unit)? = null,
    onSaveRepairRule: (() -> Unit)? = null,
    onRunLaundryUnblockCheck: (() -> Unit)? = null,
    onMarkBriefingClean: ((AgentBriefing) -> Unit)? = null,
    onResolveWeatherBriefingOutfit: ((AgentBriefing) -> OutfitCandidate?)? = null,
    onUpdateWeatherBriefingPlan: ((AgentBriefing) -> Unit)? = null,
    onDismissBriefing: ((AgentBriefing) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val outfits = uiState.outfits

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 2.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxSize()
            .editorialScrollEdgeBlur(
                enabled = true,
                scrollProgress = scrollFraction,
                topBlurRadius = 10.dp,
                bottomBlurRadius = 0.dp,
                edgeFraction = 0.08f,
            ),
    ) {
        if (uiState.pendingBriefings.isNotEmpty()) {
            items(
                items = uiState.pendingBriefings,
                key = { briefing -> "briefing_${briefing.id}" },
            ) { briefing ->
                FeedBriefingItem(
                    briefing = briefing,
                    isBusy = uiState.isSubmittingFeedback,
                    onOpenStudio = onOpenStudio,
                    onResolveWeatherBriefingOutfit = onResolveWeatherBriefingOutfit,
                    onUpdateWeatherBriefingPlan = onUpdateWeatherBriefingPlan,
                    onMarkBriefingClean = onMarkBriefingClean,
                    onDismissBriefing = onDismissBriefing,
                )
            }
        }

        if (onSubmitConstraintRepair != null || onRunLaundryUnblockCheck != null || uiState.activeRepairPlan != null) {
            item(key = "constraint_repair_panel") {
                FeedConstraintRepairItem(
                    uiState = uiState,
                    anchorOutfit = outfits.getOrNull(pagerState.currentPage),
                    onOpenStudio = onOpenStudio,
                    onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                    onSubmitConstraintRepair = onSubmitConstraintRepair,
                    onDismissConstraintRepair = onDismissConstraintRepair,
                    onSaveRepairRule = onSaveRepairRule,
                    onRunLaundryUnblockCheck = onRunLaundryUnblockCheck,
                )
            }
        }

        // Editorial Lookbook Carousel Controls Row (Stage toggle + look pagination)
        item(key = "lookbook_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (outfits.size > 1) {
                    EditorialRollingCounter(
                        prefix = "LOOK ",
                        value = pagerState.currentPage + 1,
                        suffix = " OF ${outfits.size}",
                        style = FitFolioEditorialText.eyebrow.copy(fontFeatureSettings = "tnum"),
                        color = semantic.bronzeAccent,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 6.dp)
                            .testTag("lookbook_counter"),
                    )
                } else {
                    Text(
                        text = "LOOK 01",
                        style = FitFolioEditorialText.eyebrow.copy(fontFeatureSettings = "tnum"),
                        color = semantic.bronzeAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 6.dp),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DisplayStageModeSegmentedToggle(
                        selectedMode = displayStageMode,
                        onSelectMode = { mode ->
                            AtelierHaptics.segmentTick(view)
                            onSelectDisplayStageMode?.invoke(mode)
                        },
                        modifier = Modifier.width(186.dp),
                    )
                    if (outfits.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PagerStepButton(
                                enabled = pagerState.currentPage > 0,
                                onClick = {
                                    AtelierHaptics.segmentTick(view)
                                    scope.launch {
                                        pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                                    }
                                },
                                isNext = false,
                            )
                            PagerStepButton(
                                enabled = pagerState.currentPage < outfits.lastIndex,
                                onClick = {
                                    AtelierHaptics.segmentTick(view)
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
        }

        // Swipeable Full-Bleed Lookbook Pager (beyondViewportPageCount = 0 prevents duplicate semantics)
        item(key = "lookbook_pager") {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 0,
                contentPadding = PaddingValues(horizontal = 0.dp),
                pageSpacing = 16.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val outfit = outfits[page]
                val key = MorningFeedViewModel.outfitKey(outfit)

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
                        currentRating = uiState.ratedOutfitsByKey[key],
                        onRateOutfit = onRateOutfit?.let { rate -> { level -> rate(outfit, level) } },
                        displayStageMode = displayStageMode,
                        onOpenStudio = onOpenStudio?.let { open -> { open(outfit) } },
                        isFavorite = key in uiState.favoriteOutfitKeys,
                        onToggleFavorite = onToggleFavorite,
                        isPlannedForToday = key == uiState.plannedForTodayKey,
                        enableSharedGarments = true,
                        sharedKeyPrefix = "garment_hero",
                        onFixWithAgent = onAnchorConstraintRepair?.let { anchor -> { anchor(outfit) } },
                        modifier = Modifier.graphicsLayer {
                            if (!prefersReducedMotion) {
                                val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                val absOffset = pageOffset.absoluteValue.coerceIn(0f, 1f)
                                val scale = 1f - (absOffset * 0.04f)
                                scaleX = scale
                                scaleY = scale
                                alpha = 1f - (absOffset * 0.20f)
                            }
                        },
                    )
                }
            }
        }

        // Calm tabular lookbook pagination counter below the spread
        if (outfits.size > 1) {
            item(key = "lookbook_page_counter") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    EditorialPageCounter(
                        pageCount = outfits.size,
                        currentPage = pagerState.currentPage,
                        currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                        modifier = Modifier.testTag("lookbook_page_counter"),
                    )
                }
            }
        }
    }
}

@Composable
private fun LookbookLoadingSkeleton(
    modifier: Modifier = Modifier,
) {
    val semantic = FitFolioThemeTokens.semantic
    Column(
        modifier = modifier.padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AtelierShimmerSurface(
                cornerRadius = 12.dp,
                modifier = Modifier
                    .width(94.dp)
                    .height(14.dp),
            )
            AtelierShimmerSurface(
                cornerRadius = 14.dp,
                modifier = Modifier
                    .width(136.dp)
                    .height(32.dp),
            )
        }

        AtelierStudioCard(
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = semantic.studioCard,
            cornerRadius = 24.dp,
            shadowElevation = 2.dp,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AtelierShimmerSurface(
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .width(148.dp)
                            .height(24.dp),
                    )
                    AtelierShimmerSurface(
                        cornerRadius = 18.dp,
                        modifier = Modifier.size(36.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AtelierShimmerSurface(
                        cornerRadius = 18.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                    AtelierPulseIndicator(size = 80.dp)
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AtelierShimmerSurface(
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(26.dp),
                    )
                    AtelierShimmerSurface(
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .height(14.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AtelierShimmerSurface(
                        cornerRadius = 14.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    )
                    AtelierShimmerSurface(
                        cornerRadius = 14.dp,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp),
                    )
                    AtelierShimmerSurface(
                        cornerRadius = 18.dp,
                        modifier = Modifier.size(48.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DisplayStageModeSegmentedToggle(
    selectedMode: DisplayStageMode,
    onSelectMode: (DisplayStageMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = DisplayStageMode.entries
    EditorialUnderlinedTabs(
        options = entries.map { it.label },
        selectedIndex = entries.indexOf(selectedMode).coerceAtLeast(0),
        onSelectIndex = { index ->
            entries.getOrNull(index)?.let(onSelectMode)
        },
        optionTestTag = { index -> "display_stage_mode_${entries[index].name}" },
        modifier = modifier.testTag("display_stage_mode_toggle"),
    )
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
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 0.65f else 0.45f),
        ),
        shadowElevation = if (enabled) 1.dp else 0.dp,
        modifier = Modifier
            .size(34.dp)
            .pressableScale(enabled = enabled, pressedScale = 0.9f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(
                    if (isNext) {
                        CoreUiR.drawable.ic_fitfolio_chevron_right
                    } else {
                        CoreUiR.drawable.ic_fitfolio_chevron_left
                    },
                ),
                contentDescription = if (isNext) "Next look" else "Previous look",
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(16.dp),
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
    val view = LocalView.current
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
                    text = "Mood or occasion filter...",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = {
                Icon(
                    painter = painterResource(CoreUiR.drawable.ic_fitfolio_search),
                    contentDescription = null,
                    tint = FitFolioThemeTokens.semantic.bronzeAccent,
                    modifier = Modifier.size(16.dp),
                )
            },
            trailingIcon = if (query.isNotEmpty() || hasActiveFilter) {
                {
                    IconButton(onClick = onClear) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_close),
                            contentDescription = "Clear filter",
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
            onClick = {
                AtelierHaptics.confirm(view)
                onApply()
            },
            enabled = !isApplying && query.isNotBlank(),
            shape = RoundedCornerShape(14.dp),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 1.dp,
                pressedElevation = 0.dp,
            ),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .pressableScale(enabled = !isApplying && query.isNotBlank()),
        ) {
            if (isApplying) {
                AtelierLoadingIndicator(
                    modifier = Modifier
                        .size(20.dp)
                        .testTag("morning_feed_wildcard_loading"),
                    color = LocalContentColor.current,
                )
            } else {
                Text("Filter", maxLines = 1)
            }
        }
    }
}

@Composable
private fun FeedBriefingItem(
    briefing: AgentBriefing,
    isBusy: Boolean,
    onOpenStudio: ((OutfitCandidate) -> Unit)?,
    onResolveWeatherBriefingOutfit: ((AgentBriefing) -> OutfitCandidate?)?,
    onUpdateWeatherBriefingPlan: ((AgentBriefing) -> Unit)?,
    onMarkBriefingClean: ((AgentBriefing) -> Unit)?,
    onDismissBriefing: ((AgentBriefing) -> Unit)?,
) {
    MorningFeedBriefingStrip(
        briefing = briefing,
        isBusy = isBusy,
        onDismiss = { onDismissBriefing?.invoke(briefing) },
        onApplyWeatherInStudio = if (briefing.type == AgentBriefingType.WEATHER_SHIFT_ALERT &&
            onOpenStudio != null &&
            onResolveWeatherBriefingOutfit != null
        ) {
            {
                onResolveWeatherBriefingOutfit(briefing)?.let(onOpenStudio)
            }
        } else {
            null
        },
        onUpdateWeatherPlan = if (briefing.type == AgentBriefingType.WEATHER_SHIFT_ALERT &&
            onUpdateWeatherBriefingPlan != null
        ) {
            { onUpdateWeatherBriefingPlan(briefing) }
        } else {
            null
        },
        onMarkLaundryClean = if (briefing.type == AgentBriefingType.LAUNDRY_UNBLOCK &&
            onMarkBriefingClean != null
        ) {
            { onMarkBriefingClean(briefing) }
        } else {
            null
        },
    )
}

@Composable
private fun FeedConstraintRepairItem(
    uiState: MorningFeedUiState,
    anchorOutfit: OutfitCandidate?,
    onOpenStudio: ((OutfitCandidate) -> Unit)?,
    onConstraintRepairQueryChange: ((String) -> Unit)?,
    onSubmitConstraintRepair: ((OutfitCandidate?) -> Unit)?,
    onDismissConstraintRepair: (() -> Unit)?,
    onSaveRepairRule: (() -> Unit)?,
    onRunLaundryUnblockCheck: (() -> Unit)?,
) {
    ConstraintRepairPanel(
        query = uiState.constraintRepairQuery,
        isRepairing = uiState.isRepairingConstraints,
        activePlan = uiState.activeRepairPlan,
        isRuleSaved = uiState.isRepairRuleSaved,
        anchorLabel = uiState.repairAnchorLabel,
        onQueryChange = { onConstraintRepairQueryChange?.invoke(it) },
        onSubmitRepair = { onSubmitConstraintRepair?.invoke(anchorOutfit) },
        onApplyInStudio = {
            uiState.activeRepairPlan?.proposal?.candidateOutfit?.let { repaired ->
                onOpenStudio?.invoke(repaired)
            }
        },
        onDismissPlan = { onDismissConstraintRepair?.invoke() },
        onSaveRule = onSaveRepairRule,
        showLaundryCheckAction = onRunLaundryUnblockCheck != null,
        isCheckingLaundry = uiState.isCheckingLaundryUnblock,
        onRunLaundryCheck = onRunLaundryUnblockCheck,
    )
}
