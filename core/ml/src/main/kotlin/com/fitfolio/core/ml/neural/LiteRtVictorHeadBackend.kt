package com.fitfolio.core.ml.neural

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.segmentation.LiteRtLumenCutoutBackend
import com.fitfolio.core.model.OutfitTransformerSlot
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import com.google.ai.edge.litert.TensorType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * LiteRT 2.4 `CompiledModel` runner supporting both 6-token `OutfitTransformerLite`
 * (`outfit_transformer_lite.tflite`) and legacy 4-slot `victor_mtl_head.tflite`.
 * Attempts `Accelerator.NPU -> Accelerator.GPU -> Accelerator.CPU` sequential fallback,
 * auto-detects tensor layout dimensions from the loaded FlatBuffer signature, and safely
 * degrades if native `litert_jni` or assets are unavailable.
 */
@Singleton
class LiteRtVictorHeadBackend private constructor(
    private val assetLoader: (() -> CompiledModel)?,
    private val filePathOverride: File?,
    override val expectedEmbeddingDim: Int = Float16Codec.EMBEDDING_DIMENSIONS,
) : VictorHeadBackend {

    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        assetLoader = {
            val assets = context.applicationContext.assets
            val assetName = resolveAvailableAssetName(assets)
            LiteRtLumenCutoutBackend.openWithAcceleratorFallback { accelerator ->
                val options = when (accelerator) {
                    Accelerator.CPU -> CompiledModel.Options.CPU
                    else -> CompiledModel.Options(accelerator)
                }
                CompiledModel.create(assets, assetName, options)
            }
        },
        filePathOverride = null,
        expectedEmbeddingDim = Float16Codec.EMBEDDING_DIMENSIONS,
    )

    internal constructor(
        modelFile: File,
        expectedEmbeddingDim: Int = Float16Codec.EMBEDDING_DIMENSIONS,
    ) : this(
        assetLoader = null,
        filePathOverride = modelFile,
        expectedEmbeddingDim = expectedEmbeddingDim,
    )

    private val lock = Any()

    @Volatile
    private var initAttempted: Boolean = false

    @Volatile
    private var model: CompiledModel? = null

    @Volatile
    private var transformerMode: Boolean = false

    private val inputBuffers = LinkedHashMap<String, TensorBuffer>()
    private val outputBuffers = LinkedHashMap<String, TensorBuffer>()

    override val isLoaded: Boolean
        get() {
            ensureInitialized()
            return model != null
        }

    override val isTransformerLite: Boolean
        get() {
            ensureInitialized()
            return transformerMode
        }

    override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput? {
        ensureInitialized()
        if (transformerMode) {
            if (slotEmbeddings.size == TRANSFORMER_NUM_TOKENS * expectedEmbeddingDim &&
                slotMask.size == TRANSFORMER_NUM_TOKENS
            ) {
                return inferTransformer(slotEmbeddings, slotMask, isOnePiece = slotMask[2] < 0.5f)
            }
            if (slotEmbeddings.size != LEGACY_NUM_SLOTS * expectedEmbeddingDim ||
                slotMask.size != LEGACY_NUM_SLOTS
            ) {
                return null
            }
            // Adapt legacy 4-slot flat buffers into 6-token CLS layout seamlessly when needed.
            val expandedEmb = FloatArray(TRANSFORMER_NUM_TOKENS * expectedEmbeddingDim)
            System.arraycopy(slotEmbeddings, 0, expandedEmb, expectedEmbeddingDim, LEGACY_NUM_SLOTS * expectedEmbeddingDim)
            val expandedMask = floatArrayOf(1f, slotMask[0], slotMask[1], slotMask[2], slotMask[3], 0f)
            val raw = inferTransformer(expandedEmb, expandedMask, isOnePiece = false) ?: return null
            return if (raw.mismatchProbs.size >= TRANSFORMER_NUM_TOKENS) {
                VictorRawOutput(
                    compatScore = raw.compatScore,
                    mismatchProbs = raw.mismatchProbs.copyOfRange(1, 1 + LEGACY_NUM_SLOTS),
                )
            } else {
                raw
            }
        }

        if (slotEmbeddings.size != LEGACY_NUM_SLOTS * expectedEmbeddingDim || slotMask.size != LEGACY_NUM_SLOTS) {
            return null
        }
        if (!allFinite(slotEmbeddings) || !allFinite(slotMask)) return null

        synchronized(lock) {
            val activeModel = model ?: return null
            val embBuf = inputBuffers[INPUT_EMBEDDINGS_NAME] ?: return null
            val maskBuf = inputBuffers[INPUT_MASK_NAME] ?: return null
            val compatBuf = outputBuffers[OUTPUT_COMPAT_NAME] ?: return null
            val midBuf = outputBuffers[OUTPUT_MISMATCH_NAME] ?: return null
            return try {
                embBuf.writeFloat(slotEmbeddings)
                maskBuf.writeFloat(slotMask)
                activeModel.run(inputBuffers, outputBuffers, SIGNATURE_KEY)

                val compatArr = compatBuf.readFloat()
                val mismatchArr = midBuf.readFloat()
                if (compatArr.isEmpty() || mismatchArr.size < LEGACY_NUM_SLOTS) return null
                val rawCompat = compatArr[0]
                if (!rawCompat.isFinite()) return null
                for (i in 0 until LEGACY_NUM_SLOTS) {
                    if (!mismatchArr[i].isFinite()) return null
                }
                VictorRawOutput(
                    compatScore = rawCompat,
                    mismatchProbs = mismatchArr.copyOf(LEGACY_NUM_SLOTS),
                )
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun inferTransformer(
        slotEmbeddings: FloatArray,
        slotMask: FloatArray,
        isOnePiece: Boolean,
    ): VictorRawOutput? {
        if (slotEmbeddings.size != TRANSFORMER_NUM_TOKENS * expectedEmbeddingDim ||
            slotMask.size != TRANSFORMER_NUM_TOKENS
        ) {
            return null
        }
        if (!allFinite(slotEmbeddings) || !allFinite(slotMask)) return null

        ensureInitialized()
        synchronized(lock) {
            val activeModel = model ?: return null
            if (!transformerMode) return null
            val embBuf = inputBuffers[INPUT_EMBEDDINGS_NAME] ?: return null
            val maskBuf = inputBuffers[INPUT_MASK_NAME] ?: return null
            val onePieceBuf = inputBuffers[INPUT_IS_ONE_PIECE_NAME] ?: return null
            val compatBuf = outputBuffers[OUTPUT_COMPAT_NAME] ?: return null
            val midBuf = outputBuffers[OUTPUT_MISMATCH_NAME] ?: return null
            return try {
                embBuf.writeFloat(slotEmbeddings)
                maskBuf.writeFloat(slotMask)
                onePieceBuf.writeFloat(floatArrayOf(if (isOnePiece) 1.0f else 0.0f))
                activeModel.run(inputBuffers, outputBuffers, SIGNATURE_KEY)

                val compatArr = compatBuf.readFloat()
                val mismatchArr = midBuf.readFloat()
                if (compatArr.isEmpty() || mismatchArr.size < TRANSFORMER_NUM_TOKENS) return null
                val rawCompat = compatArr[0]
                if (!rawCompat.isFinite()) return null
                for (i in 0 until TRANSFORMER_NUM_TOKENS) {
                    if (!mismatchArr[i].isFinite()) return null
                }
                VictorRawOutput(
                    compatScore = rawCompat,
                    mismatchProbs = mismatchArr.copyOf(TRANSFORMER_NUM_TOKENS),
                )
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            releaseHandlesLocked()
            initAttempted = false
            transformerMode = false
        }
    }

    private fun ensureInitialized() {
        if (initAttempted) return
        synchronized(lock) {
            if (initAttempted) return
            initAttempted = true
            var createdModel: CompiledModel? = null
            try {
                createdModel = when {
                    filePathOverride != null -> {
                        if (!filePathOverride.isFile) return
                        LiteRtLumenCutoutBackend.openWithAcceleratorFallback { accelerator ->
                            val options = when (accelerator) {
                                Accelerator.CPU -> CompiledModel.Options.CPU
                                else -> CompiledModel.Options(accelerator)
                            }
                            CompiledModel.create(filePathOverride.absolutePath, options)
                        }
                    }
                    assetLoader != null -> assetLoader.invoke()
                    else -> null
                } ?: return

                val embType = createdModel.getInputTensorType(INPUT_EMBEDDINGS_NAME, SIGNATURE_KEY)
                val maskType = createdModel.getInputTensorType(INPUT_MASK_NAME, SIGNATURE_KEY)
                val compatType = createdModel.getOutputTensorType(OUTPUT_COMPAT_NAME, SIGNATURE_KEY)
                val midType = createdModel.getOutputTensorType(OUTPUT_MISMATCH_NAME, SIGNATURE_KEY)

                val embDims = embType.layout?.dimensions
                val maskDims = maskType.layout?.dimensions
                val compatDims = compatType.layout?.dimensions
                val midDims = midType.layout?.dimensions

                val isSixTokenTransformer = embType.elementType == TensorType.ElementType.FLOAT &&
                    embDims == listOf(1, TRANSFORMER_NUM_TOKENS, expectedEmbeddingDim) &&
                    maskType.elementType == TensorType.ElementType.FLOAT &&
                    maskDims == listOf(1, TRANSFORMER_NUM_TOKENS) &&
                    compatType.elementType == TensorType.ElementType.FLOAT &&
                    compatDims == listOf(1, 1) &&
                    midType.elementType == TensorType.ElementType.FLOAT &&
                    midDims == listOf(1, TRANSFORMER_NUM_TOKENS) &&
                    runCatching {
                        val onePieceType = createdModel.getInputTensorType(INPUT_IS_ONE_PIECE_NAME, SIGNATURE_KEY)
                        onePieceType.elementType == TensorType.ElementType.FLOAT &&
                            (onePieceType.layout?.dimensions == listOf(1, 1) || onePieceType.layout?.dimensions == listOf(1))
                    }.getOrDefault(false)

                val isLegacyFourSlot = !isSixTokenTransformer &&
                    embType.elementType == TensorType.ElementType.FLOAT &&
                    embDims == listOf(1, LEGACY_NUM_SLOTS, expectedEmbeddingDim) &&
                    maskType.elementType == TensorType.ElementType.FLOAT &&
                    maskDims == listOf(1, LEGACY_NUM_SLOTS) &&
                    compatType.elementType == TensorType.ElementType.FLOAT &&
                    compatDims == listOf(1, 1) &&
                    midType.elementType == TensorType.ElementType.FLOAT &&
                    midDims == listOf(1, LEGACY_NUM_SLOTS)

                if (!isSixTokenTransformer && !isLegacyFourSlot) {
                    runCatching { createdModel.close() }
                    return
                }

                inputBuffers[INPUT_EMBEDDINGS_NAME] = createdModel.createInputBuffer(INPUT_EMBEDDINGS_NAME, SIGNATURE_KEY)
                inputBuffers[INPUT_MASK_NAME] = createdModel.createInputBuffer(INPUT_MASK_NAME, SIGNATURE_KEY)
                if (isSixTokenTransformer) {
                    inputBuffers[INPUT_IS_ONE_PIECE_NAME] = createdModel.createInputBuffer(INPUT_IS_ONE_PIECE_NAME, SIGNATURE_KEY)
                }
                outputBuffers[OUTPUT_COMPAT_NAME] = createdModel.createOutputBuffer(OUTPUT_COMPAT_NAME, SIGNATURE_KEY)
                outputBuffers[OUTPUT_MISMATCH_NAME] = createdModel.createOutputBuffer(OUTPUT_MISMATCH_NAME, SIGNATURE_KEY)

                transformerMode = isSixTokenTransformer
                model = createdModel
            } catch (_: Throwable) {
                releaseBuffersLocked()
                runCatching { createdModel?.close() }
                transformerMode = false
                model = null
            }
        }
    }

    private fun releaseBuffersLocked() {
        inputBuffers.values.forEach { buf -> runCatching { buf.close() } }
        outputBuffers.values.forEach { buf -> runCatching { buf.close() } }
        inputBuffers.clear()
        outputBuffers.clear()
    }

    private fun releaseHandlesLocked() {
        releaseBuffersLocked()
        runCatching { model?.close() }
        model = null
    }

    companion object {
        private const val TAG = "FitFolioVictor"
        const val ASSET_NAME = "victor_mtl_head.tflite"
        const val TRANSFORMER_ASSET_NAME = "outfit_transformer_lite.tflite"
        const val SIGNATURE_KEY = "serving_default"
        const val INPUT_EMBEDDINGS_NAME = "slot_embeddings"
        const val INPUT_MASK_NAME = "slot_mask"
        const val INPUT_IS_ONE_PIECE_NAME = "is_one_piece"
        const val OUTPUT_COMPAT_NAME = "compat_score"
        const val OUTPUT_MISMATCH_NAME = "mismatch_probs"
        const val NUM_SLOTS = 4
        const val LEGACY_NUM_SLOTS = NUM_SLOTS
        const val TRANSFORMER_NUM_TOKENS = OutfitTransformerSlot.TOKEN_COUNT

        private fun resolveAvailableAssetName(assets: AssetManager): String {
            val topLevel = runCatching { assets.list("")?.toSet().orEmpty() }.getOrDefault(emptySet())
            return if (TRANSFORMER_ASSET_NAME in topLevel) TRANSFORMER_ASSET_NAME else ASSET_NAME
        }

        private fun allFinite(values: FloatArray): Boolean {
            for (v in values) {
                if (!v.isFinite()) return false
            }
            return true
        }
    }
}
