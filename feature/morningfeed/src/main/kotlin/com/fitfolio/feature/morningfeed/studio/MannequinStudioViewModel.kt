package com.fitfolio.feature.morningfeed.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.weather.OpenMeteoClient
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.feature.morningfeed.MorningFeedViewModel
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairPlan
import com.fitfolio.feature.morningfeed.agent.ConstraintRepairRequest
import com.fitfolio.feature.morningfeed.agent.MorningFeedConstraintRepairCoordinator
import com.fitfolio.feature.morningfeed.agent.MorningFeedConstraintRepairProvider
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
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.random.Random

data class MannequinStudioUiState(
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val weather: WeatherContext = WeatherContext(),
    val nowEpochMs: Long = 0L,
    val layerItems: List<Garment?> = listOf(null),
    val topItems: List<Garment> = emptyList(),
    val bottomItems: List<Garment> = emptyList(),
    val onePieceItems: List<Garment> = emptyList(),
    val footwearItems: List<Garment> = emptyList(),
    val accessoryItems: List<Garment?> = listOf(null),
    val isOnePieceMode: Boolean = false,
    val layerPageIndex: Int = 0,
    val topPageIndex: Int = 0,
    val bottomPageIndex: Int = 0,
    val onePiecePageIndex: Int = 0,
    val footwearPageIndex: Int = 0,
    val accessoryPageIndex: Int = 0,
    val selectedLayer: Garment? = null,
    val selectedTop: Garment? = null,
    val selectedBottom: Garment? = null,
    val selectedOnePiece: Garment? = null,
    val selectedFootwear: Garment? = null,
    val selectedAccessory: Garment? = null,
    val lockedSlots: Set<GarmentSlot> = emptySet(),
    val openLayerOverlay: Boolean = false,
    val activeOutfit: OutfitCandidate? = null,
    val activeVeto: VetoReason? = null,
    val vetoWarning: String? = null,
    val lastEvalMs: Double = 0.0,
    val colorProfiles: List<UserColorProfile> = emptyList(),
    val ratedOutfitsByKey: Map<String, OutfitRatingLevel> = emptyMap(),
    val feedbackBanner: String? = null,
    val isLoading: Boolean = true,
    val isSubmittingFeedback: Boolean = false,
    val showWeatherSheet: Boolean = false,
    val neverPairTarget: OutfitCandidate? = null,
    val weatherLocationName: String? = null,
    val presetCities: List<String> = emptyList(),
    val citySearchQuery: String = "",
    val citySearchResults: List<String> = emptyList(),
    val isRefreshingWeather: Boolean = false,
    val isSearchingCity: Boolean = false,
    val weatherStatusMessage: String? = null,
    val constraintRepairQuery: String = "",
    val isRepairingConstraints: Boolean = false,
    val activeRepairPlan: ConstraintRepairPlan? = null,
    val isRepairRuleSaved: Boolean = false,
    val activeTasteRules: List<TasteRule> = emptyList(),
)

private data class StudioSeedRequest(
    val seedTopId: String? = null,
    val seedBottomId: String? = null,
    val seedFootwearId: String? = null,
    val seedLayerId: String? = null,
    val lockedSlot: GarmentSlot? = null,
    val seedOnePieceId: String? = null,
    val seedAccessoryId: String? = null,
)

private data class StudioControlsState(
    val selectedLane: OccasionLane,
    val appliedSeedRequest: StudioSeedRequest? = null,
    val isOnePieceMode: Boolean? = null,
    val selectedTopId: String? = null,
    val selectedBottomId: String? = null,
    val selectedOnePieceId: String? = null,
    val selectedFootwearId: String? = null,
    val selectedLayerId: String? = null,
    val selectedAccessoryId: String? = null,
    val lockedSlots: Set<GarmentSlot> = emptySet(),
    val openLayerOverlay: Boolean = false,
    val isSubmittingFeedback: Boolean = false,
    val showWeatherSheet: Boolean = false,
    val neverPairTarget: OutfitCandidate? = null,
    val feedbackBanner: String? = null,
    val citySearchQuery: String = "",
    val searchedLocations: List<WeatherLocation> = emptyList(),
    val isRefreshingWeather: Boolean = false,
    val isSearchingCity: Boolean = false,
    val weatherStatusMessage: String? = null,
    val optimisticRatingsByKey: Map<String, OutfitRatingLevel?> = emptyMap(),
    val constraintRepairQuery: String = "",
    val isRepairingConstraints: Boolean = false,
    val activeRepairPlan: ConstraintRepairPlan? = null,
    val isRepairRuleSaved: Boolean = false,
)

private data class StudioTasteSnapshot(
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val tasteModel: UserTasteModelState?,
    val recentLogs: List<OutfitLog>,
    val activeTasteRules: List<TasteRule>,
)

private data class StudioClosetSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
    val embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    val tasteModel: UserTasteModelState? = null,
    val persistedRatingsByKey: Map<String, OutfitRatingLevel> = emptyMap(),
    val activeTasteRules: List<TasteRule> = emptyList(),
)

@HiltViewModel
class MannequinStudioViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
    initialLane: OccasionLane,
    private val weatherRepository: WeatherRepository? = null,
    private val neuralScorer: NeuralCompatibilityScorer? = null,
    private val random: Random = Random.Default,
    edgeAiAdvisor: EdgeAiAdvisor? = null,
    constraintRepairProviders: Set<MorningFeedConstraintRepairProvider> = emptySet(),
    counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default,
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
        initialLane = MorningFeedViewModel.defaultLaneForTime(System.currentTimeMillis()),
        weatherRepository = weatherRepository,
        neuralScorer = neuralScorer,
        random = Random.Default,
        edgeAiAdvisor = edgeAiAdvisor,
        constraintRepairProviders = constraintRepairProviders,
        counterfactualEngine = AtelierCounterfactualEngine.Default,
    )

    private val repairCoordinator = MorningFeedConstraintRepairCoordinator(
        providers = constraintRepairProviders,
        edgeAiAdvisor = edgeAiAdvisor,
        scoringEngine = scoringEngine,
        counterfactualEngine = counterfactualEngine,
    )

    private val controls = MutableStateFlow(StudioControlsState(selectedLane = initialLane))
    private var latestSnapshot: StudioClosetSnapshot? = null
    private var latestContext: ScoringContext? = null
    private var latestPersistedRatings: Map<String, OutfitRatingLevel> = emptyMap()
    private var citySearchJob: Job? = null

    init {
        if (weatherRepository != null) {
            viewModelScope.launch {
                executeWeatherSync { weatherRepository.syncIfStale(forceRefresh = false) }
            }
        }
    }

    private val tasteSnapshotFlow = combine(
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeUserTasteModel(),
        repository.observeRecentLogs(RECENT_LOGS_LIMIT),
        repository.observeActiveTasteRules(),
    ) { edges, profiles, tasteModel, recentLogs, activeTasteRules ->
        StudioTasteSnapshot(
            edges = edges,
            profiles = profiles,
            tasteModel = tasteModel,
            recentLogs = recentLogs,
            activeTasteRules = activeTasteRules,
        )
    }

    private val closetSnapshotFlow = combine(
        repository.observeGarments(),
        tasteSnapshotFlow,
        repository.observeWeather(),
        repository.observeTotalWoreCount(),
    ) { garments, taste, weather, totalWore ->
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
        StudioClosetSnapshot(
            garments = garments,
            edges = taste.edges,
            profiles = taste.profiles,
            weather = weather ?: WeatherContext(),
            totalWoreCount = totalWore,
            embeddingsByGarmentId = embeddings,
            tasteModel = taste.tasteModel,
            persistedRatingsByKey = reconstructPersistedRatings(taste.recentLogs),
            activeTasteRules = taste.activeTasteRules,
        )
    }

    private val selectedLocationFlow: Flow<WeatherLocation?> =
        weatherRepository?.selectedLocation ?: flowOf(null)

    private val presetCityNames: List<String> =
        weatherRepository?.presetCities()?.map { it.name }.orEmpty()

    val uiState: StateFlow<MannequinStudioUiState> = combine(
        closetSnapshotFlow,
        controls,
        selectedLocationFlow,
    ) { snapshot, ctrl, location ->
        latestSnapshot = snapshot
        latestPersistedRatings = snapshot.persistedRatingsByKey
        val now = clockMs()
        val scoringContext = buildScoringContext(
            snapshot = snapshot,
            lane = ctrl.selectedLane,
            weather = snapshot.weather,
            tasteState = snapshot.tasteModel,
            nowEpochMs = now,
        )
        latestContext = scoringContext

        val confirmedGarments = snapshot.garments.filterNot { it.isDraft }
        val layerItems = buildOptionalItems(confirmedGarments, GarmentSlot.LAYER, ctrl.selectedLane, now)
        val topItems = orderSlotValidFirst(confirmedGarments, GarmentSlot.TOP, ctrl.selectedLane, now)
        val bottomItems = orderSlotValidFirst(confirmedGarments, GarmentSlot.BOTTOM, ctrl.selectedLane, now)
        val onePieceItems = orderSlotValidFirst(confirmedGarments, GarmentSlot.ONE_PIECE, ctrl.selectedLane, now)
        val footwearItems = orderSlotValidFirst(confirmedGarments, GarmentSlot.FOOTWEAR, ctrl.selectedLane, now)
        val accessoryItems = buildOptionalItems(confirmedGarments, GarmentSlot.ACCESSORY, ctrl.selectedLane, now)

        val effectiveOnePieceMode = when {
            ctrl.isOnePieceMode == true && onePieceItems.isNotEmpty() -> true
            ctrl.isOnePieceMode == false && topItems.isNotEmpty() && bottomItems.isNotEmpty() -> false
            (topItems.isEmpty() || bottomItems.isEmpty()) && onePieceItems.isNotEmpty() -> true
            else -> false
        }

        val layerPageIndex = resolveOptionalPageIndex(layerItems, ctrl.selectedLayerId)
        val topPageIndex = resolveRequiredPageIndex(topItems, ctrl.selectedTopId)
        val bottomPageIndex = resolveRequiredPageIndex(bottomItems, ctrl.selectedBottomId)
        val onePiecePageIndex = resolveRequiredPageIndex(onePieceItems, ctrl.selectedOnePieceId)
        val footwearPageIndex = resolveRequiredPageIndex(footwearItems, ctrl.selectedFootwearId)
        val accessoryPageIndex = resolveOptionalPageIndex(accessoryItems, ctrl.selectedAccessoryId)

        val selectedLayer = layerItems.getOrNull(layerPageIndex)
        val selectedTop = if (effectiveOnePieceMode) null else topItems.getOrNull(topPageIndex)
        val selectedBottom = if (effectiveOnePieceMode) null else bottomItems.getOrNull(bottomPageIndex)
        val selectedOnePiece = if (effectiveOnePieceMode) onePieceItems.getOrNull(onePiecePageIndex) else null
        val selectedFootwear = footwearItems.getOrNull(footwearPageIndex)
        val selectedAccessory = accessoryItems.getOrNull(accessoryPageIndex)

        var activeOutfit: OutfitCandidate? = null
        var activeVeto: VetoReason? = null
        var vetoWarning: String? = null
        var evalMs = 0.0

        if (effectiveOnePieceMode) {
            if (selectedOnePiece != null && selectedFootwear != null) {
                val evalStartNs = System.nanoTime()
                val veto = scoringEngine.checkOnePieceVeto(
                    onePiece = selectedOnePiece,
                    footwear = selectedFootwear,
                    layer = selectedLayer,
                    accessory = selectedAccessory,
                    context = scoringContext,
                )
                val candidate = scoringEngine.scoreOnePieceOutfit(
                    onePiece = selectedOnePiece,
                    footwear = selectedFootwear,
                    layer = selectedLayer,
                    accessory = selectedAccessory,
                    context = scoringContext,
                    neuralScorer = neuralScorer,
                    closetForDiagnosis = confirmedGarments,
                )
                evalMs = (System.nanoTime() - evalStartNs) / 1_000_000.0
                activeOutfit = candidate
                activeVeto = veto
                vetoWarning = veto?.let { reason ->
                    explainActiveVeto(
                        reason = reason,
                        top = null,
                        bottom = null,
                        onePiece = selectedOnePiece,
                        footwear = selectedFootwear,
                        layer = selectedLayer,
                        accessory = selectedAccessory,
                        lane = ctrl.selectedLane,
                        weather = snapshot.weather,
                        nowEpochMs = now,
                    )
                }
            }
        } else if (selectedTop != null && selectedBottom != null && selectedFootwear != null) {
            val evalStartNs = System.nanoTime()
            val veto = scoringEngine.checkVeto(
                top = selectedTop,
                bottom = selectedBottom,
                footwear = selectedFootwear,
                layer = selectedLayer,
                accessory = selectedAccessory,
                context = scoringContext,
            )
            val candidate = scoringEngine.scoreOutfit(
                top = selectedTop,
                bottom = selectedBottom,
                footwear = selectedFootwear,
                layer = selectedLayer,
                accessory = selectedAccessory,
                context = scoringContext,
                neuralScorer = neuralScorer,
                closetForDiagnosis = confirmedGarments,
            )
            evalMs = (System.nanoTime() - evalStartNs) / 1_000_000.0
            activeOutfit = candidate
            activeVeto = veto
            vetoWarning = veto?.let { reason ->
                explainActiveVeto(
                    reason = reason,
                    top = selectedTop,
                    bottom = selectedBottom,
                    onePiece = null,
                    footwear = selectedFootwear,
                    layer = selectedLayer,
                    accessory = selectedAccessory,
                    lane = ctrl.selectedLane,
                    weather = snapshot.weather,
                    nowEpochMs = now,
                )
            }
        }

        val mergedRatings = reconcileRatings(
            persisted = snapshot.persistedRatingsByKey,
            optimistic = ctrl.optimisticRatingsByKey,
        )

        MannequinStudioUiState(
            selectedLane = ctrl.selectedLane,
            weather = snapshot.weather,
            nowEpochMs = now,
            layerItems = layerItems,
            topItems = topItems,
            bottomItems = bottomItems,
            onePieceItems = onePieceItems,
            footwearItems = footwearItems,
            accessoryItems = accessoryItems,
            isOnePieceMode = effectiveOnePieceMode,
            layerPageIndex = layerPageIndex,
            topPageIndex = topPageIndex,
            bottomPageIndex = bottomPageIndex,
            onePiecePageIndex = onePiecePageIndex,
            footwearPageIndex = footwearPageIndex,
            accessoryPageIndex = accessoryPageIndex,
            selectedLayer = selectedLayer,
            selectedTop = selectedTop,
            selectedBottom = selectedBottom,
            selectedOnePiece = selectedOnePiece,
            selectedFootwear = selectedFootwear,
            selectedAccessory = selectedAccessory,
            lockedSlots = ctrl.lockedSlots,
            openLayerOverlay = ctrl.openLayerOverlay,
            activeOutfit = activeOutfit,
            activeVeto = activeVeto,
            vetoWarning = vetoWarning,
            lastEvalMs = evalMs,
            colorProfiles = snapshot.profiles,
            ratedOutfitsByKey = mergedRatings,
            feedbackBanner = ctrl.feedbackBanner,
            isLoading = false,
            isSubmittingFeedback = ctrl.isSubmittingFeedback,
            showWeatherSheet = ctrl.showWeatherSheet,
            neverPairTarget = ctrl.neverPairTarget,
            weatherLocationName = location?.displayLabel,
            presetCities = presetCityNames,
            citySearchQuery = ctrl.citySearchQuery,
            citySearchResults = ctrl.searchedLocations.map { it.displayLabel },
            isRefreshingWeather = ctrl.isRefreshingWeather,
            isSearchingCity = ctrl.isSearchingCity,
            weatherStatusMessage = ctrl.weatherStatusMessage,
            constraintRepairQuery = ctrl.constraintRepairQuery,
            isRepairingConstraints = ctrl.isRepairingConstraints,
            activeRepairPlan = ctrl.activeRepairPlan,
            isRepairRuleSaved = ctrl.isRepairRuleSaved,
            activeTasteRules = snapshot.activeTasteRules,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MannequinStudioUiState(
            selectedLane = initialLane,
            weatherLocationName = weatherRepository?.selectedLocation?.value?.displayLabel,
            presetCities = presetCityNames,
        ),
    )

    fun initialize(
        seedTopId: String? = null,
        seedBottomId: String? = null,
        seedFootwearId: String? = null,
        seedLayerId: String? = null,
        lockedSlot: GarmentSlot? = null,
        seedOnePieceId: String? = null,
        seedAccessoryId: String? = null,
    ) {
        val request = StudioSeedRequest(
            seedTopId = seedTopId?.takeIf { it.isNotBlank() },
            seedBottomId = seedBottomId?.takeIf { it.isNotBlank() },
            seedFootwearId = seedFootwearId?.takeIf { it.isNotBlank() },
            seedLayerId = seedLayerId?.takeIf { it.isNotBlank() },
            lockedSlot = lockedSlot,
            seedOnePieceId = seedOnePieceId?.takeIf { it.isNotBlank() },
            seedAccessoryId = seedAccessoryId?.takeIf { it.isNotBlank() },
        )
        controls.update { current ->
            if (current.appliedSeedRequest == request) {
                current
            } else {
                val seededOnePieceMode = when {
                    request.seedOnePieceId != null || request.lockedSlot == GarmentSlot.ONE_PIECE -> true
                    request.seedTopId != null || request.seedBottomId != null -> false
                    else -> null
                }
                current.copy(
                    appliedSeedRequest = request,
                    isOnePieceMode = seededOnePieceMode,
                    selectedTopId = request.seedTopId,
                    selectedBottomId = request.seedBottomId,
                    selectedOnePieceId = request.seedOnePieceId,
                    selectedFootwearId = request.seedFootwearId,
                    selectedLayerId = request.seedLayerId,
                    selectedAccessoryId = request.seedAccessoryId,
                    lockedSlots = setOfNotNull(request.lockedSlot),
                    openLayerOverlay = false,
                    neverPairTarget = null,
                    feedbackBanner = null,
                )
            }
        }
    }

    fun toggleOnePieceMode(useOnePiece: Boolean) {
        controls.update { current ->
            val adjustedLocks = if (useOnePiece) {
                current.lockedSlots - GarmentSlot.TOP - GarmentSlot.BOTTOM
            } else {
                current.lockedSlots - GarmentSlot.ONE_PIECE
            }
            current.copy(
                isOnePieceMode = useOnePiece,
                lockedSlots = adjustedLocks,
                neverPairTarget = null,
                feedbackBanner = null,
            )
        }
    }

    fun onSlotPageSettled(slot: GarmentSlot, pageIndex: Int) {
        controls.update { current ->
            if (slot in current.lockedSlots) {
                return@update current
            }
            val now = clockMs()
            val confirmed = latestSnapshot?.garments?.filterNot { it.isDraft }
            when (slot) {
                GarmentSlot.LAYER -> {
                    val items = if (confirmed != null) {
                        buildOptionalItems(confirmed, GarmentSlot.LAYER, current.selectedLane, now)
                    } else {
                        uiState.value.layerItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex]?.id
                    if (current.selectedLayerId == pickedId) current else current.copy(selectedLayerId = pickedId)
                }
                GarmentSlot.TOP -> {
                    val items = if (confirmed != null) {
                        orderSlotValidFirst(confirmed, GarmentSlot.TOP, current.selectedLane, now)
                    } else {
                        uiState.value.topItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex].id
                    if (current.selectedTopId == pickedId) current else current.copy(selectedTopId = pickedId)
                }
                GarmentSlot.BOTTOM -> {
                    val items = if (confirmed != null) {
                        orderSlotValidFirst(confirmed, GarmentSlot.BOTTOM, current.selectedLane, now)
                    } else {
                        uiState.value.bottomItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex].id
                    if (current.selectedBottomId == pickedId) current else current.copy(selectedBottomId = pickedId)
                }
                GarmentSlot.ONE_PIECE -> {
                    val items = if (confirmed != null) {
                        orderSlotValidFirst(confirmed, GarmentSlot.ONE_PIECE, current.selectedLane, now)
                    } else {
                        uiState.value.onePieceItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex].id
                    if (current.selectedOnePieceId == pickedId) current else current.copy(selectedOnePieceId = pickedId)
                }
                GarmentSlot.FOOTWEAR -> {
                    val items = if (confirmed != null) {
                        orderSlotValidFirst(confirmed, GarmentSlot.FOOTWEAR, current.selectedLane, now)
                    } else {
                        uiState.value.footwearItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex].id
                    if (current.selectedFootwearId == pickedId) current else current.copy(selectedFootwearId = pickedId)
                }
                GarmentSlot.ACCESSORY -> {
                    val items = if (confirmed != null) {
                        buildOptionalItems(confirmed, GarmentSlot.ACCESSORY, current.selectedLane, now)
                    } else {
                        uiState.value.accessoryItems
                    }
                    if (pageIndex !in items.indices) return@update current
                    val pickedId = items[pageIndex]?.id
                    if (current.selectedAccessoryId == pickedId) current else current.copy(selectedAccessoryId = pickedId)
                }
            }
        }
    }

    fun toggleSlotLock(slot: GarmentSlot) {
        val activeState = uiState.value
        controls.update { current ->
            val wasLocked = slot in current.lockedSlots
            val nextLocks = if (wasLocked) current.lockedSlots - slot else current.lockedSlots + slot
            if (wasLocked) {
                current.copy(lockedSlots = nextLocks)
            } else {
                // Pin the currently displayed garment ID for the newly locked slot so ordering shifts cannot alter it.
                when (slot) {
                    GarmentSlot.LAYER -> current.copy(
                        lockedSlots = nextLocks,
                        selectedLayerId = activeState.selectedLayer?.id ?: current.selectedLayerId,
                    )
                    GarmentSlot.TOP -> current.copy(
                        lockedSlots = nextLocks,
                        selectedTopId = activeState.selectedTop?.id ?: current.selectedTopId,
                    )
                    GarmentSlot.BOTTOM -> current.copy(
                        lockedSlots = nextLocks,
                        selectedBottomId = activeState.selectedBottom?.id ?: current.selectedBottomId,
                    )
                    GarmentSlot.ONE_PIECE -> current.copy(
                        lockedSlots = nextLocks,
                        selectedOnePieceId = activeState.selectedOnePiece?.id ?: current.selectedOnePieceId,
                    )
                    GarmentSlot.FOOTWEAR -> current.copy(
                        lockedSlots = nextLocks,
                        selectedFootwearId = activeState.selectedFootwear?.id ?: current.selectedFootwearId,
                    )
                    GarmentSlot.ACCESSORY -> current.copy(
                        lockedSlots = nextLocks,
                        selectedAccessoryId = activeState.selectedAccessory?.id ?: current.selectedAccessoryId,
                    )
                }
            }
        }
    }

    fun toggleOpenLayerOverlay() {
        controls.update { it.copy(openLayerOverlay = !it.openLayerOverlay) }
    }

    fun selectLane(lane: OccasionLane) {
        val activeState = uiState.value
        val confirmed = latestSnapshot?.garments?.filterNot { it.isDraft }
        val now = clockMs()
        controls.update { current ->
            val locked = current.lockedSlots
            val nextTopId = if (GarmentSlot.TOP in locked) {
                activeState.selectedTop?.id ?: current.selectedTopId
            } else {
                confirmed?.let {
                    orderSlotValidFirst(it, GarmentSlot.TOP, lane, now).firstOrNull()?.id
                }
            }
            val nextBottomId = if (GarmentSlot.BOTTOM in locked) {
                activeState.selectedBottom?.id ?: current.selectedBottomId
            } else {
                confirmed?.let {
                    orderSlotValidFirst(it, GarmentSlot.BOTTOM, lane, now).firstOrNull()?.id
                }
            }
            val nextOnePieceId = if (GarmentSlot.ONE_PIECE in locked) {
                activeState.selectedOnePiece?.id ?: current.selectedOnePieceId
            } else {
                confirmed?.let {
                    orderSlotValidFirst(it, GarmentSlot.ONE_PIECE, lane, now).firstOrNull()?.id
                }
            }
            val nextFootwearId = if (GarmentSlot.FOOTWEAR in locked) {
                activeState.selectedFootwear?.id ?: current.selectedFootwearId
            } else {
                confirmed?.let {
                    orderSlotValidFirst(it, GarmentSlot.FOOTWEAR, lane, now).firstOrNull()?.id
                }
            }
            val nextLayerId = if (GarmentSlot.LAYER in locked) {
                activeState.selectedLayer?.id
            } else {
                null
            }
            val nextAccessoryId = if (GarmentSlot.ACCESSORY in locked) {
                activeState.selectedAccessory?.id
            } else {
                null
            }
            current.copy(
                selectedLane = lane,
                selectedTopId = nextTopId,
                selectedBottomId = nextBottomId,
                selectedOnePieceId = nextOnePieceId,
                selectedFootwearId = nextFootwearId,
                selectedLayerId = nextLayerId,
                selectedAccessoryId = nextAccessoryId,
                neverPairTarget = null,
                feedbackBanner = null,
            )
        }
    }

    fun randomizeClean() {
        val snapshot = latestSnapshot ?: return
        val currentCtrl = controls.value
        val activeState = uiState.value
        val locked = currentCtrl.lockedSlots
        val confirmed = snapshot.garments.filterNot { it.isDraft }

        val activeModeSlots = buildSet {
            if (activeState.isOnePieceMode) {
                add(GarmentSlot.ONE_PIECE)
            } else {
                add(GarmentSlot.TOP)
                add(GarmentSlot.BOTTOM)
            }
            add(GarmentSlot.FOOTWEAR)
            add(GarmentSlot.LAYER)
            if (activeState.accessoryItems.size > 1) {
                add(GarmentSlot.ACCESSORY)
            }
        }

        if (activeModeSlots.all { it in locked }) {
            controls.update {
                it.copy(feedbackBanner = "All active slots are locked — unlock a slot to randomize.")
            }
            return
        }

        val now = clockMs()
        val scoringContext = latestContext ?: buildScoringContext(
            snapshot = snapshot,
            lane = currentCtrl.selectedLane,
            weather = snapshot.weather,
            tasteState = snapshot.tasteModel,
            nowEpochMs = now,
        )

        val lockedTop = if (!activeState.isOnePieceMode && GarmentSlot.TOP in locked) activeState.selectedTop else null
        val lockedBottom = if (!activeState.isOnePieceMode && GarmentSlot.BOTTOM in locked) activeState.selectedBottom else null
        val lockedOnePiece = if (activeState.isOnePieceMode && GarmentSlot.ONE_PIECE in locked) activeState.selectedOnePiece else null
        val lockedFootwear = if (GarmentSlot.FOOTWEAR in locked) activeState.selectedFootwear else null
        val layerLocked = GarmentSlot.LAYER in locked
        val lockedLayer = if (layerLocked) activeState.selectedLayer else null
        val accessoryLocked = GarmentSlot.ACCESSORY in locked
        val lockedAccessory = if (accessoryLocked) activeState.selectedAccessory else null

        var solverCloset = confirmed
        if (activeState.isOnePieceMode) {
            solverCloset = solverCloset.filterNot { it.slot == GarmentSlot.TOP || it.slot == GarmentSlot.BOTTOM }
        } else if (activeState.topItems.isNotEmpty() && activeState.bottomItems.isNotEmpty()) {
            solverCloset = solverCloset.filterNot { it.slot == GarmentSlot.ONE_PIECE }
        }
        if (layerLocked && lockedLayer == null) {
            solverCloset = solverCloset.filterNot { it.slot == GarmentSlot.LAYER }
        }
        if (accessoryLocked && lockedAccessory == null) {
            solverCloset = solverCloset.filterNot { it.slot == GarmentSlot.ACCESSORY }
        }

        val lockedGarments = listOfNotNull(
            lockedOnePiece,
            lockedTop,
            lockedBottom,
            lockedFootwear,
            lockedLayer,
            lockedAccessory,
        )

        val candidates = if (lockedGarments.isEmpty()) {
            scoringEngine.generateOutfits(
                garments = solverCloset,
                context = scoringContext,
                topK = RANDOMIZE_EVAL_FETCH_LIMIT,
                diverse = false,
                neuralScorer = neuralScorer,
            ).outfits
        } else {
            scoringEngine.solveLockedItem(
                closet = solverCloset,
                request = LockItemRequest(
                    lockedGarments = lockedGarments,
                    context = scoringContext,
                    topK = RANDOMIZE_EVAL_FETCH_LIMIT,
                    diverse = false,
                    ignoreLockedItemCooldown = false,
                ),
                neuralScorer = neuralScorer,
            ).outfits
        }

        val top20RuleValid = candidates
            .filter { it.ruleScore >= MIN_RANDOMIZE_RULE_SCORE }
            .take(RANDOMIZE_POOL_LIMIT)

        if (top20RuleValid.isEmpty()) {
            controls.update {
                it.copy(feedbackBanner = "No clean 75+ Match mix found while honoring locked slots.")
            }
            return
        }

        val currentKey = activeState.activeOutfit?.let { OutfitActionHelper.outfitKey(it) }
        val pool = top20RuleValid
            .filterNot { OutfitActionHelper.outfitKey(it) == currentKey }
            .ifEmpty { top20RuleValid }
        val chosen = pool[random.nextInt(pool.size)]

        controls.update { current ->
            current.copy(
                isOnePieceMode = chosen.isOnePiece,
                selectedTopId = chosen.top?.id,
                selectedBottomId = chosen.bottom?.id,
                selectedOnePieceId = chosen.onePiece?.id,
                selectedFootwearId = chosen.footwear.id,
                selectedLayerId = chosen.layer?.id,
                selectedAccessoryId = chosen.accessory?.id,
                feedbackBanner = null,
            )
        }
    }

    fun onRateOutfit(rating: OutfitRatingLevel) {
        val ctrl = controls.value
        if (ctrl.isSubmittingFeedback) return
        val outfit = uiState.value.activeOutfit ?: return

        val key = OutfitActionHelper.outfitKey(outfit)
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
                        lane = lane,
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

    fun onWoreThis() {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        val outfit = state.activeOutfit ?: return
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                isOnePieceMode = outfit.isOnePiece,
                selectedTopId = outfit.top?.id,
                selectedBottomId = outfit.bottom?.id,
                selectedOnePieceId = outfit.onePiece?.id,
                selectedFootwearId = outfit.footwear.id,
                selectedLayerId = outfit.layer?.id,
                selectedAccessoryId = outfit.accessory?.id,
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            try {
                OutfitActionHelper.recordWoreThis(
                    repository = repository,
                    outfit = outfit,
                    lane = state.selectedLane,
                    weather = state.weather,
                    nowEpochMs = clockMs(),
                )
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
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

    fun openNeverPairDialog() {
        val outfit = uiState.value.activeOutfit ?: return
        controls.update { it.copy(neverPairTarget = outfit) }
    }

    fun dismissNeverPairDialog() {
        controls.update { it.copy(neverPairTarget = null) }
    }

    fun confirmNeverPair(itemId1: String, itemId2: String) {
        val state = uiState.value
        if (controls.value.isSubmittingFeedback) return
        val outfit = controls.value.neverPairTarget ?: state.activeOutfit ?: return
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                neverPairTarget = null,
                isOnePieceMode = outfit.isOnePiece,
                selectedTopId = outfit.top?.id,
                selectedBottomId = outfit.bottom?.id,
                selectedOnePieceId = outfit.onePiece?.id,
                selectedFootwearId = outfit.footwear.id,
                selectedLayerId = outfit.layer?.id,
                selectedAccessoryId = outfit.accessory?.id,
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
                        feedbackBanner = "Pair permanently vetoed.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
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

    fun dismissBanner() {
        controls.update { it.copy(feedbackBanner = null) }
    }

    fun updateConstraintRepairQuery(query: String) {
        val sanitized = query.filterNot { it.isISOControl() }.take(MAX_REPAIR_QUERY_LENGTH)
        controls.update { it.copy(constraintRepairQuery = sanitized) }
    }

    fun submitConstraintRepair() {
        val ctrl = controls.value
        if (ctrl.isRepairingConstraints) return
        val prompt = ctrl.constraintRepairQuery.trim()
        if (prompt.isEmpty()) {
            controls.update { it.copy(activeRepairPlan = null, isRepairRuleSaved = false) }
            return
        }
        val snapshot = latestSnapshot ?: return
        val now = clockMs()
        val baseOutfit = uiState.value.activeOutfit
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
                lane = ctrl.selectedLane,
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

    fun applyRepairInStudio() {
        val plan = controls.value.activeRepairPlan ?: return
        val repaired = plan.proposal.candidateOutfit ?: return
        val activeState = uiState.value
        controls.update { current ->
            val adjustedLocks = buildSet {
                addAll(current.lockedSlots)
                if (activeState.selectedTop?.id != repaired.top?.id) remove(GarmentSlot.TOP)
                if (activeState.selectedBottom?.id != repaired.bottom?.id) remove(GarmentSlot.BOTTOM)
                if (activeState.selectedOnePiece?.id != repaired.onePiece?.id) remove(GarmentSlot.ONE_PIECE)
                if (activeState.selectedFootwear?.id != repaired.footwear.id) remove(GarmentSlot.FOOTWEAR)
                if (activeState.selectedLayer?.id != repaired.layer?.id) remove(GarmentSlot.LAYER)
                if (activeState.selectedAccessory?.id != repaired.accessory?.id) remove(GarmentSlot.ACCESSORY)
            }
            current.copy(
                selectedLane = plan.parsedLane,
                isOnePieceMode = repaired.isOnePiece,
                selectedTopId = repaired.top?.id,
                selectedBottomId = repaired.bottom?.id,
                selectedOnePieceId = repaired.onePiece?.id,
                selectedFootwearId = repaired.footwear.id,
                selectedLayerId = repaired.layer?.id,
                selectedAccessoryId = repaired.accessory?.id,
                lockedSlots = adjustedLocks,
                activeRepairPlan = null,
                isRepairRuleSaved = false,
                neverPairTarget = null,
                feedbackBanner = "Applied repaired outfit in Studio.",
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

    fun dismissConstraintRepair() {
        controls.update {
            it.copy(
                activeRepairPlan = null,
                isRepairRuleSaved = false,
            )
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

    private suspend fun buildScoringContext(
        snapshot: StudioClosetSnapshot?,
        lane: OccasionLane,
        weather: WeatherContext,
        tasteState: UserTasteModelState?,
        nowEpochMs: Long,
    ): ScoringContext {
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
            lane = lane,
            weather = weather,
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

    private fun buildScoringContext(
        snapshot: StudioClosetSnapshot,
        lane: OccasionLane,
        weather: WeatherContext,
        tasteState: UserTasteModelState?,
        nowEpochMs: Long,
    ): ScoringContext = ScoringContext.fromProfiles(
        lane = lane,
        weather = weather,
        nowEpochMs = nowEpochMs,
        profiles = snapshot.profiles,
        pairEdges = snapshot.edges,
        totalLoggedWears = snapshot.totalWoreCount,
        embeddingsByGarmentId = snapshot.embeddingsByGarmentId,
        preferenceFeedbackCount = maxOf(
            TasteGraphEngine.estimatePreferenceFeedbackCount(snapshot.edges),
            tasteState?.updateCount ?: 0,
        ),
        banditState = tasteState,
    )

    internal companion object {
        private const val RECENT_LOGS_LIMIT = 200
        private const val MAX_REPAIR_QUERY_LENGTH = 160
        internal const val MIN_RANDOMIZE_RULE_SCORE = 75.0
        internal const val RANDOMIZE_POOL_LIMIT = 20
        private const val RANDOMIZE_EVAL_FETCH_LIMIT = 100

        fun buildOptionalItems(
            garments: List<Garment>,
            slot: GarmentSlot,
            lane: OccasionLane,
            nowEpochMs: Long,
        ): List<Garment?> =
            listOf<Garment?>(null) + orderSlotValidFirst(garments, slot, lane, nowEpochMs)

        fun buildLayerItems(
            garments: List<Garment>,
            lane: OccasionLane,
            nowEpochMs: Long,
        ): List<Garment?> = buildOptionalItems(garments, GarmentSlot.LAYER, lane, nowEpochMs)

        fun orderSlotValidFirst(
            garments: List<Garment>,
            slot: GarmentSlot,
            lane: OccasionLane,
            nowEpochMs: Long,
        ): List<Garment> = garments
            .filter { !it.isDraft && it.slot == slot }
            .sortedWith(
                compareBy<Garment>(
                    { !it.supportsLane(lane) },
                    { it.isOnCooldown(nowEpochMs) },
                    { it.name.lowercase() },
                    { it.id },
                ),
            )

        private fun resolveOptionalPageIndex(
            items: List<Garment?>,
            selectedId: String?,
        ): Int {
            if (items.isEmpty()) return 0
            if (selectedId == null) return 0
            val idx = items.indexOfFirst { it?.id == selectedId }
            return if (idx >= 0) idx else 0
        }

        private fun resolveRequiredPageIndex(
            items: List<Garment>,
            selectedId: String?,
        ): Int {
            if (items.isEmpty()) return 0
            if (selectedId == null) return 0
            val idx = items.indexOfFirst { it.id == selectedId }
            return if (idx >= 0) idx else 0
        }

        fun explainActiveVeto(
            reason: VetoReason,
            top: Garment?,
            bottom: Garment?,
            onePiece: Garment? = null,
            footwear: Garment,
            layer: Garment?,
            accessory: Garment? = null,
            lane: OccasionLane,
            weather: WeatherContext,
            nowEpochMs: Long,
        ): String {
            val activePieces = listOfNotNull(onePiece, top, bottom, footwear, layer, accessory)
            return when (reason) {
                VetoReason.COOLDOWN -> {
                    val cooldownNames = activePieces
                        .filter { it.isOnCooldown(nowEpochMs) }
                        .joinToString(", ") { it.name }
                    if (cooldownNames.isNotBlank()) {
                        "Veto: In laundry cooldown ($cooldownNames)."
                    } else {
                        "Veto: One or more selected pieces are in laundry cooldown."
                    }
                }
                VetoReason.LANE_LOCK -> {
                    val offLaneNames = activePieces
                        .filter { !it.supportsLane(lane) }
                        .joinToString(", ") { it.name }
                    if (offLaneNames.isNotBlank()) {
                        "Veto: $offLaneNames not tagged for ${lane.displayName}."
                    } else {
                        "Veto: Combination does not match ${lane.displayName} lane."
                    }
                }
                VetoReason.PERMANENT_PAIR_VETO ->
                    "Veto: Pair marked Never Pair."
                VetoReason.FORMALITY_BAND ->
                    "Veto: Formality gap across pieces exceeds 1 level."
                VetoReason.PATTERN_CLASH ->
                    "Veto: Multiple busy or graphic patterns clash."
                VetoReason.DOUBLE_DENIM_LOW_CONTRAST ->
                    "Veto: Double denim washes lack contrast."
                VetoReason.FABRIC_CLASH ->
                    "Veto: Athletic poly clashes with structured formal fabric."
                VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER ->
                    if (layer != null) {
                        "Veto: Too warm (${weather.tempC.roundToInt()}°C) for heavy ${layer.name}."
                    } else {
                        "Veto: Weather too warm (>24°C) for a heavy outer layer."
                    }
                VetoReason.WEATHER_REQUIRES_WARM_LAYER ->
                    "Veto: Cool weather (${weather.tempC.roundToInt()}°C) needs a mid/heavy top or layer."
                VetoReason.RAIN_SENSITIVE_FOOTWEAR ->
                    "Veto: Rain (${weather.precipProb.roundToInt()}%) with rain-sensitive ${footwear.name}."
                VetoReason.BULKY_HOODIE_LAYER ->
                    "Veto: Bulky hoodie (${top?.name ?: onePiece?.name ?: "upper"}) needs a relaxed outer layer or no layer."
            }
        }

        private fun reconstructPersistedRatings(
            recentLogs: List<OutfitLog>,
        ): Map<String, OutfitRatingLevel> {
            if (recentLogs.isEmpty()) return emptyMap()
            val ratedLogs = recentLogs.filter { it.action == OutfitAction.RATED }
            if (ratedLogs.isEmpty()) return emptyMap()
            val reconstructed = LinkedHashMap<String, OutfitRatingLevel>()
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

        private fun reconcileRatings(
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
    }
}
