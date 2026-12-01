package com.fitfolio.core.model

/**
 * Lightweight outfit tuple passed synchronously into [NeuralCompatibilityScorer].
 */
data class NeuralOutfitTuple(
    val top: Garment,
    val bottom: Garment,
    val footwear: Garment,
    val layer: Garment? = null,
) {
    fun garments(): List<Garment> = if (layer != null) {
        listOf(top, bottom, footwear, layer)
    } else {
        listOf(top, bottom, footwear)
    }
}

/**
 * Stage 3 VICTOR[MTL] compatibility regression (`neuralScore` in `[0.0, 100.0]`)
 * and per-slot Mismatching Item Detection probabilities (`p_i` in `[0.0, 1.0]`).
 */
data class NeuralOutfitPrediction(
    val neuralScore: Double,
    val slotMismatchProbs: Map<GarmentSlot, Double> = emptyMap(),
    val modelLoaded: Boolean = true,
) {
    init {
        require(neuralScore.isFinite() && neuralScore in 0.0..100.0) {
            "neuralScore must be in [0.0, 100.0], got $neuralScore"
        }
        for ((slot, prob) in slotMismatchProbs) {
            require(prob.isFinite() && prob in 0.0..1.0) {
                "Mismatch probability for $slot must be in [0.0, 1.0], got $prob"
            }
        }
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
