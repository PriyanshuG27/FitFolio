package com.fitfolio.core.ml.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Composites alpha-masked garment cutouts onto a pure `#FFFFFF` 224x224 canvas and normalizes
 * RGB pixels to float32 NCHW `[1, 3, 224, 224]` using SigLIP mean/std `[0.5, 0.5, 0.5]`.
 * Supports tight opaque cropping (`alpha > 32`) with a 6% white safety border so padded or
 * face-stripped cutouts preserve maximum garment resolution in `224x224` ViT patches.
 */
object FashionSigLipPreprocessor {
    const val INPUT_WIDTH = 224
    const val INPUT_HEIGHT = 224
    const val CHANNELS = 3
    const val TENSOR_ELEMENT_COUNT = CHANNELS * INPUT_WIDTH * INPUT_HEIGHT
    private const val OPAQUE_CROP_ALPHA_THRESHOLD = 32
    private const val CROP_MARGIN_FRACTION = 0.06f

    /**
     * Preprocesses [cutoutBitmap] with tight opaque bounding-box cropping around surrounded padded
     * cutouts while preserving exact layout for tight/edge-flush cutouts.
     */
    fun toNormalizedNchw(cutoutBitmap: Bitmap): FloatArray =
        encodeNchwInternal(cutoutBitmap = cutoutBitmap, forceTightCrop = false)

    /**
     * Always crops [cutoutBitmap] to its opaque foreground bounding box (with 6% `#FFFFFF` margin)
     * before compositing onto `224x224`. Used by live ONNX vision extraction on real cutouts.
     */
    fun toCroppedNormalizedNchw(cutoutBitmap: Bitmap): FloatArray =
        encodeNchwInternal(cutoutBitmap = cutoutBitmap, forceTightCrop = true)

    /**
     * Applies the deterministic D65 studio normalization pass to [cutoutBitmap] before encoding to
     * `Marqo-FashionSigLIP` NCHW float32 input.
     */
    fun toStudioNormalizedNchw(
        cutoutBitmap: Bitmap,
        forceTightCrop: Boolean = true,
    ): FloatArray {
        val studioBitmap = com.fitfolio.core.ml.color.StudioLightingNormalizer.normalizeCutoutBitmap(cutoutBitmap)
        return try {
            encodeNchwInternal(cutoutBitmap = studioBitmap, forceTightCrop = forceTightCrop)
        } finally {
            if (studioBitmap !== cutoutBitmap && !studioBitmap.isRecycled) {
                studioBitmap.recycle()
            }
        }
    }

    internal fun findOpaqueBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int = OPAQUE_CROP_ALPHA_THRESHOLD,
    ): Rect? {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (((pixels[row + x] ushr 24) and 0xFF) > alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return null
        return Rect(minX, minY, maxX + 1, maxY + 1)
    }

    private fun encodeNchwInternal(
        cutoutBitmap: Bitmap,
        forceTightCrop: Boolean,
    ): FloatArray {
        val rawW = cutoutBitmap.width.coerceAtLeast(1)
        val rawH = cutoutBitmap.height.coerceAtLeast(1)
        val rawPixels = IntArray(rawW * rawH)
        cutoutBitmap.getPixels(rawPixels, 0, rawW, 0, 0, rawW, rawH)

        val opaqueRect = findOpaqueBounds(rawPixels, rawW, rawH)
        val shouldCrop = if (opaqueRect == null) {
            false
        } else if (forceTightCrop) {
            opaqueRect.width() < rawW || opaqueRect.height() < rawH
        } else {
            val leftMargin = opaqueRect.left
            val rightMargin = rawW - opaqueRect.right
            val topMargin = opaqueRect.top
            val bottomMargin = rawH - opaqueRect.bottom
            // Only auto-crop surrounded padded cutouts, keeping edge-flush synthetic shapes unchanged.
            min(leftMargin, rightMargin) >= 4 && min(topMargin, bottomMargin) >= 4
        }

        val srcRect: Rect?
        val srcW: Int
        val srcH: Int
        val marginPadPx: Float
        if (shouldCrop && opaqueRect != null) {
            srcRect = opaqueRect
            srcW = opaqueRect.width().coerceAtLeast(1)
            srcH = opaqueRect.height().coerceAtLeast(1)
            marginPadPx = max(2f, max(srcW, srcH) * CROP_MARGIN_FRACTION)
        } else {
            srcRect = null
            srcW = rawW
            srcH = rawH
            marginPadPx = 0f
        }

        val paddedSrcW = srcW + marginPadPx * 2f
        val paddedSrcH = srcH + marginPadPx * 2f
        val canvasBitmap = Bitmap.createBitmap(INPUT_WIDTH, INPUT_HEIGHT, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)

            val scale = min(INPUT_WIDTH.toFloat() / paddedSrcW, INPUT_HEIGHT.toFloat() / paddedSrcH)
            val dstW = srcW * scale
            val dstH = srcH * scale
            val left = (INPUT_WIDTH - dstW) * 0.5f
            val top = (INPUT_HEIGHT - dstH) * 0.5f
            val destRect = RectF(left, top, left + dstW, top + dstH)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            canvas.drawBitmap(cutoutBitmap, srcRect, destRect, paint)

            val planeSize = INPUT_WIDTH * INPUT_HEIGHT
            val pixels = IntArray(planeSize)
            canvasBitmap.getPixels(pixels, 0, INPUT_WIDTH, 0, 0, INPUT_WIDTH, INPUT_HEIGHT)

            val nchw = FloatArray(TENSOR_ELEMENT_COUNT)
            val gOffset = planeSize
            val bOffset = planeSize * 2
            val inv255 = 1.0f / 255.0f

            for (i in 0 until planeSize) {
                val argb = pixels[i]
                val r = ((argb ushr 16) and 0xFF) * inv255
                val g = ((argb ushr 8) and 0xFF) * inv255
                val b = (argb and 0xFF) * inv255
                nchw[i] = 2.0f * r - 1.0f
                nchw[gOffset + i] = 2.0f * g - 1.0f
                nchw[bOffset + i] = 2.0f * b - 1.0f
            }
            nchw
        } finally {
            canvasBitmap.recycle()
        }
    }
}
