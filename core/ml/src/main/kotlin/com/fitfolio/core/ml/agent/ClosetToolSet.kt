package com.fitfolio.core.ml.agent

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UnblockLaundryReport
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.round

/**
 * Read-and-plan LiteRT-LM [ToolSet] exposing deterministic FitFolio wardrobe queries and solvers.
 *
 * Enforces a hard per-invocation tool-call budget ([maxToolCalls] = 4 via [AtomicInteger]) so
 * runaway LLM tool loops halt cleanly without side effects or database mutations.
 */
class ClosetToolSet internal constructor(
    internal val backend: ClosetToolBackend,
) : ToolSet {

    constructor(
        wardrobeRepository: WardrobeRepository,
        scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
        counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine(scoringEngine),
        packingSolver: SetCoverPackingSolver = SetCoverPackingSolver(scoringEngine),
        maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
        clockMs: () -> Long = System::currentTimeMillis,
    ) : this(
        backend = ClosetToolBackend(
            wardrobeRepository = wardrobeRepository,
            scoringEngine = scoringEngine,
            counterfactualEngine = counterfactualEngine,
            packingSolver = packingSolver,
            maxToolCalls = maxToolCalls,
            clockMs = clockMs,
        ),
    )

    val maxToolCalls: Int
        get() = backend.maxToolCalls

    fun callCount(): Int = backend.callCount()

    fun remainingToolCalls(): Int = backend.remainingToolCalls()

    fun isBudgetExhausted(): Boolean = backend.isBudgetExhausted()

    @Tool(
        description = "Read clean vs laundry garments, cached weather, 7-day forecast summary, active taste rules, and top co-occurring item pairs.",
    )
    fun queryCleanAndLaundry(
        @ToolParam(description = "Slot filter: TOP, BOTTOM, LAYER, FOOTWEAR, ONE_PIECE, ACCESSORY, or ALL")
        slot: String = "ALL",
        @ToolParam(description = "Occasion lane filter: REGULAR, COLLEGE, OUTING, DATE, GYM, or ALL")
        lane: String = "ALL",
        @ToolParam(description = "Maximum sample garments returned per status list (1..20)")
        limit: Int = 10,
    ): Map<String, Any?> = backend.queryCleanAndLaundry(slot = slot, lane = lane, limit = limit)

    @Tool(
        description = "Simulate cleaning 1 or 2 laundry items to find which items unlock the most outfits >= scoreThreshold and free unworn tops.",
    )
    fun simulateUnblockLaundry(
        @ToolParam(description = "Occasion lane: REGULAR, COLLEGE, OUTING, DATE, or GYM")
        lane: String = "REGULAR",
        @ToolParam(description = "Minimum outfit score threshold in [0.0, 100.0], default 85.0")
        scoreThreshold: Double = UnblockLaundryReport.DEFAULT_SCORE_THRESHOLD,
        @ToolParam(description = "Maximum candidates to return (1..5)")
        topK: Int = 3,
    ): Map<String, Any?> = backend.simulateUnblockLaundry(
        lane = lane,
        scoreThreshold = scoreThreshold,
        topK = topK,
    )

    @Tool(
        description = "Find a Stage 1 veto-free outfit or slot repair respecting locked garment IDs, excluded garment IDs, weather overrides, and minimum formality.",
    )
    fun swapAndRepairOutfit(
        @ToolParam(description = "Occasion lane: REGULAR, COLLEGE, OUTING, DATE, or GYM")
        lane: String = "REGULAR",
        @ToolParam(description = "Garment IDs to lock/keep in the outfit")
        lockedGarmentIds: List<String> = emptyList(),
        @ToolParam(description = "Garment IDs to exclude from selection")
        excludedGarmentIds: List<String> = emptyList(),
        @ToolParam(description = "Optional temperature in Celsius; pass -999 to use cached weather")
        targetTempC: Double = NO_TEMP_OVERRIDE,
        @ToolParam(description = "Optional precipitation probability 0..100; pass -1 to use cached weather")
        precipProb: Double = NO_PRECIP_OVERRIDE,
        @ToolParam(description = "Optional minimum garment formality 1..5; pass 0 for no minimum")
        formalityMin: Int = 0,
    ): Map<String, Any?> = backend.swapAndRepairOutfit(
        lane = lane,
        lockedGarmentIds = lockedGarmentIds,
        excludedGarmentIds = excludedGarmentIds,
        targetTempC = targetTempC,
        precipProb = precipProb,
        formalityMin = formalityMin,
    )

    @Tool(
        description = "Audit a candidate store item against the owned closet for unlocked outfits, >0.85 near-duplicates, >60% single-point dependency, and care risks.",
    )
    fun auditStoreCandidate(
        @ToolParam(description = "Slot: TOP, BOTTOM, LAYER, FOOTWEAR, ONE_PIECE, or ACCESSORY")
        slot: String = "TOP",
        @ToolParam(description = "Garment subcategory name")
        subCategory: String = "Solid Crewneck Tee",
        @ToolParam(description = "Primary color bucket name (e.g. NAVY, WHITE, BLACK)")
        primaryColor: String = "NAVY",
        @ToolParam(description = "Occasion lane: REGULAR, COLLEGE, OUTING, DATE, or GYM")
        lane: String = "REGULAR",
        @ToolParam(description = "Optional retail price; pass -1 if unknown")
        retailPrice: Double = -1.0,
        @ToolParam(description = "Optional existing wishlist or garment ID whose embedding should be checked for >0.85 duplicates")
        referenceItemId: String = "",
    ): Map<String, Any?> = backend.auditStoreCandidate(
        slot = slot,
        subCategory = subCategory,
        primaryColor = primaryColor,
        lane = lane,
        retailPrice = retailPrice,
        referenceItemId = referenceItemId,
    )

    @Tool(
        description = "Solve a minimal travel packing capsule using SetCoverPackingSolver and audit single-point rain or footwear failure risks.",
    )
    fun solveMultiStopCapsule(
        @ToolParam(description = "Number of trip days (1..30)")
        days: Int = 3,
        @ToolParam(description = "Expected trip temperature in Celsius")
        targetTempC: Double = 21.0,
        @ToolParam(description = "Expected rain probability percentage 0..100")
        precipProb: Double = 0.0,
        @ToolParam(description = "Requested occasion lanes (e.g. [REGULAR, DATE])")
        lanes: List<String> = listOf("REGULAR"),
    ): Map<String, Any?> = backend.solveMultiStopCapsule(
        days = days,
        targetTempC = targetTempC,
        precipProb = precipProb,
        lanes = lanes,
    )

    @Tool(
        description = "Find unworn clean garments (totalWears == 0, prioritizing >= 30 days old) and pair them into a 1-to-3 day challenge.",
    )
    fun summarizeDormantGems(
        @ToolParam(description = "Occasion lane: REGULAR, COLLEGE, OUTING, DATE, or GYM")
        lane: String = "REGULAR",
        @ToolParam(description = "Maximum challenge days in 1..3")
        maxDays: Int = 3,
        @ToolParam(description = "Optional start date YYYY-MM-DD")
        startDateIso: String = "",
    ): Map<String, Any?> = backend.summarizeDormantGems(
        lane = lane,
        maxDays = maxDays,
        startDateIso = startDateIso,
    )

    companion object {
        const val DEFAULT_MAX_TOOL_CALLS = 4
        const val STATUS_OK = ClosetToolBackend.STATUS_OK
        const val STATUS_NO_MATCH = ClosetToolBackend.STATUS_NO_MATCH
        const val STATUS_BUDGET_EXCEEDED = ClosetToolBackend.STATUS_BUDGET_EXCEEDED
        const val STATUS_ERROR = ClosetToolBackend.STATUS_ERROR
        private const val NO_TEMP_OVERRIDE = -999.0
        private const val NO_PRECIP_OVERRIDE = -1.0
    }
}

/**
 * Pure-Kotlin read/plan tool backend with hard `maxToolCalls` budget enforcement.
 * Separated from [ClosetToolSet] so JVM unit tests on JDK 17/21 can verify all tool execution
 * without loading LiteRT-LM's classfile-v69 `ToolSet` interface.
 */
internal class ClosetToolBackend(
    private val wardrobeRepository: WardrobeRepository,
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine(scoringEngine),
    private val packingSolver: SetCoverPackingSolver = SetCoverPackingSolver(scoringEngine),
    val maxToolCalls: Int = ClosetToolSet.DEFAULT_MAX_TOOL_CALLS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {

    init {
        require(maxToolCalls >= 1) { "maxToolCalls must be >= 1, got $maxToolCalls" }
    }

    private val toolCallCounter = AtomicInteger(0)

    fun callCount(): Int = toolCallCounter.get()

    fun remainingToolCalls(): Int = (maxToolCalls - toolCallCounter.get()).coerceAtLeast(0)

    fun isBudgetExhausted(): Boolean = toolCallCounter.get() >= maxToolCalls

    fun queryCleanAndLaundry(
        slot: String = "ALL",
        lane: String = "ALL",
        limit: Int = 10,
    ): Map<String, Any?> = executeBudgeted("queryCleanAndLaundry") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val slotFilter = AgentDomainParsers.parseSlot(slot)
        val laneFilter = lane.trim()
            .takeIf { it.isNotBlank() && !it.equals("ALL", ignoreCase = true) }
            ?.let { AgentDomainParsers.parseLane(it) }
        val boundedLimit = limit.coerceIn(1, MAX_QUERY_LIMIT)

        val filtered = snapshot.nonDraftGarments.filter { g ->
            (slotFilter == null || g.slot == slotFilter) &&
                (laneFilter == null || g.supportsLane(laneFilter))
        }
        val clean = filtered.filter { !it.isOnCooldown(now) }
        val laundry = filtered.filter { it.isOnCooldown(now) }

        val garmentNamesById = snapshot.nonDraftGarments.associate { it.id to it.name }
        val topPairs = snapshot.pairEdges
            .asSequence()
            .filter { !it.vetoed && (it.pairWearCount > 0 || it.affinityScore > 0.0) }
            .sortedWith(
                compareByDescending<com.fitfolio.core.model.PairEdge> { it.pairWearCount }
                    .thenByDescending { it.affinityScore },
            )
            .take(5)
            .map { edge ->
                mapOf(
                    "itemAId" to edge.itemAId,
                    "itemBId" to edge.itemBId,
                    "label" to "${garmentNamesById[edge.itemAId] ?: edge.itemAId} + ${garmentNamesById[edge.itemBId] ?: edge.itemBId}",
                    "pairWearCount" to edge.pairWearCount,
                    "affinityScore" to roundTwoDecimals(edge.affinityScore),
                )
            }
            .toList()

        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "cleanCount" to clean.size,
            "laundryCount" to laundry.size,
            "cleanItems" to clean.take(boundedLimit).map(::summarizeGarment),
            "laundryItems" to laundry.take(boundedLimit).map(::summarizeGarment),
            "weather" to mapOf(
                "tempC" to snapshot.weather.tempC,
                "precipProb" to snapshot.weather.precipProb,
                "humidity" to snapshot.weather.humidity,
            ),
            "weeklyForecastDays" to snapshot.weeklyForecasts.size,
            "activeTasteRuleCount" to snapshot.activeTasteRules.size,
            "topCooccurringPairs" to topPairs,
        )
    }

    fun simulateUnblockLaundry(
        lane: String = "REGULAR",
        scoreThreshold: Double = UnblockLaundryReport.DEFAULT_SCORE_THRESHOLD,
        topK: Int = 3,
    ): Map<String, Any?> = executeBudgeted("simulateUnblockLaundry") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val parsedLane = AgentDomainParsers.parseLane(lane)
        val threshold = if (scoreThreshold.isFinite()) scoreThreshold.coerceIn(0.0, 100.0) else 85.0
        val report = counterfactualEngine.simulateUnblockLaundry(
            closet = snapshot.nonDraftGarments,
            context = snapshot.buildScoringContext(parsedLane),
            scoreThreshold = threshold,
            topK = topK.coerceIn(1, 5),
        )
        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "lane" to parsedLane.name,
            "baselineHighScoreOutfitsCount" to report.baselineHighScoreOutfitsCount,
            "laundryGarmentCount" to report.laundryGarmentCount,
            "candidates" to report.topCandidates.map { cand ->
                mapOf(
                    "garmentIds" to cand.garmentsToClean.map { it.id },
                    "garmentNames" to cand.garmentsToClean.map { it.name },
                    "unlockedHighScoreDelta" to cand.unlockedHighScoreOutfitsDelta,
                    "unlockedTotalDelta" to cand.unlockedTotalOutfitsDelta,
                    "freedDormantTopCount" to cand.freedDormantTopCount,
                    "summary" to AtelierCopySanitizer.sanitize(cand.summary),
                )
            },
            "singlePointDependency" to report.singlePointDependency?.let { dep ->
                mapOf(
                    "garmentId" to dep.bottleneckGarment.id,
                    "garmentName" to dep.bottleneckGarment.name,
                    "sharePct" to dep.dependencySharePct,
                    "message" to AtelierCopySanitizer.sanitize(dep.message),
                )
            },
        )
    }

    fun swapAndRepairOutfit(
        lane: String = "REGULAR",
        lockedGarmentIds: List<String> = emptyList(),
        excludedGarmentIds: List<String> = emptyList(),
        targetTempC: Double = NO_TEMP_OVERRIDE,
        precipProb: Double = NO_PRECIP_OVERRIDE,
        formalityMin: Int = 0,
    ): Map<String, Any?> = executeBudgeted("swapAndRepairOutfit") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val parsedLane = AgentDomainParsers.parseLane(lane)
        val effectiveWeather = WeatherContext(
            tempC = if (targetTempC.isFinite() && targetTempC > -100.0) targetTempC else snapshot.weather.tempC,
            apparentTempC = if (targetTempC.isFinite() && targetTempC > -100.0) targetTempC else snapshot.weather.apparentTempC,
            precipProb = if (precipProb.isFinite() && precipProb in 0.0..100.0) precipProb else snapshot.weather.precipProb,
            humidity = snapshot.weather.humidity,
            fetchedAtEpochMs = snapshot.weather.fetchedAtEpochMs,
        )
        val ctx = snapshot.buildScoringContext(parsedLane, weatherOverride = effectiveWeather)
        val excluded = (excludedGarmentIds.filter { it.isNotBlank() } + snapshot.excludedGarmentIdsFor(parsedLane)).toSet()
        val eligibleCloset = snapshot.nonDraftGarments.filter { g ->
            !g.isOnCooldown(now) &&
                g.id !in excluded &&
                (formalityMin !in 1..5 || g.formality >= formalityMin || (g.isVersatileBridge && g.formality in 2..4))
        }

        val byId = eligibleCloset.associateBy { it.id }
        val distinctLocked = resolveDistinctSlotLocks(lockedGarmentIds, byId)

        val candidates: List<OutfitCandidate> = if (distinctLocked.isNotEmpty()) {
            scoringEngine.solveLockedItem(
                closet = eligibleCloset,
                request = LockItemRequest(
                    lockedGarments = distinctLocked,
                    context = ctx,
                    topK = 5,
                    diverse = false,
                    excludeGarmentIds = excluded,
                ),
            ).outfits
        } else {
            scoringEngine.generateOutfits(
                garments = eligibleCloset,
                context = ctx,
                topK = 5,
                diverse = false,
            ).outfits
        }

        val verified = candidates.firstOrNull { scoringEngine.checkVeto(it, ctx) == null }
            ?: return@executeBudgeted mapOf(
                "status" to STATUS_NO_MATCH,
                "remainingToolCalls" to remainingToolCalls(),
                "lane" to parsedLane.name,
                "message" to "No veto-free outfit matched all constraints.",
            )

        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "verifiedVetoFree" to true,
            "lane" to parsedLane.name,
            "score" to roundTwoDecimals(verified.score),
            "topId" to verified.top?.id,
            "bottomId" to verified.bottom?.id,
            "onePieceId" to verified.onePiece?.id,
            "footwearId" to verified.footwear.id,
            "layerId" to verified.layer?.id,
            "accessoryId" to verified.accessory?.id,
            "garmentIds" to verified.garments().map { it.id },
            "label" to verified.label(),
        )
    }

    fun auditStoreCandidate(
        slot: String = "TOP",
        subCategory: String = "Solid Crewneck Tee",
        primaryColor: String = "NAVY",
        lane: String = "REGULAR",
        retailPrice: Double = -1.0,
        referenceItemId: String = "",
    ): Map<String, Any?> = executeBudgeted("auditStoreCandidate") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val parsedSlot = AgentDomainParsers.parseSlot(slot) ?: GarmentSlot.TOP
        val parsedColor = AgentDomainParsers.parseColor(primaryColor)
        val parsedLane = AgentDomainParsers.parseLane(lane)
        val preset = CategoryDefaults.findBySubCategory(subCategory.trim())
            ?: CategoryDefaults.forSlot(parsedSlot).firstOrNull()
            ?: CategoryDefaults.all.first()

        val candidateId = referenceItemId.trim().takeIf { it.isNotBlank() } ?: "tool_store_candidate"
        val candidate = Garment(
            id = candidateId,
            name = "${parsedColor.name.lowercase().replace('_', ' ')} ${preset.subCategory}".trim(),
            slot = parsedSlot,
            subCategory = preset.subCategory,
            primaryColor = parsedColor,
            lightnessTier = parsedColor.defaultLightness,
            formality = preset.formality,
            fit = preset.fit,
            pattern = com.fitfolio.core.model.GarmentPattern.SOLID,
            fabric = preset.fabric,
            warmth = preset.warmth,
            occasions = preset.occasions + parsedLane,
            isVersatileBridge = preset.isVersatileBridge,
            rainSensitive = preset.rainSensitive,
            wearLimit = preset.wearLimit,
        )

        val candidateVec = resolveReferenceEmbedding(referenceItemId.trim(), snapshot)
        val nearDuplicates = AgentDomainParsers.computeNearDuplicates(
            candidateId = candidate.id,
            candidateSlot = candidate.slot,
            candidateNormalizedEmbedding = candidateVec,
            closet = snapshot.nonDraftGarments,
            embeddingsById = snapshot.embeddingsById,
        )
        val verdict = counterfactualEngine.evaluateFittingRoomVerdict(
            candidate = candidate,
            closet = snapshot.nonDraftGarments,
            context = snapshot.buildScoringContext(parsedLane),
            nearDuplicates = nearDuplicates,
            retailPriceAmount = retailPrice.takeIf { it.isFinite() && it >= 0.0 },
        )

        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "verdict" to verdict.tier.name,
            "headline" to verdict.headline,
            "rationale" to AtelierCopySanitizer.sanitize(verdict.rationale),
            "unlockedHighScoreOutfitsCount" to verdict.unlockedHighScoreOutfitsCount,
            "totalCleanOutfitsCount" to verdict.totalCleanOutfitsCount,
            "versatilityPct" to verdict.versatilityPct,
            "projectedCostPerWear" to verdict.projectedCostPerWear,
            "nearDuplicateIds" to verdict.nearDuplicates.map { it.garment.id },
            "singlePointDependencyMessage" to verdict.singlePointDependency?.message,
        )
    }

    fun solveMultiStopCapsule(
        days: Int = 3,
        targetTempC: Double = 21.0,
        precipProb: Double = 0.0,
        lanes: List<String> = listOf("REGULAR"),
    ): Map<String, Any?> = executeBudgeted("solveMultiStopCapsule") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val boundedDays = days.coerceIn(1, 30)
        val safeTemp = if (targetTempC.isFinite()) targetTempC.coerceIn(-40.0, 55.0) else snapshot.weather.tempC
        val safePrecip = if (precipProb.isFinite()) precipProb.coerceIn(0.0, 100.0) else snapshot.weather.precipProb

        val parsedLanes = lanes
            .map { AgentDomainParsers.parseLane(it) }
            .distinct()
            .ifEmpty { listOf(OccasionLane.REGULAR) }
        val laneCounts = allocateLaneCounts(boundedDays, parsedLanes)
        val request = TripPackRequest(
            days = boundedDays,
            targetTempC = safeTemp,
            precipProb = safePrecip,
            laneCounts = laneCounts,
        )
        val ctx = snapshot.buildScoringContext(
            lane = parsedLanes.first(),
            weatherOverride = WeatherContext(tempC = safeTemp, precipProb = safePrecip, humidity = snapshot.weather.humidity),
        )
        val plan = packingSolver.solve(snapshot.nonDraftGarments, request, contextTemplate = ctx)
        val audit = counterfactualEngine.detectSinglePointRainFailure(
            plan = plan,
            request = request,
            dailyForecasts = snapshot.weeklyForecasts.take(boundedDays),
            closet = snapshot.nonDraftGarments,
        )

        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "days" to boundedDays,
            "packedCount" to plan.garments.size,
            "estimatedBagSlots" to plan.estimatedBagSlots,
            "garmentIds" to plan.garments.map { it.id },
            "garmentNames" to plan.garments.map { it.name },
            "isFullyCovered" to plan.isFullyCovered,
            "hasSinglePointRainFailure" to audit.hasSinglePointRainFailure,
            "hasSinglePointFootwearReliance" to audit.hasSinglePointFootwearReliance,
            "warnings" to audit.warnings.map(AtelierCopySanitizer::sanitize),
            "suggestedBackupIds" to audit.suggestedBackupGarments.map { it.id },
        )
    }

    fun summarizeDormantGems(
        lane: String = "REGULAR",
        maxDays: Int = 3,
        startDateIso: String = "",
    ): Map<String, Any?> = executeBudgeted("summarizeDormantGems") {
        val now = clockMs()
        val snapshot = loadSnapshot(now)
        val parsedLane = AgentDomainParsers.parseLane(lane)
        val validDate = startDateIso.trim().takeIf { AgentDomainParsers.ISO_DATE_REGEX.matches(it) }
        val challenge = counterfactualEngine.buildDormantGemChallenge(
            closet = snapshot.nonDraftGarments,
            context = snapshot.buildScoringContext(parsedLane),
            maxDays = maxDays.coerceIn(1, 3),
            startDateIso = validDate,
        )

        mapOf(
            "status" to STATUS_OK,
            "remainingToolCalls" to remainingToolCalls(),
            "lane" to parsedLane.name,
            "totalDormantCleanCount" to challenge.totalDormantCleanCount,
            "prioritized30DayCount" to challenge.prioritized30DayCount,
            "challengeDays" to challenge.days.map { day ->
                mapOf(
                    "dayNumber" to day.dayNumber,
                    "dormantGarmentId" to day.dormantGarment.id,
                    "dormantGarmentName" to day.dormantGarment.name,
                    "ageDays" to day.ageDays,
                    "outfitGarmentIds" to day.outfit.garments().map { it.id },
                    "outfitScore" to roundTwoDecimals(day.outfit.score),
                    "targetDateIso" to day.targetDateIso,
                )
            },
            "summary" to AtelierCopySanitizer.sanitize(challenge.summary),
        )
    }

    private inline fun executeBudgeted(
        toolName: String,
        block: () -> Map<String, Any?>,
    ): Map<String, Any?> {
        val callIndex = toolCallCounter.incrementAndGet()
        if (callIndex > maxToolCalls) {
            return mapOf(
                "status" to STATUS_BUDGET_EXCEEDED,
                "tool" to toolName,
                "maxToolCalls" to maxToolCalls,
                "remainingToolCalls" to 0,
                "message" to "Tool call limit ($maxToolCalls) reached. Finalize your response using existing data.",
            )
        }
        return try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            mapOf(
                "status" to STATUS_ERROR,
                "tool" to toolName,
                "remainingToolCalls" to remainingToolCalls(),
                "message" to (t.message ?: "Tool execution failed"),
            )
        }
    }

    private fun loadSnapshot(now: Long): ClosetContextSnapshot = runBlocking(Dispatchers.IO) {
        ClosetSnapshotLoader.load(wardrobeRepository, now)
    }

    private fun resolveReferenceEmbedding(
        referenceItemId: String,
        snapshot: ClosetContextSnapshot,
    ): FloatArray? {
        if (referenceItemId.isBlank()) return null
        val fromCache = snapshot.embeddingsById[referenceItemId]
        val rawFp16 = when {
            fromCache != null && fromCache.vectorFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE ->
                fromCache.vectorFp16
            else -> runBlocking(Dispatchers.IO) {
                wardrobeRepository.getWishlistItem(referenceItemId)?.embeddingFp16
                    ?.takeIf { it.size == Float16Codec.EMBEDDING_BYTE_SIZE }
                    ?: wardrobeRepository.getGarmentEmbedding(referenceItemId)?.vectorFp16
                        ?.takeIf { it.size == Float16Codec.EMBEDDING_BYTE_SIZE }
            }
        } ?: return null
        return Float16Codec.decodeEmbedding(rawFp16)
    }

    private fun resolveDistinctSlotLocks(
        requestedIds: List<String>,
        byId: Map<String, Garment>,
    ): List<Garment> {
        val seenSlots = HashSet<GarmentSlot>()
        val locked = ArrayList<Garment>(requestedIds.size)
        for (rawId in requestedIds) {
            val garment = byId[rawId.trim()] ?: continue
            if (garment.slot == GarmentSlot.ONE_PIECE &&
                (GarmentSlot.TOP in seenSlots || GarmentSlot.BOTTOM in seenSlots)
            ) {
                continue
            }
            if ((garment.slot == GarmentSlot.TOP || garment.slot == GarmentSlot.BOTTOM) &&
                GarmentSlot.ONE_PIECE in seenSlots
            ) {
                continue
            }
            if (seenSlots.add(garment.slot)) {
                locked.add(garment)
            }
        }
        return locked
    }

    private fun allocateLaneCounts(days: Int, lanes: List<OccasionLane>): Map<OccasionLane, Int> {
        val counts = EnumMap<OccasionLane, Int>(OccasionLane::class.java)
        val base = days / lanes.size
        var rem = days % lanes.size
        for (lane in lanes) {
            val count = base + if (rem-- > 0) 1 else 0
            if (count > 0) counts[lane] = count
        }
        return counts
    }

    private fun summarizeGarment(garment: Garment): Map<String, Any?> = mapOf(
        "id" to garment.id,
        "name" to garment.name,
        "slot" to garment.slot.name,
        "subCategory" to garment.subCategory,
        "color" to garment.primaryColor.name,
        "formality" to garment.formality,
        "warmth" to garment.warmth.name,
        "rainSensitive" to garment.rainSensitive,
        "totalWears" to garment.totalWears,
    )

    private fun roundTwoDecimals(value: Double): Double =
        round(value * 100.0) / 100.0

    companion object {
        const val DEFAULT_MAX_TOOL_CALLS = 4
        const val STATUS_OK = "OK"
        const val STATUS_NO_MATCH = "NO_MATCH"
        const val STATUS_BUDGET_EXCEEDED = "BUDGET_EXCEEDED"
        const val STATUS_ERROR = "ERROR"
        private const val MAX_QUERY_LIMIT = 20
        private const val NO_TEMP_OVERRIDE = -999.0
        private const val NO_PRECIP_OVERRIDE = -1.0
    }
}
