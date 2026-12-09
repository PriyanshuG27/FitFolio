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
import kotlin.math.abs
import kotlin.math.round

/**
 * Pure-Kotlin combinatorial wardrobe scoring engine covering Stage 1 hard vetoes,
 * Stage 2 `S_rules`, optional Stage 3 neural compatibility & MID weakest-piece diagnosis
 * (hard-capped at <= 30% ensemble weight), Stage 4 pairwise taste graph + UCB1 Untried Match radar,
 * greedy MMR diversity reranking, Lock-One-Item solving, and Swap-One-Piece re-scoring.
 *
 * Supports both standard `(top, bottom, footwear, layer?, accessory?)` and
 * one-piece `(onePiece, footwear, layer?, accessory?)` tuples while filtering `isDraft == false`.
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
    ): VetoReason? = checkVeto(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        accessory = null,
        context = context,
    )

    fun checkVeto(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
    ): VetoReason? {
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)
        return Stage1VetoChecker.checkWithAccessory(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            context = context,
            edgeIndex = edgeIndex,
            topDenseId = edgeIndex.denseIdOf(top.id),
            bottomDenseId = edgeIndex.denseIdOf(bottom.id),
            footwearDenseId = edgeIndex.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1,
            accessoryDenseId = if (accessory != null) edgeIndex.denseIdOf(accessory.id) else -1,
        )
    }

    /**
     * Checks Stage 1 hard vetoes on a one-piece tuple `(onePiece, footwear, layer?, accessory?)`.
     */
    fun checkOnePieceVeto(
        onePiece: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
        context: ScoringContext,
    ): VetoReason? {
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)
        return Stage1VetoChecker.checkOnePiece(
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            context = context,
            edgeIndex = edgeIndex,
            onePieceDenseId = edgeIndex.denseIdOf(onePiece.id),
            footwearDenseId = edgeIndex.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1,
            accessory = accessory,
            accessoryDenseId = if (accessory != null) edgeIndex.denseIdOf(accessory.id) else -1,
        )
    }

    fun checkVeto(outfit: OutfitCandidate, context: ScoringContext): VetoReason? {
        val onePiece = outfit.onePiece
        return if (onePiece != null) {
            checkOnePieceVeto(onePiece, outfit.footwear, outfit.layer, outfit.accessory, context)
        } else {
            checkVeto(
                top = requireNotNull(outfit.top),
                bottom = requireNotNull(outfit.bottom),
                footwear = outfit.footwear,
                layer = outfit.layer,
                accessory = outfit.accessory,
                context = context,
            )
        }
    }

    /**
     * Convenience overload accepting `[top, bottom, footwear, layer?, accessory?]` or
     * `[onePiece, footwear, layer?, accessory?]`.
     */
    fun checkVeto(items: List<Garment>, context: ScoringContext): VetoReason? =
        when (val parsed = parseTupleItems(items)) {
            is ParsedTuple.Standard -> checkVeto(
                top = parsed.top,
                bottom = parsed.bottom,
                footwear = parsed.footwear,
                layer = parsed.layer,
                accessory = parsed.accessory,
                context = context,
            )
            is ParsedTuple.OnePiece -> checkOnePieceVeto(
                onePiece = parsed.onePiece,
                footwear = parsed.footwear,
                layer = parsed.layer,
                accessory = parsed.accessory,
                context = context,
            )
        }

    /**
     * Evaluates Stage 2 `S_rules`, optional Stage 3 neural compatibility & MID diagnosis,
     * and Stage 4 personal/UCB1 scores for a single 2-piece outfit tuple.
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
    ): OutfitCandidate = scoreOutfit(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        accessory = null,
        context = context,
        neuralScore = neuralScore,
        neuralPrediction = neuralPrediction,
        neuralScorer = neuralScorer,
        closetForDiagnosis = closetForDiagnosis,
    )

    fun scoreOutfit(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
    ): OutfitCandidate = scoreSingleInternal(
        top = top,
        bottom = bottom,
        onePiece = null,
        footwear = footwear,
        layer = layer,
        accessory = accessory,
        context = context,
        neuralScore = neuralScore,
        neuralPrediction = neuralPrediction,
        neuralScorer = neuralScorer,
        closetForDiagnosis = closetForDiagnosis,
    )

    /**
     * Evaluates Stage 2 `S_rules`, optional Stage 3 6-slot `OutfitTransformerLite` (`isOnePiece = true`,
     * optional `accessory`) / 4-slot VICTOR fallback & MID diagnosis, and Stage 4 personal/UCB1
     * scores for a one-piece outfit tuple.
     */
    fun scoreOnePieceOutfit(
        onePiece: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
    ): OutfitCandidate = scoreSingleInternal(
        top = null,
        bottom = null,
        onePiece = onePiece,
        footwear = footwear,
        layer = layer,
        accessory = accessory,
        context = context,
        neuralScore = neuralScore,
        neuralPrediction = neuralPrediction,
        neuralScorer = neuralScorer,
        closetForDiagnosis = closetForDiagnosis,
    )

    fun scoreOutfit(
        outfit: OutfitCandidate,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
    ): OutfitCandidate = scoreSingleInternal(
        top = outfit.top,
        bottom = outfit.bottom,
        onePiece = outfit.onePiece,
        footwear = outfit.footwear,
        layer = outfit.layer,
        accessory = outfit.accessory,
        context = context,
        neuralScore = neuralScore,
        neuralPrediction = neuralPrediction,
        neuralScorer = neuralScorer,
        closetForDiagnosis = closetForDiagnosis,
    )

    /**
     * Convenience overload accepting `[top, bottom, footwear, layer?, accessory?]` or
     * `[onePiece, footwear, layer?, accessory?]`.
     */
    fun scoreOutfit(
        items: List<Garment>,
        context: ScoringContext,
        neuralScore: Double? = null,
        neuralPrediction: NeuralOutfitPrediction? = null,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
        closetForDiagnosis: Iterable<Garment>? = null,
    ): OutfitCandidate = when (val parsed = parseTupleItems(items)) {
        is ParsedTuple.Standard -> scoreOutfit(
            top = parsed.top,
            bottom = parsed.bottom,
            footwear = parsed.footwear,
            layer = parsed.layer,
            accessory = parsed.accessory,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )
        is ParsedTuple.OnePiece -> scoreOnePieceOutfit(
            onePiece = parsed.onePiece,
            footwear = parsed.footwear,
            layer = parsed.layer,
            accessory = parsed.accessory,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )
    }

    private fun scoreSingleInternal(
        top: Garment?,
        bottom: Garment?,
        onePiece: Garment?,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
        neuralScore: Double?,
        neuralPrediction: NeuralOutfitPrediction?,
        neuralScorer: NeuralCompatibilityScorer?,
        closetForDiagnosis: Iterable<Garment>?,
    ): OutfitCandidate {
        val faceArray = buildFaceModifierArray(context)
        val edgeIndex = PairEdgeIndex.build(context.pairEdges)
        val isOnePiece = onePiece != null
        val tupleTop = onePiece ?: requireNotNull(top)
        val tupleBottom = onePiece ?: requireNotNull(bottom)
        val resolvedPrediction = resolveNeuralPrediction(
            tuple = NeuralOutfitTuple(
                top = tupleTop,
                bottom = tupleBottom,
                footwear = footwear,
                layer = layer,
                accessory = accessory,
                isOnePiece = isOnePiece,
            ),
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
        )
        val effectiveNeuralScore = extractClampedNeuralScore(neuralScore, resolvedPrediction)

        val candidate = scoreTupleInternal(
            top = top,
            bottom = bottom,
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            context = context,
            faceModifiers = faceArray,
            edgeIndex = edgeIndex,
            topDenseId = if (top != null) edgeIndex.denseIdOf(top.id) else -1,
            bottomDenseId = if (bottom != null) edgeIndex.denseIdOf(bottom.id) else -1,
            onePieceDenseId = if (onePiece != null) edgeIndex.denseIdOf(onePiece.id) else -1,
            footwearDenseId = edgeIndex.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1,
            accessoryDenseId = if (accessory != null) edgeIndex.denseIdOf(accessory.id) else -1,
            neuralScore = effectiveNeuralScore,
        )

        return attachDiagnosisIfNeeded(
            candidate = candidate,
            resolvedPrediction = resolvedPrediction,
            context = context,
            closetForDiagnosis = closetForDiagnosis,
            neuralScorer = neuralScorer,
        )
    }

    /**
     * Exhaustively evaluates every `(Top, Bottom, Footwear, Optional Layer)` and
     * `(OnePiece, Footwear, Optional Layer)` tuple from confirmed (`!isDraft`) [garments],
     * attaches the best compatible `ACCESSORY` when available, applies Stage 1 vetoes +
     * Stage 2/4 scoring + optional Stage 3 neural scoring & MID diagnosis + optional greedy MMR reranking.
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
        val cleanCloset = ArrayList<Garment>(closetList.size)
        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val onePieces = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()
        val accessories = ArrayList<Garment>()

        for (g in closetList) {
            if (g.isDraft) continue
            cleanCloset.add(g)
            when (g.slot) {
                GarmentSlot.TOP -> tops.add(g)
                GarmentSlot.BOTTOM -> bottoms.add(g)
                GarmentSlot.ONE_PIECE -> onePieces.add(g)
                GarmentSlot.FOOTWEAR -> footwears.add(g)
                GarmentSlot.LAYER -> layers.add(g)
                GarmentSlot.ACCESSORY -> accessories.add(g)
            }
        }

        val layerChoices = arrayOfNulls<Garment>(layers.size + 1)
        for (i in layers.indices) {
            layerChoices[i + 1] = layers[i]
        }

        return evaluateGrid(
            tops = tops,
            bottoms = bottoms,
            onePieces = onePieces,
            footwears = footwears,
            layerChoices = layerChoices,
            accessories = accessories,
            lockedAccessory = null,
            requiredAccessoryChoices = null,
            context = context,
            topK = topK,
            diverse = diverse,
            skipCooldownMask = 0,
            startNs = startNs,
            fullCloset = cleanCloset,
            excludeGarmentIds = emptySet(),
            neuralScorer = neuralScorer,
            enableWeakestPieceDiagnosis = true,
        )
    }

    /**
     * Solves completions when 1..N garments (at most one per slot) are locked.
     */
    fun solveLockedItem(
        closet: Iterable<Garment>,
        request: LockItemRequest,
        neuralScorer: NeuralCompatibilityScorer? = this.neuralScorer,
    ): LockItemResult {
        val startNs = System.nanoTime()
        val lockedIds = request.lockedGarments.mapTo(LinkedHashSet()) { it.id }
        if (request.lockedGarments.any { it.isDraft }) {
            return LockItemResult(
                outfits = emptyList(),
                stats = emptyStats(System.nanoTime() - startNs),
                lockedGarmentIds = lockedIds,
            )
        }

        var lockedTop: Garment? = null
        var lockedBottom: Garment? = null
        var lockedOnePiece: Garment? = null
        var lockedFootwear: Garment? = null
        var lockedLayer: Garment? = null
        var lockedAccessory: Garment? = null

        for (locked in request.lockedGarments) {
            when (locked.slot) {
                GarmentSlot.TOP -> lockedTop = locked
                GarmentSlot.BOTTOM -> lockedBottom = locked
                GarmentSlot.ONE_PIECE -> lockedOnePiece = locked
                GarmentSlot.FOOTWEAR -> lockedFootwear = locked
                GarmentSlot.LAYER -> lockedLayer = locked
                GarmentSlot.ACCESSORY -> lockedAccessory = locked
            }
        }

        if (lockedOnePiece != null && (lockedTop != null || lockedBottom != null)) {
            return LockItemResult(
                outfits = emptyList(),
                stats = emptyStats(System.nanoTime() - startNs),
                lockedGarmentIds = lockedIds,
            )
        }

        val allowTwoPiece = lockedOnePiece == null
        val allowOnePiece = lockedTop == null && lockedBottom == null

        val closetList = closet as? List<Garment> ?: closet.toList()
        val cleanCloset = ArrayList<Garment>(closetList.size)
        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val onePieces = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()
        val accessories = ArrayList<Garment>()

        if (lockedTop != null) tops.add(lockedTop)
        if (lockedBottom != null) bottoms.add(lockedBottom)
        if (lockedOnePiece != null) onePieces.add(lockedOnePiece)
        if (lockedFootwear != null) footwears.add(lockedFootwear)

        val excluded = request.excludeGarmentIds
        for (g in closetList) {
            if (g.isDraft) continue
            cleanCloset.add(g)
            if (g.id in excluded) continue
            when (g.slot) {
                GarmentSlot.TOP -> if (allowTwoPiece && lockedTop == null) tops.add(g)
                GarmentSlot.BOTTOM -> if (allowTwoPiece && lockedBottom == null) bottoms.add(g)
                GarmentSlot.ONE_PIECE -> if (allowOnePiece && lockedOnePiece == null) onePieces.add(g)
                GarmentSlot.FOOTWEAR -> if (lockedFootwear == null) footwears.add(g)
                GarmentSlot.LAYER -> if (lockedLayer == null) layers.add(g)
                GarmentSlot.ACCESSORY -> if (lockedAccessory == null) accessories.add(g)
            }
        }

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
                Stage1VetoChecker.SLOT_LAYER_BIT or
                Stage1VetoChecker.SLOT_ONE_PIECE_BIT or
                Stage1VetoChecker.SLOT_ACCESSORY_BIT
        } else if (request.ignoreLockedItemCooldown) {
            if (lockedTop != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_TOP_BIT
            if (lockedBottom != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_BOTTOM_BIT
            if (lockedOnePiece != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_ONE_PIECE_BIT
            if (lockedFootwear != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_FOOTWEAR_BIT
            if (lockedLayer != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_LAYER_BIT
            if (lockedAccessory != null) skipCooldownMask = skipCooldownMask or Stage1VetoChecker.SLOT_ACCESSORY_BIT
        }

        val generated = evaluateGrid(
            tops = if (allowTwoPiece) tops else emptyList(),
            bottoms = if (allowTwoPiece) bottoms else emptyList(),
            onePieces = if (allowOnePiece) onePieces else emptyList(),
            footwears = footwears,
            layerChoices = layerChoices,
            accessories = if (lockedAccessory != null) emptyList() else accessories,
            lockedAccessory = lockedAccessory,
            requiredAccessoryChoices = null,
            context = request.context,
            topK = request.topK,
            diverse = request.diverse,
            skipCooldownMask = skipCooldownMask,
            startNs = startNs,
            fullCloset = cleanCloset,
            excludeGarmentIds = excluded,
            neuralScorer = neuralScorer,
            enableWeakestPieceDiagnosis = true,
        )

        return LockItemResult(
            outfits = generated.outfits,
            stats = generated.stats,
            lockedGarmentIds = lockedIds,
        )
    }

    /**
     * Instant `< 5 ms` single-slot replacement candidates for "Swap One Piece".
     * Locks every other slot in [outfit] (preserving layer & accessory presence/absence unless
     * swapping that slot) and excludes the rejected garment in [slotToSwap] and any `isDraft` items.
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
        if (outfit.isOnePiece && (slotToSwap == GarmentSlot.TOP || slotToSwap == GarmentSlot.BOTTOM)) {
            return emptyList()
        }
        if (!outfit.isOnePiece && slotToSwap == GarmentSlot.ONE_PIECE) {
            return emptyList()
        }

        for (piece in outfit.garments()) {
            if (piece.slot != slotToSwap && piece.isDraft) {
                return emptyList()
            }
        }

        val rejectedId = outfit.slotGarment(slotToSwap)?.id

        val tops = ArrayList<Garment>()
        val bottoms = ArrayList<Garment>()
        val onePieces = ArrayList<Garment>()
        val footwears = ArrayList<Garment>()
        val layers = ArrayList<Garment>()
        val swapAccessories = ArrayList<Garment>()

        val lockedOnePiece = outfit.onePiece
        if (lockedOnePiece != null) {
            if (slotToSwap != GarmentSlot.ONE_PIECE) onePieces.add(lockedOnePiece)
        } else {
            if (slotToSwap != GarmentSlot.TOP) tops.add(requireNotNull(outfit.top))
            if (slotToSwap != GarmentSlot.BOTTOM) bottoms.add(requireNotNull(outfit.bottom))
        }
        if (slotToSwap != GarmentSlot.FOOTWEAR) footwears.add(outfit.footwear)

        for (g in closet) {
            if (g.isDraft) continue
            if (g.id == rejectedId || g.id in excludeGarmentIds) continue
            if (g.slot == slotToSwap) {
                when (g.slot) {
                    GarmentSlot.TOP -> tops.add(g)
                    GarmentSlot.BOTTOM -> bottoms.add(g)
                    GarmentSlot.ONE_PIECE -> onePieces.add(g)
                    GarmentSlot.FOOTWEAR -> footwears.add(g)
                    GarmentSlot.LAYER -> layers.add(g)
                    GarmentSlot.ACCESSORY -> swapAccessories.add(g)
                }
            }
        }

        if (slotToSwap == GarmentSlot.ACCESSORY && swapAccessories.isEmpty()) {
            return emptyList()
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
            onePieces = onePieces,
            footwears = footwears,
            layerChoices = layerChoices,
            accessories = emptyList(),
            lockedAccessory = if (slotToSwap == GarmentSlot.ACCESSORY) null else outfit.accessory,
            requiredAccessoryChoices = if (slotToSwap == GarmentSlot.ACCESSORY) swapAccessories else null,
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
        var onePieceIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var footwearIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var layerIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var accessoryIndices = if (trackBanditSlots) IntArray(initialCapacity) else EMPTY_INTS
        var size = 0

        fun add(
            rule: Double,
            personal: Double,
            novelty: Double,
            pairPersonal: Double = personal,
            topIdx: Int = -1,
            bottomIdx: Int = -1,
            onePieceIdx: Int = -1,
            footwearIdx: Int = -1,
            layerIdx: Int = -1,
            accessoryIdx: Int = -1,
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
                    onePieceIndices = onePieceIndices.copyOf(nextCap)
                    footwearIndices = footwearIndices.copyOf(nextCap)
                    layerIndices = layerIndices.copyOf(nextCap)
                    accessoryIndices = accessoryIndices.copyOf(nextCap)
                }
            }
            rules[size] = rule
            personals[size] = personal
            novelties[size] = novelty
            if (trackBanditSlots) {
                pairPersonals[size] = pairPersonal
                topIndices[size] = topIdx
                bottomIndices[size] = bottomIdx
                onePieceIndices[size] = onePieceIdx
                footwearIndices[size] = footwearIdx
                layerIndices[size] = layerIdx
                accessoryIndices[size] = accessoryIdx
            }
            size++
        }

        fun set(
            index: Int,
            rule: Double,
            personal: Double,
            novelty: Double,
            pairPersonal: Double = personal,
            accessoryIdx: Int = -1,
        ) {
            rules[index] = rule
            personals[index] = personal
            novelties[index] = novelty
            if (trackBanditSlots) {
                pairPersonals[index] = pairPersonal
                accessoryIndices[index] = accessoryIdx
            }
        }

        private companion object {
            val EMPTY_DOUBLES = DoubleArray(0)
            val EMPTY_INTS = IntArray(0)
        }
    }

    private fun evaluateGrid(
        tops: List<Garment>,
        bottoms: List<Garment>,
        onePieces: List<Garment>,
        footwears: List<Garment>,
        layerChoices: Array<Garment?>,
        accessories: List<Garment>,
        lockedAccessory: Garment?,
        requiredAccessoryChoices: List<Garment>?,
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
        val hasTwoPieceGrid = tops.isNotEmpty() && bottoms.isNotEmpty()
        val hasOnePieceGrid = onePieces.isNotEmpty()
        if ((!hasTwoPieceGrid && !hasOnePieceGrid) || footwears.isEmpty() || layerChoices.isEmpty()) {
            return GenerationResult(
                outfits = emptyList(),
                stats = emptyStats(System.nanoTime() - startNs),
            )
        }

        // Pre-filter optional accessories once per query for cooldown & lane lock.
        val usableAccessories: List<Garment> = if (
            requiredAccessoryChoices == null &&
            lockedAccessory == null &&
            accessories.isNotEmpty()
        ) {
            val now = context.nowEpochMs
            val laneBit = context.lane.bit
            val ignoreAccCooldown = (skipCooldownMask and Stage1VetoChecker.SLOT_ACCESSORY_BIT) != 0
            accessories.filter { acc ->
                !acc.isDraft &&
                    (ignoreAccCooldown || !acc.isOnCooldown(now)) &&
                    (acc.lanesBitmask and laneBit) != 0
            }
        } else {
            emptyList()
        }

        val banditAccessories: List<Garment> = when {
            requiredAccessoryChoices != null -> requiredAccessoryChoices
            lockedAccessory != null -> listOf(lockedAccessory)
            else -> usableAccessories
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
                onePieces = onePieces,
                accessories = banditAccessories,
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
        val onePieceDense = IntArray(onePieces.size) { edgeIndex.denseIdOf(onePieces[it].id) }
        val footwearDense = IntArray(footwears.size) { edgeIndex.denseIdOf(footwears[it].id) }
        val layerDense = IntArray(layerChoices.size) { idx ->
            val l = layerChoices[idx]
            if (l != null) edgeIndex.denseIdOf(l.id) else -1
        }
        val lockedAccessoryDense = if (lockedAccessory != null) edgeIndex.denseIdOf(lockedAccessory.id) else -1
        val banditAccDense = IntArray(banditAccessories.size) { edgeIndex.denseIdOf(banditAccessories[it].id) }

        val twoPieceCount = if (hasTwoPieceGrid) tops.size * bottoms.size * footwears.size * layerChoices.size else 0
        val onePieceCount = if (hasOnePieceGrid) onePieces.size * footwears.size * layerChoices.size else 0
        val accMultiplier = requiredAccessoryChoices?.size ?: 1
        val totalCandidates = (twoPieceCount + onePieceCount) * accMultiplier
        val passedCap = minOf(maxOf(1, totalCandidates), 1024)
        val passed = ArrayList<OutfitCandidate>(passedCap)
        val rawAcc = if (activeNeuralScorer != null || activeBanditState != null) {
            RawScoreAccumulator(passedCap, trackBanditSlots = activeBanditState != null)
        } else {
            null
        }

        if (requiredAccessoryChoices != null) {
            if (hasTwoPieceGrid) {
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
                                evaluateWithAccessoryChoices(
                                    top = top,
                                    bottom = bottom,
                                    onePiece = null,
                                    footwear = footwear,
                                    layer = layer,
                                    topDenseId = td,
                                    bottomDenseId = bd,
                                    onePieceDenseId = -1,
                                    footwearDenseId = fd,
                                    layerDenseId = ld,
                                    topIdx = ti,
                                    bottomIdx = bi,
                                    onePieceIdx = -1,
                                    footwearIdx = fi,
                                    layerIdx = li,
                                    accessoryChoices = requiredAccessoryChoices,
                                    accDenseIds = banditAccDense,
                                    context = context,
                                    faceModifiers = faceModifiers,
                                    edgeIndex = edgeIndex,
                                    skipCooldownMask = skipCooldownMask,
                                    vetoCounts = vetoCounts,
                                    passed = passed,
                                    rawAcc = rawAcc,
                                    banditEvaluator = banditEvaluator,
                                    banditScratch = banditScratch,
                                )
                            }
                        }
                    }
                }
            }
            if (hasOnePieceGrid) {
                for (oi in onePieces.indices) {
                    val onePiece = onePieces[oi]
                    val od = onePieceDense[oi]
                    for (fi in footwears.indices) {
                        val footwear = footwears[fi]
                        val fd = footwearDense[fi]
                        for (li in layerChoices.indices) {
                            val layer = layerChoices[li]
                            val ld = layerDense[li]
                            evaluateWithAccessoryChoices(
                                top = null,
                                bottom = null,
                                onePiece = onePiece,
                                footwear = footwear,
                                layer = layer,
                                topDenseId = -1,
                                bottomDenseId = -1,
                                onePieceDenseId = od,
                                footwearDenseId = fd,
                                layerDenseId = ld,
                                topIdx = -1,
                                bottomIdx = -1,
                                onePieceIdx = oi,
                                footwearIdx = fi,
                                layerIdx = li,
                                accessoryChoices = requiredAccessoryChoices,
                                accDenseIds = banditAccDense,
                                context = context,
                                faceModifiers = faceModifiers,
                                edgeIndex = edgeIndex,
                                skipCooldownMask = skipCooldownMask,
                                vetoCounts = vetoCounts,
                                passed = passed,
                                rawAcc = rawAcc,
                                banditEvaluator = banditEvaluator,
                                banditScratch = banditScratch,
                            )
                        }
                    }
                }
            }
        } else if (lockedAccessory != null) {
            if (hasTwoPieceGrid) {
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
                                val veto = Stage1VetoChecker.checkWithAccessory(
                                    top = top,
                                    bottom = bottom,
                                    footwear = footwear,
                                    layer = layer,
                                    accessory = lockedAccessory,
                                    context = context,
                                    edgeIndex = edgeIndex,
                                    topDenseId = td,
                                    bottomDenseId = bd,
                                    footwearDenseId = fd,
                                    layerDenseId = ld,
                                    accessoryDenseId = lockedAccessoryDense,
                                    skipCooldownMask = skipCooldownMask,
                                )
                                if (veto != null) {
                                    vetoCounts[veto.ordinal]++
                                } else {
                                    passed.add(
                                        scoreTupleInternal(
                                            top = top,
                                            bottom = bottom,
                                            onePiece = null,
                                            footwear = footwear,
                                            layer = layer,
                                            accessory = lockedAccessory,
                                            context = context,
                                            faceModifiers = faceModifiers,
                                            edgeIndex = edgeIndex,
                                            topDenseId = td,
                                            bottomDenseId = bd,
                                            onePieceDenseId = -1,
                                            footwearDenseId = fd,
                                            layerDenseId = ld,
                                            accessoryDenseId = lockedAccessoryDense,
                                            neuralScore = null,
                                            rawAccumulator = rawAcc,
                                            banditEvaluator = banditEvaluator,
                                            topIdx = ti,
                                            bottomIdx = bi,
                                            onePieceIdx = -1,
                                            footwearIdx = fi,
                                            layerIdx = li,
                                            accessoryIdx = 0,
                                            banditScratch = banditScratch,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (hasOnePieceGrid) {
                for (oi in onePieces.indices) {
                    val onePiece = onePieces[oi]
                    val od = onePieceDense[oi]
                    for (fi in footwears.indices) {
                        val footwear = footwears[fi]
                        val fd = footwearDense[fi]
                        for (li in layerChoices.indices) {
                            val layer = layerChoices[li]
                            val ld = layerDense[li]
                            val veto = Stage1VetoChecker.checkOnePiece(
                                onePiece = onePiece,
                                footwear = footwear,
                                layer = layer,
                                context = context,
                                edgeIndex = edgeIndex,
                                onePieceDenseId = od,
                                footwearDenseId = fd,
                                layerDenseId = ld,
                                skipCooldownMask = skipCooldownMask,
                                accessory = lockedAccessory,
                                accessoryDenseId = lockedAccessoryDense,
                            )
                            if (veto != null) {
                                vetoCounts[veto.ordinal]++
                            } else {
                                passed.add(
                                    scoreTupleInternal(
                                        top = null,
                                        bottom = null,
                                        onePiece = onePiece,
                                        footwear = footwear,
                                        layer = layer,
                                        accessory = lockedAccessory,
                                        context = context,
                                        faceModifiers = faceModifiers,
                                        edgeIndex = edgeIndex,
                                        topDenseId = -1,
                                        bottomDenseId = -1,
                                        onePieceDenseId = od,
                                        footwearDenseId = fd,
                                        layerDenseId = ld,
                                        accessoryDenseId = lockedAccessoryDense,
                                        neuralScore = null,
                                        rawAccumulator = rawAcc,
                                        banditEvaluator = banditEvaluator,
                                        topIdx = -1,
                                        bottomIdx = -1,
                                        onePieceIdx = oi,
                                        footwearIdx = fi,
                                        layerIdx = li,
                                        accessoryIdx = 0,
                                        banditScratch = banditScratch,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (hasTwoPieceGrid) {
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
                                        scoreTwoPieceCoreInternal(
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
            }
            if (hasOnePieceGrid) {
                for (oi in onePieces.indices) {
                    val onePiece = onePieces[oi]
                    val od = onePieceDense[oi]
                    for (fi in footwears.indices) {
                        val footwear = footwears[fi]
                        val fd = footwearDense[fi]
                        for (li in layerChoices.indices) {
                            val layer = layerChoices[li]
                            val ld = layerDense[li]
                            val veto = Stage1VetoChecker.checkOnePiece(
                                onePiece = onePiece,
                                footwear = footwear,
                                layer = layer,
                                context = context,
                                edgeIndex = edgeIndex,
                                onePieceDenseId = od,
                                footwearDenseId = fd,
                                layerDenseId = ld,
                                skipCooldownMask = skipCooldownMask,
                            )
                            if (veto != null) {
                                vetoCounts[veto.ordinal]++
                            } else {
                                passed.add(
                                    scoreTupleInternal(
                                        top = null,
                                        bottom = null,
                                        onePiece = onePiece,
                                        footwear = footwear,
                                        layer = layer,
                                        accessory = null,
                                        context = context,
                                        faceModifiers = faceModifiers,
                                        edgeIndex = edgeIndex,
                                        topDenseId = -1,
                                        bottomDenseId = -1,
                                        onePieceDenseId = od,
                                        footwearDenseId = fd,
                                        layerDenseId = ld,
                                        accessoryDenseId = -1,
                                        neuralScore = null,
                                        rawAccumulator = rawAcc,
                                        banditEvaluator = banditEvaluator,
                                        topIdx = -1,
                                        bottomIdx = -1,
                                        onePieceIdx = oi,
                                        footwearIdx = fi,
                                        layerIdx = li,
                                        accessoryIdx = -1,
                                        banditScratch = banditScratch,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (usableAccessories.isNotEmpty() && passed.isNotEmpty() && topK > 0) {
                attachBestAccessories(
                    passed = passed,
                    rawAcc = rawAcc,
                    usableAccessories = usableAccessories,
                    accDenseIds = banditAccDense,
                    context = context,
                    topK = topK,
                    faceModifiers = faceModifiers,
                    edgeIndex = edgeIndex,
                    skipCooldownMask = skipCooldownMask,
                    banditEvaluator = banditEvaluator,
                    banditScratch = banditScratch,
                )
            }
        }

        var diagnosisPreds: IdentityHashMap<OutfitCandidate, NeuralOutfitPrediction>? = null
        if ((activeNeuralScorer != null || activeBanditState != null) && rawAcc != null && passed.isNotEmpty()) {
            diagnosisPreds = applyBatchBanditAndNeural(
                passed = passed,
                rawAcc = rawAcc,
                context = context,
                activeBanditState = activeBanditState,
                banditEvaluator = banditEvaluator,
                banditScratch = banditScratch,
                activeNeuralScorer = activeNeuralScorer,
                enableWeakestPieceDiagnosis = enableWeakestPieceDiagnosis,
            )
        }

        passed.sortWith { a, b -> b.score.compareTo(a.score) }

        val selectedList = when {
            topK <= 0 -> emptyList()
            diverse -> DiversityReranker.selectDiverseTopK(passed, topK = topK)
            passed.size <= topK -> passed
            else -> passed.subList(0, topK).toList()
        }

        val finalList = if (enableWeakestPieceDiagnosis && diagnosisPreds != null && selectedList.isNotEmpty()) {
            selectedList.map { candidate ->
                val pred = diagnosisPreds[candidate] ?: return@map candidate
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

        return GenerationResult(
            outfits = finalList,
            stats = GenerationStats(
                totalCandidates = totalCandidates,
                passed = passed.size,
                vetoCounts = vetoMap,
                elapsedNanos = System.nanoTime() - startNs,
            ),
        )
    }

    private fun evaluateWithAccessoryChoices(
        top: Garment?,
        bottom: Garment?,
        onePiece: Garment?,
        footwear: Garment,
        layer: Garment?,
        topDenseId: Int,
        bottomDenseId: Int,
        onePieceDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        topIdx: Int,
        bottomIdx: Int,
        onePieceIdx: Int,
        footwearIdx: Int,
        layerIdx: Int,
        accessoryChoices: List<Garment>,
        accDenseIds: IntArray,
        context: ScoringContext,
        faceModifiers: DoubleArray,
        edgeIndex: PairEdgeIndex,
        skipCooldownMask: Int,
        vetoCounts: IntArray,
        passed: MutableList<OutfitCandidate>,
        rawAcc: RawScoreAccumulator?,
        banditEvaluator: BanditFeatureEvaluator?,
        banditScratch: FloatArray?,
    ) {
        for (ai in accessoryChoices.indices) {
            val acc = accessoryChoices[ai]
            val ad = accDenseIds[ai]
            val veto = if (onePiece != null) {
                Stage1VetoChecker.checkOnePiece(
                    onePiece = onePiece,
                    footwear = footwear,
                    layer = layer,
                    context = context,
                    edgeIndex = edgeIndex,
                    onePieceDenseId = onePieceDenseId,
                    footwearDenseId = footwearDenseId,
                    layerDenseId = layerDenseId,
                    skipCooldownMask = skipCooldownMask,
                    accessory = acc,
                    accessoryDenseId = ad,
                )
            } else {
                Stage1VetoChecker.checkWithAccessory(
                    top = requireNotNull(top),
                    bottom = requireNotNull(bottom),
                    footwear = footwear,
                    layer = layer,
                    accessory = acc,
                    context = context,
                    edgeIndex = edgeIndex,
                    topDenseId = topDenseId,
                    bottomDenseId = bottomDenseId,
                    footwearDenseId = footwearDenseId,
                    layerDenseId = layerDenseId,
                    accessoryDenseId = ad,
                    skipCooldownMask = skipCooldownMask,
                )
            }
            if (veto != null) {
                vetoCounts[veto.ordinal]++
            } else {
                passed.add(
                    scoreTupleInternal(
                        top = top,
                        bottom = bottom,
                        onePiece = onePiece,
                        footwear = footwear,
                        layer = layer,
                        accessory = acc,
                        context = context,
                        faceModifiers = faceModifiers,
                        edgeIndex = edgeIndex,
                        topDenseId = topDenseId,
                        bottomDenseId = bottomDenseId,
                        onePieceDenseId = onePieceDenseId,
                        footwearDenseId = footwearDenseId,
                        layerDenseId = layerDenseId,
                        accessoryDenseId = ad,
                        neuralScore = null,
                        rawAccumulator = rawAcc,
                        banditEvaluator = banditEvaluator,
                        topIdx = topIdx,
                        bottomIdx = bottomIdx,
                        onePieceIdx = onePieceIdx,
                        footwearIdx = footwearIdx,
                        layerIdx = layerIdx,
                        accessoryIdx = ai,
                        banditScratch = banditScratch,
                    ),
                )
            }
        }
    }

    private fun attachBestAccessories(
        passed: ArrayList<OutfitCandidate>,
        rawAcc: RawScoreAccumulator?,
        usableAccessories: List<Garment>,
        accDenseIds: IntArray,
        context: ScoringContext,
        topK: Int,
        faceModifiers: DoubleArray,
        edgeIndex: PairEdgeIndex,
        skipCooldownMask: Int,
        banditEvaluator: BanditFeatureEvaluator?,
        banditScratch: FloatArray?,
    ) {
        val accBatchLimit = if (topK > 16_384) {
            passed.size
        } else {
            minOf(passed.size, maxOf(topK * 8, DEFAULT_ACCESSORY_BATCH_LIMIT))
        }
        if (accBatchLimit <= 0) return

        val indices = sortIndicesByScoreDescending(passed)
        val effectiveWears = context.totalLoggedWears + context.preferenceFeedbackCount
        val trackBandit = rawAcc != null &&
            banditEvaluator != null &&
            banditScratch != null &&
            rawAcc.topIndices.isNotEmpty()

        for (pos in 0 until accBatchLimit) {
            val orig = indices[pos]
            val cand = passed[orig]
            val onePiece = cand.onePiece
            val top = cand.top
            val bottom = cand.bottom
            val footwear = cand.footwear
            val layer = cand.layer

            val onePieceDenseId = if (onePiece != null) edgeIndex.denseIdOf(onePiece.id) else -1
            val topDenseId = if (top != null) edgeIndex.denseIdOf(top.id) else -1
            val bottomDenseId = if (bottom != null) edgeIndex.denseIdOf(bottom.id) else -1
            val footwearDenseId = edgeIndex.denseIdOf(footwear.id)
            val layerDenseId = if (layer != null) edgeIndex.denseIdOf(layer.id) else -1

            val topIdx = if (trackBandit) rawAcc.topIndices[orig] else -1
            val bottomIdx = if (trackBandit) rawAcc.bottomIndices[orig] else -1
            val onePieceIdx = if (trackBandit) rawAcc.onePieceIndices[orig] else -1
            val footwearIdx = if (trackBandit) rawAcc.footwearIndices[orig] else -1
            val layerIdx = if (trackBandit) rawAcc.layerIndices[orig] else -1

            val sScore: Double
            val corePairWears: Int
            if (onePiece != null) {
                sScore = Stage2RuleScorer.scoreSilhouetteOnePiece(onePiece, footwear, layer, context.lane)
                corePairWears = edgeIndex.wearCountAt(edgeIndex.findEdgeSlot(onePieceDenseId, footwearDenseId))
            } else {
                val t = requireNotNull(top)
                val b = requireNotNull(bottom)
                sScore = Stage2RuleScorer.scoreSilhouette(t, b, footwear, layer, context.lane)
                corePairWears = edgeIndex.wearCountAt(edgeIndex.findEdgeSlot(topDenseId, bottomDenseId))
            }
            val faceItem = layer ?: onePiece ?: requireNotNull(top)
            val faceScore = (faceModifiers[faceItem.primaryColor.ordinal].coerceIn(-1.0, 1.0) + 1.0) * 50.0

            var bestAccIdx = -1
            var bestScore = Double.NEGATIVE_INFINITY
            var bestRule = Double.NEGATIVE_INFINITY
            var bestColor = 0.0
            var bestFootwear = 0.0
            var bestPersonal = 50.0
            var bestPairPersonal = 50.0
            var bestNovelty = 0.0

            for (ai in usableAccessories.indices) {
                val acc = usableAccessories[ai]
                val ad = accDenseIds[ai]
                val veto = if (onePiece != null) {
                    Stage1VetoChecker.checkOnePiece(
                        onePiece = onePiece,
                        footwear = footwear,
                        layer = layer,
                        context = context,
                        edgeIndex = edgeIndex,
                        onePieceDenseId = onePieceDenseId,
                        footwearDenseId = footwearDenseId,
                        layerDenseId = layerDenseId,
                        skipCooldownMask = skipCooldownMask,
                        accessory = acc,
                        accessoryDenseId = ad,
                    )
                } else {
                    val t = requireNotNull(top)
                    val b = requireNotNull(bottom)
                    Stage1VetoChecker.checkWithAccessory(
                        top = t,
                        bottom = b,
                        footwear = footwear,
                        layer = layer,
                        accessory = acc,
                        context = context,
                        edgeIndex = edgeIndex,
                        topDenseId = topDenseId,
                        bottomDenseId = bottomDenseId,
                        footwearDenseId = footwearDenseId,
                        layerDenseId = layerDenseId,
                        accessoryDenseId = ad,
                        skipCooldownMask = skipCooldownMask,
                    )
                }
                if (veto != null) continue

                val cScore: Double
                val fScore: Double
                val pairScore: Double
                if (onePiece != null) {
                    cScore = Stage2RuleScorer.scoreColorOnePiece(
                        onePiece = onePiece,
                        footwear = footwear,
                        layer = layer,
                        accessory = acc,
                        accessoryAccent = context.accessoryAccent,
                    )
                    fScore = Stage2RuleScorer.scoreFootwearOnePiece(onePiece, footwear, layer, acc.primaryColor)
                    pairScore = TasteGraphEngine.computePersonalScoreOnePiece(
                        edgeIndex = edgeIndex,
                        onePieceDenseId = onePieceDenseId,
                        footwearDenseId = footwearDenseId,
                        layerDenseId = layerDenseId,
                        hasLayer = layer != null,
                        accessoryDenseId = ad,
                        hasAccessory = true,
                    )
                } else {
                    val t = requireNotNull(top)
                    val b = requireNotNull(bottom)
                    cScore = Stage2RuleScorer.scoreColor(t, b, footwear, layer, acc)
                    fScore = Stage2RuleScorer.scoreFootwear(t, b, footwear, layer, acc.primaryColor)
                    pairScore = TasteGraphEngine.computePersonalScore(
                        edgeIndex = edgeIndex,
                        topDenseId = topDenseId,
                        bottomDenseId = bottomDenseId,
                        footwearDenseId = footwearDenseId,
                        layerDenseId = layerDenseId,
                        hasLayer = layer != null,
                        accessoryDenseId = ad,
                        hasAccessory = true,
                    )
                }

                val rawRule = Stage2RuleScorer.computeTotalRulesScore(
                    colorScore = cScore,
                    silhouetteScore = sScore,
                    footwearScore = fScore,
                    faceScore = faceScore,
                    layer = layer,
                    tempC = context.weather.tempC,
                )
                val personal = if (banditEvaluator != null && banditScratch != null) {
                    if (onePiece != null) {
                        banditEvaluator.extractOnePieceFeaturesInto(
                            out = banditScratch,
                            onePieceIdx = onePieceIdx,
                            footwearIdx = footwearIdx,
                            layerIdx = layerIdx,
                            onePiece = onePiece,
                            footwear = footwear,
                            layer = layer,
                            accessoryIdx = ai,
                            accessory = acc,
                        )
                    } else {
                        val t = requireNotNull(top)
                        val b = requireNotNull(bottom)
                        banditEvaluator.extractFeaturesInto(
                            out = banditScratch,
                            topIdx = topIdx,
                            bottomIdx = bottomIdx,
                            footwearIdx = footwearIdx,
                            layerIdx = layerIdx,
                            top = t,
                            bottom = b,
                            footwear = footwear,
                            layer = layer,
                            accessoryIdx = ai,
                            accessory = acc,
                        )
                    }
                    val mu = PersonalTasteBandit.dotWeights(banditEvaluator.state.weights, banditScratch)
                    TasteGraphEngine.blendPersonalScore(
                        pairScore = pairScore,
                        banditScore = PersonalTasteBandit.scoreFromLatent(mu),
                        banditUpdateCount = banditEvaluator.state.updateCount,
                    )
                } else {
                    pairScore
                }
                val novelty = TasteGraphEngine.computeNoveltyBonus(
                    ruleScore = rawRule,
                    topBottomWearCount = corePairWears,
                    totalLoggedWears = context.totalLoggedWears,
                    alpha = ucb1Alpha,
                    beta = ucb1Beta,
                )
                val prelim = TasteGraphEngine.blendScores(
                    ruleScore = rawRule,
                    personalScore = personal,
                    noveltyScore = novelty,
                    neuralScore = null,
                    totalLoggedWears = effectiveWears,
                    mode = context.mode,
                )
                if (prelim > bestScore + 1e-9 ||
                    (abs(prelim - bestScore) <= 1e-9 && rawRule > bestRule)
                ) {
                    bestAccIdx = ai
                    bestScore = prelim
                    bestRule = rawRule
                    bestColor = cScore
                    bestFootwear = fScore
                    bestPersonal = personal
                    bestPairPersonal = pairScore
                    bestNovelty = novelty
                }
            }

            if (bestAccIdx >= 0) {
                val chosenAcc = usableAccessories[bestAccIdx]
                val isUntried = bestRule >= TasteGraphEngine.UNTRIED_RULE_FLOOR && corePairWears == 0
                val roundedNovelty = roundDecimals(bestNovelty, 100.0)
                passed[orig] = cand.copy(
                    accessory = chosenAcc,
                    score = roundDecimals(bestScore, 100.0),
                    ruleScore = roundDecimals(bestRule, 100.0),
                    colorScore = roundDecimals(bestColor, 10.0),
                    footwearScore = roundDecimals(bestFootwear, 10.0),
                    personalScore = roundDecimals(bestPersonal, 100.0),
                    noveltyBonus = roundedNovelty,
                    untriedMatch = UntriedMatchMetadata(
                        isUntried = isUntried,
                        pairWearCount = corePairWears,
                        noveltyBonus = roundedNovelty,
                        reason = if (isUntried) "Untried high-rule match" else null,
                    ),
                )
                rawAcc?.set(
                    index = orig,
                    rule = bestRule,
                    personal = bestPersonal,
                    novelty = bestNovelty,
                    pairPersonal = bestPairPersonal,
                    accessoryIdx = bestAccIdx,
                )
            }
        }
    }

    private fun scoreTwoPieceCoreInternal(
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
        rawAccumulator: RawScoreAccumulator?,
        banditEvaluator: BanditFeatureEvaluator?,
        topIdx: Int,
        bottomIdx: Int,
        footwearIdx: Int,
        layerIdx: Int,
        banditScratch: FloatArray?,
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

        val corePairWears = edgeIndex.wearCountAt(edgeIndex.findEdgeSlot(topDenseId, bottomDenseId))
        val isUntried = rawRuleTotal >= TasteGraphEngine.UNTRIED_RULE_FLOOR && corePairWears == 0
        val pairScore = TasteGraphEngine.computePersonalScore(
            edgeIndex = edgeIndex,
            topDenseId = topDenseId,
            bottomDenseId = bottomDenseId,
            footwearDenseId = footwearDenseId,
            layerDenseId = layerDenseId,
            hasLayer = layer != null,
        )
        val personalScore = if (banditEvaluator != null && banditScratch != null) {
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
        } else {
            pairScore
        }

        val noveltyScore = TasteGraphEngine.computeNoveltyBonus(
            ruleScore = rawRuleTotal,
            topBottomWearCount = corePairWears,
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

        val blended = TasteGraphEngine.blendScores(
            ruleScore = rawRuleTotal,
            personalScore = personalScore,
            noveltyScore = noveltyScore,
            neuralScore = null,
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
            neuralScore = null,
            untriedMatch = UntriedMatchMetadata(
                isUntried = isUntried,
                pairWearCount = corePairWears,
                noveltyBonus = roundDecimals(noveltyScore, 100.0),
                reason = if (isUntried) "Untried high-rule match" else null,
            ),
            weakestPieceDiagnosis = null,
        )
    }

    private fun applyBatchBanditAndNeural(
        passed: ArrayList<OutfitCandidate>,
        rawAcc: RawScoreAccumulator,
        context: ScoringContext,
        activeBanditState: com.fitfolio.core.model.UserTasteModelState?,
        banditEvaluator: BanditFeatureEvaluator?,
        banditScratch: FloatArray?,
        activeNeuralScorer: NeuralCompatibilityScorer?,
        enableWeakestPieceDiagnosis: Boolean,
    ): IdentityHashMap<OutfitCandidate, NeuralOutfitPrediction>? {
        var diagnosisPreds: IdentityHashMap<OutfitCandidate, NeuralOutfitPrediction>? = null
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
                val accIdx = rawAcc.accessoryIndices[orig]
                val op = cand.onePiece
                if (op != null) {
                    banditEvaluator.extractOnePieceFeaturesInto(
                        out = banditScratch,
                        onePieceIdx = rawAcc.onePieceIndices[orig],
                        footwearIdx = rawAcc.footwearIndices[orig],
                        layerIdx = rawAcc.layerIndices[orig],
                        onePiece = op,
                        footwear = cand.footwear,
                        layer = cand.layer,
                        accessoryIdx = accIdx,
                        accessory = cand.accessory,
                    )
                } else {
                    banditEvaluator.extractFeaturesInto(
                        out = banditScratch,
                        topIdx = rawAcc.topIndices[orig],
                        bottomIdx = rawAcc.bottomIndices[orig],
                        footwearIdx = rawAcc.footwearIndices[orig],
                        layerIdx = rawAcc.layerIndices[orig],
                        top = requireNotNull(cand.top),
                        bottom = requireNotNull(cand.bottom),
                        footwear = cand.footwear,
                        layer = cand.layer,
                        accessoryIdx = accIdx,
                        accessory = cand.accessory,
                    )
                }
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
                val tupleTop = c.onePiece ?: requireNotNull(c.top)
                val tupleBottom = c.onePiece ?: requireNotNull(c.bottom)
                NeuralOutfitTuple(
                    top = tupleTop,
                    bottom = tupleBottom,
                    footwear = c.footwear,
                    layer = c.layer,
                    accessory = c.accessory,
                    isOnePiece = c.isOnePiece,
                )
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
        return diagnosisPreds
    }

    private fun scoreTupleInternal(
        top: Garment?,
        bottom: Garment?,
        onePiece: Garment?,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment?,
        context: ScoringContext,
        faceModifiers: DoubleArray,
        edgeIndex: PairEdgeIndex,
        topDenseId: Int,
        bottomDenseId: Int,
        onePieceDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        accessoryDenseId: Int,
        neuralScore: Double?,
        rawAccumulator: RawScoreAccumulator? = null,
        banditEvaluator: BanditFeatureEvaluator? = null,
        topIdx: Int = -1,
        bottomIdx: Int = -1,
        onePieceIdx: Int = -1,
        footwearIdx: Int = -1,
        layerIdx: Int = -1,
        accessoryIdx: Int = -1,
        banditScratch: FloatArray? = null,
    ): OutfitCandidate {
        val effectiveAccent = accessory?.primaryColor ?: context.accessoryAccent

        val cScore: Double
        val sScore: Double
        val fScore: Double
        val pairScore: Double
        val corePairWears: Int

        if (onePiece != null) {
            cScore = Stage2RuleScorer.scoreColorOnePiece(onePiece, footwear, layer, accessory, context.accessoryAccent)
            sScore = Stage2RuleScorer.scoreSilhouetteOnePiece(onePiece, footwear, layer, context.lane)
            fScore = Stage2RuleScorer.scoreFootwearOnePiece(onePiece, footwear, layer, effectiveAccent)
            corePairWears = edgeIndex.wearCountAt(edgeIndex.findEdgeSlot(onePieceDenseId, footwearDenseId))
            pairScore = TasteGraphEngine.computePersonalScoreOnePiece(
                edgeIndex = edgeIndex,
                onePieceDenseId = onePieceDenseId,
                footwearDenseId = footwearDenseId,
                layerDenseId = layerDenseId,
                hasLayer = layer != null,
                accessoryDenseId = accessoryDenseId,
                hasAccessory = accessory != null,
            )
        } else {
            val t = requireNotNull(top)
            val b = requireNotNull(bottom)
            cScore = Stage2RuleScorer.scoreColor(t, b, footwear, layer, accessory)
            sScore = Stage2RuleScorer.scoreSilhouette(t, b, footwear, layer, context.lane)
            fScore = Stage2RuleScorer.scoreFootwear(t, b, footwear, layer, effectiveAccent)
            corePairWears = edgeIndex.wearCountAt(edgeIndex.findEdgeSlot(topDenseId, bottomDenseId))
            pairScore = TasteGraphEngine.computePersonalScore(
                edgeIndex = edgeIndex,
                topDenseId = topDenseId,
                bottomDenseId = bottomDenseId,
                footwearDenseId = footwearDenseId,
                layerDenseId = layerDenseId,
                hasLayer = layer != null,
                accessoryDenseId = accessoryDenseId,
                hasAccessory = accessory != null,
            )
        }

        val faceItem = layer ?: onePiece ?: requireNotNull(top)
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

        val isUntried = rawRuleTotal >= TasteGraphEngine.UNTRIED_RULE_FLOOR && corePairWears == 0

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
                if (onePiece != null) {
                    banditEvaluator.extractOnePieceFeaturesInto(
                        out = banditScratch,
                        onePieceIdx = onePieceIdx,
                        footwearIdx = footwearIdx,
                        layerIdx = layerIdx,
                        onePiece = onePiece,
                        footwear = footwear,
                        layer = layer,
                        accessoryIdx = accessoryIdx,
                        accessory = accessory,
                    )
                } else {
                    banditEvaluator.extractFeaturesInto(
                        out = banditScratch,
                        topIdx = topIdx,
                        bottomIdx = bottomIdx,
                        footwearIdx = footwearIdx,
                        layerIdx = layerIdx,
                        top = requireNotNull(top),
                        bottom = requireNotNull(bottom),
                        footwear = footwear,
                        layer = layer,
                        accessoryIdx = accessoryIdx,
                        accessory = accessory,
                    )
                }
                val mu = PersonalTasteBandit.dotWeights(banditEvaluator.state.weights, banditScratch)
                val banditExpected = PersonalTasteBandit.scoreFromLatent(mu)
                TasteGraphEngine.blendPersonalScore(
                    pairScore = pairScore,
                    banditScore = banditExpected,
                    banditUpdateCount = banditEvaluator.state.updateCount,
                )
            }
            singleBanditState != null -> {
                val features = if (onePiece != null) {
                    PersonalTasteBandit.extractOnePieceFeatures(
                        onePiece = onePiece,
                        footwear = footwear,
                        layer = layer,
                        accessory = accessory,
                        context = context,
                    )
                } else {
                    PersonalTasteBandit.extractFeatures(
                        top = requireNotNull(top),
                        bottom = requireNotNull(bottom),
                        footwear = footwear,
                        layer = layer,
                        accessory = accessory,
                        context = context,
                    )
                }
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
            topBottomWearCount = corePairWears,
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
            onePieceIdx = onePieceIdx,
            footwearIdx = footwearIdx,
            layerIdx = layerIdx,
            accessoryIdx = accessoryIdx,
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
            onePiece = onePiece,
            accessory = accessory,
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
                pairWearCount = corePairWears,
                noveltyBonus = roundDecimals(noveltyScore, 100.0),
                reason = if (isUntried) "Untried high-rule match" else null,
            ),
            weakestPieceDiagnosis = null,
        )
    }

    private fun resolveNeuralPrediction(
        tuple: NeuralOutfitTuple,
        context: ScoringContext,
        neuralScore: Double?,
        neuralPrediction: NeuralOutfitPrediction?,
        neuralScorer: NeuralCompatibilityScorer?,
    ): NeuralOutfitPrediction? = when {
        neuralPrediction != null && neuralPrediction.modelLoaded -> neuralPrediction
        neuralPrediction != null -> null
        neuralScore != null -> null
        context.mode == ScoringMode.HYBRID_TASTE &&
            neuralScorer != null &&
            neuralScorer.isModelLoaded ->
            neuralScorer.scoreOutfit(
                outfit = tuple,
                embeddingsByGarmentId = context.embeddingsByGarmentId,
            )?.takeIf { it.modelLoaded }
        else -> null
    }

    private fun extractClampedNeuralScore(
        neuralScore: Double?,
        resolvedPrediction: NeuralOutfitPrediction?,
    ): Double? = when {
        neuralScore != null -> neuralScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
        resolvedPrediction != null -> resolvedPrediction.neuralScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
        else -> null
    }

    private fun attachDiagnosisIfNeeded(
        candidate: OutfitCandidate,
        resolvedPrediction: NeuralOutfitPrediction?,
        context: ScoringContext,
        closetForDiagnosis: Iterable<Garment>?,
        neuralScorer: NeuralCompatibilityScorer?,
    ): OutfitCandidate {
        if (resolvedPrediction == null || context.mode != ScoringMode.HYBRID_TASTE) {
            return candidate
        }
        val cleanCloset = closetForDiagnosis?.filter { !it.isDraft }.orEmpty()
        val diagnosis = buildWeakestPieceDiagnosis(
            candidate = candidate,
            slotMismatchProbs = resolvedPrediction.slotMismatchProbs,
            fullCloset = cleanCloset,
            context = context,
            excludeGarmentIds = emptySet(),
            skipCooldownMask = 0,
            neuralScorer = neuralScorer,
        )
        return if (diagnosis != null) candidate.copy(weakestPieceDiagnosis = diagnosis) else candidate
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

        val fwProb = slotMismatchProbs[GarmentSlot.FOOTWEAR]
        if (fwProb != null && fwProb.isFinite() && fwProb > bestProb) {
            bestProb = fwProb
            bestSlot = GarmentSlot.FOOTWEAR
        }
        if (candidate.layer != null) {
            val layerProb = slotMismatchProbs[GarmentSlot.LAYER]
            if (layerProb != null && layerProb.isFinite() && layerProb > bestProb) {
                bestProb = layerProb
                bestSlot = GarmentSlot.LAYER
            }
        }
        if (candidate.isOnePiece) {
            val directOnePieceProb = slotMismatchProbs[GarmentSlot.ONE_PIECE]?.takeIf { it.isFinite() }
            val fallbackOnePieceProb = if (directOnePieceProb != null) {
                directOnePieceProb
            } else {
                val topP = slotMismatchProbs[GarmentSlot.TOP]?.takeIf { it.isFinite() }
                val botP = slotMismatchProbs[GarmentSlot.BOTTOM]?.takeIf { it.isFinite() }
                when {
                    topP != null && botP != null -> maxOf(topP, botP)
                    topP != null -> topP
                    else -> botP
                }
            }
            if (fallbackOnePieceProb != null && fallbackOnePieceProb > bestProb) {
                bestProb = fallbackOnePieceProb
                bestSlot = GarmentSlot.ONE_PIECE
            }
        } else {
            val topProb = slotMismatchProbs[GarmentSlot.TOP]
            if (topProb != null && topProb.isFinite() && topProb > bestProb) {
                bestProb = topProb
                bestSlot = GarmentSlot.TOP
            }
            val bottomProb = slotMismatchProbs[GarmentSlot.BOTTOM]
            if (bottomProb != null && bottomProb.isFinite() && bottomProb > bestProb) {
                bestProb = bottomProb
                bestSlot = GarmentSlot.BOTTOM
            }
        }
        if (candidate.accessory != null) {
            val accProb = slotMismatchProbs[GarmentSlot.ACCESSORY]
            if (accProb != null && accProb.isFinite() && accProb > bestProb) {
                bestProb = accProb
                bestSlot = GarmentSlot.ACCESSORY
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
                swapped.slotGarment(weakestSlot)?.id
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
        GarmentSlot.ONE_PIECE -> "Strong base — swap this one-piece?"
        GarmentSlot.ACCESSORY -> "Strong base — swap this accessory?"
    }

    private sealed interface ParsedTuple {
        data class Standard(
            val top: Garment,
            val bottom: Garment,
            val footwear: Garment,
            val layer: Garment?,
            val accessory: Garment?,
        ) : ParsedTuple

        data class OnePiece(
            val onePiece: Garment,
            val footwear: Garment,
            val layer: Garment?,
            val accessory: Garment?,
        ) : ParsedTuple
    }

    private fun parseTupleItems(items: List<Garment>): ParsedTuple {
        val hasOnePieceOrAcc = items.any {
            it.slot == GarmentSlot.ONE_PIECE || it.slot == GarmentSlot.ACCESSORY
        }
        if (!hasOnePieceOrAcc && (items.size == 3 || items.size == 4)) {
            return ParsedTuple.Standard(
                top = items[0],
                bottom = items[1],
                footwear = items[2],
                layer = if (items.size == 4) items[3] else null,
                accessory = null,
            )
        }

        var top: Garment? = null
        var bottom: Garment? = null
        var onePiece: Garment? = null
        var footwear: Garment? = null
        var layer: Garment? = null
        var accessory: Garment? = null

        for (item in items) {
            when (item.slot) {
                GarmentSlot.TOP -> {
                    require(top == null) { "Duplicate TOP slot in outfit tuple" }
                    top = item
                }
                GarmentSlot.BOTTOM -> {
                    require(bottom == null) { "Duplicate BOTTOM slot in outfit tuple" }
                    bottom = item
                }
                GarmentSlot.ONE_PIECE -> {
                    require(onePiece == null) { "Duplicate ONE_PIECE slot in outfit tuple" }
                    onePiece = item
                }
                GarmentSlot.FOOTWEAR -> {
                    require(footwear == null) { "Duplicate FOOTWEAR slot in outfit tuple" }
                    footwear = item
                }
                GarmentSlot.LAYER -> {
                    require(layer == null) { "Duplicate LAYER slot in outfit tuple" }
                    layer = item
                }
                GarmentSlot.ACCESSORY -> {
                    require(accessory == null) { "Duplicate ACCESSORY slot in outfit tuple" }
                    accessory = item
                }
            }
        }

        val resolvedFootwear = requireNotNull(footwear) {
            "Outfit tuple must include FOOTWEAR"
        }
        return if (onePiece != null) {
            require(top == null && bottom == null) {
                "One-piece outfit tuple must not contain TOP or BOTTOM"
            }
            ParsedTuple.OnePiece(
                onePiece = onePiece,
                footwear = resolvedFootwear,
                layer = layer,
                accessory = accessory,
            )
        } else {
            val resolvedTop = requireNotNull(top) { "Outfit tuple must include TOP or ONE_PIECE" }
            val resolvedBottom = requireNotNull(bottom) { "Outfit tuple must include BOTTOM with TOP" }
            ParsedTuple.Standard(
                top = resolvedTop,
                bottom = resolvedBottom,
                footwear = resolvedFootwear,
                layer = layer,
                accessory = accessory,
            )
        }
    }

    private fun emptyStats(elapsedNanos: Long): GenerationStats = GenerationStats(
        totalCandidates = 0,
        passed = 0,
        vetoCounts = emptyMap(),
        elapsedNanos = elapsedNanos,
    )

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
        const val DEFAULT_ACCESSORY_BATCH_LIMIT: Int = 256

        /** Default shared instance for convenient pure-Kotlin invocation without DI wiring. */
        val Default: OutfitScoringEngine = OutfitScoringEngine()

        fun checkVeto(
            top: Garment,
            bottom: Garment,
            footwear: Garment,
            layer: Garment? = null,
            context: ScoringContext,
        ): VetoReason? = Default.checkVeto(top, bottom, footwear, layer, context)

        fun checkVeto(
            top: Garment,
            bottom: Garment,
            footwear: Garment,
            layer: Garment?,
            accessory: Garment?,
            context: ScoringContext,
        ): VetoReason? = Default.checkVeto(top, bottom, footwear, layer, accessory, context)

        fun checkOnePieceVeto(
            onePiece: Garment,
            footwear: Garment,
            layer: Garment? = null,
            accessory: Garment? = null,
            context: ScoringContext,
        ): VetoReason? = Default.checkOnePieceVeto(onePiece, footwear, layer, accessory, context)

        fun checkVeto(outfit: OutfitCandidate, context: ScoringContext): VetoReason? =
            Default.checkVeto(outfit, context)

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
            top: Garment,
            bottom: Garment,
            footwear: Garment,
            layer: Garment?,
            accessory: Garment?,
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
            accessory = accessory,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )

        fun scoreOnePieceOutfit(
            onePiece: Garment,
            footwear: Garment,
            layer: Garment? = null,
            accessory: Garment? = null,
            context: ScoringContext,
            neuralScore: Double? = null,
            neuralPrediction: NeuralOutfitPrediction? = null,
            neuralScorer: NeuralCompatibilityScorer? = null,
            closetForDiagnosis: Iterable<Garment>? = null,
        ): OutfitCandidate = Default.scoreOnePieceOutfit(
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            context = context,
            neuralScore = neuralScore,
            neuralPrediction = neuralPrediction,
            neuralScorer = neuralScorer,
            closetForDiagnosis = closetForDiagnosis,
        )

        fun scoreOutfit(
            outfit: OutfitCandidate,
            context: ScoringContext,
            neuralScore: Double? = null,
            neuralPrediction: NeuralOutfitPrediction? = null,
            neuralScorer: NeuralCompatibilityScorer? = null,
            closetForDiagnosis: Iterable<Garment>? = null,
        ): OutfitCandidate = Default.scoreOutfit(
            outfit = outfit,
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
