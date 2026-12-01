package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GenerationResult
import com.fitfolio.core.model.GenerationStats
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.LockItemResult
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeakestPieceDiagnosis
import java.util.EnumMap
import java.util.IdentityHashMap
import kotlin.math.round

/**
 * Pure-Kotlin combinatorial wardrobe scoring engine covering Stage 1 hard vetoes,
 * Stage 2 `S_rules`, optional Stage 3 neural compatibility & MID weakest-piece diagnosis
 * (hard-capped at <= 30% ensemble weight), Stage 4 pairwise taste graph + UCB1 Untried Match radar,
 * greedy MMR diversity reranking, Lock-One-Item solving, and Swap-One-Piece re-scoring.
 *
 * Designed for `< 30 ms` evaluation across 15,000+ outfit combinations on JVM/Android.
 */
class OutfitScoringEngine(
    private val ucb1Alpha: Double = TasteGraphEngine.DEFAULT_UCB1_ALPHA,
    private val ucb1Beta: Double = TasteGraphEngine.DEFAULT_UCB1_BETA,
    private val neuralScorer: NeuralCompatibilityScorer? = null,
    private val neuralBatchLimit: Int = DEFAULT_NEURAL_BATCH_LIMIT,
    private val banditUncertaintyBatchLimit: Int = BANDIT_UNCERTAINTY_BATCH_LIMIT,
) {
    init {
        require(neuralBatchLimit >= 0) {
            "neuralBatchLimit must be >= 0, got $neuralBatchLimit"
        }
        require(banditUncertaintyBatchLimit >= 0) {
            "banditUncertaintyBatchLimit must be >= 0, got $banditUncertaintyBatchLimit"
        }
    }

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
     * Evaluates Stage 2 `S_rules`, optional Stage 3 neural compatibility & MID diagnosis,
     * and Stage 4 personal/UCB1 scores for a single outfit tuple.
     */
    fun scoreOutfit(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
    ): OutfitCandidate {
        val faceArray = buildFaceModifierArray(context)
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)

        val resolvedPrediction: NeuralOutfitPrediction? = when {
            neuralPrediction != null && neuralPrediction.modelLoaded -> neuralPrediction
            neuralPrediction != null -> null
            neuralScore != null -> null
            context.mode == ScoringMode.HYBRID_TASTE &&
                neuralScorer != null &&
                neuralScorer.isModelLoaded ->
                neuralScorer.scoreOutfit(
                    outfit = NeuralOutfitTuple(top = top, bottom = bottom, footwear = footwear, layer = layer),
                    embeddingsByGarmentId = context.embeddingsByGarmentId,
                )?.takeIf { it.modelLoaded }
            else -> null
        }

        val effectiveNeuralScore = when {
            neuralScore != null -> neuralScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
            resolvedPrediction != null -> resolvedPrediction.neuralScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
            else -> null
        }

        val candidate = scoreInternal(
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
            neuralScore = effectiveNeuralScore,
        )

        if (resolvedPrediction == null || context.mode != ScoringMode.HYBRID_TASTE) {
            return candidate
        }

        val closetList = closetForDiagnosis?.let { it as? List<Garment> ?: it.toList() }.orEmpty()
        val diagnosis = buildWeakestPieceDiagnosis(
            candidate = candidate,
            slotMismatchProbs = resolvedPrediction.slotMismatchProbs,
            fullCloset = closetList,
            context = context,
            excludeGarmentIds = emptySet(),
            skipCooldownMask = 0,
            neuralScorer = neuralScorer,
        )
        return if (diagnosis != null) candidate.copy(weakestPieceDiagnosis = diagnosis) else candidate
    }

    /**
     * Convenience overload accepting `[top, bottom, footwear]` or `[top, bottom, footwear, layer]`.
     */
    fun scoreOutfit(
        items: List<Garment>,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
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
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )
    }

    /**
     * Exhaustively evaluates every `(Top, Bottom, Footwear, Optional Layer)` tuple from [garments],
     * applies Stage 1 vetoes + Stage 2/4 scoring + optional Stage 3 neural scoring & MID diagnosis
     * + optional greedy MMR diversity reranking.
     */
    fun generateOutfits(
        garments: Iterable<Garment>,
        context: ScoringContext,
        topK: Int = 15,
        diverse: Boolean = true,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
    ): GenerationResult {
        val startNs = System.nanoTime()
        val closetList = garments as? List<Garment> ?: garments.toList()
        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()

        for (g in closetList) {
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
            fullCloset = closetList,
            excludeGarmentIds = emptySet(),
            neuralScorer = neuralScorer,
            enableWeakestPieceDiagnosis = true,
        )
    }

    /**
     * Solves completions when 1..4 garments (at most one per slot) are locked.
     */
    fun solveLockedItem(
        closet: Iterable<Garment>,
        request: LockItemRequest,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
    ): LockItemResult {
        val startNs = System.nanoTime()
        val closetList = closet as? List<Garment> ?: closet.toList()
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
        for (g in closetList) {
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
        if (request.ignoreAllCooldowns) {
            skipCooldownMask = Stage1VetoChecker.SLOT_TOP_BIT or
                Stage1VetoChecker.SLOT_BOTTOM_BIT or
                Stage1VetoChecker.SLOT_FOOTWEAR_BIT or
                Stage1VetoChecker.SLOT_LAYER_BIT
        } else if (request.ignoreLockedItemCooldown) {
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
            fullCloset = closetList,
            excludeGarmentIds = excluded,
            neuralScorer = neuralScorer,
            enableWeakestPieceDiagnosis = true,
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
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
    ): List<OutfitCandidate> = swapSlotCandidatesInternal(
        outfit = outfit,
        slotToSwap = slotToSwap,
        closet = closet,
        context = context,
        topK = topK,
        excludeGarmentIds = excludeGarmentIds,
        skipCooldownMask = 0,
        neuralScorer = neuralScorer,
        enableWeakestPieceDiagnosis = false,
    )

    private fun swapSlotCandidatesInternal(
        outfit: OutfitCandidate,
        slotToSwap: GarmentSlot,
        closet: Iterable<Garment>,
        context: ScoringContext,
        topK: Int,
        excludeGarmentIds: Set<String>,
        skipCooldownMask: Int,
        neuralScorer: NeuralCompatibilityScorer?,
        enableWeakestPieceDiagnosis: Boolean,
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
            skipCooldownMask = skipCooldownMask,
            startNs = startNs,
            fullCloset = emptyList(),
            excludeGarmentIds = excludeGarmentIds,
            neuralScorer = neuralScorer,
            enableWeakestPieceDiagnosis = enableWeakestPieceDiagnosis,
        )
        return result.outfits
    }

    private class RawScoreAccumulator(
        initialCapacity: Int,
        private val trackBanditSlots: Boolean,
    ) {
        var rules = DoubleArray(initialCapacity)
        var personals = DoubleArray(initialCapacity)
        var novelties = DoubleArray(initialCapacity)
        var pairPersonals = if (trackBanditSlots) DoubleArray(initialCapacity) else EMPTY_DOUBLES
        var topIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var bottomIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var footwearIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var layerIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var size = 0

        fun add(
            rule: Double,
            personal: Double,
            novelty: Double,
            pairPersonal: Double = personal,
            topIdx: Int = -1,
            bottomIdx: Int = -1,
            footwearIdx: Int = -1,
            layerIdx: Int = -1,
        ) {
            if (size == rules.size) {
                val nextCap = maxOf(16, rules.size * 2)
                rules = rules.copyOf(nextCap)
                personals = personals.copyOf(nextCap)
                novelties = novelties.copyOf(nextCap)
                if (trackBanditSlots) {
                    pairPersonals = pairPersonals.copyOf(nextCap)
                    topIndices = topIndices.copyOf(nextCap)
                    bottomIndices = bottomIndices.copyOf(nextCap)
                    footwearIndices = footwearIndices.copyOf(nextCap)
                    layerIndices = layerIndices.copyOf(nextCap)
                }
            }
            rules[size] = rule
            personals[size] = personal
            novelties[size] = novelty
            if (trackBanditSlots) {
                pairPersonals[size] = pairPersonal
                topIndices[size] = topIdx
                bottomIndices[size] = bottomIdx
                footwearIndices[size] = footwearIdx
                layerIndices[size] = layerIdx
            }
            size++
        }

        private companion object {
            val EMPTY_DOUBLES = DoubleArray(0)
            val EMPTY_INTS = IntArray(0)
        }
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
        fullCloset: List<Garment>,
        excludeGarmentIds: Set<String>,
        neuralScorer: NeuralCompatibilityScorer?,
        enableWeakestPieceDiagnosis: Boolean,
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

        val activeNeuralScorer = if (
            context.mode == ScoringMode.HYBRID_TASTE &&
            neuralScorer != null &&
            neuralScorer.isModelLoaded &&
            neuralBatchLimit > 0
        ) {
            neuralScorer
        } else {
            null
        }

        val activeBanditState = if (context.mode == ScoringMode.HYBRID_TASTE) {
            context.banditState?.takeIf { it.updateCount > 0 }
        } else {
            null
        }
        val banditEvaluator = if (activeBanditState != null) {
            BanditFeatureEvaluator(
                state = activeBanditState,
                tops = tops,
                bottoms = bottoms,
                footwears = footwears,
                layerChoices = layerChoices,
                context = context,
            )
        } else {
            null
        }
        val banditScratch = if (activeBanditState != null) {
            FloatArray(PersonalTasteBandit.FEATURE_DIM)
        } else {
            null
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
        val passedCap = minOf(totalCandidates, 1024)
        val passed = ArrayList<OutfitCandidate>(passedCap)
        val rawAcc = if (activeNeuralScorer != null || activeBanditState != null) {
            RawScoreAccumulator(maxOf(1, passedCap), trackBanditSlots = activeBanditState != null)
        } else {
            null
        }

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
                                    rawAccumulator = rawAcc,
                                    banditEvaluator = banditEvaluator,
                                    topIdx = ti,
                                    bottomIdx = bi,
                                    footwearIdx = fi,
                                    layerIdx = li,
                                    banditScratch = banditScratch,
                                ),
                            )
                        }
                    }
                }
            }
        }

        var diagnosisPreds: IdentityHashMap<OutfitCandidate, NeuralOutfitPrediction>? = null
        if ((activeNeuralScorer != null || activeBanditState != null) && rawAcc != null && passed.isNotEmpty()) {
            // Sort indices descending by preliminary score while keeping raw component alignment.
            val indices = sortIndicesByScoreDescending(passed)

            val sortedPassed = ArrayList<OutfitCandidate>(passed.size)
            val sortedRules = DoubleArray(passed.size)
            val sortedPersonals = DoubleArray(passed.size)
            val sortedNovelties = DoubleArray(passed.size)
            for (pos in indices.indices) {
                val orig = indices[pos]
                sortedPassed.add(passed[orig])
                sortedRules[pos] = rawAcc.rules[orig]
                sortedPersonals[pos] = rawAcc.personals[orig]
                sortedNovelties[pos] = rawAcc.novelties[orig]
            }

            if (activeBanditState != null && banditEvaluator != null && banditScratch != null) {
                val uncertaintyBatch = minOf(sortedPassed.size, banditUncertaintyBatchLimit)
                val effectiveWears = context.totalLoggedWears + context.preferenceFeedbackCount
                for (pos in 0 until uncertaintyBatch) {
                    val rawRule = sortedRules[pos]
                    if (rawRule < PersonalTasteBandit.UNCERTAINTY_RULE_FLOOR) continue
                    val orig = indices[pos]
                    val cand = sortedPassed[pos]
                    banditEvaluator.extractFeaturesInto(
                        out = banditScratch,
                        topIdx = rawAcc.topIndices[orig],
                        bottomIdx = rawAcc.bottomIndices[orig],
                        footwearIdx = rawAcc.footwearIndices[orig],
                        layerIdx = rawAcc.layerIndices[orig],
                        top = cand.top,
                        bottom = cand.bottom,
                        footwear = cand.footwear,
                        layer = cand.layer,
                    )
                    val mu = PersonalTasteBandit.dotWeights(activeBanditState.weights, banditScratch)
                    val sigma = PersonalTasteBandit.computeUncertaintyBonus(
                        state = activeBanditState,
                        features = banditScratch,
                        ruleScore = rawRule,
                    )
                    val banditScoreWithUcb = PersonalTasteBandit.scoreFromLatent(mu + sigma)
                    val updatedPersonal = TasteGraphEngine.blendPersonalScore(
                        pairScore = rawAcc.pairPersonals[orig],
                        banditScore = banditScoreWithUcb,
                        banditUpdateCount = activeBanditState.updateCount,
                    )
                    sortedPersonals[pos] = updatedPersonal
                    val updatedScore = TasteGraphEngine.blendScores(
                        ruleScore = rawRule,
                        personalScore = updatedPersonal,
                        noveltyScore = sortedNovelties[pos],
                        neuralScore = null,
                        totalLoggedWears = effectiveWears,
                        mode = context.mode,
                    )
                    sortedPassed[pos] = cand.copy(
                        score = roundDecimals(updatedScore, 100.0),
                        personalScore = roundDecimals(updatedPersonal, 100.0),
                    )
                }
            }

            if (activeNeuralScorer != null) {
                val batchCount = minOf(sortedPassed.size, neuralBatchLimit)
                val tuples = List(batchCount) { idx ->
                    val c = sortedPassed[idx]
                    NeuralOutfitTuple(top = c.top, bottom = c.bottom, footwear = c.footwear, layer = c.layer)
                }
                val predictions = activeNeuralScorer.scoreOutfits(tuples, context.embeddingsByGarmentId)
                val predCount = minOf(batchCount, predictions.size)
                for (idx in 0 until predCount) {
                    val pred = predictions[idx] ?: continue
                    if (!pred.modelLoaded) continue
                    val clampedNeural = pred.neuralScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: continue
                    val blended = TasteGraphEngine.blendScores(
                        ruleScore = sortedRules[idx],
                        personalScore = sortedPersonals[idx],
                        noveltyScore = sortedNovelties[idx],
                        neuralScore = clampedNeural,
                        totalLoggedWears = context.totalLoggedWears + context.preferenceFeedbackCount,
                        mode = context.mode,
                    )
                    val updated = sortedPassed[idx].copy(
                        score = roundDecimals(blended, 100.0),
                        neuralScore = roundDecimals(clampedNeural, 100.0),
                    )
                    sortedPassed[idx] = updated
                    if (enableWeakestPieceDiagnosis && hasMismatchAboveThreshold(updated, pred.slotMismatchProbs)) {
                        val map = diagnosisPreds ?: IdentityHashMap<OutfitCandidate, NeuralOutfitPrediction>()
                            .also { diagnosisPreds = it }
                        map[updated] = pred
                    }
                }
            }

            passed.clear()
            passed.addAll(sortedPassed)
        }

        passed.sortWith { a, b -> b.score.compareTo(a.score) }

        val selectedList = when {
            topK <= 0 -> emptyList()
            diverse -> DiversityReranker.selectDiverseTopK(passed, topK = topK)
            passed.size <= topK -> passed
            else -> passed.subList(0, topK).toList()
        }

        val preds = diagnosisPreds
        val finalList = if (enableWeakestPieceDiagnosis && preds != null && selectedList.isNotEmpty()) {
            selectedList.map { candidate ->
                val pred = preds[candidate]
                if (pred == null) {
                    candidate
                } else {
                    val diagnosis = buildWeakestPieceDiagnosis(
                        candidate = candidate,
                        slotMismatchProbs = pred.slotMismatchProbs,
                        fullCloset = fullCloset,
                        context = context,
                        excludeGarmentIds = excludeGarmentIds,
                        skipCooldownMask = skipCooldownMask,
                        neuralScorer = activeNeuralScorer,
                    )
                    if (diagnosis != null) candidate.copy(weakestPieceDiagnosis = diagnosis) else candidate
                }
            }
        } else {
            selectedList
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
        rawAccumulator: RawScoreAccumulator? = null,
        banditEvaluator: BanditFeatureEvaluator? = null,
        topIdx: Int = -1,
        bottomIdx: Int = -1,
        footwearIdx: Int = -1,
        layerIdx: Int = -1,
        banditScratch: FloatArray? = null,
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

        val pairScore = TasteGraphEngine.computePersonalScore(
            edgeIndex = edgeIndex,
            topDenseId = topDenseId,
            bottomDenseId = bottomDenseId,
            footwearDenseId = footwearDenseId,
            layerDenseId = layerDenseId,
            hasLayer = layer != null,
        )

        val singleBanditState = if (
            rawAccumulator == null &&
            context.mode == ScoringMode.HYBRID_TASTE
        ) {
            context.banditState?.takeIf { it.updateCount > 0 }
        } else {
            null
        }
        val personalScore = when {
            banditEvaluator != null && banditScratch != null -> {
                banditEvaluator.extractFeaturesInto(
                    out = banditScratch,
                    topIdx = topIdx,
                    bottomIdx = bottomIdx,
                    footwearIdx = footwearIdx,
                    layerIdx = layerIdx,
                    top = top,
                    bottom = bottom,
                    footwear = footwear,
                    layer = layer,
                )
                val mu = PersonalTasteBandit.dotWeights(banditEvaluator.state.weights, banditScratch)
                val banditExpected = PersonalTasteBandit.scoreFromLatent(mu)
                TasteGraphEngine.blendPersonalScore(
                    pairScore = pairScore,
                    banditScore = banditExpected,
                    banditUpdateCount = banditEvaluator.state.updateCount,
                )
            }
            singleBanditState != null -> {
                val features = PersonalTasteBandit.extractFeatures(
                    top = top,
                    bottom = bottom,
                    footwear = footwear,
                    layer = layer,
                    context = context,
                )
                val banditScore = PersonalTasteBandit.scoreBandit(
                    state = singleBanditState,
                    features = features,
                    ruleScore = rawRuleTotal,
                    includeUncertainty = true,
                )
                TasteGraphEngine.blendPersonalScore(
                    pairScore = pairScore,
                    banditScore = banditScore,
                    banditUpdateCount = singleBanditState.updateCount,
                )
            }
            else -> pairScore
        }

        val noveltyScore = TasteGraphEngine.computeNoveltyBonus(
            ruleScore = rawRuleTotal,
            topBottomWearCount = topBottomWears,
            totalLoggedWears = context.totalLoggedWears,
            alpha = ucb1Alpha,
            beta = ucb1Beta,
        )

        rawAccumulator?.add(
            rule = rawRuleTotal,
            personal = personalScore,
            novelty = noveltyScore,
            pairPersonal = pairScore,
            topIdx = topIdx,
            bottomIdx = bottomIdx,
            footwearIdx = footwearIdx,
            layerIdx = layerIdx,
        )

        val clampedNeural = neuralScore?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
        val blended = TasteGraphEngine.blendScores(
            ruleScore = rawRuleTotal,
            personalScore = personalScore,
            noveltyScore = noveltyScore,
            neuralScore = clampedNeural,
            totalLoggedWears = context.totalLoggedWears + context.preferenceFeedbackCount,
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
            neuralScore = clampedNeural?.let { roundDecimals(it, 100.0) },
            untriedMatch = UntriedMatchMetadata(
                isUntried = isUntried,
                pairWearCount = topBottomWears,
                noveltyBonus = roundDecimals(noveltyScore, 100.0),
                reason = if (isUntried) "Untried high-rule match" else null,
            ),
            weakestPieceDiagnosis = null,
        )
    }

    private fun hasMismatchAboveThreshold(
        candidate: OutfitCandidate,
        slotMismatchProbs: Map<GarmentSlot, Double>,
    ): Boolean = findWeakestSlot(candidate, slotMismatchProbs) != null

    private fun findWeakestSlot(
        candidate: OutfitCandidate,
        slotMismatchProbs: Map<GarmentSlot, Double>,
    ): Pair<GarmentSlot, Double>? {
        if (slotMismatchProbs.isEmpty()) return null
        var bestSlot: GarmentSlot? = null
        var bestProb = MISMATCH_PROBABILITY_THRESHOLD
        val presentSlots = if (candidate.layer != null) {
            listOf(GarmentSlot.FOOTWEAR, GarmentSlot.LAYER, GarmentSlot.TOP, GarmentSlot.BOTTOM)
        } else {
            listOf(GarmentSlot.FOOTWEAR, GarmentSlot.TOP, GarmentSlot.BOTTOM)
        }
        for (slot in presentSlots) {
            val prob = slotMismatchProbs[slot] ?: continue
            if (!prob.isFinite()) continue
            if (prob > bestProb) {
                bestProb = prob
                bestSlot = slot
            }
        }
        return if (bestSlot != null) bestSlot to bestProb else null
    }

    private fun buildWeakestPieceDiagnosis(
        candidate: OutfitCandidate,
        slotMismatchProbs: Map<GarmentSlot, Double>,
        fullCloset: List<Garment>,
        context: ScoringContext,
        excludeGarmentIds: Set<String>,
        skipCooldownMask: Int,
        neuralScorer: NeuralCompatibilityScorer?,
    ): WeakestPieceDiagnosis? {
        val (weakestSlot, prob) = findWeakestSlot(candidate, slotMismatchProbs) ?: return null
        val suggestedSwapIds = if (fullCloset.isEmpty()) {
            emptyList()
        } else {
            val swapTopK = if (weakestSlot == GarmentSlot.LAYER) 3 else 2
            swapSlotCandidatesInternal(
                outfit = candidate,
                slotToSwap = weakestSlot,
                closet = fullCloset,
                context = context,
                topK = swapTopK,
                excludeGarmentIds = excludeGarmentIds,
                skipCooldownMask = skipCooldownMask,
                neuralScorer = neuralScorer,
                enableWeakestPieceDiagnosis = false,
            ).mapNotNull { swapped ->
                when (weakestSlot) {
                    GarmentSlot.TOP -> swapped.top.id
                    GarmentSlot.BOTTOM -> swapped.bottom.id
                    GarmentSlot.FOOTWEAR -> swapped.footwear.id
                    GarmentSlot.LAYER -> swapped.layer?.id
                }
            }.distinct().take(2)
        }
        return WeakestPieceDiagnosis(
            slot = weakestSlot,
            mismatchProbability = prob.coerceIn(0.0, 1.0),
            message = diagnosisMessageForSlot(weakestSlot),
            suggestedSwapIds = suggestedSwapIds,
        )
    }

    private fun diagnosisMessageForSlot(slot: GarmentSlot): String = when (slot) {
        GarmentSlot.FOOTWEAR -> "Strong base — swap these shoes?"
        GarmentSlot.TOP -> "Strong base — swap this top?"
        GarmentSlot.BOTTOM -> "Strong base — swap these bottoms?"
        GarmentSlot.LAYER -> "Strong base — swap this layer?"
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

    private fun sortIndicesByScoreDescending(candidates: List<OutfitCandidate>): IntArray {
        val n = candidates.size
        val indices = IntArray(n) { it }
        if (n <= 1) return indices

        val run = 24
        var start = 0
        while (start < n) {
            val end = minOf(start + run, n)
            for (i in start + 1 until end) {
                val keyIdx = indices[i]
                val keyScore = candidates[keyIdx].score
                var j = i - 1
                while (j >= start && candidates[indices[j]].score < keyScore) {
                    indices[j + 1] = indices[j]
                    j--
                }
                indices[j + 1] = keyIdx
            }
            start += run
        }
        if (n <= run) return indices

        var src = indices
        var dst = IntArray(n)
        var width = run
        while (width < n) {
            var left = 0
            while (left < n) {
                val mid = minOf(left + width, n)
                val right = minOf(left + width * 2, n)
                if (mid < right) {
                    var i = left
                    var j = mid
                    var k = left
                    while (i < mid && j < right) {
                        if (candidates[src[i]].score >= candidates[src[j]].score) {
                            dst[k++] = src[i++]
                        } else {
                            dst[k++] = src[j++]
                        }
                    }
                    while (i < mid) dst[k++] = src[i++]
                    while (j < right) dst[k++] = src[j++]
                } else {
                    System.arraycopy(src, left, dst, left, right - left)
                }
                left += width * 2
            }
            val tmp = src
            src = dst
            dst = tmp
            width = width shl 1
        }
        return src
    }

    private fun roundDecimals(value: Double, scale: Double): Double =
        round(value * scale) / scale

    companion object {
        const val MISMATCH_PROBABILITY_THRESHOLD: Double = 0.65
        const val DEFAULT_NEURAL_BATCH_LIMIT: Int = 1_000
        const val BANDIT_UNCERTAINTY_BATCH_LIMIT: Int = 150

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
            neuralPrediction: NeuralOutfitPrediction? = null,
            neuralScorer: NeuralCompatibilityScorer? = null,
            closetForDiagnosis: Iterable<Garment>? = null,
        ): OutfitCandidate = Default.scoreOutfit(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )

        fun scoreOutfit(
            items: List<Garment>,
            context: ScoringContext,
            neuralScore: Double? = null,
            neuralPrediction: NeuralOutfitPrediction? = null,
            neuralScorer: NeuralCompatibilityScorer? = null,
            closetForDiagnosis: Iterable<Garment>? = null,
        ): OutfitCandidate = Default.scoreOutfit(
            items = items,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )

        fun generateOutfits(
            garments: Iterable<Garment>,
            context: ScoringContext,
            topK: Int = 15,
            diverse: Boolean = true,
            neuralScorer: NeuralCompatibilityScorer? = null,
        ): GenerationResult = Default.generateOutfits(garments, context, topK, diverse, neuralScorer)

        fun solveLockedItem(
            closet: Iterable<Garment>,
            request: LockItemRequest,
            neuralScorer: NeuralCompatibilityScorer? = null,
        ): LockItemResult = Default.solveLockedItem(closet, request, neuralScorer)

        fun swapSlotCandidates(
            outfit: OutfitCandidate,
            slotToSwap: GarmentSlot,
            closet: Iterable<Garment>,
            context: ScoringContext,
            topK: Int = 10,
            excludeGarmentIds: Set<String> = emptySet(),
            neuralScorer: NeuralCompatibilityScorer? = null,
        ): List<OutfitCandidate> = Default.swapSlotCandidates(
            outfit = outfit,
            slotToSwap = slotToSwap,
            closet = closet,
            context = context,
            topK = topK,
            excludeGarmentIds = excludeGarmentIds,
            neuralScorer = neuralScorer,
        )
    }
}
