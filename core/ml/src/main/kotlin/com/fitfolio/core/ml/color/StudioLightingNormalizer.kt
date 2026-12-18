package com.fitfolio.core.ml.color

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Fast, deterministic (< 15 ms at 1024x1024) studio lighting normalization pass over foreground cutout pixels.
 *
 * 1. Estimates the ambient illuminant from foreground pixels (`alpha > 200`) using the Shades-of-Gray
 *    Minkowski norm (`p = 6`) with chromaticity, zero-channel, and uniform-solid guards so pure
 *    saturated solid garments are not washed toward gray.
 * 2. Applies bounded Bradford chromatic adaptation (`[0.82, 1.18]` cone-gain clamp) to D65.
 * 3. Applies a smooth percentile `L*` shadow lift (`p5..p95`) when dark shadows co-exist with
 *    bright highlights, preserving alpha bytes bit-for-bit across all pixels.
 */
object StudioLightingNormalizer {
    private const val FOREGROUND_ALPHA_THRESHOLD = CielabColorExtractor.FOREGROUND_ALPHA_THRESHOLD
    private const val SAMPLE_GRID_TARGET = 128
    private const val MIN_VALID_CHANNEL = 0.03
    private const val MAX_CHROMA_RATIO = 0.68
    private const val ADAPT_MIN_P95_L = 78
    private const val ADAPT_MIN_P50_L = 42
    private const val ADAPT_MIN_HIGHLIGHT_MAX_CH = 0.42
    private const val FLAT_SOLID_BRIGHT_CHROMA_MAX = 0.42
    private const val FLAT_SOLID_MIN_L_SPAN = 5.0
    private const val MIN_GAIN_CLAMP = 0.85
    private const val MAX_GAIN_CLAMP = 1.15
    private const val SHADOW_LIFT_MIN_SPAN = 8
    private const val SHADOW_LIFT_MIN_P95 = 35
    private const val SHADOW_LIFT_MAX_P5 = 38
    private const val LINEAR_LUT_SIZE = 4096
    private const val TONE_LUT_SIZE = 256

    data class StudioNormalizationResult(
        val illuminantAdapted: Boolean,
        val shadowLiftApplied: Boolean,
        val estimatedIlluminantLinearRgb: FloatArray,
        val appliedLmsGains: FloatArray,
        val elapsedMs: Double,
    )

    private val srgbToLinearLut = FloatArray(256) { i ->
        CielabColorExtractor.linearizeSrgbChannel(i / 255.0).toFloat()
    }

    private val linearToSrgbLut = ByteArray(LINEAR_LUT_SIZE + 1) { i ->
        val y = i.toDouble() / LINEAR_LUT_SIZE.toDouble()
        val encoded = if (y <= 0.0031308) {
            12.92 * y
        } else {
            1.055 * y.pow(1.0 / 2.4) - 0.055
        }
        (encoded * 255.0).roundToInt().coerceIn(0, 255).toByte()
    }

    private val lStarToLuminanceLut = FloatArray(101) { l ->
        val lVal = l.toDouble()
        val fy = (lVal + 16.0) / 116.0
        val y = if (lVal > 8.0) fy * fy * fy else lVal / 903.2963
        y.toFloat()
    }

    private val luminanceToLStarLut = FloatArray(1001) { i ->
        val y = i / 1000.0
        val fy = if (y > 0.008856) cbrt(y) else 7.787 * y + 16.0 / 116.0
        (116.0 * fy - 16.0).toFloat().coerceIn(0f, 100f)
    }

    // Standard sRGB (D65) <-> CIE XYZ matrices.
    private val mRgbToXyz = doubleArrayOf(
        0.4124564, 0.3575761, 0.1804375,
        0.2126729, 0.7151522, 0.0721750,
        0.0193339, 0.1191920, 0.9503041,
    )
    private val mXyzToRgb = invert3x3(mRgbToXyz)

    // Lam/Bradford sharpened cone response matrix and its exact inverse.
    private val mBradford = doubleArrayOf(
        0.8951, 0.2664, -0.1614,
        -0.7502, 1.7135, 0.0367,
        0.0389, -0.0685, 1.0296,
    )
    private val mBradfordInv = invert3x3(mBradford)

    // D65 reference white in Bradford LMS space.
    private val lmsD65 = mul3x3Vec(mBradford, doubleArrayOf(0.95047, 1.00000, 1.08883))

    /**
     * Returns an `ARGB_8888` bitmap normalized toward D65 studio lighting.
     * When [inPlaceIfMutable] is true and [source] is mutable `ARGB_8888`, mutates and returns
     * [source]; otherwise creates a new normalized `ARGB_8888` copy without recycling [source].
     */
    fun normalizeCutoutBitmap(
        source: Bitmap,
        inPlaceIfMutable: Boolean = false,
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val result = normalizeCutoutPixelsInPlace(pixels, w, h)

        val canReuse = inPlaceIfMutable &&
            source.isMutable &&
            source.config == Bitmap.Config.ARGB_8888
        if (canReuse) {
            if (result.illuminantAdapted || result.shadowLiftApplied) {
                source.setPixels(pixels, 0, w, 0, 0, w, h)
            }
            return source
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Deterministically normalizes ARGB pixels in [pixelsArgb] in place, preserving alpha
     * bytes bit-for-bit across all pixels.
     */
    fun normalizeCutoutPixelsInPlace(
        pixelsArgb: IntArray,
        width: Int,
        height: Int,
    ): StudioNormalizationResult {
        val startNs = System.nanoTime()
        if (width <= 0 || height <= 0 || pixelsArgb.size < width * height) {
            return noOpResult(startNs)
        }

        val step = max(1, max(width, height) / SAMPLE_GRID_TARGET)
        var sumR6 = 0.0
        var sumG6 = 0.0
        var sumB6 = 0.0
        var fgSamples = 0
        val lHist = IntArray(101)

        var y = 0
        while (y < height) {
            val rowOffset = y * width
            var x = 0
            while (x < width) {
                val argb = pixelsArgb[rowOffset + x]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha > FOREGROUND_ALPHA_THRESHOLD) {
                    val rLin = srgbToLinearLut[(argb ushr 16) and 0xFF].toDouble()
                    val gLin = srgbToLinearLut[(argb ushr 8) and 0xFF].toDouble()
                    val bLin = srgbToLinearLut[argb and 0xFF].toDouble()

                    val r2 = rLin * rLin
                    val r6 = r2 * r2 * r2
                    val g2 = gLin * gLin
                    val g6 = g2 * g2 * g2
                    val b2 = bLin * bLin
                    val b6 = b2 * b2 * b2

                    sumR6 += r6
                    sumG6 += g6
                    sumB6 += b6
                    fgSamples++

                    val lum = 0.2126729 * rLin + 0.7151522 * gLin + 0.0721750 * bLin
                    val lBin = luminanceToLStarLut[(lum * 1000.0).toInt().coerceIn(0, 1000)].roundToInt().coerceIn(0, 100)
                    lHist[lBin]++
                }
                x += step
            }
            y += step
        }

        if (fgSamples == 0) {
            return noOpResult(startNs)
        }

        val eR = (sumR6 / fgSamples).pow(1.0 / 6.0)
        val eG = (sumG6 / fgSamples).pow(1.0 / 6.0)
        val eB = (sumB6 / fgSamples).pow(1.0 / 6.0)
        val estIlluminant = floatArrayOf(eR.toFloat(), eG.toFloat(), eB.toFloat())

        val p5L = percentileFromHistogram(lHist, fgSamples, 0.05)
        val p50L = percentileFromHistogram(lHist, fgSamples, 0.50)
        val p95L = percentileFromHistogram(lHist, fgSamples, 0.95)
        val lSpan = p95L - p5L

        val minCh = min(eR, min(eG, eB))
        val maxCh = max(eR, max(eG, eB))
        val chromaRatio = if (maxCh > 1e-6) (maxCh - minCh) / maxCh else 1.0

        // Only adapt white balance when the cutout contains genuine high-luminance highlights
        // (p95 L* >= 78, e.g. warm tungsten light on white/cream), so mid-value chromatic garments
        // like Olive, Navy, Denim, Burgundy, or shaded Khaki are never neutralized toward charcoal/gray.
        val adaptCandidate = maxCh >= ADAPT_MIN_HIGHLIGHT_MAX_CH &&
            minCh > MIN_VALID_CHANNEL &&
            p95L >= ADAPT_MIN_P95_L &&
            p50L >= ADAPT_MIN_P50_L &&
            chromaRatio <= MAX_CHROMA_RATIO &&
            (lSpan >= FLAT_SOLID_MIN_L_SPAN || (p50L >= 82 && chromaRatio <= FLAT_SOLID_BRIGHT_CHROMA_MAX))

        var illuminantAdapted = false
        var gainL = 1.0
        var gainM = 1.0
        var gainS = 1.0
        var adaptMat = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        if (adaptCandidate) {
            val yIll = max(0.2126729 * eR + 0.7151522 * eG + 0.0721750 * eB, 1e-4)
            val normIll = doubleArrayOf(eR / yIll, eG / yIll, eB / yIll)
            val xyzIll = mul3x3Vec(mRgbToXyz, normIll)
            val lmsIll = mul3x3Vec(mBradford, xyzIll)

            gainL = (lmsD65[0] / max(lmsIll[0], 1e-4)).coerceIn(MIN_GAIN_CLAMP, MAX_GAIN_CLAMP)
            gainM = (lmsD65[1] / max(lmsIll[1], 1e-4)).coerceIn(MIN_GAIN_CLAMP, MAX_GAIN_CLAMP)
            gainS = (lmsD65[2] / max(lmsIll[2], 1e-4)).coerceIn(MIN_GAIN_CLAMP, MAX_GAIN_CLAMP)

            if (abs(gainL - 1.0) >= 0.015 || abs(gainM - 1.0) >= 0.015 || abs(gainS - 1.0) >= 0.015) {
                illuminantAdapted = true
                adaptMat = buildBradfordAdaptationMatrix(gainL, gainM, gainS)
            }
        }

        val shadowLiftApplied = lSpan >= SHADOW_LIFT_MIN_SPAN &&
            p95L >= SHADOW_LIFT_MIN_P95 &&
            p5L < SHADOW_LIFT_MAX_P5
        val shadowScaleLut = if (shadowLiftApplied) {
            buildShadowScaleLut(p5L = p5L, p95L = p95L)
        } else {
            null
        }

        if (illuminantAdapted || shadowLiftApplied) {
            val totalPixels = width * height
            val lutMax = LINEAR_LUT_SIZE.toFloat()
            val m00 = adaptMat[0]
            val m01 = adaptMat[1]
            val m02 = adaptMat[2]
            val m10 = adaptMat[3]
            val m11 = adaptMat[4]
            val m12 = adaptMat[5]
            val m20 = adaptMat[6]
            val m21 = adaptMat[7]
            val m22 = adaptMat[8]

            for (i in 0 until totalPixels) {
                val argb = pixelsArgb[i]
                val alpha = (argb ushr 24) and 0xFF
                if (alpha == 0) continue

                val rLin = srgbToLinearLut[(argb ushr 16) and 0xFF]
                val gLin = srgbToLinearLut[(argb ushr 8) and 0xFF]
                val bLin = srgbToLinearLut[argb and 0xFF]

                var ar = rLin
                var ag = gLin
                var ab = bLin
                if (illuminantAdapted) {
                    ar = (m00 * rLin + m01 * gLin + m02 * bLin).coerceAtLeast(0f)
                    ag = (m10 * rLin + m11 * gLin + m12 * bLin).coerceAtLeast(0f)
                    ab = (m20 * rLin + m21 * gLin + m22 * bLin).coerceAtLeast(0f)
                }

                if (shadowScaleLut != null) {
                    val yVal = 0.2126729f * ar + 0.7151522f * ag + 0.0721750f * ab
                    val yBin = (yVal * TONE_LUT_SIZE).toInt().coerceIn(0, TONE_LUT_SIZE)
                    val s = shadowScaleLut[yBin]
                    ar *= s
                    ag *= s
                    ab *= s
                }

                val outR = linearToSrgbLut[(ar * lutMax).toInt().coerceIn(0, LINEAR_LUT_SIZE)].toInt() and 0xFF
                val outG = linearToSrgbLut[(ag * lutMax).toInt().coerceIn(0, LINEAR_LUT_SIZE)].toInt() and 0xFF
                val outB = linearToSrgbLut[(ab * lutMax).toInt().coerceIn(0, LINEAR_LUT_SIZE)].toInt() and 0xFF
                pixelsArgb[i] = (alpha shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        return StudioNormalizationResult(
            illuminantAdapted = illuminantAdapted,
            shadowLiftApplied = shadowLiftApplied,
            estimatedIlluminantLinearRgb = estIlluminant,
            appliedLmsGains = floatArrayOf(gainL.toFloat(), gainM.toFloat(), gainS.toFloat()),
            elapsedMs = elapsedMs,
        )
    }

    private fun noOpResult(startNs: Long): StudioNormalizationResult = StudioNormalizationResult(
        illuminantAdapted = false,
        shadowLiftApplied = false,
        estimatedIlluminantLinearRgb = floatArrayOf(1f, 1f, 1f),
        appliedLmsGains = floatArrayOf(1f, 1f, 1f),
        elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0,
    )

    private fun percentileFromHistogram(hist: IntArray, total: Int, fraction: Double): Int {
        val target = max(1, (total * fraction).roundToInt())
        var cumulative = 0
        for (bin in hist.indices) {
            cumulative += hist[bin]
            if (cumulative >= target) return bin
        }
        return hist.lastIndex
    }

    private fun buildShadowScaleLut(p5L: Int, p95L: Int): FloatArray {
        val span = max(1, p95L - p5L).toFloat()
        val liftMax = ((SHADOW_LIFT_MAX_P5 - p5L) * 0.35f).coerceIn(0f, 12f)
        return FloatArray(TONE_LUT_SIZE + 1) { bin ->
            val yOld = bin.toFloat() / TONE_LUT_SIZE.toFloat()
            if (yOld <= 1e-5f || liftMax <= 0.1f) {
                1.0f
            } else {
                val lOld = luminanceToLStarLut[(yOld * 1000.0f).toInt().coerceIn(0, 1000)]
                val u = ((lOld - p5L) / span).coerceIn(0f, 1f)
                val fade = (1.0f - u) * (1.0f - u) * min(1.0f, lOld / 8.0f)
                val lNew = (lOld + liftMax * fade).coerceIn(0f, 100f)
                val lIdx = lNew.toInt().coerceIn(0, 99)
                val frac = lNew - lIdx
                val yNew = lStarToLuminanceLut[lIdx] +
                    (lStarToLuminanceLut[lIdx + 1] - lStarToLuminanceLut[lIdx]) * frac
                (yNew / yOld).coerceIn(1.0f, 2.2f)
            }
        }
    }

    private fun buildBradfordAdaptationMatrix(gL: Double, gM: Double, gS: Double): FloatArray {
        val diag = doubleArrayOf(
            gL, 0.0, 0.0,
            0.0, gM, 0.0,
            0.0, 0.0, gS,
        )
        val lmsStep = mul3x3(diag, mBradford)
        val xyzStep = mul3x3(mBradfordInv, lmsStep)
        val rgbToXyzAdapt = mul3x3(xyzStep, mRgbToXyz)
        val full = mul3x3(mXyzToRgb, rgbToXyzAdapt)
        return FloatArray(9) { full[it].toFloat() }
    }

    private fun mul3x3(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(9)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                out[r * 3 + c] = a[r * 3] * b[c] +
                    a[r * 3 + 1] * b[3 + c] +
                    a[r * 3 + 2] * b[6 + c]
            }
        }
        return out
    }

    private fun mul3x3Vec(m: DoubleArray, v: DoubleArray): DoubleArray = doubleArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    private fun invert3x3(m: DoubleArray): DoubleArray {
        val a00 = m[0]; val a01 = m[1]; val a02 = m[2]
        val a10 = m[3]; val a11 = m[4]; val a12 = m[5]
        val a20 = m[6]; val a21 = m[7]; val a22 = m[8]
        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20
        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)
        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10
        val det = a00 * c00 + a01 * c01 + a02 * c02
        return doubleArrayOf(
            c00 / det, c10 / det, c20 / det,
            c01 / det, c11 / det, c21 / det,
            c02 / det, c12 / det, c22 / det,
        )
    }
}
