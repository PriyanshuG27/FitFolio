package com.fitfolio.core.scoring

import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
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
    const val RATING_PAIR_SCALE: Double = 0.30
    const val SWAP_AFFINITY_DELTA: Double = -0.35
    const val SWAP_BETTER_AFFINITY_DELTA: Double = 0.45
    const val SWAP_BETTER_KEPT_BONUS: Double = 0.15
    const val SWAP_CONFIRMED_REJECT_DELTA: Double = -0.25
    const val SWAP_ORIGINAL_RESTORE_DELTA: Double = 0.70
    const val SWAP_REJECTED_CANDIDATE_DELTA: Double = -0.35
    const val UNTRIED_RULE_FLOOR: Double = 75.0
    const val DEFAULT_UCB1_ALPHA: Double = 25.0
    const val DEFAULT_UCB1_BETA: Double = 40.0
    const val MAX_NEURAL_WEIGHT: Double = 0.30

    /**
     * Converts rated edge count in the pairwise taste graph into a smooth cold-start ramp signal
     * so swap ratings ("Looks Better" / "Original Better") immediately personalize recommendations
     * even before 10 wears are logged.
     */
    fun estimatePreferenceFeedbackCount(edges: List<PairEdge>): Int {
        val ratedEdges = edges.count { kotlin.math.abs(it.affinityScore) > 1e-6 || it.pairWearCount > 0 }
        return (ratedEdges * 3).coerceAtMost(30)
    }

    /**
     * Computes `S_personal` in `[0.0, 100.0]` from the average `affinityScore` across all
     * garment pairs in the candidate outfit.
     */
    internal fun computePersonalScore(
        edgeIndex: PairEdgeIndex,
        topDenseId: Int,
        bottomDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        hasLayer: Boolean,
        accessoryDenseId: Int = -1,
        hasAccessory: Boolean = false,
    ): Double = computePersonalScoreUnified(
        edgeIndex = edgeIndex,
        primaryDenseId = topDenseId,
        bottomDenseId = bottomDenseId,
        hasBottom = true,
        footwearDenseId = footwearDenseId,
        layerDenseId = layerDenseId,
        hasLayer = hasLayer,
        accessoryDenseId = accessoryDenseId,
        hasAccessory = hasAccessory,
    )

    internal fun computePersonalScoreOnePiece(
        edgeIndex: PairEdgeIndex,
        onePieceDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        hasLayer: Boolean,
        accessoryDenseId: Int = -1,
        hasAccessory: Boolean = false,
    ): Double = computePersonalScoreUnified(
        edgeIndex = edgeIndex,
        primaryDenseId = onePieceDenseId,
        bottomDenseId = -1,
        hasBottom = false,
        footwearDenseId = footwearDenseId,
        layerDenseId = layerDenseId,
        hasLayer = hasLayer,
        accessoryDenseId = accessoryDenseId,
        hasAccessory = hasAccessory,
    )

    private fun computePersonalScoreUnified(
        edgeIndex: PairEdgeIndex,
        primaryDenseId: Int,
        bottomDenseId: Int,
        hasBottom: Boolean,
        footwearDenseId: Int,
        layerDenseId: Int,
        hasLayer: Boolean,
        accessoryDenseId: Int,
        hasAccessory: Boolean,
    ): Double {
        if (edgeIndex.isEmpty) return 50.0

        var sum = edgeIndex.affinityAt(edgeIndex.findEdgeSlot(primaryDenseId, footwearDenseId))
        var pairCount = 1.0

        if (hasBottom) {
            sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(primaryDenseId, bottomDenseId)) +
                edgeIndex.affinityAt(edgeIndex.findEdgeSlot(bottomDenseId, footwearDenseId))
            pairCount += 2.0
        }

        if (hasLayer) {
            sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(primaryDenseId, layerDenseId)) +
                edgeIndex.affinityAt(edgeIndex.findEdgeSlot(footwearDenseId, layerDenseId))
            pairCount += 2.0
            if (hasBottom) {
                sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(bottomDenseId, layerDenseId))
                pairCount += 1.0
            }
        }

        if (hasAccessory) {
            sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(primaryDenseId, accessoryDenseId)) +
                edgeIndex.affinityAt(edgeIndex.findEdgeSlot(footwearDenseId, accessoryDenseId))
            pairCount += 2.0
            if (hasBottom) {
                sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(bottomDenseId, accessoryDenseId))
                pairCount += 1.0
            }
            if (hasLayer) {
                sum += edgeIndex.affinityAt(edgeIndex.findEdgeSlot(layerDenseId, accessoryDenseId))
                pairCount += 1.0
            }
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

    fun computePersonalScore(
        outfit: OutfitCandidate,
        pairEdges: List<PairEdge>,
    ): Double {
        if (pairEdges.isEmpty()) return 50.0
        val index = PairEdgeIndex.build(pairEdges)
        val accessory = outfit.accessory
        val onePiece = outfit.onePiece
        return if (onePiece != null) {
            computePersonalScoreOnePiece(
                edgeIndex = index,
                onePieceDenseId = index.denseIdOf(onePiece.id),
                footwearDenseId = index.denseIdOf(outfit.footwear.id),
                layerDenseId = outfit.layer?.let { index.denseIdOf(it.id) } ?: -1,
                hasLayer = outfit.layer != null,
                accessoryDenseId = accessory?.let { index.denseIdOf(it.id) } ?: -1,
                hasAccessory = accessory != null,
            )
        } else {
            computePersonalScore(
                edgeIndex = index,
                topDenseId = index.denseIdOf(requireNotNull(outfit.top).id),
                bottomDenseId = index.denseIdOf(requireNotNull(outfit.bottom).id),
                footwearDenseId = index.denseIdOf(outfit.footwear.id),
                layerDenseId = outfit.layer?.let { index.denseIdOf(it.id) } ?: -1,
                hasLayer = outfit.layer != null,
                accessoryDenseId = accessory?.let { index.denseIdOf(it.id) } ?: -1,
                hasAccessory = accessory != null,
            )
        }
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
     * Blends pairwise graph score [pairScore] with generalized LinUCB [banditScore]
     * using `beta = min(0.60, banditUpdateCount / 25.0 * 0.60)`.
     * Returns [pairScore] unchanged when [banditScore] is null/non-finite or [banditUpdateCount] <= 0.
     */
    fun blendPersonalScore(
        pairScore: Double,
        banditScore: Double?,
        banditUpdateCount: Int,
    ): Double {
        val safePair = if (pairScore.isFinite()) pairScore.coerceIn(0.0, 100.0) else 50.0
        val beta = PersonalTasteBandit.banditPersonalWeight(banditUpdateCount)
        if (beta <= 0.0 || banditScore == null || !banditScore.isFinite()) {
            return safePair
        }
        val safeBandit = banditScore.coerceIn(0.0, 100.0)
        return ((1.0 - beta) * safePair + beta * safeBandit).coerceIn(0.0, 100.0)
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
        val clampedNeural = neuralScore?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
        return if (clampedNeural == null) {
            val wRules = 0.85 * (1.0 - t) + 0.65 * t
            val wPersonal = 0.35 * t
            val wNovelty = 0.15 * (1.0 - t)
            (wRules * ruleScore + wPersonal * personalScore + wNovelty * noveltyScore)
                .coerceIn(0.0, 100.0)
        } else {
            val wRules = 0.60 * (1.0 - t) + 0.35 * t
            val wNeural = MAX_NEURAL_WEIGHT
            val wPersonal = 0.35 * t
            val wNovelty = 0.10 * (1.0 - t)
            (wRules * ruleScore + wNeural * clampedNeural + wPersonal * personalScore + wNovelty * noveltyScore)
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
    ): List<PairEdge> = recordWoreIds(
        edges = edges,
        ids = outfit.garments().map { it.id }.distinct(),
        nowEpochMs = nowEpochMs,
    )

    fun recordWoreThis(
        edges: List<PairEdge>,
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        nowEpochMs: Long,
    ): List<PairEdge> = recordWoreIds(
        edges = edges,
        ids = listOfNotNull(topId, bottomId, footwearId, layerId).distinct(),
        nowEpochMs = nowEpochMs,
    )

    fun recordWoreOutfit(
        edges: List<PairEdge>,
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        nowEpochMs: Long,
    ): List<PairEdge> = recordWoreIds(
        edges = edges,
        ids = (listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds).distinct(),
        nowEpochMs = nowEpochMs,
    )

    private fun recordWoreIds(
        edges: List<PairEdge>,
        ids: List<String>,
        nowEpochMs: Long,
    ): List<PairEdge> {
        val map = edges.toCanonicalMutableMap()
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
     * Applies an explicit Home tap-rating (without laundry or wear-count side effects) to all
     * distinct garment pairs in [outfit], adding `RATING_PAIR_SCALE * reward` (`0.30 * reward`,
     * clamped to `[-2.0, +2.0]`) while leaving `pairWearCount` and `vetoed` unchanged.
     */
    fun recordOutfitRating(
        edges: List<PairEdge>,
        outfit: OutfitCandidate,
        reward: Double,
        nowEpochMs: Long,
    ): List<PairEdge> = recordOutfitRatingIds(
        edges = edges,
        ids = outfit.garments().map { it.id }.distinct(),
        reward = reward,
        nowEpochMs = nowEpochMs,
    )

    fun recordOutfitRating(
        edges: List<PairEdge>,
        outfit: OutfitCandidate,
        rating: OutfitRatingLevel,
        nowEpochMs: Long,
    ): List<PairEdge> = recordOutfitRating(
        edges = edges,
        outfit = outfit,
        reward = rating.reward,
        nowEpochMs = nowEpochMs,
    )

    fun recordOutfitRating(
        edges: List<PairEdge>,
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        rating: OutfitRatingLevel,
        nowEpochMs: Long,
    ): List<PairEdge> = recordOutfitRating(
        edges = edges,
        topId = topId,
        bottomId = bottomId,
        footwearId = footwearId,
        layerId = layerId,
        reward = rating.reward,
        nowEpochMs = nowEpochMs,
    )

    fun recordOutfitRating(
        edges: List<PairEdge>,
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String? = null,
        reward: Double,
        nowEpochMs: Long,
    ): List<PairEdge> = recordOutfitRatingIds(
        edges = edges,
        ids = listOfNotNull(topId, bottomId, footwearId, layerId).distinct(),
        reward = reward,
        nowEpochMs = nowEpochMs,
    )

    fun recordOutfitRatingFull(
        edges: List<PairEdge>,
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        reward: Double,
        nowEpochMs: Long,
    ): List<PairEdge> = recordOutfitRatingIds(
        edges = edges,
        ids = (listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds).distinct(),
        reward = reward,
        nowEpochMs = nowEpochMs,
    )

    private fun recordOutfitRatingIds(
        edges: List<PairEdge>,
        ids: List<String>,
        reward: Double,
        nowEpochMs: Long,
    ): List<PairEdge> {
        require(reward.isFinite() && reward in PersonalTasteBandit.MIN_REWARD..PersonalTasteBandit.MAX_REWARD) {
            "reward must be finite and in [${PersonalTasteBandit.MIN_REWARD}, ${PersonalTasteBandit.MAX_REWARD}], got $reward"
        }
        val delta = RATING_PAIR_SCALE * reward
        val map = edges.toCanonicalMutableMap()
        for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                val key = PairEdge.canonicalKey(ids[i], ids[j])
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
     * Increments `wearsSinceWash` and `totalWears` for each garment in [outfit], triggering a
     * 5-day cooldown when `wearLimit > 0 && wearsSinceWash >= stockCount * wearLimit`.
     */
    fun applyWoreThisToGarments(
        garments: List<Garment>,
        outfit: OutfitCandidate,
        nowEpochMs: Long,
    ): List<Garment> {
        val outfitGarments = outfit.garments()
        val wornIds = HashSet<String>(outfitGarments.size * 2)
        for (piece in outfitGarments) {
            wornIds.add(piece.id)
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
    ): List<PairEdge> {
        val rejectedId = outfit.slotGarment(swappedSlot)?.id ?: return edges
        val ids = outfit.garments().map { it.id }.distinct()
        return recordSwapIds(
            edges = edges,
            ids = ids,
            rejectedId = rejectedId,
            nowEpochMs = nowEpochMs,
            keptPairBonus = keptPairBonus,
        )
    }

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
            GarmentSlot.ONE_PIECE, GarmentSlot.ACCESSORY -> return edges
        }
        return recordSwapIds(
            edges = edges,
            ids = listOfNotNull(topId, bottomId, footwearId, layerId).distinct(),
            rejectedId = rejectedId,
            nowEpochMs = nowEpochMs,
            keptPairBonus = keptPairBonus,
        )
    }

    fun recordSwapOutfitPiece(
        edges: List<PairEdge>,
        topId: String? = null,
        bottomId: String? = null,
        onePieceId: String? = null,
        footwearId: String,
        layerId: String? = null,
        accessoryIds: List<String> = emptyList(),
        swappedSlot: GarmentSlot,
        nowEpochMs: Long,
        keptPairBonus: Double = 0.0,
    ): List<PairEdge> {
        val rejectedId = when (swappedSlot) {
            GarmentSlot.TOP -> topId
            GarmentSlot.BOTTOM -> bottomId
            GarmentSlot.ONE_PIECE -> onePieceId
            GarmentSlot.FOOTWEAR -> footwearId
            GarmentSlot.LAYER -> layerId
            GarmentSlot.ACCESSORY -> accessoryIds.firstOrNull()
        } ?: return edges
        return recordSwapIds(
            edges = edges,
            ids = (listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds).distinct(),
            rejectedId = rejectedId,
            nowEpochMs = nowEpochMs,
            keptPairBonus = keptPairBonus,
        )
    }

    private fun recordSwapIds(
        edges: List<PairEdge>,
        ids: List<String>,
        rejectedId: String,
        nowEpochMs: Long,
        keptPairBonus: Double,
    ): List<PairEdge> {
        val map = edges.toCanonicalMutableMap()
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
     * Applies user comparison rating after swapping a piece (`Looks Better` vs `Original Better`):
     * - [preferSwapped] == `true`: boosts all swapped outfit pairs (`+0.45` new slot, `+0.15` kept)
     *   and reinforces rejection on the replaced slot's pairings (`-0.25`).
     * - [preferSwapped] == `false`: restores the original slot's pairings (`+0.70`, recovering initial
     *   `-0.35` penalty plus `+0.35` net bonus) and downweights the tried replacement pairs (`-0.35`).
     */
    fun recordSwapPreference(
        edges: List<PairEdge>,
        originalOutfit: OutfitCandidate,
        swappedOutfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        preferSwapped: Boolean,
        nowEpochMs: Long,
    ): List<PairEdge> = recordSwapPreferenceIds(
        edges = edges,
        origIds = originalOutfit.garments().map { it.id }.distinct(),
        swapIds = swappedOutfit.garments().map { it.id }.distinct(),
        origSlotId = originalOutfit.slotGarment(swappedSlot)?.id,
        swapSlotId = swappedOutfit.slotGarment(swappedSlot)?.id,
        preferSwapped = preferSwapped,
        nowEpochMs = nowEpochMs,
    )

    fun recordSwapPreference(
        edges: List<PairEdge>,
        originalTopId: String,
        originalBottomId: String,
        originalFootwearId: String,
        originalLayerId: String? = null,
        swappedTopId: String,
        swappedBottomId: String,
        swappedFootwearId: String,
        swappedLayerId: String? = null,
        swappedSlot: GarmentSlot,
        preferSwapped: Boolean,
        nowEpochMs: Long,
    ): List<PairEdge> = recordSwapPreferenceIds(
        edges = edges,
        origIds = listOfNotNull(originalTopId, originalBottomId, originalFootwearId, originalLayerId).distinct(),
        swapIds = listOfNotNull(swappedTopId, swappedBottomId, swappedFootwearId, swappedLayerId).distinct(),
        origSlotId = slotItemId(originalTopId, originalBottomId, originalFootwearId, originalLayerId, swappedSlot),
        swapSlotId = slotItemId(swappedTopId, swappedBottomId, swappedFootwearId, swappedLayerId, swappedSlot),
        preferSwapped = preferSwapped,
        nowEpochMs = nowEpochMs,
    )

    private fun recordSwapPreferenceIds(
        edges: List<PairEdge>,
        origIds: List<String>,
        swapIds: List<String>,
        origSlotId: String?,
        swapSlotId: String?,
        preferSwapped: Boolean,
        nowEpochMs: Long,
    ): List<PairEdge> {
        val deltaByKey = LinkedHashMap<Pair<String, String>, Double>()
        if (preferSwapped) {
            for (i in swapIds.indices) {
                for (j in i + 1 until swapIds.size) {
                    val a = swapIds[i]
                    val b = swapIds[j]
                    val delta = if (a == swapSlotId || b == swapSlotId) {
                        SWAP_BETTER_AFFINITY_DELTA
                    } else {
                        SWAP_BETTER_KEPT_BONUS
                    }
                    val key = PairEdge.canonicalKey(a, b)
                    deltaByKey[key] = (deltaByKey[key] ?: 0.0) + delta
                }
            }
            if (origSlotId != null && origSlotId != swapSlotId) {
                for (i in origIds.indices) {
                    for (j in i + 1 until origIds.size) {
                        val a = origIds[i]
                        val b = origIds[j]
                        if (a == origSlotId || b == origSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_CONFIRMED_REJECT_DELTA
                        }
                    }
                }
            }
        } else {
            if (origSlotId != null) {
                for (i in origIds.indices) {
                    for (j in i + 1 until origIds.size) {
                        val a = origIds[i]
                        val b = origIds[j]
                        if (a == origSlotId || b == origSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_ORIGINAL_RESTORE_DELTA
                        }
                    }
                }
            }
            if (swapSlotId != null && swapSlotId != origSlotId) {
                for (i in swapIds.indices) {
                    for (j in i + 1 until swapIds.size) {
                        val a = swapIds[i]
                        val b = swapIds[j]
                        if (a == swapSlotId || b == swapSlotId) {
                            val key = PairEdge.canonicalKey(a, b)
                            deltaByKey[key] = (deltaByKey[key] ?: 0.0) + SWAP_REJECTED_CANDIDATE_DELTA
                        }
                    }
                }
            }
        }

        val map = edges.toCanonicalMutableMap()
        for ((key, delta) in deltaByKey) {
            if (delta == 0.0) continue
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
        return map.values.toList()
    }

    private fun slotItemId(
        topId: String,
        bottomId: String,
        footwearId: String,
        layerId: String?,
        slot: GarmentSlot,
    ): String? = when (slot) {
        GarmentSlot.TOP -> topId
        GarmentSlot.BOTTOM -> bottomId
        GarmentSlot.FOOTWEAR -> footwearId
        GarmentSlot.LAYER -> layerId
        GarmentSlot.ONE_PIECE, GarmentSlot.ACCESSORY -> null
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
