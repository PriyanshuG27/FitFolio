package com.fitfolio.core.ml.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Bitmap/pixel pre- and post-processing for `lumen_cutout_1024_int8.tflite`
 * (`subhashhhhhh/lumen-cutout`: dual RGB INT8 inputs `1024x1024` + `640x640`, INT8 mask output).
 * Uses aspect-preserving letterboxing onto neutral `#808080` padding so non-square portrait
 * photos keep natural garment proportions without stretch/squash distortion.
 */
internal object LumenCutoutPostProcessor {
    const val HIGH_RES_SIDE = 1024
    const val BACKBONE_SIDE = 640
    const val SCALE_1024 = 0.99369f
    const val SCALE_640 = 0.99515f
    private const val MIN_FOREGROUND_FRACTION = 0.01f
    private const val MASK_ALPHA_THRESHOLD = 128

    internal data class LetterboxBox(
        val offsetX: Int,
        val offsetY: Int,
        val contentW: Int,
        val contentH: Int,
    )

    internal fun computeLetterboxBox(srcW: Int, srcH: Int, targetSide: Int): LetterboxBox {
        if (srcW == srcH || srcW <= 0 || srcH <= 0) {
            return LetterboxBox(0, 0, targetSide, targetSide)
        }
        val scale = min(targetSide.toFloat() / srcW.toFloat(), targetSide.toFloat() / srcH.toFloat())
        val contentW = (srcW * scale).roundToInt().coerceIn(1, targetSide)
        val contentH = (srcH * scale).roundToInt().coerceIn(1, targetSide)
        val offsetX = (targetSide - contentW) / 2
        val offsetY = (targetSide - contentH) / 2
        return LetterboxBox(offsetX, offsetY, contentW, contentH)
    }

    fun encodeInt8Rgb(sourceBitmap: Bitmap, side: Int, scale: Float): ByteArray {
        val srcW = sourceBitmap.width.coerceAtLeast(1)
        val srcH = sourceBitmap.height.coerceAtLeast(1)
        val letterboxed = if (srcW == side && srcH == side) {
            sourceBitmap
        } else {
            val box = computeLetterboxBox(srcW, srcH, side)
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { canvasBmp ->
                val canvas = Canvas(canvasBmp)
                canvas.drawColor(Color.rgb(128, 128, 128))
                val dstRect = RectF(
                    box.offsetX.toFloat(),
                    box.offsetY.toFloat(),
                    (box.offsetX + box.contentW).toFloat(),
                    (box.offsetY + box.contentH).toFloat(),
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(sourceBitmap, null, dstRect, paint)
            }
        }
        return try {
            val count = side * side
            val pixels = IntArray(count)
            letterboxed.getPixels(pixels, 0, side, 0, 0, side, side)
            val out = ByteArray(count * 3)
            val invScale = 1.0f / scale
            for (i in 0 until count) {
                val argb = pixels[i]
                val r = ((argb ushr 16) and 0xFF).toFloat()
                val g = ((argb ushr 8) and 0xFF).toFloat()
                val b = (argb and 0xFF).toFloat()
                val base = i * 3
                out[base] = (r * invScale - 128.0f).roundToInt().coerceIn(-128, 127).toByte()
                out[base + 1] = (g * invScale - 128.0f).roundToInt().coerceIn(-128, 127).toByte()
                out[base + 2] = (b * invScale - 128.0f).roundToInt().coerceIn(-128, 127).toByte()
            }
            out
        } finally {
            if (letterboxed !== sourceBitmap && !letterboxed.isRecycled) {
                letterboxed.recycle()
            }
        }
    }

    fun applyInt8MaskToBitmap(
        sourceBitmap: Bitmap,
        quantizedMask: ByteArray,
        maskSide: Int,
    ): Bitmap? {
        if (quantizedMask.size < maskSide * maskSide || maskSide <= 0) return null
        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW <= 0 || srcH <= 0) return null

        val box = computeLetterboxBox(srcW, srcH, maskSide)
        val srcPixels = IntArray(srcW * srcH)
        sourceBitmap.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val minContentX = box.offsetX.coerceIn(0, maskSide - 1)
        val maxContentX = (box.offsetX + box.contentW - 1).coerceIn(minContentX, maskSide - 1)
        val minContentY = box.offsetY.coerceIn(0, maskSide - 1)
        val maxContentY = (box.offsetY + box.contentH - 1).coerceIn(minContentY, maskSide - 1)

        var foregroundCount = 0
        val outPixels = IntArray(srcW * srcH)
        for (y in 0 until srcH) {
            val my = (box.offsetY + ((y.toFloat() + 0.5f) / srcH.toFloat()) * box.contentH - 0.5f)
                .coerceIn(minContentY.toFloat(), maxContentY.toFloat())
            val y0 = my.toInt()
            val y1 = min(maxContentY, y0 + 1)
            val wy = my - y0

            val rowOffset = y * srcW
            for (x in 0 until srcW) {
                val mx = (box.offsetX + ((x.toFloat() + 0.5f) / srcW.toFloat()) * box.contentW - 0.5f)
                    .coerceIn(minContentX.toFloat(), maxContentX.toFloat())
                val x0 = mx.toInt()
                val x1 = min(maxContentX, x0 + 1)
                val wx = mx - x0

                val m00 = ((quantizedMask[y0 * maskSide + x0].toInt() + 128) / 256.0f).coerceIn(0f, 1f)
                val m10 = ((quantizedMask[y0 * maskSide + x1].toInt() + 128) / 256.0f).coerceIn(0f, 1f)
                val m01 = ((quantizedMask[y1 * maskSide + x0].toInt() + 128) / 256.0f).coerceIn(0f, 1f)
                val m11 = ((quantizedMask[y1 * maskSide + x1].toInt() + 128) / 256.0f).coerceIn(0f, 1f)

                val mTop = m00 + (m10 - m00) * wx
                val mBot = m01 + (m11 - m01) * wx
                val maskVal = mTop + (mBot - mTop) * wy
                val alpha = (maskVal * 255.0f).roundToInt().coerceIn(0, 255)
                if (alpha >= MASK_ALPHA_THRESHOLD) {
                    foregroundCount++
                    val rgb = srcPixels[rowOffset + x] and 0x00FFFFFF
                    val effectiveAlpha = max(alpha, 205)
                    outPixels[rowOffset + x] = (effectiveAlpha shl 24) or rgb
                } else {
                    outPixels[rowOffset + x] = Color.TRANSPARENT
                }
            }
        }

        val fraction = foregroundCount.toFloat() / (srcW * srcH).toFloat()
        if (fraction < MIN_FOREGROUND_FRACTION) return null

        val outBitmap = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, srcW, 0, 0, srcW, srcH)
        return outBitmap
    }
}
