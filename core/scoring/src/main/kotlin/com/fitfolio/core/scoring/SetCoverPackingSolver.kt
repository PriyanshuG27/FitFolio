package com.fitfolio.core.scoring

import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.TripPackPlan
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import java.util.EnumMap

/**
 * Pure-Kotlin Set-Cover Trip Packing Solver (Doc 06 Section 3.4).
 *
 * 1. Filters the closet by `targetTempC`, `precipProb`, availability, and requested [OccasionLane]s.
 * 2. Evaluates valid outfits per requested lane via [OutfitScoringEngine].
 * 3. Greedily adds garments maximizing weighted `marginal_new_high_scoring_outfits_unlocked / bag_slot_cost`
 *    (bootstrapping the cheapest high-scoring bundle when a slot/lane has no active items yet).
 * 4. Applies redundancy pruning + local 1-for-1 and 2-for-1 swap refinement to minimize bag slots
 *    while maximizing unique high-scoring outfits across all requested days and lanes.
 */
class SetCoverPackingSolver(
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
    private val highScoreThreshold: Double = DEFAULT_HIGH_SCORE_THRESHOLD,
) {
    init {
        require(highScoreThreshold.isFinite() && highScoreThreshold in 0.0..100.0) {
            "highScoreThreshold must be in [0.0, 100.0], got $highScoreThreshold"
        }
    }

    /**
     * Solves a minimal packing checklist and lane coverage plan for [request] from [closet].
     */
    fun solve(
        closet: Iterable<Garment>,
        request: TripPackRequest,
        contextTemplate: ScoringContext? = null,
        ignoreCooldowns: Boolean = true,
    ): TripPackPlan {
        val positiveDemands = EnumMap<OccasionLane, Int>(OccasionLane::class.java)
        for (lane in OccasionLane.entries) {
            val count = request.laneCounts[lane] ?: 0
            if (count > 0) {
                positiveDemands[lane] = count
            }
        }
        if (positiveDemands.isEmpty()) {
            return TripPackPlan(
                garments = emptyList(),
                packedBySlot = emptyMap(),
                coveredOutfitsByLane = emptyMap(),
                uncoveredDemands = emptyMap(),
                totalUniqueOutfits = 0,
                estimatedBagSlots = 0,
            )
        }

        val lanes = positiveDemands.keys.toList()
        val demands = IntArray(lanes.size) { positiveDemands.getValue(lanes[it]) }
        val requestedLaneMask = OccasionLane.toBitmask(lanes)
        val nowMs = contextTemplate?.nowEpochMs ?: 0L

        val filteredCloset = filterCloset(
            closet = closet,
            requestedLaneMask = requestedLaneMask,
            targetTempC = request.targetTempC,
            precipProb = request.precipProb,
            ignoreCooldowns = ignoreCooldowns,
            nowEpochMs = nowMs,
        )

        if (filteredCloset.isEmpty()) {
            return TripPackPlan(
                garments = emptyList(),
                packedBySlot = emptyMap(),
                coveredOutfitsByLane = lanes.associateWith { emptyList() },
                uncoveredDemands = positiveDemands.toMap(),
                totalUniqueOutfits = 0,
                estimatedBagSlots = 0,
            )
        }

        val universe = buildUniverse(
            filteredCloset = filteredCloset,
            lanes = lanes,
            request = request,
            contextTemplate = contextTemplate,
            ignoreCooldowns = ignoreCooldowns,
        )

        if (universe.outfits.isEmpty()) {
            return TripPackPlan(
                garments = emptyList(),
                packedBySlot = emptyMap(),
                coveredOutfitsByLane = lanes.associateWith { emptyList() },
                uncoveredDemands = positiveDemands.toMap(),
                totalUniqueOutfits = 0,
                estimatedBagSlots = 0,
            )
        }

        val garments = universe.activeGarments
        val bagCosts = IntArray(garments.size) { bagSlotCost(garments[it]) }
        val outfits = universe.outfits
        val outfitsByGarment = universe.outfitsByGarment

        // Compute maximum achievable coverage if the entire viable closet were packed.
        val maxAchievableByLane = IntArray(lanes.size)
        val maxAchievableHighByLane = IntArray(lanes.size)
        var maxAchievableUniqueHigh = 0
        for (u in outfits) {
            if (u.isAnyHigh) maxAchievableUniqueHigh++
            for (l in lanes.indices) {
                val bit = 1 shl l
                if ((u.validLaneMask and bit) != 0) maxAchievableByLane[l]++
                if ((u.highLaneMask and bit) != 0) maxAchievableHighByLane[l]++
            }
        }
        val targetByLane = IntArray(lanes.size) { l -> minOf(demands[l], maxAchievableByLane[l]) }
        val targetHighByLane = IntArray(lanes.size) { l -> minOf(demands[l], maxAchievableHighByLane[l]) }
        val totalDemand = demands.sum()
        val targetTotalUnique = minOf(totalDemand, outfits.size)

        val selected = BooleanArray(garments.size)

        // Phase 1: Greedy Weighted Set Cover
        runGreedySelection(
            selected = selected,
            bagCosts = bagCosts,
            outfits = outfits,
            outfitsByGarment = outfitsByGarment,
            targetByLane = targetByLane,
            targetHighByLane = targetHighByLane,
            targetTotalUnique = targetTotalUnique,
        )

        // Phase 2: Redundancy pruning + 1-for-1 & 2-for-1 local-swap refinement
        pruneRedundant(
            selected = selected,
            bagCosts = bagCosts,
            outfits = outfits,
            targetByLane = targetByLane,
            targetHighByLane = targetHighByLane,
            targetTotalUnique = targetTotalUnique,
        )
        runLocalSwapRefinement(
            selected = selected,
            bagCosts = bagCosts,
            outfits = outfits,
            targetByLane = targetByLane,
            targetHighByLane = targetHighByLane,
            targetTotalUnique = targetTotalUnique,
        )

        val packedGarments = ArrayList<Garment>(garments.size)
        for (i in garments.indices) {
            if (selected[i]) {
                packedGarments.add(garments[i])
            }
        }
        packedGarments.sortWith(
            compareBy<Garment> { it.slot.ordinal }.thenBy { it.name }.thenBy { it.id },
        )

        val packedBySlot = EnumMap<GarmentSlot, List<Garment>>(GarmentSlot::class.java)
        for (slot in GarmentSlot.entries) {
            val inSlot = packedGarments.filter { it.slot == slot }
            if (inSlot.isNotEmpty()) {
                packedBySlot[slot] = inSlot
            }
        }

        val coveredByLane = EnumMap<OccasionLane, List<OutfitCandidate>>(OccasionLane::class.java)
        val uncovered = EnumMap<OccasionLane, Int>(OccasionLane::class.java)
        val uniqueUnlockedCount: Int

        var unlockedTotal = 0
        val laneBuckets = Array(lanes.size) { ArrayList<OutfitCandidate>() }
        for (u in outfits) {
            if (!u.isUnlockedBy(selected)) continue
            unlockedTotal++
            for (l in lanes.indices) {
                val cand = u.laneCandidates[l]
                if (cand != null) {
                    laneBuckets[l].add(cand)
                }
            }
        }
        uniqueUnlockedCount = unlockedTotal

        for (l in lanes.indices) {
            val lane = lanes[l]
            val list = laneBuckets[l]
            list.sortWith { a, b -> b.score.compareTo(a.score) }
            coveredByLane[lane] = list
            val shortfall = demands[l] - list.size
            if (shortfall > 0) {
                uncovered[lane] = shortfall
            }
        }

        var totalBagSlots = 0
        for (i in garments.indices) {
            if (selected[i]) totalBagSlots += bagCosts[i]
        }

        return TripPackPlan(
            garments = packedGarments,
            packedBySlot = packedBySlot,
            coveredOutfitsByLane = coveredByLane,
            uncoveredDemands = uncovered,
            totalUniqueOutfits = uniqueUnlockedCount,
            estimatedBagSlots = totalBagSlots,
        )
    }

    private fun filterCloset(
        closet: Iterable<Garment>,
        requestedLaneMask: Int,
        targetTempC: Double,
        precipProb: Double,
        ignoreCooldowns: Boolean,
        nowEpochMs: Long,
    ): List<Garment> {
        val seenIds = HashSet<String>()
        val result = ArrayList<Garment>()
        for (raw in closet) {
            if (raw.isDraft) continue
            if (!seenIds.add(raw.id)) continue
            if (!raw.isAvailable) continue
            if (!ignoreCooldowns && raw.isOnCooldown(nowEpochMs)) continue
            if ((raw.lanesBitmask and requestedLaneMask) == 0) continue
            if (targetTempC > 24.0 && raw.slot == GarmentSlot.LAYER && raw.warmth == WarmthTier.HEAVY) {
                continue
            }
            if (precipProb > 50.0 && raw.slot == GarmentSlot.FOOTWEAR && raw.rainSensitive) {
                continue
            }
            val normalized = if (ignoreCooldowns && (raw.inLaundry || raw.cooldownUntilEpochMs != 0L)) {
                raw.copy(inLaundry = false, cooldownUntilEpochMs = 0L)
            } else {
                raw
            }
            result.add(normalized)
        }
        return result
    }

    private data class TupleKey(
        val topId: String?,
        val bottomId: String?,
        val onePieceId: String?,
        val footwearId: String,
        val layerId: String?,
        val accessoryId: String?,
    )

    private class IndexedOutfit(
        val garmentIndices: IntArray,
        val validLaneMask: Int,
        val highLaneMask: Int,
        val maxScore: Double,
        val laneCandidates: Array<OutfitCandidate?>,
    ) {
        val isAnyHigh: Boolean
            get() = highLaneMask != 0

        fun isUnlockedBy(selected: BooleanArray): Boolean {
            for (idx in garmentIndices) {
                if (!selected[idx]) return false
            }
            return true
        }

        fun missingCount(selected: BooleanArray): Int {
            var missing = 0
            for (idx in garmentIndices) {
                if (!selected[idx]) missing++
            }
            return missing
        }

        fun singleMissingGarment(selected: BooleanArray): Int {
            var missingIdx = -1
            for (idx in garmentIndices) {
                if (!selected[idx]) {
                    if (missingIdx >= 0) return -1
                    missingIdx = idx
                }
            }
            return missingIdx
        }
    }

    private class Universe(
        val activeGarments: List<Garment>,
        val outfits: List<IndexedOutfit>,
        val outfitsByGarment: Array<IntArray>,
    )

    private fun buildUniverse(
        filteredCloset: List<Garment>,
        lanes: List<OccasionLane>,
        request: TripPackRequest,
        contextTemplate: ScoringContext?,
        ignoreCooldowns: Boolean,
    ): Universe {
        val tupleBuilders = LinkedHashMap<TupleKey, MutableList<Pair<Int, OutfitCandidate>>>()
        val base = contextTemplate ?: ScoringContext(lane = lanes.first())

        for (lIdx in lanes.indices) {
            val lane = lanes[lIdx]
            val laneCtx = base.copy(
                lane = lane,
                weather = WeatherContext(
                    tempC = request.targetTempC,
                    apparentTempC = request.targetTempC,
                    precipProb = request.precipProb,
                    humidity = base.weather.humidity,
                    fetchedAtEpochMs = base.weather.fetchedAtEpochMs,
                ),
                nowEpochMs = if (ignoreCooldowns) 0L else base.nowEpochMs,
                mode = contextTemplate?.mode ?: ScoringMode.HYBRID_TASTE,
            )
            val generated = scoringEngine.generateOutfits(
                garments = filteredCloset,
                context = laneCtx,
                topK = MAX_CANDIDATES_PER_LANE,
                diverse = false,
            )
            for (cand in generated.outfits) {
                val key = TupleKey(
                    topId = cand.top?.id,
                    bottomId = cand.bottom?.id,
                    onePieceId = cand.onePiece?.id,
                    footwearId = cand.footwear.id,
                    layerId = cand.layer?.id,
                    accessoryId = cand.accessory?.id,
                )
                tupleBuilders.getOrPut(key) { ArrayList(2) }.add(lIdx to cand)
            }
        }

        if (tupleBuilders.isEmpty()) {
            return Universe(emptyList(), emptyList(), emptyArray())
        }

        val usedIds = HashSet<String>(filteredCloset.size * 2)
        for (key in tupleBuilders.keys) {
            if (key.topId != null) usedIds.add(key.topId)
            if (key.bottomId != null) usedIds.add(key.bottomId)
            if (key.onePieceId != null) usedIds.add(key.onePieceId)
            usedIds.add(key.footwearId)
            if (key.layerId != null) usedIds.add(key.layerId)
            if (key.accessoryId != null) usedIds.add(key.accessoryId)
        }
        val activeGarments = filteredCloset.filter { it.id in usedIds }
        val idToIdx = HashMap<String, Int>(activeGarments.size * 2)
        for (i in activeGarments.indices) {
            idToIdx[activeGarments[i].id] = i
        }

        val outfits = ArrayList<IndexedOutfit>(tupleBuilders.size)
        val perGarmentLists = Array(activeGarments.size) { ArrayList<Int>() }

        for ((key, entries) in tupleBuilders) {
            val indicesList = ArrayList<Int>(5)
            key.onePieceId?.let { indicesList.add(idToIdx.getValue(it)) }
            key.topId?.let { indicesList.add(idToIdx.getValue(it)) }
            key.bottomId?.let { indicesList.add(idToIdx.getValue(it)) }
            indicesList.add(idToIdx.getValue(key.footwearId))
            key.layerId?.let { indicesList.add(idToIdx.getValue(it)) }
            key.accessoryId?.let { indicesList.add(idToIdx.getValue(it)) }
            val garmentIndices = indicesList.toIntArray()

            var validMask = 0
            var highMask = 0
            var maxScore = 0.0
            val laneCandidates = arrayOfNulls<OutfitCandidate>(lanes.size)

            for ((lIdx, cand) in entries) {
                val bit = 1 shl lIdx
                validMask = validMask or bit
                if (cand.score >= highScoreThreshold) {
                    highMask = highMask or bit
                }
                if (cand.score > maxScore) {
                    maxScore = cand.score
                }
                laneCandidates[lIdx] = cand
            }

            val outfitIndex = outfits.size
            outfits.add(
                IndexedOutfit(
                    garmentIndices = garmentIndices,
                    validLaneMask = validMask,
                    highLaneMask = highMask,
                    maxScore = maxScore,
                    laneCandidates = laneCandidates,
                ),
            )
            for (gIdx in garmentIndices) {
                perGarmentLists[gIdx].add(outfitIndex)
            }
        }

        val outfitsByGarment = Array(activeGarments.size) { gIdx ->
            perGarmentLists[gIdx].toIntArray()
        }
        return Universe(activeGarments, outfits, outfitsByGarment)
    }

    private fun runGreedySelection(
        selected: BooleanArray,
        bagCosts: IntArray,
        outfits: List<IndexedOutfit>,
        outfitsByGarment: Array<IntArray>,
        targetByLane: IntArray,
        targetHighByLane: IntArray,
        targetTotalUnique: Int,
    ) {
        val laneCount = targetByLane.size
        val unlockedByLane = IntArray(laneCount)
        val unlockedHighByLane = IntArray(laneCount)
        val laneDeficit = IntArray(laneCount)
        val laneHighDeficit = IntArray(laneCount)

        while (true) {
            unlockedByLane.fill(0)
            unlockedHighByLane.fill(0)
            var unlockedTotal = 0
            for (u in outfits) {
                if (!u.isUnlockedBy(selected)) continue
                unlockedTotal++
                for (l in 0 until laneCount) {
                    val bit = 1 shl l
                    if ((u.validLaneMask and bit) != 0) unlockedByLane[l]++
                    if ((u.highLaneMask and bit) != 0) unlockedHighByLane[l]++
                }
            }

            var anyDeficit = false
            for (l in 0 until laneCount) {
                laneDeficit[l] = maxOf(0, targetByLane[l] - unlockedByLane[l])
                laneHighDeficit[l] = maxOf(0, targetHighByLane[l] - unlockedHighByLane[l])
                if (laneDeficit[l] > 0 || laneHighDeficit[l] > 0) {
                    anyDeficit = true
                }
            }
            val totalDeficit = maxOf(0, targetTotalUnique - unlockedTotal)
            if (!anyDeficit && totalDeficit == 0) break

            // Step A: Find best single garment unlocking >= 1 needed outfit (weighted marginal / cost).
            var bestSingleIdx = -1
            var bestSingleRatio = 0.0
            var bestSingleScoreTie = -1.0

            val newValidLane = IntArray(laneCount)
            val newHighLane = IntArray(laneCount)

            for (gIdx in selected.indices) {
                if (selected[gIdx]) continue
                newValidLane.fill(0)
                newHighLane.fill(0)
                var newTotalHigh = 0
                var newTotalAny = 0
                var scoreSum = 0.0

                for (oIdx in outfitsByGarment[gIdx]) {
                    val u = outfits[oIdx]
                    if (u.singleMissingGarment(selected) != gIdx) continue
                    newTotalAny++
                    if (u.isAnyHigh) newTotalHigh++
                    scoreSum += u.maxScore
                    for (l in 0 until laneCount) {
                        val bit = 1 shl l
                        if ((u.validLaneMask and bit) != 0) newValidLane[l]++
                        if ((u.highLaneMask and bit) != 0) newHighLane[l]++
                    }
                }
                if (newTotalAny == 0) continue

                var weightedUtility = 0.0
                for (l in 0 until laneCount) {
                    val usefulHigh = minOf(newHighLane[l], laneHighDeficit[l])
                    val usefulFallback = minOf(newValidLane[l], laneDeficit[l]) - usefulHigh
                    if (usefulHigh > 0) weightedUtility += usefulHigh * HIGH_OUTFIT_WEIGHT
                    if (usefulFallback > 0) weightedUtility += usefulFallback * FALLBACK_OUTFIT_WEIGHT
                }
                if (totalDeficit > 0) {
                    val usefulTotalHigh = minOf(newTotalHigh, totalDeficit)
                    val usefulTotalFallback = minOf(newTotalAny, totalDeficit) - usefulTotalHigh
                    weightedUtility += usefulTotalHigh * TOTAL_HIGH_WEIGHT +
                        maxOf(0, usefulTotalFallback) * TOTAL_FALLBACK_WEIGHT
                }
                if (weightedUtility <= 0.0) continue

                // Tie-break gently toward garments unlocking more high-scoring outfits overall.
                val ratio = (weightedUtility + 0.05 * newTotalHigh) / bagCosts[gIdx].toDouble()
                val avgScore = scoreSum / newTotalAny.toDouble()
                if (ratio > bestSingleRatio + 1e-9 ||
                    (kotlin.math.abs(ratio - bestSingleRatio) <= 1e-9 && avgScore > bestSingleScoreTie)
                ) {
                    bestSingleRatio = ratio
                    bestSingleScoreTie = avgScore
                    bestSingleIdx = gIdx
                }
            }

            if (bestSingleIdx >= 0) {
                selected[bestSingleIdx] = true
                continue
            }

            // Step B: No single garment completes an outfit for remaining deficits — seed the best missing bundle.
            var bestBundleOutfit: IndexedOutfit? = null
            var bestBundleRatio = -1.0
            var bestBundleScore = -1.0

            for (u in outfits) {
                val missing = u.missingCount(selected)
                if (missing <= 0) continue

                var addressesHighNeed = false
                var addressesAnyNeed = false
                var utility = 0.0
                for (l in 0 until laneCount) {
                    val bit = 1 shl l
                    if (laneHighDeficit[l] > 0 && (u.highLaneMask and bit) != 0) {
                        addressesHighNeed = true
                        utility += HIGH_OUTFIT_WEIGHT
                    } else if (laneDeficit[l] > 0 && (u.validLaneMask and bit) != 0) {
                        addressesAnyNeed = true
                        utility += FALLBACK_OUTFIT_WEIGHT
                    }
                }
                if (totalDeficit > 0) {
                    if (u.isAnyHigh) {
                        addressesHighNeed = true
                        utility += TOTAL_HIGH_WEIGHT
                    } else {
                        addressesAnyNeed = true
                        utility += TOTAL_FALLBACK_WEIGHT
                    }
                }
                if (!addressesHighNeed && !addressesAnyNeed) continue

                var missingCost = 0
                for (gIdx in u.garmentIndices) {
                    if (!selected[gIdx]) missingCost += bagCosts[gIdx]
                }
                if (missingCost <= 0) continue

                val ratio = (utility + 0.01 * u.maxScore) / missingCost.toDouble()
                if (ratio > bestBundleRatio + 1e-9 ||
                    (kotlin.math.abs(ratio - bestBundleRatio) <= 1e-9 && u.maxScore > bestBundleScore)
                ) {
                    bestBundleRatio = ratio
                    bestBundleScore = u.maxScore
                    bestBundleOutfit = u
                }
            }

            if (bestBundleOutfit == null) break
            for (gIdx in bestBundleOutfit.garmentIndices) {
                selected[gIdx] = true
            }
        }
    }

    private fun pruneRedundant(
        selected: BooleanArray,
        bagCosts: IntArray,
        outfits: List<IndexedOutfit>,
        targetByLane: IntArray,
        targetHighByLane: IntArray,
        targetTotalUnique: Int,
    ) {
        val selectedIndices = selected.indices
            .filter { selected[it] }
            .sortedByDescending { bagCosts[it] }
        for (gIdx in selectedIndices) {
            if (!selected[gIdx]) continue
            selected[gIdx] = false
            val eval = evaluateSelection(selected, bagCosts, outfits)
            if (!eval.meetsTargets(targetByLane, targetHighByLane, targetTotalUnique)) {
                selected[gIdx] = true
            }
        }
    }

    private fun runLocalSwapRefinement(
        selected: BooleanArray,
        bagCosts: IntArray,
        outfits: List<IndexedOutfit>,
        targetByLane: IntArray,
        targetHighByLane: IntArray,
        targetTotalUnique: Int,
    ) {
        var currentEval = evaluateSelection(selected, bagCosts, outfits)
        var pass = 0
        while (pass < MAX_SWAP_PASSES) {
            pass++
            var improved = false

            // 1-for-1 swap refinement
            var bestOut = -1
            var bestIn = -1
            var bestEval = currentEval

            for (gOut in selected.indices) {
                if (!selected[gOut]) continue
                selected[gOut] = false
                for (gIn in selected.indices) {
                    if (gIn == gOut || selected[gIn]) continue
                    selected[gIn] = true
                    val candidateEval = evaluateSelection(selected, bagCosts, outfits)
                    if (candidateEval.meetsTargets(targetByLane, targetHighByLane, targetTotalUnique) &&
                        candidateEval.isStrictlyBetterThan(bestEval)
                    ) {
                        bestEval = candidateEval
                        bestOut = gOut
                        bestIn = gIn
                    }
                    selected[gIn] = false
                }
                selected[gOut] = true
            }

            if (bestOut >= 0 && bestIn >= 0) {
                selected[bestOut] = false
                selected[bestIn] = true
                pruneRedundant(
                    selected = selected,
                    bagCosts = bagCosts,
                    outfits = outfits,
                    targetByLane = targetByLane,
                    targetHighByLane = targetHighByLane,
                    targetTotalUnique = targetTotalUnique,
                )
                currentEval = evaluateSelection(selected, bagCosts, outfits)
                improved = true
                continue
            }

            // 2-for-1 collapse refinement when packed item count is compact
            val packedList = selected.indices.filter { selected[it] }
            if (packedList.size <= MAX_TWO_FOR_ONE_PACKED) {
                var bestOut1 = -1
                var bestOut2 = -1
                var bestSingleIn = -1
                var bestCollapseEval = currentEval

                for (i in packedList.indices) {
                    val g1 = packedList[i]
                    selected[g1] = false
                    for (j in i + 1 until packedList.size) {
                        val g2 = packedList[j]
                        selected[g2] = false
                        val removedCost = bagCosts[g1] + bagCosts[g2]
                        for (gIn in selected.indices) {
                            if (selected[gIn] || gIn == g1 || gIn == g2) continue
                            if (bagCosts[gIn] >= removedCost) continue
                            selected[gIn] = true
                            val candidateEval = evaluateSelection(selected, bagCosts, outfits)
                            if (candidateEval.meetsTargets(targetByLane, targetHighByLane, targetTotalUnique) &&
                                candidateEval.isStrictlyBetterThan(bestCollapseEval)
                            ) {
                                bestCollapseEval = candidateEval
                                bestOut1 = g1
                                bestOut2 = g2
                                bestSingleIn = gIn
                            }
                            selected[gIn] = false
                        }
                        selected[g2] = true
                    }
                    selected[g1] = true
                }

                if (bestOut1 >= 0 && bestOut2 >= 0 && bestSingleIn >= 0) {
                    selected[bestOut1] = false
                    selected[bestOut2] = false
                    selected[bestSingleIn] = true
                    currentEval = evaluateSelection(selected, bagCosts, outfits)
                    improved = true
                }
            }

            if (!improved) break
        }
    }

    private class SelectionEvaluation(
        val bagSlots: Int,
        val uniqueCount: Int,
        val uniqueHighCount: Int,
        val totalScoreSum: Double,
        val laneCounts: IntArray,
        val laneHighCounts: IntArray,
    ) {
        fun meetsTargets(
            targetByLane: IntArray,
            targetHighByLane: IntArray,
            targetTotalUnique: Int,
        ): Boolean {
            if (uniqueCount < targetTotalUnique) return false
            for (l in targetByLane.indices) {
                if (laneCounts[l] < targetByLane[l]) return false
                if (laneHighCounts[l] < targetHighByLane[l]) return false
            }
            return true
        }

        fun isStrictlyBetterThan(other: SelectionEvaluation): Boolean {
            if (bagSlots != other.bagSlots) return bagSlots < other.bagSlots
            if (uniqueHighCount != other.uniqueHighCount) return uniqueHighCount > other.uniqueHighCount
            if (uniqueCount != other.uniqueCount) return uniqueCount > other.uniqueCount
            return totalScoreSum > other.totalScoreSum + 1e-6
        }
    }

    private fun evaluateSelection(
        selected: BooleanArray,
        bagCosts: IntArray,
        outfits: List<IndexedOutfit>,
    ): SelectionEvaluation {
        val laneCount = outfits.first().laneCandidates.size
        val laneCounts = IntArray(laneCount)
        val laneHighCounts = IntArray(laneCount)
        var uniqueCount = 0
        var uniqueHighCount = 0
        var totalScoreSum = 0.0

        for (u in outfits) {
            if (!u.isUnlockedBy(selected)) continue
            uniqueCount++
            if (u.isAnyHigh) uniqueHighCount++
            totalScoreSum += u.maxScore
            for (l in 0 until laneCount) {
                val bit = 1 shl l
                if ((u.validLaneMask and bit) != 0) laneCounts[l]++
                if ((u.highLaneMask and bit) != 0) laneHighCounts[l]++
            }
        }

        var bagSlots = 0
        for (i in selected.indices) {
            if (selected[i]) bagSlots += bagCosts[i]
        }

        return SelectionEvaluation(
            bagSlots = bagSlots,
            uniqueCount = uniqueCount,
            uniqueHighCount = uniqueHighCount,
            totalScoreSum = totalScoreSum,
            laneCounts = laneCounts,
            laneHighCounts = laneHighCounts,
        )
    }

    companion object {
        const val DEFAULT_HIGH_SCORE_THRESHOLD: Double = 70.0
        private const val MAX_CANDIDATES_PER_LANE = 3_000
        private const val MAX_SWAP_PASSES = 10
        private const val MAX_TWO_FOR_ONE_PACKED = 24
        private const val HIGH_OUTFIT_WEIGHT = 100.0
        private const val FALLBACK_OUTFIT_WEIGHT = 15.0
        private const val TOTAL_HIGH_WEIGHT = 30.0
        private const val TOTAL_FALLBACK_WEIGHT = 5.0

        val Default: SetCoverPackingSolver = SetCoverPackingSolver()

        fun bagSlotCost(garment: Garment): Int = when (garment.slot) {
            GarmentSlot.TOP -> 1
            GarmentSlot.BOTTOM -> if (garment.warmth == WarmthTier.LIGHT) 1 else 2
            GarmentSlot.ONE_PIECE -> if (garment.warmth == WarmthTier.LIGHT) 1 else 2
            GarmentSlot.LAYER -> if (garment.warmth == WarmthTier.HEAVY) 3 else 2
            GarmentSlot.FOOTWEAR -> 3
            GarmentSlot.ACCESSORY -> 1
        }

        fun solve(
            closet: Iterable<Garment>,
            request: TripPackRequest,
            contextTemplate: ScoringContext? = null,
            ignoreCooldowns: Boolean = true,
        ): TripPackPlan = Default.solve(closet, request, contextTemplate, ignoreCooldowns)
    }
}
