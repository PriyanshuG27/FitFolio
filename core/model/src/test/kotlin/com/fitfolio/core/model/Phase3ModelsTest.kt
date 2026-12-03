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

    @Test
    fun `outfit candidate and outfit log enforce one-piece XOR and accessory invariants`() {
        val top = sampleGarment("t1", GarmentSlot.TOP)
        val bottom = sampleGarment("b1", GarmentSlot.BOTTOM)
        val shoe = sampleGarment("s1", GarmentSlot.FOOTWEAR)
        val layer = sampleGarment("l1", GarmentSlot.LAYER)
        val dress = sampleGarment("op1", GarmentSlot.ONE_PIECE)
        val watch = sampleGarment("acc1", GarmentSlot.ACCESSORY)

        val stdCandidate = OutfitCandidate(
            top = top,
            bottom = bottom,
            footwear = shoe,
            layer = layer,
            accessory = watch,
            score = 88.0,
            ruleScore = 88.0,
            colorScore = 85.0,
            silhouetteScore = 86.0,
            footwearScore = 90.0,
            faceScore = 82.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        assertFalse(stdCandidate.isOnePiece)
        assertEquals(top, stdCandidate.slotGarment(GarmentSlot.TOP))
        assertEquals(watch, stdCandidate.slotGarment(GarmentSlot.ACCESSORY))
        assertEquals(null, stdCandidate.slotGarment(GarmentSlot.ONE_PIECE))
        assertEquals(listOf(top, bottom, shoe, layer, watch), stdCandidate.garments())

        val onePieceCandidate = OutfitCandidate(
            onePiece = dress,
            footwear = shoe,
            layer = layer,
            accessory = watch,
            score = 90.0,
            ruleScore = 90.0,
            colorScore = 89.0,
            silhouetteScore = 88.0,
            footwearScore = 91.0,
            faceScore = 85.0,
            untriedMatch = UntriedMatchMetadata(isUntried = true),
        )
        assertTrue(onePieceCandidate.isOnePiece)
        assertEquals(dress, onePieceCandidate.slotGarment(GarmentSlot.ONE_PIECE))
        assertEquals(null, onePieceCandidate.slotGarment(GarmentSlot.TOP))
        assertEquals(listOf(dress, shoe, layer, watch), onePieceCandidate.garments())
        assertTrue(onePieceCandidate.label().contains("op1"))

        assertThrows(IllegalArgumentException::class.java) {
            OutfitCandidate(
                top = top,
                bottom = bottom,
                onePiece = dress,
                footwear = shoe,
                score = 80.0,
                ruleScore = 80.0,
                colorScore = 80.0,
                silhouetteScore = 80.0,
                footwearScore = 80.0,
                faceScore = 80.0,
                untriedMatch = UntriedMatchMetadata(isUntried = false),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutfitCandidate(
                top = top,
                footwear = shoe,
                score = 80.0,
                ruleScore = 80.0,
                colorScore = 80.0,
                silhouetteScore = 80.0,
                footwearScore = 80.0,
                faceScore = 80.0,
                untriedMatch = UntriedMatchMetadata(isUntried = false),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutfitCandidate(
                onePiece = top,
                footwear = shoe,
                score = 80.0,
                ruleScore = 80.0,
                colorScore = 80.0,
                silhouetteScore = 80.0,
                footwearScore = 80.0,
                faceScore = 80.0,
                untriedMatch = UntriedMatchMetadata(isUntried = false),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutfitCandidate(
                onePiece = dress,
                footwear = shoe,
                accessory = top,
                score = 80.0,
                ruleScore = 80.0,
                colorScore = 80.0,
                silhouetteScore = 80.0,
                footwearScore = 80.0,
                faceScore = 80.0,
                untriedMatch = UntriedMatchMetadata(isUntried = false),
            )
        }

        val onePieceLog = OutfitLog(
            id = "log_op",
            onePieceId = "op1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            lane = OccasionLane.DATE,
            action = OutfitAction.WORE,
        )
        assertTrue(onePieceLog.isOnePiece)
        assertEquals(listOf("op1", "s1", "acc1"), onePieceLog.garmentIds())

        assertThrows(IllegalArgumentException::class.java) {
            OutfitLog(
                id = "bad_log_both",
                topId = "t1",
                bottomId = "b1",
                onePieceId = "op1",
                footwearId = "s1",
                lane = OccasionLane.DATE,
                action = OutfitAction.WORE,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            OutfitLog(
                id = "bad_log_neither",
                footwearId = "s1",
                lane = OccasionLane.DATE,
                action = OutfitAction.WORE,
            )
        }
    }

    @Test
    fun `planned outfit, favorite outfit, wishlist item, and daily forecast enforce domain contracts`() {
        val planned = PlannedOutfit(
            dateIso = "2026-12-03",
            lane = OccasionLane.COLLEGE,
            onePieceId = "op1",
            footwearId = "s1",
            accessoryIds = listOf("acc1"),
            notes = "Presentation day",
            createdAtEpochMs = 1_000L,
        )
        assertTrue(planned.isOnePiece)
        assertEquals(listOf("op1", "s1", "acc1"), planned.garmentIds())
        assertThrows(IllegalArgumentException::class.java) {
            planned.copy(dateIso = "2026/12/03")
        }
        assertThrows(IllegalArgumentException::class.java) {
            planned.copy(topId = "t1")
        }

        val fav = FavoriteOutfit(
            id = "fav_1",
            title = "Smart Casual",
            lane = OccasionLane.OUTING,
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            layerId = "l1",
            accessoryIds = listOf("acc1", "acc2"),
            createdAtEpochMs = 2_000L,
        )
        assertFalse(fav.isOnePiece)
        assertEquals(listOf("t1", "b1", "s1", "l1", "acc1", "acc2"), fav.garmentIds())
        assertThrows(IllegalArgumentException::class.java) { fav.copy(title = "  ") }

        val wishA = StoreWishlistItem(
            id = "w1",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            warmth = WarmthTier.MID,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
            cutoutPath = "w1.webp",
            embeddingFp16 = byteArrayOf(1, 2, 3),
            priceNote = "$49",
            brandNote = "Uniqlo",
            addedEpochMs = 3_000L,
            lastVersatilityPct = 78,
            lastNewOutfitsCount = 14,
        )
        val wishB = wishA.copy(embeddingFp16 = byteArrayOf(1, 2, 3))
        assertEquals(wishA, wishB)
        assertEquals(wishA.hashCode(), wishB.hashCode())
        assertEquals("Uniqlo Overshirt/Shacket", wishA.toCandidateGarment().name)
        assertThrows(IllegalArgumentException::class.java) { wishA.copy(formality = 6) }
        assertThrows(IllegalArgumentException::class.java) { wishA.copy(lastVersatilityPct = 101) }

        val forecast = DailyWeatherForecast(
            dateIso = "2026-12-04",
            tempMinC = 12.0,
            tempMaxC = 22.0,
            precipProbPct = 35,
            weatherCode = 2,
            conditionSummary = "Partly cloudy",
            fetchedEpochMs = 4_000L,
        )
        assertEquals(17.0, forecast.midTempC, 1e-6)
        assertEquals(17.0, forecast.toWeatherContext().tempC, 1e-6)
        assertEquals(35.0, forecast.toWeatherContext().precipProb, 1e-6)
        assertThrows(IllegalArgumentException::class.java) {
            forecast.copy(tempMinC = 25.0, tempMaxC = 20.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            forecast.copy(precipProbPct = 105)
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
