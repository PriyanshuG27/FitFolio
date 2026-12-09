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
    internal const val ALPHA_HARD_BACKGROUND = 20
    internal const val ALPHA_SOFT_TRANSITION_END = 56
    internal const val ALPHA_BOUNDARY_DECONTAM_MAX = 235
    private const val MIN_DECONTAM_DENOM = 0.25f

    internal fun softAlphaRamp(rawAlpha: Int): Int {
        val clamped = rawAlpha.coerceIn(0, 255)
        return when {
            clamped <= ALPHA_HARD_BACKGROUND -> 0
            clamped < ALPHA_SOFT_TRANSITION_END -> {
                val t = (clamped - ALPHA_HARD_BACKGROUND).toFloat() /
                    (ALPHA_SOFT_TRANSITION_END - ALPHA_HARD_BACKGROUND).toFloat()
                val smooth = t * t * (3.0f - 2.0f * t)
                (smooth * ALPHA_SOFT_TRANSITION_END.toFloat())
                    .roundToInt()
                    .coerceIn(0, ALPHA_SOFT_TRANSITION_END)
            }
            else -> clamped
        }
    }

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
                val rawAlpha = (maskVal * 255.0f).roundToInt().coerceIn(0, 255)
                val softAlpha = softAlphaRamp(rawAlpha)
                if (softAlpha > 0) {
                    foregroundCount++
                    val rgb = srcPixels[rowOffset + x] and 0x00FFFFFF
                    outPixels[rowOffset + x] = (softAlpha shl 24) or rgb
                } else {
                    outPixels[rowOffset + x] = Color.TRANSPARENT
                }
            }
        }

        val fraction = foregroundCount.toFloat() / (srcW * srcH).toFloat()
        if (fraction < MIN_FOREGROUND_FRACTION) return null

        decontaminateBoundarySpill(
            srcPixels = srcPixels,
            outPixels = outPixels,
            width = srcW,
            height = srcH,
        )

        val outBitmap = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, srcW, 0, 0, srcW, srcH)
        return outBitmap
    }

    /**
     * Unmixes background color spill on semi-transparent boundary pixels (`20 <= alpha <= 235`)
     * using nearby transparent background pixels that originally had opaque source alpha (`> 20`),
     * mutating [outPixels] in place with zero extra full-bitmap allocations.
     */
    internal fun decontaminateBoundarySpill(
        srcPixels: IntArray,
        outPixels: IntArray,
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0 || outPixels.size < width * height || srcPixels.size < width * height) {
            return
        }
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val idx = rowOffset + x
                val outPixel = outPixels[idx]
                val alpha = (outPixel ushr 24) and 0xFF
                if (alpha < ALPHA_HARD_BACKGROUND || alpha > ALPHA_BOUNDARY_DECONTAM_MAX) continue

                var bgR = 0
                var bgG = 0
                var bgB = 0
                var bgCount = 0

                val yStart = max(0, y - 2)
                val yEnd = min(height - 1, y + 2)
                val xStart = max(0, x - 2)
                val xEnd = min(width - 1, x + 2)
                for (ny in yStart..yEnd) {
                    val nRow = ny * width
                    for (nx in xStart..xEnd) {
                        val nIdx = nRow + nx
                        val nOutAlpha = (outPixels[nIdx] ushr 24) and 0xFF
                        if (nOutAlpha >= ALPHA_HARD_BACKGROUND) continue
                        val nSrc = srcPixels[nIdx]
                        val nSrcAlpha = (nSrc ushr 24) and 0xFF
                        // Skip pre-cleared transparent pixels (srcAlpha <= 20) so synthetic RGBA tests don't unmix black.
                        if (nSrcAlpha <= ALPHA_HARD_BACKGROUND) continue
                        bgR += (nSrc ushr 16) and 0xFF
                        bgG += (nSrc ushr 8) and 0xFF
                        bgB += nSrc and 0xFF
                        bgCount++
                    }
                }
                if (bgCount == 0) continue

                val meanBgR = bgR.toFloat() / bgCount.toFloat()
                val meanBgG = bgG.toFloat() / bgCount.toFloat()
                val meanBgB = bgB.toFloat() / bgCount.toFloat()
                val a = alpha.toFloat() / 255.0f
                val oneMinusA = 1.0f - a
                val denom = max(a, MIN_DECONTAM_DENOM)

                val obsR = ((outPixel ushr 16) and 0xFF).toFloat()
                val obsG = ((outPixel ushr 8) and 0xFF).toFloat()
                val obsB = (outPixel and 0xFF).toFloat()

                val fgR = ((obsR - oneMinusA * meanBgR) / denom).roundToInt().coerceIn(0, 255)
                val fgG = ((obsG - oneMinusA * meanBgG) / denom).roundToInt().coerceIn(0, 255)
                val fgB = ((obsB - oneMinusA * meanBgB) / denom).roundToInt().coerceIn(0, 255)

                outPixels[idx] = (alpha shl 24) or (fgR shl 16) or (fgG shl 8) or fgB
            }
        }
    }
}
