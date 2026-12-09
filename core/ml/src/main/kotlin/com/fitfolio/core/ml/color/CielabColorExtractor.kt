package com.fitfolio.core.ml.color

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.LightnessTier
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure-Kotlin perceptual CIELAB color extraction and 20-color fashion vocabulary snapping
 * (Doc 03 Section 1.3):
 * 1. Filters foreground pixels (`alpha > 200`), trims 2px edge fringe, and discards lowest 10% luminance shadows.
 * 2. Applies luminance-preserving warm-illuminant mild grey-world correction (`[0.85, 1.15]` clamped)
 *    so 2700K yellow-bulb white tees do not drift into `BEIGE_KHAKI` while preserving true warm garments.
 * 3. Runs deterministic `K=3` CIELAB K-Means (ignoring `< 8%` tiny logo patches).
 * 4. Snaps primary cluster (`primaryColor`), top-3 nearest UI swatch override chips, and distinct
 *    `>= 18%` secondary cluster (`secondaryColor`, e.g., two-tone sneakers).
 */
object CielabColorExtractor {
    const val FOREGROUND_ALPHA_THRESHOLD = 200
    const val MIN_PRIMARY_CLUSTER_WEIGHT = 0.08
    const val MIN_SECONDARY_CLUSTER_WEIGHT = 0.18
    private const val MAX_SAMPLE_DIMENSION = 128
    private const val BORDER_TRIM_PX = 2
    private const val SHADOW_TRIM_FRACTION = 0.10
    private const val KMEANS_CLUSTERS = 3
    private const val KMEANS_ITERATIONS = 10

    // Calibrated sRGB prototype for WHITE (#F4F4F4) avoids pure-specular #FFFFFF bias against #EAEAEA cotton tees;
    // all other 19 buckets use their exact ColorBucket.argbHex prototypes.
    private val bucketPrototypes: List<Pair<ColorBucket, LabColor>> = ColorBucket.entries.map { bucket ->
        val argb = if (bucket == ColorBucket.WHITE) 0xFFF4F4F4L else bucket.argbHex
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        bucket to rgbToLab(r.toDouble(), g.toDouble(), b.toDouble())
    }

    data class LabColor(
        val l: Double,
        val a: Double,
        val b: Double,
    ) {
        fun squaredDistanceTo(other: LabColor): Double {
            val dl = l - other.l
            val da = a - other.a
            val db = b - other.b
            return dl * dl + da * da + db * db
        }
    }

    data class ExtractedColorSummary(
        val primaryColor: ColorBucket,
        val secondaryColor: ColorBucket?,
        val top3Candidates: List<ColorBucket>,
        val lightnessTier: LightnessTier,
        val primaryLab: LabColor,
        val secondaryFraction: Double,
    )

    /**
     * Extracts dominant garment colors from an ARGB pixel buffer [pixelsArgb] of size [width] x [height].
     * Transparent background pixels (`alpha <= 200`) are ignored.
     */
    fun extractColors(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
    ): ExtractedColorSummary {
        require(width > 0 && height > 0) { "Image dimensions must be positive: ${width}x$height" }
        require(pixelsArgb.size >= width * height) { "Pixel buffer smaller than ${width}x$height" }

        val sampled = sampleAndTrimFringe(pixelsArgb, width, height)
        require(sampled.isNotEmpty()) { "No foreground garment pixels found (alpha > $FOREGROUND_ALPHA_THRESHOLD)" }

        val balancedLabs = convertWithWarmIlluminantCorrection(sampled)
        val clusters = runDeterministicKMeans(balancedLabs)

        val significantClusters = clusters.filter { it.weight >= MIN_PRIMARY_CLUSTER_WEIGHT }
            .ifEmpty { listOf(clusters.first()) }
        val primaryCluster = significantClusters.maxBy { it.weight }

        val rankedForPrimary = rankBucketsByDeltaE(primaryCluster.centroid)
        val primaryColor = rankedForPrimary.first()
        val top3Candidates = rankedForPrimary.take(3)

        var secondaryColor: ColorBucket? = null
        var secondaryWeight = 0.0
        for (cluster in clusters) {
            if (cluster === primaryCluster) continue
            if (cluster.weight >= MIN_SECONDARY_CLUSTER_WEIGHT) {
                val snapped = snapLabToBucket(cluster.centroid)
                if (snapped != primaryColor) {
                    secondaryColor = snapped
                    secondaryWeight = cluster.weight
                    break
                }
            }
        }

        val lightnessTier = when {
            primaryCluster.centroid.l < 36.0 -> LightnessTier.DARK
            primaryCluster.centroid.l < 65.0 -> LightnessTier.MID
            else -> LightnessTier.LIGHT
        }

        return ExtractedColorSummary(
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            top3Candidates = top3Candidates,
            lightnessTier = lightnessTier,
            primaryLab = primaryCluster.centroid,
            secondaryFraction = secondaryWeight,
        )
    }

    fun rgbToLab(r: Double, g: Double, b: Double): LabColor {
        val sr = linearizeSrgbChannel((r / 255.0).coerceIn(0.0, 1.0))
        val sg = linearizeSrgbChannel((g / 255.0).coerceIn(0.0, 1.0))
        val sb = linearizeSrgbChannel((b / 255.0).coerceIn(0.0, 1.0))

        // sRGB D65 -> CIE XYZ normalized to D65 reference white (0.95047, 1.00000, 1.08883)
        val x = (0.4124564 * sr + 0.3575761 * sg + 0.1804375 * sb) / 0.95047
        val y = (0.2126729 * sr + 0.7151522 * sg + 0.0721750 * sb) / 1.00000
        val z = (0.0193339 * sr + 0.1191920 * sg + 0.9503041 * sb) / 1.08883

        val fx = labPivot(x)
        val fy = labPivot(y)
        val fz = labPivot(z)

        return LabColor(
            l = 116.0 * fy - 16.0,
            a = 500.0 * (fx - fy),
            b = 200.0 * (fy - fz),
        )
    }

    fun snapLabToBucket(lab: LabColor): ColorBucket =
        rankBucketsByDeltaE(lab).first()

    fun rankBucketsByDeltaE(lab: LabColor): List<ColorBucket> =
        bucketPrototypes
            .sortedBy { (_, proto) -> lab.squaredDistanceTo(proto) }
            .map { (bucket, _) -> bucket }

    internal fun linearizeSrgbChannel(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun labPivot(t: Double): Double =
        if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116.0

    private fun sampleAndTrimFringe(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
    ): List<Int> {
        val step = max(1, max(width, height) / MAX_SAMPLE_DIMENSION)
        val trimBorder = width > 8 && height > 8
        val xStart = if (trimBorder) BORDER_TRIM_PX else 0
        val xEnd = if (trimBorder) width - BORDER_TRIM_PX else width
        val yStart = if (trimBorder) BORDER_TRIM_PX else 0
        val yEnd = if (trimBorder) height - BORDER_TRIM_PX else height

        val (interior, fringe) = collectInteriorAndFringePixels(
            pixelsArgb = pixelsArgb,
            width = width,
            height = height,
            xStart = xStart,
            xEnd = xEnd,
            yStart = yStart,
            yEnd = yEnd,
            step = step,
        )

        if (interior.isEmpty() && fringe.isEmpty()) {
            // Fallback if subject is narrower than the 2px border trim
            return collectInteriorAndFringePixels(
                pixelsArgb = pixelsArgb,
                width = width,
                height = height,
                xStart = 0,
                xEnd = width,
                yStart = 0,
                yEnd = height,
                step = step,
            ).let { (fbInterior, fbFringe) -> fbInterior + fbFringe }
        }

        // Trim lowest 10% luminance only among mask-fringe pixels so cast edge shadows are dropped
        // without eroding true dark secondary garment/sneaker accents in the interior.
        val trimmedFringe = trimLowestLuminanceFringe(fringe)
        return if (interior.isEmpty() && trimmedFringe.isEmpty()) fringe else interior + trimmedFringe
    }

    private fun collectInteriorAndFringePixels(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        xStart: Int,
        xEnd: Int,
        yStart: Int,
        yEnd: Int,
        step: Int,
    ): Pair<List<Int>, List<Int>> {
        val estimated = (((xEnd - xStart) / step) + 1) * (((yEnd - yStart) / step) + 1)
        val interior = ArrayList<Int>(max(16, estimated))
        val fringe = ArrayList<Int>(max(16, estimated / 4))
        val fringeRadius = max(BORDER_TRIM_PX, step)
        var y = yStart
        while (y < yEnd) {
            val rowOffset = y * width
            var x = xStart
            while (x < xEnd) {
                val argb = pixelsArgb[rowOffset + x]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha > FOREGROUND_ALPHA_THRESHOLD) {
                    if (isNearBackground(pixelsArgb, width, height, x, y, fringeRadius)) {
                        fringe.add(argb)
                    } else {
                        interior.add(argb)
                    }
                }
                x += step
            }
            y += step
        }
        return interior to fringe
    }

    private fun isNearBackground(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        radius: Int,
    ): Boolean {
        for (dy in -radius..radius step radius) {
            for (dx in -radius..radius step radius) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx
                val ny = y + dy
                if (nx !in 0 until width || ny !in 0 until height) return true
                val alpha = (pixelsArgb[ny * width + nx] ushr 24) and 0xFF
                if (alpha <= FOREGROUND_ALPHA_THRESHOLD) return true
            }
        }
        return false
    }

    private fun trimLowestLuminanceFringe(pixels: List<Int>): List<Int> {
        if (pixels.size < 10) return pixels
        val sortedByLum = pixels.sortedBy { argb ->
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        val dropCount = (sortedByLum.size * SHADOW_TRIM_FRACTION).toInt()
        val keepFrom = min(dropCount, sortedByLum.size - 1)
        return sortedByLum.subList(keepFrom, sortedByLum.size)
    }

    private fun convertWithWarmIlluminantCorrection(pixels: List<Int>): List<LabColor> {
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (argb in pixels) {
            sumR += (argb ushr 16) and 0xFF
            sumG += (argb ushr 8) and 0xFF
            sumB += argb and 0xFF
        }
        val count = pixels.size.toDouble()
        val meanR = sumR / count
        val meanG = sumG / count
        val meanB = sumB / count
        val meanLab = rgbToLab(meanR, meanG, meanB)

        // Apply luminance-preserving mild grey-world correction ([0.85, 1.15]) when bright warm-bulb
        // illumination tints a white/cream garment (L* >= 85, R >= G > B, b* > 8), leaving true
        // chromatic/earth garments (Beige Khaki L*~80, Pastel Blue, Navy, Rust) untouched.
        val scaleR: Double
        val scaleG: Double
        val scaleB: Double
        if (meanLab.l >= 85.0 && meanR >= meanG && meanG > meanB && meanLab.b > 8.0) {
            val avgGray = (meanR + meanG + meanB) / 3.0
            val rawSr = (avgGray / max(meanR, 1.0)).coerceIn(0.85, 1.15)
            val rawSg = (avgGray / max(meanG, 1.0)).coerceIn(0.85, 1.15)
            val rawSb = (avgGray / max(meanB, 1.0)).coerceIn(0.85, 1.15)
            val lumBefore = 0.2126 * meanR + 0.7152 * meanG + 0.0722 * meanB
            val lumAfter = 0.2126 * (meanR * rawSr) + 0.7152 * (meanG * rawSg) + 0.0722 * (meanB * rawSb)
            val gain = lumBefore / max(lumAfter, 1.0)
            scaleR = rawSr * gain
            scaleG = rawSg * gain
            scaleB = rawSb * gain
        } else {
            scaleR = 1.0
            scaleG = 1.0
            scaleB = 1.0
        }

        return pixels.map { argb ->
            val r = min(255.0, ((argb ushr 16) and 0xFF) * scaleR)
            val g = min(255.0, ((argb ushr 8) and 0xFF) * scaleG)
            val b = min(255.0, (argb and 0xFF) * scaleB)
            rgbToLab(r, g, b)
        }
    }

    private data class WeightedCluster(
        val centroid: LabColor,
        val weight: Double,
    )

    private fun runDeterministicKMeans(points: List<LabColor>): List<WeightedCluster> {
        val k = min(KMEANS_CLUSTERS, points.size)
        if (k == 1) {
            return listOf(WeightedCluster(centroid = averageLab(points), weight = 1.0))
        }

        // Deterministic farthest-point seeding (no Random)
        val centroids = ArrayList<LabColor>(k)
        val sortedByL = points.sortedBy { it.l }
        centroids.add(sortedByL[sortedByL.size / 2])

        while (centroids.size < k) {
            var bestPoint = points[0]
            var bestMinDist = -1.0
            for (p in points) {
                var minDist = Double.POSITIVE_INFINITY
                for (c in centroids) {
                    val d = p.squaredDistanceTo(c)
                    if (d < minDist) minDist = d
                }
                if (minDist > bestMinDist) {
                    bestMinDist = minDist
                    bestPoint = p
                }
            }
            centroids.add(bestPoint)
        }

        val assignments = IntArray(points.size)
        val sumL = DoubleArray(k)
        val sumA = DoubleArray(k)
        val sumB = DoubleArray(k)
        val counts = IntArray(k)

        repeat(KMEANS_ITERATIONS) {
            sumL.fill(0.0)
            sumA.fill(0.0)
            sumB.fill(0.0)
            counts.fill(0)

            for (i in points.indices) {
                val p = points[i]
                var bestIdx = 0
                var bestDist = Double.POSITIVE_INFINITY
                for (cIdx in 0 until k) {
                    val d = p.squaredDistanceTo(centroids[cIdx])
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = cIdx
                    }
                }
                assignments[i] = bestIdx
                sumL[bestIdx] += p.l
                sumA[bestIdx] += p.a
                sumB[bestIdx] += p.b
                counts[bestIdx]++
            }

            for (cIdx in 0 until k) {
                val count = counts[cIdx]
                if (count > 0) {
                    centroids[cIdx] = LabColor(
                        l = sumL[cIdx] / count,
                        a = sumA[cIdx] / count,
                        b = sumB[cIdx] / count,
                    )
                }
            }
        }

        val total = points.size.toDouble()
        return (0 until k)
            .filter { counts[it] > 0 }
            .map { idx -> WeightedCluster(centroid = centroids[idx], weight = counts[idx] / total) }
            .sortedByDescending { it.weight }
    }

    private fun averageLab(points: List<LabColor>): LabColor {
        var sumL = 0.0
        var sumA = 0.0
        var sumB = 0.0
        for (p in points) {
            sumL += p.l
            sumA += p.a
            sumB += p.b
        }
        val n = points.size.toDouble()
        return LabColor(sumL / n, sumA / n, sumB / n)
    }
}
