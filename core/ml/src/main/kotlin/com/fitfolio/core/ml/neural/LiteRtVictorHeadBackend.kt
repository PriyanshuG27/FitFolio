package com.fitfolio.core.ml.neural

import android.content.Context
import android.util.Log
import com.fitfolio.core.database.util.Float16Codec
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import com.google.ai.edge.litert.TensorType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * LiteRT 2.4 `CompiledModel` runner for `app/src/main/assets/victor_mtl_head.tflite`.
 * Prefers `Accelerator.GPU` (`litert-gpu`) with safe `CompiledModel.Options.CPU` fallback,
 * validates 768-dim float32 tensor dimensions, and gracefully degrades if native `litert_jni`
 * is unavailable on host JVM.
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
            try {
                CompiledModel.create(
                    assets,
                    ASSET_NAME,
                    CompiledModel.Options(Accelerator.GPU),
                )
            } catch (gpuErr: Throwable) {
                Log.w(TAG, "LiteRT GPU init failed for VICTOR head asset, falling back to CPU: ${gpuErr.message}")
                CompiledModel.create(
                    assets,
                    ASSET_NAME,
                    CompiledModel.Options.CPU,
                )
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
    private var inputBuffers: List<TensorBuffer> = emptyList()
    private var outputBuffers: List<TensorBuffer> = emptyList()

    override val isLoaded: Boolean
        get() {
            ensureInitialized()
            return model != null
        }

    override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput? {
        if (slotEmbeddings.size != NUM_SLOTS * expectedEmbeddingDim || slotMask.size != NUM_SLOTS) {
            return null
        }
        for (v in slotEmbeddings) if (!v.isFinite()) return null
        for (v in slotMask) if (!v.isFinite()) return null

        ensureInitialized()
        synchronized(lock) {
            val activeModel = model ?: return null
            if (inputBuffers.size < 2 || outputBuffers.size < 2) return null
            return try {
                inputBuffers[0].writeFloat(slotEmbeddings)
                inputBuffers[1].writeFloat(slotMask)
                activeModel.run(inputBuffers, outputBuffers, SIGNATURE_KEY)

                val compatArr = outputBuffers[0].readFloat()
                val mismatchArr = outputBuffers[1].readFloat()
                if (compatArr.isEmpty() || mismatchArr.size < NUM_SLOTS) {
                    return null
                }
                val rawCompat = compatArr[0]
                if (!rawCompat.isFinite()) return null
                for (i in 0 until NUM_SLOTS) {
                    if (!mismatchArr[i].isFinite()) return null
                }
                VictorRawOutput(
                    compatScore = rawCompat,
                    mismatchProbs = mismatchArr.copyOf(NUM_SLOTS),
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
                        try {
                            CompiledModel.create(
                                filePathOverride.absolutePath,
                                CompiledModel.Options(Accelerator.GPU),
                            )
                        } catch (gpuErr: Throwable) {
                            Log.w(TAG, "LiteRT GPU init failed for VICTOR head file, falling back to CPU: ${gpuErr.message}")
                            CompiledModel.create(
                                filePathOverride.absolutePath,
                                CompiledModel.Options.CPU,
                            )
                        }
                    }
                    assetLoader != null -> assetLoader.invoke()
                    else -> null
                } ?: return

                val embType = createdModel.getInputTensorType(INPUT_EMBEDDINGS_NAME, SIGNATURE_KEY)
                val maskType = createdModel.getInputTensorType(INPUT_MASK_NAME, SIGNATURE_KEY)
                val compatType = createdModel.getOutputTensorType(OUTPUT_COMPAT_NAME, SIGNATURE_KEY)
                val midType = createdModel.getOutputTensorType(OUTPUT_MISMATCH_NAME, SIGNATURE_KEY)

                val validInputs = embType.elementType == TensorType.ElementType.FLOAT &&
                    embType.layout?.dimensions == listOf(1, NUM_SLOTS, expectedEmbeddingDim) &&
                    maskType.elementType == TensorType.ElementType.FLOAT &&
                    maskType.layout?.dimensions == listOf(1, NUM_SLOTS)
                val validOutputs = compatType.elementType == TensorType.ElementType.FLOAT &&
                    compatType.layout?.dimensions == listOf(1, 1) &&
                    midType.elementType == TensorType.ElementType.FLOAT &&
                    midType.layout?.dimensions == listOf(1, NUM_SLOTS)

                if (!validInputs || !validOutputs) {
                    runCatching { createdModel.close() }
                    return
                }

                inputBuffers = createdModel.createInputBuffers(SIGNATURE_KEY)
                outputBuffers = createdModel.createOutputBuffers(SIGNATURE_KEY)
                if (inputBuffers.size < 2 || outputBuffers.size < 2) {
                    releaseBuffersLocked()
                    runCatching { createdModel.close() }
                    return
                }
                model = createdModel
            } catch (_: Throwable) {
                releaseBuffersLocked()
                runCatching { createdModel?.close() }
                model = null
            }
        }
    }

    private fun releaseBuffersLocked() {
        inputBuffers.forEach { buf -> runCatching { buf.close() } }
        outputBuffers.forEach { buf -> runCatching { buf.close() } }
        inputBuffers = emptyList()
        outputBuffers = emptyList()
    }

    private fun releaseHandlesLocked() {
        releaseBuffersLocked()
        runCatching { model?.close() }
        model = null
    }

    companion object {
        private const val TAG = "FitFolioVictor"
        const val ASSET_NAME = "victor_mtl_head.tflite"
        const val SIGNATURE_KEY = "serving_default"
        const val INPUT_EMBEDDINGS_NAME = "slot_embeddings"
        const val INPUT_MASK_NAME = "slot_mask"
        const val OUTPUT_COMPAT_NAME = "compat_score"
        const val OUTPUT_MISMATCH_NAME = "mismatch_probs"
        const val NUM_SLOTS = 4
    }
}
