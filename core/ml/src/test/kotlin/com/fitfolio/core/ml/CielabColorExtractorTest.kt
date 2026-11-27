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
}
