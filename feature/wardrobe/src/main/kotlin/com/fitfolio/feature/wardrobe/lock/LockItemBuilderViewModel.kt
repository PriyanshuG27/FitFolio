package com.fitfolio.feature.wardrobe.lock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.SwapSheetState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
)

private data class WardrobeSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
)

@HiltViewModel
class LockItemBuilderViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
) : ViewModel() {

    @Inject
    constructor(repository: WardrobeRepository) : this(
        repository = repository,
        scoringEngine = OutfitScoringEngine.Default,
        clockMs = System::currentTimeMillis,
    )

    private val controls = MutableStateFlow(LockControlsState())
    private var latestSnapshot: WardrobeSnapshot? = null
    private var latestContext: ScoringContext? = null

    private val wardrobeSnapshotFlow = combine(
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

    val uiState: StateFlow<LockItemBuilderUiState> = combine(
        wardrobeSnapshotFlow,
        controls,
    ) { snapshot, ctrl ->
        latestSnapshot = snapshot
        val targetId = ctrl.garmentId
        if (targetId == null) {
            return@combine LockItemBuilderUiState(isLoading = true)
        }
        val locked = snapshot.garments.firstOrNull { it.id == targetId }
        if (locked == null) {
            return@combine LockItemBuilderUiState(
                isLoading = false,
                notFound = true,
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
        val emptyReason = if (result.outfits.isEmpty()) {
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
            outfits = result.outfits,
            stats = result.stats,
            emptyReason = emptyReason,
            isLoading = false,
            notFound = false,
            isSubmittingFeedback = ctrl.isSubmittingFeedback,
            showWeatherSheet = ctrl.showWeatherSheet,
            activeSwapState = ctrl.activeSwapState,
            neverPairTarget = ctrl.neverPairTarget,
            feedbackBanner = ctrl.feedbackBanner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LockItemBuilderUiState(),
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
                )
            }
        }
    }

    fun selectLane(lane: OccasionLane) {
        controls.update { it.copy(selectedLane = lane, feedbackBanner = null) }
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
            controls.update { it.copy(showWeatherSheet = false) }
        }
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
        if (controls.value.isSubmittingFeedback) return
        controls.update {
            it.copy(
                isSubmittingFeedback = true,
                activeSwapState = null,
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
                        feedbackBanner = "Updated affinities from swap — ${replacementOutfit.label()}",
                    )
                }
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingFeedback = false,
                        feedbackBanner = "Could not record swap feedback.",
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
