package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import java.io.File

/**
 * Abstraction over LiteRT 2.4.0 `CompiledModel` execution for optional Lumen Cutout high-res
 * garment segmentation (`lumen_cutout_1024_int8.tflite`), keeping unit tests isolated from JNI `.so`.
 */
interface LumenCutoutBackend {
    suspend fun segmentMask(modelFile: File, sourceBitmap: Bitmap): Bitmap?
}
