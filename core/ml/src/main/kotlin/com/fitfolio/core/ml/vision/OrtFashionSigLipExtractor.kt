package com.fitfolio.core.ml.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ml.ort.OrtSessionFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ONNX Runtime Mobile vision encoder for `Marqo/marqo-fashionSigLIP` (`vision_model_q4f16.onnx`
 * or `vision_model_int8.onnx`). Opens a single [OrtSession], processes 1-4 cutouts sequentially,
 * L2-normalizes 768-dim `image_embeds`, and deterministically closes session handles in `finally`.
 */
@Singleton
class OrtFashionSigLipExtractor @Inject constructor(
    private val modelManager: ModelManager,
) : VisionEmbeddingExtractor {

    override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray>? {
        if (cutoutBitmaps.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            val activeKind = modelManager.getActiveVisionModelKind()
            val modelFile = modelManager.resolveVerifiedModelFile(activeKind, verifyChecksum = true)
                ?: return@withContext null

            OrtSessionFactory.withOrtSession(
                modelPath = modelFile.absolutePath,
                tag = "FitFolioSigLIP",
            ) { env, session ->
                val outputs = ArrayList<FloatArray>(cutoutBitmaps.size)
                val shape = longArrayOf(
                    1L,
                    FashionSigLipPreprocessor.CHANNELS.toLong(),
                    FashionSigLipPreprocessor.INPUT_HEIGHT.toLong(),
                    FashionSigLipPreprocessor.INPUT_WIDTH.toLong(),
                )

                for (cutout in cutoutBitmaps) {
                    val nchw = FashionSigLipPreprocessor.toCroppedNormalizedNchw(cutout)
                    var inputTensor: OnnxTensor? = null
                    var result: OrtSession.Result? = null
                    try {
                        inputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(nchw), shape)
                        result = session.run(
                            mapOf(INPUT_NAME to inputTensor),
                            setOf(OUTPUT_NAME),
                        )
                        val outputTensor = findTensor(result, OUTPUT_NAME)
                            ?: error("Missing '$OUTPUT_NAME' tensor from Marqo-FashionSigLIP session")
                        val rawBuf = outputTensor.floatBuffer.duplicate()
                        val count = rawBuf.remaining()
                        require(count == Float16Codec.EMBEDDING_DIMENSIONS) {
                            "Expected ${Float16Codec.EMBEDDING_DIMENSIONS}-dim image_embeds, got $count"
                        }
                        val raw = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS)
                        rawBuf.get(raw)
                        outputs.add(Float16Codec.l2Normalize(raw))
                    } finally {
                        result?.close()
                        inputTensor?.close()
                    }
                }
                outputs
            }
        }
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
        const val INPUT_NAME = "pixel_values"
        const val OUTPUT_NAME = "image_embeds"
    }
}
