package com.fitfolio.core.model

/**
 * Undirected edge in the local pairwise taste graph (`item_pair_graph`).
 * Always canonically ordered with `itemAId < itemBId`.
 */
data class PairEdge(
    val itemAId: String,
    val itemBId: String,
    val affinityScore: Double = 0.0,
    val pairWearCount: Int = 0,
    val vetoed: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
) {
    init {
        require(itemAId.isNotBlank() && itemBId.isNotBlank()) { "Pair ids must not be blank" }
        require(itemAId != itemBId) { "PairEdge cannot connect a garment to itself: $itemAId" }
        require(itemAId < itemBId) { "PairEdge requires canonical ordering itemAId < itemBId ($itemAId, $itemBId)" }
        require(affinityScore in MIN_AFFINITY..MAX_AFFINITY) {
            "affinityScore must be in [$MIN_AFFINITY, $MAX_AFFINITY], got $affinityScore"
        }
        require(pairWearCount >= 0) { "pairWearCount must be >= 0, got $pairWearCount" }
    }

    companion object {
        const val MIN_AFFINITY = -2.0
        const val MAX_AFFINITY = 2.0

        /** Returns the canonical lexicographical `(min, max)` pair key. */
        fun canonicalKey(id1: String, id2: String): Pair<String, String> {
            require(id1.isNotBlank() && id2.isNotBlank()) { "Pair ids must not be blank" }
            require(id1 != id2) { "Cannot form pair key for identical id: $id1" }
            return if (id1 < id2) id1 to id2 else id2 to id1
        }

        /** Constructs a canonically ordered [PairEdge], clamping [affinityScore] to `[-2.0, +2.0]`. */
        fun of(
            id1: String,
            id2: String,
            affinityScore: Double = 0.0,
            pairWearCount: Int = 0,
            vetoed: Boolean = false,
            updatedAtEpochMs: Long = 0L,
        ): PairEdge {
            val (a, b) = canonicalKey(id1, id2)
            return PairEdge(
                itemAId = a,
                itemBId = b,
                affinityScore = affinityScore.coerceIn(MIN_AFFINITY, MAX_AFFINITY),
                pairWearCount = pairWearCount,
                vetoed = vetoed,
                updatedAtEpochMs = updatedAtEpochMs,
            )
        }
    }
}

/**
 * Per-color-bucket facial undertone modifier applied to face-adjacent tops and outer layers.
 */
data class UserColorProfile(
    val colorBucket: ColorBucket,
    val faceModifier: Double = 0.0,
    val source: ColorProfileSource = ColorProfileSource.AUTO_SCAN,
) {
    init {
        require(faceModifier in -1.0..1.0) { "faceModifier must be in [-1.0, 1.0], got $faceModifier" }
    }
}

/**
 * Historical user outfit feedback event (`outfit_logs` table).
 * Supports either `(topId, bottomId)` or `(onePieceId)` exclusively alongside `footwearId`,
 * optional `layerId`, and optional `accessoryIds`.
 */
data class OutfitLog(
    val id: String,
    val topId: String? = null,
    val bottomId: String? = null,
    val footwearId: String,
    val layerId: String? = null,
    val onePieceId: String? = null,
    val accessoryIds: List<String> = emptyList(),
    val lane: OccasionLane,
    val tempC: Double? = null,
    val action: OutfitAction,
    val swappedSlot: GarmentSlot? = null,
    val ruleScore: Double? = null,
    val neuralScore: Double? = null,
    val personalScore: Double? = null,
    val loggedAtEpochMs: Long = 0L,
    val ratingValue: Double? = null,
) {
    val isOnePiece: Boolean
        get() = onePieceId != null

    init {
        require(id.isNotBlank()) { "OutfitLog id must not be blank" }
        require(footwearId.isNotBlank()) { "OutfitLog footwearId must not be blank" }
        val hasStandard = onePieceId == null && !topId.isNullOrBlank() && !bottomId.isNullOrBlank()
        val hasOnePiece = !onePieceId.isNullOrBlank() && topId == null && bottomId == null
        require(hasStandard || hasOnePiece) {
            "OutfitLog must specify either (topId, bottomId) or (onePieceId) exclusively"
        }
        if (layerId != null) {
            require(layerId.isNotBlank()) { "OutfitLog layerId must not be blank when provided" }
        }
        for (accId in accessoryIds) {
            require(accId.isNotBlank()) { "OutfitLog accessoryIds must not contain blank ids" }
        }
        if (ratingValue != null) {
            require(ratingValue.isFinite() && ratingValue in -1.0..1.0) {
                "OutfitLog ratingValue must be finite and in [-1.0, 1.0], got $ratingValue"
            }
        }
    }

    fun garmentIds(): List<String> =
        listOfNotNull(onePieceId, topId, bottomId, footwearId, layerId) + accessoryIds
}

/**
 * Local weather snapshot (`weather_cache` table).
 * [precipProb] is percentage `0.0..100.0` (matching Stage 1 `rain_prob > 50.0`).
 */
data class WeatherContext(
    val tempC: Double = 21.0,
    val apparentTempC: Double = tempC,
    val precipProb: Double = 0.0,
    val humidity: Double = 50.0,
    val fetchedAtEpochMs: Long = 0L,
) {
    val rainProbPercent: Double
        get() = precipProb

    val humidityPercent: Double
        get() = humidity

    init {
        require(precipProb in 0.0..100.0) { "precipProb must be in 0..100, got $precipProb" }
        require(humidity in 0.0..100.0) { "humidity must be in 0..100, got $humidity" }
    }
}

/**
 * Saved trip packing list (`trip_packs` table).
 */
data class TripPack(
    val id: String,
    val title: String,
    val days: Int,
    val targetTempC: Double,
    val garmentIds: List<String>,
    val createdAtEpochMs: Long = 0L,
) {
    init {
        require(id.isNotBlank()) { "TripPack id must not be blank" }
        require(days >= 1) { "TripPack days must be >= 1, got $days" }
    }
}

/**
 * Per-user on-device LinUCB contextual bandit state (`user_taste_model` table).
 */
data class UserTasteModelState(
    val weights: FloatArray,
    val covInv: FloatArray,
    val updateCount: Int = 0,
) {
    init {
        require(weights.size == FEATURE_DIM) {
            "weights size must be $FEATURE_DIM, got ${weights.size}"
        }
        require(covInv.size == FEATURE_DIM * FEATURE_DIM) {
            "covInv size must be ${FEATURE_DIM * FEATURE_DIM}, got ${covInv.size}"
        }
        require(updateCount >= 0) {
            "updateCount must be >= 0, got $updateCount"
        }
        for (value in weights) {
            require(value.isFinite()) { "weights must contain only finite values, found $value" }
        }
        for (value in covInv) {
            require(value.isFinite()) { "covInv must contain only finite values, found $value" }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UserTasteModelState) return false
        return updateCount == other.updateCount &&
            weights.contentEquals(other.weights) &&
            covInv.contentEquals(other.covInv)
    }

    override fun hashCode(): Int {
        var result = weights.contentHashCode()
        result = 31 * result + covInv.contentHashCode()
        result = 31 * result + updateCount
        return result
    }

    companion object {
        const val FEATURE_DIM: Int = 48
        const val DEFAULT_LAMBDA: Double = 1.0

        fun initial(lambda: Double = DEFAULT_LAMBDA): UserTasteModelState {
            require(lambda.isFinite() && lambda > 0.0) {
                "lambda must be finite and > 0.0, got $lambda"
            }
            val invDiag = (1.0 / lambda).toFloat()
            val covInv = FloatArray(FEATURE_DIM * FEATURE_DIM)
            for (i in 0 until FEATURE_DIM) {
                covInv[i * FEATURE_DIM + i] = invDiag
            }
            return UserTasteModelState(
                weights = FloatArray(FEATURE_DIM),
                covInv = covInv,
                updateCount = 0,
            )
        }
    }
}
