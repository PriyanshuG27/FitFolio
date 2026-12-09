package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * LiteRT 2.4 `CompiledModel` runner for optional high-resolution `Lumen Cutout`
 * (`lumen_cutout_1024_int8.tflite`). Sequentially attempts `Accelerator.NPU` -> `Accelerator.GPU`
 * -> `Accelerator.CPU` delegation fallback when hardware delegates are unavailable on device.
 */
@Singleton
class LiteRtLumenCutoutBackend internal constructor(
    private val modelOpener: (File, Accelerator) -> CompiledModel,
) : LumenCutoutBackend {

    @Inject
    constructor() : this(::openCompiledModel)

    override suspend fun segmentMask(modelFile: File, sourceBitmap: Bitmap): Bitmap? =
        withContext(Dispatchers.Default) {
            if (!modelFile.isFile) return@withContext null

            var model: CompiledModel? = null
            var inputs: List<TensorBuffer> = emptyList()
            var outputs: List<TensorBuffer> = emptyList()
            try {
                model = createModelWithAcceleratorFallback(modelFile)
                inputs = model.createInputBuffers()
                outputs = model.createOutputBuffers()
                if (inputs.isEmpty() || outputs.isEmpty()) return@withContext null

                for (buf in inputs) {
                    val byteLen = buf.readInt8().size
                    if (byteLen <= 0 || byteLen % 3 != 0) return@withContext null
                    val side = sqrt((byteLen / 3).toDouble()).roundToInt()
                    if (side * side * 3 != byteLen) return@withContext null
                    val scale = when (side) {
                        LumenCutoutPostProcessor.BACKBONE_SIDE -> LumenCutoutPostProcessor.SCALE_640
                        else -> LumenCutoutPostProcessor.SCALE_1024
                    }
                    val encoded = LumenCutoutPostProcessor.encodeInt8Rgb(sourceBitmap, side, scale)
                    buf.writeInt8(encoded)
                }

                model.run(inputs, outputs)

                val outBytes = outputs[0].readInt8()
                val outSide = sqrt(outBytes.size.toDouble()).roundToInt()
                if (outSide * outSide != outBytes.size) return@withContext null

                LumenCutoutPostProcessor.applyInt8MaskToBitmap(
                    sourceBitmap = sourceBitmap,
                    quantizedMask = outBytes,
                    maskSide = outSide,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } finally {
                inputs.forEach { buf -> runCatching { buf.close() } }
                outputs.forEach { buf -> runCatching { buf.close() } }
                runCatching { model?.close() }
            }
        }

    internal fun createModelWithAcceleratorFallback(modelFile: File): CompiledModel =
        openWithAcceleratorFallback(ACCELERATOR_FALLBACK_ORDER) { accelerator ->
            modelOpener(modelFile, accelerator)
        }

    companion object {
        private const val TAG = "FitFolioLumen"
        internal val ACCELERATOR_FALLBACK_ORDER: List<Accelerator> = listOf(
            Accelerator.NPU,
            Accelerator.GPU,
            Accelerator.CPU,
        )

        private fun openCompiledModel(modelFile: File, accelerator: Accelerator): CompiledModel {
            val options = when (accelerator) {
                Accelerator.CPU -> CompiledModel.Options.CPU
                else -> CompiledModel.Options(accelerator)
            }
            return CompiledModel.create(modelFile.absolutePath, options)
        }

        internal fun <T> openWithAcceleratorFallback(
            accelerators: List<Accelerator> = ACCELERATOR_FALLBACK_ORDER,
            opener: (Accelerator) -> T,
        ): T {
            var lastError: Throwable? = null
            for (accelerator in accelerators) {
                try {
                    return opener(accelerator)
                } catch (err: Throwable) {
                    if (err is CancellationException) throw err
                    lastError = err
                    runCatching { Log.w(TAG, "LiteRT ${accelerator.name} init failed for Lumen Cutout: ${err.message}") }
                }
            }
            throw lastError ?: IllegalStateException("No LiteRT accelerators configured for Lumen Cutout")
        }
    }
}
