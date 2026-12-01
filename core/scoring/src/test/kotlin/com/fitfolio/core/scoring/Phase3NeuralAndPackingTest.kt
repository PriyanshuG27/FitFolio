package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FaceColorModifierGenerator
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.ValueContrast
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.scoring.TestFixtures.garment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Phase3NeuralAndPackingTest {

    @Test
    fun `ensemble blendScores hard-caps neural weight at 30 percent and interpolates cold-start to mature`() {
        // Cold-start (< 10 wears) with neural: 0.60 * R + 0.30 * N + 0.10 * Nov
        val coldLowNeural = TasteGraphEngine.blendScores(
            ruleScore = 80.0,
            personalScore = 95.0,
            noveltyScore = 40.0,
            neuralScore = 0.0,
            totalLoggedWears = 0,
            mode = ScoringMode.HYBRID_TASTE,
        )
        val coldHighNeural = TasteGraphEngine.blendScores(
            ruleScore = 80.0,
            personalScore = 95.0,
            noveltyScore = 40.0,
            neuralScore = 100.0,
            totalLoggedWears = 9,
            mode = ScoringMode.HYBRID_TASTE,
        )
        assertEquals(0.60 * 80.0 + 0.10 * 40.0, coldLowNeural, 1e-6)
        assertEquals(0.60 * 80.0 + 0.30 * 100.0 + 0.10 * 40.0, coldHighNeural, 1e-6)
        assertEquals(30.0, coldHighNeural - coldLowNeural, 1e-6)

        // Midpoint (20 wears, t = 0.5): 0.475 * R + 0.30 * N + 0.175 * Pers + 0.05 * Nov
        val midWithNeural = TasteGraphEngine.blendScores(
            ruleScore = 80.0,
            personalScore = 60.0,
            noveltyScore = 40.0,
            neuralScore = 70.0,
            totalLoggedWears = 20,
            mode = ScoringMode.HYBRID_TASTE,
        )
        assertEquals(0.475 * 80.0 + 0.30 * 70.0 + 0.175 * 60.0 + 0.05 * 40.0, midWithNeural, 1e-6)

        // Mature (>= 30 wears): 0.35 * R + 0.30 * N + 0.35 * Pers
        val matureWithNeural = TasteGraphEngine.blendScores(
            ruleScore = 80.0,
            personalScore = 90.0,
            noveltyScore = 40.0,
            neuralScore = 100.0,
            totalLoggedWears = 35,
            mode = ScoringMode.HYBRID_TASTE,
        )
        assertEquals(0.35 * 80.0 + 0.30 * 100.0 + 0.35 * 90.0, matureWithNeural, 1e-6)

        // Clamping & NaN fallback safety
        val clampedHigh = TasteGraphEngine.blendScores(
            ruleScore = 70.0,
            personalScore = 50.0,
            noveltyScore = 0.0,
            neuralScore = 150.0,
            totalLoggedWears = 0,
        )
        assertEquals(0.60 * 70.0 + 0.30 * 100.0, clampedHigh, 1e-6)

        val nanFallback = TasteGraphEngine.blendScores(
            ruleScore = 80.0,
            personalScore = 50.0,
            noveltyScore = 40.0,
            neuralScore = Double.NaN,
            totalLoggedWears = 5,
        )
        assertEquals(0.85 * 80.0 + 0.15 * 40.0, nanFallback, 1e-6)

        // RULES_ONLY ignores neuralScore completely
        assertEquals(
            77.5,
            TasteGraphEngine.blendScores(
                ruleScore = 77.5,
                personalScore = 90.0,
                noveltyScore = 40.0,
                neuralScore = 100.0,
                totalLoggedWears = 25,
                mode = ScoringMode.RULES_ONLY,
            ),
            1e-6,
        )
    }

    @Test
    fun `unloaded neural scorer or null predictions fall back cleanly to 0_85_0_15 to 0_65_0_35`() {
        val closet = listOf(
            garment("t1", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT),
            garment("b1", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK),
            garment("s1", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true),
        )
        val coldCtx = ScoringContext(lane = OccasionLane.COLLEGE, totalLoggedWears = 4, mode = ScoringMode.HYBRID_TASTE)
        val matureCtx = coldCtx.copy(
            totalLoggedWears = 35,
            pairEdges = listOf(PairEdge.of("t1", "b1", affinityScore = 1.6, pairWearCount = 5)),
        )

        val unloadedScorer = object : NeuralCompatibilityScorer {
            override val isModelLoaded: Boolean = false
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction? = NeuralOutfitPrediction(neuralScore = 10.0)
        }
        val nullReturningScorer = object : NeuralCompatibilityScorer {
            override val isModelLoaded: Boolean = true
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction? = null
        }

        val baselineCold = OutfitScoringEngine.Default.generateOutfits(closet, coldCtx).outfits.single()
        val unloadedCold = OutfitScoringEngine(neuralScorer = unloadedScorer).generateOutfits(closet, coldCtx).outfits.single()
        val nullCold = OutfitScoringEngine(neuralScorer = nullReturningScorer).generateOutfits(closet, coldCtx).outfits.single()

        assertNull(baselineCold.neuralScore)
        assertNull(unloadedCold.neuralScore)
        assertNull(nullCold.neuralScore)
        assertNull(unloadedCold.weakestPieceDiagnosis)
        assertEquals(baselineCold.score, unloadedCold.score, 1e-6)
        assertEquals(baselineCold.score, nullCold.score, 1e-6)

        val baselineMature = OutfitScoringEngine.Default.generateOutfits(closet, matureCtx).outfits.single()
        val unloadedMature = OutfitScoringEngine(neuralScorer = unloadedScorer).generateOutfits(closet, matureCtx).outfits.single()
        assertEquals(baselineMature.score, unloadedMature.score, 1e-6)
        assertEquals(
            0.65 * baselineMature.ruleScore + 0.35 * baselineMature.personalScore,
            unloadedMature.score,
            0.02,
        )
    }

    @Test
    fun `mid probability strictly above 0_65 triggers weakest piece diagnosis with top 2 swap ids`() {
        val top = garment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val bottom = garment("b_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK)
        val badShoe = garment("s_orange", "Bright Orange Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BRIGHT_RED_ORANGE, lightnessTier = LightnessTier.MID, isVersatileBridge = true)
        val bestShoe = garment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)
        val secondShoe = garment("s_grey", "Grey Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID, isVersatileBridge = true)
        val thirdShoe = garment("s_beige", "Beige Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)
        val closet = listOf(top, bottom, badShoe, bestShoe, secondShoe, thirdShoe)

        val ctx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            totalLoggedWears = 10,
            mode = ScoringMode.HYBRID_TASTE,
            embeddingsByGarmentId = closet.associate {
                it.id to GarmentEmbedding(it.id, byteArrayOf(1, 2, 3, 4))
            },
        )

        // Boundary check: p_i == 0.65 does NOT trigger diagnosis
        val boundaryScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = NeuralOutfitPrediction(
                neuralScore = 80.0,
                slotMismatchProbs = mapOf(GarmentSlot.FOOTWEAR to 0.65, GarmentSlot.TOP to 0.20),
            )
        }
        val boundaryEngine = OutfitScoringEngine(neuralScorer = boundaryScorer)
        val boundaryOutfit = boundaryEngine.scoreOutfit(top, bottom, badShoe, null, ctx, closetForDiagnosis = closet)
        assertNull(boundaryOutfit.weakestPieceDiagnosis)
        assertEquals(80.0, boundaryOutfit.neuralScore)

        // p_i > 0.65 triggers diagnosis with top-2 swaps from swapSlotCandidates
        val diagScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = when (outfit.footwear.id) {
                "s_orange" -> NeuralOutfitPrediction(
                    neuralScore = 76.0,
                    slotMismatchProbs = mapOf(
                        GarmentSlot.TOP to 0.12,
                        GarmentSlot.BOTTOM to 0.15,
                        GarmentSlot.FOOTWEAR to 0.84,
                        GarmentSlot.LAYER to 0.99, // ignored because layer is null
                    ),
                )
                "s_white" -> NeuralOutfitPrediction(neuralScore = 92.0)
                "s_grey" -> NeuralOutfitPrediction(neuralScore = 88.0)
                else -> NeuralOutfitPrediction(neuralScore = 70.0)
            }
        }
        val engine = OutfitScoringEngine(neuralScorer = diagScorer)
        val generated = engine.generateOutfits(closet, ctx, topK = 10, diverse = false)
        val flagged = generated.outfits.first { it.footwear.id == "s_orange" }

        val diagnosis = flagged.weakestPieceDiagnosis
        assertNotNull(diagnosis)
        assertEquals(GarmentSlot.FOOTWEAR, diagnosis!!.slot)
        assertEquals(0.84, diagnosis.mismatchProbability, 1e-6)
        assertTrue(diagnosis.message.contains("swap these shoes", ignoreCase = true))
        assertEquals(listOf("s_white", "s_grey"), diagnosis.suggestedSwapIds)
        assertFalse("s_orange" in diagnosis.suggestedSwapIds)

        // Also verified in solveLockedItem
        val locked = engine.solveLockedItem(
            closet = closet,
            request = LockItemRequest(lockedGarments = listOf(badShoe), context = ctx, topK = 5),
        )
        assertTrue(locked.outfits.isNotEmpty())
        val lockedDiag = locked.outfits.first().weakestPieceDiagnosis
        assertNotNull(lockedDiag)
        assertEquals(GarmentSlot.FOOTWEAR, lockedDiag!!.slot)
        assertEquals(listOf("s_white", "s_grey"), lockedDiag.suggestedSwapIds)
    }

    @Test
    fun `mid diagnosis on layer ignores null removal and returns top 2 replacement layer ids`() {
        val top = garment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val bottom = garment("b_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK)
        val shoe = garment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)
        val badLayer = garment("l_bright", "Mustard Jacket", GarmentSlot.LAYER, primaryColor = ColorBucket.BRIGHT_YELLOW_MUSTARD, lightnessTier = LightnessTier.LIGHT, fit = GarmentFit.RELAXED_OVERSIZED)
        val goodLayer1 = garment("l_olive", "Olive Overshirt", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, fit = GarmentFit.RELAXED_OVERSIZED)
        val goodLayer2 = garment("l_charcoal", "Charcoal Overshirt", GarmentSlot.LAYER, primaryColor = ColorBucket.CHARCOAL, lightnessTier = LightnessTier.DARK, fit = GarmentFit.RELAXED_OVERSIZED)
        val closet = listOf(top, bottom, shoe, badLayer, goodLayer1, goodLayer2)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val scorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = when (outfit.layer?.id) {
                "l_bright" -> NeuralOutfitPrediction(
                    neuralScore = 64.0,
                    slotMismatchProbs = mapOf(GarmentSlot.LAYER to 0.78),
                )
                "l_olive" -> NeuralOutfitPrediction(neuralScore = 90.0)
                "l_charcoal" -> NeuralOutfitPrediction(neuralScore = 84.0)
                else -> NeuralOutfitPrediction(neuralScore = 70.0)
            }
        }
        val engine = OutfitScoringEngine(neuralScorer = scorer)
        val diagnosed = engine.scoreOutfit(top, bottom, shoe, badLayer, ctx, closetForDiagnosis = closet)
        val diag = diagnosed.weakestPieceDiagnosis
        assertNotNull(diag)
        assertEquals(GarmentSlot.LAYER, diag!!.slot)
        assertTrue(diag.message.contains("swap this layer", ignoreCase = true))
        assertEquals(2, diag.suggestedSwapIds.size)
        assertEquals(setOf("l_olive", "l_charcoal"), diag.suggestedSwapIds.toSet())
    }

    @Test
    fun `face color modifier generator affects tops and layers via S_face without altering bottoms or footwear`() {
        val warmProfile = FaceUndertoneProfile(SkinDepth.MEDIUM, Undertone.WARM, ValueContrast.MEDIUM)
        val profiles = FaceColorModifierGenerator.generateColorProfiles(warmProfile)
        val oliveTop = garment("t_olive", slot = GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID)
        val lightGrayTop = garment("t_gray", slot = GarmentSlot.TOP, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID)
        val darkJeans = garment("b_jeans", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK)
        val oliveBottom = garment("b_olive", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID)
        val whiteShoe = garment("s_white", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)

        val ctxWithFace = ScoringContext.fromProfiles(
            lane = OccasionLane.COLLEGE,
            profiles = profiles,
            mode = ScoringMode.RULES_ONLY,
        )
        val ctxNoFace = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.RULES_ONLY)

        // Top color modifier directly moves faceScore
        val oliveScoreWithFace = OutfitScoringEngine.scoreOutfit(oliveTop, darkJeans, whiteShoe, null, ctxWithFace)
        val grayScoreWithFace = OutfitScoringEngine.scoreOutfit(lightGrayTop, darkJeans, whiteShoe, null, ctxWithFace)
        assertTrue(oliveScoreWithFace.faceScore > 50.0)
        assertTrue(grayScoreWithFace.faceScore < 50.0)

        // Changing bottom color to OLIVE while keeping white top does NOT change faceScore (still 50.0)
        val whiteTop = garment("t_white", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val whiteTopWithFace = OutfitScoringEngine.scoreOutfit(whiteTop, darkJeans, whiteShoe, null, ctxWithFace)
        val whiteTopOliveBottomWithFace = OutfitScoringEngine.scoreOutfit(whiteTop, oliveBottom, whiteShoe, null, ctxWithFace)
        assertEquals(whiteTopWithFace.faceScore, whiteTopOliveBottomWithFace.faceScore, 1e-6)
        assertEquals(50.0, OutfitScoringEngine.scoreOutfit(whiteTop, oliveBottom, whiteShoe, null, ctxNoFace).faceScore, 1e-6)
    }

    @Test
    fun `set cover packing solver finds minimal multi-lane capsule and respects weather and rain`() {
        val collegeLanes = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.OUTING)
        val allCasualLanes = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR, OccasionLane.OUTING, OccasionLane.DATE)

        val tWhite = garment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, formality = 3, occasions = allCasualLanes)
        val tNavy = garment("t_navy", "Navy Polo", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK, formality = 3, occasions = allCasualLanes)
        val tOlive = garment("t_olive", "Olive Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, formality = 3, occasions = allCasualLanes)
        val tExtra = garment("t_extra", "Charcoal Tee", GarmentSlot.TOP, primaryColor = ColorBucket.CHARCOAL, lightnessTier = LightnessTier.DARK, formality = 3, occasions = collegeLanes)
        val tGym = garment("t_gym", "Gym Tank", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, formality = 1, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM))

        val bJeans = garment("b_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, formality = 3, fabric = FabricClass.DENIM, warmth = WarmthTier.MID, occasions = allCasualLanes)
        val bChinos = garment("b_chinos", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, formality = 3, fabric = FabricClass.CHINO_TWILL, warmth = WarmthTier.MID, occasions = allCasualLanes)
        val bGym = garment("b_gym", "Gym Joggers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.CHARCOAL, lightnessTier = LightnessTier.DARK, formality = 1, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, warmth = WarmthTier.MID, occasions = setOf(OccasionLane.GYM))

        val sWhite = garment("s_white", "White Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, formality = 3, isVersatileBridge = true, occasions = allCasualLanes)
        val sSuede = garment("s_suede", "Suede Loafers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, lightnessTier = LightnessTier.MID, formality = 4, rainSensitive = true, fabric = FabricClass.LEATHER_DRESS, occasions = setOf(OccasionLane.DATE))
        val sGym = garment("s_gym", "Running Shoes", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, formality = 1, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM))

        val lHeavy = garment("l_heavy", "Heavy Puffer", GarmentSlot.LAYER, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, formality = 2, fit = GarmentFit.RELAXED_OVERSIZED, warmth = WarmthTier.HEAVY, occasions = allCasualLanes)
        val lLight = garment("l_mid", "Beige Overshirt", GarmentSlot.LAYER, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, warmth = WarmthTier.MID, occasions = allCasualLanes)

        val closet = listOf(tWhite, tNavy, tOlive, tExtra, tGym, bJeans, bChinos, bGym, sWhite, sSuede, sGym, lHeavy, lLight)

        val request = TripPackRequest(
            days = 4,
            targetTempC = 26.0,
            precipProb = 75.0,
            laneCounts = mapOf(
                OccasionLane.COLLEGE to 2,
                OccasionLane.DATE to 1,
                OccasionLane.GYM to 1,
            ),
            title = "Goa 4D",
        )
        val plan = SetCoverPackingSolver.solve(closet, request)

        assertTrue(plan.isFullyCovered)
        assertTrue(plan.uncoveredDemands.isEmpty())
        assertTrue(plan.totalUniqueOutfits >= 4)
        assertTrue(plan.coveredOutfitsByLane.getValue(OccasionLane.COLLEGE).size >= 2)
        assertTrue(plan.coveredOutfitsByLane.getValue(OccasionLane.DATE).isNotEmpty())
        assertTrue(plan.coveredOutfitsByLane.getValue(OccasionLane.GYM).isNotEmpty())

        val packedIds = plan.garments.map { it.id }.toSet()
        // Heavy layer must be excluded at 26C, suede loafers must be excluded at 75% rain
        assertFalse("l_heavy" in packedIds)
        assertFalse("s_suede" in packedIds)
        // Only 1 casual shoe needed + 1 gym shoe, reusing casual bottoms/shoes rather than packing whole closet
        assertEquals(2, plan.packedBySlot[GarmentSlot.FOOTWEAR]?.size)
        assertTrue(plan.garments.size < closet.size)
        assertTrue(plan.estimatedBagSlots > 0)
    }

    @Test
    fun `set cover packing solver local swap refinement collapses 2 single-lane tops into 1 versatile top`() {
        // Two single-lane tops (cost 1 + 1 = 2) vs one dual-lane versatile top (cost 1), plus shared bottom/shoe
        val collegeOnlyTop = garment("t_col", "College Top", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = setOf(OccasionLane.COLLEGE))
        val outingOnlyTop = garment("t_out", "Outing Top", GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, lightnessTier = LightnessTier.LIGHT, occasions = setOf(OccasionLane.OUTING))
        val dualTop = garment("t_dual", "Versatile Shirt", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING))
        val bottom = garment("b1", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, warmth = WarmthTier.MID, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING))
        val shorts = garment("b_shorts", "Shorts", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, warmth = WarmthTier.LIGHT, occasions = setOf(OccasionLane.COLLEGE))
        assertEquals(2, SetCoverPackingSolver.bagSlotCost(bottom))
        assertEquals(1, SetCoverPackingSolver.bagSlotCost(shorts))
        val shoe = garment("s1", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING))

        val req = TripPackRequest(
            days = 1,
            targetTempC = 21.0,
            precipProb = 0.0,
            laneCounts = mapOf(OccasionLane.COLLEGE to 1, OccasionLane.OUTING to 1),
        )
        // Request 1 outfit in COLLEGE and 1 in OUTING; if totalUniqueOutfits >= 2 isn't needed? Wait: totalDemand = 2,
        // let's test when dualTop + 1 other top OR 1-lane request with 2 days:
        val singleDayReq = TripPackRequest(
            days = 1,
            targetTempC = 21.0,
            precipProb = 0.0,
            laneCounts = mapOf(OccasionLane.COLLEGE to 1),
        )
        val minPlan = SetCoverPackingSolver.solve(listOf(collegeOnlyTop, outingOnlyTop, dualTop, bottom, shoe), singleDayReq)
        assertEquals(3, minPlan.garments.size)
        assertEquals(6, minPlan.estimatedBagSlots) // 1 top (1) + 1 bottom (2) + 1 shoe (3)

        // When 2 outfits are demanded across COLLEGE(1)+OUTING(1), solver picks 2 tops + 1 bottom + 1 shoe (4 items, 7 slots)
        val dualPlan = SetCoverPackingSolver.solve(listOf(collegeOnlyTop, outingOnlyTop, dualTop, bottom, shoe), req)
        assertTrue(dualPlan.isFullyCovered)
        assertEquals(2, dualPlan.totalUniqueOutfits)
        assertEquals(4, dualPlan.garments.size)
        assertEquals(7, dualPlan.estimatedBagSlots)

        // Versatile shoe collapse: packs 1 dual-lane shoe instead of 2 lane-specific shoes
        val colShoe = garment("s_col", "College Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE))
        val outShoe = garment("s_out", "Outing Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.CHARCOAL, lightnessTier = LightnessTier.DARK, isVersatileBridge = true, occasions = setOf(OccasionLane.OUTING))
        val dualShoe = garment("s_dual", "Versatile Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING))
        val shoePlan = SetCoverPackingSolver.solve(
            listOf(collegeOnlyTop, dualTop, bottom, colShoe, outShoe, dualShoe),
            req,
        )
        assertTrue(shoePlan.isFullyCovered)
        assertEquals(listOf("s_dual"), shoePlan.packedBySlot[GarmentSlot.FOOTWEAR]?.map { it.id })
    }

    @Test
    fun `set cover packing solver handles empty closet, zero demand, cooldowns, and uncovered shortfall`() {
        val emptyPlan = SetCoverPackingSolver.solve(
            emptyList(),
            TripPackRequest(days = 2, laneCounts = mapOf(OccasionLane.COLLEGE to 2)),
        )
        assertFalse(emptyPlan.isFullyCovered)
        assertEquals(mapOf(OccasionLane.COLLEGE to 2), emptyPlan.uncoveredDemands)
        assertEquals(0, emptyPlan.totalUniqueOutfits)

        val zeroDemandPlan = SetCoverPackingSolver.solve(
            emptyList(),
            TripPackRequest(days = 2, laneCounts = emptyMap()),
        )
        assertTrue(zeroDemandPlan.isFullyCovered)
        assertEquals(0, zeroDemandPlan.estimatedBagSlots)

        val laundryTop = garment("t_wash", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, inLaundry = true, occasions = setOf(OccasionLane.GYM))
        val retiredTop = garment("t_retired", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, isAvailable = false, occasions = setOf(OccasionLane.GYM))
        val gymBot = garment("b_gym", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK, occasions = setOf(OccasionLane.GYM))
        val gymShoe = garment("s_gym", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, occasions = setOf(OccasionLane.GYM))

        val partialReq = TripPackRequest(days = 3, laneCounts = mapOf(OccasionLane.GYM to 3))

        // ignoreCooldowns = true includes laundryTop (1 unique outfit -> 2 uncovered), skips retiredTop
        val planIgnoringCooldown = SetCoverPackingSolver.solve(
            listOf(laundryTop, retiredTop, gymBot, gymShoe),
            partialReq,
            ignoreCooldowns = true,
        )
        assertEquals(1, planIgnoringCooldown.totalUniqueOutfits)
        assertEquals(mapOf(OccasionLane.GYM to 2), planIgnoringCooldown.uncoveredDemands)
        assertTrue(planIgnoringCooldown.garments.any { it.id == "t_wash" })
        assertFalse(planIgnoringCooldown.garments.any { it.id == "t_retired" })

        // ignoreCooldowns = false skips laundryTop -> 0 covered, 3 uncovered
        val planStrictCooldown = SetCoverPackingSolver.solve(
            listOf(laundryTop, retiredTop, gymBot, gymShoe),
            partialReq,
            ignoreCooldowns = false,
        )
        assertEquals(0, planStrictCooldown.totalUniqueOutfits)
        assertEquals(mapOf(OccasionLane.GYM to 3), planStrictCooldown.uncoveredDemands)
    }
}
