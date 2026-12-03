package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorGroup
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.TripPackRequest
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.garment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.sin
import kotlin.math.sqrt

class OnePieceAndAccessoryScoringTest {

    private val engine = OutfitScoringEngine.Default

    @Test
    fun `one-piece bypasses double denim rule while enforcing cooldown, lane, pair, formality, pattern, fabric, and weather vetoes`() {
        val denimDress = garment(
            id = "op_denim",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.MID_DENIM,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            fabric = FabricClass.DENIM,
            warmth = WarmthTier.MID,
        )
        val denimLayer = garment(
            id = "lay_denim",
            slot = GarmentSlot.LAYER,
            subCategory = "Denim Jacket",
            primaryColor = ColorBucket.MID_DENIM,
            lightnessTier = LightnessTier.MID,
            formality = 2,
            fabric = FabricClass.DENIM,
            warmth = WarmthTier.MID,
        )
        val whiteShoe = garment(
            id = "s_white",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            isVersatileBridge = true,
        )
        val watch = garment(
            id = "acc_watch",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            primaryColor = ColorBucket.BLACK,
            formality = 3,
            isVersatileBridge = true,
        )
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, nowEpochMs = 1_000L)

        // Contrast-0 denim one-piece + denim layer bypasses DOUBLE_DENIM_LOW_CONTRAST
        assertNull(engine.checkOnePieceVeto(denimDress, whiteShoe, denimLayer, watch, ctx))
        assertNull(engine.checkVeto(listOf(denimDress, whiteShoe, denimLayer, watch), ctx))

        // Cooldown (on one-piece and on accessory)
        assertEquals(
            VetoReason.COOLDOWN,
            engine.checkOnePieceVeto(denimDress.copy(inLaundry = true), whiteShoe, null, watch, ctx),
        )
        assertEquals(
            VetoReason.COOLDOWN,
            engine.checkOnePieceVeto(denimDress, whiteShoe, null, watch.copy(cooldownUntilEpochMs = 2_000L), ctx),
        )

        // Lane lock
        assertEquals(
            VetoReason.LANE_LOCK,
            engine.checkOnePieceVeto(
                denimDress.copy(occasions = setOf(OccasionLane.DATE)),
                whiteShoe,
                null,
                watch,
                ScoringContext(lane = OccasionLane.GYM),
            ),
        )

        // Permanent pair veto
        assertEquals(
            VetoReason.PERMANENT_PAIR_VETO,
            engine.checkOnePieceVeto(
                denimDress,
                whiteShoe,
                null,
                watch,
                ctx.copy(pairEdges = listOf(PairEdge.of(denimDress.id, watch.id, vetoed = true))),
            ),
        )

        // Formality band
        val casualRomper = denimDress.copy(id = "op_romper", formality = 2, fabric = FabricClass.COTTON_KNIT)
        val formalBoot = whiteShoe.copy(id = "s_boot", formality = 4, isVersatileBridge = false, fabric = FabricClass.LEATHER_DRESS)
        assertEquals(
            VetoReason.FORMALITY_BAND,
            engine.checkOnePieceVeto(casualRomper, formalBoot, null, null, ctx),
        )

        // Pattern clash
        val busyDress = denimDress.copy(pattern = GarmentPattern.BUSY)
        val busyScarf = watch.copy(id = "acc_scarf", subCategory = "Scarf", pattern = GarmentPattern.BUSY)
        assertEquals(
            VetoReason.PATTERN_CLASH,
            engine.checkOnePieceVeto(busyDress, whiteShoe, null, busyScarf, ctx),
        )

        // Fabric clash (POLY_ATHLETIC vs structured formal WOOL / LEATHER_DRESS / OXFORD_POPLIN)
        val athleticJumpsuit = denimDress.copy(id = "op_ath", fabric = FabricClass.POLY_ATHLETIC)
        val woolScarf = watch.copy(id = "acc_wool", subCategory = "Scarf", fabric = FabricClass.WOOL)
        assertEquals(
            VetoReason.FABRIC_CLASH,
            engine.checkOnePieceVeto(athleticJumpsuit, whiteShoe, null, woolScarf, ctx),
        )

        // Weather & rain vetoes
        val lightDress = denimDress.copy(id = "op_light", warmth = WarmthTier.LIGHT, fabric = FabricClass.COTTON_KNIT)
        val heavyLayer = denimLayer.copy(id = "lay_heavy", warmth = WarmthTier.HEAVY)
        assertEquals(
            VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER,
            engine.checkOnePieceVeto(lightDress, whiteShoe, heavyLayer, null, ctx.copy(weather = WeatherContext(tempC = 26.0))),
        )
        assertEquals(
            VetoReason.WEATHER_REQUIRES_WARM_LAYER,
            engine.checkOnePieceVeto(lightDress, whiteShoe, null, null, ctx.copy(weather = WeatherContext(tempC = 14.0))),
        )
        assertNull(
            engine.checkOnePieceVeto(lightDress, whiteShoe, denimLayer, null, ctx.copy(weather = WeatherContext(tempC = 14.0))),
        )
        assertEquals(
            VetoReason.RAIN_SENSITIVE_FOOTWEAR,
            engine.checkOnePieceVeto(
                lightDress,
                whiteShoe.copy(rainSensitive = true),
                null,
                null,
                ctx.copy(weather = WeatherContext(precipProb = 70.0)),
            ),
        )
    }

    @Test
    fun `stage 2 one-piece and accessory scoring stays in 0 to 100 and binds accessoryAccent`() {
        val oliveDress = garment(
            id = "op_olive",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            fit = GarmentFit.REGULAR,
        )
        val whiteNavySneaker = garment(
            id = "s_wn",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.LIGHT,
            formality = 3,
            isVersatileBridge = true,
        )
        val navyLayer = garment(
            id = "l_navy",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
        )
        val navyWatch = garment(
            id = "acc_navy",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            isVersatileBridge = true,
        )
        val clashingRedBag = garment(
            id = "acc_red",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Tote Bag",
            primaryColor = ColorBucket.BRIGHT_RED_ORANGE,
            lightnessTier = LightnessTier.MID,
            formality = 2,
            isVersatileBridge = true,
        )

        val noAccCtx = ScoringContext(lane = OccasionLane.DATE, mode = ScoringMode.RULES_ONLY)
        val matchingAccentCtx = noAccCtx.copy(accessoryAccent = ColorBucket.NAVY)
        val clashingAccentCtx = noAccCtx.copy(accessoryAccent = ColorBucket.BRIGHT_RED_ORANGE)

        val baseScored = engine.scoreOnePieceOutfit(oliveDress, whiteNavySneaker, null, null, noAccCtx)
        val accentEchoed = engine.scoreOnePieceOutfit(oliveDress, whiteNavySneaker, null, null, matchingAccentCtx)
        val accentClashing = engine.scoreOnePieceOutfit(oliveDress, whiteNavySneaker, null, null, clashingAccentCtx)

        assertTrue(accentEchoed.footwearScore > baseScored.footwearScore)
        assertTrue(accentEchoed.colorScore > accentClashing.colorScore)
        assertTrue(accentEchoed.score > accentClashing.score)

        // Attaching Navy Watch activates footwear secondaryColor echo (+4 -> 94.0) even when context.accessoryAccent is null
        val withWatch = engine.scoreOnePieceOutfit(oliveDress, whiteNavySneaker, navyLayer, navyWatch, noAccCtx)
        val withRedBag = engine.scoreOnePieceOutfit(oliveDress, whiteNavySneaker, null, clashingRedBag, noAccCtx)

        assertEquals(94.0, withWatch.footwearScore, 1e-6)
        assertEquals(navyWatch, withWatch.accessory)
        assertTrue(withWatch.colorScore > withRedBag.colorScore)
        for (cand in listOf(baseScored, accentEchoed, accentClashing, withWatch, withRedBag)) {
            assertTrue(cand.colorScore in 0.0..100.0)
            assertTrue(cand.silhouetteScore in 0.0..100.0)
            assertTrue(cand.footwearScore in 0.0..100.0)
            assertTrue(cand.faceScore in 0.0..100.0)
            assertTrue(cand.ruleScore in 0.0..100.0)
            assertTrue(cand.score in 0.0..100.0)
        }
    }

    @Test
    fun `4-slot VICTOR input maps onePiece to both top and bottom and diagnoses GarmentSlot ONE_PIECE`() {
        val blackDress = garment("op_black", "Black Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.BLACK, formality = 3)
        val navyDress = garment("op_navy", "Navy Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.NAVY, formality = 3)
        val oliveDress = garment("op_olive", "Olive Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.OLIVE, formality = 3)
        val whiteShoe = garment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true)
        val denimLayer = garment("l_denim", "Light Denim Jacket", GarmentSlot.LAYER, primaryColor = ColorBucket.LIGHT_DENIM, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED)
        val closet = listOf(blackDress, navyDress, oliveDress, whiteShoe, denimLayer)

        val capturedTuples = ArrayList<NeuralOutfitTuple>()
        val directOnePieceScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction {
                capturedTuples.add(outfit)
                return when (outfit.top.id) {
                    "op_black" -> NeuralOutfitPrediction(
                        neuralScore = 62.0,
                        slotMismatchProbs = mapOf(
                            GarmentSlot.ONE_PIECE to 0.86,
                            GarmentSlot.FOOTWEAR to 0.15,
                            GarmentSlot.LAYER to 0.22,
                        ),
                    )
                    "op_navy" -> NeuralOutfitPrediction(neuralScore = 91.0)
                    else -> NeuralOutfitPrediction(neuralScore = 84.0)
                }
            }
        }

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val engineWithVictor = OutfitScoringEngine(neuralScorer = directOnePieceScorer)

        val direct = engineWithVictor.scoreOnePieceOutfit(
            onePiece = blackDress,
            footwear = whiteShoe,
            layer = denimLayer,
            context = ctx,
            closetForDiagnosis = closet,
        )
        assertTrue(direct.isOnePiece)
        assertEquals(blackDress, capturedTuples.first().top)
        assertEquals(blackDress, capturedTuples.first().bottom)
        assertEquals(whiteShoe, capturedTuples.first().footwear)
        assertEquals(denimLayer, capturedTuples.first().layer)

        val diag = direct.weakestPieceDiagnosis
        assertNotNull(diag)
        assertEquals(GarmentSlot.ONE_PIECE, diag!!.slot)
        assertEquals(0.86, diag.mismatchProbability, 1e-6)
        assertTrue(diag.message.contains("one-piece", ignoreCase = true))
        assertEquals(2, diag.suggestedSwapIds.size)
        assertEquals(setOf("op_navy", "op_olive"), diag.suggestedSwapIds.toSet())
        assertFalse("op_black" in diag.suggestedSwapIds)

        // Fallback mapping: generic 4-slot VICTOR output using TOP/BOTTOM slots also maps to ONE_PIECE
        val slot01Scorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = when (outfit.top.id) {
                "op_black" -> NeuralOutfitPrediction(
                    neuralScore = 64.0,
                    slotMismatchProbs = mapOf(
                        GarmentSlot.TOP to 0.79,
                        GarmentSlot.BOTTOM to 0.71,
                        GarmentSlot.FOOTWEAR to 0.20,
                    ),
                )
                else -> NeuralOutfitPrediction(neuralScore = 89.0)
            }
        }
        val genResult = OutfitScoringEngine(neuralScorer = slot01Scorer).generateOutfits(
            garments = closet,
            context = ctx,
            topK = 10,
            diverse = false,
        )
        val flagged = genResult.outfits.first { it.onePiece?.id == "op_black" && it.layer == null }
        assertNotNull(flagged.weakestPieceDiagnosis)
        assertEquals(GarmentSlot.ONE_PIECE, flagged.weakestPieceDiagnosis!!.slot)
        assertEquals(0.79, flagged.weakestPieceDiagnosis!!.mismatchProbability, 1e-6)
        assertEquals(2, flagged.weakestPieceDiagnosis!!.suggestedSwapIds.size)
    }

    @Test
    fun `accessory populates candidate without blocking zero-accessory or incompatible-accessory closets`() {
        val whiteTee = garment("t_white", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 2)
        val darkJeans = garment("b_jeans", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, formality = 3)
        val oliveDress = garment("op_olive", slot = GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.OLIVE, formality = 3)
        val twoToneShoe = garment(
            "s_twotone",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            secondaryColor = ColorBucket.BROWN_TAN,
            formality = 3,
            isVersatileBridge = true,
        )
        val brownWatch = garment(
            "acc_watch",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            primaryColor = ColorBucket.BROWN_TAN,
            formality = 3,
            isVersatileBridge = true,
        )
        val gymOnlyCap = garment(
            "acc_gym_cap",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Cap / Hat",
            primaryColor = ColorBucket.BLACK,
            formality = 1,
            occasions = setOf(OccasionLane.GYM),
        )

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)

        // 1. Closet with ZERO accessories still generates both 2-piece & 1-piece outfits
        val noAccCloset = listOf(whiteTee, darkJeans, oliveDress, twoToneShoe)
        val noAccRes = engine.generateOutfits(noAccCloset, ctx, topK = 10, diverse = false)
        assertEquals(2, noAccRes.outfits.size)
        assertTrue(noAccRes.outfits.any { !it.isOnePiece })
        assertTrue(noAccRes.outfits.any { it.isOnePiece })
        assertTrue(noAccRes.outfits.all { it.accessory == null })

        // 2. Closet with only GYM accessory does NOT block COLLEGE outfits
        val incompatibleAccRes = engine.generateOutfits(noAccCloset + gymOnlyCap, ctx, topK = 10, diverse = false)
        assertEquals(2, incompatibleAccRes.outfits.size)
        assertTrue(incompatibleAccRes.outfits.all { it.accessory == null })

        // 3. Closet with compatible Watch populates OutfitCandidate.accessory & lifts footwearScore via echo
        val withWatchRes = engine.generateOutfits(noAccCloset + listOf(gymOnlyCap, brownWatch), ctx, topK = 10, diverse = false)
        assertEquals(2, withWatchRes.outfits.size)
        assertTrue(withWatchRes.outfits.all { it.accessory?.id == "acc_watch" })
        assertTrue(withWatchRes.outfits.all { it.footwearScore == 94.0 })
    }

    @Test
    fun `draft garments are strictly excluded from generation, lock, swap, diagnosis, and packing`() {
        val confirmedTop = garment("t_ok", "Confirmed Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE)
        val draftTop = garment("t_draft", "Draft Tee", GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, isDraft = true)
        val confirmedBottom = garment("b_ok", "Confirmed Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM)
        val draftBottom = garment("b_draft", "Draft Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, isDraft = true)
        val confirmedDress = garment("op_ok", "Confirmed Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.NAVY)
        val draftDress = garment("op_draft", "Draft Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.BLACK, isDraft = true)
        val confirmedShoe = garment("s_ok", "Confirmed Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, isVersatileBridge = true)
        val draftShoe = garment("s_draft", "Draft Shoe", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.LIGHT_GRAY, isVersatileBridge = true, isDraft = true)
        val draftLayer = garment("l_draft", "Draft Jacket", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, fit = GarmentFit.RELAXED_OVERSIZED, isDraft = true)
        val confirmedAcc = garment("acc_ok", "Confirmed Watch", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.BLACK, isVersatileBridge = true)
        val draftAcc = garment("acc_draft", "Draft Tote", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.OLIVE, isVersatileBridge = true, isDraft = true)

        val closet = listOf(
            confirmedTop,
            draftTop,
            confirmedBottom,
            draftBottom,
            confirmedDress,
            draftDress,
            confirmedShoe,
            draftShoe,
            draftLayer,
            confirmedAcc,
            draftAcc,
        )
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)

        val gen = engine.generateOutfits(closet, ctx, topK = 20, diverse = false)
        assertEquals(2, gen.outfits.size)
        assertTrue(gen.outfits.all { cand -> cand.garments().none { it.isDraft } })

        // Lock confirmed shoe: zero drafts in completions
        val lockShoe = engine.solveLockedItem(closet, LockItemRequest(listOf(confirmedShoe), ctx, topK = 20))
        assertEquals(2, lockShoe.outfits.size)
        assertTrue(lockShoe.outfits.all { cand -> cand.garments().none { it.isDraft } })

        // Lock draft itself: returns empty safely
        val lockDraft = engine.solveLockedItem(closet, LockItemRequest(listOf(draftTop), ctx))
        assertTrue(lockDraft.outfits.isEmpty())

        // Swap slots: zero drafts returned
        val baseDressLook = gen.outfits.first { it.isOnePiece }
        assertTrue(engine.swapSlotCandidates(baseDressLook, GarmentSlot.ONE_PIECE, closet, ctx).isEmpty())
        assertTrue(engine.swapSlotCandidates(baseDressLook, GarmentSlot.FOOTWEAR, closet, ctx).isEmpty())
        assertTrue(engine.swapSlotCandidates(baseDressLook, GarmentSlot.LAYER, closet, ctx).isEmpty())
        assertTrue(engine.swapSlotCandidates(baseDressLook, GarmentSlot.ACCESSORY, closet, ctx).isEmpty())

        // Packing solver: zero drafts packed
        val packPlan = SetCoverPackingSolver.solve(
            closet = closet,
            request = TripPackRequest(days = 2, laneCounts = mapOf(OccasionLane.COLLEGE to 2)),
        )
        assertTrue(packPlan.isFullyCovered)
        assertTrue(packPlan.garments.none { it.isDraft })
    }

    @Test
    fun `lock, swap, reranker, taste graph, and packing solver support one-piece and accessory cleanly`() {
        val dress1 = garment("op1", "Navy Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.NAVY, formality = 3, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))
        val dress2 = garment("op2", "Olive Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.OLIVE, formality = 3, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))
        val shoe1 = garment("s1", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))
        val shoe2 = garment("s2", "Cream Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))
        val watch = garment("acc1", "Black Watch", GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.BLACK, formality = 3, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))
        val tote = garment("acc2", "Beige Tote", GarmentSlot.ACCESSORY, subCategory = "Tote Bag", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 2, isVersatileBridge = true, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE))

        val onePieceOnlyCloset = listOf(dress1, dress2, shoe1, shoe2, watch, tote)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)

        // One-piece-only closet works with zero tops/bottoms
        val gen = engine.generateOutfits(onePieceOnlyCloset, ctx, topK = 10, diverse = true)
        assertEquals(4, gen.outfits.size)
        assertTrue(gen.outfits.all { it.isOnePiece && it.accessory != null })

        // Lock accessory
        val lockTote = engine.solveLockedItem(onePieceOnlyCloset, LockItemRequest(listOf(tote), ctx, topK = 10))
        assertTrue(lockTote.outfits.isNotEmpty())
        assertTrue(lockTote.outfits.all { it.accessory?.id == "acc2" })

        // Lock one-piece
        val lockDress = engine.solveLockedItem(onePieceOnlyCloset, LockItemRequest(listOf(dress1), ctx, topK = 10))
        assertEquals(2, lockDress.outfits.size)
        assertTrue(lockDress.outfits.all { it.onePiece?.id == "op1" })

        // Swap ONE_PIECE and ACCESSORY slots safely; TOP/BOTTOM swap on one-piece returns empty
        val baseLook = lockDress.outfits.first()
        val swappedDress = engine.swapSlotCandidates(baseLook, GarmentSlot.ONE_PIECE, onePieceOnlyCloset, ctx)
        assertEquals(1, swappedDress.size)
        assertEquals("op2", swappedDress.single().onePiece?.id)

        val swappedAcc = engine.swapSlotCandidates(baseLook, GarmentSlot.ACCESSORY, onePieceOnlyCloset, ctx)
        assertEquals(1, swappedAcc.size)
        assertTrue(swappedAcc.single().accessory?.id != baseLook.accessory?.id)
        assertTrue(engine.swapSlotCandidates(baseLook, GarmentSlot.TOP, onePieceOnlyCloset, ctx).isEmpty())
        assertTrue(engine.swapSlotCandidates(baseLook, GarmentSlot.BOTTOM, onePieceOnlyCloset, ctx).isEmpty())

        // TasteGraphEngine mutations on one-piece + accessory
        val edgesAfterWear = TasteGraphEngine.recordWoreThis(emptyList(), baseLook, nowEpochMs = 5_000L)
        assertEquals(3, edgesAfterWear.size) // (op1, shoe), (op1, acc), (shoe, acc)
        assertTrue(TasteGraphEngine.computePersonalScore(baseLook, edgesAfterWear) > 50.0)
        val updatedCloset = TasteGraphEngine.applyWoreThisToGarments(onePieceOnlyCloset, baseLook, nowEpochMs = 5_000L)
        assertEquals(1, updatedCloset.first { it.id == "op1" }.totalWears)

        val ratedEdges = TasteGraphEngine.recordOutfitRating(emptyList(), baseLook, OutfitRatingLevel.LOVE, nowEpochMs = 6_000L)
        assertEquals(3, ratedEdges.size)

        val swappedEdges = TasteGraphEngine.recordSwapOnePiece(emptyList(), baseLook, GarmentSlot.ONE_PIECE, nowEpochMs = 7_000L)
        assertEquals(2, swappedEdges.size)
        val prefEdges = TasteGraphEngine.recordSwapPreference(
            edges = swappedEdges,
            originalOutfit = baseLook,
            swappedOutfit = swappedDress.first(),
            swappedSlot = GarmentSlot.ONE_PIECE,
            preferSwapped = true,
            nowEpochMs = 8_000L,
        )
        assertTrue(prefEdges.any { it.affinityScore == TasteGraphEngine.SWAP_BETTER_AFFINITY_DELTA })

        // SetCoverPackingSolver packs ONE_PIECE + ACCESSORY cleanly
        val packPlan = SetCoverPackingSolver.solve(
            closet = onePieceOnlyCloset,
            request = TripPackRequest(days = 2, laneCounts = mapOf(OccasionLane.COLLEGE to 2)),
        )
        assertTrue(packPlan.isFullyCovered)
        assertEquals(1, SetCoverPackingSolver.bagSlotCost(dress1))
        assertEquals(1, SetCoverPackingSolver.bagSlotCost(watch))
        assertFalse(packPlan.packedBySlot[GarmentSlot.ONE_PIECE].isNullOrEmpty())
        assertFalse(packPlan.packedBySlot[GarmentSlot.ACCESSORY].isNullOrEmpty())
    }

    @Test
    fun `bandit encodes one-piece and accessory and supports pure-kotlin style quiz seeding`() {
        val deck = PersonalTasteBandit.defaultStyleQuizDeck()
        assertEquals(10, deck.size)
        assertTrue(deck.any { it.outfit.isOnePiece })
        assertTrue(deck.any { it.outfit.accessory != null })

        // Verify extractSyntheticFeatures matches embedding-free extractFeatures 1:1
        val card = deck.first()
        val fromOutfit = PersonalTasteBandit.extractFeatures(card.outfit, card.context)
        val upper = card.outfit.layer ?: card.outfit.top!!
        val bottom = card.outfit.bottom!!
        val fromSynthetic = PersonalTasteBandit.extractSyntheticFeatures(
            lane = card.context.lane,
            upperFit = upper.fit,
            lowerFit = bottom.fit,
            upperColorGroup = upper.primaryColor.group,
            lowerColorGroup = bottom.primaryColor.group,
            accessoryColorGroup = card.outfit.accessory?.primaryColor?.group,
            hasLayer = card.outfit.layer != null,
            hasSubtlePattern = card.outfit.garments().any { it.pattern == GarmentPattern.SUBTLE },
            hasBusyPattern = card.outfit.garments().any { it.pattern == GarmentPattern.BUSY },
            meanFormality = card.outfit.garments().map { it.formality }.average(),
            lightnessContrast = kotlin.math.abs(upper.lightnessTier.rank - bottom.lightnessTier.rank) / 2.0,
            tempC = card.context.weather.tempC,
            precipProb = card.context.weather.precipProb,
        )
        for (i in 0 until PersonalTasteBandit.FEATURE_DIM) {
            assertEquals(fromOutfit[i], fromSynthetic[i], 1e-6f, "Mismatch at dim $i")
        }

        // Seed LinUCB state purely from Style Quiz responses (no DB garments needed)
        val responses = deck.map { archetype ->
            val rating = when {
                archetype.outfit.isOnePiece || archetype.id == "quiz_oversized_monochrome" -> OutfitRatingLevel.LOVE
                archetype.id == "quiz_athletic_athleisure" -> OutfitRatingLevel.PASS
                else -> OutfitRatingLevel.MEH
            }
            StyleQuizResponse(archetype, rating)
        }
        val seeded = PersonalTasteBandit.seedFromStyleQuiz(responses = responses)
        assertEquals(10, seeded.updateCount)

        // Verify seeded state scores a new unseen ONE_PIECE higher than an unseen athletic outfit
        val newDress = garment("new_op", slot = GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.MAROON_BURGUNDY, formality = 3)
        val newShoe = garment("new_s", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, isVersatileBridge = true)
        val newNecklace = garment("new_acc", slot = GarmentSlot.ACCESSORY, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3)
        val dressCtx = ScoringContext(lane = OccasionLane.DATE, mode = ScoringMode.HYBRID_TASTE, banditState = seeded)
        val dressFeat = PersonalTasteBandit.extractOnePieceFeatures(newDress, newShoe, null, newNecklace, dressCtx)

        val gymTop = garment("g_t", slot = GarmentSlot.TOP, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, formality = 1, occasions = setOf(OccasionLane.GYM))
        val gymBot = garment("g_b", slot = GarmentSlot.BOTTOM, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, formality = 1, occasions = setOf(OccasionLane.GYM))
        val gymShoe = garment("g_s", slot = GarmentSlot.FOOTWEAR, fit = GarmentFit.ATHLETIC, fabric = FabricClass.POLY_ATHLETIC, formality = 1, occasions = setOf(OccasionLane.GYM))
        val gymCtx = ScoringContext(lane = OccasionLane.GYM, mode = ScoringMode.HYBRID_TASTE, banditState = seeded)
        val gymFeat = PersonalTasteBandit.extractFeatures(gymTop, gymBot, gymShoe, null, gymCtx)

        assertEquals(1.0, sqrt(dressFeat.sumOf { it.toDouble() * it.toDouble() }), 1e-5)
        assertTrue(
            PersonalTasteBandit.scoreExpectedPreference(seeded, dressFeat) >
                PersonalTasteBandit.scoreExpectedPreference(seeded, gymFeat) + 15.0,
        )
    }

    @Test
    fun `24-piece mixed closet with one-piece, accessory, embeddings, and bandit evaluates under 30ms`() {
        val closet = buildMixed24PieceCloset()
        assertEquals(24, closet.size)

        val embeddings = closet.mapIndexed { idx, g ->
            val vec = FloatArray(768) { d -> sin((idx + 1) * 0.19 + d * 0.04).toFloat() }
            g.id to GarmentEmbedding(g.id, encodeFp16(vec))
        }.toMap()

        val seeded = PersonalTasteBandit.seedFromStyleQuiz(
            responses = PersonalTasteBandit.defaultStyleQuizDeck().map {
                StyleQuizResponse(it, OutfitRatingLevel.GOOD)
            },
        )
        val ctx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 20.0, precipProb = 10.0),
            totalLoggedWears = 18,
            mode = ScoringMode.HYBRID_TASTE,
            embeddingsByGarmentId = embeddings,
            banditState = seeded,
        )

        // Warm JIT
        repeat(8) {
            engine.generateOutfits(closet, ctx, topK = 15, diverse = true)
        }

        val timingsMs = DoubleArray(10)
        var lastResult = engine.generateOutfits(closet, ctx, topK = 15, diverse = true)
        for (i in timingsMs.indices) {
            lastResult = engine.generateOutfits(closet, ctx, topK = 15, diverse = true)
            timingsMs[i] = lastResult.stats.elapsedMs
        }
        timingsMs.sort()
        val medianMs = timingsMs[timingsMs.size / 2]

        assertTrue(lastResult.outfits.isNotEmpty())
        assertTrue(lastResult.outfits.any { it.isOnePiece })
        assertTrue(lastResult.outfits.any { !it.isOnePiece })
        assertTrue(lastResult.outfits.all { it.accessory != null })
        assertTrue(medianMs < 30.0, "Mixed 24-piece median latency ${medianMs}ms exceeded 30ms target")
    }

    private fun buildMixed24PieceCloset(): List<Garment> = listOf(
        // 6 TOPs
        garment("t1", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 2),
        garment("t2", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 2),
        garment("t3", slot = GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 3),
        garment("t4", slot = GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, formality = 3),
        garment("t5", slot = GarmentSlot.TOP, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3),
        garment("t6", slot = GarmentSlot.TOP, primaryColor = ColorBucket.PASTEL_BLUE, formality = 3),
        // 5 BOTTOMs
        garment("b1", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
        garment("b2", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, fabric = FabricClass.CHINO_TWILL),
        garment("b3", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, formality = 3, fabric = FabricClass.CHINO_TWILL),
        garment("b4", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.CHARCOAL, formality = 3, fabric = FabricClass.WOOL),
        garment("b5", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.LIGHT_DENIM, formality = 2, fabric = FabricClass.DENIM),
        // 3 ONE_PIECEs
        garment("op1", slot = GarmentSlot.ONE_PIECE, subCategory = "Dress", primaryColor = ColorBucket.BLACK, formality = 3),
        garment("op2", slot = GarmentSlot.ONE_PIECE, subCategory = "Jumpsuit", primaryColor = ColorBucket.NAVY, formality = 3),
        garment("op3", slot = GarmentSlot.ONE_PIECE, subCategory = "Dress", primaryColor = ColorBucket.OLIVE, formality = 3),
        // 3 FOOTWEAR
        garment("s1", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, secondaryColor = ColorBucket.BLACK, formality = 3, isVersatileBridge = true),
        garment("s2", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, formality = 3, isVersatileBridge = true),
        garment("s3", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, isVersatileBridge = true),
        // 3 LAYERs
        garment("l1", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, warmth = WarmthTier.MID),
        garment("l2", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED, warmth = WarmthTier.MID),
        garment("l3", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.CHARCOAL, formality = 3, fit = GarmentFit.REGULAR, warmth = WarmthTier.MID),
        // 4 ACCESSORYs
        garment("a1", slot = GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.BLACK, formality = 3, isVersatileBridge = true),
        garment("a2", slot = GarmentSlot.ACCESSORY, subCategory = "Tote Bag", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 2, isVersatileBridge = true),
        garment("a3", slot = GarmentSlot.ACCESSORY, subCategory = "Belt", primaryColor = ColorBucket.BROWN_TAN, formality = 3, isVersatileBridge = true),
        garment("a4", slot = GarmentSlot.ACCESSORY, subCategory = "Minimal Necklace", primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3),
    )

    private fun encodeFp16(values: FloatArray): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val h = floatToHalfBits(values[i])
            out[i * 2] = (h and 0xFF).toByte()
            out[i * 2 + 1] = ((h ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun floatToHalfBits(value: Float): Int {
        val fBits = value.toRawBits()
        val sign = (fBits ushr 16) and 0x8000
        var valBits = (fBits and 0x7FFFFFFF) + 0x1000
        if (valBits >= 0x47800000) {
            if ((fBits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) return sign or 0x7C00
                return sign or 0x7C00 or ((fBits and 0x007FFFFF) ushr 13)
            }
            return sign or 0x7BFF
        }
        if (valBits >= 0x38800000) return sign or ((valBits - 0x38000000) ushr 13)
        if (valBits < 0x33000000) return sign
        valBits = (fBits and 0x7FFFFFFF) ushr 23
        val mantissa = ((fBits and 0x007FFFFF) or 0x00800000) + (0x00800000 ushr (valBits - 102))
        return sign or (mantissa ushr (126 - valBits))
    }
}
