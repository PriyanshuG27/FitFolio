package com.fitfolio.feature.morningfeed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationStats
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
import java.util.Calendar
import javax.inject.Inject

data class MorningFeedUiState(
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val weather: WeatherContext = WeatherContext(),
    val outfits: List<OutfitCandidate> = emptyList(),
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
)

private data class FeedControlsState(
    val selectedLane: OccasionLane,
    val isSubmittingFeedback: Boolean = false,
    val showWeatherSheet: Boolean = false,
    val activeSwapState: SwapSheetState? = null,
    val neverPairTarget: OutfitCandidate? = null,
    val feedbackBanner: String? = null,
)

private data class FeedClosetSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val weather: WeatherContext,
    val totalWoreCount: Int,
)

@HiltViewModel
class MorningFeedViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
    initialLane: OccasionLane,
) : ViewModel() {

    @Inject
    constructor(repository: WardrobeRepository) : this(
        repository = repository,
        scoringEngine = OutfitScoringEngine.Default,
        clockMs = System::currentTimeMillis,
        initialLane = defaultLaneForTime(System.currentTimeMillis()),
    )

    private val controls = MutableStateFlow(FeedControlsState(selectedLane = initialLane))
    private var latestSnapshot: FeedClosetSnapshot? = null
    private var latestContext: ScoringContext? = null

    private val closetSnapshotFlow = combine(
        repository.observeGarments(),
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeWeather(),
        repository.observeTotalWoreCount(),
    ) { garments, edges, profiles, weather, totalWore ->
        FeedClosetSnapshot(
            garments = garments,
            edges = edges,
            profiles = profiles,
            weather = weather ?: WeatherContext(),
            totalWoreCount = totalWore,
        )
    }

    val uiState: StateFlow<MorningFeedUiState> = combine(
        closetSnapshotFlow,
        controls,
    ) { snapshot, ctrl ->
        latestSnapshot = snapshot
        val now = clockMs()
        val scoringContext = ScoringContext.fromProfiles(
            lane = ctrl.selectedLane,
            weather = snapshot.weather,
            nowEpochMs = now,
            profiles = snapshot.profiles,
            pairEdges = snapshot.edges,
            totalLoggedWears = snapshot.totalWoreCount,
        )
        latestContext = scoringContext

        val result = scoringEngine.generateOutfits(
            garments = snapshot.garments,
            context = scoringContext,
            topK = 15,
            diverse = true,
        )

        val emptyReason = if (snapshot.garments.isNotEmpty() && result.outfits.isEmpty()) {
            OutfitActionHelper.explainDominantVeto(result.stats.vetoCounts)
        } else {
            null
        }

        MorningFeedUiState(
            selectedLane = ctrl.selectedLane,
            weather = snapshot.weather,
            outfits = result.outfits,
            stats = result.stats,
            totalGarments = snapshot.garments.size,
            totalWoreCount = snapshot.totalWoreCount,
            emptyReason = emptyReason,
            isLoading = false,
            isSubmittingFeedback = ctrl.isSubmittingFeedback,
            showWeatherSheet = ctrl.showWeatherSheet,
            activeSwapState = ctrl.activeSwapState,
            neverPairTarget = ctrl.neverPairTarget,
            feedbackBanner = ctrl.feedbackBanner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MorningFeedUiState(selectedLane = initialLane),
    )

    fun selectLane(lane: OccasionLane) {
        controls.update {
            it.copy(
                selectedLane = lane,
                activeSwapState = null,
                neverPairTarget = null,
                feedbackBanner = null,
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
                        feedbackBanner = "Logged outfit! Laundry rotation & taste graph updated.",
                    )
                }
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
                        feedbackBanner = "Swapped ${swappedSlot.name.lowercase()} — ${replacementOutfit.label()}",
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

    internal companion object {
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
