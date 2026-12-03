package com.fitfolio.core.model

/**
 * Context parameters passed into the deterministic & hybrid scoring engine.
 */
data class ScoringContext(
    val lane: OccasionLane,
    val weather: WeatherContext = WeatherContext(),
    val nowEpochMs: Long = 0L,
    val accessoryAccent: ColorBucket? = null,
    val faceModifiers: Map<ColorBucket, Double> = emptyMap(),
    val pairEdges: List<PairEdge> = emptyList(),
    val totalLoggedWears: Int = 0,
    val mode: ScoringMode = ScoringMode.HYBRID_TASTE,
    val embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    val preferenceFeedbackCount: Int = 0,
    val banditState: UserTasteModelState? = null,
) {
    init {
        require(totalLoggedWears >= 0) { "totalLoggedWears must be >= 0, got $totalLoggedWears" }
        require(preferenceFeedbackCount >= 0) { "preferenceFeedbackCount must be >= 0, got $preferenceFeedbackCount" }
    }

    companion object {
        /** Convenience builder accepting [UserColorProfile] entries directly from persistence. */
        fun fromProfiles(
            lane: OccasionLane,
            weather: WeatherContext = WeatherContext(),
            nowEpochMs: Long = 0L,
            accessoryAccent: ColorBucket? = null,
            profiles: List<UserColorProfile> = emptyList(),
            pairEdges: List<PairEdge> = emptyList(),
            totalLoggedWears: Int = 0,
            mode: ScoringMode = ScoringMode.HYBRID_TASTE,
            embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
            preferenceFeedbackCount: Int = 0,
            banditState: UserTasteModelState? = null,
        ): ScoringContext = ScoringContext(
            lane = lane,
            weather = weather,
            nowEpochMs = nowEpochMs,
            accessoryAccent = accessoryAccent,
            faceModifiers = profiles.associate { it.colorBucket to it.faceModifier },
            pairEdges = pairEdges,
            totalLoggedWears = totalLoggedWears,
            mode = mode,
            embeddingsByGarmentId = embeddingsByGarmentId,
            preferenceFeedbackCount = preferenceFeedbackCount,
            banditState = banditState,
        )
    }
}

/**
 * UCB1 Untried Match radar metadata attached to each [OutfitCandidate].
 */
data class UntriedMatchMetadata(
    val isUntried: Boolean,
    val pairWearCount: Int = 0,
    val noveltyBonus: Double = 0.0,
    val reason: String? = null,
)

/**
 * Phase 3 mismatch diagnosis metadata produced when Stage 3 VICTOR[MTL] MID head flags
 * an outlier slot (`p_i > 0.65`), optionally carrying top-2 instant swap garment IDs.
 */
data class WeakestPieceDiagnosis(
    val slot: GarmentSlot,
    val mismatchProbability: Double,
    val message: String,
    val suggestedSwapIds: List<String> = emptyList(),
) {
    init {
        require(mismatchProbability in 0.0..1.0) {
            "mismatchProbability must be in [0.0, 1.0], got $mismatchProbability"
        }
    }
}

/**
 * Evaluated outfit candidate with full component breakdown.
 * Supports either `(top, bottom, footwear, layer?, accessory?)` or
 * `(onePiece, footwear, layer?, accessory?)` exclusively.
 */
data class OutfitCandidate(
    val top: Garment? = null,
    val bottom: Garment? = null,
    val footwear: Garment,
    val layer: Garment? = null,
    val onePiece: Garment? = null,
    val accessory: Garment? = null,
    val score: Double,
    val ruleScore: Double,
    val colorScore: Double,
    val silhouetteScore: Double,
    val footwearScore: Double,
    val faceScore: Double,
    val personalScore: Double = 50.0,
    val noveltyBonus: Double = 0.0,
    val neuralScore: Double? = null,
    val untriedMatch: UntriedMatchMetadata,
    val weakestPieceDiagnosis: WeakestPieceDiagnosis? = null,
) {
    init {
        val isStandard = onePiece == null && top != null && bottom != null
        val isSinglePiece = onePiece != null && top == null && bottom == null
        require(isStandard || isSinglePiece) {
            "OutfitCandidate must specify either (top, bottom) or (onePiece) exclusively"
        }
        top?.let {
            require(it.slot == GarmentSlot.TOP) { "top must have slot TOP, got ${it.slot}" }
        }
        bottom?.let {
            require(it.slot == GarmentSlot.BOTTOM) { "bottom must have slot BOTTOM, got ${it.slot}" }
        }
        onePiece?.let {
            require(it.slot == GarmentSlot.ONE_PIECE) { "onePiece must have slot ONE_PIECE, got ${it.slot}" }
        }
        require(footwear.slot == GarmentSlot.FOOTWEAR) {
            "footwear must have slot FOOTWEAR, got ${footwear.slot}"
        }
        layer?.let {
            require(it.slot == GarmentSlot.LAYER) { "layer must have slot LAYER, got ${it.slot}" }
        }
        accessory?.let {
            require(it.slot == GarmentSlot.ACCESSORY) { "accessory must have slot ACCESSORY, got ${it.slot}" }
        }
    }

    val isOnePiece: Boolean
        get() = onePiece != null

    val isUntriedMatch: Boolean
        get() = untriedMatch.isUntried

    fun slotGarment(slot: GarmentSlot): Garment? = when (slot) {
        GarmentSlot.TOP -> top
        GarmentSlot.BOTTOM -> bottom
        GarmentSlot.FOOTWEAR -> footwear
        GarmentSlot.LAYER -> layer
        GarmentSlot.ONE_PIECE -> onePiece
        GarmentSlot.ACCESSORY -> accessory
    }

    fun label(): String = if (onePiece != null) {
        listOfNotNull(onePiece, layer, footwear, accessory).joinToString(" + ") { it.name }
    } else {
        listOfNotNull(top, layer, bottom, footwear, accessory).joinToString(" + ") { it.name }
    }

    fun garments(): List<Garment> = listOfNotNull(onePiece, top, bottom, footwear, layer, accessory)
}

/**
 * Telemetry and Stage 1 veto histogram produced by an exhaustive outfit generation pass.
 */
data class GenerationStats(
    val totalCandidates: Int,
    val passed: Int,
    val vetoCounts: Map<VetoReason, Int>,
    val elapsedNanos: Long = 0L,
) {
    val elapsedMs: Double
        get() = elapsedNanos / 1_000_000.0
}

/**
 * Ranked outfit list paired with generation telemetry.
 */
data class GenerationResult(
    val outfits: List<OutfitCandidate>,
    val stats: GenerationStats,
)

/**
 * Request to solve completions for 1..N locked garments (at most one per slot).
 */
data class LockItemRequest(
    val lockedGarments: List<Garment>,
    val context: ScoringContext,
    val topK: Int = 15,
    val diverse: Boolean = true,
    val excludeGarmentIds: Set<String> = emptySet(),
    val ignoreLockedItemCooldown: Boolean = false,
    val ignoreAllCooldowns: Boolean = false,
) {
    init {
        require(lockedGarments.isNotEmpty()) { "At least 1 garment must be locked" }
        val distinctSlots = HashSet<GarmentSlot>(lockedGarments.size)
        for (garment in lockedGarments) {
            require(distinctSlots.add(garment.slot)) {
                "Cannot lock multiple garments in the same slot: ${garment.slot}"
            }
        }
        require(topK >= 0) { "topK must be >= 0, got $topK" }
    }
}

/**
 * Completions returned by the Lock-One-Item solver.
 */
data class LockItemResult(
    val outfits: List<OutfitCandidate>,
    val stats: GenerationStats,
    val lockedGarmentIds: Set<String>,
)
