package com.fitfolio.core.ml.face

import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.FaceColorModifierGenerator
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.ValueContrast
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin facial skin & hair/brow CIELAB analyzer operating strictly on safe malar cheek
 * and upper-center forehead polygons derived from MediaPipe 468/478-point face landmarks.
 * Explicitly excludes eyes, eyebrows, lips, and jawline/beard areas, trims luminance outliers,
 * and produces a [FaceUndertoneProfile] + 20-bucket [UserColorProfile] modifiers in `[-0.8, +0.8]`.
 */
object CielabFaceSkinAnalyzer {
    const val MIN_REQUIRED_LANDMARKS = 468
    private const val MIN_VALID_SKIN_SAMPLES = 12
    private const val MAX_GRID_SAMPLE_DIM = 256
    private const val FOREGROUND_ALPHA_THRESHOLD = 200
    private const val EXCLUSION_PADDING_PX = 2.0

    // Upper malar/zygomatic cheek polygons (below under-eye socket, strictly above beard/jawline/lips)
    private val LEFT_CHEEK_INDICES = intArrayOf(117, 118, 119, 100, 101, 50, 123)
    private val RIGHT_CHEEK_INDICES = intArrayOf(346, 347, 348, 329, 330, 280, 352)

    // Upper-center forehead polygon (strictly above eyebrows & glabella, safely below hairline)
    private val FOREHEAD_INDICES = intArrayOf(10, 338, 297, 337, 151, 108, 67, 109)

    // Eye & lip polygons strictly excluded from skin sampling
    private val LEFT_EYE_INDICES = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
    private val RIGHT_EYE_INDICES = intArrayOf(362, 382, 381, 380, 374, 373, 390, 249, 263, 466, 388, 387, 386, 385, 384, 398)
    private val LIPS_INDICES = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)

    // Eyebrow landmarks used alongside the upper hairline strip for ValueContrast
    private val LEFT_EYEBROW_INDICES = intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46)
    private val RIGHT_EYEBROW_INDICES = intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276)

    data class Point2D(val x: Double, val y: Double)

    data class FaceAnalysisResult(
        val profile: FaceUndertoneProfile,
        val colorProfiles: List<UserColorProfile>,
        val sampledSkinPixels: Int,
    )

    fun analyze(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        landmarks: List<NormalizedFaceLandmark>,
    ): FaceAnalysisResult? {
        if (width <= 0 || height <= 0 || pixelsArgb.size < width * height) return null
        if (landmarks.size < MIN_REQUIRED_LANDMARKS) return null

        val skinPolygons = listOf(
            convexHull(polygonPoints(LEFT_CHEEK_INDICES, landmarks, width, height)),
            convexHull(polygonPoints(RIGHT_CHEEK_INDICES, landmarks, width, height)),
            convexHull(polygonPoints(FOREHEAD_INDICES, landmarks, width, height)),
        ).filter { it.size >= 3 }
        if (skinPolygons.isEmpty()) return null

        val exclusionPolygons = listOf(
            convexHull(polygonPoints(LEFT_EYE_INDICES, landmarks, width, height)),
            convexHull(polygonPoints(RIGHT_EYE_INDICES, landmarks, width, height)),
            convexHull(polygonPoints(LIPS_INDICES, landmarks, width, height)),
        ).filter { it.size >= 3 }

        val step = max(1, max(width, height) / MAX_GRID_SAMPLE_DIM)
        val rawSkinSamples = ArrayList<CielabColorExtractor.LabColor>(256)

        for (poly in skinPolygons) {
            val minX = max(0, poly.minOf { it.x }.toInt())
            val maxX = min(width - 1, poly.maxOf { it.x }.toInt())
            val minY = max(0, poly.minOf { it.y }.toInt())
            val maxY = min(height - 1, poly.maxOf { it.y }.toInt())
            if (maxX <= minX || maxY <= minY) continue

            var y = minY
            while (y <= maxY) {
                val rowOffset = y * width
                var x = minX
                while (x <= maxX) {
                    val argb = pixelsArgb[rowOffset + x]
                    val alpha = (argb ushr 24) and 0xFF
                    if (alpha > FOREGROUND_ALPHA_THRESHOLD) {
                        val px = x + 0.5
                        val py = y + 0.5
                        if (isPointInPolygon(px, py, poly) &&
                            !isExcluded(px, py, exclusionPolygons)
                        ) {
                            val lab = argbToLab(argb)
                            if (lab.l in 12.0..96.0) {
                                rawSkinSamples.add(lab)
                            }
                        }
                    }
                    x += step
                }
                y += step
            }
        }

        if (rawSkinSamples.size < MIN_VALID_SKIN_SAMPLES) return null

        // Trim bottom 10% and top 10% luminance outliers (eliminates facial hair stubble & specular glare)
        val sortedByL = rawSkinSamples.sortedBy { it.l }
        val trimCount = if (sortedByL.size >= 20) (sortedByL.size * 0.10).toInt() else 0
        val trimmed = sortedByL.subList(trimCount, sortedByL.size - trimCount).ifEmpty { sortedByL }

        val skinL = medianOf(trimmed.map { it.l }).coerceIn(0.0, 100.0)
        val skinA = medianOf(trimmed.map { it.a })
        val skinB = medianOf(trimmed.map { it.b })
        val hairL = sampleHairAndBrowLuma(pixelsArgb, width, height, landmarks, fallbackSkinL = skinL)

        val hueAngleDeg = atan2(skinB, skinA) * (180.0 / PI)
        val skinDepth = classifySkinDepth(skinL)
        val undertone = classifyUndertone(skinA = skinA, skinB = skinB, hueAngleDeg = hueAngleDeg)
        val valueContrast = classifyValueContrast(skinL = skinL, hairL = hairL)

        val profile = FaceUndertoneProfile(
            skinDepth = skinDepth,
            undertone = undertone,
            valueContrast = valueContrast,
            skinL = skinL,
            skinA = skinA,
            skinB = skinB,
            hairL = hairL,
            hueAngleDeg = hueAngleDeg,
        )
        val colorProfiles = FaceColorModifierGenerator.generateColorProfiles(profile)
        return FaceAnalysisResult(
            profile = profile,
            colorProfiles = colorProfiles,
            sampledSkinPixels = trimmed.size,
        )
    }

    internal fun classifySkinDepth(skinL: Double): SkinDepth = when {
        skinL >= 66.0 -> SkinDepth.LIGHT
        skinL >= 44.0 -> SkinDepth.MEDIUM
        else -> SkinDepth.DEEP
    }

    internal fun classifyUndertone(
        skinA: Double,
        skinB: Double,
        hueAngleDeg: Double,
    ): Undertone {
        val warmExcess = skinB - skinA
        return when {
            warmExcess >= 5.5 || (skinB >= 16.0 && hueAngleDeg >= 58.0) -> Undertone.WARM
            warmExcess <= 0.5 || hueAngleDeg < 46.0 -> Undertone.COOL
            else -> Undertone.NEUTRAL
        }
    }

    internal fun classifyValueContrast(skinL: Double, hairL: Double): ValueContrast {
        val deltaL = abs(skinL - hairL)
        return when {
            deltaL >= 32.0 -> ValueContrast.HIGH
            deltaL >= 18.0 -> ValueContrast.MEDIUM
            else -> ValueContrast.LOW
        }
    }

    private fun sampleHairAndBrowLuma(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        landmarks: List<NormalizedFaceLandmark>,
        fallbackSkinL: Double,
    ): Double {
        val lValues = ArrayList<Double>(96)

        // 1. Sample 3x3 patches around canonical eyebrow landmarks
        for (idx in LEFT_EYEBROW_INDICES + RIGHT_EYEBROW_INDICES) {
            val lm = landmarks[idx]
            val cx = (lm.x * width).roundToInt()
            val cy = (lm.y * height).roundToInt()
            samplePatchLuma(pixelsArgb, width, height, cx, cy, radius = 1, out = lValues)
        }

        // 2. Sample hairline strip above top forehead landmark #10 along (151 -> 10) vector
        val p151 = landmarks[151]
        val p10 = landmarks[10]
        val p109 = landmarks[109]
        val p338 = landmarks[338]
        val dx = (p10.x - p151.x).toDouble()
        val dy = (p10.y - p151.y).toDouble()
        val norm = hypot(dx, dy)
        if (norm > 1e-4) {
            val hairCenterX = p10.x + 0.35 * dx
            val hairCenterY = p10.y + 0.35 * dy
            val halfSpanX = max(0.04, abs(p338.x - p109.x) * 0.45)
            for (k in -4..4) {
                val sx = ((hairCenterX + (k / 4.0) * halfSpanX) * width).roundToInt()
                val sy = (hairCenterY * height).roundToInt()
                samplePatchLuma(pixelsArgb, width, height, sx, sy, radius = 1, out = lValues)
            }
        }

        if (lValues.isEmpty()) {
            return (fallbackSkinL - 22.0).coerceIn(0.0, 100.0)
        }
        lValues.sort()
        val p25Index = ((lValues.size - 1) * 0.25).toInt().coerceIn(0, lValues.lastIndex)
        return lValues[p25Index].coerceIn(0.0, 100.0)
    }

    private fun samplePatchLuma(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        radius: Int,
        out: MutableList<Double>,
    ) {
        for (dy in -radius..radius) {
            val py = cy + dy
            if (py !in 0 until height) continue
            val rowOffset = py * width
            for (dx in -radius..radius) {
                val px = cx + dx
                if (px !in 0 until width) continue
                val argb = pixelsArgb[rowOffset + px]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha > FOREGROUND_ALPHA_THRESHOLD) {
                    out.add(argbToLab(argb).l)
                }
            }
        }
    }

    private fun argbToLab(argb: Int): CielabColorExtractor.LabColor {
        val r = ((argb ushr 16) and 0xFF).toDouble()
        val g = ((argb ushr 8) and 0xFF).toDouble()
        val b = (argb and 0xFF).toDouble()
        return CielabColorExtractor.rgbToLab(r, g, b)
    }

    private fun polygonPoints(
        indices: IntArray,
        landmarks: List<NormalizedFaceLandmark>,
        width: Int,
        height: Int,
    ): List<Point2D> = indices.map { idx ->
        val lm = landmarks[idx]
        Point2D(
            x = (lm.x.toDouble() * width).coerceIn(0.0, width.toDouble()),
            y = (lm.y.toDouble() * height).coerceIn(0.0, height.toDouble()),
        )
    }

    internal fun convexHull(points: List<Point2D>): List<Point2D> {
        if (points.size <= 2) return points
        val sorted = points.sortedWith(compareBy<Point2D> { it.x }.thenBy { it.y })
        val lower = ArrayList<Point2D>(sorted.size)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0.0) {
                lower.removeAt(lower.lastIndex)
            }
            lower.add(p)
        }
        val upper = ArrayList<Point2D>(sorted.size)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0.0) {
                upper.removeAt(upper.lastIndex)
            }
            upper.add(p)
        }
        lower.removeAt(lower.lastIndex)
        upper.removeAt(upper.lastIndex)
        lower.addAll(upper)
        return lower
    }

    private fun cross(o: Point2D, a: Point2D, b: Point2D): Double =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    internal fun isPointInPolygon(px: Double, py: Double, polygon: List<Point2D>): Boolean {
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val pi = polygon[i]
            val pj = polygon[j]
            val intersects = ((pi.y > py) != (pj.y > py)) &&
                (px < (pj.x - pi.x) * (py - pi.y) / ((pj.y - pi.y).takeIf { abs(it) > 1e-9 } ?: 1e-9) + pi.x)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    private fun isExcluded(px: Double, py: Double, exclusionPolygons: List<List<Point2D>>): Boolean {
        for (poly in exclusionPolygons) {
            if (isPointInPolygon(px, py, poly)) return true
            for (v in poly) {
                if (hypot(px - v.x, py - v.y) <= EXCLUSION_PADDING_PX) return true
            }
        }
        return false
    }

    private fun medianOf(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) * 0.5
        }
    }
}
