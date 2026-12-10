package com.fitfolio.feature.scanner

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FittingRoomVerdict
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.DiversityReranker
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.components.OutfitActionHelper
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Existing wardrobe item flagged by the > 0.90 Marqo-FashionSigLIP cosine redundancy check,
 * or surfaced as the closest same-slot visual twin in the Store Check comparison.
 */
data class RedundantClosetMatch(
    val garment: Garment,
    val cosineSimilarity: Float,
)

/**
 * Blunt Store Check editorial purchase verdict derived deterministically from [StoreScanSimulationReport].
 */
enum class StoreCheckVerdict(val headline: String) {
    BUY("BUY"),
    SLEEP_ON_IT("SLEEP ON IT"),
    SKIP("SKIP"),
}

/**
 * Deterministic whole-closet simulation & redundancy verdict for an ephemeral store candidate
 * or persisted [StoreWishlistItem].
 */
data class StoreScanSimulationReport(
    val candidate: Garment,
    val lane: OccasionLane,
    val unlocked82PlusCount: Int,
    val totalCleanOutfitsCount: Int,
    val stats: GenerationStats,
    val topComboPreviews: List<OutfitCandidate>,
    val laundryGarmentIds: Set<String>,
    val laundryIncludedOutfitsCount: Int,
    val redundantMatches: List<RedundantClosetMatch>,
    val isStrongSkipWarning: Boolean,
    val hasCandidateEmbedding: Boolean,
    val emptyReason: String?,
    val elapsedNanos: Long,
    val versatilityPct: Int = 0,
    val personalFitScore: Double = 50.0,
    val fitsSelectedLane: Boolean = true,
    val supportedLaneCount: Int = candidate.occasions.size,
    val gapFillSummary: String = "",
    val isGapFill: Boolean = false,
    val closestOwnedMatch: RedundantClosetMatch? = null,
    val closestSameSlotGarment: Garment? = null,
    val nearDuplicates: List<NearDuplicateMatch> = emptyList(),
    val fittingRoomVerdict: FittingRoomVerdict? = null,
) {
    val laundryIncludedCount: Int
        get() = laundryGarmentIds.size

    val elapsedMs: Double
        get() = elapsedNanos / 1_000_000.0

    val verdict: StoreCheckVerdict
        get() = resolveStoreCheckVerdict(this)
}

fun resolveStoreCheckVerdict(report: StoreScanSimulationReport): StoreCheckVerdict = when {
    report.isStrongSkipWarning -> StoreCheckVerdict.SKIP
    report.totalCleanOutfitsCount == 0 -> StoreCheckVerdict.SKIP
    report.redundantMatches.isNotEmpty() && report.unlocked82PlusCount == 0 -> StoreCheckVerdict.SKIP
    report.redundantMatches.isNotEmpty() -> StoreCheckVerdict.SLEEP_ON_IT
    report.unlocked82PlusCount == 0 -> StoreCheckVerdict.SLEEP_ON_IT
    report.unlocked82PlusCount < 3 && !report.isGapFill && report.versatilityPct < 40 -> StoreCheckVerdict.SLEEP_ON_IT
    else -> StoreCheckVerdict.BUY
}

/**
 * Live dynamically re-simulated evaluation for a persisted [StoreWishlistItem].
 */
data class WishlistEvaluatedItem(
    val item: StoreWishlistItem,
    val report: StoreScanSimulationReport,
    val laneUnlocked82Plus: Map<OccasionLane, Int> = emptyMap(),
) {
    val id: String
        get() = item.id

    val versatilityPct: Int
        get() = report.versatilityPct

    val unlocked82PlusCount: Int
        get() = report.unlocked82PlusCount

    val personalFitScore: Double
        get() = report.personalFitScore

    val redundantMatches: List<RedundantClosetMatch>
        get() = report.redundantMatches

    val isStrongSkipWarning: Boolean
        get() = report.isStrongSkipWarning

    val gapFillSummary: String
        get() = report.gapFillSummary

    val isGapFill: Boolean
        get() = report.isGapFill

    val fitsSelectedLane: Boolean
        get() = report.fitsSelectedLane

    val supportedLaneCount: Int
        get() = report.supportedLaneCount
}

enum class ComparisonWinner {
    CANDIDATE_A,
    CANDIDATE_B,
    TIE,
}

data class WishlistComparisonMetrics(
    val evaluated: WishlistEvaluatedItem,
    val compositeScore: Double,
    val laneFitLabel: String,
    val redundancyLabel: String,
)

data class WishlistComparisonResult(
    val candidateA: WishlistComparisonMetrics,
    val candidateB: WishlistComparisonMetrics,
    val winner: ComparisonWinner,
    val winnerReason: String,
)

/**
 * Pure-Kotlin, deterministic "Should I Buy This?" simulator, dynamic wishlist evaluator,
 * 2-item comparison ranker, and cosine redundancy checker.
 * Evaluates candidates against the user's confirmed owned closet (including items currently in
 * laundry cooldown while excluding `isDraft == true` items) with zero disk persistence.
 */
class StoreScannerSimulator(
    private val scoringEngine: OutfitScoringEngine = OutfitScoringEngine.Default,
    private val counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine(scoringEngine),
) {
    fun simulate(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        closet: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
        retailPriceAmount: Double? = null,
        careTagInfo: CareTagInfo? = null,
    ): StoreScanSimulationReport {
        val startNs = System.nanoTime()
        val availableCloset = closet.filter { !it.isDraft && it.isAvailable && it.id != candidate.id }
        val effectiveContext = buildEffectiveScoringContext(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateNormalizedEmbedding,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
        )

        val lockResult = scoringEngine.solveLockedItem(
            closet = availableCloset,
            request = LockItemRequest(
                lockedGarments = listOf(candidate),
                context = effectiveContext,
                topK = Int.MAX_VALUE,
                diverse = false,
                ignoreAllCooldowns = true,
            ),
        )

        val allOutfits = lockResult.outfits
        val highScoreOutfits = allOutfits.filter { it.score >= HIGH_SCORE_THRESHOLD }
        val unlocked82PlusCount = highScoreOutfits.size
        val totalCleanOutfitsCount = allOutfits.size
        val topComboPreviews = DiversityReranker.selectDiverseTopK(
            ranked = allOutfits,
            topK = TOP_COMBO_PREVIEW_LIMIT,
        )

        val now = scoringContext.nowEpochMs
        val laundryGarmentIds = HashSet<String>()
        var laundryOutfitsCount = 0
        for (outfit in allOutfits) {
            var usesLaundry = false
            for (piece in outfit.garments()) {
                if (piece.id != candidate.id && piece.isOnCooldown(now)) {
                    laundryGarmentIds.add(piece.id)
                    usesLaundry = true
                }
            }
            if (usesLaundry) {
                laundryOutfitsCount++
            }
        }

        val similarityAnalysis = analyzeClosetSimilarity(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateNormalizedEmbedding,
            availableCloset = availableCloset,
            closetEmbeddings = closetEmbeddings,
        )
        val hasCandidateEmbedding = similarityAnalysis.hasCandidateEmbedding
        val redundantMatches = similarityAnalysis.redundantMatches
        val nearDuplicates = similarityAnalysis.nearDuplicates
        val closestOwnedMatch = redundantMatches.firstOrNull()
            ?: nearDuplicates.firstOrNull()?.let { RedundantClosetMatch(it.garment, it.cosineSimilarity) }
            ?: similarityAnalysis.closestSameSlotMatch
        val closestSameSlotGarment = closestOwnedMatch?.garment
            ?: findFallbackSameSlotGarment(candidate, availableCloset)

        val emptyReason = if (allOutfits.isEmpty()) {
            explainEmptySimulation(
                candidate = candidate,
                vetoCounts = lockResult.stats.vetoCounts,
            )
        } else {
            null
        }

        val versatilityPct = computeVersatilityPct(
            candidate = candidate,
            availableCloset = availableCloset,
            allOutfits = allOutfits,
            highScoreOutfits = highScoreOutfits,
        )
        val personalFitScore = if (allOutfits.isEmpty()) {
            NEUTRAL_PERSONAL_FIT_SCORE
        } else {
            val topWindow = allOutfits.take(PERSONAL_FIT_TOP_WINDOW)
            topWindow.sumOf { it.personalScore } / topWindow.size
        }
        val (isGapFill, gapFillSummary) = evaluateWardrobeGapFill(
            candidate = candidate,
            availableCloset = availableCloset,
        )
        val resolvedPriceAmount = retailPriceAmount?.takeIf { it.isFinite() && it > 0.0 }
            ?: careTagInfo?.retailPriceAmount?.takeIf { it.isFinite() && it > 0.0 }
        val fittingRoomVerdict = counterfactualEngine.evaluateFittingRoomVerdict(
            candidate = candidate,
            closet = availableCloset,
            context = effectiveContext,
            nearDuplicates = nearDuplicates,
            retailPriceAmount = resolvedPriceAmount,
            careTagInfo = careTagInfo,
            highScoreThreshold = HIGH_SCORE_THRESHOLD,
        )

        val elapsedNanos = System.nanoTime() - startNs
        return StoreScanSimulationReport(
            candidate = candidate,
            lane = scoringContext.lane,
            unlocked82PlusCount = unlocked82PlusCount,
            totalCleanOutfitsCount = totalCleanOutfitsCount,
            stats = lockResult.stats,
            topComboPreviews = topComboPreviews,
            laundryGarmentIds = laundryGarmentIds,
            laundryIncludedOutfitsCount = laundryOutfitsCount,
            redundantMatches = redundantMatches,
            isStrongSkipWarning = redundantMatches.size >= STRONG_SKIP_MATCH_COUNT,
            hasCandidateEmbedding = hasCandidateEmbedding,
            emptyReason = emptyReason,
            elapsedNanos = elapsedNanos,
            versatilityPct = versatilityPct,
            personalFitScore = personalFitScore,
            fitsSelectedLane = candidate.supportsLane(scoringContext.lane),
            supportedLaneCount = candidate.occasions.size,
            gapFillSummary = gapFillSummary,
            isGapFill = isGapFill,
            closestOwnedMatch = closestOwnedMatch,
            closestSameSlotGarment = closestSameSlotGarment,
            nearDuplicates = nearDuplicates,
            fittingRoomVerdict = fittingRoomVerdict,
        )
    }

    /**
     * Re-simulates a persisted [StoreWishlistItem] against the current live confirmed [closet]
     * and computes per-lane 82+ outfit counts for side-by-side comparison.
     */
    fun evaluateWishlistItem(
        item: StoreWishlistItem,
        closet: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
        includeLaneBreakdown: Boolean = true,
    ): WishlistEvaluatedItem {
        val candidate = item.toCandidateGarment()
        val candidateVec = decodeWishlistEmbedding(item.embeddingFp16)
        val report = simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
            retailPriceAmount = parseRetailPriceAmount(item.priceNote),
        )

        val laneBreakdown = LinkedHashMap<OccasionLane, Int>(OccasionLane.entries.size)
        if (includeLaneBreakdown) {
            val availableCloset = closet.filter { !it.isDraft && it.isAvailable && it.id != candidate.id }
            val effectiveContext = buildEffectiveScoringContext(
                candidate = candidate,
                candidateNormalizedEmbedding = candidateVec,
                closetEmbeddings = closetEmbeddings,
                scoringContext = scoringContext,
            )
            for (lane in OccasionLane.entries) {
                when {
                    lane == scoringContext.lane -> laneBreakdown[lane] = report.unlocked82PlusCount
                    !candidate.supportsLane(lane) -> laneBreakdown[lane] = 0
                    else -> {
                        val laneResult = scoringEngine.solveLockedItem(
                            closet = availableCloset,
                            request = LockItemRequest(
                                lockedGarments = listOf(candidate),
                                context = effectiveContext.copy(lane = lane),
                                topK = Int.MAX_VALUE,
                                diverse = false,
                                ignoreAllCooldowns = true,
                            ),
                        )
                        laneBreakdown[lane] = laneResult.outfits.count { it.score >= HIGH_SCORE_THRESHOLD }
                    }
                }
            }
        } else {
            laneBreakdown[scoringContext.lane] = report.unlocked82PlusCount
        }

        return WishlistEvaluatedItem(
            item = item,
            report = report,
            laneUnlocked82Plus = laneBreakdown,
        )
    }

    /**
     * Convenience entry point comparing two [StoreWishlistItem]s against the live closet.
     */
    fun compareWishlistCandidates(
        itemA: StoreWishlistItem,
        itemB: StoreWishlistItem,
        closet: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): WishlistComparisonResult {
        val evalA = evaluateWishlistItem(
            item = itemA,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
            includeLaneBreakdown = true,
        )
        val evalB = evaluateWishlistItem(
            item = itemB,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = scoringContext,
            includeLaneBreakdown = true,
        )
        return compareWishlistItems(
            evalA = evalA,
            evalB = evalB,
            selectedLane = scoringContext.lane,
        )
    }

    /**
     * Ranks two already-evaluated wishlist items side-by-side (`Compare A vs B`) using versatility %,
     * unlocked >= 82 outfits, LinUCB personal fit, multi-lane coverage, wardrobe gap fill, and
     * cosine redundancy penalties.
     */
    fun compareWishlistItems(
        evalA: WishlistEvaluatedItem,
        evalB: WishlistEvaluatedItem,
        selectedLane: OccasionLane,
    ): WishlistComparisonResult {
        val metricsA = buildComparisonMetrics(evalA, selectedLane)
        val metricsB = buildComparisonMetrics(evalB, selectedLane)

        val winner = resolveWinner(metricsA, metricsB)
        val winnerReason = buildWinnerReason(
            winner = winner,
            metricsA = metricsA,
            metricsB = metricsB,
            selectedLane = selectedLane,
        )

        return WishlistComparisonResult(
            candidateA = metricsA,
            candidateB = metricsB,
            winner = winner,
            winnerReason = winnerReason,
        )
    }

    private fun buildComparisonMetrics(
        eval: WishlistEvaluatedItem,
        selectedLane: OccasionLane,
    ): WishlistComparisonMetrics {
        val activeLaneFits = eval.fitsSelectedLane
        val activeLanesWithOutfits = eval.laneUnlocked82Plus.count { it.value > 0 }
            .takeIf { eval.laneUnlocked82Plus.isNotEmpty() }
            ?: if (eval.unlocked82PlusCount > 0) 1 else 0
        val effectiveLaneCount = maxOf(eval.supportedLaneCount, activeLanesWithOutfits)

        val versatilityComponent = eval.versatilityPct.toDouble()
        val unlockedVolumeComponent = if (eval.unlocked82PlusCount <= 0) {
            0.0
        } else {
            100.0 * (eval.unlocked82PlusCount.toDouble() / (eval.unlocked82PlusCount + 8.0))
        }
        val personalFitComponent = eval.personalFitScore.coerceIn(0.0, 100.0)
        val laneFitComponent = (effectiveLaneCount.toDouble() / OccasionLane.entries.size) * 70.0 +
            if (activeLaneFits) 30.0 else 0.0
        val gapBonus = if (eval.isGapFill) 5.0 else 0.0
        val redundancyPenalty = when {
            eval.redundantMatches.isEmpty() -> 0.0
            eval.redundantMatches.size == 1 -> 15.0
            else -> minOf(45.0, 35.0 + (eval.redundantMatches.size - 2) * 5.0)
        }

        val compositeScore = (
            0.35 * versatilityComponent +
                0.30 * unlockedVolumeComponent +
                0.15 * personalFitComponent +
                0.15 * laneFitComponent +
                gapBonus -
                redundancyPenalty
            )

        val laneFitLabel = buildString {
            append("${eval.supportedLaneCount}/${OccasionLane.entries.size} lanes")
            if (!activeLaneFits) {
                append(" · Blocked in ${selectedLane.displayName}")
            } else if (activeLanesWithOutfits > 0) {
                append(" · $activeLanesWithOutfits active")
            }
        }
        val redundancyLabel = when {
            !eval.report.hasCandidateEmbedding -> "Embedding offline"
            eval.redundantMatches.isEmpty() -> "Unique addition"
            eval.redundantMatches.size == 1 -> {
                val pct = (eval.redundantMatches[0].cosineSimilarity * 100f).roundToInt()
                "1 similar ($pct%)"
            }
            else -> "Skip (${eval.redundantMatches.size} >90% matches)"
        }

        return WishlistComparisonMetrics(
            evaluated = eval,
            compositeScore = compositeScore,
            laneFitLabel = laneFitLabel,
            redundancyLabel = redundancyLabel,
        )
    }

    private fun resolveWinner(
        metricsA: WishlistComparisonMetrics,
        metricsB: WishlistComparisonMetrics,
    ): ComparisonWinner {
        val diff = metricsA.compositeScore - metricsB.compositeScore
        if (abs(diff) > COMPARISON_TIE_EPSILON) {
            return if (diff > 0.0) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
        }
        val evalA = metricsA.evaluated
        val evalB = metricsB.evaluated
        return when {
            evalA.unlocked82PlusCount != evalB.unlocked82PlusCount ->
                if (evalA.unlocked82PlusCount > evalB.unlocked82PlusCount) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
            evalA.versatilityPct != evalB.versatilityPct ->
                if (evalA.versatilityPct > evalB.versatilityPct) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
            evalA.redundantMatches.size != evalB.redundantMatches.size ->
                if (evalA.redundantMatches.size < evalB.redundantMatches.size) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
            abs(evalA.personalFitScore - evalB.personalFitScore) > 0.5 ->
                if (evalA.personalFitScore > evalB.personalFitScore) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
            evalA.supportedLaneCount != evalB.supportedLaneCount ->
                if (evalA.supportedLaneCount > evalB.supportedLaneCount) ComparisonWinner.CANDIDATE_A else ComparisonWinner.CANDIDATE_B
            else -> ComparisonWinner.TIE
        }
    }

    private fun buildWinnerReason(
        winner: ComparisonWinner,
        metricsA: WishlistComparisonMetrics,
        metricsB: WishlistComparisonMetrics,
        selectedLane: OccasionLane,
    ): String {
        if (winner == ComparisonWinner.TIE) {
            return "Even match on versatility, unlocked outfits, and closet uniqueness."
        }
        val (lead, trail) = if (winner == ComparisonWinner.CANDIDATE_A) {
            metricsA.evaluated to metricsB.evaluated
        } else {
            metricsB.evaluated to metricsA.evaluated
        }
        val leadName = lead.report.candidate.name
        val reasons = ArrayList<String>(4)

        val outfitDelta = lead.unlocked82PlusCount - trail.unlocked82PlusCount
        if (outfitDelta > 0) {
            reasons.add("+$outfitDelta more 82+ outfits")
        }
        val versatilityDelta = lead.versatilityPct - trail.versatilityPct
        if (versatilityDelta > 0) {
            reasons.add("${lead.versatilityPct}% vs ${trail.versatilityPct}% versatility")
        }
        if (lead.redundantMatches.size < trail.redundantMatches.size) {
            if (lead.redundantMatches.isEmpty()) {
                reasons.add("avoids ${trail.redundantMatches.size} closet duplicate${if (trail.redundantMatches.size == 1) "" else "s"}")
            } else {
                reasons.add("fewer closet duplicates")
            }
        }
        if (lead.fitsSelectedLane && !trail.fitsSelectedLane) {
            reasons.add("fits ${selectedLane.displayName}")
        } else if (lead.supportedLaneCount > trail.supportedLaneCount) {
            reasons.add("fits ${lead.supportedLaneCount}/${OccasionLane.entries.size} lanes")
        }
        if (lead.isGapFill && !trail.isGapFill) {
            reasons.add(lead.gapFillSummary.replaceFirstChar { it.lowercase() })
        }
        if (reasons.isEmpty() && lead.personalFitScore > trail.personalFitScore + 0.5) {
            reasons.add("stronger personal taste affinity")
        }
        if (reasons.isEmpty()) {
            reasons.add("higher overall wardrobe score")
        }
        return "Recommended: $leadName — ${reasons.take(3).joinToString(", ")}."
    }

    private fun computeVersatilityPct(
        candidate: Garment,
        availableCloset: List<Garment>,
        allOutfits: List<OutfitCandidate>,
        highScoreOutfits: List<OutfitCandidate>,
    ): Int {
        if (allOutfits.isEmpty()) return 0

        val eligiblePartners = availableCloset.filter { partner ->
            partner.slot != candidate.slot &&
                !(candidate.slot == GarmentSlot.ONE_PIECE &&
                    (partner.slot == GarmentSlot.TOP || partner.slot == GarmentSlot.BOTTOM)) &&
                !(partner.slot == GarmentSlot.ONE_PIECE &&
                    (candidate.slot == GarmentSlot.TOP || candidate.slot == GarmentSlot.BOTTOM))
        }
        val totalPartners = maxOf(1, eligiblePartners.size)

        val reachedHighPartners = HashSet<String>()
        for (outfit in highScoreOutfits) {
            for (piece in outfit.garments()) {
                if (piece.id != candidate.id) reachedHighPartners.add(piece.id)
            }
        }
        val reachedCleanPartners = HashSet<String>()
        for (outfit in allOutfits) {
            for (piece in outfit.garments()) {
                if (piece.id != candidate.id) reachedCleanPartners.add(piece.id)
            }
        }

        val partnerScore = 0.75 * (reachedHighPartners.size.toDouble() / totalPartners) +
            0.25 * (reachedCleanPartners.size.toDouble() / totalPartners)
        val highMatchRatio = highScoreOutfits.size.toDouble() / allOutfits.size
        val meanScore = allOutfits.sumOf { it.score } / allOutfits.size
        val qualityScore = 0.65 * highMatchRatio + 0.35 * ((meanScore - 50.0) / 50.0).coerceIn(0.0, 1.0)
        val laneScore = (candidate.occasions.size.toDouble() / OccasionLane.entries.size).coerceIn(0.0, 1.0)

        return ((0.50 * partnerScore + 0.30 * qualityScore + 0.20 * laneScore) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
    }

    private fun evaluateWardrobeGapFill(
        candidate: Garment,
        availableCloset: List<Garment>,
    ): Pair<Boolean, String> {
        val sameSlot = availableCloset.filter { it.slot == candidate.slot }
        val slotTitle = slotSingularLabel(candidate.slot)

        if (sameSlot.isEmpty()) {
            return true to "First $slotTitle in closet"
        }
        if (candidate.isNeutral &&
            sameSlot.none { it.isNeutral && it.lightnessTier == candidate.lightnessTier }
        ) {
            val lightnessLabel = when (candidate.lightnessTier) {
                LightnessTier.LIGHT -> "Light"
                LightnessTier.MID -> "Mid-Tone"
                LightnessTier.DARK -> "Dark"
            }
            return true to "Fills missing $lightnessLabel Neutral $slotTitle"
        }
        if (candidate.slot == GarmentSlot.FOOTWEAR &&
            !candidate.rainSensitive &&
            sameSlot.none { !it.rainSensitive }
        ) {
            return true to "Fills missing Rain-Ready Footwear"
        }
        if (candidate.warmth == WarmthTier.HEAVY && sameSlot.none { it.warmth == WarmthTier.HEAVY }) {
            return true to "Fills missing Cold-Weather $slotTitle"
        }
        val missingLane = candidate.occasions.firstOrNull { lane ->
            sameSlot.none { lane in it.occasions }
        }
        if (missingLane != null) {
            return true to "Unlocks ${missingLane.displayName} $slotTitle coverage"
        }
        if (sameSlot.none { it.primaryColor == candidate.primaryColor }) {
            return true to "Adds new ${candidate.primaryColor.displayLabel()} $slotTitle"
        }
        val plural = slotPluralLabel(candidate.slot, count = sameSlot.size)
        return false to "${sameSlot.size} $plural already in closet"
    }

    private fun explainEmptySimulation(
        candidate: Garment,
        vetoCounts: Map<com.fitfolio.core.model.VetoReason, Int>,
    ): String {
        if (vetoCounts.isEmpty()) {
            return when (candidate.slot) {
                GarmentSlot.ONE_PIECE -> "Need at least one clean Footwear eligible for this lane."
                GarmentSlot.ACCESSORY -> "Need a complete outfit (Top + Bottom + Footwear or One-Piece + Footwear) in this lane."
                else -> OutfitActionHelper.explainDominantVeto(vetoCounts)
            }
        }
        return OutfitActionHelper.explainDominantVeto(vetoCounts)
    }

    private data class ClosetSimilarityAnalysis(
        val hasCandidateEmbedding: Boolean,
        val redundantMatches: List<RedundantClosetMatch>,
        val nearDuplicates: List<NearDuplicateMatch>,
        val closestSameSlotMatch: RedundantClosetMatch?,
    )

    private fun analyzeClosetSimilarity(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        availableCloset: List<Garment>,
        closetEmbeddings: List<GarmentEmbedding>,
    ): ClosetSimilarityAnalysis {
        if (candidateNormalizedEmbedding == null ||
            candidateNormalizedEmbedding.size != Float16Codec.EMBEDDING_DIMENSIONS ||
            candidateNormalizedEmbedding.any { !it.isFinite() }
        ) {
            return ClosetSimilarityAnalysis(
                hasCandidateEmbedding = false,
                redundantMatches = emptyList(),
                nearDuplicates = emptyList(),
                closestSameSlotMatch = null,
            )
        }

        val candidateUnit = Float16Codec.l2Normalize(candidateNormalizedEmbedding)
        if (candidateUnit.all { it == 0f }) {
            return ClosetSimilarityAnalysis(
                hasCandidateEmbedding = false,
                redundantMatches = emptyList(),
                nearDuplicates = emptyList(),
                closestSameSlotMatch = null,
            )
        }

        val closetById = availableCloset.associateBy { it.id }
        val matches = ArrayList<RedundantClosetMatch>()
        val nearDuplicates = ArrayList<NearDuplicateMatch>()
        var bestSameSlotMatch: RedundantClosetMatch? = null

        for (entry in closetEmbeddings) {
            val garment = closetById[entry.garmentId] ?: continue
            if (garment.slot != candidate.slot) {
                continue
            }
            if (entry.vectorFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) {
                continue
            }
            val decoded = runCatching { Float16Codec.decodeEmbedding(entry.vectorFp16) }.getOrNull()
                ?: continue
            if (decoded.any { !it.isFinite() }) {
                continue
            }
            val normalized = Float16Codec.l2Normalize(decoded)
            val similarity = Float16Codec.cosineSimilarity(candidateUnit, normalized)

            val candidateMatch = RedundantClosetMatch(
                garment = garment,
                cosineSimilarity = similarity,
            )
            if (bestSameSlotMatch == null || isBetterMatch(candidateMatch, bestSameSlotMatch, candidate.primaryColor)) {
                bestSameSlotMatch = candidateMatch
            }

            if (similarity > NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD) {
                nearDuplicates.add(
                    NearDuplicateMatch(
                        garment = garment,
                        cosineSimilarity = similarity,
                        totalWears = garment.totalWears,
                    ),
                )
            }

            if (garment.primaryColor == candidate.primaryColor && similarity > REDUNDANCY_COSINE_THRESHOLD) {
                matches.add(candidateMatch)
            }
        }

        matches.sortWith(
            compareByDescending<RedundantClosetMatch> { it.cosineSimilarity }
                .thenBy { it.garment.name }
                .thenBy { it.garment.id },
        )
        nearDuplicates.sortWith(
            compareByDescending<NearDuplicateMatch> { it.cosineSimilarity }
                .thenByDescending { it.totalWears }
                .thenBy { it.garment.name }
                .thenBy { it.garment.id },
        )
        return ClosetSimilarityAnalysis(
            hasCandidateEmbedding = true,
            redundantMatches = matches,
            nearDuplicates = nearDuplicates,
            closestSameSlotMatch = bestSameSlotMatch,
        )
    }

    private fun isBetterMatch(
        candidateMatch: RedundantClosetMatch,
        currentBest: RedundantClosetMatch,
        candidateColor: ColorBucket,
    ): Boolean {
        val simDiff = candidateMatch.cosineSimilarity - currentBest.cosineSimilarity
        if (simDiff > 1e-5f) return true
        if (simDiff < -1e-5f) return false
        val candSameColor = candidateMatch.garment.primaryColor == candidateColor
        val bestSameColor = currentBest.garment.primaryColor == candidateColor
        if (candSameColor != bestSameColor) return candSameColor
        val nameCmp = candidateMatch.garment.name.compareTo(currentBest.garment.name)
        if (nameCmp != 0) return nameCmp < 0
        return candidateMatch.garment.id < currentBest.garment.id
    }

    private fun findFallbackSameSlotGarment(
        candidate: Garment,
        availableCloset: List<Garment>,
    ): Garment? = availableCloset
        .filter { it.slot == candidate.slot }
        .minWithOrNull(
            compareByDescending<Garment> { it.primaryColor == candidate.primaryColor }
                .thenByDescending { it.subCategory.equals(candidate.subCategory, ignoreCase = true) }
                .thenByDescending { it.lightnessTier == candidate.lightnessTier }
                .thenByDescending { it.totalWears }
                .thenBy { it.name }
                .thenBy { it.id },
        )

    private fun buildEffectiveScoringContext(
        candidate: Garment,
        candidateNormalizedEmbedding: FloatArray?,
        closetEmbeddings: List<GarmentEmbedding>,
        scoringContext: ScoringContext,
    ): ScoringContext {
        val validCandidateVector = candidateNormalizedEmbedding?.takeIf {
            it.size == Float16Codec.EMBEDDING_DIMENSIONS && it.all { value -> value.isFinite() }
        }
        val needsCandidateEmbedding = validCandidateVector != null &&
            candidate.id !in scoringContext.embeddingsByGarmentId
        val hasMissingClosetEmbedding = closetEmbeddings.any {
            it.garmentId !in scoringContext.embeddingsByGarmentId
        }
        if (!needsCandidateEmbedding && !hasMissingClosetEmbedding) {
            return scoringContext
        }

        val mergedEmbeddings = LinkedHashMap<String, GarmentEmbedding>(
            scoringContext.embeddingsByGarmentId.size + closetEmbeddings.size + 1,
        )
        mergedEmbeddings.putAll(scoringContext.embeddingsByGarmentId)

        if (needsCandidateEmbedding) {
            mergedEmbeddings[candidate.id] = GarmentEmbedding(
                garmentId = candidate.id,
                vectorFp16 = Float16Codec.encodeEmbedding(validCandidateVector),
            )
        }

        for (entry in closetEmbeddings) {
            if (entry.garmentId in scoringContext.embeddingsByGarmentId) continue
            if (entry.garmentId == candidate.id && needsCandidateEmbedding) continue
            val existing = mergedEmbeddings[entry.garmentId]
            if (existing == null ||
                (existing.vectorFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE &&
                    entry.vectorFp16.size == Float16Codec.EMBEDDING_BYTE_SIZE)
            ) {
                mergedEmbeddings[entry.garmentId] = entry
            }
        }

        return scoringContext.copy(embeddingsByGarmentId = mergedEmbeddings)
    }

    private fun decodeWishlistEmbedding(embeddingFp16: ByteArray): FloatArray? {
        if (embeddingFp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) return null
        val decoded = runCatching { Float16Codec.decodeEmbedding(embeddingFp16) }.getOrNull() ?: return null
        if (decoded.size != Float16Codec.EMBEDDING_DIMENSIONS || decoded.any { !it.isFinite() }) {
            return null
        }
        return Float16Codec.l2Normalize(decoded)
    }

    companion object {
        const val HIGH_SCORE_THRESHOLD = 82.0
        const val TOP_COMBO_PREVIEW_LIMIT = 8
        const val REDUNDANCY_COSINE_THRESHOLD = 0.90f
        const val NEAR_DUPLICATE_COSINE_THRESHOLD = NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD
        const val STRONG_SKIP_MATCH_COUNT = 2
        const val NEUTRAL_PERSONAL_FIT_SCORE = 50.0
        private const val PERSONAL_FIT_TOP_WINDOW = 5
        private const val COMPARISON_TIE_EPSILON = 0.5
        private val PRICE_TOKEN_REGEX = Regex("""(\d[\d,]*\.?\d*|\.\d+)""")

        /**
         * Extracts a positive retail price from user note input (e.g. "$68", "EUR 120.50") or null.
         */
        fun parseRetailPriceAmount(rawNote: String?): Double? {
            if (rawNote.isNullOrBlank()) return null
            val match = PRICE_TOKEN_REGEX.find(rawNote) ?: return null
            val numeric = match.value.replace(",", "").toDoubleOrNull() ?: return null
            return numeric.takeIf { it.isFinite() && it > 0.0 }
        }
    }
}

internal fun slotSingularLabel(slot: GarmentSlot): String = when (slot) {
    GarmentSlot.TOP -> "Top"
    GarmentSlot.BOTTOM -> "Bottom"
    GarmentSlot.LAYER -> "Layer"
    GarmentSlot.FOOTWEAR -> "Footwear"
    GarmentSlot.ONE_PIECE -> "One-Piece"
    GarmentSlot.ACCESSORY -> "Accessory"
}

internal fun slotPluralLabel(slot: GarmentSlot, count: Int = 2): String = when (slot) {
    GarmentSlot.TOP -> if (count == 1) "top" else "tops"
    GarmentSlot.BOTTOM -> if (count == 1) "bottom" else "bottoms"
    GarmentSlot.LAYER -> if (count == 1) "layer" else "layers"
    GarmentSlot.FOOTWEAR -> "footwear"
    GarmentSlot.ONE_PIECE -> if (count == 1) "one-piece" else "one-pieces"
    GarmentSlot.ACCESSORY -> if (count == 1) "accessory" else "accessories"
}

internal fun ColorBucket.displayLabel(): String =
    name.split('_').joinToString(" ") { part ->
        part.lowercase().replaceFirstChar { it.uppercase() }
    }
