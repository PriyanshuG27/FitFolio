package com.fitfolio.feature.wardrobe.lock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.SwapPreference
import com.fitfolio.core.ui.components.SwapSheetState
import com.fitfolio.core.ui.components.SwappedLookPin
import com.fitfolio.core.weather.OpenMeteoClient
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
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

data class LockItemBuilderUiState(
    val lockedGarment: Garment? = null,
    val lockedInLaundry: Boolean = false,
    val ignoreLockedCooldown: Boolean = true,
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val weather: WeatherContext = WeatherContext(),
    val outfits: List<OutfitCandidate> = emptyList(),
    val stats: GenerationStats? = null,
    val emptyReason: String? = null,
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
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
    val swapComparisonsByOutfitKey: Map<String, SwappedLookPin> = emptyMap(),
)

private data class LockControlsState(
    val garmentId: String? = null,
    val selectedLane: OccasionLane? = null,
    val ignoreLockedCooldown: Boolean = true,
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
    val pinnedSwaps: List<SwappedLookPin> = emptyList(),
)

private data class WardrobeSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
    val embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    val banditState: UserTasteModelState? = null,
)

@HiltViewModel
class LockItemBuilderViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
    private val weatherRepository: WeatherRepository? = null,
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        weatherRepository: WeatherRepository,
        neuralScorer: NeuralCompatibilityScorer,
    ) : this(
        repository = repository,
        scoringEngine = OutfitScoringEngine(neuralScorer = neuralScorer),
        clockMs = System::currentTimeMillis,
        weatherRepository = weatherRepository,
    )

    private val controls = MutableStateFlow(LockControlsState())
    private val embeddingsByIdFlow = MutableStateFlow<Map<String, GarmentEmbedding>>(emptyMap())
    private var latestSnapshot: WardrobeSnapshot? = null
    private var latestContext: ScoringContext? = null
    private var citySearchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeGarments().collect {
                embeddingsByIdFlow.value = runCatching {
                    repository.getAllEmbeddings().associateBy { emb -> emb.garmentId }
                }.getOrDefault(emptyMap())
            }
        }
        if (weatherRepository != null) {
            viewModelScope.launch {
                executeWeatherSync { weatherRepository.syncIfStale(forceRefresh = false) }
            }
        }
    }

    private val coreWardrobeFlow = combine(
        repository.observeGarments(),
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeWeather(),
        repository.observeTotalWoreCount(),
    ) { garments, edges, profiles, weather, totalWore ->
        WardrobeSnapshot(
            garments = garments,
            edges = edges,
            profiles = profiles,
            weather = weather ?: WeatherContext(),
            totalWoreCount = totalWore,
        )
    }

    private val wardrobeSnapshotFlow = combine(
        coreWardrobeFlow,
        embeddingsByIdFlow,
        repository.observeUserTasteModel(),
    ) { base, embeddings, taste ->
        base.copy(
            embeddingsByGarmentId = embeddings,
            banditState = taste,
        )
    }

    private val selectedLocationFlow: Flow<WeatherLocation?> =
        weatherRepository?.selectedLocation ?: flowOf(null)

    private val presetCityNames: List<String> =
        weatherRepository?.presetCities()?.map { it.name }.orEmpty()

    val uiState: StateFlow<LockItemBuilderUiState> = combine(
        wardrobeSnapshotFlow,
        controls,
        selectedLocationFlow,
    ) { snapshot, ctrl, location ->
        latestSnapshot = snapshot
        val targetId = ctrl.garmentId
        if (targetId == null) {
            return@combine LockItemBuilderUiState(
                isLoading = true,
                weatherLocationName = location?.displayLabel,
                presetCities = presetCityNames,
            )
        }
        val locked = snapshot.garments.firstOrNull { it.id == targetId }
        if (locked == null) {
            return@combine LockItemBuilderUiState(
                isLoading = false,
                notFound = true,
                weatherLocationName = location?.displayLabel,
                presetCities = presetCityNames,
            )
        }

        val now = clockMs()
        val lane = ctrl.selectedLane ?: locked.occasions.firstOrNull() ?: OccasionLane.COLLEGE
        val scoringContext = ScoringContext.fromProfiles(
            lane = lane,
            weather = snapshot.weather,
            nowEpochMs = now,
            profiles = snapshot.profiles,
            pairEdges = snapshot.edges,
            totalLoggedWears = snapshot.totalWoreCount,
            preferenceFeedbackCount = TasteGraphEngine.estimatePreferenceFeedbackCount(snapshot.edges),
            banditState = snapshot.banditState,
            embeddingsByGarmentId = snapshot.embeddingsByGarmentId,
        )
        latestContext = scoringContext

        val result = scoringEngine.solveLockedItem(
            closet = snapshot.garments,
            request = LockItemRequest(
                lockedGarments = listOf(locked),
                context = scoringContext,
                topK = 15,
                diverse = true,
                ignoreLockedItemCooldown = ctrl.ignoreLockedCooldown,
            ),
        )
        val (displayedOutfits, swapComparisons) = OutfitActionHelper.applyPinnedSwaps(
            generated = result.outfits,
            pins = ctrl.pinnedSwaps,
        ) { cand ->
            scoringEngine.scoreOutfit(
                top = cand.top,
                bottom = cand.bottom,
                footwear = cand.footwear,
                layer = cand.layer,
                context = scoringContext,
                closetForDiagnosis = snapshot.garments,
            )
        }
        val emptyReason = if (displayedOutfits.isEmpty()) {
            OutfitActionHelper.explainDominantVeto(result.stats.vetoCounts)
        } else {
            null
        }

        LockItemBuilderUiState(
            lockedGarment = locked,
            lockedInLaundry = locked.isOnCooldown(now),
            ignoreLockedCooldown = ctrl.ignoreLockedCooldown,
            selectedLane = lane,
            weather = snapshot.weather,
            outfits = displayedOutfits,
            stats = result.stats,
            emptyReason = emptyReason,
            isLoading = false,
            notFound = false,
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
            swapComparisonsByOutfitKey = swapComparisons,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LockItemBuilderUiState(
            weatherLocationName = weatherRepository?.selectedLocation?.value?.displayLabel,
            presetCities = presetCityNames,
        ),
    )

    fun loadLockedGarment(garmentId: String) {
        controls.update { current ->
            if (current.garmentId == garmentId) {
                current
            } else {
                current.copy(
                    garmentId = garmentId,
                    selectedLane = null,
                    activeSwapState = null,
                    neverPairTarget = null,
                    feedbackBanner = null,
                    pinnedSwaps = emptyList(),
                )
            }
        }
    }

    fun selectLane(lane: OccasionLane) {
        controls.update { it.copy(selectedLane = lane, feedbackBanner = null, pinnedSwaps = emptyList()) }
    }

    fun toggleIgnoreLockedCooldown() {
        controls.update { it.copy(ignoreLockedCooldown = !it.ignoreLockedCooldown) }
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
                    pinnedSwaps = emptyList(),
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
        controls.update { it.copy(isSubmittingFeedback = true, feedbackBanner = null) }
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
                        pinnedSwaps = emptyList(),
                        feedbackBanner = "Logged outfit wear & updated taste graph.",
                    )
                }
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not record wear log.",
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

    fun dismissSwapSheet() {
        controls.update { it.copy(activeSwapState = null) }
    }

    fun confirmSwap(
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
                controls.update {
                    it.copy(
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
        val key = OutfitActionHelper.outfitKey(outfit)
        val pin = controls.value.pinnedSwaps.firstOrNull { OutfitActionHelper.outfitKey(it.replacementOutfit) == key }
            ?: return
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
                controls.update {
                    it.copy(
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
}
