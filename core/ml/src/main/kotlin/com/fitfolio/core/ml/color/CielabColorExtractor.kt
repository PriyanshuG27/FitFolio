package com.fitfolio.core.ml.color

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.LightnessTier
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Perceptual textile CIELAB / CIEDE2000 color extraction and 20-color fashion vocabulary snapping:
 * 1. Erodes foreground boundaries (`3..8px`) and isolates interior pixels (`alpha > 200`) to eliminate
 *    background wall/floor edge bleed.
 * 2. Excludes minority YCrCb skin pixels (necklines/wrists/knuckles on model crops) only when clearly
 *    distinct from the garment body so beige, khaki, tan, and terracotta garments are never altered.
 * 3. Trims intra-cluster fold shadows and specular glare without distorting two-tone area ratios.
 * 4. Matches against curated real-fabric multi-swatch prototypes using textile-weighted **CIEDE2000**
 *    (`kL = 1.65, kC = 0.95, kH = 0.80`) and merges perceptually close clusters so solid folded garments
 *    do not emit spurious secondary colors.
 */
object CielabColorExtractor {
    const val FOREGROUND_ALPHA_THRESHOLD = 200
    const val MIN_PRIMARY_CLUSTER_WEIGHT = 0.08
    const val MIN_SECONDARY_CLUSTER_WEIGHT = 0.18
    private const val MAX_SAMPLE_DIMENSION = 128
    private const val MIN_INTERIOR_PIXELS = 48
    private const val BORDER_TRIM_PX = 3
    private const val SHADOW_TRIM_FRACTION = 0.10
    private const val KMEANS_CLUSTERS = 3
    private const val KMEANS_ITERATIONS = 10
    private const val MIN_SECONDARY_CHROMA_DELTA_E = 13.5
    private const val MIN_ACHROMATIC_L_GAP = 38.0
    private const val MAX_ACHROMATIC_CHROMA = 8.5
    private const val TEXTILE_KL = 1.65
    private const val TEXTILE_KC = 0.75
    private const val TEXTILE_KH = 0.75
    private const val CHROMA_DISCRIM_NEUTRAL_THRESHOLD = 5.5
    private const val CIE25_POW7 = 6_103_515_625.0

    private val neutralBuckets = setOf(
        ColorBucket.BLACK,
        ColorBucket.CHARCOAL,
    )

    private val curatedSwatchHexes: Map<ColorBucket, List<Long>> = mapOf(
        ColorBucket.WHITE to listOf(0xFFF4F4F4L, 0xFFECECECL),
        ColorBucket.OFF_WHITE_CREAM to listOf(0xFFF5F1E6L, 0xFFEDE6D6L),
        ColorBucket.LIGHT_GRAY to listOf(0xFFC8CCD0L, 0xFFA8ADB3L),
        ColorBucket.CHARCOAL to listOf(0xFF36393FL, 0xFF4A4D54L),
        ColorBucket.BLACK to listOf(0xFF141414L, 0xFF1F2022L),
        ColorBucket.BEIGE_KHAKI to listOf(0xFFD4C4A8L, 0xFFC2B295L, 0xFFAEA084L, 0xFF8E7E63L),
        ColorBucket.BROWN_TAN to listOf(
            0xFF8B5A2BL,
            0xFF6B4226L,
            0xFFA67346L,
            0xFF4F382EL,
            0xFF3E2B24L,
            0xFF2D1F19L,
        ),
        ColorBucket.NAVY to listOf(0xFF1B2A4AL, 0xFF15223DL),
        ColorBucket.LIGHT_DENIM to listOf(0xFF7FA6C9L, 0xFF6D93B8L),
        ColorBucket.MID_DENIM to listOf(0xFF426A93L, 0xFF385A7EL, 0xFF536378L),
        ColorBucket.DARK_DENIM to listOf(0xFF1F3048L, 0xFF223650L, 0xFF162234L),
        ColorBucket.OLIVE to listOf(
            0xFF556B2FL,
            0xFF5C6450L,
            0xFF6C765CL,
            0xFF47533CL,
            0xFF3B3D2EL,
        ),
        ColorBucket.FOREST_GREEN to listOf(0xFF224C34L, 0xFF1D3F2CL),
        ColorBucket.MAROON_BURGUNDY to listOf(
            0xFF6B1D2FL,
            0xFF571C25L,
            0xFF782230L,
            0xFF4B2428L,
        ),
        ColorBucket.RUST_TERRACOTTA to listOf(0xFFB85435L, 0xFF9F492EL),
        ColorBucket.PASTEL_BLUE to listOf(0xFF9AC5E5L, 0xFF8AB5D6L),
        ColorBucket.DUSTY_PINK_LAVENDER to listOf(0xFFC79CA8L, 0xFFBA8D9DL),
        ColorBucket.BRIGHT_RED_ORANGE to listOf(0xFFE6482EL),
        ColorBucket.BRIGHT_YELLOW_MUSTARD to listOf(0xFFE5B12AL, 0xFFD19F24L),
    )

    private val bucketPrototypes: List<Pair<ColorBucket, List<LabColor>>> = ColorBucket.entries.map { bucket ->
        val hexes = curatedSwatchHexes[bucket] ?: listOf(bucket.argbHex)
        val labs = hexes.map { argb ->
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            rgbToLab(r.toDouble(), g.toDouble(), b.toDouble())
        }
        bucket to labs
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

        val cleanedPixels = filterMinoritySkinPixels(sampled)
        val balancedLabs = convertWithWarmIlluminantCorrection(cleanedPixels)
        val rawClusters = runDeterministicKMeans(balancedLabs)

        val bucketGroups = aggregateClustersByBucket(rawClusters)
        val significantGroups = bucketGroups.filter { it.weight >= MIN_PRIMARY_CLUSTER_WEIGHT }
            .ifEmpty { listOf(bucketGroups.first()) }
        val primaryGroup = significantGroups.maxBy { it.weight }

        val rankedForPrimary = rankBucketsByDeltaE(primaryGroup.centroid)
        val primaryColor = primaryGroup.bucket
        val top3Candidates = buildList {
            add(primaryColor)
            for (cand in rankedForPrimary) {
                if (cand !in this) add(cand)
                if (size == 3) break
            }
        }

        var secondaryColor: ColorBucket? = null
        var secondaryWeight = 0.0
        for (group in bucketGroups) {
            if (group.bucket == primaryColor) continue
            if (group.weight >= MIN_SECONDARY_CLUSTER_WEIGHT &&
                isDistinctSecondaryColor(primaryGroup.centroid, group.centroid)
            ) {
                secondaryColor = group.bucket
                secondaryWeight = group.weight
                break
            }
        }

        val lightnessTier = when {
            primaryGroup.centroid.l < 36.0 -> LightnessTier.DARK
            primaryGroup.centroid.l < 65.0 -> LightnessTier.MID
            else -> LightnessTier.LIGHT
        }

        return ExtractedColorSummary(
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            top3Candidates = top3Candidates,
            lightnessTier = lightnessTier,
            primaryLab = primaryGroup.centroid,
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

    fun rankBucketsByDeltaE(lab: LabColor): List<ColorBucket> {
        val chroma = hypot(lab.a, lab.b)
        val neutralPenalty = if (chroma >= CHROMA_DISCRIM_NEUTRAL_THRESHOLD) {
            (chroma - 4.5) * 0.65
        } else {
            0.0
        }
        return bucketPrototypes
            .sortedBy { (bucket, protos) ->
                val baseDistance = protos.minOf { proto ->
                    deltaE2000(lab, proto, kL = TEXTILE_KL, kC = TEXTILE_KC, kH = TEXTILE_KH)
                }
                if (bucket in neutralBuckets) baseDistance + neutralPenalty else baseDistance
            }
            .map { (bucket, _) -> bucket }
    }

    private fun isDistinctSecondaryColor(
        primary: LabColor,
        candidate: LabColor,
    ): Boolean {
        val chromaDeltaE = deltaE2000(primary, candidate, kL = 2.4, kC = 0.85, kH = 0.80)
        if (chromaDeltaE >= MIN_SECONDARY_CHROMA_DELTA_E) return true
        val primaryChroma = hypot(primary.a, primary.b)
        val candidateChroma = hypot(candidate.a, candidate.b)
        return primaryChroma < MAX_ACHROMATIC_CHROMA &&
            candidateChroma < MAX_ACHROMATIC_CHROMA &&
            abs(primary.l - candidate.l) >= MIN_ACHROMATIC_L_GAP
    }

    /**
     * Exact Sharma-Wu-Dalal (2005) **CIEDE2000** color difference between [lab1] and [lab2].
     */
    fun deltaE2000(
        lab1: LabColor,
        lab2: LabColor,
        kL: Double = 1.0,
        kC: Double = 1.0,
        kH: Double = 1.0,
    ): Double {
        val c1 = hypot(lab1.a, lab1.b)
        val c2 = hypot(lab2.a, lab2.b)
        val cBar = 0.5 * (c1 + c2)
        val cBar7 = cBar.pow(7)
        val g = 0.5 * (1.0 - sqrt(cBar7 / (cBar7 + CIE25_POW7)))

        val a1p = (1.0 + g) * lab1.a
        val a2p = (1.0 + g) * lab2.a
        val c1p = hypot(a1p, lab1.b)
        val c2p = hypot(a2p, lab2.b)

        val h1p = hueAngleDeg(a1p, lab1.b)
        val h2p = hueAngleDeg(a2p, lab2.b)

        val dLp = lab2.l - lab1.l
        val dCp = c2p - c1p

        val cProd = c1p * c2p
        val dhp = if (cProd <= 1e-12) {
            0.0
        } else {
            val diff = h2p - h1p
            when {
                abs(diff) <= 180.0 -> diff
                diff > 180.0 -> diff - 360.0
                else -> diff + 360.0
            }
        }
        val dHp = 2.0 * sqrt(cProd) * sin(degToRad(dhp * 0.5))

        val lBp = 0.5 * (lab1.l + lab2.l)
        val cBp = 0.5 * (c1p + c2p)
        val hBp = if (cProd <= 1e-12) {
            h1p + h2p
        } else {
            val sum = h1p + h2p
            when {
                abs(h1p - h2p) <= 180.0 -> sum * 0.5
                sum < 360.0 -> (sum + 360.0) * 0.5
                else -> (sum - 360.0) * 0.5
            }
        }

        val t = 1.0 -
            0.17 * cos(degToRad(hBp - 30.0)) +
            0.24 * cos(degToRad(2.0 * hBp)) +
            0.32 * cos(degToRad(3.0 * hBp + 6.0)) -
            0.20 * cos(degToRad(4.0 * hBp - 63.0))

        val dTheta = 30.0 * exp(-(((hBp - 275.0) / 25.0).pow(2)))
        val cBp7 = cBp.pow(7)
        val rC = 2.0 * sqrt(cBp7 / (cBp7 + CIE25_POW7))
        val lDiff50Sq = (lBp - 50.0).pow(2)
        val sL = 1.0 + (0.015 * lDiff50Sq) / sqrt(20.0 + lDiff50Sq)
        val sC = 1.0 + 0.045 * cBp
        val sH = 1.0 + 0.015 * cBp * t
        val rT = -sin(degToRad(2.0 * dTheta)) * rC

        val lTerm = dLp / (kL * sL)
        val cTerm = dCp / (kC * sC)
        val hTerm = dHp / (kH * sH)
        return sqrt(max(0.0, lTerm * lTerm + cTerm * cTerm + hTerm * hTerm + rT * cTerm * hTerm))
    }

    internal fun linearizeSrgbChannel(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun labPivot(t: Double): Double =
        if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116.0

    private fun hueAngleDeg(ap: Double, b: Double): Double {
        if (abs(ap) <= 1e-12 && abs(b) <= 1e-12) return 0.0
        val deg = atan2(b, ap) * (180.0 / PI)
        return if (deg >= 0.0) deg else deg + 360.0
    }

    private fun degToRad(deg: Double): Double = deg * (PI / 180.0)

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
        val erodeRadius = max(BORDER_TRIM_PX, min(width, height) / 48).coerceAtMost(8)

        val (interior, fringe) = collectInteriorAndFringePixels(
            pixelsArgb = pixelsArgb,
            width = width,
            height = height,
            xStart = xStart,
            xEnd = xEnd,
            yStart = yStart,
            yEnd = yEnd,
            step = step,
            fringeRadius = max(erodeRadius, step),
        )

        if (interior.size >= MIN_INTERIOR_PIXELS) {
            return interior
        }

        if (interior.isEmpty() && fringe.isEmpty()) {
            return collectInteriorAndFringePixels(
                pixelsArgb = pixelsArgb,
                width = width,
                height = height,
                xStart = 0,
                xEnd = width,
                yStart = 0,
                yEnd = height,
                step = step,
                fringeRadius = BORDER_TRIM_PX,
            ).let { (fbInterior, fbFringe) -> fbInterior + fbFringe }
        }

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
        fringeRadius: Int,
    ): Pair<List<Int>, List<Int>> {
        val estimated = (((xEnd - xStart) / step) + 1) * (((yEnd - yStart) / step) + 1)
        val interior = ArrayList<Int>(max(16, estimated))
        val fringe = ArrayList<Int>(max(16, estimated / 4))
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
        for (dy in -radius..radius step max(1, radius / 2)) {
            for (dx in -radius..radius step max(1, radius / 2)) {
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

    private fun filterMinoritySkinPixels(pixels: List<Int>): List<Int> {
        if (pixels.size < 48) return pixels
        val skin = ArrayList<Int>(pixels.size / 6)
        val nonSkin = ArrayList<Int>(pixels.size)
        for (argb in pixels) {
            if (isSkinToneRgb(argb)) skin.add(argb) else nonSkin.add(argb)
        }
        val skinFraction = skin.size.toDouble() / pixels.size.toDouble()
        if (skin.isEmpty() || nonSkin.size < 48 || skinFraction >= 0.24) {
            return pixels
        }
        val nonSkinMed = medianSampleLab(nonSkin)
        val skinMed = medianSampleLab(skin)
        return if (deltaE2000(nonSkinMed, skinMed) >= 12.0) {
            nonSkin
        } else {
            pixels
        }
    }

    private fun isSkinToneRgb(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        if (r <= 95 || g <= 40 || b <= 20 || r <= g || r <= b || (r - g) <= 15) return false
        val cb = 128.0 - 0.168736 * r - 0.331264 * g + 0.5 * b
        val cr = 128.0 + 0.5 * r - 0.418688 * g - 0.081312 * b
        return cb in 77.0..127.0 && cr in 135.0..173.0
    }

    private fun medianSampleLab(pixels: List<Int>): LabColor {
        val stride = max(1, pixels.size / 64)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var count = 0
        var idx = 0
        while (idx < pixels.size) {
            val argb = pixels[idx]
            sumR += (argb ushr 16) and 0xFF
            sumG += (argb ushr 8) and 0xFF
            sumB += argb and 0xFF
            count++
            idx += stride
        }
        val denom = max(1, count).toDouble()
        return rgbToLab(sumR / denom, sumG / denom, sumB / denom)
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

    private data class BucketClusterGroup(
        val bucket: ColorBucket,
        val centroid: LabColor,
        val weight: Double,
    )

    private fun aggregateClustersByBucket(clusters: List<WeightedCluster>): List<BucketClusterGroup> {
        val byBucket = LinkedHashMap<ColorBucket, MutableList<WeightedCluster>>()
        for (c in clusters) {
            val snapped = snapLabToBucket(c.centroid)
            byBucket.getOrPut(snapped) { mutableListOf() }.add(c)
        }
        return byBucket.entries.map { (bucket, group) ->
            val totalWeight = group.sumOf { it.weight }.coerceAtLeast(1e-9)
            val avgL = group.sumOf { it.centroid.l * it.weight } / totalWeight
            val avgA = group.sumOf { it.centroid.a * it.weight } / totalWeight
            val avgB = group.sumOf { it.centroid.b * it.weight } / totalWeight
            BucketClusterGroup(
                bucket = bucket,
                centroid = LabColor(avgL, avgA, avgB),
                weight = totalWeight,
            )
        }.sortedByDescending { it.weight }
    }

    private fun runDeterministicKMeans(points: List<LabColor>): List<WeightedCluster> {
        val k = min(KMEANS_CLUSTERS, points.size)
        if (k == 1) {
            return listOf(WeightedCluster(centroid = trimmedClusterAverage(points), weight = 1.0))
        }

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
        val clusterLists = Array(k) { ArrayList<LabColor>() }
        for (i in points.indices) {
            clusterLists[assignments[i]].add(points[i])
        }

        return (0 until k)
            .filter { clusterLists[it].isNotEmpty() }
            .map { idx ->
                WeightedCluster(
                    centroid = trimmedClusterAverage(clusterLists[idx]),
                    weight = clusterLists[idx].size / total,
                )
            }
            .sortedByDescending { it.weight }
    }

    private fun trimmedClusterAverage(clusterPoints: List<LabColor>): LabColor {
        if (clusterPoints.size < 12) return averageLab(clusterPoints)
        val sorted = clusterPoints.sortedBy { it.l }
        val p10 = sorted[(sorted.size * 0.10).toInt()].l
        val p50 = sorted[sorted.size / 2].l
        val p90 = sorted[((sorted.size - 1) * 0.90).toInt()].l
        if ((p90 - p10) < 14.0 || p50 <= 18.0 || p50 >= 92.0) {
            return averageLab(clusterPoints)
        }
        val dropLow = (sorted.size * 0.15).toInt()
        val dropHigh = (sorted.size * 0.06).toInt()
        val endIdx = (sorted.size - dropHigh).coerceAtLeast(dropLow + 1)
        val sliced = sorted.subList(dropLow, endIdx)
        return averageLab(sliced)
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
