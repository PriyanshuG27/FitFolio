package com.fitfolio.core.scoring

import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.CapsuleAuditReport
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.ClosetToolProposal
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.DormantGemChallenge
import com.fitfolio.core.model.DormantGemChallengeDay
import com.fitfolio.core.model.FittingRoomVerdict
import com.fitfolio.core.model.FittingRoomVerdictTier
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.SinglePointDependencyWarning
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UnblockLaundryCandidate
import com.fitfolio.core.model.UnblockLaundryReport
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WeatherShiftRiskReport
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Pure-Kotlin counterfactual simulation and deterministic closet audit engine for Wave C workflows.
 *
 * Uses [OutfitScoringEngine] and [Stage1VetoChecker] as strict verification invariants with zero
 * `android.*` dependencies and zero database side effects.
 */
class AtelierCounterfactualEngine(
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
) {

    /**
     * Simulates cleaning 1-item and 2-item combinations of laundry/cooldown garments to rank
     * exact items unlocking the most outfits scoring `>= [scoreThreshold]` and freeing dormant/unworn tops.
     */
    fun simulateUnblockLaundry(
        closet: Iterable<Garment>,
        context: ScoringContext,
        scoreThreshold: Double = UnblockLaundryReport.DEFAULT_SCORE_THRESHOLD,
        topK: Int = DEFAULT_UNBLOCK_TOP_K,
    ): UnblockLaundryReport {
        require(scoreThreshold.isFinite() && scoreThreshold in 0.0..100.0) {
            "scoreThreshold must be finite and in [0.0, 100.0], got $scoreThreshold"
        }
        require(topK >= 1) { "topK must be >= 1, got $topK" }

        val startNs = System.nanoTime()
        val nonDraft = closet.filter { !it.isDraft }
        val now = context.nowEpochMs

        val baselineOutfits = scoringEngine.generateOutfits(
            garments = nonDraft,
            context = context,
            topK = Int.MAX_VALUE,
            diverse = false,
        ).outfits

        val baselineHighCount = baselineOutfits.count { it.score >= scoreThreshold }
        val baselineTotalCount = baselineOutfits.size
        val baselineByBaseKey = LinkedHashMap<BaseTupleKey, OutfitCandidate>(baselineOutfits.size * 2)
        val baselineValidTopIds = HashSet<String>(baselineOutfits.size * 2)
        for (outfit in baselineOutfits) {
            baselineByBaseKey[outfit.baseTupleKey()] = outfit
            outfit.top?.let { baselineValidTopIds.add(it.id) }
        }

        val cleanDormantTopIds = HashSet<String>()
        val laundryItems = ArrayList<Garment>()
        for (garment in nonDraft) {
            if (garment.isOnCooldown(now)) {
                if (garment.supportsLane(context.lane)) {
                    laundryItems.add(garment)
                }
            } else if (
                garment.slot == GarmentSlot.TOP &&
                garment.totalWears == 0 &&
                garment.supportsLane(context.lane) &&
                garment.id !in baselineValidTopIds
            ) {
                cleanDormantTopIds.add(garment.id)
            }
        }

        if (laundryItems.isEmpty()) {
            return UnblockLaundryReport(
                lane = context.lane,
                scoreThreshold = scoreThreshold,
                baselineHighScoreOutfitsCount = baselineHighCount,
                baselineTotalOutfitsCount = baselineTotalCount,
                laundryGarmentCount = 0,
                topCandidates = emptyList(),
                singlePointDependency = analyzeSinglePointDependency(baselineOutfits),
                elapsedNanos = System.nanoTime() - startNs,
            )
        }

        val singleOutfitsById = LinkedHashMap<String, List<OutfitCandidate>>(laundryItems.size * 2)
        val singleCandidatesById = LinkedHashMap<String, UnblockLaundryCandidate>(laundryItems.size * 2)
        val allCandidates = ArrayList<UnblockLaundryCandidate>(laundryItems.size * 2)
        val bestHighById = HashMap<String, Int>(laundryItems.size * 2)

        for (item in laundryItems) {
            val lockedOutfits = scoringEngine.solveLockedItem(
                closet = nonDraft,
                request = LockItemRequest(
                    lockedGarments = listOf(item),
                    context = context,
                    topK = Int.MAX_VALUE,
                    diverse = false,
                    ignoreLockedItemCooldown = true,
                ),
            ).outfits
            singleOutfitsById[item.id] = lockedOutfits

            val metrics = evaluateUnlockedDelta(
                candidateOutfits = lockedOutfits,
                baselineByBaseKey = baselineByBaseKey,
                cleanDormantTopIds = cleanDormantTopIds,
                scoreThreshold = scoreThreshold,
            )
            bestHighById[item.id] = metrics.highDelta
            if (metrics.hasPositiveImpact()) {
                val cand = UnblockLaundryCandidate(
                    garmentsToClean = listOf(item),
                    unlockedHighScoreOutfitsDelta = metrics.highDelta,
                    unlockedTotalOutfitsDelta = metrics.totalDelta,
                    totalHighScoreOutfitsAfter = baselineHighCount + metrics.highDelta,
                    freedDormantTopCount = metrics.freedDormantIds.size,
                    freedDormantGarmentIds = metrics.freedDormantIds,
                    summary = formatLaundrySummary(
                        garments = listOf(item),
                        highDelta = metrics.highDelta,
                        totalDelta = metrics.totalDelta,
                        freedDormantCount = metrics.freedDormantIds.size,
                        scoreThreshold = scoreThreshold,
                    ),
                )
                singleCandidatesById[item.id] = cand
                allCandidates.add(cand)
            }
        }

        val candidatePairs = collectCandidateLaundryPairs(
            laundryItems = laundryItems,
            nonDraftCloset = nonDraft,
            context = context,
            nowEpochMs = now,
            singleCandidatesById = singleCandidatesById,
            bestHighById = bestHighById,
        )

        var bestCandidateOutfits: List<OutfitCandidate>? = null
        var bestCandidateScore = -1
        for ((a, b) in candidatePairs) {
            val singleA = singleOutfitsById[a.id].orEmpty()
            val singleB = singleOutfitsById[b.id].orEmpty()
            val jointOutfits = if (canCooccurInSameOutfit(a, b)) {
                scoringEngine.solveLockedItem(
                    closet = nonDraft,
                    request = LockItemRequest(
                        lockedGarments = listOf(a, b),
                        context = context,
                        topK = Int.MAX_VALUE,
                        diverse = false,
                        ignoreLockedItemCooldown = true,
                    ),
                ).outfits
            } else {
                emptyList()
            }

            val mergedByBase = mergeBestOutfitsByBaseKey(singleA, singleB, jointOutfits)
            val metrics = evaluateUnlockedDelta(
                candidateOutfits = mergedByBase.values,
                baselineByBaseKey = baselineByBaseKey,
                cleanDormantTopIds = cleanDormantTopIds,
                scoreThreshold = scoreThreshold,
            )
            if (!metrics.hasPositiveImpact()) continue

            val candA = singleCandidatesById[a.id]
            val candB = singleCandidatesById[b.id]
            val maxSingleHigh = maxOf(candA?.unlockedHighScoreOutfitsDelta ?: 0, candB?.unlockedHighScoreOutfitsDelta ?: 0)
            val maxSingleTotal = maxOf(candA?.unlockedTotalOutfitsDelta ?: 0, candB?.unlockedTotalOutfitsDelta ?: 0)
            val maxSingleDormant = maxOf(candA?.freedDormantTopCount ?: 0, candB?.freedDormantTopCount ?: 0)
            val strictlyImprovesOverSingle = metrics.highDelta > maxSingleHigh ||
                metrics.freedDormantIds.size > maxSingleDormant ||
                metrics.totalDelta > maxSingleTotal
            if (!strictlyImprovesOverSingle) continue

            val orderedPair = listOf(a, b).sortedWith(compareBy<Garment> { it.slot.ordinal }.thenBy { it.name }.thenBy { it.id })
            val candidate = UnblockLaundryCandidate(
                garmentsToClean = orderedPair,
                unlockedHighScoreOutfitsDelta = metrics.highDelta,
                unlockedTotalOutfitsDelta = metrics.totalDelta,
                totalHighScoreOutfitsAfter = baselineHighCount + metrics.highDelta,
                freedDormantTopCount = metrics.freedDormantIds.size,
                freedDormantGarmentIds = metrics.freedDormantIds,
                summary = formatLaundrySummary(
                    garments = orderedPair,
                    highDelta = metrics.highDelta,
                    totalDelta = metrics.totalDelta,
                    freedDormantCount = metrics.freedDormantIds.size,
                    scoreThreshold = scoreThreshold,
                ),
            )
            allCandidates.add(candidate)
            if (metrics.highDelta > bestCandidateScore) {
                bestCandidateScore = metrics.highDelta
                bestCandidateOutfits = (baselineByBaseKey + mergedByBase).values.toList()
            }
        }

        allCandidates.sortWith(
            compareByDescending<UnblockLaundryCandidate> { it.unlockedHighScoreOutfitsDelta }
                .thenByDescending { it.freedDormantTopCount }
                .thenByDescending { it.unlockedTotalOutfitsDelta }
                .thenBy { it.garmentsToClean.size }
                .thenBy { cand -> cand.garmentsToClean.joinToString(",") { it.id } },
        )

        val topCandidates = allCandidates.take(topK)
        val topOutfitsForDependency = when {
            topCandidates.isEmpty() -> baselineOutfits
            topCandidates.first().garmentsToClean.size == 1 -> {
                val id = topCandidates.first().garmentsToClean.single().id
                val unlocked = singleOutfitsById[id].orEmpty().associateBy { it.baseTupleKey() }
                (baselineByBaseKey + unlocked).values.toList()
            }
            bestCandidateOutfits != null -> bestCandidateOutfits
            else -> baselineOutfits
        }

        return UnblockLaundryReport(
            lane = context.lane,
            scoreThreshold = scoreThreshold,
            baselineHighScoreOutfitsCount = baselineHighCount,
            baselineTotalOutfitsCount = baselineTotalCount,
            laundryGarmentCount = laundryItems.size,
            topCandidates = topCandidates,
            singlePointDependency = analyzeSinglePointDependency(topOutfitsForDependency),
            elapsedNanos = System.nanoTime() - startNs,
        )
    }

    /**
     * Detects when strictly more than [thresholdPct] (default `60%`) of [outfits] depend on a single
     * garment in a structural slot (excluding optional [GarmentSlot.ACCESSORY] and optional [excludedGarmentId]).
     */
    fun analyzeSinglePointDependency(
        outfits: List<OutfitCandidate>,
        excludedGarmentId: String? = null,
        thresholdPct: Double = SinglePointDependencyWarning.DEFAULT_THRESHOLD_PCT,
    ): SinglePointDependencyWarning? {
        require(thresholdPct.isFinite() && thresholdPct in 0.0..100.0) {
            "thresholdPct must be finite and in [0.0, 100.0], got $thresholdPct"
        }
        if (outfits.isEmpty()) return null

        val countsById = LinkedHashMap<String, Int>(16)
        val garmentById = HashMap<String, Garment>(16)
        val seenInOutfit = HashSet<String>(8)

        for (outfit in outfits) {
            seenInOutfit.clear()
            for (piece in outfit.garments()) {
                if (piece.id == excludedGarmentId) continue
                if (piece.slot == GarmentSlot.ACCESSORY) continue
                if (seenInOutfit.add(piece.id)) {
                    garmentById[piece.id] = piece
                    countsById[piece.id] = (countsById[piece.id] ?: 0) + 1
                }
            }
        }

        if (countsById.isEmpty()) return null

        var bestGarment: Garment? = null
        var bestCount = 0
        for ((id, count) in countsById) {
            val candidate = garmentById.getValue(id)
            if (count > bestCount || (count == bestCount && bestGarment != null && isHigherDependencyPriority(candidate, bestGarment))) {
                bestCount = count
                bestGarment = candidate
            }
        }

        val bottleneck = bestGarment ?: return null
        val total = outfits.size
        val sharePct = round(((bestCount.toDouble() / total.toDouble()) * 100.0) * 10.0) / 10.0
        if (sharePct <= thresholdPct) return null

        val shareDisplay = if (sharePct % 1.0 == 0.0) "${sharePct.toInt()}" else "$sharePct"
        return SinglePointDependencyWarning(
            bottleneckGarment = bottleneck,
            dependentOutfitCount = bestCount,
            totalUnlockedOutfitsCount = total,
            dependencySharePct = sharePct,
            message = "$shareDisplay% of unlocked outfits ($bestCount/$total) depend on ${bottleneck.name} (${slotLabel(bottleneck.slot)}).",
        )
    }

    /**
     * Audits a [TripPackPlan] against [request] and optional [dailyForecasts] for 100% reliance on a
     * single footwear item, `rainSensitive` footwear under >50% precipitation probability, and structural bottlenecks.
     */
    fun detectSinglePointRainFailure(
        plan: TripPackPlan,
        request: TripPackRequest,
        dailyForecasts: List<DailyWeatherForecast> = emptyList(),
        closet: Iterable<Garment> = emptyList(),
    ): CapsuleAuditReport = detectSinglePointRainFailure(
        plan = plan,
        tripDays = request.days,
        precipProbPct = request.precipProb,
        dailyForecasts = dailyForecasts,
        closet = closet,
    )

    /**
     * Audits a [TripPackPlan] for single-point footwear reliance and rain-failure risks across [tripDays].
     */
    fun detectSinglePointRainFailure(
        plan: TripPackPlan,
        tripDays: Int,
        precipProbPct: Double,
        dailyForecasts: List<DailyWeatherForecast> = emptyList(),
        closet: Iterable<Garment> = emptyList(),
    ): CapsuleAuditReport {
        require(tripDays >= 1) { "tripDays must be >= 1, got $tripDays" }
        require(precipProbPct.isFinite() && precipProbPct in 0.0..100.0) {
            "precipProbPct must be finite and in [0.0, 100.0], got $precipProbPct"
        }

        val maxForecastPrecip = dailyForecasts.maxOfOrNull { it.precipProbPct.toDouble() } ?: 0.0
        val maxPrecipProbPct = maxOf(precipProbPct, maxForecastPrecip).coerceIn(0.0, 100.0)
        val rainyDaysCount = if (dailyForecasts.isNotEmpty()) {
            dailyForecasts.count { it.precipProbPct > RAIN_THRESHOLD_PCT.toInt() }
        } else if (precipProbPct > RAIN_THRESHOLD_PCT) {
            tripDays
        } else {
            0
        }

        val packedFootwear = plan.packedBySlot[GarmentSlot.FOOTWEAR].orEmpty()
            .ifEmpty { plan.garments.filter { it.slot == GarmentSlot.FOOTWEAR } }
        val coveredOutfits = plan.coveredOutfitsByLane.values.flatten()
        val outfitFootwearById = coveredOutfits.associate { it.footwear.id to it.footwear }

        val combinedFootwear = (packedFootwear + outfitFootwearById.values).distinctBy { it.id }
        val hasSingleFootwearReliance = packedFootwear.size == 1 ||
            (outfitFootwearById.size == 1 && coveredOutfits.isNotEmpty())
        val singleFootwearReliance = if (hasSingleFootwearReliance) {
            packedFootwear.singleOrNull() ?: outfitFootwearById.values.firstOrNull()
        } else {
            null
        }

        val rainSensitiveFootwear = combinedFootwear.filter { it.rainSensitive }
        val rainLikely = maxPrecipProbPct > RAIN_THRESHOLD_PCT || rainyDaysCount > 0
        val hasSinglePointRainFailure = rainLikely && (
            rainSensitiveFootwear.isNotEmpty() ||
                (hasSingleFootwearReliance && tripDays >= 2) ||
                packedFootwear.isEmpty()
            )

        val warnings = ArrayList<String>(3)
        if (rainLikely && singleFootwearReliance != null && (singleFootwearReliance.rainSensitive || tripDays >= 2)) {
            warnings.add(
                "100% of $tripDays days depend on ${singleFootwearReliance.name} despite ${maxPrecipProbPct.roundToInt()}% rain.",
            )
        } else {
            if (rainLikely && rainSensitiveFootwear.isNotEmpty()) {
                val names = rainSensitiveFootwear.joinToString(", ") { it.name }
                warnings.add("Rain-sensitive footwear packed ($names) with ${maxPrecipProbPct.roundToInt()}% rain forecast.")
            }
            if (hasSingleFootwearReliance && singleFootwearReliance != null && tripDays >= 2) {
                warnings.add("100% of $tripDays days depend on ${singleFootwearReliance.name} with no backup footwear.")
            }
        }
        if (rainLikely && packedFootwear.isEmpty()) {
            warnings.add("No footwear packed for a trip with ${maxPrecipProbPct.roundToInt()}% rain forecast.")
        }

        val singlePointDependency = analyzeSinglePointDependency(coveredOutfits)
        if (singlePointDependency != null && singlePointDependency.bottleneckGarment.id != singleFootwearReliance?.id) {
            warnings.add(singlePointDependency.message)
        }

        val packedIds = plan.garments.mapTo(HashSet()) { it.id }
        val suggestedBackups = closet
            .asSequence()
            .filter { !it.isDraft && it.isAvailable && it.slot == GarmentSlot.FOOTWEAR }
            .filter { !it.rainSensitive && it.id !in packedIds && it.id != singleFootwearReliance?.id }
            .sortedWith(compareByDescending<Garment> { it.isVersatileBridge }.thenBy { it.name }.thenBy { it.id })
            .take(2)
            .toList()

        return CapsuleAuditReport(
            tripDays = tripDays,
            maxPrecipProbPct = maxPrecipProbPct,
            rainyDaysCount = rainyDaysCount,
            packedFootwearCount = packedFootwear.size,
            singleFootwearReliance = singleFootwearReliance,
            rainSensitiveFootwear = rainSensitiveFootwear,
            hasSinglePointRainFailure = hasSinglePointRainFailure,
            hasSinglePointFootwearReliance = hasSingleFootwearReliance,
            singlePointDependency = singlePointDependency,
            warnings = warnings,
            suggestedBackupGarments = suggestedBackups,
        )
    }

    /**
     * Checks a [PlannedOutfit] resolved against [closet] under [freshWeather] using Stage 1 vetoes.
     * Returns `null` when the planned outfit remains valid, or a [WeatherShiftRiskReport] with the
     * highest-scoring veto-free swap proposal when broken.
     */
    fun evaluateWeatherShiftRisk(
        plannedOutfit: PlannedOutfit,
        closet: Iterable<Garment>,
        freshWeather: WeatherContext,
        scoringContextTemplate: ScoringContext? = null,
    ): WeatherShiftRiskReport? {
        val nonDraftCloset = closet.filter { !it.isDraft }
        val byId = nonDraftCloset.associateBy { it.id }

        val footwear = byId[plannedOutfit.footwearId] ?: return null
        val onePiece = plannedOutfit.onePieceId?.let { byId[it] ?: return null }
        val top = if (onePiece == null) plannedOutfit.topId?.let { byId[it] ?: return null } else null
        val bottom = if (onePiece == null) plannedOutfit.bottomId?.let { byId[it] ?: return null } else null
        val layer = if (plannedOutfit.layerId != null) byId[plannedOutfit.layerId] ?: return null else null
        val accessory = plannedOutfit.accessoryIds.firstOrNull()?.let { byId[it] }

        val baseContext = scoringContextTemplate ?: ScoringContext(lane = plannedOutfit.lane)
        val freshContext = baseContext.copy(
            lane = plannedOutfit.lane,
            weather = freshWeather,
        )

        val veto = if (onePiece != null) {
            scoringEngine.checkOnePieceVeto(
                onePiece = onePiece,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = freshContext,
            )
        } else {
            scoringEngine.checkVeto(
                top = requireNotNull(top),
                bottom = requireNotNull(bottom),
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = freshContext,
            )
        } ?: return null

        val originalCandidate = if (onePiece != null) {
            scoringEngine.scoreOnePieceOutfit(
                onePiece = onePiece,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = freshContext,
            )
        } else {
            scoringEngine.scoreOutfit(
                top = requireNotNull(top),
                bottom = requireNotNull(bottom),
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                context = freshContext,
            )
        }

        val repairedOutfit = findBestWeatherRepair(
            originalCandidate = originalCandidate,
            veto = veto,
            closet = nonDraftCloset,
            freshContext = freshContext,
        )

        val mutations = if (repairedOutfit != null) {
            buildDiffMutations(originalCandidate, repairedOutfit, veto, freshWeather)
        } else {
            emptyList()
        }
        val summary = buildWeatherShiftSummary(
            veto = veto,
            freshWeather = freshWeather,
            mutations = mutations,
            repairedOutfit = repairedOutfit,
            originalCandidate = originalCandidate,
        )
        val proposal = if (repairedOutfit != null && mutations.isNotEmpty()) {
            ClosetToolProposal(
                proposalId = "weather_shift_${plannedOutfit.dateIso}",
                toolName = "swapAndRepairOutfit",
                summary = summary,
                actionButtonLabel = "Apply Swap",
                mutations = mutations,
                affectedGarmentIds = repairedOutfit.garments().map { it.id }.distinct(),
                candidateOutfit = repairedOutfit,
                scoreAfter = repairedOutfit.score,
                verifiedVetoFree = true,
                requiresConfirmation = true,
            )
        } else {
            null
        }

        return WeatherShiftRiskReport(
            plannedDateIso = plannedOutfit.dateIso,
            lane = plannedOutfit.lane,
            vetoReason = veto,
            originalGarments = originalCandidate.garments(),
            originalScore = originalCandidate.score,
            repairedOutfit = repairedOutfit,
            proposal = proposal,
            summary = summary,
        )
    }

    /**
     * Finds dormant (`totalWears == 0`, prioritizing `>= [dormantAgeThresholdDays]` old) clean
     * garments and produces up to [maxDays] challenge outfits via [OutfitScoringEngine.solveLockedItem].
     */
    fun buildDormantGemChallenge(
        closet: Iterable<Garment>,
        context: ScoringContext,
        maxDays: Int = DormantGemChallengeDay.MAX_CHALLENGE_DAYS,
        startDateIso: String? = null,
        dormantAgeThresholdDays: Long = DEFAULT_DORMANT_AGE_DAYS,
    ): DormantGemChallenge {
        require(maxDays in 1..DormantGemChallengeDay.MAX_CHALLENGE_DAYS) {
            "maxDays must be in 1..${DormantGemChallengeDay.MAX_CHALLENGE_DAYS}, got $maxDays"
        }
        require(dormantAgeThresholdDays >= 0L) {
            "dormantAgeThresholdDays must be >= 0, got $dormantAgeThresholdDays"
        }

        val nonDraft = closet.filter { !it.isDraft }
        val now = context.nowEpochMs

        val dormantClean = nonDraft
            .asSequence()
            .filter { !it.isOnCooldown(now) && it.totalWears == 0 && it.supportsLane(context.lane) }
            .map { garment -> garment to computeAgeDays(garment, now) }
            .sortedWith(
                compareByDescending<Pair<Garment, Long>> { it.second >= dormantAgeThresholdDays }
                    .thenByDescending { it.second }
                    .thenBy { it.first.slot.ordinal }
                    .thenBy { it.first.name }
                    .thenBy { it.first.id },
            )
            .toList()

        if (dormantClean.isEmpty()) {
            return DormantGemChallenge(
                lane = context.lane,
                days = emptyList(),
                prioritized30DayCount = 0,
                totalDormantCleanCount = 0,
                summary = "No unworn clean garments available in ${context.lane.displayName}.",
            )
        }

        val days = ArrayList<DormantGemChallengeDay>(maxDays)
        val usedOutfitKeys = HashSet<BaseTupleKey>(maxDays * 2)

        for ((gem, ageDays) in dormantClean) {
            if (days.size >= maxDays) break
            val solved = scoringEngine.solveLockedItem(
                closet = nonDraft,
                request = LockItemRequest(
                    lockedGarments = listOf(gem),
                    context = context,
                    topK = 5,
                    diverse = true,
                ),
            )
            if (solved.outfits.isEmpty()) continue

            val chosenOutfit = solved.outfits.firstOrNull { it.baseTupleKey() !in usedOutfitKeys }
                ?: solved.outfits.first()
            usedOutfitKeys.add(chosenOutfit.baseTupleKey())

            val dayNumber = days.size + 1
            val targetDateIso = startDateIso?.let { incrementIsoDate(it, dayNumber - 1) }
            val planned = targetDateIso?.let { date ->
                PlannedOutfit(
                    dateIso = date,
                    lane = context.lane,
                    topId = chosenOutfit.top?.id,
                    bottomId = chosenOutfit.bottom?.id,
                    onePieceId = chosenOutfit.onePiece?.id,
                    footwearId = chosenOutfit.footwear.id,
                    layerId = chosenOutfit.layer?.id,
                    accessoryIds = listOfNotNull(chosenOutfit.accessory?.id),
                    notes = "Dormant piece challenge: ${gem.name}",
                    createdAtEpochMs = now,
                )
            }
            days.add(
                DormantGemChallengeDay(
                    dayNumber = dayNumber,
                    dormantGarment = gem,
                    outfit = chosenOutfit,
                    ageDays = ageDays,
                    targetDateIso = targetDateIso,
                    plannedOutfit = planned,
                ),
            )
        }

        val prioritized30Count = days.count { it.ageDays >= dormantAgeThresholdDays }
        val summary = if (days.isEmpty()) {
            "Found ${dormantClean.size} unworn items, but none form a valid ${context.lane.displayName} outfit right now."
        } else {
            val plural = if (days.size == 1) "day" else "days"
            val olderSuffix = if (prioritized30Count > 0) " ($prioritized30Count aged ${dormantAgeThresholdDays}+ days)" else ""
            "${days.size}-$plural challenge pairing unworn pieces in ${context.lane.displayName}$olderSuffix."
        }

        return DormantGemChallenge(
            lane = context.lane,
            days = days,
            prioritized30DayCount = prioritized30Count,
            totalDormantCleanCount = dormantClean.size,
            summary = summary,
        )
    }

    /**
     * Evaluates a store candidate against the live closet to produce a blunt
     * [FittingRoomVerdictTier] (`BUY`, `SLEEP_ON_IT`, `SKIP`) with proof outfits, >0.85 near-duplicates,
     * >60% single-point dependency detection, projected cost-per-wear, and care warnings.
     */
    fun evaluateFittingRoomVerdict(
        candidate: Garment,
        closet: Iterable<Garment>,
        context: ScoringContext,
        nearDuplicates: List<NearDuplicateMatch> = emptyList(),
        retailPriceAmount: Double? = null,
        careTagInfo: CareTagInfo? = null,
        highScoreThreshold: Double = FITTING_ROOM_HIGH_THRESHOLD,
    ): FittingRoomVerdict {
        val availableCloset = closet.filter { !it.isDraft && it.isAvailable && it.id != candidate.id }
        val lockResult = scoringEngine.solveLockedItem(
            closet = availableCloset,
            request = LockItemRequest(
                lockedGarments = listOf(candidate),
                context = context,
                topK = Int.MAX_VALUE,
                diverse = false,
                ignoreAllCooldowns = true,
            ),
        )
        val allOutfits = lockResult.outfits
        val highOutfits = allOutfits.filter { it.score >= highScoreThreshold }
        val proofOutfits = DiversityReranker.selectDiverseTopK(allOutfits, topK = 5)
        val strongDuplicates = nearDuplicates
            .filter { it.isStrongDuplicate }
            .sortedByDescending { it.cosineSimilarity }
        val dependency = analyzeSinglePointDependency(
            outfits = allOutfits,
            excludedGarmentId = candidate.id,
        )

        val eligiblePartners = availableCloset.count { partner ->
            partner.slot != candidate.slot &&
                !(candidate.slot == GarmentSlot.ONE_PIECE && (partner.slot == GarmentSlot.TOP || partner.slot == GarmentSlot.BOTTOM)) &&
                !(partner.slot == GarmentSlot.ONE_PIECE && (candidate.slot == GarmentSlot.TOP || candidate.slot == GarmentSlot.BOTTOM))
        }.coerceAtLeast(1)
        val reachedPartners = HashSet<String>()
        for (o in highOutfits) {
            for (g in o.garments()) {
                if (g.id != candidate.id) reachedPartners.add(g.id)
            }
        }
        val versatilityPct = if (allOutfits.isEmpty()) {
            0
        } else {
            ((reachedPartners.size.toDouble() / eligiblePartners.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
        }

        val careWarnings = careTagInfo?.careWarnings.orEmpty()
        val effectivePrice = retailPriceAmount ?: careTagInfo?.retailPriceAmount
        val projectedWearsPerYear = if (allOutfits.isEmpty()) {
            0
        } else {
            (highOutfits.size.coerceAtLeast(1) * 3 + candidate.occasions.size * 4).coerceIn(4, 60)
        }
        val projectedCostPerWear = if (effectivePrice != null && effectivePrice.isFinite() && effectivePrice >= 0.0 && projectedWearsPerYear > 0) {
            round((effectivePrice / projectedWearsPerYear.toDouble()) * 100.0) / 100.0
        } else {
            null
        }

        val tier = when {
            allOutfits.isEmpty() -> FittingRoomVerdictTier.SKIP
            strongDuplicates.size >= 2 -> FittingRoomVerdictTier.SKIP
            strongDuplicates.isNotEmpty() && highOutfits.isEmpty() -> FittingRoomVerdictTier.SKIP
            strongDuplicates.isNotEmpty() -> FittingRoomVerdictTier.SLEEP_ON_IT
            dependency != null && highOutfits.size < 6 -> FittingRoomVerdictTier.SLEEP_ON_IT
            highOutfits.isEmpty() -> FittingRoomVerdictTier.SLEEP_ON_IT
            careWarnings.isNotEmpty() && highOutfits.size < 4 -> FittingRoomVerdictTier.SLEEP_ON_IT
            else -> FittingRoomVerdictTier.BUY
        }

        val rationale = when {
            allOutfits.isEmpty() -> "Unlocks 0 valid outfits in ${context.lane.displayName}."
            strongDuplicates.isNotEmpty() -> {
                val topDup = strongDuplicates.first()
                val pct = (topDup.cosineSimilarity * 100f).roundToInt()
                "$pct% visual match to owned ${topDup.garment.name} (${topDup.totalWears} wears)."
            }
            dependency != null && tier == FittingRoomVerdictTier.SLEEP_ON_IT -> dependency.message
            highOutfits.isEmpty() -> "Unlocks ${allOutfits.size} outfits, none scoring >= ${highScoreThreshold.toInt()}."
            else -> "Unlocks ${highOutfits.size} outfits >= ${highScoreThreshold.toInt()} ($versatilityPct% partner reach)."
        }

        return FittingRoomVerdict(
            candidate = candidate,
            tier = tier,
            rationale = rationale,
            unlockedHighScoreOutfitsCount = highOutfits.size,
            totalCleanOutfitsCount = allOutfits.size,
            versatilityPct = versatilityPct,
            nearDuplicates = strongDuplicates,
            singlePointDependency = dependency,
            projectedCostPerWear = projectedCostPerWear,
            projectedWearsPerYear = if (effectivePrice != null) projectedWearsPerYear else null,
            careRiskWarnings = careWarnings,
            proofOutfits = proofOutfits,
        )
    }

    private fun collectCandidateLaundryPairs(
        laundryItems: List<Garment>,
        nonDraftCloset: List<Garment>,
        context: ScoringContext,
        nowEpochMs: Long,
        singleCandidatesById: Map<String, UnblockLaundryCandidate>,
        bestHighById: Map<String, Int>,
    ): List<Pair<Garment, Garment>> {
        if (laundryItems.size <= FULL_PAIR_ENUMERATION_LIMIT) {
            val pairs = ArrayList<Pair<Garment, Garment>>(laundryItems.size * (laundryItems.size - 1) / 2)
            for (i in laundryItems.indices) {
                for (j in i + 1 until laundryItems.size) {
                    pairs.add(laundryItems[i] to laundryItems[j])
                }
            }
            return pairs
        }

        // For larger laundry piles, discover all pairs co-occurring in valid all-clean outfits plus top singletons.
        val laundryById = laundryItems.associateBy { it.id }
        val allCleanCloset = nonDraftCloset.map { g ->
            if (g.isOnCooldown(nowEpochMs)) TasteGraphEngine.markCleanNow(g) else g
        }
        val allCleanOutfits = scoringEngine.generateOutfits(
            garments = allCleanCloset,
            context = context,
            topK = Int.MAX_VALUE,
            diverse = false,
        ).outfits

        val seenKeys = HashSet<Pair<String, String>>()
        val pairs = ArrayList<Pair<Garment, Garment>>()
        for (outfit in allCleanOutfits) {
            val outfitLaundry = outfit.garments().mapNotNull { laundryById[it.id] }
            if (outfitLaundry.size >= 2) {
                for (i in outfitLaundry.indices) {
                    for (j in i + 1 until outfitLaundry.size) {
                        val g1 = outfitLaundry[i]
                        val g2 = outfitLaundry[j]
                        val key = if (g1.id < g2.id) g1.id to g2.id else g2.id to g1.id
                        if (seenKeys.add(key)) {
                            pairs.add(if (g1.id < g2.id) g1 to g2 else g2 to g1)
                        }
                    }
                }
            }
        }

        val topSingletons = laundryItems
            .sortedWith(
                compareByDescending<Garment> { bestHighById[it.id] ?: 0 }
                    .thenByDescending { singleCandidatesById[it.id]?.unlockedTotalOutfitsDelta ?: 0 }
                    .thenBy { it.id },
            )
            .take(TOP_SINGLETON_PAIR_CAP)
        for (i in topSingletons.indices) {
            for (j in i + 1 until topSingletons.size) {
                val g1 = topSingletons[i]
                val g2 = topSingletons[j]
                val key = if (g1.id < g2.id) g1.id to g2.id else g2.id to g1.id
                if (seenKeys.add(key)) {
                    pairs.add(if (g1.id < g2.id) g1 to g2 else g2 to g1)
                }
            }
        }
        return pairs
    }

    private fun canCooccurInSameOutfit(a: Garment, b: Garment): Boolean {
        if (a.slot == b.slot) return false
        val aOnePieceConflict = a.slot == GarmentSlot.ONE_PIECE &&
            (b.slot == GarmentSlot.TOP || b.slot == GarmentSlot.BOTTOM)
        val bOnePieceConflict = b.slot == GarmentSlot.ONE_PIECE &&
            (a.slot == GarmentSlot.TOP || a.slot == GarmentSlot.BOTTOM)
        return !aOnePieceConflict && !bOnePieceConflict
    }

    private fun mergeBestOutfitsByBaseKey(
        first: List<OutfitCandidate>,
        second: List<OutfitCandidate>,
        third: List<OutfitCandidate>,
    ): Map<BaseTupleKey, OutfitCandidate> {
        val merged = LinkedHashMap<BaseTupleKey, OutfitCandidate>(first.size + second.size + third.size)
        for (cand in first) {
            val key = cand.baseTupleKey()
            val prev = merged[key]
            if (prev == null || cand.score > prev.score) merged[key] = cand
        }
        for (cand in second) {
            val key = cand.baseTupleKey()
            val prev = merged[key]
            if (prev == null || cand.score > prev.score) merged[key] = cand
        }
        for (cand in third) {
            val key = cand.baseTupleKey()
            val prev = merged[key]
            if (prev == null || cand.score > prev.score) merged[key] = cand
        }
        return merged
    }

    private data class UnlockedDeltaMetrics(
        val highDelta: Int,
        val totalDelta: Int,
        val freedDormantIds: List<String>,
    ) {
        fun hasPositiveImpact(): Boolean = highDelta > 0 || totalDelta > 0 || freedDormantIds.isNotEmpty()
    }

    private fun evaluateUnlockedDelta(
        candidateOutfits: Iterable<OutfitCandidate>,
        baselineByBaseKey: Map<BaseTupleKey, OutfitCandidate>,
        cleanDormantTopIds: Set<String>,
        scoreThreshold: Double,
    ): UnlockedDeltaMetrics {
        var highDelta = 0
        var totalDelta = 0
        val freedIds = LinkedHashSet<String>()

        for (outfit in candidateOutfits) {
            val base = baselineByBaseKey[outfit.baseTupleKey()]
            if (base == null) {
                totalDelta++
                if (outfit.score >= scoreThreshold) {
                    highDelta++
                }
            } else if (base.score < scoreThreshold && outfit.score >= scoreThreshold) {
                highDelta++
            }
            val topId = outfit.top?.id
            if (topId != null && topId in cleanDormantTopIds) {
                freedIds.add(topId)
            }
        }
        return UnlockedDeltaMetrics(
            highDelta = highDelta,
            totalDelta = totalDelta,
            freedDormantIds = freedIds.toList(),
        )
    }

    private fun formatLaundrySummary(
        garments: List<Garment>,
        highDelta: Int,
        totalDelta: Int,
        freedDormantCount: Int,
        scoreThreshold: Double,
    ): String {
        val names = garments.joinToString(" + ") { it.name }
        val thresholdInt = scoreThreshold.toInt()
        val outfitPhrase = if (highDelta > 0) {
            "$highDelta ${if (highDelta == 1) "outfit" else "outfits"} >= $thresholdInt"
        } else {
            "$totalDelta ${if (totalDelta == 1) "outfit" else "outfits"}"
        }
        val freedSuffix = if (freedDormantCount > 0) {
            " and frees $freedDormantCount unworn ${if (freedDormantCount == 1) "top" else "tops"}"
        } else {
            ""
        }
        return "Washing $names unlocks $outfitPhrase$freedSuffix."
    }

    private fun findBestWeatherRepair(
        originalCandidate: OutfitCandidate,
        veto: VetoReason,
        closet: List<Garment>,
        freshContext: ScoringContext,
    ): OutfitCandidate? {
        val slotOrder = when (veto) {
            VetoReason.RAIN_SENSITIVE_FOOTWEAR -> listOf(
                GarmentSlot.FOOTWEAR,
                GarmentSlot.LAYER,
                GarmentSlot.TOP,
                GarmentSlot.BOTTOM,
                GarmentSlot.ONE_PIECE,
            )
            VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER,
            VetoReason.WEATHER_REQUIRES_WARM_LAYER,
            VetoReason.BULKY_HOODIE_LAYER -> listOf(
                GarmentSlot.LAYER,
                GarmentSlot.TOP,
                GarmentSlot.ONE_PIECE,
                GarmentSlot.FOOTWEAR,
                GarmentSlot.BOTTOM,
            )
            else -> listOf(
                GarmentSlot.FOOTWEAR,
                GarmentSlot.LAYER,
                GarmentSlot.TOP,
                GarmentSlot.BOTTOM,
                GarmentSlot.ONE_PIECE,
            )
        }

        var bestSingleSwap: OutfitCandidate? = null
        for (slot in slotOrder) {
            val swap = scoringEngine.swapSlotCandidates(
                outfit = originalCandidate,
                slotToSwap = slot,
                closet = closet,
                context = freshContext,
                topK = 3,
            ).firstOrNull() ?: continue
            if (bestSingleSwap == null || swap.score > bestSingleSwap.score) {
                bestSingleSwap = swap
            }
        }
        if (bestSingleSwap != null) {
            return bestSingleSwap
        }

        // If 1-slot repair cannot satisfy simultaneous weather shifts (e.g., cold + rain),
        // preserve core upper/bottom pieces and repair surrounding slots.
        val coreLocked = if (originalCandidate.isOnePiece) {
            listOfNotNull(originalCandidate.onePiece)
        } else {
            listOfNotNull(originalCandidate.top, originalCandidate.bottom)
        }
        if (coreLocked.isNotEmpty()) {
            val multiSlot = scoringEngine.solveLockedItem(
                closet = closet,
                request = LockItemRequest(
                    lockedGarments = coreLocked,
                    context = freshContext,
                    topK = 3,
                    diverse = false,
                ),
            ).outfits.firstOrNull()
            if (multiSlot != null) {
                return multiSlot
            }
        }

        return scoringEngine.generateOutfits(
            garments = closet,
            context = freshContext,
            topK = 3,
            diverse = false,
        ).outfits.firstOrNull()
    }

    private fun buildDiffMutations(
        original: OutfitCandidate,
        repaired: OutfitCandidate,
        veto: VetoReason,
        freshWeather: WeatherContext,
    ): List<AgentDiffMutation> {
        val mutations = ArrayList<AgentDiffMutation>(4)
        val reasonText = vetoReasonLabel(veto, freshWeather)
        val delta = round((repaired.score - original.score) * 10.0) / 10.0

        val slotsToCompare = listOf(
            GarmentSlot.ONE_PIECE,
            GarmentSlot.TOP,
            GarmentSlot.BOTTOM,
            GarmentSlot.FOOTWEAR,
            GarmentSlot.LAYER,
            GarmentSlot.ACCESSORY,
        )
        for (slot in slotsToCompare) {
            val oldPiece = original.slotGarment(slot)
            val newPiece = repaired.slotGarment(slot)
            if (oldPiece?.id == newPiece?.id) continue

            val actionLabel = when {
                oldPiece == null && newPiece != null -> "Add ${slotLabel(slot)}"
                oldPiece != null && newPiece == null -> "Remove ${slotLabel(slot)}"
                else -> "Swap ${slotLabel(slot)}"
            }
            mutations.add(
                AgentDiffMutation(
                    actionLabel = actionLabel,
                    slot = slot,
                    previousGarmentId = oldPiece?.id,
                    previousLabel = oldPiece?.name,
                    nextGarmentId = newPiece?.id,
                    nextLabel = newPiece?.name,
                    scoreDelta = if (mutations.isEmpty()) delta else 0.0,
                    reason = reasonText,
                ),
            )
        }
        return mutations
    }

    private fun buildWeatherShiftSummary(
        veto: VetoReason,
        freshWeather: WeatherContext,
        mutations: List<AgentDiffMutation>,
        repairedOutfit: OutfitCandidate?,
        originalCandidate: OutfitCandidate,
    ): String {
        val prefix = vetoReasonLabel(veto, freshWeather)
        if (repairedOutfit == null || mutations.isEmpty()) {
            return "$prefix; no dry/weather-safe swap available in closet."
        }
        val diffText = mutations.joinToString(" + ") { m ->
            when {
                m.previousLabel != null && m.nextLabel != null -> "${m.previousLabel} -> ${m.nextLabel}"
                m.nextLabel != null -> "Add ${m.nextLabel}"
                else -> "Remove ${m.previousLabel}"
            }
        }
        val delta = round((repairedOutfit.score - originalCandidate.score) * 10.0) / 10.0
        val sign = if (delta >= 0) "+" else ""
        return "$prefix: $diffText (${sign}${delta} pts)."
    }

    private fun vetoReasonLabel(veto: VetoReason, weather: WeatherContext): String = when (veto) {
        VetoReason.RAIN_SENSITIVE_FOOTWEAR -> "${weather.precipProb.roundToInt()}% rain conflicts with footwear"
        VetoReason.WEATHER_REQUIRES_WARM_LAYER -> "${weather.tempC.roundToInt()}°C requires a warmer upper or layer"
        VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER -> "${weather.tempC.roundToInt()}°C is too warm for heavy layer"
        VetoReason.COOLDOWN -> "Planned garment is currently in laundry"
        VetoReason.LANE_LOCK -> "Planned garment no longer matches occasion"
        else -> "Planned outfit failed rule check (${veto.code})"
    }

    private fun isHigherDependencyPriority(candidate: Garment, currentBest: Garment): Boolean {
        val pCand = slotDependencyPriority(candidate.slot)
        val pCurr = slotDependencyPriority(currentBest.slot)
        if (pCand != pCurr) return pCand < pCurr
        val nameCmp = candidate.name.compareTo(currentBest.name)
        if (nameCmp != 0) return nameCmp < 0
        return candidate.id < currentBest.id
    }

    private fun slotDependencyPriority(slot: GarmentSlot): Int = when (slot) {
        GarmentSlot.BOTTOM -> 0
        GarmentSlot.TOP -> 1
        GarmentSlot.ONE_PIECE -> 2
        GarmentSlot.FOOTWEAR -> 3
        GarmentSlot.LAYER -> 4
        GarmentSlot.ACCESSORY -> 5
    }

    private fun slotLabel(slot: GarmentSlot): String = when (slot) {
        GarmentSlot.TOP -> "Top"
        GarmentSlot.BOTTOM -> "Bottom"
        GarmentSlot.LAYER -> "Layer"
        GarmentSlot.FOOTWEAR -> "Footwear"
        GarmentSlot.ONE_PIECE -> "One-Piece"
        GarmentSlot.ACCESSORY -> "Accessory"
    }

    private fun computeAgeDays(garment: Garment, nowEpochMs: Long): Long {
        if (garment.createdAtEpochMs <= 0L || nowEpochMs <= garment.createdAtEpochMs) {
            return 0L
        }
        return (nowEpochMs - garment.createdAtEpochMs) / MILLIS_PER_DAY
    }

    private fun incrementIsoDate(dateIso: String, offsetDays: Int): String {
        if (offsetDays <= 0) return dateIso
        val parts = dateIso.split('-')
        var year = parts[0].toInt()
        var month = parts[1].toInt()
        var day = parts[2].toInt()
        repeat(offsetDays) {
            val maxDay = daysInMonth(year, month)
            if (day < maxDay) {
                day++
            } else {
                day = 1
                if (month < 12) {
                    month++
                } else {
                    month = 1
                    year++
                }
            }
        }
        return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        else -> 30
    }

    private data class BaseTupleKey(
        val topId: String?,
        val bottomId: String?,
        val onePieceId: String?,
        val footwearId: String,
        val layerId: String?,
    )

    private fun OutfitCandidate.baseTupleKey(): BaseTupleKey = BaseTupleKey(
        topId = top?.id,
        bottomId = bottom?.id,
        onePieceId = onePiece?.id,
        footwearId = footwear.id,
        layerId = layer?.id,
    )

    companion object {
        const val DEFAULT_UNBLOCK_TOP_K: Int = 3
        const val DEFAULT_DORMANT_AGE_DAYS: Long = 30L
        const val FITTING_ROOM_HIGH_THRESHOLD: Double = 82.0
        private const val RAIN_THRESHOLD_PCT: Double = 50.0
        private const val FULL_PAIR_ENUMERATION_LIMIT: Int = 18
        private const val TOP_SINGLETON_PAIR_CAP: Int = 16
        private const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1000L

        val Default: AtelierCounterfactualEngine = AtelierCounterfactualEngine()
    }
}
