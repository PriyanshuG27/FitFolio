package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LockItemRequest
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.scoring.TestFixtures.garment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Stage4TasteAndSolversTest {

    private val engine = OutfitScoringEngine.Default

    @Test
    fun `wore this updates all outfit edges, respects multi-pack stock rotation, and laundry resets`() {
        val tee = garment(
            "t_pack",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.BLACK,
            formality = 2,
            stockCount = 3,
            wearLimit = 1,
        )
        val jeans = garment("b_jeans", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, formality = 3)
        val shoe = garment("s_white", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true)
        val layer = garment("l_olive", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, formality = 3)
        val closet = listOf(tee, jeans, shoe, layer)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val outfit = engine.scoreOutfit(tee, jeans, shoe, layer, ctx)

        val edges1 = TasteGraphEngine.recordWoreThis(emptyList(), outfit, nowEpochMs = 1_000L)
        assertEquals(6, edges1.size)
        assertTrue(edges1.all { it.affinityScore == 0.25 && it.pairWearCount == 1 })

        var edgesClamped = edges1
        repeat(10) { idx ->
            edgesClamped = TasteGraphEngine.recordWoreThis(edgesClamped, outfit, nowEpochMs = 2_000L + idx)
        }
        assertTrue(edgesClamped.all { it.affinityScore == PairEdge.MAX_AFFINITY && it.pairWearCount == 11 })
        assertEquals(100.0, TasteGraphEngine.computePersonalScore(tee, jeans, shoe, layer, edgesClamped), 1e-6)

        // Multi-pack 3x tee wears 1 & 2 stay clean; wear 3 triggers 5-day cooldown
        var currentCloset = closet
        currentCloset = TasteGraphEngine.applyWoreThisToGarments(currentCloset, outfit, nowEpochMs = 10_000L)
        assertFalse(currentCloset.first { it.id == "t_pack" }.isOnCooldown(10_000L))
        assertTrue(currentCloset.first { it.id == "b_jeans" }.isOnCooldown(10_000L))

        currentCloset = TasteGraphEngine.applyWoreThisToGarments(currentCloset, outfit, nowEpochMs = 20_000L)
        assertFalse(currentCloset.first { it.id == "t_pack" }.isOnCooldown(20_000L))

        currentCloset = TasteGraphEngine.applyWoreThisToGarments(currentCloset, outfit, nowEpochMs = 30_000L)
        val wornOutTee = currentCloset.first { it.id == "t_pack" }
        assertTrue(wornOutTee.isOnCooldown(30_000L))
        assertEquals(30_000L + TasteGraphEngine.FIVE_DAYS_MS, wornOutTee.cooldownUntilEpochMs)

        // Clean Now & Did Laundry resets
        val cleanedTee = TasteGraphEngine.markCleanNow(wornOutTee)
        assertFalse(cleanedTee.isOnCooldown(30_000L))
        assertEquals(0, cleanedTee.wearsSinceWash)

        val washedCloset = TasteGraphEngine.markDidLaundry(currentCloset)
        assertTrue(washedCloset.none { it.isOnCooldown(30_000L) || it.wearsSinceWash != 0 })
    }

    @Test
    fun `swap one piece penalizes only rejected slot edges and never pair vetoes permanently`() {
        val top = garment("t1", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE)
        val bottom = garment("b1", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM)
        val shoe = garment("s1", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE)
        val outfit = engine.scoreOutfit(top, bottom, shoe, null, ctx)

        val swappedEdges = TasteGraphEngine.recordSwapOnePiece(
            edges = emptyList(),
            outfit = outfit,
            swappedSlot = GarmentSlot.FOOTWEAR,
            nowEpochMs = 5_000L,
            keptPairBonus = 0.05,
        )
        val byKey = swappedEdges.associateBy { it.itemAId to it.itemBId }
        assertEquals(-0.35, byKey[PairEdge.canonicalKey("t1", "s1")]?.affinityScore)
        assertEquals(-0.35, byKey[PairEdge.canonicalKey("b1", "s1")]?.affinityScore)
        assertEquals(0.05, byKey[PairEdge.canonicalKey("t1", "b1")]?.affinityScore)

        val vetoedEdges = TasteGraphEngine.recordNeverPair(swappedEdges, "t1", "b1", nowEpochMs = 6_000L)
        assertEquals(
            VetoReason.PERMANENT_PAIR_VETO,
            engine.checkVeto(top, bottom, shoe, null, ctx.copy(pairEdges = vetoedEdges)),
        )
    }

    @Test
    fun `ucb1 untried match radar gates strictly on S_rules at least 75 and fades with wear count`() {
        assertEquals(0.0, TasteGraphEngine.computeNoveltyBonus(ruleScore = 74.99, topBottomWearCount = 0, totalLoggedWears = 10))
        val untriedBonus = TasteGraphEngine.computeNoveltyBonus(ruleScore = 82.0, topBottomWearCount = 0, totalLoggedWears = 10)
        val triedOnceBonus = TasteGraphEngine.computeNoveltyBonus(ruleScore = 82.0, topBottomWearCount = 1, totalLoggedWears = 10)
        assertTrue(untriedBonus > triedOnceBonus + 30.0)

        // Cold-start to mature schedule check
        assertEquals(
            0.85 * 80.0 + 0.15 * 40.0,
            TasteGraphEngine.blendScores(80.0, 90.0, 40.0, totalLoggedWears = 5, mode = ScoringMode.HYBRID_TASTE),
            1e-6,
        )
        assertEquals(
            0.65 * 80.0 + 0.35 * 90.0,
            TasteGraphEngine.blendScores(80.0, 90.0, 40.0, totalLoggedWears = 35, mode = ScoringMode.HYBRID_TASTE),
            1e-6,
        )
        assertEquals(
            0.35 * 80.0 + 0.30 * 70.0 + 0.35 * 90.0,
            TasteGraphEngine.blendScores(80.0, 90.0, 40.0, neuralScore = 70.0, totalLoggedWears = 30, mode = ScoringMode.HYBRID_TASTE),
            1e-6,
        )
    }

    @Test
    fun `greedy MMR diversity reranker spreads tops and color pairs across top results`() {
        val blackBottom = garment("b_blk", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val beigeBottom = garment("b_bge", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT)
        val whiteShoe = garment("s_wht", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val blackTop = garment("t_blk", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, lightnessTier = LightnessTier.DARK)
        val oliveTop = garment("t_olv", slot = GarmentSlot.TOP, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID)
        val navyTop = garment("t_nvy", slot = GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.RULES_ONLY)
        val duplicates = listOf(
            engine.scoreOutfit(blackTop, blackBottom, whiteShoe, null, ctx).copy(score = 92.0),
            engine.scoreOutfit(blackTop, blackBottom, whiteShoe, null, ctx).copy(score = 91.5),
            engine.scoreOutfit(blackTop, blackBottom, whiteShoe, null, ctx).copy(score = 91.0),
            engine.scoreOutfit(oliveTop, beigeBottom, whiteShoe, null, ctx).copy(score = 90.0),
            engine.scoreOutfit(navyTop, beigeBottom, whiteShoe, null, ctx).copy(score = 89.5),
        )

        val diverse = DiversityReranker.selectDiverseTopK(duplicates, topK = 3)
        assertEquals(3, diverse.size)
        assertEquals(setOf("t_blk", "t_olv", "t_nvy"), diverse.mapNotNull { it.top?.id }.toSet())
    }

    @Test
    fun `lock one item solver and swapSlotCandidates fulfill constraints accurately`() {
        val brownPullover = garment("t_brown", slot = GarmentSlot.TOP, primaryColor = ColorBucket.BROWN_TAN, lightnessTier = LightnessTier.MID, formality = 3)
        val whiteShirt = garment("t_white", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, formality = 3)
        val navyPolo = garment("t_navy", slot = GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, lightnessTier = LightnessTier.DARK, formality = 3)
        val jeans = garment("b_jeans", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK, formality = 3)
        val chinos = garment("b_chinos", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, lightnessTier = LightnessTier.LIGHT, formality = 3)
        val whiteShoe = garment("s_white", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, formality = 3, isVersatileBridge = true)
        val greyShoe = garment("s_grey", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.LIGHT_GRAY, lightnessTier = LightnessTier.MID, formality = 3, isVersatileBridge = true)
        val oliveLayer = garment("l_olive", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, formality = 3, fit = GarmentFit.RELAXED_OVERSIZED)
        val closet = listOf(brownPullover, whiteShirt, navyPolo, jeans, chinos, whiteShoe, greyShoe, oliveLayer)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val lockResult = engine.solveLockedItem(
            closet = closet,
            request = LockItemRequest(lockedGarments = listOf(brownPullover), context = ctx, topK = 5),
        )
        assertTrue(lockResult.outfits.isNotEmpty())
        assertTrue(lockResult.outfits.all { it.top?.id == "t_brown" })
        assertEquals(setOf("t_brown"), lockResult.lockedGarmentIds)

        val lockedCooldownLayer = oliveLayer.copy(inLaundry = true)
        val overrideCooldown = engine.solveLockedItem(
            closet = closet,
            request = LockItemRequest(
                lockedGarments = listOf(lockedCooldownLayer),
                context = ctx,
                ignoreLockedItemCooldown = true,
            ),
        )
        assertTrue(overrideCooldown.outfits.isNotEmpty())
        assertTrue(overrideCooldown.outfits.all { it.layer?.id == "l_olive" })

        val laundryCloset = listOf(
            brownPullover.copy(inLaundry = true),
            jeans.copy(inLaundry = true),
            whiteShoe.copy(cooldownUntilEpochMs = 9_999_999L),
        )
        val scanResult = engine.solveLockedItem(
            closet = laundryCloset,
            request = LockItemRequest(
                lockedGarments = listOf(oliveLayer),
                context = ctx,
                ignoreAllCooldowns = true,
            ),
        )
        assertTrue(scanResult.outfits.isNotEmpty())

        val baseOutfit = lockResult.outfits.first()
        val shoeSwaps = engine.swapSlotCandidates(
            outfit = baseOutfit,
            slotToSwap = GarmentSlot.FOOTWEAR,
            closet = closet,
            context = ctx,
        )
        assertTrue(shoeSwaps.isNotEmpty())
        assertTrue(shoeSwaps.none { it.footwear.id == baseOutfit.footwear.id })
        assertTrue(shoeSwaps.all { it.top?.id == baseOutfit.top?.id && it.bottom?.id == baseOutfit.bottom?.id })

        // Swap preference ML rating ("Looks Better" vs "Original Better") + day-1 cold-start ramp
        val swappedOutfit = shoeSwaps.first()
        val afterInitialSwap = TasteGraphEngine.recordSwapOnePiece(
            edges = emptyList(),
            outfit = baseOutfit,
            swappedSlot = GarmentSlot.FOOTWEAR,
            nowEpochMs = 7_000L,
        )
        val afterLooksBetter = TasteGraphEngine.recordSwapPreference(
            edges = afterInitialSwap,
            originalOutfit = baseOutfit,
            swappedOutfit = swappedOutfit,
            swappedSlot = GarmentSlot.FOOTWEAR,
            preferSwapped = true,
            nowEpochMs = 8_000L,
        )
        val boostedEdge = afterLooksBetter.first {
            val (a, b) = PairEdge.canonicalKey(swappedOutfit.top!!.id, swappedOutfit.footwear.id)
            it.itemAId == a && it.itemBId == b
        }
        assertEquals(TasteGraphEngine.SWAP_BETTER_AFFINITY_DELTA, boostedEdge.affinityScore, 1e-6)
        assertTrue(TasteGraphEngine.estimatePreferenceFeedbackCount(afterLooksBetter) > 0)

        // Rating "Original Better" recovers the initial -0.35 swap penalty cleanly to +0.35 net
        val afterOriginalBetter = TasteGraphEngine.recordSwapPreference(
            edges = afterInitialSwap,
            originalOutfit = baseOutfit,
            swappedOutfit = swappedOutfit,
            swappedSlot = GarmentSlot.FOOTWEAR,
            preferSwapped = false,
            nowEpochMs = 9_000L,
        )
        val restoredEdge = afterOriginalBetter.first {
            val (a, b) = PairEdge.canonicalKey(baseOutfit.top!!.id, baseOutfit.footwear.id)
            it.itemAId == a && it.itemBId == b
        }
        assertEquals(0.35, restoredEdge.affinityScore, 1e-6)
    }

    @Test
    fun `record outfit rating applies 0_30x reward delta without incrementing wear counts, triggering vetoes, or mutating laundry`() {
        val top = garment("r_top", slot = GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT)
        val bottom = garment("r_bot", slot = GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, lightnessTier = LightnessTier.DARK)
        val shoe = garment("r_shoe", slot = GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, lightnessTier = LightnessTier.LIGHT, isVersatileBridge = true)
        val layer = garment("r_lay", slot = GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, lightnessTier = LightnessTier.MID, fit = GarmentFit.RELAXED_OVERSIZED)
        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val outfit = engine.scoreOutfit(top, bottom, shoe, layer, ctx)

        val afterLove = TasteGraphEngine.recordOutfitRating(
            edges = emptyList(),
            outfit = outfit,
            rating = OutfitRatingLevel.LOVE,
            nowEpochMs = 1_000L,
        )
        assertEquals(6, afterLove.size)
        assertTrue(afterLove.all {
            kotlin.math.abs(it.affinityScore - 0.30 * 0.90) < 1e-9 &&
                it.pairWearCount == 0 &&
                !it.vetoed &&
                it.updatedAtEpochMs == 1_000L
        })

        // Rating Pass via explicit slot IDs subtracts 0.30 * 0.80 = 0.24 without setting vetoed = true
        val afterPass = TasteGraphEngine.recordOutfitRating(
            edges = afterLove,
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            layerId = layer.id,
            reward = OutfitRatingLevel.PASS.reward,
            nowEpochMs = 2_000L,
        )
        assertTrue(afterPass.all {
            kotlin.math.abs(it.affinityScore - (0.27 - 0.24)) < 1e-9 &&
                it.pairWearCount == 0 &&
                !it.vetoed &&
                it.updatedAtEpochMs == 2_000L
        })

        // Repeated PASS ratings push affinity negative and clamp at -2.0, still never setting vetoed = true
        var negEdges = emptyList<PairEdge>()
        repeat(15) { step ->
            negEdges = TasteGraphEngine.recordOutfitRating(
                edges = negEdges,
                outfit = outfit,
                reward = OutfitRatingLevel.PASS.reward,
                nowEpochMs = 3_000L + step,
            )
        }
        assertTrue(negEdges.all { it.affinityScore == PairEdge.MIN_AFFINITY && it.pairWearCount == 0 && !it.vetoed })
        assertNull(engine.checkVeto(top, bottom, shoe, layer, ctx.copy(pairEdges = negEdges)))

        // Repeated positive ratings (including rating-change delta +1.70) clamp at +2.0
        var posEdges = TasteGraphEngine.recordOutfitRating(
            edges = emptyList(),
            topId = top.id,
            bottomId = bottom.id,
            footwearId = shoe.id,
            reward = 1.70,
            nowEpochMs = 4_000L,
        )
        assertEquals(3, posEdges.size)
        assertTrue(posEdges.all { kotlin.math.abs(it.affinityScore - 0.51) < 1e-9 })
        repeat(10) {
            posEdges = TasteGraphEngine.recordOutfitRating(posEdges, top.id, bottom.id, shoe.id, reward = 0.90, nowEpochMs = 5_000L)
        }
        assertTrue(posEdges.all { it.affinityScore == PairEdge.MAX_AFFINITY && it.pairWearCount == 0 && !it.vetoed })

        // Verify garments passed into outfit retain zero wash/wear/cooldown mutations
        for (piece in outfit.garments()) {
            assertEquals(0, piece.wearsSinceWash)
            assertEquals(0, piece.totalWears)
            assertEquals(0L, piece.cooldownUntilEpochMs)
            assertFalse(piece.inLaundry)
        }

        // Invalid rewards throw IllegalArgumentException
        assertThrows(IllegalArgumentException::class.java) {
            TasteGraphEngine.recordOutfitRating(emptyList(), outfit, reward = Double.NaN, nowEpochMs = 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TasteGraphEngine.recordOutfitRating(emptyList(), outfit, reward = 2.01, nowEpochMs = 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TasteGraphEngine.recordOutfitRating(emptyList(), outfit, reward = -2.01, nowEpochMs = 1L)
        }

        // blendPersonalScore schedule checks
        assertEquals(62.5, TasteGraphEngine.blendPersonalScore(62.5, banditScore = 95.0, banditUpdateCount = 0), 1e-9)
        assertEquals(62.5, TasteGraphEngine.blendPersonalScore(62.5, banditScore = null, banditUpdateCount = 25), 1e-9)
        assertEquals(62.5, TasteGraphEngine.blendPersonalScore(62.5, banditScore = Double.NaN, banditUpdateCount = 25), 1e-9)
        val beta12 = 12.0 / 25.0 * 0.60
        assertEquals(
            (1.0 - beta12) * 40.0 + beta12 * 90.0,
            TasteGraphEngine.blendPersonalScore(40.0, banditScore = 90.0, banditUpdateCount = 12),
            1e-9,
        )
        assertEquals(
            0.40 * 40.0 + 0.60 * 90.0,
            TasteGraphEngine.blendPersonalScore(40.0, banditScore = 90.0, banditUpdateCount = 30),
            1e-9,
        )
    }
}
