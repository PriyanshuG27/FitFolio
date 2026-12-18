package com.fitfolio.feature.morningfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.ui.components.AtelierNoticeBanner
import com.fitfolio.core.ui.components.AtelierStudioCard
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
import com.fitfolio.core.ui.theme.FitFolioMotion
import com.fitfolio.core.ui.theme.FitFolioThemePreferences
import com.fitfolio.core.ui.theme.FitFolioThemeTokens
import com.fitfolio.core.ui.theme.StaggeredEntrance
import com.fitfolio.core.ui.theme.editorialScrollEdgeBlur
import com.fitfolio.core.ui.theme.pressableScale
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.core.ui.theme.withScrollInterpolatedWeight
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPanel
import com.fitfolio.feature.morningfeed.agent.MorningFeedBriefingStrip
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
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
    val mannequinEnabled by FitFolioThemePreferences.mannequinEnabled.collectAsStateWithLifecycle()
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
        mannequinEnabled = mannequinEnabled,
        displayStageMode = if (mannequinEnabled) displayStageMode else DisplayStageMode.FLAT_LAY,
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
    mannequinEnabled: Boolean = false,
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
    val hasConstraintRepairControls = onSubmitConstraintRepair != null ||
        onRunLaundryUnblockCheck != null ||
        uiState.activeRepairPlan != null
    var showWildcardDrawer by rememberSaveable { mutableStateOf(false) }
    var showRepairDrawer by rememberSaveable { mutableStateOf(false) }
    val isRepairExpanded = showRepairDrawer ||
        uiState.activeRepairPlan != null ||
        uiState.isRepairingConstraints ||
        uiState.isCheckingLaundryUnblock ||
        uiState.constraintRepairQuery.isNotBlank() ||
        uiState.repairAnchorLabel != null
    val effectiveStageMode = if (mannequinEnabled) displayStageMode else DisplayStageMode.FLAT_LAY

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val headerTypography = MaterialTheme.typography.copy(
                bodySmall = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            )
            MaterialTheme(typography = headerTypography) {
                CompactTodayHeader(
                    eyebrow = if (uiState.totalGarments > 0) {
                        "TODAY · ${uiState.selectedLane.displayName.uppercase()}"
                    } else {
                        "TODAY"
                    },
                    title = "Today's Outfits",
                    headlineScrollFraction = headlineScrollFraction,
                    weather = uiState.weather,
                    onOpenWeatherSheet = onOpenWeatherSheet,
                    onOpenCalendar = onOpenCalendar,
                    onOpenSettings = onOpenSettings,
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            .size(36.dp)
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
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                OccasionLaneSelector(
                    selectedLane = uiState.selectedLane,
                    onSelectLane = onSelectLane,
                    modifier = Modifier.weight(1f),
                )
                if (hasConstraintRepairControls) {
                    Surface(
                        selected = isRepairExpanded,
                        onClick = {
                            val next = !isRepairExpanded
                            AtelierHaptics.toggle(view, checked = next)
                            showRepairDrawer = next
                            if (!next) {
                                onDismissConstraintRepair?.invoke()
                            }
                        },
                        shape = CircleShape,
                        color = if (isRepairExpanded) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            semantic.studioCard
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isRepairExpanded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            },
                        ),
                        shadowElevation = if (isRepairExpanded) 1.dp else 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 34.dp)
                            .pressableScale(pressedScale = 0.95f)
                            .testTag("constraint_repair_toggle"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(CoreUiR.drawable.ic_fitfolio_swap),
                                contentDescription = "Tune outfit constraints",
                                tint = if (isRepairExpanded) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    semantic.bronzeAccent
                                },
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Tune",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isRepairExpanded) {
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
                    TodayEmptyEditorialPanel(
                        isEmptyCloset = true,
                        uiState = uiState,
                        isRepairExpanded = isRepairExpanded,
                        hasConstraintRepairControls = hasConstraintRepairControls,
                        onExpandRepair = {
                            AtelierHaptics.toggle(view, checked = true)
                            showRepairDrawer = true
                        },
                        onSelectLane = onSelectLane,
                        onAddGarment = onAddGarment,
                        onOpenWardrobe = onOpenWardrobe,
                        onClearWildcardFilter = onClearWildcardFilter,
                        onOpenStudio = onOpenStudio,
                        onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                        onSubmitConstraintRepair = onSubmitConstraintRepair,
                        onDismissConstraintRepair = onDismissConstraintRepair,
                        onSaveRepairRule = onSaveRepairRule,
                        onRunLaundryUnblockCheck = onRunLaundryUnblockCheck,
                        onResolveWeatherBriefingOutfit = onResolveWeatherBriefingOutfit,
                        onUpdateWeatherBriefingPlan = onUpdateWeatherBriefingPlan,
                        onMarkBriefingClean = onMarkBriefingClean,
                        onDismissBriefing = onDismissBriefing,
                    )
                }

                uiState.outfits.isEmpty() -> {
                    TodayEmptyEditorialPanel(
                        isEmptyCloset = false,
                        uiState = uiState,
                        isRepairExpanded = isRepairExpanded,
                        hasConstraintRepairControls = hasConstraintRepairControls,
                        onExpandRepair = {
                            AtelierHaptics.toggle(view, checked = true)
                            showRepairDrawer = true
                        },
                        onSelectLane = onSelectLane,
                        onAddGarment = onAddGarment,
                        onOpenWardrobe = onOpenWardrobe,
                        onClearWildcardFilter = onClearWildcardFilter,
                        onOpenStudio = onOpenStudio,
                        onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                        onSubmitConstraintRepair = onSubmitConstraintRepair,
                        onDismissConstraintRepair = onDismissConstraintRepair,
                        onSaveRepairRule = onSaveRepairRule,
                        onRunLaundryUnblockCheck = onRunLaundryUnblockCheck,
                        onResolveWeatherBriefingOutfit = onResolveWeatherBriefingOutfit,
                        onUpdateWeatherBriefingPlan = onUpdateWeatherBriefingPlan,
                        onMarkBriefingClean = onMarkBriefingClean,
                        onDismissBriefing = onDismissBriefing,
                    )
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
                        mannequinEnabled = mannequinEnabled,
                        displayStageMode = effectiveStageMode,
                        isRepairExpanded = isRepairExpanded,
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
                        isRefreshing = uiState.isRefreshingWeather,
                        onRefreshFeed = onRefreshLiveWeather,
                        onConstraintRepairQueryChange = onConstraintRepairQueryChange,
                        onSubmitConstraintRepair = onSubmitConstraintRepair,
                        onAnchorConstraintRepair = { outfit ->
                            showRepairDrawer = true
                            AtelierHaptics.segmentTick(view)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LookbookFeedContent(
    uiState: MorningFeedUiState,
    listState: LazyListState,
    scrollFraction: Float,
    pagerState: PagerState,
    mannequinEnabled: Boolean,
    displayStageMode: DisplayStageMode,
    isRepairExpanded: Boolean,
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
    isRefreshing: Boolean = false,
    onRefreshFeed: (() -> Unit)? = null,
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
    val pullState = rememberPullToRefreshState()

    // Detent haptic on swipe page settle + elastic boundary feedback
    if (outfits.size > 1) {
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    AtelierHaptics.segmentTick(view)
                }
        }
        LaunchedEffect(pagerState, outfits.size) {
            var hitBoundary = false
            snapshotFlow {
                val atStartEdge = pagerState.currentPage == 0 && pagerState.currentPageOffsetFraction < -0.02f
                val atEndEdge = pagerState.currentPage == outfits.lastIndex && pagerState.currentPageOffsetFraction > 0.02f
                atStartEdge || atEndEdge
            }
                .distinctUntilChanged()
                .collect { atEdge ->
                    if (atEdge && !hitBoundary && !prefersReducedMotion) {
                        AtelierHaptics.gestureEnd(view)
                    }
                    hitBoundary = atEdge
                }
        }
    }

    if (onRefreshFeed != null) {
        LaunchedEffect(pullState, prefersReducedMotion) {
            var armed = false
            snapshotFlow { pullState.distanceFraction >= 1f }
                .distinctUntilChanged()
                .collect { crossed ->
                    if (crossed && !armed && !prefersReducedMotion) {
                        AtelierHaptics.gestureStart(view)
                    }
                    armed = crossed
                }
        }
        var wasRefreshing by remember { mutableStateOf(false) }
        LaunchedEffect(isRefreshing) {
            if (wasRefreshing && !isRefreshing) {
                AtelierHaptics.confirm(view)
            }
            wasRefreshing = isRefreshing
        }
    }

    val listContent: @Composable () -> Unit = {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 2.dp, bottom = 124.dp),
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

        if (isRepairExpanded && (onSubmitConstraintRepair != null || onRunLaundryUnblockCheck != null || uiState.activeRepairPlan != null)) {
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
                    if (mannequinEnabled && onSelectDisplayStageMode != null) {
                        DisplayStageModeSegmentedToggle(
                            selectedMode = displayStageMode,
                            onSelectMode = { mode ->
                                AtelierHaptics.segmentTick(view)
                                onSelectDisplayStageMode.invoke(mode)
                            },
                            modifier = Modifier.width(186.dp),
                        )
                    }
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
                val pageOffsetProvider = {
                    (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                }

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
                    showStageStudioBadge = mannequinEnabled,
                    isFavorite = key in uiState.favoriteOutfitKeys,
                    onToggleFavorite = onToggleFavorite,
                    isPlannedForToday = key == uiState.plannedForTodayKey,
                    enableSharedGarments = true,
                    sharedKeyPrefix = "garment_hero",
                    onFixWithAgent = onAnchorConstraintRepair?.let { anchor -> { anchor(outfit) } },
                    pagerOffsetFractionProvider = pageOffsetProvider,
                    modifier = Modifier.graphicsLayer {
                        if (!prefersReducedMotion) {
                            val pageOffset = pageOffsetProvider()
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

    if (onRefreshFeed != null) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefreshFeed,
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            listContent()
        }
    } else {
        listContent()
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
    val prefersReducedMotion = rememberPrefersReducedMotion()
    val scope = rememberCoroutineScope()
    val arrowNudgeDp = remember { Animatable(0f) }

    Surface(
        onClick = {
            if (!prefersReducedMotion) {
                scope.launch {
                    arrowNudgeDp.snapTo(if (isNext) 2.5f else -2.5f)
                    arrowNudgeDp.animateTo(0f, FitFolioMotion.MagneticSpring)
                }
            }
            onClick()
        },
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
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer {
                        translationX = arrowNudgeDp.value.dp.toPx()
                    },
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

@Composable
private fun TodayEmptyEditorialPanel(
    isEmptyCloset: Boolean,
    uiState: MorningFeedUiState,
    isRepairExpanded: Boolean,
    hasConstraintRepairControls: Boolean,
    onExpandRepair: () -> Unit,
    onSelectLane: (OccasionLane) -> Unit,
    onAddGarment: () -> Unit,
    onOpenWardrobe: () -> Unit,
    onClearWildcardFilter: (() -> Unit)?,
    onOpenStudio: ((OutfitCandidate) -> Unit)?,
    onConstraintRepairQueryChange: ((String) -> Unit)?,
    onSubmitConstraintRepair: ((OutfitCandidate?) -> Unit)?,
    onDismissConstraintRepair: (() -> Unit)?,
    onSaveRepairRule: (() -> Unit)?,
    onRunLaundryUnblockCheck: (() -> Unit)?,
    onResolveWeatherBriefingOutfit: ((AgentBriefing) -> OutfitCandidate?)?,
    onUpdateWeatherBriefingPlan: ((AgentBriefing) -> Unit)?,
    onMarkBriefingClean: ((AgentBriefing) -> Unit)?,
    onDismissBriefing: ((AgentBriefing) -> Unit)?,
) {
    val semantic = FitFolioThemeTokens.semantic
    val view = LocalView.current
    val readyLanes = remember(uiState.readyOutfitsByLane) {
        uiState.readyOutfitsByLane.entries
            .filter { it.value > 0 }
            .sortedWith(
                compareByDescending<Map.Entry<OccasionLane, Int>> { it.value }
                    .thenBy { it.key.displayName },
            )
    }

    val eyebrow = if (isEmptyCloset) "CLOSET" else uiState.selectedLane.displayName.uppercase()
    val statusBadge = when {
        isEmptyCloset -> "EMPTY CLOSET"
        uiState.activeWildcardFilter != null -> "FILTERED"
        else -> "0 READY"
    }
    val title = if (isEmptyCloset) {
        "No garments in your closet yet"
    } else {
        "No outfits ready for ${uiState.selectedLane.displayName}"
    }
    val body = if (isEmptyCloset) {
        "Add tops, bottoms, and shoes as you wear them — Fitfolio evaluates clean combinations locally."
    } else {
        uiState.emptyReason ?: "Add items to this lane or check laundry status in Closet."
    }
    val iconRes = if (isEmptyCloset) {
        CoreUiR.drawable.ic_fitfolio_garment
    } else {
        CoreUiR.drawable.ic_fitfolio_layers
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        if (!isEmptyCloset) {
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
            if (isRepairExpanded && hasConstraintRepairControls) {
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
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StaggeredEntrance(
                key = "${uiState.selectedLane.name}_empty_hero",
                index = 0,
            ) {
            AtelierStudioCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("today_empty_hero_card"),
                containerColor = semantic.studioCard,
                cornerRadius = 24.dp,
                shadowElevation = 2.dp,
                contentPadding = PaddingValues(20.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = semantic.cutoutStage,
                                border = BorderStroke(1.dp, semantic.cutoutBorder),
                                shadowElevation = 0.dp,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(iconRes),
                                        contentDescription = null,
                                        tint = semantic.bronzeAccent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = eyebrow,
                                style = FitFolioEditorialText.eyebrow,
                                color = semantic.bronzeAccent,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = semantic.cutoutStage,
                            border = BorderStroke(1.dp, semantic.cutoutBorder),
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = statusBadge,
                                style = FitFolioEditorialText.tabularSpec,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = title,
                        style = FitFolioEditorialText.lookTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onAddGarment,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 46.dp)
                                .pressableScale(),
                        ) {
                            Text("Add Garment", style = MaterialTheme.typography.labelLarge)
                        }
                        if (!isEmptyCloset) {
                            OutlinedButton(
                                onClick = onOpenWardrobe,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 46.dp)
                                    .pressableScale(),
                            ) {
                                Text("Open Closet", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    val showQuickActions = !isEmptyCloset && (
                        (uiState.activeWildcardFilter != null && onClearWildcardFilter != null) ||
                            (uiState.hasLaundryItems && onRunLaundryUnblockCheck != null) ||
                            (!isRepairExpanded && onSubmitConstraintRepair != null)
                        )
                    if (showQuickActions) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (uiState.activeWildcardFilter != null && onClearWildcardFilter != null) {
                                EmptyRecoveryPill(
                                    label = "Clear Filter",
                                    iconRes = CoreUiR.drawable.ic_fitfolio_close,
                                    onClick = onClearWildcardFilter,
                                )
                            }
                            if (uiState.hasLaundryItems && onRunLaundryUnblockCheck != null) {
                                EmptyRecoveryPill(
                                    label = "Check Laundry",
                                    iconRes = CoreUiR.drawable.ic_fitfolio_laundry,
                                    onClick = {
                                        AtelierHaptics.segmentTick(view)
                                        onRunLaundryUnblockCheck()
                                    },
                                )
                            }
                            if (!isRepairExpanded && onSubmitConstraintRepair != null) {
                                EmptyRecoveryPill(
                                    label = "Tune Constraints",
                                    iconRes = CoreUiR.drawable.ic_fitfolio_swap,
                                    onClick = onExpandRepair,
                                )
                            }
                        }
                    }
                }
            }
            }

            if (!isEmptyCloset && readyLanes.isNotEmpty()) {
                val totalReady = readyLanes.sumOf { it.value }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("today_ready_lanes_section"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "READY RIGHT NOW",
                            style = FitFolioEditorialText.eyebrow,
                            color = semantic.bronzeAccent,
                        )
                        Text(
                            text = "$totalReady ${if (totalReady == 1) "look" else "looks"} available",
                            style = FitFolioEditorialText.tabularSpec,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    readyLanes.forEachIndexed { laneIdx, (lane, count) ->
                        StaggeredEntrance(
                            key = "${uiState.selectedLane.name}_switch_${lane.name}",
                            index = laneIdx + 1,
                        ) {
                        Surface(
                            onClick = {
                                AtelierHaptics.segmentTick(view)
                                onSelectLane(lane)
                            },
                            shape = RoundedCornerShape(18.dp),
                            color = semantic.studioCard,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            ),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressableScale(pressedScale = 0.985f)
                                .testTag("empty_lane_switch_${lane.name}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = semantic.cutoutStage,
                                    border = BorderStroke(1.dp, semantic.cutoutBorder),
                                    shadowElevation = 0.dp,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_layers),
                                            contentDescription = null,
                                            tint = semantic.bronzeAccent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = lane.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "$count ${if (count == 1) "complete outfit" else "complete outfits"} ready today",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = semantic.bronzeAccent.copy(alpha = 0.14f),
                                    shadowElevation = 0.dp,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "View",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = semantic.bronzeAccent,
                                        )
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_chevron_right),
                                            contentDescription = null,
                                            tint = semantic.bronzeAccent,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "HOW TODAY CURATES",
                        style = FitFolioEditorialText.eyebrow,
                        color = semantic.bronzeAccent,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    AtelierStudioCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = semantic.cutoutStage,
                        cornerRadius = 20.dp,
                        shadowElevation = 0.dp,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ChecklistGuideRow(
                                stepNumber = "01",
                                text = "Clean Top + Bottom, or a standalone One-Piece",
                            )
                            ChecklistGuideRow(
                                stepNumber = "02",
                                text = "Clean Footwear matched to today's weather",
                            )
                            ChecklistGuideRow(
                                stepNumber = "03",
                                text = if (isEmptyCloset) {
                                    "Tag garments with the lanes you wear them for"
                                } else {
                                    "Include the ${uiState.selectedLane.displayName} lane on pieces in Closet"
                                },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(104.dp))
        }
    }
}

@Composable
private fun EmptyRecoveryPill(
    label: String,
    iconRes: Int,
    onClick: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = semantic.cutoutStage,
        border = BorderStroke(1.dp, semantic.cutoutBorder),
        shadowElevation = 0.dp,
        modifier = Modifier.pressableScale(pressedScale = 0.96f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = semantic.bronzeAccent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ChecklistGuideRow(
    stepNumber: String,
    text: String,
) {
    val semantic = FitFolioThemeTokens.semantic
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stepNumber,
            style = FitFolioEditorialText.tabularSpec,
            fontWeight = FontWeight.SemiBold,
            color = semantic.bronzeAccent,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CompactTodayHeader(
    eyebrow: String,
    title: String,
    headlineScrollFraction: Float,
    weather: WeatherContext,
    onOpenWeatherSheet: () -> Unit,
    onOpenCalendar: (() -> Unit)?,
    onOpenSettings: () -> Unit,
) {
    val semantic = FitFolioThemeTokens.semantic
    val titleStyle = MaterialTheme.typography.headlineMedium
        .withScrollInterpolatedWeight(headlineScrollFraction)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = eyebrow,
                style = FitFolioEditorialText.eyebrow,
                color = semantic.bronzeAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WeatherPill(
                weather = weather,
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
                        .size(36.dp)
                        .testTag("morning_feed_calendar_button")
                        .pressableScale(pressedScale = 0.92f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_fitfolio_calendar),
                            contentDescription = "Outfit Calendar",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(17.dp),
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
                    .size(36.dp)
                    .pressableScale(pressedScale = 0.92f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(CoreUiR.drawable.ic_fitfolio_settings),
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}
