package com.fitfolio.core.ml.vision

import android.graphics.Bitmap
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.ColorBucket
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lightweight (< 2 ms) geometric, CIELAB interior chroma, and high-frequency texture descriptor
 * extractor run on alpha-masked garment cutouts before vision prompt fusion.
 */
internal object CutoutVisualDescriptors {
    private const val SAMPLE_SIDE = 64
    private const val ALPHA_CUTOFF = 128

    fun extract(
        cutoutBitmap: Bitmap,
        knownPrimaryColor: ColorBucket? = null,
        knownSecondaryColor: ColorBucket? = null,
    ): VisualClassificationHints? {
        val w = cutoutBitmap.width
        val h = cutoutBitmap.height
        if (w <= 0 || h <= 0 || cutoutBitmap.isRecycled) return null

        val pixels = IntArray(w * h)
        cutoutBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = (pixels[row + x] ushr 24) and 0xFF
                if (a > ALPHA_CUTOFF) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return null

        val bboxW = (maxX - minX + 1).toFloat()
        val bboxH = (maxY - minY + 1).toFloat()
        val aspectRatio = bboxW / max(1f, bboxH)

        // Subsample tight opaque bounding box into 64x64 grid for fast texture/chroma statistics.
        val gridL = FloatArray(SAMPLE_SIDE * SAMPLE_SIDE)
        val gridA = FloatArray(SAMPLE_SIDE * SAMPLE_SIDE)
        val gridB = FloatArray(SAMPLE_SIDE * SAMPLE_SIDE)
        val gridFg = BooleanArray(SAMPLE_SIDE * SAMPLE_SIDE)

        var fgCount = 0
        var sumA = 0.0
        var sumB = 0.0
        for (sy in 0 until SAMPLE_SIDE) {
            val py = (minY + ((sy + 0.5f) / SAMPLE_SIDE) * bboxH).toInt().coerceIn(minY, maxY)
            val srcRow = py * w
            val dstRow = sy * SAMPLE_SIDE
            for (sx in 0 until SAMPLE_SIDE) {
                val px = (minX + ((sx + 0.5f) / SAMPLE_SIDE) * bboxW).toInt().coerceIn(minX, maxX)
                val argb = pixels[srcRow + px]
                val alpha = (argb ushr 24) and 0xFF
                val idx = dstRow + sx
                if (alpha > ALPHA_CUTOFF) {
                    val r = ((argb ushr 16) and 0xFF).toFloat()
                    val g = ((argb ushr 8) and 0xFF).toFloat()
                    val b = (argb and 0xFF).toFloat()
                    val lum = 0.299f * r + 0.587f * g + 0.114f * b
                    val oppA = r - g
                    val oppB = 0.5f * (r + g) - b
                    gridFg[idx] = true
                    gridL[idx] = lum
                    gridA[idx] = oppA
                    gridB[idx] = oppB
                    sumA += oppA
                    sumB += oppB
                    fgCount++
                }
            }
        }
        if (fgCount < 16) {
            return VisualClassificationHints(
                aspectRatio = aspectRatio,
                primaryColor = knownPrimaryColor,
                secondaryColor = knownSecondaryColor,
            )
        }

        val meanA = sumA / fgCount
        val meanB = sumB / fgCount
        var varSum = 0.0
        for (i in gridFg.indices) {
            if (!gridFg[i]) continue
            val da = gridA[i] - meanA
            val db = gridB[i] - meanB
            varSum += da * da + db * db
        }
        val chromaStd = (sqrt(varSum / fgCount) / 255.0).toFloat()

        var hfSum = 0.0
        var hfCount = 0
        for (sy in 0 until SAMPLE_SIDE) {
            val row = sy * SAMPLE_SIDE
            for (sx in 0 until SAMPLE_SIDE) {
                val idx = row + sx
                if (!gridFg[idx]) continue
                if (sx + 1 < SAMPLE_SIDE && gridFg[idx + 1]) {
                    hfSum += abs(gridL[idx + 1] - gridL[idx])
                    hfCount++
                }
                if (sy + 1 < SAMPLE_SIDE && gridFg[idx + SAMPLE_SIDE]) {
                    hfSum += abs(gridL[idx + SAMPLE_SIDE] - gridL[idx])
                    hfCount++
                }
            }
        }
        val highFreqLum = if (hfCount > 0) ((hfSum / hfCount) / 255.0).toFloat() else 0f

        var resolvedPrimary = knownPrimaryColor
        var resolvedSecondary = knownSecondaryColor
        if (resolvedPrimary == null) {
            val summary = runCatching { CielabColorExtractor.extractColors(pixels, w, h) }.getOrNull()
            if (summary != null) {
                resolvedPrimary = summary.primaryColor
                resolvedSecondary = summary.secondaryColor
            }
        }

        return VisualClassificationHints(
            aspectRatio = aspectRatio,
            interiorChromaStd = chromaStd,
            highFreqLumDelta = highFreqLum,
            primaryColor = resolvedPrimary,
            secondaryColor = resolvedSecondary,
        )
    }
}
