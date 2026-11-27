package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationResult
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.LockItemResult
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.VetoReason
import java.util.EnumMap
import kotlin.math.round

/**
 * Pure-Kotlin combinatorial wardrobe scoring engine covering Stage 1 hard vetoes,
 * Stage 2 `S_rules`, Stage 4 pairwise taste graph + UCB1 Untried Match radar,
 * greedy MMR diversity reranking, Lock-One-Item solving, and Swap-One-Piece re-scoring.
 *
 * Designed for `< 30 ms` evaluation across 15,000+ outfit combinations on JVM/Android.
 */
class OutfitScoringEngine(
    private val ucb1Alpha: Double = TasteGraphEngine.DEFAULT_UCB1_ALPHA,
    private val ucb1Beta: Double = TasteGraphEngine.DEFAULT_UCB1_BETA,
) {
    /**
     * Checks Stage 1 hard vetoes on a tuple `(top, bottom, footwear, layer?)`.
     * Returns `null` if all rules pass, or the first failing [VetoReason].
     */
    fun checkVeto(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        context: ScoringContext,
    ): VetoReason? {
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)
        return Stage1VetoChecker.check(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            context = context,
            edgeIndex = edgeIndex,
            topDenseId = edgeIndex.denseIdOf(top.id),
            bottomDenseId = edgeIndex.denseIdOf(bottom.id),
            footwearDenseId = edgeIndex.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1,
        )
    }

    /**
     * Convenience overload accepting `[top, bottom, footwear]` or `[top, bottom, footwear, layer]`.
     */
    fun checkVeto(items: List<Garment>, context: ScoringContext): VetoReason? {
        require(items.size == 3 || items.size == 4) {
            "Outfit tuple must contain 3 or 4 items (top, bottom, footwear, optional layer), got ${items.size}"
        }
        return checkVeto(
            top = items[0],
            bottom = items[1],
            footwear = items[2],
            layer = if (items.size == 4) items[3] else null,
            context = context,
        )
    }

    /**
     * Evaluates Stage 2 `S_rules` and Stage 4 personal/UCB1 scores for a single outfit tuple.
     */
    fun scoreOutfit(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        context: ScoringContext,
        neuralScore: Double? = null,
    ): OutfitCandidate {
        val faceArray = buildFaceModifierArray(context)
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)
        return scoreInternal(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            context = context,
            faceModifiers = faceArray,
            edgeIndex = edgeIndex,
            topDenseId = edgeIndex.denseIdOf(top.id),
            bottomDenseId = edgeIndex.denseIdOf(bottom.id),
            footwearDenseId = edgeIndex.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1,
            neuralScore = neuralScore,
        )
    }

    /**
     * Convenience overload accepting `[top, bottom, footwear]` or `[top, bottom, footwear, layer]`.
     */
    fun scoreOutfit(
        items: List<Garment>,
        context: ScoringContext,
        neuralScore: Double? = null,
    ): OutfitCandidate {
        require(items.size == 3 || items.size == 4) {
            "Outfit tuple must contain 3 or 4 items, got ${items.size}"
        }
        return scoreOutfit(
            top = items[0],
            bottom = items[1],
            footwear = items[2],
            layer = if (items.size == 4) items[3] else null,
            context = context,
            neuralScore = neuralScore,
        )
    }

    /**
     * Exhaustively evaluates every `(Top, Bottom, Footwear, Optional Layer)` tuple from [garments],
     * applies Stage 1 vetoes + Stage 2/4 scoring + optional greedy MMR diversity reranking.
     */
    fun generateOutfits(
        garments: Iterable<Garment>,
        context: ScoringContext,
        topK: Int = 15,
        diverse: Boolean = true,
    ): GenerationResult {
        val startNs = System.nanoTime()
        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()

        for (g in garments) {
            when (g.slot) {
                GarmentSlot.TOP -> tops.add(g)
                GarmentSlot.BOTTOM -> bottoms.add(g)
                GarmentSlot.FOOTWEAR -> footwears.add(g)
                GarmentSlot.LAYER -> layers.add(g)
            }
        }

        val layerChoices = arrayOfNulls<Garment>(layers.size + 1)
        for (i in layers.indices) {
            layerChoices[i + 1] = layers[i]
        }

        return evaluateGrid(
            tops = tops,
            bottoms = bottoms,
            footwears = footwears,
            layerChoices = layerChoices,
            context = context,
            topK = topK,
            diverse = diverse,
            skipCooldownMask = 0,
            startNs = startNs,
        )
    }

    /**
     * Solves completions when 1..4 garments (at most one per slot) are locked.
     */
    fun solveLockedItem(
        closet: Iterable<Garment>,
        request: LockItemRequest,
    ): LockItemResult {
        val startNs = System.nanoTime()
        var lockedTop: Garment? = null
        var lockedBottom: Garment? = null
        var lockedFootwear: Garment? = null
        var lockedLayer: Garment? = null

        for (locked in request.lockedGarments) {
            when (locked.slot) {
                GarmentSlot.TOP -> lockedTop = locked
                GarmentSlot.BOTTOM -> lockedBottom = locked
                GarmentSlot.FOOTWEAR -> lockedFootwear = locked
                GarmentSlot.LAYER -> lockedLayer = locked
            }
        }

        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()

        if (lockedTop != null) tops.add(lockedTop)
        if (lockedBottom != null) bottoms.add(lockedBottom)
        if (lockedFootwear != null) footwears.add(lockedFootwear)

        val excluded = request.excludeGarmentIds
        for (g in closet) {
            if (g.id in excluded) continue
            when (g.slot) {
                GarmentSlot.TOP -> if (lockedTop == null) tops.add(g)
                GarmentSlot.BOTTOM -> if (lockedBottom == null) bottoms.add(g)
                GarmentSlot.FOOTWEAR -> if (lockedFootwear == null) footwears.add(g)
                GarmentSlot.LAYER -> if (lockedLayer == null) layers.add(g)
            }
        }

        // When a LAYER is explicitly locked, evaluate ONLY with that layer (not null).
        val layerChoices = if (lockedLayer != null) {
            arrayOf<Garment?>(lockedLayer)
        } else {
            Array<Garment?>(layers.size + 1) { idx -> if (idx == 0) null else layers[idx - 1] }
        }

        var skipCooldownMask = 0
        if (request.ignoreLockedItemCooldown) {
            if (lockedTop != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_TOP_BIT
            if (lockedBottom != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_BOTTOM_BIT
            if (lockedFootwear != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_FOOTWEAR_BIT
            if (lockedLayer != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_LAYER_BIT
        }

        val generated = evaluateGrid(
            tops = tops,
            bottoms = bottoms,
            footwears = footwears,
            layerChoices = layerChoices,
            context = request.context,
            topK = request.topK,
            diverse = request.diverse,
            skipCooldownMask = skipCooldownMask,
            startNs = startNs,
        )

        return LockItemResult(
            outfits = generated.outfits,
            stats = generated.stats,
            lockedGarmentIds = request.lockedGarments.mapTo(LinkedHashSet()) { it.id },
        )
    }

    /**
     * Instant `< 5 ms` single-slot replacement candidates for "Swap One Piece".
     * Locks every other slot in [outfit] (preserving layer presence/absence unless swapping [GarmentSlot.LAYER])
     * and excludes the rejected garment in [slotToSwap].
     */
    fun swapSlotCandidates(
        outfit: OutfitCandidate,
        slotToSwap: GarmentSlot,
        closet: Iterable<Garment>,
        context: ScoringContext,
        topK: Int = 10,
        excludeGarmentIds: Set<String> = emptySet(),
    ): List<OutfitCandidate> {
        val startNs = System.nanoTime()
        val rejectedId = when (slotToSwap) {
            GarmentSlot.TOP -> outfit.top.id
            GarmentSlot.BOTTOM -> outfit.bottom.id
            GarmentSlot.FOOTWEAR -> outfit.footwear.id
            GarmentSlot.LAYER -> outfit.layer?.id
        }

        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()

        if (slotToSwap != GarmentSlot.TOP) tops.add(outfit.top)
        if (slotToSwap != GarmentSlot.BOTTOM) bottoms.add(outfit.bottom)
        if (slotToSwap != GarmentSlot.FOOTWEAR) footwears.add(outfit.footwear)

        for (g in closet) {
            if (g.id == rejectedId || g.id in excludeGarmentIds) continue
            if (g.slot == slotToSwap) {
                when (g.slot) {
                    GarmentSlot.TOP -> tops.add(g)
                    GarmentSlot.BOTTOM -> bottoms.add(g)
                    GarmentSlot.FOOTWEAR -> footwears.add(g)
                    GarmentSlot.LAYER -> layers.add(g)
                }
            }
        }

        val layerChoices: Array<Garment?> = if (slotToSwap == GarmentSlot.LAYER) {
            if (outfit.layer != null) {
                Array(layers.size + 1) { idx -> if (idx == 0) null else layers[idx - 1] }
            } else {
                Array(layers.size) { idx -> layers[idx] }
            }
        } else {
            arrayOf(outfit.layer)
        }

        val result = evaluateGrid(
            tops = tops,
            bottoms = bottoms,
            footwears = footwears,
            layerChoices = layerChoices,
            context = context,
            topK = topK,
            diverse = false,
            skipCooldownMask = 0,
            startNs = startNs,
        )
        return result.outfits
    }

    private fun evaluateGrid(
        tops: List<Garment>,
        bottoms: List<Garment>,
        footwears: List<Garment>,
        layerChoices: Array<Garment?>,
        context: ScoringContext,
        topK: Int,
        diverse: Boolean,
        skipCooldownMask: Int,
        startNs: Long,
    ): GenerationResult {
        val vetoCounts = IntArray(VetoReason.entries.size)
        if (tops.isEmpty() || bottoms.isEmpty() || footwears.isEmpty() || layerChoices.isEmpty()) {
            val elapsed = System.nanoTime() - startNs
            return GenerationResult(
                outfits = emptyList(),
                stats = GenerationStats(
                    totalCandidates = 0,
                    passed = 0,
                    vetoCounts = emptyMap(),
                    elapsedNanos = elapsed,
                ),
            )
        }

        val faceModifiers = buildFaceModifierArray(context)
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)

        val topDense = IntArray(tops.size) { edgeIndex.denseIdOf(tops[it].id) }
        val bottomDense = IntArray(bottoms.size) { edgeIndex.denseIdOf(bottoms[it].id) }
        val footwearDense = IntArray(footwears.size) { edgeIndex.denseIdOf(footwears[it].id) }
        val layerDense = IntArray(layerChoices.size) { idx ->
            val l = layerChoices[idx]
            if (l != null) edgeIndex.denseIdOf(l.id) else -1
        }

        val totalCandidates = tops.size * bottoms.size * footwears.size * layerChoices.size
        val passed = ArrayList<OutfitCandidate>(minOf(totalCandidates, 1024))

        for (ti in tops.indices) {
            val top = tops[ti]
            val td = topDense[ti]
            for (bi in bottoms.indices) {
                val bottom = bottoms[bi]
                val bd = bottomDense[bi]
                for (fi in footwears.indices) {
                    val footwear = footwears[fi]
                    val fd = footwearDense[fi]
                    for (li in layerChoices.indices) {
                        val layer = layerChoices[li]
                        val ld = layerDense[li]

                        val veto = Stage1VetoChecker.check(
                            top = top,
                            bottom = bottom,
                            footwear = footwear,
                            layer = layer,
                            context = context,
                            edgeIndex = edgeIndex,
                            topDenseId = td,
                            bottomDenseId = bd,
                            footwearDenseId = fd,
                            layerDenseId = ld,
                            skipCooldownMask = skipCooldownMask,
                        )
                        if (veto != null) {
                            vetoCounts[veto.ordinal]++
                        } else {
                            passed.add(
                                scoreInternal(
                                    top = top,
                                    bottom = bottom,
                                    footwear = footwear,
                                    layer = layer,
                                    context = context,
                                    faceModifiers = faceModifiers,
                                    edgeIndex = edgeIndex,
                                    topDenseId = td,
                                    bottomDenseId = bd,
                                    footwearDenseId = fd,
                                    layerDenseId = ld,
                                    neuralScore = null,
                                ),
                            )
                        }
                    }
                }
            }
        }

        passed.sortWith { a, b -> b.score.compareTo(a.score) }

        val finalList = when {
            topK <= 0 -> emptyList()
            diverse -> DiversityReranker.selectDiverseTopK(passed, topK = topK)
            passed.size <= topK -> passed
            else -> passed.subList(0, topK).toList()
        }

        val vetoMap = EnumMap<VetoReason, Int>(VetoReason::class.java)
        val reasons = VetoReason.entries
        for (i in reasons.indices) {
            val count = vetoCounts[i]
            if (count > 0) {
                vetoMap[reasons[i]] = count
            }
        }

        val elapsed = System.nanoTime() - startNs
        return GenerationResult(
            outfits = finalList,
            stats = GenerationStats(
                totalCandidates = totalCandidates,
                passed = passed.size,
                vetoCounts = vetoMap,
                elapsedNanos = elapsed,
            ),
        )
    }

    private fun scoreInternal(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        context: ScoringContext,
        faceModifiers: DoubleArray,
        edgeIndex: PairEdgeIndex,
        topDenseId: Int,
        bottomDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        neuralScore: Double?,
    ): OutfitCandidate {
        val cScore = Stage2RuleScorer.scoreColor(top, bottom, footwear, layer)
        val sScore = Stage2RuleScorer.scoreSilhouette(top, bottom, footwear, layer, context.lane)
        val fScore = Stage2RuleScorer.scoreFootwear(top, bottom, footwear, layer, context.accessoryAccent)

        val faceItem = layer ?: top
        val delta = faceModifiers[faceItem.primaryColor.ordinal].coerceIn(-1.0, 1.0)
        val faceScore = (delta + 1.0) * 50.0

        val rawRuleTotal = Stage2RuleScorer.computeTotalRulesScore(
            colorScore = cScore,
            silhouetteScore = sScore,
            footwearScore = fScore,
            faceScore = faceScore,
            layer = layer,
            tempC = context.weather.tempC,
        )

        val topBottomSlot = edgeIndex.findEdgeSlot(topDenseId, bottomDenseId)
        val topBottomWears = edgeIndex.wearCountAt(topBottomSlot)
        val isUntried = rawRuleTotal >= TasteGraphEngine.UNTRIED_RULE_FLOOR && topBottomWears == 0

        val personalScore = TasteGraphEngine.computePersonalScore(
            edgeIndex = edgeIndex,
            topDenseId = topDenseId,
            bottomDenseId = bottomDenseId,
            footwearDenseId = footwearDenseId,
            layerDenseId = layerDenseId,
            hasLayer = layer != null,
        )
        val noveltyScore = TasteGraphEngine.computeNoveltyBonus(
            ruleScore = rawRuleTotal,
            topBottomWearCount = topBottomWears,
            totalLoggedWears = context.totalLoggedWears,
            alpha = ucb1Alpha,
            beta = ucb1Beta,
        )

        val blended = TasteGraphEngine.blendScores(
            ruleScore = rawRuleTotal,
            personalScore = personalScore,
            noveltyScore = noveltyScore,
            neuralScore = neuralScore,
            totalLoggedWears = context.totalLoggedWears,
            mode = context.mode,
        )

        return OutfitCandidate(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            score = roundDecimals(blended, 100.0),
            ruleScore = roundDecimals(rawRuleTotal, 100.0),
            colorScore = roundDecimals(cScore, 10.0),
            silhouetteScore = roundDecimals(sScore, 10.0),
            footwearScore = roundDecimals(fScore, 10.0),
            faceScore = roundDecimals(faceScore, 10.0),
            personalScore = roundDecimals(personalScore, 100.0),
            noveltyBonus = roundDecimals(noveltyScore, 100.0),
            neuralScore = neuralScore?.let { roundDecimals(it, 100.0) },
            untriedMatch = UntriedMatchMetadata(
                isUntried = isUntried,
                pairWearCount = topBottomWears,
                noveltyBonus = roundDecimals(noveltyScore, 100.0),
                reason = if (isUntried) "Untried high-rule match" else null,
            ),
            weakestPieceDiagnosis = null,
        )
    }

    private fun buildFaceModifierArray(context: ScoringContext): DoubleArray {
        val arr = DoubleArray(ColorBucket.entries.size)
        if (context.faceModifiers.isNotEmpty()) {
            for ((bucket, value) in context.faceModifiers) {
                arr[bucket.ordinal] = value.coerceIn(-1.0, 1.0)
            }
        }
        return arr
    }

    private fun roundDecimals(value: Double, scale: Double): Double =
        round(value * scale) / scale

    companion object {
        /** Default shared instance for convenient pure-Kotlin invocation without DI wiring. */
        val Default: OutfitScoringEngine = OutfitScoringEngine()

        fun checkVeto(
            top: Garment,
            bottom: Garment,
            footwear: Garment,
            layer: Garment? = null,
            context: ScoringContext,
        ): VetoReason? = Default.checkVeto(top, bottom, footwear, layer, context)

        fun checkVeto(items: List<Garment>, context: ScoringContext): VetoReason? =
            Default.checkVeto(items, context)

        fun scoreOutfit(
            top: Garment,
            bottom: Garment,
            footwear: Garment,
            layer: Garment? = null,
            context: ScoringContext,
            neuralScore: Double? = null,
        ): OutfitCandidate = Default.scoreOutfit(top, bottom, footwear, layer, context, neuralScore)

        fun scoreOutfit(
            items: List<Garment>,
            context: ScoringContext,
            neuralScore: Double? = null,
        ): OutfitCandidate = Default.scoreOutfit(items, context, neuralScore)

        fun generateOutfits(
            garments: Iterable<Garment>,
            context: ScoringContext,
            topK: Int = 15,
            diverse: Boolean = true,
        ): GenerationResult = Default.generateOutfits(garments, context, topK, diverse)

        fun solveLockedItem(
            closet: Iterable<Garment>,
            request: LockItemRequest,
        ): LockItemResult = Default.solveLockedItem(closet, request)

        fun swapSlotCandidates(
            outfit: OutfitCandidate,
            slotToSwap: GarmentSlot,
            closet: Iterable<Garment>,
            context: ScoringContext,
            topK: Int = 10,
            excludeGarmentIds: Set<String> = emptySet(),
        ): List<OutfitCandidate> =
            Default.swapSlotCandidates(outfit, slotToSwap, closet, context, topK, excludeGarmentIds)
    }
}
