package com.fitfolio.core.scoring

import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.FittingRoomVerdictTier
import com.fitfolio.core.scoring.TestFixtures.garment
import com.fitfolio.core.scoring.TestFixtures.loadPhase0Closet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AtelierCounterfactualEngineTest {

    private val engine = AtelierCounterfactualEngine.Default

    @Test
    fun `simulateUnblockLaundry identifies 2-item bottleneck unlocking 85-plus outfits and freeing dormant tops`() {
        val lanes = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)
        val unwornTop1 = garment(
            id = "t_unworn_1",
            name = "White Oxford",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            occasions = lanes,
        ).copy(totalWears = 0)
        val unwornTop2 = garment(
            id = "t_unworn_2",
            name = "Navy Polo",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            occasions = lanes,
        ).copy(totalWears = 0)
        val unwornTop3 = garment(
            id = "t_unworn_3",
            name = "Cream Henley",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            occasions = lanes,
        ).copy(totalWears = 0)
        val wornTop = garment(
            id = "t_worn",
            name = "Black Tee",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            occasions = lanes,
        ).copy(totalWears = 6)

        val laundryChinos = garment(
            id = "b_chinos",
            name = "Charcoal Straight Chinos",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.CHARCOAL,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fabric = FabricClass.CHINO_TWILL,
            inLaundry = true,
            occasions = lanes,
        )
        val laundryBeigeChinos = garment(
            id = "b_beige",
            name = "Beige Chinos",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.BEIGE_KHAKI,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            fabric = FabricClass.CHINO_TWILL,
            inLaundry = true,
            occasions = lanes,
        )
        val laundrySneakers = garment(
            id = "s_sneakers",
            name = "White Sneakers",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            isVersatileBridge = true,
            inLaundry = true,
            occasions = lanes,
        )
        val laundryGymShoe = garment(
            id = "s_gym",
            name = "Gym Trainers",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            fabric = FabricClass.POLY_ATHLETIC,
            inLaundry = true,
            occasions = setOf(OccasionLane.GYM),
        )

        val closet = listOf(
            unwornTop1,
            unwornTop2,
            unwornTop3,
            wornTop,
            laundryChinos,
            laundryBeigeChinos,
            laundrySneakers,
            laundryGymShoe,
        )
        val ctx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 0.0),
            mode = ScoringMode.RULES_ONLY,
        )

        val report = engine.simulateUnblockLaundry(closet, ctx, scoreThreshold = 85.0, topK = 5)
        assertEquals(0, report.baselineTotalOutfitsCount)
        assertEquals(0, report.baselineHighScoreOutfitsCount)
        assertEquals(3, report.laundryGarmentCount) // gym shoe doesn't support COLLEGE

        val best = report.bestCandidate
        assertNotNull(best)
        assertEquals(2, best!!.garmentsToClean.size)
        assertTrue(best.garmentsToClean.any { it.id == "s_sneakers" })
        assertTrue(best.unlockedHighScoreOutfitsDelta >= 3)
        assertEquals(4, best.unlockedTotalOutfitsDelta)
        assertEquals(3, best.freedDormantTopCount)
        assertEquals(setOf("t_unworn_1", "t_unworn_2", "t_unworn_3"), best.freedDormantGarmentIds.toSet())
        assertTrue(best.summary.contains("Washing"))
        assertTrue(best.summary.contains("frees 3 unworn tops"))
    }

    @Test
    fun `simulateUnblockLaundry prefers single item when second item adds zero incremental outfits`() {
        val lanes = setOf(OccasionLane.COLLEGE)
        val top1 = garment("t1", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = lanes)
        val bottomClean = garment("b_clean", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, inLaundry = true, occasions = lanes)
        val extraLayer = garment("l_useless", "Heavy Parka", GarmentSlot.LAYER, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, warmth = WarmthTier.HEAVY, inLaundry = true, occasions = setOf(OccasionLane.REGULAR))
        val shoeClean = garment("s1", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, occasions = lanes)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, weather = WeatherContext(tempC = 22.0), mode = ScoringMode.RULES_ONLY)
        val report = engine.simulateUnblockLaundry(listOf(top1, bottomClean, extraLayer, shoeClean), ctx, scoreThreshold = 85.0)
        assertEquals(1, report.topCandidates.size)
        assertEquals(listOf("b_clean"), report.bestCandidate!!.garmentsToClean.map { it.id })
    }

    @Test
    fun `analyzeSinglePointDependency triggers strictly above 60 percent and ignores optional accessory`() {
        val candidateTop = garment("t_cand", "Candidate Shirt", GarmentSlot.TOP)
        val pant1 = garment("b_1", "Charcoal Chinos", GarmentSlot.BOTTOM)
        val pant2 = garment("b_2", "Beige Chinos", GarmentSlot.BOTTOM)
        val shoe = garment("s_1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val watch = garment("acc_1", "Leather Watch", GarmentSlot.ACCESSORY)

        fun mkOutfit(idx: Int, bottom: Garment): OutfitCandidate = OutfitCandidate(
            top = candidateTop.copy(id = if (idx == 0) "t_cand" else "t_cand"),
            bottom = bottom,
            footwear = shoe,
            accessory = watch, // present in 100% of outfits, must be ignored
            score = 88.0,
            ruleScore = 88.0,
            colorScore = 88.0,
            silhouetteScore = 88.0,
            footwearScore = 88.0,
            faceScore = 88.0,
            untriedMatch = UntriedMatchMetadata(isUntried = true),
        )

        // Exact 60% boundary (6 out of 10 on pant1, 4 on pant2; shoe is excluded or varied)
        val shoe2 = garment("s_2", "Brown Boots", GarmentSlot.FOOTWEAR)
        val boundaryOutfits = List(10) { idx ->
            val bottom = if (idx < 6) pant1 else pant2
            val footwear = if (idx % 2 == 0) shoe else shoe2
            OutfitCandidate(
                top = candidateTop,
                bottom = bottom,
                footwear = footwear,
                accessory = watch,
                score = 88.0,
                ruleScore = 88.0,
                colorScore = 88.0,
                silhouetteScore = 88.0,
                footwearScore = 88.0,
                faceScore = 88.0,
                untriedMatch = UntriedMatchMetadata(isUntried = true),
            )
        }
        assertNull(engine.analyzeSinglePointDependency(boundaryOutfits, excludedGarmentId = candidateTop.id))

        // 70% (> 60%) on pant1 triggers warning while excluding candidateTop and ignoring watch
        val skewedOutfits = List(10) { idx ->
            val bottom = if (idx < 7) pant1 else pant2
            val footwear = if (idx % 2 == 0) shoe else shoe2
            OutfitCandidate(
                top = candidateTop,
                bottom = bottom,
                footwear = footwear,
                accessory = watch,
                score = 88.0,
                ruleScore = 88.0,
                colorScore = 88.0,
                silhouetteScore = 88.0,
                footwearScore = 88.0,
                faceScore = 88.0,
                untriedMatch = UntriedMatchMetadata(isUntried = true),
            )
        }
        val warning = engine.analyzeSinglePointDependency(skewedOutfits, excludedGarmentId = candidateTop.id)
        assertNotNull(warning)
        assertEquals("b_1", warning!!.bottleneckGarment.id)
        assertEquals(7, warning.dependentOutfitCount)
        assertEquals(10, warning.totalUnlockedOutfitsCount)
        assertEquals(70.0, warning.dependencySharePct, 1e-6)
        assertTrue(warning.isOverThreshold)
        assertTrue(warning.message.contains("Charcoal Chinos"))
    }

    @Test
    fun `detectSinglePointRainFailure flags single-footwear reliance in rain and suggests dry backups`() {
        val lanes = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING)
        val top1 = garment("t1", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = lanes)
        val top2 = garment("t2", "Navy Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK, occasions = lanes)
        val top3 = garment("t3", "Olive Henley", GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, occasions = lanes)
        val bottom1 = garment("b1", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, occasions = lanes)
        val bottom2 = garment("b2", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, occasions = lanes)
        val canvasSneaker = garment("s_canvas", "Canvas Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, rainSensitive = false, occasions = lanes)
        val suedeLoafers = garment("s_suede", "Suede Loafers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, lightnessTier = LightnessTier.MID, rainSensitive = true, occasions = lanes)
        val dryBoots = garment("s_boots", "Chelsea Leather Boots", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, rainSensitive = false, isVersatileBridge = true, occasions = lanes)

        // Capsule with only Canvas Sneakers for 5 days, while daily forecast has 60% rain
        val request5d = TripPackRequest(
            days = 5,
            targetTempC = 20.0,
            precipProb = 20.0,
            laneCounts = mapOf(OccasionLane.COLLEGE to 5),
        )
        val drySolvedPlan = SetCoverPackingSolver.solve(
            closet = listOf(top1, top2, top3, bottom1, bottom2, canvasSneaker),
            request = request5d,
        )
        val rainyForecasts = listOf(
            DailyWeatherForecast("2026-12-11", 15.0, 21.0, precipProbPct = 10),
            DailyWeatherForecast("2026-12-12", 14.0, 19.0, precipProbPct = 60),
        )
        val rainAudit = engine.detectSinglePointRainFailure(
            plan = drySolvedPlan,
            request = request5d,
            dailyForecasts = rainyForecasts,
            closet = listOf(top1, top2, top3, bottom1, bottom2, canvasSneaker, suedeLoafers, dryBoots),
        )
        assertTrue(rainAudit.hasSinglePointRainFailure)
        assertTrue(rainAudit.hasSinglePointFootwearReliance)
        assertEquals("s_canvas", rainAudit.singleFootwearReliance?.id)
        assertEquals(60.0, rainAudit.maxPrecipProbPct, 1e-6)
        assertEquals(1, rainAudit.rainyDaysCount)
        assertEquals(listOf("s_boots"), rainAudit.suggestedBackupGarments.map { it.id })
        assertTrue(rainAudit.warnings.any { it.contains("100% of 5 days depend on Canvas Sneakers") })

        // Rain-sensitive footwear flagged explicitly even when not alone
        val suedeOutfit = OutfitScoringEngine.Default.scoreOutfit(
            top = top1,
            bottom = bottom1,
            footwear = suedeLoafers,
            context = ScoringContext(lane = OccasionLane.COLLEGE),
        )
        val suedePlan = drySolvedPlan.copy(
            garments = drySolvedPlan.garments + suedeLoafers,
            packedBySlot = drySolvedPlan.packedBySlot + (GarmentSlot.FOOTWEAR to listOf(canvasSneaker, suedeLoafers)),
            coveredOutfitsByLane = drySolvedPlan.coveredOutfitsByLane + (
                OccasionLane.COLLEGE to (drySolvedPlan.coveredOutfitsByLane[OccasionLane.COLLEGE].orEmpty() + suedeOutfit)
            ),
        )
        val suedeAudit = engine.detectSinglePointRainFailure(suedePlan, request5d, rainyForecasts)
        assertTrue(suedeAudit.hasSinglePointRainFailure)
        assertFalse(suedeAudit.hasSinglePointFootwearReliance)
        assertEquals(listOf("s_suede"), suedeAudit.rainSensitiveFootwear.map { it.id })

        // Safe multi-shoe capsule on a dry trip has zero rain failure
        val dryBootsOutfit = OutfitScoringEngine.Default.scoreOutfit(
            top = top2,
            bottom = bottom2,
            footwear = dryBoots,
            context = ScoringContext(lane = OccasionLane.COLLEGE),
        )
        val safeDryPlan = drySolvedPlan.copy(
            garments = drySolvedPlan.garments + dryBoots,
            packedBySlot = drySolvedPlan.packedBySlot + (GarmentSlot.FOOTWEAR to listOf(canvasSneaker, dryBoots)),
            coveredOutfitsByLane = drySolvedPlan.coveredOutfitsByLane + (
                OccasionLane.COLLEGE to (drySolvedPlan.coveredOutfitsByLane[OccasionLane.COLLEGE].orEmpty() + dryBootsOutfit)
            ),
        )
        val dryAudit = engine.detectSinglePointRainFailure(
            plan = safeDryPlan,
            tripDays = 5,
            precipProbPct = 10.0,
        )
        assertFalse(dryAudit.hasSinglePointRainFailure)
        assertFalse(dryAudit.hasSinglePointFootwearReliance)
        assertTrue(dryAudit.rainSensitiveFootwear.isEmpty())
    }

    @Test
    fun `evaluateWeatherShiftRisk returns null when valid and computes highest-scoring veto-free swap when broken`() {
        val lanes = setOf(OccasionLane.COLLEGE, OccasionLane.DATE)
        val top = garment("t1", "Cream Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, lightnessTier = LightnessTier.LIGHT, warmth = WarmthTier.LIGHT, formality = 3, occasions = lanes)
        val bottom = garment("b1", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, formality = 3, occasions = lanes)
        val loafers = garment("s_loafers", "Suede Loafers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, lightnessTier = LightnessTier.MID, formality = 4, fabric = FabricClass.LEATHER_DRESS, rainSensitive = true, occasions = lanes)
        val chelseaBoots = garment("s_boots", "Chelsea Boots", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, formality = 4, fabric = FabricClass.LEATHER_DRESS, rainSensitive = false, occasions = lanes)
        val whiteSneakers = garment("s_white", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, formality = 3, isVersatileBridge = true, rainSensitive = false, occasions = lanes)
        val trench = garment("l_trench", "Olive Overshirt", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, warmth = WarmthTier.MID, fit = GarmentFit.RELAXED_OVERSIZED, formality = 3, occasions = lanes)
        val puffer = garment("l_puffer", "Heavy Puffer", GarmentSlot.LAYER, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, warmth = WarmthTier.HEAVY, fit = GarmentFit.RELAXED_OVERSIZED, formality = 2, occasions = lanes)

        val closet = listOf(top, bottom, loafers, chelseaBoots, whiteSneakers, trench, puffer)
        val planned = PlannedOutfit(
            dateIso = "2026-12-10",
            lane = OccasionLane.DATE,
            topId = top.id,
            bottomId = bottom.id,
            footwearId = loafers.id,
            createdAtEpochMs = 1_000L,
        )

        // 1. Dry mild weather -> still valid -> returns null
        assertNull(
            engine.evaluateWeatherShiftRisk(
                plannedOutfit = planned,
                closet = closet,
                freshWeather = WeatherContext(tempC = 20.0, precipProb = 15.0),
            ),
        )

        // 2. Sudden 75% rain -> RAIN_SENSITIVE_FOOTWEAR -> dry footwear swap
        val rainRisk = engine.evaluateWeatherShiftRisk(
            plannedOutfit = planned,
            closet = closet,
            freshWeather = WeatherContext(tempC = 20.0, precipProb = 75.0),
        )
        assertNotNull(rainRisk)
        assertEquals(VetoReason.RAIN_SENSITIVE_FOOTWEAR, rainRisk!!.vetoReason)
        assertNotNull(rainRisk.repairedOutfit)
        assertFalse(rainRisk.repairedOutfit!!.footwear.rainSensitive)
        assertNotNull(rainRisk.proposal)
        assertTrue(rainRisk.proposal!!.verifiedVetoFree)
        assertTrue(rainRisk.proposal!!.mutations.any { it.slot == GarmentSlot.FOOTWEAR })

        // 3. Sudden cold snap (12°C) -> WEATHER_REQUIRES_WARM_LAYER -> adds layer
        val coldRisk = engine.evaluateWeatherShiftRisk(
            plannedOutfit = planned.copy(footwearId = whiteSneakers.id),
            closet = closet,
            freshWeather = WeatherContext(tempC = 12.0, precipProb = 10.0),
        )
        assertNotNull(coldRisk)
        assertEquals(VetoReason.WEATHER_REQUIRES_WARM_LAYER, coldRisk!!.vetoReason)
        assertNotNull(coldRisk.repairedOutfit?.layer)
        assertTrue(coldRisk.proposal!!.mutations.any { it.slot == GarmentSlot.LAYER && it.actionLabel == "Add Layer" })

        // 4. Simultaneous cold + rain -> repairs both layer and footwear!
        val coldRainRisk = engine.evaluateWeatherShiftRisk(
            plannedOutfit = planned,
            closet = closet,
            freshWeather = WeatherContext(tempC = 12.0, precipProb = 80.0),
        )
        assertNotNull(coldRainRisk)
        assertNotNull(coldRainRisk!!.repairedOutfit)
        assertFalse(coldRainRisk.repairedOutfit!!.footwear.rainSensitive)
        assertNotNull(coldRainRisk.repairedOutfit!!.layer)

        // 5. Heat wave with heavy layer -> WEATHER_TOO_WARM_FOR_HEAVY_LAYER -> removes or swaps layer
        val hotRisk = engine.evaluateWeatherShiftRisk(
            plannedOutfit = planned.copy(footwearId = whiteSneakers.id, layerId = puffer.id),
            closet = closet,
            freshWeather = WeatherContext(tempC = 28.0, precipProb = 0.0),
        )
        assertNotNull(hotRisk)
        assertEquals(VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER, hotRisk!!.vetoReason)
        assertNotNull(hotRisk.repairedOutfit)
        assertTrue(hotRisk.repairedOutfit!!.layer?.warmth != WarmthTier.HEAVY)
    }

    @Test
    fun `buildDormantGemChallenge prioritizes 30-day unworn clean pieces for up to 3 days`() {
        val dayMs = 24L * 60L * 60L * 1000L
        val now = 100L * dayMs
        val lanes = setOf(OccasionLane.COLLEGE)

        val gemOld1 = garment("t_old1", "Old Unworn Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 45 * dayMs)
        val gemOld2 = garment("t_old2", "Old Unworn Polo", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 31 * dayMs)
        val gemNew = garment("t_new", "Recent Unworn Tee", GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 5 * dayMs)
        val gemNew2 = garment("t_new2", "Fourth Unworn Tee", GarmentSlot.TOP, primaryColor = ColorBucket.CHARCOAL, lightnessTier = LightnessTier.DARK, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 3 * dayMs)
        val gemDirty = garment("t_dirty", "Dirty Unworn", GarmentSlot.TOP, inLaundry = true, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 60 * dayMs)
        val gemDraft = garment("t_draft", "Draft Unworn", GarmentSlot.TOP, isDraft = true, occasions = lanes).copy(totalWears = 0, createdAtEpochMs = now - 60 * dayMs)
        val wornBottom = garment("b1", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, occasions = lanes).copy(totalWears = 10, createdAtEpochMs = now - 90 * dayMs)
        val wornShoe = garment("s1", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, occasions = lanes).copy(totalWears = 15, createdAtEpochMs = now - 90 * dayMs)

        val closet = listOf(gemOld1, gemOld2, gemNew, gemNew2, gemDirty, gemDraft, wornBottom, wornShoe)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, nowEpochMs = now, mode = ScoringMode.RULES_ONLY)

        val challenge = engine.buildDormantGemChallenge(
            closet = closet,
            context = ctx,
            maxDays = 3,
            startDateIso = "2026-12-30",
        )

        assertEquals(3, challenge.days.size)
        assertEquals(2, challenge.prioritized30DayCount)
        assertEquals(4, challenge.totalDormantCleanCount)
        assertEquals(listOf("t_old1", "t_old2", "t_new"), challenge.dormantGarments.map { it.id })
        assertEquals(listOf("2026-12-30", "2026-12-31", "2027-01-01"), challenge.days.map { it.targetDateIso })
        assertTrue(challenge.days.all { it.plannedOutfit != null })
        assertFalse(challenge.dormantGarments.any { it.id == "t_dirty" || it.id == "t_draft" })
    }

    @Test
    fun `evaluateFittingRoomVerdict computes tier, duplicate check, dependency warning, and cost per wear`() {
        val lanes = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING)
        val candidate = garment("cand_top", "Linen Camp Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, lightnessTier = LightnessTier.LIGHT, occasions = lanes)
        val onlyPant = garment("b_only", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, occasions = lanes)
        val shoe = garment("s1", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, occasions = lanes)
        val ownedTwin = garment("t_twin", "Cream Resort Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, lightnessTier = LightnessTier.LIGHT, occasions = lanes).copy(totalWears = 14)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.RULES_ONLY)
        val verdict = engine.evaluateFittingRoomVerdict(
            candidate = candidate,
            closet = listOf(onlyPant, shoe, ownedTwin),
            context = ctx,
            nearDuplicates = listOf(NearDuplicateMatch(ownedTwin, cosineSimilarity = 0.89f)),
            retailPriceAmount = 60.0,
            careTagInfo = CareTagInfo(careWarnings = listOf("Dry clean only")),
        )
        assertEquals(FittingRoomVerdictTier.SLEEP_ON_IT, verdict.tier)
        assertEquals("SLEEP ON IT", verdict.headline)
        assertEquals(1, verdict.nearDuplicates.size)
        assertEquals("b_only", verdict.singlePointDependency?.bottleneckGarment?.id)
        assertNotNull(verdict.projectedCostPerWear)
        assertEquals(listOf("Dry clean only"), verdict.careRiskWarnings)
    }

    @Test
    fun `15k combinatorial scoring benchmark remains well under 30ms with counterfactual engine loaded`() {
        val base = loadPhase0Closet("sample_closet.json")
        val largeCloset = (0 until 3).flatMap { copyIdx ->
            base.map { g -> g.copy(id = "${g.id}_$copyIdx") }
        }
        val ctx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 10.0),
            mode = ScoringMode.HYBRID_TASTE,
            totalLoggedWears = 15,
        )

        repeat(6) {
            OutfitScoringEngine.Default.generateOutfits(largeCloset, ctx, topK = 15)
        }
        val timingsMs = DoubleArray(7)
        var lastTotal = 0
        for (i in timingsMs.indices) {
            val res = OutfitScoringEngine.Default.generateOutfits(largeCloset, ctx, topK = 15)
            timingsMs[i] = res.stats.elapsedMs
            lastTotal = res.stats.totalCandidates
        }
        timingsMs.sort()
        val medianMs = timingsMs[timingsMs.size / 2]
        assertTrue(lastTotal >= 15_000, "Expected >= 15,000 combos, got $lastTotal")
        assertTrue(medianMs < 30.0, "Expected < 30ms median latency, got $medianMs ms")
    }
}
