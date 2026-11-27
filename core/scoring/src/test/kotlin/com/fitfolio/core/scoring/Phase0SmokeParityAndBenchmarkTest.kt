package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.loadPhase0Closet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Phase0SmokeParityAndBenchmarkTest {

    private val engine = OutfitScoringEngine.Default

    private fun buildSampleClosetContext(lane: OccasionLane, tempC: Double, rainProb: Double): ScoringContext {
        val wornPairs = listOf(
            PairEdge.of("top_white_crew", "bot_dark_jeans", pairWearCount = 1),
            PairEdge.of("top_navy_polo", "bot_beige_chinos", pairWearCount = 1),
            PairEdge.of("top_black_tee", "bot_mid_jeans", pairWearCount = 1),
        )
        val faceMods = mapOf(
            ColorBucket.OFF_WHITE_CREAM to 0.6,
            ColorBucket.OLIVE to 0.7,
            ColorBucket.NAVY to 0.4,
            ColorBucket.MAROON_BURGUNDY to 0.5,
            ColorBucket.PASTEL_BLUE to 0.2,
            ColorBucket.BRIGHT_RED_ORANGE to -0.4,
        )
        return ScoringContext(
            lane = lane,
            weather = WeatherContext(tempC = tempC, precipProb = rainProb),
            accessoryAccent = ColorBucket.BROWN_TAN,
            faceModifiers = faceMods,
            pairEdges = wornPairs,
            mode = ScoringMode.RULES_ONLY,
        )
    }

    @Test
    fun `sample_closet COLLEGE and DATE match Phase 0 scorer counts, vetoes, and Top 15 parity`() {
        val closet = loadPhase0Closet("sample_closet.json")
        assertEquals(18, closet.size)

        val collegeRes = engine.generateOutfits(
            closet,
            buildSampleClosetContext(OccasionLane.COLLEGE, tempC = 21.0, rainProb = 10.0),
            topK = 15,
        )
        assertEquals(384, collegeRes.stats.totalCandidates)
        assertEquals(102, collegeRes.stats.passed)
        assertEquals(12, collegeRes.stats.vetoCounts[VetoReason.DOUBLE_DENIM_LOW_CONTRAST])
        assertEquals(110, collegeRes.stats.vetoCounts[VetoReason.FORMALITY_BAND])
        assertEquals(160, collegeRes.stats.vetoCounts[VetoReason.LANE_LOCK])
        assertEquals(15, collegeRes.outfits.size)
        assertEquals(
            "Off-White Camp Collar Shirt + Dark Indigo Straight Jeans + Brown Suede Chelsea Boots",
            collegeRes.outfits[0].label(),
        )
        assertEquals(92.4, collegeRes.outfits[0].score, 0.02)
        assertTrue(collegeRes.outfits[0].isUntriedMatch)
        assertEquals(
            "Navy Knit Polo + Olive Twill Overshirt + Beige Tapered Chinos + Minimalist White Leather Sneakers",
            collegeRes.outfits[1].label(),
        )
        assertFalseOrTrueCheck(collegeRes.outfits[1].isUntriedMatch, expected = false)
        assertEquals(
            "Bright Orange Graphic Tee + Mid-Wash Denim Jacket + Beige Tapered Chinos + Minimalist White Leather Sneakers",
            collegeRes.outfits[13].label(),
        )

        val dateRes = engine.generateOutfits(
            closet,
            buildSampleClosetContext(OccasionLane.DATE, tempC = 15.0, rainProb = 0.0),
            topK = 15,
        )
        assertEquals(384, dateRes.stats.totalCandidates)
        assertEquals(54, dateRes.stats.passed)
        assertEquals(312, dateRes.stats.vetoCounts[VetoReason.LANE_LOCK])
        assertEquals(18, dateRes.stats.vetoCounts[VetoReason.WEATHER_REQUIRES_WARM_LAYER])
        assertEquals(15, dateRes.outfits.size)
        assertEquals(
            "Maroon Waffle Henley + Beige Tapered Chinos + Minimalist White Leather Sneakers",
            dateRes.outfits[0].label(),
        )
        assertEquals(90.5, dateRes.outfits[0].score, 0.02)
    }

    @Test
    fun `user_closet 27-archetype COLLEGE and DATE match Phase 0 counts, vetoes, and Top 15 parity`() {
        val closet = loadPhase0Closet("user_closet.json")
        assertEquals(27, closet.size)

        val collegeCtx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 10.0),
            accessoryAccent = ColorBucket.BROWN_TAN,
            mode = ScoringMode.RULES_ONLY,
        )
        val collegeRes = engine.generateOutfits(closet, collegeCtx, topK = 15)
        assertEquals(1440, collegeRes.stats.totalCandidates)
        assertEquals(976, collegeRes.stats.passed)
        assertEquals(120, collegeRes.stats.vetoCounts[VetoReason.FORMALITY_BAND])
        assertEquals(288, collegeRes.stats.vetoCounts[VetoReason.LANE_LOCK])
        assertEquals(56, collegeRes.stats.vetoCounts[VetoReason.BULKY_HOODIE_LAYER])
        assertEquals(15, collegeRes.outfits.size)
        assertEquals(
            "Blue & White Striped Shirt + Black Straight-Fit Trousers + White & Black Sneakers",
            collegeRes.outfits[0].label(),
        )
        assertEquals(85.92, collegeRes.outfits[0].score, 0.02)
        assertEquals(
            "Black Sweatshirt + Black Baggy Trousers + White & Black Sneakers",
            collegeRes.outfits[2].label(),
        )
        assertEquals(
            "Olive Green Hoodie + Black Baggy Trousers + White & Black Sneakers",
            collegeRes.outfits[3].label(),
        )

        val dateCtx = ScoringContext(
            lane = OccasionLane.DATE,
            weather = WeatherContext(tempC = 18.0, precipProb = 0.0),
            accessoryAccent = ColorBucket.BROWN_TAN,
            mode = ScoringMode.RULES_ONLY,
        )
        val dateRes = engine.generateOutfits(closet, dateCtx, topK = 15)
        assertEquals(1440, dateRes.stats.totalCandidates)
        assertEquals(180, dateRes.stats.passed)
        assertEquals(1260, dateRes.stats.vetoCounts[VetoReason.LANE_LOCK])
        assertEquals(15, dateRes.outfits.size)
        assertEquals(
            "Blue & White Striped Shirt + Black Straight-Fit Trousers + White & Black Sneakers",
            dateRes.outfits[0].label(),
        )
        assertEquals(
            "Brown Pullover + Black Straight-Fit Trousers + White & Black Sneakers",
            dateRes.outfits[2].label(),
        )
    }

    @Test
    fun `warm JVM combinatorial benchmark evaluates 25920 outfit tuples in under 30ms`() {
        val base = loadPhase0Closet("sample_closet.json")
        val largeCloset = (0 until 3).flatMap { copyIdx ->
            base.map { g -> g.copy(id = "${g.id}_$copyIdx") }
        }
        assertEquals(54, largeCloset.size)

        val ctx = buildSampleClosetContext(OccasionLane.COLLEGE, tempC = 21.0, rainProb = 10.0)
            .copy(mode = ScoringMode.HYBRID_TASTE, totalLoggedWears = 15)

        // Warm JIT
        repeat(8) {
            engine.generateOutfits(largeCloset, ctx, topK = 15)
        }

        val timingsMs = DoubleArray(10)
        var lastTotal = 0
        var lastPassed = 0
        for (i in timingsMs.indices) {
            val res = engine.generateOutfits(largeCloset, ctx, topK = 15)
            timingsMs[i] = res.stats.elapsedMs
            lastTotal = res.stats.totalCandidates
            lastPassed = res.stats.passed
        }
        timingsMs.sort()
        val medianMs = timingsMs[timingsMs.size / 2]
        println(
            "FitFolio Benchmark: evaluated=$lastTotal combos, passed=$lastPassed, " +
                "median=${"%.2f".format(medianMs)} ms, min=${"%.2f".format(timingsMs.first())} ms, " +
                "max=${"%.2f".format(timingsMs.last())} ms",
        )

        assertTrue(lastTotal >= 15_000, "Expected >= 15,000 candidates, got $lastTotal")
        assertEquals(25_920, lastTotal)
        assertEquals(6_318, lastPassed)
        assertTrue(medianMs < 30.0, "Warm JVM median latency ${medianMs}ms exceeded 30ms target")
    }

    private fun assertFalseOrTrueCheck(actual: Boolean, expected: Boolean) {
        assertEquals(expected, actual)
    }
}
