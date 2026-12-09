package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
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
import com.fitfolio.core.model.OutfitTransformerInput
import com.fitfolio.core.model.OutfitTransformerSlot
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.TestFixtures.garment
import com.fitfolio.core.scoring.TestFixtures.loadPhase0Closet
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WaveBSetAwareScoringTest {

    @Test
    fun `scoreSingleInternal and batch scoring forward accessory and isOnePiece to NeuralCompatibilityScorer`() {
        val whiteTee = garment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE)
        val darkJeans = garment("b_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM)
        val navyDress = garment("op_navy", "Navy Dress", GarmentSlot.ONE_PIECE, primaryColor = ColorBucket.NAVY)
        val whiteShoe = garment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, isVersatileBridge = true)
        val oliveLayer = garment("l_olive", "Olive Overshirt", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, fit = GarmentFit.RELAXED_OVERSIZED)
        val brownWatch = garment("acc_watch", "Brown Watch", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.BROWN_TAN, isVersatileBridge = true)

        val capturedSingle = ArrayList<NeuralOutfitTuple>()
        val capturedBatch = ArrayList<NeuralOutfitTuple>()
        val capturingScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction {
                capturedSingle.add(outfit)
                return NeuralOutfitPrediction(
                    neuralScore = 88.0,
                    modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
                )
            }

            override fun scoreOutfits(
                outfits: List<NeuralOutfitTuple>,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): List<NeuralOutfitPrediction?> {
                capturedBatch.addAll(outfits)
                return outfits.map {
                    NeuralOutfitPrediction(
                        neuralScore = 86.0,
                        modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
                    )
                }
            }
        }

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val engine = OutfitScoringEngine(neuralScorer = capturingScorer)

        // 1. Single 2-piece with accessory
        engine.scoreOutfit(whiteTee, darkJeans, whiteShoe, oliveLayer, brownWatch, ctx)
        val twoPieceTuple = capturedSingle[0]
        assertFalse(twoPieceTuple.isOnePiece)
        assertEquals(brownWatch, twoPieceTuple.accessory)
        val twoPieceInput = OutfitTransformerInput.fromTuple(twoPieceTuple, dim = 16)
        assertArrayEquals(booleanArrayOf(true, true, true, true, true, true), twoPieceInput.slotMask)

        // 2. Single 1-piece with accessory
        engine.scoreOnePieceOutfit(navyDress, whiteShoe, null, brownWatch, ctx)
        val onePieceTuple = capturedSingle[1]
        assertTrue(onePieceTuple.isOnePiece)
        assertEquals(navyDress, onePieceTuple.top)
        assertEquals(navyDress, onePieceTuple.bottom) // legacy 4-slot fallback retained
        assertEquals(brownWatch, onePieceTuple.accessory)
        val onePieceInput = OutfitTransformerInput.fromTuple(onePieceTuple, dim = 16)
        assertArrayEquals(booleanArrayOf(true, true, false, true, false, true), onePieceInput.slotMask)
        assertTrue(onePieceInput.tokens[OutfitTransformerSlot.BOTTOM.index].all { it == 0f })

        // 3. Batch generation forwards both isOnePiece and attached accessory
        val closet = listOf(whiteTee, darkJeans, navyDress, whiteShoe, brownWatch)
        val genResult = engine.generateOutfits(closet, ctx, topK = 10, diverse = false)
        assertEquals(2, genResult.outfits.size)
        assertEquals(2, capturedBatch.size)
        val batchOnePiece = capturedBatch.first { it.isOnePiece }
        val batchTwoPiece = capturedBatch.first { !it.isOnePiece }
        assertEquals(brownWatch, batchOnePiece.accessory)
        assertEquals(brownWatch, batchTwoPiece.accessory)
        assertEquals(navyDress, batchOnePiece.top)
        assertEquals(navyDress, batchOnePiece.bottom)

        // 4. solveLockedItem with locked accessory forwards accessory & isOnePiece
        capturedBatch.clear()
        val lockedRes = engine.solveLockedItem(closet, LockItemRequest(listOf(brownWatch), ctx, topK = 10))
        assertEquals(2, lockedRes.outfits.size)
        assertTrue(capturedBatch.all { it.accessory == brownWatch })
        assertTrue(capturedBatch.any { it.isOnePiece })
        assertTrue(capturedBatch.any { !it.isOnePiece })
    }

    @Test
    fun `findWeakestSlot diagnoses ACCESSORY when present and ignores ACCESSORY when absent`() {
        val top = garment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE)
        val bottom = garment("b_jeans", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM)
        val shoe = garment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, isVersatileBridge = true)
        val badBag = garment("acc_red", "Bright Red Bag", GarmentSlot.ACCESSORY, subCategory = "Tote Bag", primaryColor = ColorBucket.BRIGHT_RED_ORANGE)
        val watch = garment("acc_watch", "Black Watch", GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.BLACK, isVersatileBridge = true)
        val belt = garment("acc_belt", "Brown Belt", GarmentSlot.ACCESSORY, subCategory = "Belt", primaryColor = ColorBucket.BROWN_TAN, isVersatileBridge = true)
        val closet = listOf(top, bottom, shoe, badBag, watch, belt)

        val ctx = ScoringContext(lane = OccasionLane.COLLEGE, mode = ScoringMode.HYBRID_TASTE)
        val accScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = when (outfit.accessory?.id) {
                "acc_red" -> NeuralOutfitPrediction(
                    neuralScore = 65.0,
                    slotMismatchProbs = mapOf(
                        GarmentSlot.TOP to 0.12,
                        GarmentSlot.BOTTOM to 0.15,
                        GarmentSlot.FOOTWEAR to 0.18,
                        GarmentSlot.ACCESSORY to 0.87,
                    ),
                    modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
                )
                null -> NeuralOutfitPrediction(
                    neuralScore = 88.0,
                    slotMismatchProbs = mapOf(
                        GarmentSlot.TOP to 0.10,
                        GarmentSlot.ACCESSORY to 0.99, // ignored when no accessory present
                    ),
                )
                "acc_watch" -> NeuralOutfitPrediction(neuralScore = 93.0)
                else -> NeuralOutfitPrediction(neuralScore = 86.0)
            }
        }

        val engine = OutfitScoringEngine(neuralScorer = accScorer)
        val diagnosed = engine.scoreOutfit(
            top = top,
            bottom = bottom,
            footwear = shoe,
            layer = null,
            accessory = badBag,
            context = ctx,
            closetForDiagnosis = closet,
        )
        val diag = diagnosed.weakestPieceDiagnosis
        assertNotNull(diag)
        assertEquals(GarmentSlot.ACCESSORY, diag!!.slot)
        assertEquals(0.87, diag.mismatchProbability, 1e-6)
        assertTrue(diag.message.contains("accessory", ignoreCase = true))
        assertEquals(setOf("acc_watch", "acc_belt"), diag.suggestedSwapIds.toSet())
        assertFalse("acc_red" in diag.suggestedSwapIds)

        val withoutAccessory = engine.scoreOutfit(
            top = top,
            bottom = bottom,
            footwear = shoe,
            layer = null,
            accessory = null,
            context = ctx,
            closetForDiagnosis = closet,
        )
        assertNull(withoutAccessory.weakestPieceDiagnosis)
    }

    @Test
    fun `15k combo benchmark with set-aware neural scorer and accessories stays under 30ms`() {
        val base = loadPhase0Closet("sample_closet.json")
        val expanded = (0 until 3).flatMap { copyIdx ->
            base.map { g -> g.copy(id = "${g.id}_$copyIdx") }
        }
        val accessories = listOf(
            garment("acc_w1", "Watch", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.BROWN_TAN, isVersatileBridge = true),
            garment("acc_b1", "Tote", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.BEIGE_KHAKI, isVersatileBridge = true),
        )
        val closet = expanded + accessories

        val ctx = ScoringContext(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 10.0),
            mode = ScoringMode.HYBRID_TASTE,
            totalLoggedWears = 15,
        )

        val fastSetAwareScorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = NeuralOutfitPrediction(
                neuralScore = if (outfit.accessory != null) 88.0 else 82.0,
                modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
            )

            override fun scoreOutfits(
                outfits: List<NeuralOutfitTuple>,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): List<NeuralOutfitPrediction?> = outfits.map { tuple ->
                NeuralOutfitPrediction(
                    neuralScore = if (tuple.accessory != null) 88.0 else 82.0,
                    modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
                )
            }
        }
        val engine = OutfitScoringEngine(neuralScorer = fastSetAwareScorer)

        repeat(8) {
            engine.generateOutfits(closet, ctx, topK = 15)
        }

        val timingsMs = DoubleArray(10)
        var lastTotal = 0
        for (i in timingsMs.indices) {
            val res = engine.generateOutfits(closet, ctx, topK = 15)
            timingsMs[i] = res.stats.elapsedMs
            lastTotal = res.stats.totalCandidates
        }
        timingsMs.sort()
        val medianMs = timingsMs[timingsMs.size / 2]

        assertTrue(lastTotal >= 15_000, "Expected >= 15,000 candidates, got $lastTotal")
        assertTrue(medianMs < 30.0, "Set-aware 15k+ combo median latency ${medianMs}ms exceeded 30ms")
    }
}
