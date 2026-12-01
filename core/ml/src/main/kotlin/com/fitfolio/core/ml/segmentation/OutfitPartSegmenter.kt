package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import com.fitfolio.core.model.GarmentSlot

/**
 * Isolated garment region extracted from a full-body outfit photo.
 */
data class SegmentedOutfitPart(
    val slotHint: GarmentSlot,
    val cutoutBitmap: Bitmap,
    val boundingBoxLeft: Int,
    val boundingBoxTop: Int,
    val boundingBoxRight: Int,
    val boundingBoxBottom: Int,
    val pixelCount: Int,
)

/**
 * Abstraction for Phase 2 multi-garment outfit photo segmentation (`segformer_b0_clothes`).
 * Returns `null` when the segmentation model is not yet downloaded/verified on disk,
 * or an empty list if no clothing regions met the minimum area threshold.
 */
interface OutfitPartSegmenter {
    suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>?

    /**
     * Optional raw `18 x 128 x 128` SegFormer logits in NCHW float order used for soft-probability
     * edge-aware bilateral matting and high-res foreground refinement.
     */
    suspend fun extractClothesLogits(sourceBitmap: Bitmap): FloatArray? = null

    /**
     * Optional low-level `128x128` ATR clothing/anatomy label map used by single-garment and
     * store-scanner isolation to strictly keep clothing labels while removing face/hair/skin.
     */
    suspend fun extractClothesLabelMap(sourceBitmap: Bitmap): IntArray? = null
}
