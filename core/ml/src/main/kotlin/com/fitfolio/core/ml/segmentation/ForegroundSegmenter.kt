package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap

/**
 * Abstraction for Layer 1 foreground subject segmentation (ML Kit Subject Segmentation
 * by default; injectable for deterministic host tests).
 */
interface ForegroundSegmenter {
    /**
     * Segments the foreground garment from [sourceBitmap] into an alpha-masked ARGB bitmap
     * (transparent background `alpha == 0`), or returns `null` if no subject could be isolated.
     * Callers own recycling of both [sourceBitmap] and any returned bitmap.
     */
    suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap?
}
