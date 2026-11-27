package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.garment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Stage2RuleScorerTest {

    private val engine = OutfitScoringEngine.Default

    @Test
    fun `20x20 color harmony matrix is symmetric, bounded, and encodes exact anchors and clashes`() {
        for (c1 in ColorBucket.entries) {
            for (c2 in ColorBucket.entries) {
                val s12 = ColorHarmonyMatrix.score(c1, c2)
                val s21 = ColorHarmonyMatrix.score(c2, c1)
                assertEquals(s12, s21, 1e-12, "Asymmetry for ($c1, $c2)")
                assertTrue(s12 in -1.0..1.0, "Out of bounds score $s12 for ($c1, $c2)")
            }
        }

        assertEquals(1.0, ColorHarmonyMatrix.score(ColorBucket.NAVY, ColorBucket.BEIGE_KHAKI))
        assertEquals(1.0, ColorHarmonyMatrix.score(ColorBucket.WHITE, ColorBucket.DARK_DENIM))
        assertEquals(0.9, ColorHarmonyMatrix.score(ColorBucket.OLIVE, ColorBucket.BLACK))
        assertEquals(0.85, ColorHarmonyMatrix.score(ColorBucket.BLACK, ColorBucket.BLACK))
        assertEquals(0.4, ColorHarmonyMatrix.score(ColorBucket.BLACK, ColorBucket.BROWN_TAN))
        assertEquals(-0.6, ColorHarmonyMatrix.score(ColorBucket.BLACK, ColorBucket.NAVY))
        assertEquals(-0.45, ColorHarmonyMatrix.score(ColorBucket.OLIVE, ColorBucket.FOREST_GREEN))
        assertEquals(-0.85, ColorHarmonyMatrix.score(ColorBucket.BRIGHT_RED_ORANGE, ColorBucket.BRIGHT_BLUE_GREEN))
        assertEquals(-0.5, ColorHarmonyMatrix.score(ColorBucket.MID_DENIM, ColorBucket.MID_DENIM))
        assertEquals(0.55, ColorHarmonyMatrix.score(ColorBucket.WHITE, ColorBucket.BRIGHT_RED_ORANGE))
        assertEquals(0.15, ColorHarmonyMatrix.score(ColorBucket.BEIGE_KHAKI, ColorBucket.BRIGHT_RED_ORANGE))
    }

    @Test
    fun `monochrome black base and top-vs-layer separation penalty follow Phase 0 rules`() {
        val blackTee = garment("black_tee", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val blackTrousers = garment("black_bot", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val blackLayer = garment("black_lay", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val whiteShoe = garment("white_shoe", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val blackShoe = garment("black_shoe", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val lightGrayShoe = garment("lg_shoe", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID)

        // All-black neutral monochrome tier gets +10 bonus (92.5 + 10.0 -> clamped 100.0)
        assertEquals(100.0, Stage2RuleScorer.scoreColor(blackTee, blackTrousers, blackShoe, null), 1e-6)
        // Black base + light-gray sneakers -> black_mono_base (+5.0) = 97.5 (unclamped)
        assertEquals(97.5, Stage2RuleScorer.scoreColor(blackTee, blackTrousers, lightGrayShoe, null), 1e-6)
        // Black layer over black tee is exempt from -10.0 layer separation penalty (92.5 + 5.0 = 97.5)
        assertEquals(97.5, Stage2RuleScorer.scoreColor(blackTee, blackTrousers, lightGrayShoe, blackLayer), 1e-6)

        // Non-black top + same-color layer receives -10.0 separation penalty
        val navyPolo = garment("navy_polo", slot = GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK)
        val navyJacket = garment("navy_jkt", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK)
        val whiteTee = garment("white_tee", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val beigeChinos = garment("beige_chinos", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT)

        val navyOnNavyScore = Stage2RuleScorer.scoreColor(navyPolo, beigeChinos, whiteShoe, navyJacket)
        val whiteUnderNavyScore = Stage2RuleScorer.scoreColor(whiteTee, beigeChinos, whiteShoe, navyJacket)
        assertTrue(whiteUnderNavyScore > navyOnNavyScore, "Expected contrasting shirt under navy ($whiteUnderNavyScore) > navy-on-navy ($navyOnNavyScore)")
    }

    @Test
    fun `two-tone sneaker secondary color echo boosts or penalizes appropriately`() {
        val blueShirt = garment("blue_shirt", slot = GarmentSlot.TOP, primaryColor = ColorBucket.PASTEL_BLUE, lightnessTier = LightnessTier.LIGHT)
        val blackTrousers = garment("black_pants", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val navyShacket = garment("navy_shacket", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK)

        val whiteBlackSneaker = garment(
            "wb_shoe",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.LIGHT,
        )
        val whiteBlueSneaker = garment(
            "wn_shoe",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.LIGHT,
        )
        val whiteOliveSneaker = garment(
            "wo_shoe",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.LIGHT,
        )

        assertEquals(94.0, Stage2RuleScorer.scoreFootwear(blueShirt, blackTrousers, whiteBlackSneaker, null, null))
        assertEquals(90.0, Stage2RuleScorer.scoreFootwear(blueShirt, blackTrousers, whiteBlueSneaker, null, null))
        assertEquals(94.0, Stage2RuleScorer.scoreFootwear(blueShirt, blackTrousers, whiteBlueSneaker, navyShacket, null))
        assertEquals(94.0, Stage2RuleScorer.scoreFootwear(blueShirt, blackTrousers, whiteBlueSneaker, null, ColorBucket.NAVY))
        assertEquals(84.0, Stage2RuleScorer.scoreFootwear(blueShirt, blackTrousers, whiteOliveSneaker, null, null))
    }

    @Test
    fun `brown footwear clashes with formal black trousers while brown pullover pairs cleanly`() {
        val brownPullover = garment(
            "brown_knit",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.BROWN_TAN,
            lightnessTier = LightnessTier.MID,
            formality = 3,
        )
        val offWhiteShirt = garment(
            "cream_shirt",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
        )
        val blackKoreanPants = garment(
            "black_korean",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.WOOL,
        )
        val brownChelsea = garment(
            "brown_boot",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.BROWN_TAN,
            lightnessTier = LightnessTier.MID,
            formality = 4,
            fabric = FabricClass.LEATHER_SUEDE,
        )
        val whiteBlackSneaker = garment(
            "wb_sneaker",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            isVersatileBridge = true,
        )

        assertEquals(35.0, Stage2RuleScorer.scoreFootwear(offWhiteShirt, blackKoreanPants, brownChelsea, null, null))

        val ctx = ScoringContext(lane = OccasionLane.DATE, mode = ScoringMode.RULES_ONLY)
        val brownPulloverCandidate = engine.scoreOutfit(brownPullover, blackKoreanPants, whiteBlackSneaker, null, ctx)
        assertEquals(94.0, brownPulloverCandidate.footwearScore)
        assertEquals(84.0, brownPulloverCandidate.silhouetteScore)
        assertEquals(88.3, brownPulloverCandidate.colorScore)
        assertEquals(80.72, brownPulloverCandidate.ruleScore)
    }

    @Test
    fun `tailored-relaxed Korean and baggy silhouettes vary cleanly by lane and guardrails`() {
        val regularShirt = garment("shirt", slot = GarmentSlot.TOP, fit = GarmentFit.REGULAR)
        val oversizedTee = garment("otee", slot = GarmentSlot.TOP, fit = GarmentFit.RELAXED_OVERSIZED)
        val slimBottom = garment("slim_b", slot = GarmentSlot.BOTTOM, fit = GarmentFit.SLIM)
        val baggyBottom = garment("baggy_b", slot = GarmentSlot.BOTTOM, fit = GarmentFit.RELAXED_OVERSIZED)
        val sneaker = garment("sneaker", slot = GarmentSlot.FOOTWEAR, formality = 3)
        val dressShoe = garment("dress_shoe", slot = GarmentSlot.FOOTWEAR, formality = 4, fabric = FabricClass.LEATHER_DRESS)

        assertEquals(86.0, Stage2RuleScorer.scoreSilhouette(regularShirt, baggyBottom, sneaker, null, OccasionLane.COLLEGE))
        assertEquals(84.0, Stage2RuleScorer.scoreSilhouette(regularShirt, baggyBottom, sneaker, null, OccasionLane.DATE))
        assertEquals(92.0, Stage2RuleScorer.scoreSilhouette(oversizedTee, baggyBottom, sneaker, null, OccasionLane.OUTING))
        assertEquals(84.0, Stage2RuleScorer.scoreSilhouette(oversizedTee, baggyBottom, sneaker, null, OccasionLane.COLLEGE))
        assertEquals(70.0, Stage2RuleScorer.scoreSilhouette(oversizedTee, baggyBottom, sneaker, null, OccasionLane.DATE))
        assertEquals(25.0, Stage2RuleScorer.scoreSilhouette(oversizedTee, slimBottom, sneaker, null, OccasionLane.COLLEGE))
        assertEquals(25.0, Stage2RuleScorer.scoreSilhouette(regularShirt, baggyBottom, dressShoe, null, OccasionLane.DATE))
    }

    @Test
    fun `face undertone applies to face-adjacent layer over top and heavy layer gets warm penalty at 20C`() {
        val top = garment("t", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BRIGHT_RED_ORANGE)
        val layer = garment("l", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, warmth = WarmthTier.HEAVY)
        val bottom = garment("b", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM)
        val shoe = garment("s", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE)

        val faceMods = mapOf(
            ColorBucket.BRIGHT_RED_ORANGE to -0.6,
            ColorBucket.OLIVE to 0.8,
        )

        val noLayerWarm = engine.scoreOutfit(
            top,
            bottom,
            shoe,
            null,
            ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 20.0), faceModifiers = faceMods, mode = ScoringMode.RULES_ONLY),
        )
        assertEquals(20.0, noLayerWarm.faceScore)

        val withLayerAt19 = engine.scoreOutfit(
            top,
            bottom,
            shoe,
            layer,
            ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 19.0), faceModifiers = faceMods, mode = ScoringMode.RULES_ONLY),
        )
        val withLayerAt20 = engine.scoreOutfit(
            top,
            bottom,
            shoe,
            layer,
            ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 20.0), faceModifiers = faceMods, mode = ScoringMode.RULES_ONLY),
        )
        assertEquals(90.0, withLayerAt20.faceScore)
        assertEquals(5.0, withLayerAt19.ruleScore - withLayerAt20.ruleScore, 0.02)
    }
}
