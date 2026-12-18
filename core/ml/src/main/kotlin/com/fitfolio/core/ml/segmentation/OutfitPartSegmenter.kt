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
 * Result of running SegFormer inference on a source bitmap together with the exact
 * [SegformerPostProcessor.LetterboxSpec] mapping `512x512` network space back to source pixels.
 */
data class SegformerInferenceResult(
    val logitsNchw: FloatArray,
    val letterbox: SegformerPostProcessor.LetterboxSpec = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
)

/**
 * Combined segmentation payload returning extracted outfit parts alongside any SegFormer
 * inference computed during the pass so auto-classification avoids running SegFormer twice.
 */
data class OutfitSegmentationDetails(
    val parts: List<SegmentedOutfitPart>,
    val segformerInference: SegformerInferenceResult? = null,
)

/**
 * Abstraction for Phase 2 multi-garment outfit photo segmentation (`segformer_b0_clothes`).
 * Returns `null` when the segmentation model is not yet downloaded/verified on disk,
 * or an empty list if no clothing regions met the minimum area threshold.
 */
interface OutfitPartSegmenter {
    suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>?

    /**
     * Multi-garment outfit splitting with optional high-res [foregroundMask] (from `Lumen Cutout`
     * or ML Kit) for edge-aware matting. Defaults to [extractClothesInference] + SegFormer post-processing
     * or [segmentOutfitParts] for test fakes.
     */
    suspend fun segmentOutfitPartsWithForeground(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
    ): List<SegmentedOutfitPart>? = segmentOutfitPartsWithForeground(
        sourceBitmap = sourceBitmap,
        foregroundMask = foregroundMask,
        includeAccessories = false,
    )

    /**
     * Multi-garment outfit splitting with optional high-res [foregroundMask] and optional
     * [includeAccessories] extraction (`BAG`, `SCARF`, `BELT`, `HAT`, `SUNGLASSES`).
     */
    suspend fun segmentOutfitPartsWithForeground(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
        includeAccessories: Boolean,
    ): List<SegmentedOutfitPart>? {
        if (!includeAccessories) {
            val inference = extractClothesInference(sourceBitmap) ?: return segmentOutfitParts(sourceBitmap)
            return SegformerPostProcessor.extractSmoothParts(
                sourceBitmap = sourceBitmap,
                logitsNchw = inference.logitsNchw,
                foregroundMask = foregroundMask,
                letterbox = inference.letterbox,
                includeAccessories = false,
            )
        }
        val inference = extractClothesInference(sourceBitmap) ?: return segmentOutfitParts(sourceBitmap)
        return SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = sourceBitmap,
            logitsNchw = inference.logitsNchw,
            foregroundMask = foregroundMask,
            letterbox = inference.letterbox,
            includeAccessories = true,
        )
    }

    /**
     * Multi-garment outfit splitting returning both extracted parts and any SegFormer logits/letterbox
     * computed during the pass, avoiding redundant SegFormer inference in single-garment auto-routing.
     */
    suspend fun segmentOutfitPartsDetailed(
        sourceBitmap: Bitmap,
        foregroundMask: Bitmap?,
        includeAccessories: Boolean,
    ): OutfitSegmentationDetails? {
        val parts = segmentOutfitPartsWithForeground(
            sourceBitmap = sourceBitmap,
            foregroundMask = foregroundMask,
            includeAccessories = includeAccessories,
        ) ?: return null
        return OutfitSegmentationDetails(parts = parts, segformerInference = null)
    }

    /**
     * Optional raw `18 x 128 x 128` SegFormer logits in NCHW float order used for soft-probability
     * edge-aware bilateral matting and high-res foreground refinement.
     */
    suspend fun extractClothesLogits(sourceBitmap: Bitmap): FloatArray? = null

    /**
     * Full SegFormer inference payload including aspect-preserving [SegformerPostProcessor.LetterboxSpec].
     * Defaults to wrapping [extractClothesLogits] with full-frame coordinates for backwards compatibility
     * with fake/mock segmenters in unit tests.
     */
    suspend fun extractClothesInference(sourceBitmap: Bitmap): SegformerInferenceResult? {
        val logits = extractClothesLogits(sourceBitmap) ?: return null
        return SegformerInferenceResult(
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        )
    }

    /**
     * Optional low-level `128x128` ATR clothing/anatomy label map used by single-garment and
     * store-scanner isolation to strictly keep clothing labels while removing face/hair/skin.
     */
    suspend fun extractClothesLabelMap(sourceBitmap: Bitmap): IntArray? = null
}
