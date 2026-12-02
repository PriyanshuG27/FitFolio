package com.fitfolio.core.ml.classifier

import android.content.Context
import android.util.Log
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import kotlin.math.exp

internal data class SupervisedTaggerPredictions(
    val subcatProbs: FloatArray,
    val patternProbs: FloatArray,
    val fabricProbs: FloatArray,
    val fitProbs: FloatArray,
)

internal interface GarmentTaggerHeadBackend {
    val isLoaded: Boolean
    fun infer(features: FloatArray): SupervisedTaggerPredictions?
}

/**
 * LiteRT 2.4 runner for `app/src/main/assets/garment_tagger_mtl.tflite` (`[1, 771]` -> 4 multi-task
 * heads: 30 subcategories, 3 patterns, 10 fabrics, 4 fits). Degrades gracefully on host JVM tests
 * when native LiteRT libraries or the optional asset are absent.
 */
internal class LiteRtGarmentTaggerBackend(
    private val modelLoader: () -> CompiledModel?,
) : GarmentTaggerHeadBackend {

    constructor(context: Context) : this(
        modelLoader = { loadFromAssets(context) },
    )

    private val lock = Any()

    @Volatile
    private var initAttempted = false

    @Volatile
    private var model: CompiledModel? = null
    private var inputBuffers: List<TensorBuffer> = emptyList()
    private var outputBuffers: List<TensorBuffer> = emptyList()

    override val isLoaded: Boolean
        get() {
            ensureInitialized()
            return model != null
        }

    override fun infer(features: FloatArray): SupervisedTaggerPredictions? {
        if (features.size != INPUT_FEATURE_DIM) return null
        for (v in features) if (!v.isFinite()) return null
        ensureInitialized()
        synchronized(lock) {
            val activeModel = model ?: return null
            if (inputBuffers.isEmpty() || outputBuffers.size < 4) return null
            return try {
                inputBuffers[0].writeFloat(features)
                activeModel.run(inputBuffers, outputBuffers, SIGNATURE_KEY)
                val sub = softmax(outputBuffers[0].readFloat())
                val pat = softmax(outputBuffers[1].readFloat())
                val fab = softmax(outputBuffers[2].readFloat())
                val fit = softmax(outputBuffers[3].readFloat())
                if (sub.size != NUM_SUBCATS || pat.size != NUM_PATTERNS || fab.size != NUM_FABRICS || fit.size != NUM_FITS) {
                    return null
                }
                SupervisedTaggerPredictions(
                    subcatProbs = sub,
                    patternProbs = pat,
                    fabricProbs = fab,
                    fitProbs = fit,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "garment_tagger_mtl inference failed: ${t.message}")
                null
            }
        }
    }

    private fun ensureInitialized() {
        if (initAttempted) return
        synchronized(lock) {
            if (initAttempted) return
            initAttempted = true
            val created = runCatching { modelLoader() }.getOrNull() ?: return
            try {
                val ins = created.createInputBuffers(SIGNATURE_KEY)
                val outs = created.createOutputBuffers(SIGNATURE_KEY)
                if (ins.isEmpty() || outs.size < 4) {
                    ins.forEach { runCatching { it.close() } }
                    outs.forEach { runCatching { it.close() } }
                    runCatching { created.close() }
                    return
                }
                model = created
                inputBuffers = ins
                outputBuffers = outs
            } catch (t: Throwable) {
                Log.w(TAG, "garment_tagger_mtl buffer init failed: ${t.message}")
                runCatching { created.close() }
            }
        }
    }

    private fun softmax(logits: FloatArray): FloatArray {
        if (logits.isEmpty()) return logits
        var maxV = logits[0]
        for (i in 1 until logits.size) if (logits[i] > maxV) maxV = logits[i]
        val out = FloatArray(logits.size)
        var sum = 0.0
        for (i in logits.indices) {
            val e = exp((logits[i] - maxV).coerceIn(-30f, 0f).toDouble())
            out[i] = e.toFloat()
            sum += e
        }
        val inv = if (sum > 1e-12) (1.0 / sum).toFloat() else 1f
        for (i in out.indices) out[i] *= inv
        return out
    }

    companion object {
        private const val TAG = "FitFolioTaggerHead"
        const val ASSET_NAME = "garment_tagger_mtl.tflite"
        const val SIGNATURE_KEY = "serving_default"
        const val INPUT_FEATURE_DIM = 771
        const val NUM_SUBCATS = 30
        const val NUM_PATTERNS = 3
        const val NUM_FABRICS = 10
        const val NUM_FITS = 4

        private fun loadFromAssets(context: Context): CompiledModel? {
            return try {
                CompiledModel.create(
                    context.applicationContext.assets,
                    ASSET_NAME,
                    CompiledModel.Options.CPU,
                )
            } catch (err: Throwable) {
                Log.w(
                    TAG,
                    "garment_tagger_mtl.tflite load unavailable, using FFP2 prompt bank: ${err.message}",
                )
                null
            }
        }
    }
}
