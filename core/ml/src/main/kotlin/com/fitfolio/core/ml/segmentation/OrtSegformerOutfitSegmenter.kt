package com.fitfolio.core.ml.segmentation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.util.Log
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ml.ort.OrtSessionFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ONNX Runtime Mobile backend for `segformer_b0_clothes` (`[1, 3, 512, 512]` -> `[1, 18, 128, 128]`).
 * Deterministically closes [OnnxTensor], [OrtSession.Result], and [OrtSession] inside `finally`
 * before downstream SigLIP feature extraction runs.
 */
@Singleton
class OrtSegformerOutfitSegmenter @Inject constructor(
    private val modelManager: ModelManager,
) : OutfitPartSegmenter {

    override suspend fun extractClothesLogits(sourceBitmap: Bitmap): FloatArray? =
        withContext(Dispatchers.Default) {
            val modelFile = modelManager.resolveVerifiedModelFile(
                kind = ModelKind.SEGFORMER_B0_CLOTHES,
                verifyChecksum = true,
            )
            if (modelFile == null) {
                Log.w(TAG, "SEGFORMER_B0_CLOTHES not present/verified on disk")
                return@withContext null
            }

            val nchwInput = SegformerPostProcessor.toNormalizedNchw(sourceBitmap)
            val inputShape = longArrayOf(
                1L,
                SegformerPostProcessor.CHANNELS.toLong(),
                SegformerPostProcessor.INPUT_SIZE.toLong(),
                SegformerPostProcessor.INPUT_SIZE.toLong(),
            )

            OrtSessionFactory.withOrtSession(
                modelPath = modelFile.absolutePath,
                tag = TAG,
            ) { env, session ->
                var inputTensor: OnnxTensor? = null
                var result: OrtSession.Result? = null
                try {
                    val inputName = if (INPUT_NAME in session.inputNames) {
                        INPUT_NAME
                    } else {
                        session.inputNames.firstOrNull() ?: INPUT_NAME
                    }
                    inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchwInput), inputShape)
                    val requestedOutputs = if (OUTPUT_NAME in session.outputNames) {
                        setOf(OUTPUT_NAME)
                    } else {
                        session.outputNames
                    }
                    result = session.run(mapOf(inputName to inputTensor), requestedOutputs)

                    val outputTensor = findTensor(result, OUTPUT_NAME)
                        ?: error("Missing '$OUTPUT_NAME' tensor from SegFormer session")
                    val buf = outputTensor.floatBuffer.duplicate()
                    val expectedLen = SegformerPostProcessor.NUM_LABELS *
                        SegformerPostProcessor.LOGIT_SIZE *
                        SegformerPostProcessor.LOGIT_SIZE
                    require(buf.remaining() == expectedLen) {
                        "Expected $expectedLen SegFormer logits, got ${buf.remaining()}"
                    }
                    FloatArray(expectedLen).also { buf.get(it) }
                } finally {
                    runCatching { result?.close() }
                    runCatching { inputTensor?.close() }
                }
            }
        }

    override suspend fun extractClothesLabelMap(sourceBitmap: Bitmap): IntArray? {
        val logits = extractClothesLogits(sourceBitmap) ?: return null
        return SegformerPostProcessor.computeArgmaxLabels(logits)
    }

    override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>? {
        val logits = extractClothesLogits(sourceBitmap) ?: return null
        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = sourceBitmap,
            logitsNchw = logits,
            foregroundMask = null,
        )
        if (parts.isEmpty()) {
            val labelMap = SegformerPostProcessor.computeArgmaxLabels(logits)
            val counts = IntArray(SegformerPostProcessor.NUM_LABELS)
            for (c in labelMap) {
                if (c in 0 until SegformerPostProcessor.NUM_LABELS) counts[c]++
            }
            Log.w(
                TAG,
                "SegFormer produced 0 parts for ${sourceBitmap.width}x${sourceBitmap.height}; " +
                    "upper=${counts[SegformerPostProcessor.LABEL_UPPER_CLOTHES]}, " +
                    "skirt=${counts[SegformerPostProcessor.LABEL_SKIRT]}, " +
                    "pants=${counts[SegformerPostProcessor.LABEL_PANTS]}, " +
                    "dress=${counts[SegformerPostProcessor.LABEL_DRESS]}, " +
                    "shoes=${counts[SegformerPostProcessor.LABEL_LEFT_SHOE] + counts[SegformerPostProcessor.LABEL_RIGHT_SHOE]}",
            )
        }
        return parts
    }

    private fun findTensor(result: OrtSession.Result, outputName: String): OnnxTensor? {
        for (entry in result) {
            if (entry.key == outputName) {
                return entry.value as? OnnxTensor
            }
        }
        return if (result.size() > 0) result.get(0) as? OnnxTensor else null
    }

    companion object {
        private const val TAG = "FitFolioSegformer"
        const val INPUT_NAME = "pixel_values"
        const val OUTPUT_NAME = "logits"
    }
}
