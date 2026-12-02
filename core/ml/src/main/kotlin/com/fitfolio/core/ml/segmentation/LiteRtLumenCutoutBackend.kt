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
 * (`lumen_cutout_1024_int8.tflite`). Prefers `Accelerator.GPU` (`litert-gpu`) and gracefully
 * falls back to `CompiledModel.Options.CPU` if GPU delegation is unsupported on the device.
 */
@Singleton
class LiteRtLumenCutoutBackend @Inject constructor() : LumenCutoutBackend {

    override suspend fun segmentMask(modelFile: File, sourceBitmap: Bitmap): Bitmap? =
        withContext(Dispatchers.Default) {
            if (!modelFile.isFile) return@withContext null

            var model: CompiledModel? = null
            var inputs: List<TensorBuffer> = emptyList()
            var outputs: List<TensorBuffer> = emptyList()
            try {
                model = createModelWithGpuFallback(modelFile)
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

    private fun createModelWithGpuFallback(modelFile: File): CompiledModel =
        try {
            CompiledModel.create(modelFile.absolutePath, CompiledModel.Options(Accelerator.GPU))
        } catch (gpuErr: Throwable) {
            if (gpuErr is CancellationException) throw gpuErr
            Log.w(TAG, "LiteRT GPU init failed for Lumen Cutout, falling back to CPU: ${gpuErr.message}")
            CompiledModel.create(modelFile.absolutePath, CompiledModel.Options.CPU)
        }

    companion object {
        private const val TAG = "FitFolioLumen"
    }
}
