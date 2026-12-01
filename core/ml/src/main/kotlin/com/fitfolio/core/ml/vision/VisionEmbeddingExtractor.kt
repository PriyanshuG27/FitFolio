package com.fitfolio.core.ml.vision

import android.graphics.Bitmap

/**
 * Extracts L2-normalized 768-dim `Marqo-FashionSigLIP` embeddings from isolated garment cutouts.
 * Abstracted behind an interface so Robolectric/JVM unit tests never load arm64 native `.so` libraries.
 */
interface VisionEmbeddingExtractor {
    /**
     * Extracts one L2-normalized 768-dim embedding per cutout bitmap in [cutoutBitmaps],
     * opening and closing at most one vision session inside `finally`.
     * Returns `null` when the vision model is not yet downloaded/verified on disk.
     */
    suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray>?

    suspend fun extractEmbedding(cutoutBitmap: Bitmap): FloatArray? =
        extractEmbeddings(listOf(cutoutBitmap))?.firstOrNull()
}
