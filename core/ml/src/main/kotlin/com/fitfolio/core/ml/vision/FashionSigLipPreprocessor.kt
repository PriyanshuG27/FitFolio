package com.fitfolio.core.ml.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.min

/**
 * Composites alpha-masked garment cutouts onto a pure `#FFFFFF` 224x224 canvas and normalizes
 * RGB pixels to float32 NCHW `[1, 3, 224, 224]` using SigLIP mean/std `[0.5, 0.5, 0.5]`.
 */
object FashionSigLipPreprocessor {
    const val INPUT_WIDTH = 224
    const val INPUT_HEIGHT = 224
    const val CHANNELS = 3
    const val TENSOR_ELEMENT_COUNT = CHANNELS * INPUT_WIDTH * INPUT_HEIGHT

    fun toNormalizedNchw(cutoutBitmap: Bitmap): FloatArray {
        val canvasBitmap = Bitmap.createBitmap(INPUT_WIDTH, INPUT_HEIGHT, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)

            val srcW = cutoutBitmap.width.coerceAtLeast(1)
            val srcH = cutoutBitmap.height.coerceAtLeast(1)
            val scale = min(INPUT_WIDTH.toFloat() / srcW.toFloat(), INPUT_HEIGHT.toFloat() / srcH.toFloat())
            val dstW = srcW * scale
            val dstH = srcH * scale
            val left = (INPUT_WIDTH - dstW) * 0.5f
            val top = (INPUT_HEIGHT - dstH) * 0.5f
            val destRect = RectF(left, top, left + dstW, top + dstH)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            canvas.drawBitmap(cutoutBitmap, null, destRect, paint)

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
                // (c - 0.5f) / 0.5f == 2f * c - 1f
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
