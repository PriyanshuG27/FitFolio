package com.fitfolio.feature.packing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.CapsuleAuditReport
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.EnumMap
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

data class PackingUiState(
    val title: String = DEFAULT_TITLE,
    val days: Int = DEFAULT_DAYS,
    val targetTempC: Double = DEFAULT_TEMP_C,
    val precipProb: Double = DEFAULT_PRECIP_PROB,
    val laneCounts: Map<OccasionLane, Int> = defaultLaneCounts(),
    val wildcardPrompt: String = "",
    val edgeAiAvailable: Boolean = false,
    val isParsingWildcard: Boolean = false,
    val plan: TripPackPlan? = null,
    val capsuleAudit: CapsuleAuditReport? = null,
    val checkedGarmentIds: Set<String> = emptySet(),
    val savedPacks: List<TripPack> = emptyList(),
    val loadedPackId: String? = null,
    val closetSize: Int = 0,
    val isSolving: Boolean = false,
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

private data class PackingControlsState(
    val title: String = DEFAULT_TITLE,
    val days: Int = DEFAULT_DAYS,
    val targetTempC: Double = DEFAULT_TEMP_C,
    val precipProb: Double = DEFAULT_PRECIP_PROB,
    val laneCounts: Map<OccasionLane, Int> = defaultLaneCounts(),
    val wildcardPrompt: String = "",
    val edgeAiAvailable: Boolean = false,
    val isParsingWildcard: Boolean = false,
    val plan: TripPackPlan? = null,
    val capsuleAudit: CapsuleAuditReport? = null,
    val checkedGarmentIds: Set<String> = emptySet(),
    val loadedPackId: String? = null,
    val isSolving: Boolean = false,
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

private data class PackingClosetSnapshot(
    val garments: List<Garment>,
    val edges: List<PairEdge>,
    val profiles: List<UserColorProfile>,
    val totalWears: Int,
    val savedPacks: List<TripPack>,
)

internal const val DEFAULT_TITLE = "Weekend Capsule"
internal const val DEFAULT_DAYS = 3
internal const val DEFAULT_TEMP_C = 21.0
internal const val DEFAULT_PRECIP_PROB = 10.0
internal const val MAX_TITLE_LENGTH = 80
internal const val MAX_WILDCARD_LENGTH = 240
internal const val MIN_DAYS = 1
internal const val MAX_DAYS = 30

internal fun defaultLaneCounts(): Map<OccasionLane, Int> = linkedMapOf(
    OccasionLane.COLLEGE to 1,
    OccasionLane.REGULAR to 2,
    OccasionLane.GYM to 0,
    OccasionLane.DATE to 0,
    OccasionLane.OUTING to 0,
)

internal val PACKING_LANE_ORDER: List<OccasionLane> = listOf(
    OccasionLane.COLLEGE,
    OccasionLane.REGULAR,
    OccasionLane.GYM,
    OccasionLane.DATE,
    OccasionLane.OUTING,
)

@HiltViewModel
class PackingViewModel internal constructor(
    private val repository: WardrobeRepository,
    private val packingSolver: SetCoverPackingSolver,
    private val scoringEngine: OutfitScoringEngine,
    private val edgeAiAdvisor: EdgeAiAdvisor?,
    private val clockMs: () -> Long,
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine(scoringEngine),
) : ViewModel() {

    @Inject
    constructor(
        repository: WardrobeRepository,
        edgeAiAdvisor: EdgeAiAdvisor,
        neuralScorer: NeuralCompatibilityScorer,
    ) : this(
        repository = repository,
        packingSolver = SetCoverPackingSolver(OutfitScoringEngine(neuralScorer = neuralScorer)),
        scoringEngine = OutfitScoringEngine(neuralScorer = neuralScorer),
        edgeAiAdvisor = edgeAiAdvisor,
        clockMs = System::currentTimeMillis,
        counterfactualEngine = AtelierCounterfactualEngine(OutfitScoringEngine(neuralScorer = neuralScorer)),
    )

    private val controls = MutableStateFlow(PackingControlsState())
    private var latestSnapshot: PackingClosetSnapshot? = null

    init {
        refreshEdgeAiCapability()
    }

    private val closetSnapshotFlow = combine(
        repository.observeGarments(),
        repository.observePairEdges(),
        repository.observeColorProfiles(),
        repository.observeTotalWoreCount(),
        repository.observeTripPacks(),
    ) { garments, edges, profiles, totalWears, savedPacks ->
        PackingClosetSnapshot(
            garments = garments.filterNot { it.isDraft },
            edges = edges,
            profiles = profiles,
            totalWears = totalWears,
            savedPacks = savedPacks,
        )
    }

    val uiState: StateFlow<PackingUiState> = combine(
        closetSnapshotFlow,
        controls,
    ) { snapshot, ctrl ->
        latestSnapshot = snapshot
        PackingUiState(
            title = ctrl.title,
            days = ctrl.days,
            targetTempC = ctrl.targetTempC,
            precipProb = ctrl.precipProb,
            laneCounts = ctrl.laneCounts,
            wildcardPrompt = ctrl.wildcardPrompt,
            edgeAiAvailable = ctrl.edgeAiAvailable,
            isParsingWildcard = ctrl.isParsingWildcard,
            plan = ctrl.plan,
            capsuleAudit = ctrl.capsuleAudit,
            checkedGarmentIds = ctrl.checkedGarmentIds,
            savedPacks = snapshot.savedPacks,
            loadedPackId = ctrl.loadedPackId,
            closetSize = snapshot.garments.size,
            isSolving = ctrl.isSolving,
            isSaving = ctrl.isSaving,
            statusMessage = ctrl.statusMessage,
            errorMessage = ctrl.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PackingUiState(),
    )

    fun refreshEdgeAiCapability() {
        val advisor = edgeAiAdvisor ?: return
        viewModelScope.launch {
            val available = runCatching {
                advisor.checkCapability() == EdgeAiCapability.AVAILABLE
            }.getOrDefault(false)
            controls.update { it.copy(edgeAiAvailable = available) }
        }
    }

    fun updateTitle(rawTitle: String) {
        val sanitized = sanitizeText(rawTitle, MAX_TITLE_LENGTH)
        controls.update { it.copy(title = sanitized, errorMessage = null) }
    }

    fun updateDays(days: Int) {
        val clamped = days.coerceIn(MIN_DAYS, MAX_DAYS)
        controls.update { state ->
            val next = state.copy(days = clamped, errorMessage = null)
            next.copy(
                capsuleAudit = next.plan?.let { plan ->
                    auditCapsulePlan(plan, buildRequest(next), latestSnapshot?.garments.orEmpty(), emptyList())
                },
            )
        }
    }

    fun updateTargetTempC(tempC: Double) {
        if (!tempC.isFinite()) return
        val clamped = tempC.coerceIn(-10.0, 45.0).roundToInt().toDouble()
        controls.update { it.copy(targetTempC = clamped, errorMessage = null) }
    }

    fun updatePrecipProb(precipProb: Double) {
        if (!precipProb.isFinite()) return
        val clamped = precipProb.coerceIn(0.0, 100.0).roundToInt().toDouble()
        controls.update { state ->
            val next = state.copy(precipProb = clamped, errorMessage = null)
            next.copy(
                capsuleAudit = next.plan?.let { plan ->
                    auditCapsulePlan(plan, buildRequest(next), latestSnapshot?.garments.orEmpty(), emptyList())
                },
            )
        }
    }

    fun updateLaneCount(lane: OccasionLane, count: Int) {
        val clamped = count.coerceIn(0, MAX_DAYS)
        controls.update { state ->
            val updated = LinkedHashMap(state.laneCounts)
            updated[lane] = clamped
            state.copy(laneCounts = updated, errorMessage = null)
        }
    }

    fun updateWildcardPrompt(rawPrompt: String) {
        val sanitized = sanitizeText(rawPrompt, MAX_WILDCARD_LENGTH)
        controls.update { it.copy(wildcardPrompt = sanitized, errorMessage = null) }
    }

    fun parseWildcardOccasion() {
        val state = controls.value
        if (state.isParsingWildcard) return
        val trimmed = state.wildcardPrompt.trim()
        if (trimmed.isEmpty()) {
            controls.update { it.copy(errorMessage = "Describe your trip or occasions to parse.") }
            return
        }

        controls.update { it.copy(isParsingWildcard = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            try {
                val advisor = edgeAiAdvisor
                val parsed = if (advisor != null) {
                    try {
                        advisor.parseWildcardContext(
                            WildcardContextRequest(
                                prompt = trimmed,
                                fallbackLane = OccasionLane.REGULAR,
                                defaultTempC = state.targetTempC,
                                defaultPrecipProb = state.precipProb,
                                defaultDays = state.days,
                            ),
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        parseLocalWildcardContext(trimmed, state)
                    }
                } else {
                    parseLocalWildcardContext(trimmed, state)
                }

                val nextDays = (parsed.requestedDays ?: parsed.laneCounts.values.sum().takeIf { it > 0 } ?: state.days)
                    .coerceIn(MIN_DAYS, MAX_DAYS)
                val nextTemp = (parsed.targetTempC ?: state.targetTempC).coerceIn(-10.0, 45.0)
                val explicitPrecipPct = extractExplicitPrecipPct(trimmed)
                val nextPrecip = (explicitPrecipPct ?: parsed.precipProb ?: state.precipProb)
                    .coerceIn(0.0, 100.0)
                val nextLaneCounts = linkedMapOf<OccasionLane, Int>().apply {
                    for (lane in PACKING_LANE_ORDER) {
                        val value = if (parsed.laneCounts.isNotEmpty()) {
                            parsed.laneCounts[lane] ?: 0
                        } else if (lane == parsed.lane) {
                            nextDays
                        } else {
                            0
                        }
                        put(lane, value.coerceIn(0, MAX_DAYS))
                    }
                }
                val parsedTitle = if (state.title == DEFAULT_TITLE) {
                    extractDestinationTitle(trimmed) ?: state.title
                } else {
                    state.title
                }
                controls.update {
                    it.copy(
                        title = parsedTitle,
                        days = nextDays,
                        targetTempC = nextTemp,
                        precipProb = nextPrecip,
                        laneCounts = nextLaneCounts,
                        isParsingWildcard = false,
                        statusMessage = parsed.summary.ifBlank { "Applied trip parameters offline." },
                    )
                }
                generatePlan()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isParsingWildcard = false,
                        errorMessage = "Could not parse trip description.",
                    )
                }
            }
        }
    }

    fun generatePlan() {
        val state = controls.value
        if (state.isSolving) return

        val positiveSum = state.laneCounts.values.sum()
        if (positiveSum <= 0) {
            controls.update {
                it.copy(errorMessage = "Set at least 1 outfit count across the occasion lanes.")
            }
            return
        }

        controls.update { it.copy(isSolving = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val snapshot = latestSnapshot ?: loadFallbackSnapshot()
                if (snapshot.garments.isEmpty()) {
                    controls.update {
                        it.copy(
                            isSolving = false,
                            plan = null,
                            errorMessage = "Add garments to your Closet first to solve a packing list.",
                        )
                    }
                    return@launch
                }

                val request = buildRequest(state)
                val embeddingsById = runCatching {
                    repository.getAllEmbeddings().associateBy { it.garmentId }
                }.getOrDefault(emptyMap())
                val banditState = runCatching { repository.getUserTasteModel() }.getOrNull()
                val contextTemplate = ScoringContext.fromProfiles(
                    lane = OccasionLane.REGULAR,
                    weather = WeatherContext(
                        tempC = request.targetTempC,
                        apparentTempC = request.targetTempC,
                        precipProb = request.precipProb,
                    ),
                    nowEpochMs = clockMs(),
                    profiles = snapshot.profiles,
                    pairEdges = snapshot.edges,
                    totalLoggedWears = snapshot.totalWears,
                    banditState = banditState,
                    embeddingsByGarmentId = embeddingsById,
                )
                val solved = packingSolver.solve(
                    closet = snapshot.garments,
                    request = request,
                    contextTemplate = contextTemplate,
                    ignoreCooldowns = true,
                )
                val forecasts = runCatching { repository.getWeeklyForecastCache() }.getOrDefault(emptyList())
                val audit = auditCapsulePlan(
                    plan = solved,
                    request = request,
                    closet = snapshot.garments,
                    dailyForecasts = forecasts,
                )
                controls.update {
                    it.copy(
                        isSolving = false,
                        plan = solved,
                        capsuleAudit = audit,
                        checkedGarmentIds = emptySet(),
                        loadedPackId = null,
                        statusMessage = if (solved.garments.isEmpty()) {
                            "No valid outfit sets matched these trip conditions."
                        } else {
                            "Packed ${solved.garments.size} garments for ${solved.totalUniqueOutfits} outfits."
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSolving = false,
                        errorMessage = "Could not solve packing plan. Check inputs and try again.",
                    )
                }
            }
        }
    }

    fun toggleGarmentChecked(garmentId: String) {
        controls.update { state ->
            val updated = state.checkedGarmentIds.toMutableSet()
            if (!updated.add(garmentId)) {
                updated.remove(garmentId)
            }
            state.copy(checkedGarmentIds = updated)
        }
    }

    fun saveCurrentPlan() {
        val state = controls.value
        val plan = state.plan ?: return
        if (state.isSaving || plan.garments.isEmpty()) return

        controls.update { it.copy(isSaving = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            try {
                val request = buildRequest(state)
                val packId = state.loadedPackId ?: "pack_${UUID.randomUUID()}"
                val pack = plan.toTripPack(
                    id = packId,
                    request = request,
                    createdAtEpochMs = clockMs(),
                )
                repository.saveTripPack(pack)
                controls.update {
                    it.copy(
                        isSaving = false,
                        loadedPackId = pack.id,
                        statusMessage = "Saved \"${pack.title}\" (${pack.garmentIds.size} items).",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                controls.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = "Failed to save trip pack locally.",
                    )
                }
            }
        }
    }

    fun loadSavedPack(pack: TripPack) {
        viewModelScope.launch {
            val snapshot = latestSnapshot ?: loadFallbackSnapshot()
            val byId = snapshot.garments
                .filterNot { it.isDraft }
                .associateBy { it.id }
            val packedGarments = pack.garmentIds
                .mapNotNull { byId[it] }
                .distinctBy { it.id }
                .sortedWith(compareBy<Garment> { it.slot.ordinal }.thenBy { it.name }.thenBy { it.id })

            val packedBySlot = EnumMap<GarmentSlot, List<Garment>>(GarmentSlot::class.java)
            for (slot in GarmentSlot.entries) {
                val inSlot = packedGarments.filter { it.slot == slot }
                if (inSlot.isNotEmpty()) packedBySlot[slot] = inSlot
            }

            val coveredByLane = EnumMap<OccasionLane, List<OutfitCandidate>>(OccasionLane::class.java)
            val uniqueKeys = HashSet<String>()
            val cleanForSim = packedGarments.map { it.copy(inLaundry = false, cooldownUntilEpochMs = 0L) }
            val weather = WeatherContext(tempC = pack.targetTempC, apparentTempC = pack.targetTempC, precipProb = 0.0)
            for (lane in PACKING_LANE_ORDER) {
                if (cleanForSim.none { it.supportsLane(lane) }) continue
                val ctx = ScoringContext.fromProfiles(
                    lane = lane,
                    weather = weather,
                    nowEpochMs = 0L,
                    profiles = snapshot.profiles,
                    pairEdges = snapshot.edges,
                    totalLoggedWears = snapshot.totalWears,
                )
                val result = scoringEngine.generateOutfits(
                    garments = cleanForSim,
                    context = ctx,
                    topK = 25,
                    diverse = false,
                )
                if (result.outfits.isNotEmpty()) {
                    coveredByLane[lane] = result.outfits
                    result.outfits.forEach { cand ->
                        uniqueKeys.add(
                            "${cand.top?.id.orEmpty()}|${cand.bottom?.id.orEmpty()}|" +
                                "${cand.onePiece?.id.orEmpty()}|${cand.footwear.id}|" +
                                "${cand.layer?.id.orEmpty()}|${cand.accessory?.id.orEmpty()}",
                        )
                    }
                }
            }

            val loadedPlan = TripPackPlan(
                garments = packedGarments,
                packedBySlot = packedBySlot,
                coveredOutfitsByLane = coveredByLane,
                uncoveredDemands = emptyMap(),
                totalUniqueOutfits = uniqueKeys.size,
                estimatedBagSlots = packedGarments.sumOf { SetCoverPackingSolver.bagSlotCost(it) },
            )
            val forecasts = runCatching { repository.getWeeklyForecastCache() }.getOrDefault(emptyList())
            val tripDays = pack.days.coerceIn(MIN_DAYS, MAX_DAYS)
            val audit = auditCapsulePlan(
                plan = loadedPlan,
                request = TripPackRequest(
                    days = tripDays,
                    targetTempC = pack.targetTempC.coerceIn(-10.0, 45.0),
                    precipProb = 0.0,
                    laneCounts = controls.value.laneCounts.filterValues { it > 0 },
                    title = sanitizeText(pack.title, MAX_TITLE_LENGTH).ifBlank { DEFAULT_TITLE },
                ),
                closet = snapshot.garments,
                dailyForecasts = forecasts,
            )
            val missingCount = (pack.garmentIds.size - packedGarments.size).coerceAtLeast(0)
            controls.update {
                it.copy(
                    title = sanitizeText(pack.title, MAX_TITLE_LENGTH).ifBlank { DEFAULT_TITLE },
                    days = tripDays,
                    targetTempC = pack.targetTempC.coerceIn(-10.0, 45.0),
                    precipProb = 0.0,
                    loadedPackId = pack.id,
                    plan = loadedPlan,
                    capsuleAudit = audit,
                    checkedGarmentIds = emptySet(),
                    errorMessage = null,
                    statusMessage = if (missingCount > 0) {
                        "Loaded \"${pack.title}\" ($missingCount deleted item${if (missingCount == 1) "" else "s"} omitted)."
                    } else {
                        "Loaded \"${pack.title}\" (${packedGarments.size} items)."
                    },
                )
            }
        }
    }

    fun addBackupGarment(garmentId: String) {
        val state = controls.value
        val currentPlan = state.plan ?: return
        if (currentPlan.garments.any { it.id == garmentId }) return

        viewModelScope.launch {
            val snapshot = latestSnapshot ?: loadFallbackSnapshot()
            val backup = state.capsuleAudit?.suggestedBackupGarments?.firstOrNull { it.id == garmentId }
                ?: snapshot.garments.firstOrNull { it.id == garmentId && !it.isDraft && it.isAvailable }
                ?: return@launch

            val updatedGarments = (currentPlan.garments + backup)
                .distinctBy { it.id }
                .sortedWith(compareBy<Garment> { it.slot.ordinal }.thenBy { it.name }.thenBy { it.id })

            val packedBySlot = EnumMap<GarmentSlot, List<Garment>>(GarmentSlot::class.java)
            for (slot in GarmentSlot.entries) {
                val inSlot = updatedGarments.filter { it.slot == slot }
                if (inSlot.isNotEmpty()) packedBySlot[slot] = inSlot
            }

            val coveredByLane = EnumMap<OccasionLane, List<OutfitCandidate>>(OccasionLane::class.java)
            val uniqueKeys = HashSet<String>()
            val cleanForSim = updatedGarments.map { it.copy(inLaundry = false, cooldownUntilEpochMs = 0L) }
            val weather = WeatherContext(
                tempC = state.targetTempC.coerceIn(-10.0, 45.0),
                apparentTempC = state.targetTempC.coerceIn(-10.0, 45.0),
                precipProb = state.precipProb.coerceIn(0.0, 100.0),
            )
            for (lane in PACKING_LANE_ORDER) {
                if ((state.laneCounts[lane] ?: 0) <= 0 && currentPlan.coveredOutfitsByLane[lane].isNullOrEmpty()) {
                    continue
                }
                if (cleanForSim.none { it.supportsLane(lane) }) continue
                val ctx = ScoringContext.fromProfiles(
                    lane = lane,
                    weather = weather,
                    nowEpochMs = clockMs(),
                    profiles = snapshot.profiles,
                    pairEdges = snapshot.edges,
                    totalLoggedWears = snapshot.totalWears,
                )
                val result = scoringEngine.generateOutfits(
                    garments = cleanForSim,
                    context = ctx,
                    topK = 25,
                    diverse = false,
                )
                if (result.outfits.isNotEmpty()) {
                    coveredByLane[lane] = result.outfits
                    result.outfits.forEach { cand ->
                        uniqueKeys.add(
                            "${cand.top?.id.orEmpty()}|${cand.bottom?.id.orEmpty()}|" +
                                "${cand.onePiece?.id.orEmpty()}|${cand.footwear.id}|" +
                                "${cand.layer?.id.orEmpty()}|${cand.accessory?.id.orEmpty()}",
                        )
                    }
                }
            }

            val updatedPlan = currentPlan.copy(
                garments = updatedGarments,
                packedBySlot = packedBySlot,
                coveredOutfitsByLane = coveredByLane,
                totalUniqueOutfits = uniqueKeys.size,
                estimatedBagSlots = updatedGarments.sumOf { SetCoverPackingSolver.bagSlotCost(it) },
            )
            val forecasts = runCatching { repository.getWeeklyForecastCache() }.getOrDefault(emptyList())
            val request = buildRequest(state)
            val updatedAudit = auditCapsulePlan(
                plan = updatedPlan,
                request = request,
                closet = snapshot.garments,
                dailyForecasts = forecasts,
            )
            controls.update {
                it.copy(
                    plan = updatedPlan,
                    capsuleAudit = updatedAudit,
                    errorMessage = null,
                    statusMessage = "Added ${backup.name} as backup.",
                )
            }
        }
    }

    fun deleteSavedPack(packId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteTripPack(packId) }
                .onSuccess {
                    controls.update { state ->
                        state.copy(
                            loadedPackId = if (state.loadedPackId == packId) null else state.loadedPackId,
                            statusMessage = "Deleted saved trip pack.",
                        )
                    }
                }
                .onFailure {
                    controls.update { it.copy(errorMessage = "Could not delete trip pack.") }
                }
        }
    }

    fun dismissBanner() {
        controls.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun buildRequest(state: PackingControlsState): TripPackRequest {
        val safeTitle = sanitizeText(state.title, MAX_TITLE_LENGTH)
            .trim()
            .ifBlank { "${state.days}-Day Trip" }
        return TripPackRequest(
            days = state.days.coerceIn(MIN_DAYS, MAX_DAYS),
            targetTempC = state.targetTempC.coerceIn(-10.0, 45.0),
            precipProb = state.precipProb.coerceIn(0.0, 100.0),
            laneCounts = state.laneCounts.filterValues { it > 0 },
            title = safeTitle,
        )
    }

    private suspend fun loadFallbackSnapshot(): PackingClosetSnapshot = PackingClosetSnapshot(
        garments = repository.getAllGarments(clockMs()).filterNot { it.isDraft },
        edges = repository.getAllPairEdges(),
        profiles = repository.getColorProfiles(),
        totalWears = repository.getTotalWoreCount(),
        savedPacks = emptyList(),
    )

    private fun auditCapsulePlan(
        plan: TripPackPlan,
        request: TripPackRequest,
        closet: List<Garment>,
        dailyForecasts: List<DailyWeatherForecast>,
    ): CapsuleAuditReport? {
        if (plan.garments.isEmpty()) return null
        return counterfactualEngine.detectSinglePointRainFailure(
            plan = plan,
            request = request,
            dailyForecasts = dailyForecasts,
            closet = closet,
        )
    }

    private fun extractExplicitPrecipPct(prompt: String): Double? {
        val afterKeyword = EXPLICIT_RAIN_AFTER_REGEX.find(prompt)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val beforeKeyword = EXPLICIT_RAIN_BEFORE_REGEX.find(prompt)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        return (afterKeyword ?: beforeKeyword)?.takeIf { it in 0.0..100.0 }
    }

    private fun extractDestinationTitle(prompt: String): String? {
        val cleaned = prompt
            .replace(DAYS_PHRASE_REGEX, " ")
            .replace(EXPLICIT_RAIN_AFTER_REGEX, " ")
            .replace(EXPLICIT_RAIN_BEFORE_REGEX, " ")
            .split(',', ';')
            .firstOrNull { segment ->
                val lower = segment.lowercase(Locale.US)
                !lower.contains("dinner") &&
                    !lower.contains("date") &&
                    !lower.contains("gym") &&
                    !lower.contains("rain") &&
                    !lower.contains("college") &&
                    !lower.contains("outing") &&
                    segment.any { it.isLetter() }
            }
            ?.trim()
            ?.replace(Regex("""^\s*(?:in|to|for)\s+""", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.length in 2..MAX_TITLE_LENGTH }
        return cleaned?.let { sanitizeText(it, MAX_TITLE_LENGTH) }
    }

    private fun parseLocalWildcardContext(
        prompt: String,
        state: PackingControlsState,
    ): WildcardContextResult {
        val normalized = prompt.lowercase(Locale.US)
        val parsedDays = DAYS_PHRASE_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.coerceIn(MIN_DAYS, MAX_DAYS)
            ?: state.days
        val parsedTempC = TEMP_C_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            ?: when {
                normalized.contains("freezing") || normalized.contains("snow") -> 2.0
                normalized.contains("cold") || normalized.contains("chilly") || normalized.contains("winter") -> 11.0
                normalized.contains("hot") || normalized.contains("summer") -> 29.0
                else -> state.targetTempC
            }
        val parsedPrecip = extractExplicitPrecipPct(prompt)
            ?: when {
                normalized.contains("rain") || normalized.contains("shower") || normalized.contains("storm") -> 75.0
                normalized.contains("dry") || normalized.contains("sunny") -> 5.0
                else -> state.precipProb
            }

        val counts = linkedMapOf<OccasionLane, Int>()
        val lanePatterns = listOf(
            OccasionLane.DATE to Regex("""(\d{1,2})\s*(?:client\s*)?(?:dinners?|dates?|evening|formal)"""),
            OccasionLane.GYM to Regex("""(\d{1,2})\s*(?:gym|workouts?|runs?)"""),
            OccasionLane.COLLEGE to Regex("""(\d{1,2})\s*(?:college|campus|class|office|work|meetings?)"""),
            OccasionLane.OUTING to Regex("""(\d{1,2})\s*(?:outings?|brunch|sightseeing)"""),
            OccasionLane.REGULAR to Regex("""(\d{1,2})\s*(?:regular|casual|everyday)"""),
        )
        for ((lane, pattern) in lanePatterns) {
            val count = pattern.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (count != null && count > 0) {
                counts[lane] = count.coerceIn(0, MAX_DAYS)
            }
        }
        val assigned = counts.values.sum()
        if (assigned < parsedDays) {
            counts[OccasionLane.REGULAR] = ((counts[OccasionLane.REGULAR] ?: 0) + (parsedDays - assigned))
                .coerceIn(0, MAX_DAYS)
        }
        val dominantLane = counts.maxByOrNull { it.value }?.key ?: OccasionLane.REGULAR
        return WildcardContextResult(
            lane = dominantLane,
            targetTempC = parsedTempC,
            precipProb = parsedPrecip,
            requestedDays = parsedDays,
            laneCounts = counts,
            summary = "Parsed $parsedDays-day itinerary (${parsedTempC.roundToInt()}°C, ${parsedPrecip.roundToInt()}% rain).",
        )
    }

    private fun sanitizeText(raw: String, maxLen: Int): String =
        raw.filterNot { it.isISOControl() }.take(maxLen)

    private companion object {
        val DAYS_PHRASE_REGEX = Regex("""(\d{1,2})\s*(?:-|\s)?\s*days?\b""", RegexOption.IGNORE_CASE)
        val TEMP_C_REGEX = Regex("""(-?\d{1,2})\s*°?\s*c\b""", RegexOption.IGNORE_CASE)
        val EXPLICIT_RAIN_AFTER_REGEX = Regex("""\b(?:rain|precip(?:itation)?)\D{0,10}(\d{1,3})\s*%""", RegexOption.IGNORE_CASE)
        val EXPLICIT_RAIN_BEFORE_REGEX = Regex("""(\d{1,3})\s*%\s*(?:chance\s+of\s+)?(?:rain|precip(?:itation)?)\b""", RegexOption.IGNORE_CASE)
    }
}
