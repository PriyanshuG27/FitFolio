package com.fitfolio.core.scoring

import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringMode
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Stage 4 Pairwise Taste Graph scoring, UCB1 Untried Match exploration bonus,
 * Cold-Start-to-Mature ensemble blending, and pure state mutations for user feedback & laundry.
 */
object TasteGraphEngine {
    const val FIVE_DAYS_MS: Long = 5L * 24L * 60L * 60L * 1000L
    const val WORE_AFFINITY_DELTA: Double = 0.25
    const val SWAP_AFFINITY_DELTA: Double = -0.35
    const val UNTRIED_RULE_FLOOR: Double = 75.0
    const val DEFAULT_UCB1_ALPHA: Double = 25.0
    const val DEFAULT_UCB1_BETA: Double = 40.0

    /**
     * Computes `S_personal` in `[0.0, 100.0]` from the average `affinityScore` across all
     * 3 (or 6 with layer) garment pairs in the candidate outfit.
     */
    internal fun computePersonalScore(
        edgeIndex: PairEdgeIndex,
        topDenseId: Int,
        bottomDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        hasLayer: Boolean,
    ): Double {
        if (edgeIndex.isEmpty) return 50.0

        var sum = edgeIndex.affinityAt(edgeIndex.findEdgeSlot(topDenseId, bottomDenseId)) +
            edgeIndex.affinityAt(edgeIndex.findEdgeSlot(topDenseId, footwearDenseId)) +
            edgeIndex.affinityAt(edgeIndex.findEdgeSlot(bottomDenseId, footwearDenseId))

        val pairCount = if (!hasLayer) {
            3.0
        } else {
            sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(topDenseId, layerDenseId)) +
                edgeIndex.affinityAt(edgeIndex.findEdgeSlot(bottomDenseId, layerDenseId)) +
                edgeIndex.affinityAt(edgeIndex.findEdgeSlot(footwearDenseId, layerDenseId))
            6.0
        }

        val avgAffinity = sum / pairCount
        return (((avgAffinity / 2.0) + 1.0) * 50.0).coerceIn(0.0, 100.0)
    }

    /** Public helper to compute `S_personal` in `[0.0, 100.0]` for any outfit and edge list. */
    fun computePersonalScore(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        pairEdges: List<PairEdge>,
    ): Double {
        if (pairEdges.isEmpty()) return 50.0
        val index = PairEdgeIndex.build(pairEdges)
        return computePersonalScore(
            edgeIndex = index,
            topDenseId = index.denseIdOf(top.id),
            bottomDenseId = index.denseIdOf(bottom.id),
            footwearDenseId = index.denseIdOf(footwear.id),
            layerDenseId = if (layer != null) index.denseIdOf(layer.id) else -1,
            hasLayer = layer != null,
        )
    }

    /**
     * UCB1 exploration bonus in `[0.0, 100.0]`, strictly gated by `ruleScore >= 75.0`.
     */
    fun computeNoveltyBonus(
        ruleScore: Double,
        topBottomWearCount: Int,
        totalLoggedWears: Int,
        alpha: Double = DEFAULT_UCB1_ALPHA,
        beta: Double = DEFAULT_UCB1_BETA,
    ): Double {
        if (ruleScore < UNTRIED_RULE_FLOOR) return 0.0
        val nTotal = maxOf(0, totalLoggedWears).toDouble()
        val pairCount = maxOf(0, topBottomWearCount).toDouble()
        val ucb = alpha * sqrt(ln(nTotal + 1.0) / (1.0 + pairCount))
        val untriedBoost = if (topBottomWearCount == 0) beta else 0.0
        return (ucb + untriedBoost).coerceIn(0.0, 100.0)
    }

    /**
     * Cold-start to mature ensemble schedule (Doc 04 Section 5.3):
     * - [ScoringMode.RULES_ONLY]: returns [ruleScore] unchanged (1:1 Phase 0 parity).
     * - [ScoringMode.HYBRID_TASTE]:
     *   - Without `neuralScore`: interpolates smoothly from `0.85*R + 0.15*Nov` (`<10` wears)
     *     to `0.65*R + 0.35*Pers` (`>=30` wears).
     *   - With `neuralScore`: interpolates smoothly from `0.60*R + 0.30*N + 0.10*Nov` (`<10` wears)
     *     to `0.35*R + 0.30*N + 0.35*Pers` (`>=30` wears).
     */
    fun blendScores(
        ruleScore: Double,
        personalScore: Double,
        noveltyScore: Double,
        neuralScore: Double? = null,
        totalLoggedWears: Int = 0,
        mode: ScoringMode = ScoringMode.HYBRID_TASTE,
    ): Double {
        if (mode == ScoringMode.RULES_ONLY) {
            return ruleScore
        }
        val t = ((totalLoggedWears - 10).coerceIn(0, 20)) / 20.0
        return if (neuralScore == null) {
            val wRules = 0.85 * (1.0 - t) + 0.65 * t
            val wPersonal = 0.35 * t
            val wNovelty = 0.15 * (1.0 - t)
            (wRules * ruleScore + wPersonal * personalScore + wNovelty * noveltyScore)
                .coerceIn(0.0, 100.0)
        } else {
            val wRules = 0.60 * (1.0 - t) + 0.35 * t
            val wNeural = 0.30
            val wPersonal = 0.35 * t
            val wNovelty = 0.10 * (1.0 - t)
            (wRules * ruleScore + wNeural * neuralScore + wPersonal * personalScore + wNovelty * noveltyScore)
                .coerceIn(0.0, 100.0)
        }
    }

    /**
     * Applies "Wore This" updates to the pairwise taste graph:
     * all pairs in the outfit receive `+0.25` affinity (clamped `[-2.0, +2.0]`) and `pairWearCount + 1`.
     */
    fun recordWoreThis(
        edges: List<PairEdge>,
        outfit: OutfitCandidate,
        nowEpochMs: Long,
    ): List<PairEdge> = recordWoreThis(
        edges = edges,
        topId = outfit.top.id,
        bottomId = outfit.bottom.id,
        footwearId = outfit.footwear.id,
        layerId = outfit.layer?.id,
        nowEpochMs = nowEpochMs,
    )

    fun recordWoreThis(
        edges: List<PairEdge>,
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        nowEpochMs: Long,
    ): List<PairEdge> {
        val map = edges.toCanonicalMutableMap()
        val ids = if (layerId != null) {
            arrayOf(topId, bottomId, footwearId, layerId)
        } else {
            arrayOf(topId, bottomId, footwearId)
        }
        for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                val key = PairEdge.canonicalKey(ids[i], ids[j])
                val existing = map[key]
                val nextAffinity = ((existing?.affinityScore ?: 0.0) + WORE_AFFINITY_DELTA)
                    .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                map[key] = PairEdge(
                    itemAId = key.first,
                    itemBId = key.second,
                    affinityScore = nextAffinity,
                    pairWearCount = (existing?.pairWearCount ?: 0) + 1,
                    vetoed = existing?.vetoed ?: false,
                    updatedAtEpochMs = nowEpochMs,
                )
            }
        }
        return map.values.toList()
    }

    /**
     * Increments `wearsSinceWash` and `totalWears` for each garment in [outfit], triggering a
     * 5-day cooldown when `wearLimit > 0 && wearsSinceWash >= stockCount * wearLimit`.
     */
    fun applyWoreThisToGarments(
        garments: List<Garment>,
        outfit: OutfitCandidate,
        nowEpochMs: Long,
    ): List<Garment> {
        val wornIds = HashSet<String>(4).apply {
            add(outfit.top.id)
            add(outfit.bottom.id)
            add(outfit.footwear.id)
            outfit.layer?.let { add(it.id) }
        }
        return garments.map { g ->
            if (g.id in wornIds) applyWearToGarment(g, nowEpochMs) else g
        }
    }

    /** Applies a single wear event to [garment], triggering 5-day cooldown if capacity is reached. */
    fun applyWearToGarment(garment: Garment, nowEpochMs: Long): Garment {
        val nextWearsSinceWash = garment.wearsSinceWash + 1
        val triggersCooldown = garment.wearLimit > 0 &&
            nextWearsSinceWash >= garment.stockCount * garment.wearLimit
        val nextCooldown = if (triggersCooldown) {
            nowEpochMs + FIVE_DAYS_MS
        } else {
            garment.cooldownUntilEpochMs
        }
        return garment.copy(
            wearsSinceWash = nextWearsSinceWash,
            totalWears = garment.totalWears + 1,
            cooldownUntilEpochMs = nextCooldown,
        )
    }

    /**
     * Applies "Swap One Piece" penalty (`-0.35`, clamped) to all pairs touching [swappedSlot];
     * remaining kept pairs stay untouched by default (or receive [keptPairBonus] if positive).
     */
    fun recordSwapOnePiece(
        edges: List<PairEdge>,
        outfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        nowEpochMs: Long,
        keptPairBonus: Double = 0.0,
    ): List<PairEdge> = recordSwapOnePiece(
        edges = edges,
        topId = outfit.top.id,
        bottomId = outfit.bottom.id,
        footwearId = outfit.footwear.id,
        layerId = outfit.layer?.id,
        swappedSlot = swappedSlot,
        nowEpochMs = nowEpochMs,
        keptPairBonus = keptPairBonus,
    )

    fun recordSwapOnePiece(
        edges: List<PairEdge>,
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        swappedSlot: GarmentSlot,
        nowEpochMs: Long,
        keptPairBonus: Double = 0.0,
    ): List<PairEdge> {
        val rejectedId = when (swappedSlot) {
            GarmentSlot.TOP -> topId
            GarmentSlot.BOTTOM -> bottomId
            GarmentSlot.FOOTWEAR -> footwearId
            GarmentSlot.LAYER -> layerId ?: return edges
        }
        val map = edges.toCanonicalMutableMap()
        val ids = if (layerId != null) {
            arrayOf(topId, bottomId, footwearId, layerId)
        } else {
            arrayOf(topId, bottomId, footwearId)
        }
        for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                val id1 = ids[i]
                val id2 = ids[j]
                val touchesRejected = id1 == rejectedId || id2 == rejectedId
                val delta = when {
                    touchesRejected -> SWAP_AFFINITY_DELTA
                    keptPairBonus != 0.0 -> keptPairBonus
                    else -> continue
                }
                val key = PairEdge.canonicalKey(id1, id2)
                val existing = map[key]
                val nextAffinity = ((existing?.affinityScore ?: 0.0) + delta)
                    .coerceIn(PairEdge.MIN_AFFINITY, PairEdge.MAX_AFFINITY)
                map[key] = PairEdge(
                    itemAId = key.first,
                    itemBId = key.second,
                    affinityScore = nextAffinity,
                    pairWearCount = existing?.pairWearCount ?: 0,
                    vetoed = existing?.vetoed ?: false,
                    updatedAtEpochMs = nowEpochMs,
                )
            }
        }
        return map.values.toList()
    }

    /**
     * Permanently marks two garments as "Never Pair" (`vetoed = true`).
     */
    fun recordNeverPair(
        edges: List<PairEdge>,
        itemId1: String,
        itemId2: String,
        nowEpochMs: Long,
    ): List<PairEdge> {
        val key = PairEdge.canonicalKey(itemId1, itemId2)
        val map = edges.toCanonicalMutableMap()
        val existing = map[key]
        map[key] = PairEdge(
            itemAId = key.first,
            itemBId = key.second,
            affinityScore = existing?.affinityScore ?: 0.0,
            pairWearCount = existing?.pairWearCount ?: 0,
            vetoed = true,
            updatedAtEpochMs = nowEpochMs,
        )
        return map.values.toList()
    }

    /** Global "Did Laundry" reset clearing cooldowns and `wearsSinceWash` across all garments. */
    fun markDidLaundry(garments: List<Garment>): List<Garment> =
        garments.map(::markCleanNow)

    /** Per-item "Clean Now" reset clearing laundry cooldown and wash counter. */
    fun markCleanNow(garment: Garment): Garment =
        garment.copy(
            wearsSinceWash = 0,
            cooldownUntilEpochMs = 0L,
            inLaundry = false,
            isAvailable = true,
        )

    private fun List<PairEdge>.toCanonicalMutableMap(): LinkedHashMap<Pair<String, String>, PairEdge> {
        val map = LinkedHashMap<Pair<String, String>, PairEdge>(size + 8)
        for (edge in this) {
            map[edge.itemAId to edge.itemBId] = edge
        }
        return map
    }
}
