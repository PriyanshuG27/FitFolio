package com.fitfolio.core.ml.neural

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin adapter bridging `:core:model`'s synchronous [NeuralCompatibilityScorer] port
 * to [VictorHeadBackend] (LiteRT 2.4.0 `CompiledModel` on cached 768-dim fp16 garment embeddings).
 * Handles missing models, missing embeddings, and dimension mismatches cleanly by returning `null`.
 */
@Singleton
class LiteRtVictorCompatibilityScorer @Inject constructor(
    private val backend: VictorHeadBackend,
) : NeuralCompatibilityScorer {

    override val isModelLoaded: Boolean
        get() = backend.isLoaded

    override fun scoreOutfit(
        outfit: NeuralOutfitTuple,
        embeddingsByGarmentId: Map<String, GarmentEmbedding>,
    ): NeuralOutfitPrediction? {
        if (!backend.isLoaded) return null
        val dim = backend.expectedEmbeddingDim
        if (dim != Float16Codec.EMBEDDING_DIMENSIONS) return null

        val topVec = decodeIfValid(embeddingsByGarmentId[outfit.top.id], dim) ?: return null
        val bottomVec = decodeIfValid(embeddingsByGarmentId[outfit.bottom.id], dim) ?: return null
        val footwearVec = decodeIfValid(embeddingsByGarmentId[outfit.footwear.id], dim) ?: return null
        val layerVec = outfit.layer?.let { layer ->
            decodeIfValid(embeddingsByGarmentId[layer.id], dim) ?: return null
        }
        val isOnePiece = outfit.top.slot == GarmentSlot.ONE_PIECE || outfit.bottom.slot == GarmentSlot.ONE_PIECE

        return runInference(
            topVec = topVec,
            bottomVec = bottomVec,
            footwearVec = footwearVec,
            layerVec = layerVec,
            isOnePiece = isOnePiece,
            dim = dim,
        )
    }

    override fun scoreOutfits(
        outfits: List<NeuralOutfitTuple>,
        embeddingsByGarmentId: Map<String, GarmentEmbedding>,
    ): List<NeuralOutfitPrediction?> {
        if (outfits.isEmpty()) return emptyList()
        if (!backend.isLoaded || backend.expectedEmbeddingDim != Float16Codec.EMBEDDING_DIMENSIONS) {
            return List(outfits.size) { null }
        }
        val dim = backend.expectedEmbeddingDim
        val decodedCache = HashMap<String, FloatArray?>(embeddingsByGarmentId.size)

        fun resolve(garmentId: String): FloatArray? =
            decodedCache.getOrPut(garmentId) {
                decodeIfValid(embeddingsByGarmentId[garmentId], dim)
            }

        return outfits.map { tuple ->
            val topVec = resolve(tuple.top.id) ?: return@map null
            val bottomVec = resolve(tuple.bottom.id) ?: return@map null
            val footwearVec = resolve(tuple.footwear.id) ?: return@map null
            val layerVec = tuple.layer?.let { layer ->
                resolve(layer.id) ?: return@map null
            }
            val isOnePiece = tuple.top.slot == GarmentSlot.ONE_PIECE || tuple.bottom.slot == GarmentSlot.ONE_PIECE
            runInference(
                topVec = topVec,
                bottomVec = bottomVec,
                footwearVec = footwearVec,
                layerVec = layerVec,
                isOnePiece = isOnePiece,
                dim = dim,
            )
        }
    }

    private fun runInference(
        topVec: FloatArray,
        bottomVec: FloatArray,
        footwearVec: FloatArray,
        layerVec: FloatArray?,
        isOnePiece: Boolean,
        dim: Int,
    ): NeuralOutfitPrediction? {
        val slotEmbeddings = FloatArray(NUM_SLOTS * dim)
        System.arraycopy(topVec, 0, slotEmbeddings, 0, dim)
        System.arraycopy(bottomVec, 0, slotEmbeddings, dim, dim)
        System.arraycopy(footwearVec, 0, slotEmbeddings, dim * 2, dim)
        if (layerVec != null) {
            System.arraycopy(layerVec, 0, slotEmbeddings, dim * 3, dim)
        }

        val slotMask = floatArrayOf(
            1.0f,
            1.0f,
            1.0f,
            if (layerVec != null) 1.0f else 0.0f,
        )
        val raw = backend.infer(slotEmbeddings, slotMask) ?: return null
        if (!raw.compatScore.isFinite() || raw.mismatchProbs.size < NUM_SLOTS) return null

        val score = raw.compatScore.toDouble().coerceIn(0.0, 100.0)
        val mismatchMap = if (isOnePiece) {
            val onePieceProb = maxOf(
                sanitizeProb(raw.mismatchProbs[0]),
                sanitizeProb(raw.mismatchProbs[1]),
            )
            linkedMapOf(
                GarmentSlot.ONE_PIECE to onePieceProb,
                GarmentSlot.FOOTWEAR to sanitizeProb(raw.mismatchProbs[2]),
            )
        } else {
            linkedMapOf(
                GarmentSlot.TOP to sanitizeProb(raw.mismatchProbs[0]),
                GarmentSlot.BOTTOM to sanitizeProb(raw.mismatchProbs[1]),
                GarmentSlot.FOOTWEAR to sanitizeProb(raw.mismatchProbs[2]),
            )
        }
        if (layerVec != null) {
            mismatchMap[GarmentSlot.LAYER] = sanitizeProb(raw.mismatchProbs[3])
        }
        return NeuralOutfitPrediction(
            neuralScore = score,
            slotMismatchProbs = mismatchMap,
            modelLoaded = true,
        )
    }

    private fun decodeIfValid(embedding: GarmentEmbedding?, expectedDim: Int): FloatArray? {
        val rawBytes = embedding?.vectorFp16 ?: return null
        if (rawBytes.size != expectedDim * 2) return null
        val decoded = runCatching { Float16Codec.decode(rawBytes) }.getOrNull() ?: return null
        if (decoded.size != expectedDim) return null
        for (v in decoded) {
            if (!v.isFinite()) return null
        }
        return Float16Codec.l2Normalize(decoded)
    }

    private fun sanitizeProb(prob: Float): Double =
        if (prob.isFinite()) prob.toDouble().coerceIn(0.0, 1.0) else 0.0

    companion object {
        private const val NUM_SLOTS = 4
    }
}
