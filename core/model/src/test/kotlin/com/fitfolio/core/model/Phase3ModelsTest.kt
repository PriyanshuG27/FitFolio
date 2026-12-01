package com.fitfolio.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Phase3ModelsTest {

    @Test
    fun `weakest piece diagnosis preserves 3-arg constructor and supports swap ids`() {
        val compat = WeakestPieceDiagnosis(
            slot = GarmentSlot.FOOTWEAR,
            mismatchProbability = 0.72,
            message = "Strong base — swap these shoes?",
        )
        assertEquals(emptyList<String>(), compat.suggestedSwapIds)

        val withSwaps = WeakestPieceDiagnosis(
            slot = GarmentSlot.FOOTWEAR,
            mismatchProbability = 0.85,
            message = "Strong base — swap these shoes?",
            suggestedSwapIds = listOf("s_white", "s_grey"),
        )
        assertEquals(listOf("s_white", "s_grey"), withSwaps.suggestedSwapIds)

        assertThrows(IllegalArgumentException::class.java) {
            WeakestPieceDiagnosis(GarmentSlot.TOP, -0.01, "invalid")
        }
        assertThrows(IllegalArgumentException::class.java) {
            WeakestPieceDiagnosis(GarmentSlot.TOP, 1.05, "invalid")
        }
        assertThrows(IllegalArgumentException::class.java) {
            WeakestPieceDiagnosis(GarmentSlot.TOP, Double.NaN, "invalid")
        }
    }

    @Test
    fun `neural outfit prediction validates ranges and scorer delegates cleanly`() {
        val pred: NeuralPrediction = NeuralOutfitPrediction(
            neuralScore = 84.5,
            slotMismatchProbs = mapOf(GarmentSlot.TOP to 0.12, GarmentSlot.FOOTWEAR to 0.77),
            modelLoaded = true,
        )
        assertEquals(84.5, pred.neuralScore)
        assertTrue(pred.modelLoaded)

        assertThrows(IllegalArgumentException::class.java) {
            NeuralOutfitPrediction(neuralScore = -0.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NeuralOutfitPrediction(neuralScore = 100.1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NeuralOutfitPrediction(neuralScore = Double.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NeuralOutfitPrediction(neuralScore = 70.0, slotMismatchProbs = mapOf(GarmentSlot.TOP to 1.2))
        }

        val top = sampleGarment("t1", GarmentSlot.TOP)
        val bottom = sampleGarment("b1", GarmentSlot.BOTTOM)
        val shoe = sampleGarment("s1", GarmentSlot.FOOTWEAR)
        val scorer = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = NeuralOutfitPrediction(
                neuralScore = 79.0,
                slotMismatchProbs = mapOf(GarmentSlot.FOOTWEAR to 0.3),
            )
        }

        assertEquals(79.0, scorer.scoreOutfit(top, bottom, shoe)?.neuralScore)
        val batch = scorer.scoreOutfits(listOf(NeuralOutfitTuple(top, bottom, shoe)))
        assertEquals(1, batch.size)
        assertEquals(79.0, batch.first()?.neuralScore)
    }

    @Test
    fun `face color modifier generator covers all 20 buckets in -0_8 to +0_8 across all trait combinations`() {
        for (depth in SkinDepth.entries) {
            for (undertone in Undertone.entries) {
                for (contrast in ValueContrast.entries) {
                    val profile = FaceUndertoneProfile(
                        skinDepth = depth,
                        undertone = undertone,
                        valueContrast = contrast,
                        skinL = 55.0,
                        skinA = 10.0,
                        skinB = 18.0,
                        hairL = 20.0,
                    )
                    val mods = FaceColorModifierGenerator.generateModifiers(profile)
                    assertEquals(ColorBucket.entries.size, mods.size)
                    assertEquals(ColorBucket.entries.toSet(), mods.keys)
                    for ((bucket, value) in mods) {
                        assertTrue(
                            value in FaceColorModifierGenerator.MIN_MODIFIER..FaceColorModifierGenerator.MAX_MODIFIER,
                            "Out-of-range modifier $value for $bucket on $profile",
                        )
                    }

                    val profiles = FaceColorModifierGenerator.generateColorProfiles(profile)
                    assertEquals(20, profiles.size)
                    assertTrue(profiles.all { it.source == ColorProfileSource.AUTO_SCAN })
                    assertEquals(mods, profiles.associate { it.colorBucket to it.faceModifier })
                }
            }
        }

        val warmMods = FaceColorModifierGenerator.generateModifiers(
            FaceUndertoneProfile(SkinDepth.MEDIUM, Undertone.WARM, ValueContrast.MEDIUM),
        )
        val coolMods = FaceColorModifierGenerator.generateModifiers(
            FaceUndertoneProfile(SkinDepth.MEDIUM, Undertone.COOL, ValueContrast.MEDIUM),
        )
        assertTrue(warmMods.getValue(ColorBucket.OLIVE) > coolMods.getValue(ColorBucket.OLIVE))
        assertTrue(warmMods.getValue(ColorBucket.RUST_TERRACOTTA) > coolMods.getValue(ColorBucket.RUST_TERRACOTTA))
        assertTrue(coolMods.getValue(ColorBucket.PASTEL_BLUE) > warmMods.getValue(ColorBucket.PASTEL_BLUE))
        assertTrue(coolMods.getValue(ColorBucket.WHITE) > warmMods.getValue(ColorBucket.WHITE))

        val highContrast = FaceColorModifierGenerator.generateModifiers(
            FaceUndertoneProfile(SkinDepth.LIGHT, Undertone.NEUTRAL, ValueContrast.HIGH),
        )
        val lowContrast = FaceColorModifierGenerator.generateModifiers(
            FaceUndertoneProfile(SkinDepth.LIGHT, Undertone.NEUTRAL, ValueContrast.LOW),
        )
        assertTrue(highContrast.getValue(ColorBucket.BLACK) > lowContrast.getValue(ColorBucket.BLACK))
        assertTrue(highContrast.getValue(ColorBucket.WHITE) > lowContrast.getValue(ColorBucket.WHITE))
    }

    @Test
    fun `trip pack request, trip pack plan, and edge ai contracts enforce invariants`() {
        val req = TripPackRequest(
            days = 4,
            targetTempC = 19.5,
            precipProb = 25.0,
            laneCounts = mapOf(OccasionLane.COLLEGE to 2, OccasionLane.DATE to 1, OccasionLane.GYM to 1),
            title = "Bengaluru Weekend",
        )
        assertEquals(4, req.days)
        assertThrows(IllegalArgumentException::class.java) { req.copy(days = 0) }
        assertThrows(IllegalArgumentException::class.java) { req.copy(precipProb = 120.0) }
        assertThrows(IllegalArgumentException::class.java) {
            req.copy(laneCounts = mapOf(OccasionLane.GYM to -1))
        }

        val gTop = sampleGarment("t1", GarmentSlot.TOP)
        val gBot = sampleGarment("b1", GarmentSlot.BOTTOM)
        val plan = TripPackPlan(
            garments = listOf(gTop, gBot),
            packedBySlot = mapOf(GarmentSlot.TOP to listOf(gTop), GarmentSlot.BOTTOM to listOf(gBot)),
            coveredOutfitsByLane = emptyMap(),
            uncoveredDemands = emptyMap(),
            totalUniqueOutfits = 1,
            estimatedBagSlots = 3,
        )
        assertTrue(plan.isFullyCovered)
        val saved = plan.toTripPack(id = "tp_1", request = req, createdAtEpochMs = 42_000L)
        assertEquals(listOf("t1", "b1"), saved.garmentIds)
        assertEquals("Bengaluru Weekend", saved.title)
        assertEquals(4, saved.days)
        assertEquals(19.5, saved.targetTempC)

        assertTrue(EdgeAiCapability.AVAILABLE.isUsable)
        assertFalse(EdgeAiCapability.UNAVAILABLE.isUsable)
        assertFalse(EdgeAiCapability.DOWNLOADABLE.isUsable)
        assertFalse(EdgeAiCapability.DISABLED_BY_USER.isUsable)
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
