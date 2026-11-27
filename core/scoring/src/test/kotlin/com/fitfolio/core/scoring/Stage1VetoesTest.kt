package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.garment
import com.fitfolio.core.scoring.TestFixtures.loadPhase0Closet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class Stage1VetoesTest {

    private val engine = OutfitScoringEngine.Default

    @Test
    fun `cooldown veto triggers for laundry, unavailable, or active cooldown timestamp`() {
        val top = garment("t1", slot = GarmentSlot.TOP)
        val bottom = garment("b1", slot = GarmentSlot.BOTTOM)
        val shoe = garment("s1", slot = GarmentSlot.FOOTWEAR)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, nowEpochMs = 1_000L)

        assertEquals(VetoReason.COOLDOWN, engine.checkVeto(top.copy(inLaundry = true), bottom, shoe, null, ctx))
        assertEquals(VetoReason.COOLDOWN, engine.checkVeto(top, bottom.copy(isAvailable = false), shoe, null, ctx))
        assertEquals(VetoReason.COOLDOWN, engine.checkVeto(top, bottom, shoe.copy(cooldownUntilEpochMs = 1_001L), null, ctx))
        assertNull(engine.checkVeto(top, bottom, shoe.copy(cooldownUntilEpochMs = 1_000L), null, ctx))
    }

    @Test
    fun `gym lane isolation blocks gym gear in non-gym lanes and non-gym gear in gym`() {
        val gymTop = garment(
            id = "gym_top",
            slot = GarmentSlot.TOP,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM),
        )
        val gymBottom = garment(
            id = "gym_bot",
            slot = GarmentSlot.BOTTOM,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM),
        )
        val gymShoe = garment(
            id = "gym_shoe",
            slot = GarmentSlot.FOOTWEAR,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM, OccasionLane.REGULAR),
        )
        val collegeTop = garment("col_top", slot = GarmentSlot.TOP, formality = 3, occasions = setOf(OccasionLane.COLLEGE))
        val collegeBot = garment("col_bot", slot = GarmentSlot.BOTTOM, formality = 3, occasions = setOf(OccasionLane.COLLEGE))
        val bridgeShoe = garment("bridge", slot = GarmentSlot.FOOTWEAR, formality = 3, isVersatileBridge = true)

        assertEquals(VetoReason.LANE_LOCK, engine.checkVeto(gymTop, collegeBot, bridgeShoe, null, ScoringContext(lane = OccasionLane.COLLEGE)))
        assertEquals(VetoReason.LANE_LOCK, engine.checkVeto(gymTop, collegeBot, bridgeShoe, null, ScoringContext(lane = OccasionLane.DATE)))
        assertEquals(VetoReason.LANE_LOCK, engine.checkVeto(collegeTop, gymBottom, gymShoe, null, ScoringContext(lane = OccasionLane.GYM)))
        assertNull(engine.checkVeto(gymTop, gymBottom, gymShoe, null, ScoringContext(lane = OccasionLane.GYM)))
    }

    @Test
    fun `permanent pair veto blocks any vetoed pair across all four slots`() {
        val top = garment("t_01", slot = GarmentSlot.TOP)
        val bottom = garment("b_02", slot = GarmentSlot.BOTTOM)
        val shoe = garment("s_03", slot = GarmentSlot.FOOTWEAR)
        val layer = garment("l_04", slot = GarmentSlot.LAYER)

        val ctxShoeLayerVeto = ScoringContext(
            lane = OccasionLane.COLLEGE,
            pairEdges = listOf(PairEdge.of("l_04", "s_03", vetoed = true)),
        )
        assertEquals(VetoReason.PERMANENT_PAIR_VETO, engine.checkVeto(top, bottom, shoe, layer, ctxShoeLayerVeto))
        assertNull(engine.checkVeto(top, bottom, shoe, null, ctxShoeLayerVeto))
    }

    @Test
    fun `formality band enforces max-min spread and versatile bridge 2 to 4 rule`() {
        val teeF2 = garment("tee", slot = GarmentSlot.TOP, formality = 2)
        val oxfordF4 = garment("oxford", slot = GarmentSlot.TOP, formality = 4, fabric = FabricClass.OXFORD_POPLIN)
        val trousersF4 = garment("trousers", slot = GarmentSlot.BOTTOM, formality = 4, fabric = FabricClass.WOOL)
        val gymBotF1 = garment("shorts", slot = GarmentSlot.BOTTOM, formality = 1)
        val tuxBotF5 = garment("tux", slot = GarmentSlot.BOTTOM, formality = 5)
        val bridgeSneakerF3 = garment(
            "sneaker",
            slot = GarmentSlot.FOOTWEAR,
            formality = 3,
            fabric = FabricClass.LEATHER_SUEDE,
            isVersatileBridge = true,
        )
        val bridgeF1 = garment("flipflop", slot = GarmentSlot.FOOTWEAR, formality = 1, isVersatileBridge = true)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE)

        assertEquals(VetoReason.FORMALITY_BAND, engine.checkVeto(teeF2, trousersF4, bridgeSneakerF3, null, ctx))
        assertNull(engine.checkVeto(oxfordF4, trousersF4, bridgeSneakerF3, null, ctx))
        assertEquals(VetoReason.FORMALITY_BAND, engine.checkVeto(teeF2, gymBotF1, bridgeSneakerF3, null, ctx))
        assertEquals(VetoReason.FORMALITY_BAND, engine.checkVeto(oxfordF4, tuxBotF5, bridgeSneakerF3, null, ctx))
        assertEquals(VetoReason.FORMALITY_BAND, engine.checkVeto(oxfordF4, trousersF4, bridgeF1, null, ctx))
    }

    @Test
    fun `pattern clash allows at most one busy item`() {
        val busyTop = garment("t", slot = GarmentSlot.TOP, pattern = GarmentPattern.BUSY)
        val subtleBot = garment("b", slot = GarmentSlot.BOTTOM, pattern = GarmentPattern.SUBTLE)
        val busyShoe = garment("s", slot = GarmentSlot.FOOTWEAR, pattern = GarmentPattern.BUSY)
        val solidShoe = garment("s2", slot = GarmentSlot.FOOTWEAR, pattern = GarmentPattern.SOLID)
        val ctx = ScoringContext(lane = OccasionLane.REGULAR)

        assertEquals(VetoReason.PATTERN_CLASH, engine.checkVeto(busyTop, subtleBot, busyShoe, null, ctx))
        assertNull(engine.checkVeto(busyTop, subtleBot, solidShoe, null, ctx))
    }

    @Test
    fun `double denim guardrail blocks low contrast but permits light over dark contrast 2`() {
        val whiteTee = garment("t", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val midDenimShirt = garment(
            "ds",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.MID_DENIM,
            lightnessTier = LightnessTier.MID,
            fabric = FabricClass.DENIM,
        )
        val lightDenimJacket = garment(
            "lj",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.LIGHT_DENIM,
            lightnessTier = LightnessTier.LIGHT,
            fabric = FabricClass.DENIM,
        )
        val midDenimJacket = garment(
            "mj",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.MID_DENIM,
            lightnessTier = LightnessTier.MID,
            fabric = FabricClass.DENIM,
        )
        val darkJeans = garment(
            "dj",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.DARK_DENIM,
            lightnessTier = LightnessTier.DARK,
            fabric = FabricClass.DENIM,
        )
        val shoe = garment("s", slot = GarmentSlot.FOOTWEAR, isVersatileBridge = true)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE)

        assertEquals(VetoReason.DOUBLE_DENIM_LOW_CONTRAST, engine.checkVeto(midDenimShirt, darkJeans, shoe, null, ctx))
        assertEquals(VetoReason.DOUBLE_DENIM_LOW_CONTRAST, engine.checkVeto(whiteTee, darkJeans, shoe, midDenimJacket, ctx))
        assertNull(engine.checkVeto(whiteTee, darkJeans, shoe, lightDenimJacket, ctx))
    }

    @Test
    fun `fabric clash blocks poly athletic with structured formal fabrics`() {
        val polyTop = garment("pt", slot = GarmentSlot.TOP, fabric = FabricClass.POLY_ATHLETIC)
        val cottonTop = garment("ct", slot = GarmentSlot.TOP, fabric = FabricClass.COTTON_KNIT)
        val woolBot = garment("wb", slot = GarmentSlot.BOTTOM, fabric = FabricClass.WOOL)
        val oxfordTop = garment("ot", slot = GarmentSlot.TOP, fabric = FabricClass.OXFORD_POPLIN)
        val polyShoe = garment("ps", slot = GarmentSlot.FOOTWEAR, fabric = FabricClass.POLY_ATHLETIC)
        val dressShoe = garment("ds", slot = GarmentSlot.FOOTWEAR, fabric = FabricClass.LEATHER_DRESS)
        val ctx = ScoringContext(lane = OccasionLane.REGULAR)

        assertEquals(VetoReason.FABRIC_CLASH, engine.checkVeto(polyTop, woolBot, cottonTop.copy(slot = GarmentSlot.FOOTWEAR), null, ctx))
        assertEquals(VetoReason.FABRIC_CLASH, engine.checkVeto(oxfordTop, cottonTop.copy(slot = GarmentSlot.BOTTOM), polyShoe, null, ctx))
        assertEquals(VetoReason.FABRIC_CLASH, engine.checkVeto(polyTop, cottonTop.copy(slot = GarmentSlot.BOTTOM), dressShoe, null, ctx))
        assertNull(engine.checkVeto(polyTop, cottonTop.copy(slot = GarmentSlot.BOTTOM), polyShoe, null, ctx))
    }

    @Test
    fun `weather and rain vetoes enforce heavy layer cap, cold top warmth, and rain sensitivity`() {
        val lightTee = garment("lt", slot = GarmentSlot.TOP, warmth = WarmthTier.LIGHT)
        val midPullover = garment("mp", slot = GarmentSlot.TOP, warmth = WarmthTier.MID)
        val bot = garment("b", slot = GarmentSlot.BOTTOM)
        val normalShoe = garment("ns", slot = GarmentSlot.FOOTWEAR, rainSensitive = false)
        val suedeBoot = garment("sb", slot = GarmentSlot.FOOTWEAR, rainSensitive = true)
        val midLayer = garment("ml", slot = GarmentSlot.LAYER, warmth = WarmthTier.MID)
        val heavyLayer = garment("hl", slot = GarmentSlot.LAYER, warmth = WarmthTier.HEAVY)

        assertEquals(
            VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER,
            engine.checkVeto(lightTee, bot, normalShoe, heavyLayer, ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 24.5))),
        )
        assertNull(
            engine.checkVeto(lightTee, bot, normalShoe, heavyLayer, ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 24.0))),
        )

        assertEquals(
            VetoReason.WEATHER_REQUIRES_WARM_LAYER,
            engine.checkVeto(lightTee, bot, normalShoe, null, ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 15.0))),
        )
        assertNull(
            engine.checkVeto(midPullover, bot, normalShoe, null, ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 15.0))),
        )
        assertNull(
            engine.checkVeto(lightTee, bot, normalShoe, midLayer, ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 15.0))),
        )

        assertEquals(
            VetoReason.RAIN_SENSITIVE_FOOTWEAR,
            engine.checkVeto(midPullover, bot, suedeBoot, null, ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(precipProb = 55.0))),
        )
        assertNull(
            engine.checkVeto(midPullover, bot, suedeBoot, null, ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(precipProb = 50.0))),
        )
    }

    @Test
    fun `bulky hoodie layer vetoes non-oversized layers over hoodies but allows sweatshirts`() {
        val hoodie = garment(
            "hoodie",
            slot = GarmentSlot.TOP,
            subCategory = "Hoodie",
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.FLEECE,
            warmth = WarmthTier.MID,
        )
        val smartDefaultHoodie = hoodie.copy(id = "hoodie_sd", subCategory = "Hoodie / Sweatshirt")
        val sweatshirt = garment(
            "sweatshirt",
            slot = GarmentSlot.TOP,
            subCategory = "Sweatshirt",
            formality = 2,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.FLEECE,
            warmth = WarmthTier.MID,
        )
        val bot = garment("bot", slot = GarmentSlot.BOTTOM, formality = 2, fit = GarmentFit.RELAXED_OVERSIZED)
        val shoe = garment("shoe", slot = GarmentSlot.FOOTWEAR, formality = 3, isVersatileBridge = true)
        val regJacket = garment("reg_jkt", slot = GarmentSlot.LAYER, formality = 3, fit = GarmentFit.REGULAR, warmth = WarmthTier.MID)
        val oversizedShacket = garment("shacket", slot = GarmentSlot.LAYER, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, warmth = WarmthTier.MID)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE)

        assertEquals(VetoReason.BULKY_HOODIE_LAYER, engine.checkVeto(hoodie, bot, shoe, regJacket, ctx))
        assertEquals(VetoReason.BULKY_HOODIE_LAYER, engine.checkVeto(smartDefaultHoodie, bot, shoe, regJacket, ctx))
        assertNull(engine.checkVeto(hoodie, bot, shoe, oversizedShacket, ctx))
        assertNull(engine.checkVeto(hoodie, bot, shoe, null, ctx))
        assertNull(engine.checkVeto(sweatshirt, bot, shoe, regJacket, ctx))
    }

    @Test
    fun `all 8 phase 0 sample_closet guardrail assertions pass 1-to-1`() {
        val byId = loadPhase0Closet("sample_closet.json").associateBy { it.id }

        assertEquals(
            VetoReason.LANE_LOCK,
            engine.checkVeto(
                listOf(byId.getValue("top_gym_tank"), byId.getValue("bot_dark_jeans"), byId.getValue("shoe_white_leather")),
                ScoringContext(lane = OccasionLane.COLLEGE),
            ),
        )
        assertEquals(
            VetoReason.DOUBLE_DENIM_LOW_CONTRAST,
            engine.checkVeto(
                listOf(byId.getValue("top_white_crew"), byId.getValue("bot_mid_jeans"), byId.getValue("shoe_white_leather"), byId.getValue("lay_mid_denim_jacket")),
                ScoringContext(lane = OccasionLane.COLLEGE),
            ),
        )
        assertEquals(
            VetoReason.PATTERN_CLASH,
            engine.checkVeto(
                listOf(byId.getValue("top_graphic_bright"), byId.getValue("bot_mid_jeans"), byId.getValue("shoe_black_running")),
                ScoringContext(lane = OccasionLane.REGULAR),
            ),
        )
        assertNull(
            engine.checkVeto(
                listOf(byId.getValue("top_pastel_oxford"), byId.getValue("bot_charcoal_trousers"), byId.getValue("shoe_white_leather")),
                ScoringContext(lane = OccasionLane.DATE),
            ),
        )
        assertEquals(
            VetoReason.RAIN_SENSITIVE_FOOTWEAR,
            engine.checkVeto(
                listOf(byId.getValue("top_navy_polo"), byId.getValue("bot_beige_chinos"), byId.getValue("shoe_brown_chelsea")),
                ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(precipProb = 70.0)),
            ),
        )
        assertEquals(
            VetoReason.WEATHER_REQUIRES_WARM_LAYER,
            engine.checkVeto(
                listOf(byId.getValue("top_navy_polo"), byId.getValue("bot_beige_chinos"), byId.getValue("shoe_white_leather")),
                ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 14.0)),
            ),
        )
        assertEquals(
            VetoReason.FORMALITY_BAND,
            engine.checkVeto(
                listOf(byId.getValue("top_white_crew"), byId.getValue("bot_charcoal_trousers"), byId.getValue("shoe_white_leather")),
                ScoringContext(lane = OccasionLane.COLLEGE),
            ),
        )
        val polyTopF3 = byId.getValue("top_gym_tank").copy(formality = 3, occasions = setOf(OccasionLane.REGULAR))
        val woolBotF3 = byId.getValue("bot_charcoal_trousers").copy(formality = 3, occasions = setOf(OccasionLane.REGULAR))
        assertEquals(
            VetoReason.FABRIC_CLASH,
            engine.checkVeto(
                listOf(polyTopF3, woolBotF3, byId.getValue("shoe_white_leather")),
                ScoringContext(lane = OccasionLane.REGULAR),
            ),
        )
    }
}
