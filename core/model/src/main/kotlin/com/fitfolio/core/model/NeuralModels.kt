package com.fitfolio.core.model

/**
 * Canonical 6-token slot ordering consumed by Set-Aware `OutfitTransformerLite`.
 */
enum class OutfitTransformerSlot(val index: Int) {
    CLS_OUTFIT(0),
    TOP_OR_ONEPIECE(1),
    BOTTOM(2),
    FOOTWEAR(3),
    LAYER(4),
    ACCESSORY(5),
    ;

    companion object {
        const val TOKEN_COUNT: Int = 6
        const val DEFAULT_EMBEDDING_DIM: Int = 768
    }
}

/**
 * Lightweight outfit tuple passed synchronously into [NeuralCompatibilityScorer].
 * For one-piece outfits (`isOnePiece == true`), [top] carries the one-piece garment and
 * [bottom] may mirror it for legacy 4-slot VICTOR fallback while 6-token `OutfitTransformerLite`
 * masks [OutfitTransformerSlot.BOTTOM] cleanly via [OutfitTransformerInput.fromTuple].
 */
data class NeuralOutfitTuple(
    val top: Garment,
    val bottom: Garment,
    val footwear: Garment,
    val layer: Garment? = null,
    val accessory: Garment? = null,
    val isOnePiece: Boolean = false,
) {
    fun garments(): List<Garment> = if (isOnePiece) {
        listOfNotNull(top, footwear, layer, accessory)
    } else {
        listOfNotNull(top, bottom, footwear, layer, accessory)
    }
}

/**
 * 6-token set-aware input contract for `OutfitTransformerLite`:
 * `[CLS_OUTFIT, TOP_OR_ONEPIECE, BOTTOM, FOOTWEAR, LAYER, ACCESSORY]`.
 */
data class OutfitTransformerInput(
    val tokens: List<FloatArray>,
    val slotMask: BooleanArray,
    val isOnePiece: Boolean,
) {
    init {
        require(tokens.size == TOKEN_COUNT) {
            "OutfitTransformerInput requires $TOKEN_COUNT tokens, got ${tokens.size}"
        }
        require(slotMask.size == TOKEN_COUNT) {
            "OutfitTransformerInput requires $TOKEN_COUNT slotMask entries, got ${slotMask.size}"
        }
        val expectedDim = tokens.first().size
        require(expectedDim > 0) { "Token embedding dimension must be > 0" }
        for (i in tokens.indices) {
            require(tokens[i].size == expectedDim) {
                "All token vectors must share dimension $expectedDim, token $i had ${tokens[i].size}"
            }
        }
        require(slotMask[OutfitTransformerSlot.CLS_OUTFIT.index]) {
            "CLS_OUTFIT slot mask must be true"
        }
        require(slotMask[OutfitTransformerSlot.TOP_OR_ONEPIECE.index]) {
            "TOP_OR_ONEPIECE slot mask must be true"
        }
        require(slotMask[OutfitTransformerSlot.BOTTOM.index] == !isOnePiece) {
            "BOTTOM slot mask must be ${!isOnePiece} when isOnePiece=$isOnePiece"
        }
        require(slotMask[OutfitTransformerSlot.FOOTWEAR.index]) {
            "FOOTWEAR slot mask must be true"
        }
    }

    val embeddingDim: Int
        get() = tokens.first().size

    /** Converts [slotMask] into float32 (`1.0f` / `0.0f`) tensor format for LiteRT inference. */
    fun floatSlotMask(): FloatArray =
        FloatArray(slotMask.size) { index -> if (slotMask[index]) 1.0f else 0.0f }

    /** Flattens the `[6, D]` token list into a contiguous row-major `FloatArray` of size `6 * D`. */
    fun flattenTokens(): FloatArray {
        val dim = embeddingDim
        val out = FloatArray(tokens.size * dim)
        for (i in tokens.indices) {
            tokens[i].copyInto(out, destinationOffset = i * dim)
        }
        return out
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutfitTransformerInput) return false
        if (isOnePiece != other.isOnePiece) return false
        if (!slotMask.contentEquals(other.slotMask)) return false
        if (tokens.size != other.tokens.size) return false
        for (i in tokens.indices) {
            if (!tokens[i].contentEquals(other.tokens[i])) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = 1
        for (token in tokens) {
            result = 31 * result + token.contentHashCode()
        }
        result = 31 * result + slotMask.contentHashCode()
        result = 31 * result + isOnePiece.hashCode()
        return result
    }

    companion object {
        const val TOKEN_COUNT: Int = OutfitTransformerSlot.TOKEN_COUNT
        const val DEFAULT_EMBEDDING_DIM: Int = OutfitTransformerSlot.DEFAULT_EMBEDDING_DIM

        /**
         * Builds a 6-token [OutfitTransformerInput] from [tuple] with zero-filled token buffers
         * and exact slot masking (`BOTTOM` masked out when `tuple.isOnePiece == true`,
         * `LAYER`/`ACCESSORY` masked by presence).
         */
        fun fromTuple(
            tuple: NeuralOutfitTuple,
            dim: Int = DEFAULT_EMBEDDING_DIM,
        ): OutfitTransformerInput = fromTuple(
            tuple = tuple,
            embeddingsById = emptyMap(),
            dim = dim,
        )

        /**
         * Builds a 6-token [OutfitTransformerInput] from [tuple] and pre-decoded garment vectors
         * keyed by `Garment.id`, enforcing exact slot masking and zeroing inactive slots.
         */
        fun fromTuple(
            tuple: NeuralOutfitTuple,
            embeddingsById: Map<String, FloatArray>,
            dim: Int = DEFAULT_EMBEDDING_DIM,
        ): OutfitTransformerInput {
            require(dim > 0) { "OutfitTransformerInput dim must be > 0, got $dim" }
            return fromSlotVectors(
                topVec = embeddingsById[tuple.top.id],
                bottomVec = if (tuple.isOnePiece) null else embeddingsById[tuple.bottom.id],
                footwearVec = embeddingsById[tuple.footwear.id],
                layerVec = tuple.layer?.let { embeddingsById[it.id] },
                accessoryVec = tuple.accessory?.let { embeddingsById[it.id] },
                hasLayer = tuple.layer != null,
                hasAccessory = tuple.accessory != null,
                isOnePiece = tuple.isOnePiece,
                dim = dim,
            )
        }

        /**
         * Zero-lookup builder from pre-resolved slot vectors for hot-path inference adapters.
         */
        fun fromSlotVectors(
            topVec: FloatArray?,
            bottomVec: FloatArray?,
            footwearVec: FloatArray?,
            layerVec: FloatArray? = null,
            accessoryVec: FloatArray? = null,
            hasLayer: Boolean = layerVec != null,
            hasAccessory: Boolean = accessoryVec != null,
            isOnePiece: Boolean = false,
            dim: Int = topVec?.size ?: footwearVec?.size ?: DEFAULT_EMBEDDING_DIM,
        ): OutfitTransformerInput {
            require(dim > 0) { "OutfitTransformerInput dim must be > 0, got $dim" }
            fun copyOrZero(vec: FloatArray?, slot: OutfitTransformerSlot): FloatArray {
                if (vec == null) return FloatArray(dim)
                require(vec.size == dim) {
                    "Expected $dim-dim embedding for ${slot.name}, got ${vec.size}"
                }
                return vec.copyOf()
            }

            val tokens = listOf(
                FloatArray(dim),
                copyOrZero(topVec, OutfitTransformerSlot.TOP_OR_ONEPIECE),
                if (isOnePiece) FloatArray(dim) else copyOrZero(bottomVec, OutfitTransformerSlot.BOTTOM),
                copyOrZero(footwearVec, OutfitTransformerSlot.FOOTWEAR),
                if (hasLayer) copyOrZero(layerVec, OutfitTransformerSlot.LAYER) else FloatArray(dim),
                if (hasAccessory) copyOrZero(accessoryVec, OutfitTransformerSlot.ACCESSORY) else FloatArray(dim),
            )
            val mask = booleanArrayOf(
                true,
                true,
                !isOnePiece,
                true,
                hasLayer,
                hasAccessory,
            )
            return OutfitTransformerInput(
                tokens = tokens,
                slotMask = mask,
                isOnePiece = isOnePiece,
            )
        }
    }
}

/**
 * Stage 3 VICTOR[MTL] / `OutfitTransformerLite` compatibility regression (`neuralScore` in `[0.0, 100.0]`)
 * and per-slot Mismatching Item Detection probabilities (`p_i` in `[0.0, 1.0]`).
 */
data class NeuralOutfitPrediction(
    val neuralScore: Double,
    val slotMismatchProbs: Map<GarmentSlot, Double> = emptyMap(),
    val modelLoaded: Boolean = true,
    val modelArchitecture: String = DEFAULT_MODEL_ARCHITECTURE,
) {
    init {
        require(neuralScore.isFinite() && neuralScore in 0.0..100.0) {
            "neuralScore must be in [0.0, 100.0], got $neuralScore"
        }
        require(modelArchitecture.isNotBlank()) {
            "modelArchitecture must not be blank"
        }
        for ((slot, prob) in slotMismatchProbs) {
            require(prob.isFinite() && prob in 0.0..1.0) {
                "Mismatch probability for $slot must be in [0.0, 1.0], got $prob"
            }
        }
    }

    companion object {
        const val DEFAULT_MODEL_ARCHITECTURE: String = "victor_mtl_v1"
        const val TRANSFORMER_LITE_ARCHITECTURE: String = "outfit_transformer_lite_v1"
    }
}

typealias NeuralPrediction = NeuralOutfitPrediction

/**
 * Pure-Kotlin Stage 3 neural compatibility & mismatch detection port.
 * Implementations live in `:core:ml` (LiteRT 2.4.0 `CompiledModel`), keeping `:core:scoring`
 * free of Android and native runtime dependencies.
 */
interface NeuralCompatibilityScorer {
    val isModelLoaded: Boolean
        get() = true

    /**
     * Scores a single outfit tuple synchronously.
     * Returns `null` when the model is unloaded or required garment embeddings are unavailable.
     */
    fun scoreOutfit(
        outfit: NeuralOutfitTuple,
        embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    ): NeuralOutfitPrediction?

    /**
     * Convenience overload scoring an outfit tuple specified by slots.
     */
    fun scoreOutfit(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    ): NeuralOutfitPrediction? = scoreOutfit(
        outfit = NeuralOutfitTuple(top = top, bottom = bottom, footwear = footwear, layer = layer),
        embeddingsByGarmentId = embeddingsByGarmentId,
    )

    /**
     * Batch-scores [outfits] in order. Each element is `null` if unscorable or model unloaded.
     */
    fun scoreOutfits(
        outfits: List<NeuralOutfitTuple>,
        embeddingsByGarmentId: Map<String, GarmentEmbedding> = emptyMap(),
    ): List<NeuralOutfitPrediction?> = outfits.map { scoreOutfit(it, embeddingsByGarmentId) }
}
