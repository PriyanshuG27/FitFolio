package com.fitfolio.core.model

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WaveBModelsTest {

    @Test
    fun `care tag models validate fiber percentages, prices, and defaults`() {
        val defaultInfo = CareTagInfo()
        assertEquals("", defaultInfo.rawText)
        assertTrue(defaultInfo.fibers.isEmpty())
        assertNull(defaultInfo.inferredFabric)
        assertNull(defaultInfo.inferredRainSensitive)
        assertNull(defaultInfo.brandName)
        assertNull(defaultInfo.retailPriceAmount)
        assertNull(defaultInfo.retailCurrencyCode)
        assertTrue(defaultInfo.careWarnings.isEmpty())

        val info = CareTagInfo(
            rawText = "60% Linen 40% Cotton\nDry clean only\nCOS $120",
            fibers = listOf(CareTagFiber("Linen", 60), CareTagFiber("Cotton", 40)),
            inferredFabric = FabricClass.CHINO_TWILL,
            inferredRainSensitive = false,
            brandName = "COS",
            retailPriceAmount = 120.0,
            retailCurrencyCode = "USD",
            careWarnings = listOf("Dry clean only"),
        )
        assertEquals(2, info.fibers.size)
        assertEquals("Linen", info.fibers[0].material)
        assertEquals(60, info.fibers[0].percentage)
        assertEquals(FabricClass.CHINO_TWILL, info.inferredFabric)
        assertEquals(false, info.inferredRainSensitive)
        assertEquals("COS", info.brandName)
        assertEquals(120.0, info.retailPriceAmount)
        assertEquals("USD", info.retailCurrencyCode)
        assertEquals(listOf("Dry clean only"), info.careWarnings)

        assertThrows(IllegalArgumentException::class.java) { CareTagFiber(" ", 50) }
        assertThrows(IllegalArgumentException::class.java) { CareTagFiber("Silk", -1) }
        assertThrows(IllegalArgumentException::class.java) { CareTagFiber("Silk", 101) }
        assertThrows(IllegalArgumentException::class.java) { CareTagInfo(retailPriceAmount = -5.0) }
        assertThrows(IllegalArgumentException::class.java) { CareTagInfo(retailPriceAmount = Double.NaN) }
    }

    @Test
    fun `live mirror check models enforce string ids, similarity bounds, and score range`() {
        val defaultResult = LiveMirrorCheckResult()
        assertTrue(defaultResult.matchedPieces.isEmpty())
        assertEquals(0.0, defaultResult.overallScore)
        assertEquals("", defaultResult.summary)
        assertNull(defaultResult.swapSuggestion)
        assertTrue(defaultResult.warnings.isEmpty())
        assertTrue(defaultResult.isFullBodyFraming)

        val piece = MirrorMatchedPiece(
            slot = GarmentSlot.TOP,
            matchedGarmentId = "g_navy_oxford",
            matchedTitle = "Navy Oxford Shirt",
            cosineSimilarity = 0.89f,
            matchedCloset = true,
        )
        val suggestion = MirrorSwapSuggestion(
            slotToSwap = GarmentSlot.FOOTWEAR,
            suggestedGarmentId = "g_white_sneaker",
            suggestedTitle = "Minimalist White Sneaker",
            scoreDelta = 8.4,
            reason = "Cleaner color balance with dark denim",
        )
        val fullResult = LiveMirrorCheckResult(
            matchedPieces = listOf(piece),
            overallScore = 84.5,
            summary = "Strong pairing — swap footwear for +8.4 pts",
            swapSuggestion = suggestion,
            warnings = listOf("Keep full-body distance steady"),
            isFullBodyFraming = true,
        )
        assertEquals("g_navy_oxford", fullResult.matchedPieces.single().matchedGarmentId)
        assertEquals("g_white_sneaker", fullResult.swapSuggestion?.suggestedGarmentId)
        assertEquals(84.5, fullResult.overallScore)

        assertThrows(IllegalArgumentException::class.java) {
            MirrorMatchedPiece(slot = GarmentSlot.TOP, cosineSimilarity = 1.05f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MirrorMatchedPiece(slot = GarmentSlot.TOP, cosineSimilarity = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MirrorSwapSuggestion(GarmentSlot.TOP, "  ", "Tee", 2.0, "reason")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MirrorSwapSuggestion(GarmentSlot.TOP, "t1", "Tee", Double.POSITIVE_INFINITY, "reason")
        }
        assertThrows(IllegalArgumentException::class.java) {
            LiveMirrorCheckResult(overallScore = 100.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LiveMirrorCheckResult(overallScore = -0.5)
        }
    }

    @Test
    fun `neural tuple and outfit transformer input enforce 6-token mask and equality invariants`() {
        val top = sampleGarment("t1", GarmentSlot.TOP)
        val bottom = sampleGarment("b1", GarmentSlot.BOTTOM)
        val shoe = sampleGarment("s1", GarmentSlot.FOOTWEAR)
        val layer = sampleGarment("l1", GarmentSlot.LAYER)
        val acc = sampleGarment("a1", GarmentSlot.ACCESSORY)
        val dress = sampleGarment("op1", GarmentSlot.ONE_PIECE)

        // Legacy 3-arg and 4-arg constructors remain compatible
        val legacy3 = NeuralOutfitTuple(top, bottom, shoe)
        assertNull(legacy3.layer)
        assertNull(legacy3.accessory)
        assertFalse(legacy3.isOnePiece)
        assertEquals(listOf(top, bottom, shoe), legacy3.garments())

        val legacy4 = NeuralOutfitTuple(top, bottom, shoe, layer)
        assertEquals(listOf(top, bottom, shoe, layer), legacy4.garments())

        // 2-piece with layer + accessory
        val dim = 8
        val vectors = mapOf(
            "t1" to FloatArray(dim) { 1f },
            "b1" to FloatArray(dim) { 2f },
            "s1" to FloatArray(dim) { 3f },
            "l1" to FloatArray(dim) { 4f },
            "a1" to FloatArray(dim) { 5f },
            "op1" to FloatArray(dim) { 6f },
        )
        val tupleFull = NeuralOutfitTuple(top, bottom, shoe, layer, accessory = acc, isOnePiece = false)
        assertEquals(listOf(top, bottom, shoe, layer, acc), tupleFull.garments())

        val inputFull = OutfitTransformerInput.fromTuple(tupleFull, vectors, dim = dim)
        assertEquals(6, inputFull.tokens.size)
        assertFalse(inputFull.isOnePiece)
        assertArrayEquals(booleanArrayOf(true, true, true, true, true, true), inputFull.slotMask)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f), inputFull.floatSlotMask())
        assertTrue(inputFull.tokens[OutfitTransformerSlot.CLS_OUTFIT.index].all { it == 0f })
        assertArrayEquals(vectors["t1"], inputFull.tokens[OutfitTransformerSlot.TOP_OR_ONEPIECE.index])
        assertArrayEquals(vectors["b1"], inputFull.tokens[OutfitTransformerSlot.BOTTOM.index])
        assertArrayEquals(vectors["s1"], inputFull.tokens[OutfitTransformerSlot.FOOTWEAR.index])
        assertArrayEquals(vectors["l1"], inputFull.tokens[OutfitTransformerSlot.LAYER.index])
        assertArrayEquals(vectors["a1"], inputFull.tokens[OutfitTransformerSlot.ACCESSORY.index])
        assertEquals(6 * dim, inputFull.flattenTokens().size)

        // Default dim=768 zero-filled constructor with absent optional slots
        val defaultInput = OutfitTransformerInput.fromTuple(legacy3)
        assertEquals(768, defaultInput.embeddingDim)
        assertArrayEquals(booleanArrayOf(true, true, true, true, false, false), defaultInput.slotMask)

        // 1-piece tuple masks BOTTOM out and zeros its token even when bottom == onePiece
        val onePieceTuple = NeuralOutfitTuple(
            top = dress,
            bottom = dress,
            footwear = shoe,
            layer = null,
            accessory = acc,
            isOnePiece = true,
        )
        assertEquals(listOf(dress, shoe, acc), onePieceTuple.garments())

        val onePieceInput = OutfitTransformerInput.fromTuple(onePieceTuple, vectors, dim = dim)
        assertTrue(onePieceInput.isOnePiece)
        assertArrayEquals(booleanArrayOf(true, true, false, true, false, true), onePieceInput.slotMask)
        assertArrayEquals(vectors["op1"], onePieceInput.tokens[OutfitTransformerSlot.TOP_OR_ONEPIECE.index])
        assertTrue(onePieceInput.tokens[OutfitTransformerSlot.BOTTOM.index].all { it == 0f })
        assertArrayEquals(vectors["s1"], onePieceInput.tokens[OutfitTransformerSlot.FOOTWEAR.index])
        assertTrue(onePieceInput.tokens[OutfitTransformerSlot.LAYER.index].all { it == 0f })
        assertArrayEquals(vectors["a1"], onePieceInput.tokens[OutfitTransformerSlot.ACCESSORY.index])

        // Value equality & hashCode across nested arrays
        val inputFullCopy = OutfitTransformerInput.fromTuple(tupleFull, vectors, dim = dim)
        assertEquals(inputFull, inputFullCopy)
        assertEquals(inputFull.hashCode(), inputFullCopy.hashCode())
        inputFullCopy.tokens[OutfitTransformerSlot.ACCESSORY.index][0] = 99f
        assertNotEquals(inputFull, inputFullCopy)

        // Validation guards
        assertThrows(IllegalArgumentException::class.java) {
            OutfitTransformerInput(
                tokens = List(6) { FloatArray(dim) },
                slotMask = booleanArrayOf(true, true, true, true, false, false),
                isOnePiece = true,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutfitTransformerInput(
                tokens = List(5) { FloatArray(dim) },
                slotMask = booleanArrayOf(true, true, true, true, false, false),
                isOnePiece = false,
            )
        }

        // NeuralOutfitPrediction modelArchitecture extension
        val defaultPred = NeuralOutfitPrediction(neuralScore = 88.0)
        assertEquals(NeuralOutfitPrediction.DEFAULT_MODEL_ARCHITECTURE, defaultPred.modelArchitecture)
        val transformerPred = NeuralOutfitPrediction(
            neuralScore = 91.5,
            slotMismatchProbs = mapOf(GarmentSlot.ACCESSORY to 0.78),
            modelArchitecture = NeuralOutfitPrediction.TRANSFORMER_LITE_ARCHITECTURE,
        )
        assertEquals("outfit_transformer_lite_v1", transformerPred.modelArchitecture)
        assertThrows(IllegalArgumentException::class.java) {
            NeuralOutfitPrediction(neuralScore = 80.0, modelArchitecture = "  ")
        }
    }

    private fun sampleGarment(id: String, slot: GarmentSlot) = Garment(
        id = id,
        name = id,
        slot = slot,
        subCategory = "Test",
        primaryColor = ColorBucket.WHITE,
        lightnessTier = LightnessTier.LIGHT,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
    )
}
