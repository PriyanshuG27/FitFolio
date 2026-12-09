package com.fitfolio.core.ml.neural

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OutfitTransformerInput
import com.fitfolio.core.model.OutfitTransformerSlot
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin adapter bridging `:core:model`'s synchronous [NeuralCompatibilityScorer] port
 * to [VictorHeadBackend]. Supports both 6-token `OutfitTransformerLite`
 * (`modelArchitecture = "outfit_transformer_lite_v1"`, including `ACCESSORY` & `isOnePiece`)
 * and legacy 4-slot `victor_mtl_head.tflite` (`"victor_mtl_v1"`).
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

        val isOnePiece = outfit.isOnePiece ||
            outfit.top.slot == GarmentSlot.ONE_PIECE ||
            outfit.bottom.slot == GarmentSlot.ONE_PIECE
        val topVec = decodeIfValid(embeddingsByGarmentId[outfit.top.id], dim) ?: return null
        val bottomVec = if (isOnePiece) {
            null
        } else {
            decodeIfValid(embeddingsByGarmentId[outfit.bottom.id], dim) ?: return null
        }
        val footwearVec = decodeIfValid(embeddingsByGarmentId[outfit.footwear.id], dim) ?: return null
        val layerVec = outfit.layer?.let { layer ->
            decodeIfValid(embeddingsByGarmentId[layer.id], dim) ?: return null
        }
        val accessoryVec = if (backend.isTransformerLite) {
            outfit.accessory?.let { acc ->
                decodeIfValid(embeddingsByGarmentId[acc.id], dim) ?: return null
            }
        } else {
            null
        }

        return if (backend.isTransformerLite) {
            val decodedById = HashMap<String, FloatArray>(6)
            decodedById[outfit.top.id] = topVec
            if (!isOnePiece && bottomVec != null) {
                decodedById[outfit.bottom.id] = bottomVec
            }
            decodedById[outfit.footwear.id] = footwearVec
            if (outfit.layer != null && layerVec != null) {
                decodedById[outfit.layer!!.id] = layerVec
            }
            if (outfit.accessory != null && accessoryVec != null) {
                decodedById[outfit.accessory!!.id] = accessoryVec
            }
            runTransformerInference(
                outfit = outfit,
                decodedById = decodedById,
                dim = dim,
            )
        } else {
            val legacyBottomVec = if (isOnePiece) {
                decodeIfValid(embeddingsByGarmentId[outfit.bottom.id], dim) ?: return null
            } else {
                bottomVec ?: return null
            }
            runLegacyInference(
                topVec = topVec,
                bottomVec = legacyBottomVec,
                footwearVec = footwearVec,
                layerVec = layerVec,
                isOnePiece = isOnePiece,
                dim = dim,
            )
        }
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
        val transformerActive = backend.isTransformerLite

        fun resolve(garmentId: String): FloatArray? =
            decodedCache.getOrPut(garmentId) {
                decodeIfValid(embeddingsByGarmentId[garmentId], dim)
            }

        return outfits.map { tuple ->
            val isOnePiece = tuple.isOnePiece ||
                tuple.top.slot == GarmentSlot.ONE_PIECE ||
                tuple.bottom.slot == GarmentSlot.ONE_PIECE
            val topVec = resolve(tuple.top.id) ?: return@map null
            val bottomVec = if (isOnePiece && transformerActive) {
                null
            } else {
                resolve(tuple.bottom.id) ?: return@map null
            }
            val footwearVec = resolve(tuple.footwear.id) ?: return@map null
            val layerVec = tuple.layer?.let { layer ->
                resolve(layer.id) ?: return@map null
            }
            val accessoryVec = if (transformerActive) {
                tuple.accessory?.let { acc ->
                    resolve(acc.id) ?: return@map null
                }
            } else {
                null
            }

            if (transformerActive) {
                val perOutfit = HashMap<String, FloatArray>(6)
                perOutfit[tuple.top.id] = topVec
                if (!isOnePiece && bottomVec != null) {
                    perOutfit[tuple.bottom.id] = bottomVec
                }
                perOutfit[tuple.footwear.id] = footwearVec
                if (tuple.layer != null && layerVec != null) {
                    perOutfit[tuple.layer!!.id] = layerVec
                }
                if (tuple.accessory != null && accessoryVec != null) {
                    perOutfit[tuple.accessory!!.id] = accessoryVec
                }
                runTransformerInference(
                    outfit = tuple,
                    decodedById = perOutfit,
                    dim = dim,
                )
            } else {
                runLegacyInference(
                    topVec = topVec,
                    bottomVec = bottomVec ?: return@map null,
                    footwearVec = footwearVec,
                    layerVec = layerVec,
                    isOnePiece = isOnePiece,
                    dim = dim,
                )
            }
        }
    }

    private fun runTransformerInference(
        outfit: NeuralOutfitTuple,
        decodedById: Map<String, FloatArray>,
        dim: Int,
    ): NeuralOutfitPrediction? {
        val transformerInput = OutfitTransformerInput.fromTuple(
            tuple = outfit,
            embeddingsById = decodedById,
            dim = dim,
        )
        val flatEmbeddings = FloatArray(OutfitTransformerSlot.TOKEN_COUNT * dim)
        for (i in 0 until OutfitTransformerSlot.TOKEN_COUNT) {
            System.arraycopy(transformerInput.tokens[i], 0, flatEmbeddings, i * dim, dim)
        }
        val floatMask = FloatArray(OutfitTransformerSlot.TOKEN_COUNT) { idx ->
            if (transformerInput.slotMask[idx]) 1.0f else 0.0f
        }
        val raw = backend.inferTransformer(
            slotEmbeddings = flatEmbeddings,
            slotMask = floatMask,
            isOnePiece = transformerInput.isOnePiece,
        ) ?: return null
        if (!raw.compatScore.isFinite() || raw.mismatchProbs.size < OutfitTransformerSlot.TOKEN_COUNT) {
            return null
        }

        val score = raw.compatScore.toDouble().coerceIn(0.0, 100.0)
        val topIdx = OutfitTransformerSlot.TOP_OR_ONEPIECE.index
        val bottomIdx = OutfitTransformerSlot.BOTTOM.index
        val footIdx = OutfitTransformerSlot.FOOTWEAR.index
        val layerIdx = OutfitTransformerSlot.LAYER.index
        val accIdx = OutfitTransformerSlot.ACCESSORY.index

        val mismatchMap = if (transformerInput.isOnePiece) {
            linkedMapOf(
                GarmentSlot.ONE_PIECE to sanitizeProb(raw.mismatchProbs[topIdx]),
                GarmentSlot.FOOTWEAR to sanitizeProb(raw.mismatchProbs[footIdx]),
            )
        } else {
            linkedMapOf(
                GarmentSlot.TOP to sanitizeProb(raw.mismatchProbs[topIdx]),
                GarmentSlot.BOTTOM to sanitizeProb(raw.mismatchProbs[bottomIdx]),
                GarmentSlot.FOOTWEAR to sanitizeProb(raw.mismatchProbs[footIdx]),
            )
        }
        if (outfit.layer != null) {
            mismatchMap[GarmentSlot.LAYER] = sanitizeProb(raw.mismatchProbs[layerIdx])
        }
        if (outfit.accessory != null) {
            mismatchMap[GarmentSlot.ACCESSORY] = sanitizeProb(raw.mismatchProbs[accIdx])
        }

        return NeuralOutfitPrediction(
            neuralScore = score,
            slotMismatchProbs = mismatchMap,
            modelLoaded = true,
            modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
        )
    }

    private fun runLegacyInference(
        topVec: FloatArray,
        bottomVec: FloatArray,
        footwearVec: FloatArray,
        layerVec: FloatArray?,
        isOnePiece: Boolean,
        dim: Int,
    ): NeuralOutfitPrediction? {
        val slotEmbeddings = FloatArray(LEGACY_NUM_SLOTS * dim)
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
        if (!raw.compatScore.isFinite() || raw.mismatchProbs.size < LEGACY_NUM_SLOTS) return null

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
            modelArchitecture = NeuralOutfitPrediction.DEFAULT_MODEL_ARCHITECTURE,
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
        private const val LEGACY_NUM_SLOTS = 4
    }
}
