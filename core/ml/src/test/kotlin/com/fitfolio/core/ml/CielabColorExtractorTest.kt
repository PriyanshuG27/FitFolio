package com.fitfolio.core.ml

import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.LightnessTier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CielabColorExtractorTest {

    private fun solidGridWithTransparentBg(
        width: Int = 40,
        height: Int = 40,
        fgArgb: Int,
        secondaryArgb: Int? = null,
        secondaryFraction: Double = 0.0,
    ): IntArray {
        val pixels = IntArray(width * height) { 0x00000000 }
        // Fill inner 32x32 subject leaving 4px transparent margin around all sides
        val fgRows = mutableListOf<Pair<Int, Int>>()
        for (y in 4 until height - 4) {
            for (x in 4 until width - 4) {
                fgRows.add(x to y)
            }
        }
        val secondaryCount = if (secondaryArgb != null) (fgRows.size * secondaryFraction).toInt() else 0
        for (idx in fgRows.indices) {
            val (x, y) = fgRows[idx]
            pixels[y * width + x] = if (idx < secondaryCount) secondaryArgb!! else fgArgb
        }
        return pixels
    }

    @Test
    fun `extractColors ignores transparent background and snaps white, navy, beige, and olive accurately`() {
        val navyPixels = solidGridWithTransparentBg(fgArgb = 0xFF1B2A4A.toInt())
        val navySummary = CielabColorExtractor.extractColors(navyPixels, 40, 40)
        assertEquals(ColorBucket.NAVY, navySummary.primaryColor)
        assertEquals(LightnessTier.DARK, navySummary.lightnessTier)
        assertNull(navySummary.secondaryColor)
        assertEquals(3, navySummary.top3Candidates.distinct().size)
        assertEquals(navySummary.primaryColor, navySummary.top3Candidates.first())

        val beigePixels = solidGridWithTransparentBg(fgArgb = 0xFFD4C4A8.toInt())
        val beigeSummary = CielabColorExtractor.extractColors(beigePixels, 40, 40)
        assertEquals(ColorBucket.BEIGE_KHAKI, beigeSummary.primaryColor)
        assertEquals(LightnessTier.LIGHT, beigeSummary.lightnessTier)

        val olivePixels = solidGridWithTransparentBg(fgArgb = 0xFF556B2F.toInt())
        val oliveSummary = CielabColorExtractor.extractColors(olivePixels, 40, 40)
        assertEquals(ColorBucket.OLIVE, oliveSummary.primaryColor)
        assertEquals(LightnessTier.MID, oliveSummary.lightnessTier)
    }

    @Test
    fun `warm indoor bulb white-balance preserves white tees instead of drifting to beige`() {
        // Warm 2700K yellow-tinted white tee (L* >= 85, R > G > B)
        val warmLitWhite = solidGridWithTransparentBg(fgArgb = 0xFFFBF0D9.toInt())
        val summary = CielabColorExtractor.extractColors(warmLitWhite, 40, 40)
        assertTrue(
            summary.primaryColor == ColorBucket.WHITE || summary.primaryColor == ColorBucket.OFF_WHITE_CREAM,
            "Expected warm-lit white tee to snap to WHITE/OFF_WHITE_CREAM, got ${summary.primaryColor}",
        )
        assertEquals(LightnessTier.LIGHT, summary.lightnessTier)
    }

    @Test
    fun `two-tone sneaker detects distinct secondaryColor at 25pct but ignores tiny 4pct logo patch`() {
        val whiteWithNavy = solidGridWithTransparentBg(
            fgArgb = 0xFFF4F4F4.toInt(),
            secondaryArgb = 0xFF1B2A4A.toInt(),
            secondaryFraction = 0.25,
        )
        val twoTone = CielabColorExtractor.extractColors(whiteWithNavy, 40, 40)
        assertEquals(ColorBucket.WHITE, twoTone.primaryColor)
        assertEquals(ColorBucket.NAVY, twoTone.secondaryColor)
        assertTrue(twoTone.secondaryFraction >= CielabColorExtractor.MIN_SECONDARY_CLUSTER_WEIGHT)

        val whiteWithTinyLogo = solidGridWithTransparentBg(
            fgArgb = 0xFFF4F4F4.toInt(),
            secondaryArgb = 0xFFE6482E.toInt(),
            secondaryFraction = 0.04,
        )
        val solidTee = CielabColorExtractor.extractColors(whiteWithTinyLogo, 40, 40)
        assertEquals(ColorBucket.WHITE, solidTee.primaryColor)
        assertNull(solidTee.secondaryColor)
    }

    @Test
    fun `empty or fully transparent image throws IllegalArgumentException`() {
        val transparent = IntArray(20 * 20) { 0x32FFFFFF }
        assertThrows(IllegalArgumentException::class.java) {
            CielabColorExtractor.extractColors(transparent, 20, 20)
        }
    }

    @Test
    fun `ciede2000 matches reference benchmark and folded olive khaki burgundy avoid charcoal or dusty pink`() {
        // Sharma-Wu-Dalal (2005) reference test pair #1: expected dE00 = 2.0425
        val refDeltaE = CielabColorExtractor.deltaE2000(
            CielabColorExtractor.LabColor(50.0, 2.6772, -79.7751),
            CielabColorExtractor.LabColor(50.0, 0.0, -82.7485),
        )
        assertEquals(2.0425, refDeltaE, 0.002)

        // Shaded cotton olive jacket (#5C6450 body with dark crease folds & bright highlight)
        val w = 64
        val h = 64
        val oliveFolded = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                val argb = when {
                    x < 12 -> 0xFF3E4436.toInt() // deep crease shadow
                    x > 52 -> 0xFF727C64.toInt() // stitch highlight
                    else -> 0xFF5C6450.toInt()   // main olive twill
                }
                oliveFolded[y * w + x] = argb
            }
        }
        val oliveSummary = CielabColorExtractor.extractColors(oliveFolded, w, h)
        assertEquals(ColorBucket.OLIVE, oliveSummary.primaryColor)
        assertNull(oliveSummary.secondaryColor)

        // Shaded beige/khaki chinos (#C2B295 with 14% exposed skin at pockets & shadow folds)
        val khakiPixels = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                val argb = when {
                    y < 12 && x in 8..24 -> 0xFFE0A88A.toInt() // exposed pocket hand skin
                    x > 48 -> 0xFF9E8F74.toInt()               // trouser crease shadow
                    else -> 0xFFC2B295.toInt()                 // stone khaki
                }
                khakiPixels[y * w + x] = argb
            }
        }
        val khakiSummary = CielabColorExtractor.extractColors(khakiPixels, w, h)
        assertEquals(ColorBucket.BEIGE_KHAKI, khakiSummary.primaryColor)
        assertNull(khakiSummary.secondaryColor)

        // Burgundy knit sweater (#571C25 with darker rib shadow #361016)
        val burgundyPixels = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                burgundyPixels[y * w + x] = if (x % 5 == 0) 0xFF361016.toInt() else 0xFF571C25.toInt()
            }
        }
        val burgundySummary = CielabColorExtractor.extractColors(burgundyPixels, w, h)
        assertEquals(ColorBucket.MAROON_BURGUNDY, burgundySummary.primaryColor)
        assertNull(burgundySummary.secondaryColor)
    }

    @Test
    fun `dark indigo jeans classify as dark denim instead of black and shaded khaki avoids tan secondary`() {
        val w = 64
        val h = 64
        // Streetwear dark indigo jeans (deep indigo shadow RGB(19,27,38) + mid RGB(28,40,56) + lit thigh RGB(40,54,75))
        val indigoJeans = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                indigoJeans[y * w + x] = when {
                    x < 22 -> 0xFF131B26.toInt()
                    x < 44 -> 0xFF1C2838.toInt()
                    else -> 0xFF28364B.toInt()
                }
            }
        }
        val denimSummary = CielabColorExtractor.extractColors(indigoJeans, w, h)
        assertEquals(ColorBucket.DARK_DENIM, denimSummary.primaryColor)
        assertNull(denimSummary.secondaryColor)

        // Solid khaki chinos with heavy crease shadow (#706149) and lit twill (#B7A58D)
        val heavyFoldedKhaki = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                heavyFoldedKhaki[y * w + x] = when {
                    x < 26 -> 0xFF706149.toInt()
                    else -> 0xFFB7A58D.toInt()
                }
            }
        }
        val khakiSummary = CielabColorExtractor.extractColors(heavyFoldedKhaki, w, h)
        assertEquals(ColorBucket.BEIGE_KHAKI, khakiSummary.primaryColor)
        assertNull(khakiSummary.secondaryColor)

        // Genuine achromatic Black + White two-tone piece still keeps White/Black secondary
        val monochromeTwoTone = solidGridWithTransparentBg(
            fgArgb = 0xFF141414.toInt(),
            secondaryArgb = 0xFFF4F4F4.toInt(),
            secondaryFraction = 0.25,
        )
        val pandaSummary = CielabColorExtractor.extractColors(monochromeTwoTone, 40, 40)
        assertEquals(ColorBucket.BLACK, pandaSummary.primaryColor)
        assertEquals(ColorBucket.WHITE, pandaSummary.secondaryColor)
    }

    @Test
    fun `dark espresso brown jacket stonewash mid denim olive overshirt and burgundy loafers classify accurately`() {
        val w = 48
        val h = 48
        // Dark espresso brown denim jacket percentiles observed on layered outfit test: [33,25,21] / [50,37,34] / [64,50,45]
        val espressoBrownJacket = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                espressoBrownJacket[y * w + x] = when {
                    x < 18 -> 0xFF211915.toInt()
                    x < 34 -> 0xFF322522.toInt()
                    else -> 0xFF40322D.toInt()
                }
            }
        }
        val jacketSummary = CielabColorExtractor.extractColors(espressoBrownJacket, w, h)
        assertEquals(ColorBucket.BROWN_TAN, jacketSummary.primaryColor)

        // Stonewashed medium-blue wide jeans: [71,78,95] / [91,99,117] / [111,119,136]
        val midWashJeans = IntArray(w * h)
        for (y in 4 until h - 4) {
            for (x in 4 until w - 4) {
                midWashJeans[y * w + x] = when {
                    x < 18 -> 0xFF474E5F.toInt()
                    x < 34 -> 0xFF5B6375.toInt()
                    else -> 0xFF6F7788.toInt()
                }
            }
        }
        val jeansSummary = CielabColorExtractor.extractColors(midWashJeans, w, h)
        assertEquals(ColorBucket.MID_DENIM, jeansSummary.primaryColor)

        // Dark olive linen overshirt & cargo pants stay Olive without slipping into Brown/Tan
        val darkOlive = solidGridWithTransparentBg(width = w, height = h, fgArgb = 0xFF3B392C.toInt())
        val oliveSummary = CielabColorExtractor.extractColors(darkOlive, w, h)
        assertEquals(ColorBucket.OLIVE, oliveSummary.primaryColor)

        // Oxblood burgundy leather loafers stay Maroon / Burgundy without slipping into Brown/Tan
        val burgundyLoafers = solidGridWithTransparentBg(width = w, height = h, fgArgb = 0xFF472727.toInt())
        val burgundySummary = CielabColorExtractor.extractColors(burgundyLoafers, w, h)
        assertEquals(ColorBucket.MAROON_BURGUNDY, burgundySummary.primaryColor)
    }
}
