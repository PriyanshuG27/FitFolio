package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device ML Kit Subject Segmentation backend (`play-services-mlkit-subject-segmentation`).
 * Opens and immediately closes the [SubjectSegmenter] per image inside `finally` so no vision
 * model session remains resident in RAM.
 */
@Singleton
class MlKitForegroundSegmenter @Inject constructor() : ForegroundSegmenter {

    override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap? {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        val segmenter = SubjectSegmentation.getClient(options)
        return try {
            val inputImage = InputImage.fromBitmap(sourceBitmap, 0)
            val result = segmenter.process(inputImage).await()
            val fg = result.foregroundBitmap
            if (fg == null || fg.width <= 0 || fg.height <= 0) {
                fg?.recycle()
                null
            } else {
                fg
            }
        } finally {
            segmenter.close()
        }
    }
}
