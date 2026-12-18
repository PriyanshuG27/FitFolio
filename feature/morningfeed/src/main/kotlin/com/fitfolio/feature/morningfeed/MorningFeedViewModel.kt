package com.fitfolio.feature.morningfeed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationResult
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.SwapPreference
import com.fitfolio.core.ui.components.SwapSheetState
import com.fitfolio.core.ui.components.SwappedLookPin
import com.fitfolio.core.ui.theme.LookArchetypeNamer
import com.fitfolio.core.weather.OpenMeteoClient
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPlan
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairRequest
import com.fitfolio.feature.morningfeed.agent.MorningFeedConstraintRepairCoordinator
import com.fitfolio.feature.morningfeed.agent.MorningFeedConstraintRepairProvider
import com.fitfolio.feature.morningfeed.agent.TasteRuleMatcher
import com.fitfolio.feature.morningfeed.calendar.CalendarDateUtil
import com.fitfolio.feature.morningfeed.calendar.OutfitSlotResolver
import com.fitfolio.feature.morningfeed.workers.LaundryUnblockEvaluator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject

data class MorningFeedUiState(
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val weather: WeatherContext = WeatherContext(),
    val outfits: List<OutfitCandidate> = emptyList(),
    val readyOutfitsByLane: Map<OccasionLane, Int> = emptyMap(),
    val stats: GenerationStats? = null,
    val totalGarments: Int = 0,
    val totalWoreCount: Int = 0,
    val emptyReason: String? = null,
    val isLoading: Boolean = true,
    val isSubmittingFeedback: Boolean = false,
    val showWeatherSheet: Boolean = false,
    val activeSwapState: SwapSheetState? = null,
    val neverPairTarget: OutfitCandidate? = null,
    val feedbackBanner: String? = null,
    val weatherLocationName: String? = null,
    val presetCities: List<String> = emptyList(),
    val citySearchQuery: String = "",
    val citySearchResults: List<String> = emptyList(),
    val isRefreshingWeather: Boolean = false,
    val isSearchingCity: Boolean = false,
    val weatherStatusMessage: String? = null,
    val garmentNamesById: Map<String, String> = emptyMap(),
    val edgeAiAvailable: Boolean = false,
    val stylingTipsByOutfitKey: Map<String, String> = emptyMap(),
    val loadingTipOutfitKey: String? = null,
    val wildcardQuery: String = "",
    val activeWildcardFilter: WildcardContextResult? = null,
    val isApplyingWildcard: Boolean = false,
    val swapComparisonsByOutfitKey: Map<String, SwappedLookPin> = emptyMap(),
    val ratedOutfitsByKey: Map<String, OutfitRatingLevel> = emptyMap(),
    val plannedForTodayKey: String? = null,
    val plannedForTodayLane: OccasionLane? = null,
    val favoriteOutfitKeys: Set<String> = emptySet(),
    val constraintRepairQuery: String = "",
    val isRepairingConstraints: Boolean = false,
    val activeRepairPlan: ConstraintRepairPlan? = null,
    val repairAnchorLabel: String? = null,
    val isRepairRuleSaved: Boolean = false,
    val isCheckingLaundryUnblock: Boolean = false,
    val hasLaundryItems: Boolean = false,
    val pendingBriefings: List<AgentBriefing> = emptyList(),
    val activeTasteRules: List<TasteRule> = emptyList(),
)

private data class FeedControlsState(
    val selectedLane: OccasionLane,
    val isSubmittingFeedback: Boolean = false,
    val showWeatherSheet: Boolean = false,
    val activeSwapState: SwapSheetState? = null,
    val neverPairTarget: OutfitCandidate? = null,
    val feedbackBanner: String? = null,
    val citySearchQuery: String = "",
    val searchedLocations: List<WeatherLocation> = emptyList(),
    val isRefreshingWeather: Boolean = false,
    val isSearchingCity: Boolean = false,
    val weatherStatusMessage: String? = null,
    val edgeAiAvailable: Boolean = false,
    val stylingTipsByOutfitKey: Map<String, String> = emptyMap(),
    val loadingTipOutfitKey: String? = null,
    val wildcardQuery: String = "",
    val activeWildcardFilter: WildcardContextResult? = null,
    val isApplyingWildcard: Boolean = false,
    val pinnedSwaps: List<SwappedLookPin> = emptyList(),
    val optimisticRatingsByKey: Map<String, OutfitRatingLevel?> = emptyMap(),
    val constraintRepairQuery: String = "",
    val isRepairingConstraints: Boolean = false,
    val activeRepairPlan: ConstraintRepairPlan? = null,
    val repairAnchorOutfit: OutfitCandidate? = null,
    val isRepairRuleSaved: Boolean = false,
    val isCheckingLaundryUnblock: Boolean = false,
)

private data class FeedTasteSnapshot(
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val tasteModel: UserTasteModelState?,
    val recentLogs: List<OutfitLog>,
)

private data class FeedPlanAndFavoritesSnapshot(
    val plannedOutfits: List<PlannedOutfit>,
    val favorites: List<FavoriteOutfit>,
    val pendingBriefings: List<AgentBriefing>,
    val activeTasteRules: List<TasteRule>,
)

private data class FeedClosetSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
    val embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    val tasteModel: UserTasteModelState? = null,
    val persistedRatingsByKey: Map<String, OutfitRatingLevel> = emptyMap(),
    val plannedOutfits: List<PlannedOutfit> = emptyList(),
    val favorites: List<FavoriteOutfit> = emptyList(),
    val pendingBriefings: List<AgentBriefing> = emptyList(),
    val activeTasteRules: List<TasteRule> = emptyList(),
)

@HiltViewModel
class MorningFeedViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
    initialLane: OccasionLane,
    private val weatherRepository: WeatherRepository? = null,
    private val neuralScorer: NeuralCompatibilityScorer? = null,
    private val edgeAiAdvisor: EdgeAiAdvisor? = null,
    private val timeZone: TimeZone = TimeZone.getDefault(),
    constraintRepairProviders: Set<MorningFeedConstraintRepairProvider> = emptySet(),
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        weatherRepository: WeatherRepository,
        neuralScorer: NeuralCompatibilityScorer,
        edgeAiAdvisor: EdgeAiAdvisor,
        constraintRepairProviders: Set<@JvmSuppressWildcards MorningFeedConstraintRepairProvider>,
    ) : this(
        repository = repository,
        scoringEngine = OutfitScoringEngine.Default,
        clockMs = System::currentTimeMillis,
        initialLane = defaultLaneForTime(System.currentTimeMillis()),
        weatherRepository = weatherRepository,
        neuralScorer = neuralScorer,
        edgeAiAdvisor = edgeAiAdvisor,
        timeZone = TimeZone.getDefault(),
        constraintRepairProviders = constraintRepairProviders,
        counterfactualEngine = AtelierCounterfactualEngine.Default,
    )

    private val repairCoordinator = MorningFeedConstraintRepairCoordinator(
        providers = constraintRepairProviders,
        edgeAiAdvisor = edgeAiAdvisor,
        scoringEngine = scoringEngine,
        counterfactualEngine = counterfactualEngine,
    )

    private val controls = MutableStateFlow(FeedControlsState(selectedLane = initialLane))

    @Volatile
    private var hasUserSelectedLane: Boolean = false

    @Volatile
    private var hasAutoResolvedInitialLane: Boolean = false
    private var latestSnapshot: FeedClosetSnapshot? = null
    private var latestContext: ScoringContext? = null
    private var latestPersistedRatings: Map<String, OutfitRatingLevel> = emptyMap()
    private var latestFavorites: List<FavoriteOutfit> = emptyList()
    private var citySearchJob: Job? = null

    init {
        if (weatherRepository != null) {
            viewModelScope.launch {
                executeWeatherSync { weatherRepository.syncIfStale(forceRefresh = false) }
            }
        }
        refreshEdgeAiCapability()
    }

    fun refreshEdgeAiCapability() {
        val advisor = edgeAiAdvisor ?: return
        viewModelScope.launch {
            val available = runCatching {
                advisor.checkCapability() == EdgeAiCapability.AVAILABLE
            }.getOrDefault(false)
            controls.update { it.copy(edgeAiAvailable = available) }
        }
    }

    private val tasteSnapshotFlow = combine(
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeUserTasteModel(),
        repository.observeRecentLogs(RECENT_LOGS_LIMIT),
    ) { edges, profiles, tasteModel, recentLogs ->
        FeedTasteSnapshot(
            edges = edges,
            profiles = profiles,
            tasteModel = tasteModel,
            recentLogs = recentLogs,
        )
    }

    private val planAndFavFlow = combine(
        repository.observePlannedOutfits(),
        repository.observeFavoriteOutfits(),
        repository.observePendingAgentBriefings(),
        repository.observeActiveTasteRules(),
    ) { plannedOutfits, favorites, pendingBriefings, activeTasteRules ->
        FeedPlanAndFavoritesSnapshot(
            plannedOutfits = plannedOutfits,
            favorites = favorites,
            pendingBriefings = pendingBriefings,
            activeTasteRules = activeTasteRules,
        )
    }

    private val closetSnapshotFlow = combine(
        repository.observeGarments(),
        tasteSnapshotFlow,
        repository.observeWeather(),
        repository.observeTotalWoreCount(),
        planAndFavFlow,
    ) { garments, taste, weather, totalWore, planAndFav ->
        val embeddings = if (garments.isNotEmpty()) {
            try {
                repository.getAllEmbeddings().associateBy { it.garmentId }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        FeedClosetSnapshot(
            garments = garments,
            edges = taste.edges,
            profiles = taste.profiles,
            weather = weather ?: WeatherContext(),
            totalWoreCount = totalWore,
            embeddingsByGarmentId = embeddings,
            tasteModel = taste.tasteModel,
            persistedRatingsByKey = reconstructPersistedRatings(taste.recentLogs),
            plannedOutfits = planAndFav.plannedOutfits,
            favorites = planAndFav.favorites,
            pendingBriefings = planAndFav.pendingBriefings,
            activeTasteRules = planAndFav.activeTasteRules,
        )
    }

    private val selectedLocationFlow: Flow<WeatherLocation?> =
        weatherRepository?.selectedLocation ?: flowOf(null)

    private val presetCityNames: List<String> =
        weatherRepository?.presetCities()?.map { it.name }.orEmpty()

    val uiState: StateFlow<MorningFeedUiState> = combine(
        closetSnapshotFlow,
        controls,
        selectedLocationFlow,
    ) { snapshot, ctrl, location ->
        latestSnapshot = snapshot
        latestPersistedRatings = snapshot.persistedRatingsByKey
        latestFavorites = snapshot.favorites
        val now = clockMs()
        val wildcard = ctrl.activeWildcardFilter
        val effectiveWeather = applyWildcardWeather(snapshot.weather, wildcard)
        val preferenceFeedbackCount = maxOf(
            TasteGraphEngine.estimatePreferenceFeedbackCount(snapshot.edges),
            snapshot.tasteModel?.updateCount ?: 0,
        )
        val confirmedGarments = snapshot.garments.filterNot { it.isDraft }
        val confirmedById = confirmedGarments.associateBy { it.id }
        val activePendingBriefings = snapshot.pendingBriefings.filter { briefing ->
            briefing.status == AgentBriefingStatus.PENDING &&
                (briefing.expiresAtEpochMs == null || briefing.expiresAtEpochMs!! > now)
        }
        val selectedEval = evaluateLane(
            lane = ctrl.selectedLane,
            snapshot = snapshot,
            confirmedGarments = confirmedGarments,
            effectiveWeather = effectiveWeather,
            wildcard = wildcard,
            preferenceFeedbackCount = preferenceFeedbackCount,
            now = now,
        )

        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, timeZone)
        val todayPlan = if (wildcard == null) {
            snapshot.plannedOutfits.firstOrNull { it.dateIso == todayIso }
        } else {
            null
        }
        val promotedTodaySelected = todayPlan?.let { plan ->
            OutfitSlotResolver.resolveCandidateIfCleanAndPresent(
                topId = plan.topId,
                bottomId = plan.bottomId,
                onePieceId = plan.onePieceId,
                footwearId = plan.footwearId,
                layerId = plan.layerId,
                accessoryIds = plan.accessoryIds,
                lane = plan.lane,
                confirmedCloset = confirmedGarments,
                confirmedById = confirmedById,
                scoringEngine = scoringEngine,
                scoringContext = selectedEval.scoringContext,
                neuralScorer = neuralScorer,
                nowEpochMs = now,
            )
        }

        val activeEval: LaneEvaluation
        val readyOutfitsByLane: Map<OccasionLane, Int>
        if (confirmedGarments.isEmpty()) {
            activeEval = selectedEval
            readyOutfitsByLane = emptyMap()
        } else if (selectedEval.result.outfits.isNotEmpty() || promotedTodaySelected != null) {
            hasAutoResolvedInitialLane = true
            activeEval = selectedEval
            readyOutfitsByLane = emptyMap()
        } else if (wildcard != null) {
            hasAutoResolvedInitialLane = true
            activeEval = selectedEval
            readyOutfitsByLane = emptyMap()
        } else {
            val evaluatedOthers = OccasionLane.entries
                .filter { it != ctrl.selectedLane }
                .associateWith { candidateLane ->
                    evaluateLane(
                        lane = candidateLane,
                        snapshot = snapshot,
                        confirmedGarments = confirmedGarments,
                        effectiveWeather = effectiveWeather,
                        wildcard = null,
                        preferenceFeedbackCount = preferenceFeedbackCount,
                        now = now,
                    )
                }
            val shouldAttemptFallback = !hasUserSelectedLane && !hasAutoResolvedInitialLane
            hasAutoResolvedInitialLane = true
            val fallbackEntry = if (shouldAttemptFallback) {
                evaluatedOthers.entries
                    .filter { it.value.result.outfits.isNotEmpty() }
                    .maxWithOrNull(
                        compareBy<Map.Entry<OccasionLane, LaneEvaluation>> { it.value.result.outfits.size }
                            .thenBy { fallbackLanePriority(it.key) },
                    )
            } else {
                null
            }
            if (fallbackEntry != null) {
                val fallbackLane = fallbackEntry.key
                controls.update { current ->
                    if (!hasUserSelectedLane && current.selectedLane == ctrl.selectedLane) {
                        current.copy(selectedLane = fallbackLane)
                    } else {
                        current
                    }
                }
                activeEval = fallbackEntry.value
                readyOutfitsByLane = emptyMap()
            } else {
                activeEval = selectedEval
                readyOutfitsByLane = evaluatedOthers
                    .mapValues { (_, eval) -> eval.result.outfits.size }
                    .filterValues { it > 0 }
            }
        }

        val effectiveLane = activeEval.lane
        val scoringContext = activeEval.scoringContext
        val candidateCloset = activeEval.candidateCloset
        val result = activeEval.result
        latestContext = scoringContext

        val hasLaundryItems = confirmedGarments.any {
            it.isOnCooldown(now) && it.supportsLane(effectiveLane)
        }
        val promotedToday = if (effectiveLane == ctrl.selectedLane) {
            promotedTodaySelected
        } else {
            todayPlan?.let { plan ->
                OutfitSlotResolver.resolveCandidateIfCleanAndPresent(
                    topId = plan.topId,
                    bottomId = plan.bottomId,
                    onePieceId = plan.onePieceId,
                    footwearId = plan.footwearId,
                    layerId = plan.layerId,
                    accessoryIds = plan.accessoryIds,
                    lane = plan.lane,
                    confirmedCloset = confirmedGarments,
                    confirmedById = confirmedById,
                    scoringEngine = scoringEngine,
                    scoringContext = scoringContext,
                    neuralScorer = neuralScorer,
                    nowEpochMs = now,
                )
            }
        }
        val promotedTodayKey = promotedToday?.let(::outfitKey)
        val baseOutfits = if (promotedToday != null && promotedTodayKey != null) {
            listOf(promotedToday) + result.outfits.filterNot { outfitKey(it) == promotedTodayKey }
        } else {
            result.outfits
        }

        val (displayedOutfits, swapComparisons) = OutfitActionHelper.applyPinnedSwaps(
            generated = baseOutfits,
            pins = ctrl.pinnedSwaps,
        ) { cand ->
            val rescoreCtx = if (todayPlan != null && promotedTodayKey != null && outfitKey(cand) == promotedTodayKey) {
                scoringContext.copy(lane = todayPlan.lane)
            } else {
                scoringContext
            }
            scoringEngine.scoreOutfit(
                outfit = cand,
                context = rescoreCtx,
                neuralScorer = neuralScorer,
                closetForDiagnosis = candidateCloset,
            )
        }
        val emptyReason = if (confirmedGarments.isNotEmpty() && displayedOutfits.isEmpty()) {
            if (wildcard != null) {
                "No outfits matched \"${ctrl.wildcardQuery.trim()}\". Clear the AI context filter or switch lanes."
            } else {
                OutfitActionHelper.explainDominantVeto(result.stats.vetoCounts)
            }
        } else {
            null
        }
        val mergedRatings = reconcileRatings(
            persisted = snapshot.persistedRatingsByKey,
            optimistic = ctrl.optimisticRatingsByKey,
        )
        val favoriteKeys = snapshot.favorites.mapTo(LinkedHashSet()) { fav ->
            outfitKey(fav)
        }

        MorningFeedUiState(
            selectedLane = effectiveLane,
            weather = snapshot.weather,
            outfits = displayedOutfits,
            readyOutfitsByLane = readyOutfitsByLane,
            stats = result.stats,
            totalGarments = confirmedGarments.size,
            totalWoreCount = snapshot.totalWoreCount,
            emptyReason = emptyReason,
            isLoading = false,
            isSubmittingFeedback = ctrl.isSubmittingFeedback,
            showWeatherSheet = ctrl.showWeatherSheet,
            activeSwapState = ctrl.activeSwapState,
            neverPairTarget = ctrl.neverPairTarget,
            feedbackBanner = ctrl.feedbackBanner,
            weatherLocationName = location?.displayLabel,
            presetCities = presetCityNames,
            citySearchQuery = ctrl.citySearchQuery,
            citySearchResults = ctrl.searchedLocations.map { it.displayLabel },
            isRefreshingWeather = ctrl.isRefreshingWeather,
            isSearchingCity = ctrl.isSearchingCity,
            weatherStatusMessage = ctrl.weatherStatusMessage,
            garmentNamesById = confirmedGarments.associate { it.id to it.name },
            edgeAiAvailable = ctrl.edgeAiAvailable,
            stylingTipsByOutfitKey = ctrl.stylingTipsByOutfitKey,
            loadingTipOutfitKey = ctrl.loadingTipOutfitKey,
            wildcardQuery = ctrl.wildcardQuery,
            activeWildcardFilter = ctrl.activeWildcardFilter,
            isApplyingWildcard = ctrl.isApplyingWildcard,
            swapComparisonsByOutfitKey = swapComparisons,
            ratedOutfitsByKey = mergedRatings,
            plannedForTodayKey = promotedTodayKey,
            plannedForTodayLane = if (promotedToday != null) todayPlan?.lane else null,
            favoriteOutfitKeys = favoriteKeys,
            constraintRepairQuery = ctrl.constraintRepairQuery,
            isRepairingConstraints = ctrl.isRepairingConstraints,
            activeRepairPlan = ctrl.activeRepairPlan,
            repairAnchorLabel = ctrl.repairAnchorOutfit?.let { LookArchetypeNamer.describe(it, effectiveLane).title },
            isRepairRuleSaved = ctrl.isRepairRuleSaved,
            isCheckingLaundryUnblock = ctrl.isCheckingLaundryUnblock,
            hasLaundryItems = hasLaundryItems,
            pendingBriefings = activePendingBriefings,
            activeTasteRules = snapshot.activeTasteRules,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MorningFeedUiState(
            selectedLane = initialLane,
            weatherLocationName = weatherRepository?.selectedLocation?.value?.displayLabel,
            presetCities = presetCityNames,
        ),
    )

    fun selectLane(lane: OccasionLane) {
        hasUserSelectedLane = true
        hasAutoResolvedInitialLane = true
        controls.update {
            it.copy(
                selectedLane = lane,
                activeSwapState = null,
                neverPairTarget = null,
                feedbackBanner = null,
                pinnedSwaps = emptyList(),
            )
        }
    }

    fun openWeatherSheet() {
        controls.update { it.copy(showWeatherSheet = true) }
    }

    fun dismissWeatherSheet() {
        controls.update { it.copy(showWeatherSheet = false) }
    }

    fun updateWeather(tempC: Double, precipProb: Double) {
        viewModelScope.launch {
            OutfitActionHelper.saveWeather(
                repository = repository,
                tempC = tempC,
                precipProb = precipProb,
                nowEpochMs = clockMs(),
            )
            controls.update {
                it.copy(
                    showWeatherSheet = false,
                    weatherStatusMessage = "Manual weather override applied",
                    pinnedSwaps = emptyList(),
                )
            }
        }
    }

    fun refreshLiveWeather() {
        val weatherRepo = weatherRepository ?: return
        if (controls.value.isRefreshingWeather) return
        viewModelScope.launch {
            executeWeatherSync { weatherRepo.syncIfStale(forceRefresh = true) }
        }
    }

    fun selectPresetCity(cityName: String) {
        val weatherRepo = weatherRepository ?: return
        if (controls.value.isRefreshingWeather) return
        val target = weatherRepo.presetCities().firstOrNull {
            it.name.equals(cityName, ignoreCase = true) ||
                it.displayLabel.equals(cityName, ignoreCase = true)
        } ?: return
        citySearchJob?.cancel()
        controls.update {
            it.copy(
                citySearchQuery = "",
                searchedLocations = emptyList(),
                isSearchingCity = false,
            )
        }
        viewModelScope.launch {
            executeWeatherSync { weatherRepo.selectLocationAndRefresh(target) }
        }
    }

    fun updateCitySearchQuery(query: String) {
        val weatherRepo = weatherRepository ?: return
        val sanitized = query.filterNot { it.isISOControl() }
            .take(OpenMeteoClient.MAX_CITY_QUERY_LENGTH)
        controls.update { it.copy(citySearchQuery = sanitized) }
        citySearchJob?.cancel()
        val trimmed = sanitized.trim()
        if (trimmed.length < OpenMeteoClient.MIN_CITY_QUERY_LENGTH) {
            controls.update {
                it.copy(
                    searchedLocations = emptyList(),
                    isSearchingCity = false,
                )
            }
            return
        }
        citySearchJob = viewModelScope.launch {
            delay(150L)
            controls.update { it.copy(isSearchingCity = true) }
            val result = try {
                weatherRepo.searchCities(trimmed)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                Result.failure(IllegalStateException("City search failed; check connection."))
            }
            result.fold(
                onSuccess = { matches ->
                    controls.update {
                        it.copy(
                            searchedLocations = matches,
                            isSearchingCity = false,
                            weatherStatusMessage = if (matches.isEmpty()) {
                                "No cities found for \"$trimmed\"."
                            } else {
                                it.weatherStatusMessage
                            },
                        )
                    }
                },
                onFailure = { err ->
                    controls.update {
                        it.copy(
                            searchedLocations = emptyList(),
                            isSearchingCity = false,
                            weatherStatusMessage = err.message ?: "Unable to search cities offline.",
                        )
                    }
                },
            )
        }
    }

    fun selectSearchedCity(index: Int) {
        val weatherRepo = weatherRepository ?: return
        if (controls.value.isRefreshingWeather) return
        val target = controls.value.searchedLocations.getOrNull(index) ?: return
        citySearchJob?.cancel()
        controls.update {
            it.copy(
                citySearchQuery = "",
                searchedLocations = emptyList(),
                isSearchingCity = false,
            )
        }
        viewModelScope.launch {
            executeWeatherSync { weatherRepo.selectLocationAndRefresh(target) }
        }
    }

    private suspend fun executeWeatherSync(block: suspend () -> WeatherSyncResult) {
        controls.update { it.copy(isRefreshingWeather = true) }
        try {
            val result = block()
            controls.update {
                it.copy(
                    isRefreshingWeather = false,
                    weatherStatusMessage = formatSyncStatusMessage(result),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            controls.update {
                it.copy(
                    isRefreshingWeather = false,
                    weatherStatusMessage = "Offline; using cached weather.",
                )
            }
        }
    }

    private fun formatSyncStatusMessage(result: WeatherSyncResult): String = when (result.source) {
        WeatherSyncSource.NETWORK_REFRESHED ->
            "Synced ${result.location.name} via Open-Meteo"
        WeatherSyncSource.CACHE_FRESH ->
            "Cached ${result.location.name} weather (< 6h)"
        WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
        WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK ->
            result.errorMessage ?: "Offline; using cached weather."
    }

    fun onWoreThis(outfit: OutfitCandidate) {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        val effectiveLane = if (outfitKey(outfit) == state.plannedForTodayKey && state.plannedForTodayLane != null) {
            state.plannedForTodayLane
        } else {
            state.selectedLane
        }
        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                OutfitActionHelper.recordWoreThis(
                    repository = repository,
                    outfit = outfit,
                    lane = effectiveLane,
                    weather = state.weather,
                    nowEpochMs = clockMs(),
                )
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = emptyList(),
                        feedbackBanner = "Logged outfit! Laundry rotation & taste graph updated.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not log wear event.",
                    )
                }
            }
        }
    }

    fun toggleFavorite(outfit: OutfitCandidate) {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        val key = outfitKey(outfit)
        val existing = latestFavorites.firstOrNull { outfitKey(it) == key }
        val lane = if (key == state.plannedForTodayKey && state.plannedForTodayLane != null) {
            state.plannedForTodayLane
        } else {
            state.selectedLane
        }
        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                if (existing != null) {
                    repository.deleteFavoriteOutfit(existing.id)
                    controls.update {
                        it.copy(
                            isSubmittingFeedback = false,
                            feedbackBanner = "Removed from Favorites.",
                        )
                    }
                } else {
                    val title = LookArchetypeNamer.describe(outfit, lane).title
                    val favorite = FavoriteOutfit(
                        id = UUID.randomUUID().toString(),
                        title = title,
                        lane = lane,
                        topId = outfit.top?.id,
                        bottomId = outfit.bottom?.id,
                        onePieceId = outfit.onePiece?.id,
                        footwearId = outfit.footwear.id,
                        layerId = outfit.layer?.id,
                        accessoryIds = listOfNotNull(outfit.accessory?.id),
                        createdAtEpochMs = clockMs(),
                    )
                    repository.upsertFavoriteOutfit(favorite)
                    controls.update {
                        it.copy(
                            isSubmittingFeedback = false,
                            feedbackBanner = "Saved \"$title\" to Favorites.",
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not update Favorites.",
                    )
                }
            }
        }
    }

    fun openSwapSheet(outfit: OutfitCandidate, slot: GarmentSlot) {
        val snapshot = latestSnapshot ?: return
        val ctx = latestContext ?: return
        val candidates = scoringEngine.swapSlotCandidates(
            outfit = outfit,
            slotToSwap = slot,
            closet = snapshot.garments,
            context = ctx,
            topK = 10,
            neuralScorer = neuralScorer,
        )
        controls.update {
            it.copy(
                activeSwapState = SwapSheetState(
                    originalOutfit = outfit,
                    slot = slot,
                    candidates = candidates,
                ),
            )
        }
    }

    fun onInstantSwapSuggestion(
        originalOutfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        suggestedGarmentId: String,
    ) {
        val snapshot = latestSnapshot ?: return
        val ctx = latestContext ?: return
        val candidates = scoringEngine.swapSlotCandidates(
            outfit = originalOutfit,
            slotToSwap = swappedSlot,
            closet = snapshot.garments,
            context = ctx,
            topK = 10,
            neuralScorer = neuralScorer,
        )
        val match = candidates.firstOrNull { cand ->
            cand.slotGarment(swappedSlot)?.id == suggestedGarmentId
        }
        if (match == null) {
            controls.update {
                it.copy(
                    activeSwapState = SwapSheetState(
                        originalOutfit = originalOutfit,
                        slot = swappedSlot,
                        candidates = candidates,
                    ),
                )
            }
            return
        }
        confirmSwapInternal(originalOutfit, swappedSlot, match)
    }

    fun dismissSwapSheet() {
        controls.update { it.copy(activeSwapState = null) }
    }

    fun confirmSwap(
        originalOutfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        replacementOutfit: OutfitCandidate,
    ) {
        confirmSwapInternal(originalOutfit, swappedSlot, replacementOutfit)
    }

    private fun confirmSwapInternal(
        originalOutfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        replacementOutfit: OutfitCandidate,
    ) {
        val state = uiState.value
        val previousPins = controls.value.pinnedSwaps
        if (controls.value.isSubmittingFeedback) return
        val nextPinned = OutfitActionHelper.upsertPinnedSwap(
            existingPins = previousPins,
            currentOutfits = state.outfits,
            displayedOriginal = originalOutfit,
            swappedSlot = swappedSlot,
            replacement = replacementOutfit,
        )
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                activeSwapState = null,
                pinnedSwaps = nextPinned,
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            try {
                OutfitActionHelper.recordSwapOnePiece(
                    repository = repository,
                    originalOutfit = originalOutfit,
                    swappedSlot = swappedSlot,
                    lane = state.selectedLane,
                    weather = state.weather,
                    nowEpochMs = clockMs(),
                )
                controls.update { ctrl ->
                    ctrl.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Swapped ${swappedSlot.name.lowercase()} — rate how it looks below to train ML.",
                    )
                }
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = previousPins,
                        feedbackBanner = "Could not record swap feedback.",
                    )
                }
            }
        }
    }

    fun rateSwap(outfit: OutfitCandidate, preferSwapped: Boolean) {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        val key = outfitKey(outfit)
        val pin = controls.value.pinnedSwaps.firstOrNull { outfitKey(it.replacementOutfit) == key } ?: return
        val previousPins = controls.value.pinnedSwaps
        val updatedPins = if (preferSwapped) {
            OutfitActionHelper.markPinnedSwapPreference(previousPins, outfit, SwapPreference.BETTER)
        } else {
            OutfitActionHelper.removePinnedSwapFor(previousPins, outfit)
        }
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                pinnedSwaps = updatedPins,
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            try {
                OutfitActionHelper.recordSwapPreference(
                    repository = repository,
                    pin = pin,
                    preferSwapped = preferSwapped,
                    lane = state.selectedLane,
                    weather = state.weather,
                    nowEpochMs = clockMs(),
                )
                controls.update { ctrl ->
                    ctrl.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = if (preferSwapped) {
                            "ML trained: ${pin.replacementPieceName} rated better than ${pin.replacedPieceName}."
                        } else {
                            "Restored ${pin.replacedPieceName} & trained ML on your preference."
                        },
                    )
                }
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = previousPins,
                        feedbackBanner = "Could not save swap rating.",
                    )
                }
            }
        }
    }

    fun onRateOutfit(outfit: OutfitCandidate, rating: OutfitRatingLevel) {
        val ctrl = controls.value
        if (ctrl.isSubmittingFeedback) return

        val key = outfitKey(outfit)
        val hadOptimisticEntry = ctrl.optimisticRatingsByKey.containsKey(key)
        val previousOptimisticValue = ctrl.optimisticRatingsByKey[key]
        val previousRating = if (hadOptimisticEntry) {
            previousOptimisticValue
        } else {
            latestPersistedRatings[key]
        }
        val nextRating: OutfitRatingLevel? = if (previousRating == rating) null else rating

        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                optimisticRatingsByKey = it.optimisticRatingsByKey + (key to nextRating),
                feedbackBanner = null,
            )
        }

        viewModelScope.launch {
            try {
                val now = clockMs()
                val snapshot = latestSnapshot
                val activeCtrl = controls.value
                val lane = activeCtrl.selectedLane
                val weather = snapshot?.weather ?: repository.getWeather() ?: WeatherContext()
                val updatedTasteModel = if (nextRating != null) {
                    val currentState = repository.getUserTasteModel()
                        ?: snapshot?.tasteModel
                        ?: UserTasteModelState.initial()
                    val ctx = latestContext ?: buildScoringContext(
                        snapshot = snapshot,
                        ctrl = activeCtrl,
                        weather = weather,
                        tasteState = currentState,
                        nowEpochMs = now,
                    )
                    val features = PersonalTasteBandit.extractFeatures(outfit, ctx)
                    PersonalTasteBandit.update(
                        state = currentState,
                        features = features,
                        reward = nextRating.reward,
                    )
                } else {
                    null
                }

                OutfitActionHelper.recordOutfitRating(
                    repository = repository,
                    outfit = outfit,
                    lane = lane,
                    weather = weather,
                    rating = nextRating,
                    previousRating = previousRating,
                    updatedTasteModel = updatedTasteModel,
                    nowEpochMs = now,
                )
                controls.update { current ->
                    current.copy(isSubmittingFeedback = false)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update { current ->
                    val rolledBack = if (hadOptimisticEntry) {
                        current.optimisticRatingsByKey + (key to previousOptimisticValue)
                    } else {
                        current.optimisticRatingsByKey - key
                    }
                    current.copy(
                        isSubmittingFeedback = false,
                        optimisticRatingsByKey = rolledBack,
                        feedbackBanner = "Could not save outfit rating.",
                    )
                }
            }
        }
    }

    fun requestStylingTip(outfit: OutfitCandidate) {
        val advisor = edgeAiAdvisor ?: return
        if (!controls.value.edgeAiAvailable) return
        val ctx = latestContext ?: return
        val key = outfitKey(outfit)
        if (controls.value.loadingTipOutfitKey == key) return

        controls.update { it.copy(loadingTipOutfitKey = key) }
        viewModelScope.launch {
            val result = try {
                advisor.generateStylingTip(outfit, ctx)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            controls.update { ctrl ->
                if (result != null) {
                    ctrl.copy(
                        loadingTipOutfitKey = null,
                        stylingTipsByOutfitKey = ctrl.stylingTipsByOutfitKey + (key to result.tip),
                    )
                } else {
                    ctrl.copy(
                        loadingTipOutfitKey = null,
                        feedbackBanner = "No styling note available right now.",
                    )
                }
            }
        }
    }

    fun updateWildcardQuery(query: String) {
        val sanitized = query.filterNot { it.isISOControl() }.take(MAX_WILDCARD_QUERY_LENGTH)
        controls.update { it.copy(wildcardQuery = sanitized) }
    }

    fun applyWildcardFilter() {
        val advisor = edgeAiAdvisor ?: return
        val ctrl = controls.value
        if (!ctrl.edgeAiAvailable || ctrl.isApplyingWildcard) return
        val trimmed = ctrl.wildcardQuery.trim()
        if (trimmed.isEmpty()) {
            clearWildcardFilter()
            return
        }
        val weather = latestSnapshot?.weather ?: WeatherContext()
        controls.update { it.copy(isApplyingWildcard = true, feedbackBanner = null) }
        viewModelScope.launch {
            val parsed = try {
                advisor.parseWildcardContext(
                    WildcardContextRequest(
                        prompt = trimmed,
                        fallbackLane = ctrl.selectedLane,
                        defaultTempC = weather.tempC,
                        defaultPrecipProb = weather.precipProb,
                    ),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (parsed == null) {
                controls.update {
                    it.copy(
                        isApplyingWildcard = false,
                        feedbackBanner = "Could not apply context filter on-device.",
                    )
                }
            } else {
                controls.update {
                    it.copy(
                        selectedLane = parsed.lane,
                        activeWildcardFilter = parsed,
                        isApplyingWildcard = false,
                        pinnedSwaps = emptyList(),
                        feedbackBanner = parsed.summary.ifBlank { "Applied context filter: ${parsed.lane.displayName}" },
                    )
                }
            }
        }
    }

    fun clearWildcardFilter() {
        controls.update {
            it.copy(
                wildcardQuery = "",
                activeWildcardFilter = null,
                pinnedSwaps = emptyList(),
            )
        }
    }

    fun openNeverPairDialog(outfit: OutfitCandidate) {
        controls.update { it.copy(neverPairTarget = outfit) }
    }

    fun dismissNeverPairDialog() {
        controls.update { it.copy(neverPairTarget = null) }
    }

    fun confirmNeverPair(outfit: OutfitCandidate, itemId1: String, itemId2: String) {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                neverPairTarget = null,
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            try {
                OutfitActionHelper.recordNeverPair(
                    repository = repository,
                    outfit = outfit,
                    itemId1 = itemId1,
                    itemId2 = itemId2,
                    lane = state.selectedLane,
                    weather = state.weather,
                    nowEpochMs = clockMs(),
                )
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = emptyList(),
                        feedbackBanner = "Pair permanently vetoed.",
                    )
                }
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not save Never Pair rule.",
                    )
                }
            }
        }
    }

    fun dismissBanner() {
        controls.update { it.copy(feedbackBanner = null) }
    }

    fun updateConstraintRepairQuery(query: String) {
        val sanitized = query.filterNot { it.isISOControl() }.take(MAX_WILDCARD_QUERY_LENGTH)
        controls.update { it.copy(constraintRepairQuery = sanitized) }
    }

    fun anchorConstraintRepairToOutfit(outfit: OutfitCandidate?) {
        controls.update { it.copy(repairAnchorOutfit = outfit) }
    }

    fun submitConstraintRepair(fallbackAnchorOutfit: OutfitCandidate? = null) {
        val ctrl = controls.value
        if (ctrl.isRepairingConstraints) return
        val prompt = ctrl.constraintRepairQuery.trim()
        if (prompt.isEmpty()) {
            controls.update { it.copy(activeRepairPlan = null, isRepairRuleSaved = false) }
            return
        }
        val snapshot = latestSnapshot ?: return
        val now = clockMs()
        val baseOutfit = ctrl.repairAnchorOutfit ?: fallbackAnchorOutfit ?: uiState.value.outfits.firstOrNull()
        controls.update {
            it.copy(
                isRepairingConstraints = true,
                feedbackBanner = null,
                isRepairRuleSaved = false,
            )
        }
        viewModelScope.launch {
            val ctx = latestContext ?: buildScoringContext(
                snapshot = snapshot,
                ctrl = ctrl,
                weather = snapshot.weather,
                tasteState = snapshot.tasteModel,
                nowEpochMs = now,
            )
            val plan = try {
                repairCoordinator.repair(
                    ConstraintRepairRequest(
                        prompt = prompt,
                        baseOutfit = baseOutfit,
                        closet = snapshot.garments,
                        context = ctx,
                        activeTasteRules = snapshot.activeTasteRules,
                    ),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            controls.update { current ->
                if (plan == null) {
                    current.copy(
                        isRepairingConstraints = false,
                        activeRepairPlan = null,
                        feedbackBanner = "No clean outfit matched \"$prompt\".",
                    )
                } else {
                    current.copy(
                        isRepairingConstraints = false,
                        activeRepairPlan = plan,
                        isRepairRuleSaved = false,
                    )
                }
            }
        }
    }

    fun dismissConstraintRepair() {
        controls.update {
            it.copy(
                activeRepairPlan = null,
                repairAnchorOutfit = null,
                isRepairRuleSaved = false,
            )
        }
    }

    fun saveRepairTasteRule() {
        val rule = controls.value.activeRepairPlan?.suggestedRule ?: return
        if (controls.value.isSubmittingFeedback) return
        val now = clockMs()
        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                repository.upsertTasteRule(
                    rule.copy(
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                    ),
                )
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        isRepairRuleSaved = true,
                        feedbackBanner = "Saved rule: ${rule.description}.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not save styling rule.",
                    )
                }
            }
        }
    }

    fun runLaundryUnblockCheck() {
        if (controls.value.isCheckingLaundryUnblock) return
        val ctrl = controls.value
        val snapshot = latestSnapshot
        val now = clockMs()
        controls.update { it.copy(isCheckingLaundryUnblock = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                val report = LaundryUnblockEvaluator.evaluateAndPersist(
                    repository = repository,
                    lane = ctrl.selectedLane,
                    weather = snapshot?.weather,
                    nowEpochMs = now,
                    forcePersist = true,
                    counterfactualEngine = counterfactualEngine,
                )
                controls.update { current ->
                    current.copy(
                        isCheckingLaundryUnblock = false,
                        feedbackBanner = if (report.bestCandidate == null) {
                            "No laundry bottlenecks found in ${ctrl.selectedLane.displayName}."
                        } else {
                            current.feedbackBanner
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isCheckingLaundryUnblock = false,
                        feedbackBanner = "Could not evaluate laundry bottlenecks.",
                    )
                }
            }
        }
    }

    fun markBriefingGarmentsClean(briefing: AgentBriefing) {
        if (controls.value.isSubmittingFeedback) return
        val ids = briefing.targetGarmentIds.ifEmpty {
            briefing.diffMutations.mapNotNull { it.nextGarmentId ?: it.previousGarmentId }.distinct()
        }
        if (ids.isEmpty()) return
        val now = clockMs()
        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                for (id in ids) {
                    repository.markCleanNow(id)
                }
                repository.updateAgentBriefingStatus(
                    id = briefing.id,
                    status = AgentBriefingStatus.APPLIED,
                    nowEpochMs = now,
                )
                val names = ids.mapNotNull { id -> latestSnapshot?.garments?.firstOrNull { it.id == id }?.name }
                val label = if (names.isNotEmpty()) names.joinToString(" + ") else "${ids.size} piece(s)"
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = emptyList(),
                        feedbackBanner = "Marked clean: $label.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not mark garments clean.",
                    )
                }
            }
        }
    }

    fun resolveWeatherBriefingOutfit(briefing: AgentBriefing): OutfitCandidate? {
        val snapshot = latestSnapshot ?: return null
        val now = clockMs()
        val confirmedGarments = snapshot.garments.filterNot { it.isDraft }
        val byId = confirmedGarments.associateBy { it.id }
        val targetDate = briefing.targetDateIso ?: CalendarDateUtil.epochMsToIsoDate(now, timeZone)
        val plan = snapshot.plannedOutfits.firstOrNull { it.dateIso == targetDate }
        val lane = plan?.lane ?: controls.value.selectedLane

        var topId = plan?.topId
        var bottomId = plan?.bottomId
        var onePieceId = plan?.onePieceId
        var footwearId = plan?.footwearId
        var layerId = plan?.layerId
        var accessoryId = plan?.accessoryIds?.firstOrNull()

        for (mutation in briefing.diffMutations) {
            when (mutation.slot) {
                GarmentSlot.TOP -> {
                    topId = mutation.nextGarmentId
                    if (topId != null) onePieceId = null
                }
                GarmentSlot.BOTTOM -> {
                    bottomId = mutation.nextGarmentId
                    if (bottomId != null) onePieceId = null
                }
                GarmentSlot.ONE_PIECE -> {
                    onePieceId = mutation.nextGarmentId
                    if (onePieceId != null) {
                        topId = null
                        bottomId = null
                    }
                }
                GarmentSlot.FOOTWEAR -> footwearId = mutation.nextGarmentId ?: footwearId
                GarmentSlot.LAYER -> layerId = mutation.nextGarmentId
                GarmentSlot.ACCESSORY -> accessoryId = mutation.nextGarmentId
                null -> Unit
            }
        }

        if (footwearId == null || (onePieceId == null && (topId == null || bottomId == null))) {
            for (id in briefing.targetGarmentIds) {
                val g = byId[id] ?: continue
                when (g.slot) {
                    GarmentSlot.ONE_PIECE -> if (onePieceId == null) onePieceId = g.id
                    GarmentSlot.TOP -> if (topId == null && onePieceId == null) topId = g.id
                    GarmentSlot.BOTTOM -> if (bottomId == null && onePieceId == null) bottomId = g.id
                    GarmentSlot.FOOTWEAR -> if (footwearId == null) footwearId = g.id
                    GarmentSlot.LAYER -> if (layerId == null) layerId = g.id
                    GarmentSlot.ACCESSORY -> if (accessoryId == null) accessoryId = g.id
                }
            }
        }

        val resolvedFootwearId = footwearId ?: return null
        val ctx = (latestContext ?: ScoringContext(lane = lane, weather = snapshot.weather, nowEpochMs = now))
            .copy(lane = lane)

        return OutfitSlotResolver.resolveCandidateIfCleanAndPresent(
            topId = topId,
            bottomId = bottomId,
            onePieceId = onePieceId,
            footwearId = resolvedFootwearId,
            layerId = layerId,
            accessoryIds = listOfNotNull(accessoryId),
            lane = lane,
            confirmedCloset = confirmedGarments,
            confirmedById = byId,
            scoringEngine = scoringEngine,
            scoringContext = ctx,
            neuralScorer = neuralScorer,
            nowEpochMs = now,
        )
    }

    fun applyWeatherBriefingToPlan(briefing: AgentBriefing) {
        if (controls.value.isSubmittingFeedback) return
        val repaired = resolveWeatherBriefingOutfit(briefing)
        if (repaired == null) {
            controls.update {
                it.copy(feedbackBanner = "No weather-safe clean replacement available to update plan.")
            }
            return
        }
        val now = clockMs()
        val targetDate = briefing.targetDateIso ?: CalendarDateUtil.epochMsToIsoDate(now, timeZone)
        val existingPlan = latestSnapshot?.plannedOutfits?.firstOrNull { it.dateIso == targetDate }
        val lane = existingPlan?.lane ?: controls.value.selectedLane

        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                repository.upsertPlannedOutfit(
                    PlannedOutfit(
                        dateIso = targetDate,
                        lane = lane,
                        topId = repaired.top?.id,
                        bottomId = repaired.bottom?.id,
                        onePieceId = repaired.onePiece?.id,
                        footwearId = repaired.footwear.id,
                        layerId = repaired.layer?.id,
                        accessoryIds = listOfNotNull(repaired.accessory?.id),
                        notes = "Updated for weather shift",
                        createdAtEpochMs = now,
                    ),
                )
                repository.updateAgentBriefingStatus(
                    id = briefing.id,
                    status = AgentBriefingStatus.APPLIED,
                    nowEpochMs = now,
                )
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        pinnedSwaps = emptyList(),
                        feedbackBanner = "Updated plan for $targetDate.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not update today's plan.",
                    )
                }
            }
        }
    }

    fun dismissAgentBriefing(briefing: AgentBriefing) {
        val now = clockMs()
        viewModelScope.launch {
            runCatching {
                repository.updateAgentBriefingStatus(
                    id = briefing.id,
                    status = AgentBriefingStatus.DISMISSED,
                    nowEpochMs = now,
                )
            }
        }
    }

    private suspend fun buildScoringContext(
        snapshot: FeedClosetSnapshot?,
        ctrl: FeedControlsState,
        weather: WeatherContext,
        tasteState: UserTasteModelState?,
        nowEpochMs: Long,
    ): ScoringContext {
        val effectiveWeather = applyWildcardWeather(weather, ctrl.activeWildcardFilter)
        val edges = snapshot?.edges ?: repository.getAllPairEdges()
        val profiles = snapshot?.profiles ?: repository.getColorProfiles()
        val embeddings = snapshot?.embeddingsByGarmentId ?: try {
            repository.getAllEmbeddings().associateBy { it.garmentId }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
        val totalWoreCount = snapshot?.totalWoreCount ?: repository.getTotalWoreCount()
        return ScoringContext.fromProfiles(
            lane = ctrl.selectedLane,
            weather = effectiveWeather,
            nowEpochMs = nowEpochMs,
            profiles = profiles,
            pairEdges = edges,
            totalLoggedWears = totalWoreCount,
            embeddingsByGarmentId = embeddings,
            preferenceFeedbackCount = maxOf(
                TasteGraphEngine.estimatePreferenceFeedbackCount(edges),
                tasteState?.updateCount ?: 0,
            ),
            banditState = tasteState,
        )
    }

    private fun applyWildcardWeather(
        weather: WeatherContext,
        wildcard: WildcardContextResult?,
    ): WeatherContext = if (wildcard != null) {
        weather.copy(
            tempC = wildcard.targetTempC ?: weather.tempC,
            apparentTempC = wildcard.targetTempC ?: weather.apparentTempC,
            precipProb = wildcard.precipProb ?: weather.precipProb,
        )
    } else {
        weather
    }

    private fun applyWildcardGarmentFilter(
        garments: List<Garment>,
        wildcard: WildcardContextResult?,
    ): List<Garment> {
        if (wildcard == null) return garments
        val filtered = garments.filter { garment ->
            val formalityMinOk = wildcard.formalityMin == null || garment.formality >= wildcard.formalityMin!!
            val formalityMaxOk = wildcard.formalityMax == null || garment.formality <= wildcard.formalityMax!!
            val warmthOk = wildcard.maxWarmth == null || garment.warmth.rank <= wildcard.maxWarmth!!.rank
            val fabricOk = wildcard.preferredFabrics.isEmpty() ||
                garment.slot == GarmentSlot.FOOTWEAR ||
                garment.slot == GarmentSlot.ACCESSORY ||
                garment.fabric in wildcard.preferredFabrics
            formalityMinOk && formalityMaxOk && warmthOk && fabricOk
        }
        return if (filtered.isEmpty()) garments else filtered
    }

    private data class LaneEvaluation(
        val lane: OccasionLane,
        val scoringContext: ScoringContext,
        val candidateCloset: List<Garment>,
        val result: GenerationResult,
    )

    private fun evaluateLane(
        lane: OccasionLane,
        snapshot: FeedClosetSnapshot,
        confirmedGarments: List<Garment>,
        effectiveWeather: WeatherContext,
        wildcard: WildcardContextResult?,
        preferenceFeedbackCount: Int,
        now: Long,
    ): LaneEvaluation {
        val scoringContext = ScoringContext.fromProfiles(
            lane = lane,
            weather = effectiveWeather,
            nowEpochMs = now,
            profiles = snapshot.profiles,
            pairEdges = snapshot.edges,
            totalLoggedWears = snapshot.totalWoreCount,
            embeddingsByGarmentId = snapshot.embeddingsByGarmentId,
            preferenceFeedbackCount = preferenceFeedbackCount,
            banditState = snapshot.tasteModel,
        )
        val ruleFilteredCloset = TasteRuleMatcher.filterExcludedGarments(
            garments = confirmedGarments,
            rules = snapshot.activeTasteRules,
            lane = lane,
        )
        val candidateCloset = applyWildcardGarmentFilter(ruleFilteredCloset, wildcard)
        val result = scoringEngine.generateOutfits(
            garments = candidateCloset,
            context = scoringContext,
            topK = 15,
            diverse = true,
            neuralScorer = neuralScorer,
        )
        return LaneEvaluation(
            lane = lane,
            scoringContext = scoringContext,
            candidateCloset = candidateCloset,
            result = result,
        )
    }

    private fun fallbackLanePriority(lane: OccasionLane): Int = when (lane) {
        OccasionLane.COLLEGE -> 5
        OccasionLane.REGULAR -> 4
        OccasionLane.OUTING -> 3
        OccasionLane.DATE -> 2
        OccasionLane.GYM -> 1
    }

    internal companion object {
        private const val MAX_WILDCARD_QUERY_LENGTH = 160
        private const val RECENT_LOGS_LIMIT = 200

        fun outfitKey(outfit: OutfitCandidate): String = OutfitActionHelper.outfitKey(outfit)

        fun outfitKey(favorite: FavoriteOutfit): String = OutfitActionHelper.outfitKey(
            topId = favorite.topId,
            bottomId = favorite.bottomId,
            onePieceId = favorite.onePieceId,
            footwearId = favorite.footwearId,
            layerId = favorite.layerId,
            accessoryIds = favorite.accessoryIds,
        )

        fun outfitKey(
            topId: String,
            bottomId: String,
            footwearId: String,
            layerId: String?,
        ): String = OutfitActionHelper.outfitKey(
            topId = topId,
            bottomId = bottomId,
            onePieceId = null,
            footwearId = footwearId,
            layerId = layerId,
        )

        internal fun reconstructPersistedRatings(
            recentLogs: List<OutfitLog>,
        ): Map<String, OutfitRatingLevel> {
            if (recentLogs.isEmpty()) return emptyMap()
            val ratedLogs = recentLogs.filter { it.action == OutfitAction.RATED }
            if (ratedLogs.isEmpty()) return emptyMap()
            val reconstructed = LinkedHashMap<String, OutfitRatingLevel>()
            // Reverse before stable timestamp sort so Room's DESC order resolves tied timestamps oldest -> newest.
            for (log in ratedLogs.asReversed().sortedBy { it.loggedAtEpochMs }) {
                val key = OutfitActionHelper.outfitKey(
                    topId = log.topId,
                    bottomId = log.bottomId,
                    onePieceId = log.onePieceId,
                    footwearId = log.footwearId,
                    layerId = log.layerId,
                    accessoryIds = log.accessoryIds,
                )
                val level = OutfitRatingLevel.fromReward(log.ratingValue)
                if (level != null) {
                    reconstructed[key] = level
                } else {
                    reconstructed.remove(key)
                }
            }
            return reconstructed
        }

        internal fun reconcileRatings(
            persisted: Map<String, OutfitRatingLevel>,
            optimistic: Map<String, OutfitRatingLevel?>,
        ): Map<String, OutfitRatingLevel> {
            if (optimistic.isEmpty()) return persisted
            val merged = LinkedHashMap<String, OutfitRatingLevel>(persisted.size + optimistic.size)
            merged.putAll(persisted)
            for ((key, rating) in optimistic) {
                if (rating != null) {
                    merged[key] = rating
                } else {
                    merged.remove(key)
                }
            }
            return merged
        }

        fun defaultLaneForTime(nowEpochMs: Long): OccasionLane {
            val calendar = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
            val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
            return when {
                isWeekday && hour < 17 -> OccasionLane.COLLEGE
                !isWeekday && hour >= 17 -> OccasionLane.OUTING
                else -> OccasionLane.REGULAR
            }
        }
    }
}
