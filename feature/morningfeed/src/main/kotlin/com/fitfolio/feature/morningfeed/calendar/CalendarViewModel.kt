package com.fitfolio.feature.morningfeed.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.theme.LookArchetypeNamer
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.feature.morningfeed.MorningFeedViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TimeZone
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

data class CalendarDayCellUi(
    val dateIso: String,
    val dayOfMonth: Int,
    val dayOfWeekShort: String,
    val isToday: Boolean,
    val isPast: Boolean,
    val isInDisplayedMonth: Boolean,
    val isSelected: Boolean,
    val woreCount: Int,
    val hasPlannedOutfit: Boolean,
    val forecast: DailyWeatherForecast? = null,
)

data class CalendarWornLogUi(
    val log: OutfitLog,
    val garments: List<Garment>,
    val summaryTitle: String,
)

data class CalendarPlannedOutfitUi(
    val planned: PlannedOutfit,
    val garments: List<Garment>,
    val resolvedCandidate: OutfitCandidate? = null,
    val allCleanAndPresent: Boolean = false,
)

data class CalendarFavoriteUi(
    val favorite: FavoriteOutfit,
    val garments: List<Garment>,
    val resolvedCandidate: OutfitCandidate? = null,
)

data class CalendarUiState(
    val todayIso: String = "",
    val selectedDateIso: String = "",
    val displayedMonthTitle: String = "",
    val isMonthExpanded: Boolean = false,
    val dayCells: List<CalendarDayCellUi> = emptyList(),
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val selectedDayForecast: DailyWeatherForecast? = null,
    val selectedPlannedOutfit: CalendarPlannedOutfitUi? = null,
    val selectedDayWornLogs: List<CalendarWornLogUi> = emptyList(),
    val favorites: List<CalendarFavoriteUi> = emptyList(),
    val weeklyForecasts: List<DailyWeatherForecast> = emptyList(),
    val weatherLocationName: String? = null,
    val isRefreshingForecast: Boolean = false,
    val isAutoPlanning: Boolean = false,
    val isSubmittingAction: Boolean = false,
    val isLoading: Boolean = true,
    val feedbackBanner: String? = null,
)

private data class CalendarControlsState(
    val selectedDateIso: String,
    val displayedYear: Int,
    val displayedMonthZeroBased: Int,
    val isMonthExpanded: Boolean = false,
    val selectedLane: OccasionLane = OccasionLane.COLLEGE,
    val isRefreshingForecast: Boolean = false,
    val isAutoPlanning: Boolean = false,
    val isSubmittingAction: Boolean = false,
    val feedbackBanner: String? = null,
)

private data class CalendarTasteSnapshot(
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val tasteModel: UserTasteModelState?,
    val totalWoreCount: Int,
    val currentWeather: WeatherContext,
)

private data class CalendarScheduleSnapshot(
    val recentLogs: List<OutfitLog>,
    val plannedOutfits: List<PlannedOutfit>,
    val favorites: List<FavoriteOutfit>,
    val weeklyForecasts: List<DailyWeatherForecast>,
)

private data class CalendarDataSnapshot(
    val garments: List<Garment>,
    val embeddingsByGarmentId: Map<String, GarmentEmbedding>,
    val taste: CalendarTasteSnapshot,
    val schedule: CalendarScheduleSnapshot,
)

@HiltViewModel
class CalendarViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine,
    private val clockMs: () -> Long,
    private val weatherRepository: WeatherRepository? = null,
    private val neuralScorer: NeuralCompatibilityScorer? = null,
    private val timeZone: TimeZone = TimeZone.getDefault(),
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        weatherRepository: WeatherRepository,
        neuralScorer: NeuralCompatibilityScorer,
    ) : this(
        repository = repository,
        scoringEngine = OutfitScoringEngine.Default,
        clockMs = System::currentTimeMillis,
        weatherRepository = weatherRepository,
        neuralScorer = neuralScorer,
        timeZone = TimeZone.getDefault(),
    )

    private val initialTodayIso = CalendarDateUtil.epochMsToIsoDate(clockMs(), timeZone)
    private val initialDateParts = CalendarDateUtil.parseIsoDateParts(initialTodayIso)
        ?: Triple(2026, 0, 1)

    private val controls = MutableStateFlow(
        CalendarControlsState(
            selectedDateIso = initialTodayIso,
            displayedYear = initialDateParts.first,
            displayedMonthZeroBased = initialDateParts.second,
            selectedLane = MorningFeedViewModel.defaultLaneForTime(clockMs()),
        ),
    )

    private var latestSnapshot: CalendarDataSnapshot? = null

    init {
        if (weatherRepository != null) {
            viewModelScope.launch {
                refreshWeeklyForecastInternal(forceRefresh = false)
            }
        }
    }

    private val tasteFlow = combine(
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeUserTasteModel(),
        repository.observeTotalWoreCount(),
        repository.observeWeather(),
    ) { edges, profiles, tasteModel, totalWoreCount, weather ->
        CalendarTasteSnapshot(
            edges = edges,
            profiles = profiles,
            tasteModel = tasteModel,
            totalWoreCount = totalWoreCount,
            currentWeather = weather ?: WeatherContext(),
        )
    }

    private val weeklyForecastFlow: Flow<List<DailyWeatherForecast>> =
        weatherRepository?.observeWeeklyForecast() ?: repository.observeWeeklyForecastCache()

    private val scheduleFlow = combine(
        repository.observeRecentLogs(RECENT_LOGS_LIMIT),
        repository.observePlannedOutfits(),
        repository.observeFavoriteOutfits(),
        weeklyForecastFlow,
    ) { logs, planned, favorites, weeklyForecasts ->
        CalendarScheduleSnapshot(
            recentLogs = logs,
            plannedOutfits = planned,
            favorites = favorites,
            weeklyForecasts = weeklyForecasts,
        )
    }

    private val dataFlow = combine(
        repository.observeGarments(),
        tasteFlow,
        scheduleFlow,
    ) { garments, taste, schedule ->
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
        CalendarDataSnapshot(
            garments = garments,
            embeddingsByGarmentId = embeddings,
            taste = taste,
            schedule = schedule,
        )
    }

    private val locationNameFlow: Flow<String?> = weatherRepository?.selectedLocation?.let { locFlow ->
        combine(locFlow, flowOf(Unit)) { loc, _ -> loc.displayLabel }
    } ?: flowOf(null)

    val uiState: StateFlow<CalendarUiState> = combine(
        dataFlow,
        controls,
        locationNameFlow,
    ) { snapshot, ctrl, locationName ->
        latestSnapshot = snapshot
        val now = clockMs()
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, timeZone)
        val allById = snapshot.garments.associateBy { it.id }
        val confirmedGarments = snapshot.garments.filterNot { it.isDraft }
        val confirmedById = confirmedGarments.associateBy { it.id }

        val woreLogs = snapshot.schedule.recentLogs.filter { it.action == OutfitAction.WORE }
        val woreByDate = woreLogs.groupBy { CalendarDateUtil.epochMsToIsoDate(it.loggedAtEpochMs, timeZone) }
        val plannedByDate = snapshot.schedule.plannedOutfits.associateBy { it.dateIso }
        val forecastByDate = snapshot.schedule.weeklyForecasts.associateBy { it.dateIso }

        val seedCells = if (ctrl.isMonthExpanded) {
            CalendarDateUtil.buildMonthCells(
                year = ctrl.displayedYear,
                monthZeroBased = ctrl.displayedMonthZeroBased,
                todayIso = todayIso,
                timeZone = timeZone,
            )
        } else {
            CalendarDateUtil.buildWeekCells(
                anchorDateIso = ctrl.selectedDateIso,
                todayIso = todayIso,
                displayedMonthZeroBased = ctrl.displayedMonthZeroBased,
                timeZone = timeZone,
            )
        }

        val dayCells = seedCells.map { seed ->
            CalendarDayCellUi(
                dateIso = seed.dateIso,
                dayOfMonth = seed.dayOfMonth,
                dayOfWeekShort = seed.dayOfWeekShort,
                isToday = seed.isToday,
                isPast = seed.isPast,
                isInDisplayedMonth = seed.isInDisplayedMonth,
                isSelected = seed.dateIso == ctrl.selectedDateIso,
                woreCount = woreByDate[seed.dateIso]?.size ?: 0,
                hasPlannedOutfit = seed.dateIso in plannedByDate,
                forecast = forecastByDate[seed.dateIso],
            )
        }

        val selectedForecast = forecastByDate[ctrl.selectedDateIso]
        val dayWeather = selectedForecast?.toWeatherContext() ?: snapshot.taste.currentWeather
        val dayProjectedMs = CalendarDateUtil.projectedEpochMsForDate(ctrl.selectedDateIso, now, timeZone)
        val dayContext = buildScoringContext(
            snapshot = snapshot,
            lane = ctrl.selectedLane,
            weather = dayWeather,
            nowEpochMs = dayProjectedMs,
        )

        val selectedPlanned = plannedByDate[ctrl.selectedDateIso]?.let { plan ->
            val resolvedGarments = OutfitSlotResolver.resolveExistingGarments(
                topId = plan.topId,
                bottomId = plan.bottomId,
                onePieceId = plan.onePieceId,
                footwearId = plan.footwearId,
                layerId = plan.layerId,
                accessoryIds = plan.accessoryIds,
                garmentsById = allById,
            )
            val resolvedCandidate = OutfitSlotResolver.resolveCandidateIfCleanAndPresent(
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
                scoringContext = dayContext,
                neuralScorer = neuralScorer,
                nowEpochMs = now,
            )
            CalendarPlannedOutfitUi(
                planned = plan,
                garments = resolvedGarments,
                resolvedCandidate = resolvedCandidate,
                allCleanAndPresent = resolvedCandidate != null,
            )
        }

        val selectedWornLogs = woreByDate[ctrl.selectedDateIso].orEmpty().map { log ->
            val garments = OutfitSlotResolver.resolveExistingGarments(
                topId = log.topId,
                bottomId = log.bottomId,
                onePieceId = log.onePieceId,
                footwearId = log.footwearId,
                layerId = log.layerId,
                accessoryIds = log.accessoryIds,
                garmentsById = allById,
            )
            val summaryTitle = garments.joinToString(" + ") { it.name }
                .ifBlank { "${log.lane.displayName} look" }
            CalendarWornLogUi(
                log = log,
                garments = garments,
                summaryTitle = summaryTitle,
            )
        }

        val favoritesUi = snapshot.schedule.favorites.map { fav ->
            val garments = OutfitSlotResolver.resolveExistingGarments(
                topId = fav.topId,
                bottomId = fav.bottomId,
                onePieceId = fav.onePieceId,
                footwearId = fav.footwearId,
                layerId = fav.layerId,
                accessoryIds = fav.accessoryIds,
                garmentsById = allById,
            )
            val candidate = OutfitSlotResolver.resolveCandidateIfCleanAndPresent(
                topId = fav.topId,
                bottomId = fav.bottomId,
                onePieceId = fav.onePieceId,
                footwearId = fav.footwearId,
                layerId = fav.layerId,
                accessoryIds = fav.accessoryIds,
                lane = fav.lane,
                confirmedCloset = confirmedGarments,
                confirmedById = confirmedById,
                scoringEngine = scoringEngine,
                scoringContext = dayContext,
                neuralScorer = neuralScorer,
                nowEpochMs = dayProjectedMs,
            )
            CalendarFavoriteUi(
                favorite = fav,
                garments = garments,
                resolvedCandidate = candidate,
            )
        }

        CalendarUiState(
            todayIso = todayIso,
            selectedDateIso = ctrl.selectedDateIso,
            displayedMonthTitle = CalendarDateUtil.monthTitle(
                ctrl.displayedYear,
                ctrl.displayedMonthZeroBased,
            ),
            isMonthExpanded = ctrl.isMonthExpanded,
            dayCells = dayCells,
            selectedLane = ctrl.selectedLane,
            selectedDayForecast = selectedForecast,
            selectedPlannedOutfit = selectedPlanned,
            selectedDayWornLogs = selectedWornLogs,
            favorites = favoritesUi,
            weeklyForecasts = snapshot.schedule.weeklyForecasts,
            weatherLocationName = locationName,
            isRefreshingForecast = ctrl.isRefreshingForecast,
            isAutoPlanning = ctrl.isAutoPlanning,
            isSubmittingAction = ctrl.isSubmittingAction,
            isLoading = false,
            feedbackBanner = ctrl.feedbackBanner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CalendarUiState(
            todayIso = initialTodayIso,
            selectedDateIso = initialTodayIso,
            displayedMonthTitle = CalendarDateUtil.monthTitle(
                initialDateParts.first,
                initialDateParts.second,
            ),
        ),
    )

    fun selectDate(dateIso: String) {
        val parts = CalendarDateUtil.parseIsoDateParts(dateIso) ?: return
        controls.update {
            it.copy(
                selectedDateIso = dateIso,
                displayedYear = parts.first,
                displayedMonthZeroBased = parts.second,
                feedbackBanner = null,
            )
        }
    }

    fun selectLane(lane: OccasionLane) {
        controls.update { it.copy(selectedLane = lane, feedbackBanner = null) }
    }

    fun toggleMonthExpanded() {
        controls.update { it.copy(isMonthExpanded = !it.isMonthExpanded) }
    }

    fun stepPeriod(delta: Int) {
        if (delta == 0) return
        controls.update { current ->
            if (current.isMonthExpanded) {
                val (nextY, nextM) = CalendarDateUtil.addMonths(
                    year = current.displayedYear,
                    monthZeroBased = current.displayedMonthZeroBased,
                    deltaMonths = delta,
                    timeZone = timeZone,
                )
                current.copy(
                    displayedYear = nextY,
                    displayedMonthZeroBased = nextM,
                )
            } else {
                val nextDate = CalendarDateUtil.addDays(current.selectedDateIso, delta * 7, timeZone)
                val parts = CalendarDateUtil.parseIsoDateParts(nextDate)
                current.copy(
                    selectedDateIso = nextDate,
                    displayedYear = parts?.first ?: current.displayedYear,
                    displayedMonthZeroBased = parts?.second ?: current.displayedMonthZeroBased,
                )
            }
        }
    }

    fun jumpToToday() {
        val today = CalendarDateUtil.epochMsToIsoDate(clockMs(), timeZone)
        val parts = CalendarDateUtil.parseIsoDateParts(today) ?: return
        controls.update {
            it.copy(
                selectedDateIso = today,
                displayedYear = parts.first,
                displayedMonthZeroBased = parts.second,
                feedbackBanner = null,
            )
        }
    }

    fun refreshWeeklyForecast() {
        if (weatherRepository == null || controls.value.isRefreshingForecast) return
        viewModelScope.launch {
            refreshWeeklyForecastInternal(forceRefresh = true)
        }
    }

    private suspend fun refreshWeeklyForecastInternal(forceRefresh: Boolean) {
        val weatherRepo = weatherRepository ?: return
        controls.update { it.copy(isRefreshingForecast = true) }
        try {
            val result = weatherRepo.syncWeeklyForecastIfStale(forceRefresh = forceRefresh)
            val statusMessage = when (result.source) {
                WeatherSyncSource.NETWORK_REFRESHED ->
                    if (forceRefresh) "Updated 7-day forecast for ${result.location.name}." else null
                WeatherSyncSource.CACHE_FRESH -> null
                WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                WeatherSyncSource.OFFLINE_DEFAULT_FALLBACK ->
                    if (forceRefresh) (result.errorMessage ?: "Offline; using cached forecast.") else null
            }
            controls.update {
                it.copy(
                    isRefreshingForecast = false,
                    feedbackBanner = statusMessage ?: it.feedbackBanner,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            controls.update {
                it.copy(
                    isRefreshingForecast = false,
                    feedbackBanner = if (forceRefresh) "Unable to refresh 7-day forecast." else it.feedbackBanner,
                )
            }
        }
    }

    fun autoPlanDay(
        dateIso: String = controls.value.selectedDateIso,
        lane: OccasionLane = controls.value.selectedLane,
    ) {
        val snapshot = latestSnapshot ?: return
        if (controls.value.isAutoPlanning || controls.value.isSubmittingAction) return

        val confirmedGarments = snapshot.garments.filterNot { it.isDraft }
        if (confirmedGarments.isEmpty()) {
            controls.update {
                it.copy(feedbackBanner = "Add confirmed garments to your closet before auto-planning.")
            }
            return
        }

        controls.update { it.copy(isAutoPlanning = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                val now = clockMs()
                val dayForecast = snapshot.schedule.weeklyForecasts.firstOrNull { it.dateIso == dateIso }
                val dayWeather = dayForecast?.toWeatherContext() ?: snapshot.taste.currentWeather
                val projectedMs = CalendarDateUtil.projectedEpochMsForDate(dateIso, now, timeZone)
                val ctx = buildScoringContext(
                    snapshot = snapshot,
                    lane = lane,
                    weather = dayWeather,
                    nowEpochMs = projectedMs,
                )

                val result = scoringEngine.generateOutfits(
                    garments = confirmedGarments,
                    context = ctx,
                    topK = AUTO_PLAN_POOL_LIMIT,
                    diverse = false,
                    neuralScorer = neuralScorer,
                )

                if (result.outfits.isEmpty()) {
                    controls.update {
                        it.copy(
                            isAutoPlanning = false,
                            feedbackBanner = OutfitActionHelper.explainDominantVeto(result.stats.vetoCounts),
                        )
                    }
                    return@launch
                }

                val recentlyUsedIds = collectRecentlyUsedGarmentIds(
                    targetDateIso = dateIso,
                    plannedOutfits = snapshot.schedule.plannedOutfits,
                    recentLogs = snapshot.schedule.recentLogs,
                )
                val chosen = selectBestNonRepeatingCandidate(
                    candidates = result.outfits,
                    recentlyUsedIds = recentlyUsedIds,
                )

                val noteText = dayForecast?.conditionSummary
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "Auto-planned • $it" }
                    ?: "Auto-planned"

                val planned = PlannedOutfit(
                    dateIso = dateIso,
                    lane = lane,
                    topId = chosen.top?.id,
                    bottomId = chosen.bottom?.id,
                    onePieceId = chosen.onePiece?.id,
                    footwearId = chosen.footwear.id,
                    layerId = chosen.layer?.id,
                    accessoryIds = listOfNotNull(chosen.accessory?.id),
                    notes = noteText,
                    createdAtEpochMs = now,
                )
                repository.upsertPlannedOutfit(planned)

                val title = LookArchetypeNamer.describe(chosen, lane).title
                controls.update {
                    it.copy(
                        isAutoPlanning = false,
                        feedbackBanner = "Planned \"$title\" for ${CalendarDateUtil.formatShortDate(dateIso, timeZone)}.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isAutoPlanning = false,
                        feedbackBanner = "Could not auto-plan outfit for this day.",
                    )
                }
            }
        }
    }

    fun clearPlannedOutfit(dateIso: String = controls.value.selectedDateIso) {
        if (controls.value.isSubmittingAction) return
        controls.update { it.copy(isSubmittingAction = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                repository.deletePlannedOutfit(dateIso)
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Cleared planned outfit for ${CalendarDateUtil.formatShortDate(dateIso, timeZone)}.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Could not clear planned outfit.",
                    )
                }
            }
        }
    }

    fun markPlannedAsWorn(dateIso: String = controls.value.selectedDateIso) {
        val snapshot = latestSnapshot ?: return
        val planned = snapshot.schedule.plannedOutfits.firstOrNull { it.dateIso == dateIso } ?: return
        if (controls.value.isSubmittingAction) return
        controls.update { it.copy(isSubmittingAction = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                val forecast = snapshot.schedule.weeklyForecasts.firstOrNull { it.dateIso == dateIso }
                val tempC = forecast?.midTempC ?: snapshot.taste.currentWeather.tempC
                repository.recordWoreOutfit(
                    topId = planned.topId,
                    bottomId = planned.bottomId,
                    onePieceId = planned.onePieceId,
                    footwearId = planned.footwearId,
                    layerId = planned.layerId,
                    accessoryIds = planned.accessoryIds,
                    lane = planned.lane,
                    tempC = tempC,
                    nowEpochMs = clockMs(),
                )
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Logged planned outfit as worn!",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Could not log planned outfit.",
                    )
                }
            }
        }
    }

    fun savePlannedAsFavorite(dateIso: String = controls.value.selectedDateIso) {
        val snapshot = latestSnapshot ?: return
        val planned = snapshot.schedule.plannedOutfits.firstOrNull { it.dateIso == dateIso } ?: return
        val candidate = uiState.value.selectedPlannedOutfit?.resolvedCandidate
        val title = candidate?.let { LookArchetypeNamer.describe(it, planned.lane).title }
            ?: "${planned.lane.displayName} Look"
        saveFavoriteInternal(
            title = title,
            lane = planned.lane,
            topId = planned.topId,
            bottomId = planned.bottomId,
            onePieceId = planned.onePieceId,
            footwearId = planned.footwearId,
            layerId = planned.layerId,
            accessoryIds = planned.accessoryIds,
        )
    }

    fun saveLogAsFavorite(log: OutfitLog) {
        val snapshot = latestSnapshot ?: return
        val garmentsById = snapshot.garments.associateBy { it.id }
        val resolvedName = OutfitSlotResolver.resolveExistingGarments(
            topId = log.topId,
            bottomId = log.bottomId,
            onePieceId = log.onePieceId,
            footwearId = log.footwearId,
            layerId = log.layerId,
            accessoryIds = log.accessoryIds,
            garmentsById = garmentsById,
        ).firstOrNull()?.let { "${log.lane.displayName} • ${it.name}" }
            ?: "${log.lane.displayName} Look"

        saveFavoriteInternal(
            title = resolvedName,
            lane = log.lane,
            topId = log.topId,
            bottomId = log.bottomId,
            onePieceId = log.onePieceId,
            footwearId = log.footwearId,
            layerId = log.layerId,
            accessoryIds = log.accessoryIds,
        )
    }

    fun saveOutfitAsFavorite(
        outfit: OutfitCandidate,
        lane: OccasionLane = controls.value.selectedLane,
        customTitle: String? = null,
    ) {
        val title = customTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: LookArchetypeNamer.describe(outfit, lane).title
        saveFavoriteInternal(
            title = title,
            lane = lane,
            topId = outfit.top?.id,
            bottomId = outfit.bottom?.id,
            onePieceId = outfit.onePiece?.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
            accessoryIds = listOfNotNull(outfit.accessory?.id),
        )
    }

    private fun saveFavoriteInternal(
        title: String,
        lane: OccasionLane,
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
    ) {
        if (controls.value.isSubmittingAction) return
        val key = OutfitActionHelper.outfitKey(topId, bottomId, onePieceId, footwearId, layerId, accessoryIds)
        val existing = latestSnapshot?.schedule?.favorites?.firstOrNull { fav ->
            OutfitActionHelper.outfitKey(
                fav.topId,
                fav.bottomId,
                fav.onePieceId,
                fav.footwearId,
                fav.layerId,
                fav.accessoryIds,
            ) == key
        }
        if (existing != null) {
            controls.update { it.copy(feedbackBanner = "\"${existing.title}\" is already in Favorites.") }
            return
        }

        controls.update { it.copy(isSubmittingAction = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                val favorite = FavoriteOutfit(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    lane = lane,
                    topId = topId,
                    bottomId = bottomId,
                    onePieceId = onePieceId,
                    footwearId = footwearId,
                    layerId = layerId,
                    accessoryIds = accessoryIds,
                    createdAtEpochMs = clockMs(),
                )
                repository.upsertFavoriteOutfit(favorite)
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Saved \"$title\" to Favorites.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Could not save favorite outfit.",
                    )
                }
            }
        }
    }

    fun deleteFavorite(favoriteId: String) {
        if (controls.value.isSubmittingAction) return
        controls.update { it.copy(isSubmittingAction = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                repository.deleteFavoriteOutfit(favoriteId)
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Removed favorite look.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Could not delete favorite look.",
                    )
                }
            }
        }
    }

    fun scheduleFavoriteToDate(
        favoriteId: String,
        dateIso: String = controls.value.selectedDateIso,
    ) {
        val fav = latestSnapshot?.schedule?.favorites?.firstOrNull { it.id == favoriteId } ?: return
        if (controls.value.isSubmittingAction) return
        controls.update { it.copy(isSubmittingAction = true, feedbackBanner = null) }
        viewModelScope.launch {
            try {
                val planned = PlannedOutfit(
                    dateIso = dateIso,
                    lane = fav.lane,
                    topId = fav.topId,
                    bottomId = fav.bottomId,
                    onePieceId = fav.onePieceId,
                    footwearId = fav.footwearId,
                    layerId = fav.layerId,
                    accessoryIds = fav.accessoryIds,
                    notes = "Favorite • ${fav.title}",
                    createdAtEpochMs = clockMs(),
                )
                repository.upsertPlannedOutfit(planned)
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Scheduled \"${fav.title}\" for ${CalendarDateUtil.formatShortDate(dateIso, timeZone)}.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSubmittingAction = false,
                        feedbackBanner = "Could not schedule favorite look.",
                    )
                }
            }
        }
    }

    fun dismissBanner() {
        controls.update { it.copy(feedbackBanner = null) }
    }

    private fun buildScoringContext(
        snapshot: CalendarDataSnapshot,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ): ScoringContext = ScoringContext.fromProfiles(
        lane = lane,
        weather = weather,
        nowEpochMs = nowEpochMs,
        profiles = snapshot.taste.profiles,
        pairEdges = snapshot.taste.edges,
        totalLoggedWears = snapshot.taste.totalWoreCount,
        embeddingsByGarmentId = snapshot.embeddingsByGarmentId,
        preferenceFeedbackCount = maxOf(
            TasteGraphEngine.estimatePreferenceFeedbackCount(snapshot.taste.edges),
            snapshot.taste.tasteModel?.updateCount ?: 0,
        ),
        banditState = snapshot.taste.tasteModel,
    )

    private fun collectRecentlyUsedGarmentIds(
        targetDateIso: String,
        plannedOutfits: List<PlannedOutfit>,
        recentLogs: List<OutfitLog>,
    ): Set<String> {
        val used = HashSet<String>()
        for (plan in plannedOutfits) {
            if (plan.dateIso != targetDateIso &&
                abs(CalendarDateUtil.daysBetween(plan.dateIso, targetDateIso, timeZone)) <= REPEAT_LOOKBACK_DAYS
            ) {
                used.addAll(plan.garmentIds())
            }
        }
        for (log in recentLogs) {
            if (log.action != OutfitAction.WORE) continue
            val logDateIso = CalendarDateUtil.epochMsToIsoDate(log.loggedAtEpochMs, timeZone)
            val delta = CalendarDateUtil.daysBetween(logDateIso, targetDateIso, timeZone)
            if (delta in 0..REPEAT_LOOKBACK_DAYS) {
                used.addAll(log.garmentIds())
            }
        }
        return used
    }

    private fun selectBestNonRepeatingCandidate(
        candidates: List<OutfitCandidate>,
        recentlyUsedIds: Set<String>,
    ): OutfitCandidate {
        if (recentlyUsedIds.isEmpty()) return candidates.first()
        return candidates.minWith(
            compareBy<OutfitCandidate>(
                { cand ->
                    // Prioritize avoiding repeating primary upper/lower/one-piece/layer pieces first.
                    cand.garments().count { piece ->
                        piece.id in recentlyUsedIds &&
                            piece.slot != GarmentSlot.FOOTWEAR &&
                            piece.slot != GarmentSlot.ACCESSORY
                    }
                },
                { cand ->
                    cand.garments().count { it.id in recentlyUsedIds }
                },
                { cand -> -cand.score },
            ),
        )
    }

    companion object {
        private const val RECENT_LOGS_LIMIT = 400
        private const val AUTO_PLAN_POOL_LIMIT = 30
        private const val REPEAT_LOOKBACK_DAYS = 6
    }
}
