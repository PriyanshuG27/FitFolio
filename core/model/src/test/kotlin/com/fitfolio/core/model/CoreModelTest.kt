package com.fitfolio.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreModelTest {

    @Test
    fun `color bucket vocabulary has 20 entries and accurate classification flags`() {
        assertEquals(20, ColorBucket.entries.size)
        assertEquals(8, ColorBucket.entries.count { it.isCoreNeutral })
        assertEquals(3, ColorBucket.entries.count { it.isDenim })
        assertEquals(11, ColorBucket.entries.count { it.isNeutral })
        assertEquals(6, ColorBucket.entries.count { it.isMutedAccent })
        assertEquals(3, ColorBucket.entries.count { it.isStatementAccent })
        assertEquals(
            setOf(
                ColorBucket.WHITE,
                ColorBucket.OFF_WHITE_CREAM,
                ColorBucket.BLACK,
                ColorBucket.CHARCOAL,
                ColorBucket.LIGHT_GRAY,
            ),
            ColorBucket.entries.filter { it.isBroadNeutralFootwear }.toSet(),
        )
    }

    @Test
    fun `occasion lane bitmask round-trip and wire-name parsing work across all 5 lanes`() {
        val allLanes = setOf(
            OccasionLane.GYM,
            OccasionLane.REGULAR,
            OccasionLane.COLLEGE,
            OccasionLane.OUTING,
            OccasionLane.DATE,
        )
        val mask = OccasionLane.toBitmask(allLanes)
        assertEquals(1 or 2 or 4 or 8 or 16, mask)
        assertEquals(allLanes, OccasionLane.fromBitmask(mask))
        assertEquals(emptySet<OccasionLane>(), OccasionLane.fromBitmask(0))

        assertEquals(OccasionLane.OUTING, OccasionLane.fromWireName("Friends Outings"))
        assertEquals(OccasionLane.OUTING, OccasionLane.fromWireName("OUTING"))
        assertEquals(OccasionLane.DATE, OccasionLane.fromWireName("Dates"))
        assertEquals(OccasionLane.COLLEGE, OccasionLane.fromWireName("college"))
    }

    @Test
    fun `garment capacity, cooldown logic, and validation invariants behave accurately`() {
        val multiPackTee = Garment(
            id = "tee_pack",
            name = "Black Tee x4",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
            stockCount = 4,
            wearLimit = 1,
            cooldownUntilEpochMs = 1_000L,
        )
        assertFalse(multiPackTee.isDraft)
        assertTrue(multiPackTee.copy(isDraft = true).isDraft)
        assertTrue(multiPackTee.isNeutral)
        assertFalse(multiPackTee.isDenim)
        assertEquals(4, multiPackTee.totalCleanWearsCapacity)
        assertTrue(multiPackTee.supportsLane(OccasionLane.COLLEGE))
        assertFalse(multiPackTee.supportsLane(OccasionLane.GYM))
        assertTrue(multiPackTee.isOnCooldown(nowEpochMs = 999L))
        assertFalse(multiPackTee.isOnCooldown(nowEpochMs = 1_000L))
        assertTrue(multiPackTee.copy(inLaundry = true).isOnCooldown(nowEpochMs = 2_000L))
        assertTrue(multiPackTee.copy(isAvailable = false).isOnCooldown(nowEpochMs = 2_000L))

        val unlimitedShoe = multiPackTee.copy(
            id = "shoe_1",
            slot = GarmentSlot.FOOTWEAR,
            wearLimit = 0,
            cooldownUntilEpochMs = 0L,
        )
        assertEquals(Int.MAX_VALUE, unlimitedShoe.totalCleanWearsCapacity)

        val denimByFabric = multiPackTee.copy(
            id = "black_jeans",
            slot = GarmentSlot.BOTTOM,
            fabric = FabricClass.DENIM,
            primaryColor = ColorBucket.BLACK,
        )
        assertTrue(denimByFabric.isDenim)

        assertThrows(IllegalArgumentException::class.java) {
            multiPackTee.copy(formality = 6)
        }
        assertThrows(IllegalArgumentException::class.java) {
            multiPackTee.copy(stockCount = 0)
        }
    }

    @Test
    fun `pair edge canonical ordering and affinity clamping are enforced`() {
        val edge = PairEdge.of("item_z", "item_a", affinityScore = 5.0, pairWearCount = 2)
        assertEquals("item_a", edge.itemAId)
        assertEquals("item_z", edge.itemBId)
        assertEquals(2.0, edge.affinityScore)
        assertEquals("item_a" to "item_z", PairEdge.canonicalKey("item_z", "item_a"))

        val clampedNeg = PairEdge.of("b", "a", affinityScore = -9.0)
        assertEquals(-2.0, clampedNeg.affinityScore)

        assertThrows(IllegalArgumentException::class.java) {
            PairEdge(itemAId = "z", itemBId = "a")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PairEdge.canonicalKey("same", "same")
        }
    }

    @Test
    fun `category defaults expose all 42 presets including ONE_PIECE and ACCESSORY and distinguish Hoodie from Sweatshirt`() {
        assertEquals(42, CategoryDefaults.all.size)
        assertEquals(11, CategoryDefaults.forSlot(GarmentSlot.TOP).size)
        assertEquals(8, CategoryDefaults.forSlot(GarmentSlot.BOTTOM).size)
        assertEquals(7, CategoryDefaults.forSlot(GarmentSlot.FOOTWEAR).size)
        assertEquals(4, CategoryDefaults.forSlot(GarmentSlot.LAYER).size)
        assertEquals(5, CategoryDefaults.forSlot(GarmentSlot.ONE_PIECE).size)
        assertEquals(7, CategoryDefaults.forSlot(GarmentSlot.ACCESSORY).size)

        val dress = CategoryDefaults.findBySubCategory("Dress")
        val jumpsuit = CategoryDefaults.findBySubCategory("Jumpsuit")
        val coord = CategoryDefaults.findBySubCategory("Co-ord Set")
        assertEquals(GarmentSlot.ONE_PIECE, dress?.slot)
        assertEquals(GarmentSlot.ONE_PIECE, jumpsuit?.slot)
        assertEquals(GarmentSlot.ONE_PIECE, coord?.slot)

        val watch = CategoryDefaults.findBySubCategory("Watch")
        val scarf = CategoryDefaults.findBySubCategory("Scarf")
        val tote = CategoryDefaults.findBySubCategory("Tote Bag")
        assertEquals(GarmentSlot.ACCESSORY, watch?.slot)
        assertTrue(watch?.isVersatileBridge == true)
        assertEquals(GarmentSlot.ACCESSORY, scarf?.slot)
        assertEquals(FabricClass.WOOL, scarf?.fabric)
        assertEquals(GarmentSlot.ACCESSORY, tote?.slot)
        assertTrue(tote?.isVersatileBridge == true)

        val pullHoodie = CategoryDefaults.findBySubCategory("Pullover Hoodie")
        val zipHoodie = CategoryDefaults.findBySubCategory("Zip Hoodie")
        val legacyHoodie = CategoryDefaults.findBySubCategory("Hoodie")
        val sweatshirt = CategoryDefaults.findBySubCategory("Sweatshirt")
        assertEquals(GarmentFit.RELAXED_OVERSIZED, pullHoodie?.fit)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, zipHoodie?.fit)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, legacyHoodie?.fit)
        assertEquals("Hoodie", legacyHoodie?.subCategory)
        assertEquals(GarmentFit.REGULAR, sweatshirt?.fit)
        assertEquals(FabricClass.FLEECE, pullHoodie?.fabric)
        assertEquals(WarmthTier.MID, pullHoodie?.warmth)

        val sneaker = CategoryDefaults.findBySubCategory("Minimalist Sneaker")
        val twoToneSneaker = CategoryDefaults.findBySubCategory("Two-Tone Sneaker")
        val legacySneaker = CategoryDefaults.findBySubCategory("Minimalist / Two-Tone Sneaker")
        assertTrue(sneaker?.isVersatileBridge == true)
        assertTrue(twoToneSneaker?.isVersatileBridge == true)
        assertTrue(legacySneaker?.isVersatileBridge == true)
        assertEquals(0, sneaker?.wearLimit)

        assertNull(CategoryDefaults.findBySubCategory("Nonexistent Category"))
    }

    @Test
    fun `lock item request, weather context, and garment embedding enforce invariants`() {
        val top = Garment(
            id = "t1",
            name = "Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE),
        )
        val top2 = top.copy(id = "t2")
        assertThrows(IllegalArgumentException::class.java) {
            LockItemRequest(
                lockedGarments = emptyList(),
                context = ScoringContext(lane = OccasionLane.COLLEGE),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LockItemRequest(
                lockedGarments = listOf(top, top2),
                context = ScoringContext(lane = OccasionLane.COLLEGE),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            WeatherContext(precipProb = 105.0)
        }

        val emb1 = GarmentEmbedding("t1", byteArrayOf(1, 2, 3))
        val emb2 = GarmentEmbedding("t1", byteArrayOf(1, 2, 3))
        val emb3 = GarmentEmbedding("t1", byteArrayOf(1, 2, 4))
        assertEquals(emb1, emb2)
        assertEquals(emb1.hashCode(), emb2.hashCode())
        assertNotEquals(emb1, emb3)
    }

    @Test
    fun `outfit action RATED and rating levels map rewards within tolerance`() {
        assertEquals(
            listOf(OutfitAction.WORE, OutfitAction.SWAPPED, OutfitAction.REJECTED, OutfitAction.RATED),
            OutfitAction.entries,
        )
        assertEquals(OutfitAction.RATED, OutfitAction.valueOf("RATED"))

        assertEquals(
            listOf(
                OutfitRatingLevel.PASS,
                OutfitRatingLevel.MEH,
                OutfitRatingLevel.GOOD,
                OutfitRatingLevel.LOVE,
            ),
            OutfitRatingLevel.entries,
        )
        assertEquals("Pass", OutfitRatingLevel.PASS.label)
        assertEquals(-0.80, OutfitRatingLevel.PASS.reward)
        assertEquals("Meh", OutfitRatingLevel.MEH.label)
        assertEquals(-0.25, OutfitRatingLevel.MEH.reward)
        assertEquals("Good", OutfitRatingLevel.GOOD.label)
        assertEquals(0.45, OutfitRatingLevel.GOOD.reward)
        assertEquals("Love", OutfitRatingLevel.LOVE.label)
        assertEquals(0.90, OutfitRatingLevel.LOVE.reward)

        assertEquals(OutfitRatingLevel.PASS, OutfitRatingLevel.fromReward(-0.80))
        assertEquals(OutfitRatingLevel.MEH, OutfitRatingLevel.fromReward(-0.25))
        assertEquals(OutfitRatingLevel.GOOD, OutfitRatingLevel.fromReward(0.45))
        assertEquals(OutfitRatingLevel.LOVE, OutfitRatingLevel.fromReward(0.90))

        assertEquals(OutfitRatingLevel.PASS, OutfitRatingLevel.fromReward(-0.80 + 5e-5))
        assertEquals(OutfitRatingLevel.MEH, OutfitRatingLevel.fromReward(-0.25 - 9e-5))
        assertEquals(OutfitRatingLevel.GOOD, OutfitRatingLevel.fromReward(0.45 + 9e-5))
        assertEquals(OutfitRatingLevel.LOVE, OutfitRatingLevel.fromReward(0.90 - 5e-5))

        assertNull(OutfitRatingLevel.fromReward(null))
        assertNull(OutfitRatingLevel.fromReward(Double.NaN))
        assertNull(OutfitRatingLevel.fromReward(Double.POSITIVE_INFINITY))
        assertNull(OutfitRatingLevel.fromReward(Double.NEGATIVE_INFINITY))
        assertNull(OutfitRatingLevel.fromReward(0.0))
        assertNull(OutfitRatingLevel.fromReward(0.4502))
        assertNull(OutfitRatingLevel.fromReward(-0.8002))
    }

    @Test
    fun `user taste model state initializes identity matrix, validates invariants, and implements value equality`() {
        assertEquals(48, UserTasteModelState.FEATURE_DIM)
        assertEquals(1.0, UserTasteModelState.DEFAULT_LAMBDA)

        val initial = UserTasteModelState.initial()
        assertEquals(48, initial.weights.size)
        assertEquals(48 * 48, initial.covInv.size)
        assertEquals(0, initial.updateCount)
        assertTrue(initial.weights.all { it == 0.0f })
        for (row in 0 until 48) {
            for (col in 0 until 48) {
                val expected = if (row == col) 1.0f else 0.0f
                assertEquals(expected, initial.covInv[row * 48 + col])
            }
        }

        val scaled = UserTasteModelState.initial(lambda = 2.0)
        for (row in 0 until 48) {
            for (col in 0 until 48) {
                val expected = if (row == col) 0.5f else 0.0f
                assertEquals(expected, scaled.covInv[row * 48 + col])
            }
        }

        assertThrows(IllegalArgumentException::class.java) { UserTasteModelState.initial(lambda = 0.0) }
        assertThrows(IllegalArgumentException::class.java) { UserTasteModelState.initial(lambda = -1.0) }
        assertThrows(IllegalArgumentException::class.java) { UserTasteModelState.initial(lambda = Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { UserTasteModelState.initial(lambda = Double.POSITIVE_INFINITY) }

        assertThrows(IllegalArgumentException::class.java) {
            UserTasteModelState(weights = FloatArray(47), covInv = FloatArray(48 * 48))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UserTasteModelState(weights = FloatArray(48), covInv = FloatArray(48 * 48 - 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UserTasteModelState(weights = FloatArray(48), covInv = FloatArray(48 * 48), updateCount = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            val badWeights = FloatArray(48)
            badWeights[10] = Float.NaN
            UserTasteModelState(weights = badWeights, covInv = FloatArray(48 * 48))
        }
        assertThrows(IllegalArgumentException::class.java) {
            val badCov = FloatArray(48 * 48)
            badCov[100] = Float.POSITIVE_INFINITY
            UserTasteModelState(weights = FloatArray(48), covInv = badCov)
        }

        val initial2 = UserTasteModelState.initial()
        assertEquals(initial, initial2)
        assertEquals(initial.hashCode(), initial2.hashCode())

        val diffUpdate = initial.copy(updateCount = 1)
        assertNotEquals(initial, diffUpdate)

        val diffWeights = initial.weights.copyOf().apply { this[0] = 0.25f }
        assertNotEquals(initial, initial.copy(weights = diffWeights))

        val diffCov = initial.covInv.copyOf().apply { this[1] = 0.1f }
        assertNotEquals(initial, initial.copy(covInv = diffCov))

        val customA = UserTasteModelState(weights = diffWeights, covInv = diffCov, updateCount = 5)
        val customB = UserTasteModelState(weights = diffWeights.copyOf(), covInv = diffCov.copyOf(), updateCount = 5)
        assertEquals(customA, customB)
        assertEquals(customA.hashCode(), customB.hashCode())
    }

    @Test
    fun `outfit log ratingValue and scoring context banditState enforce contracts`() {
        val defaultLog = OutfitLog(
            id = "log_1",
            topId = "t1",
            bottomId = "b1",
            footwearId = "s1",
            lane = OccasionLane.COLLEGE,
            action = OutfitAction.WORE,
        )
        assertNull(defaultLog.ratingValue)

        val ratedLog = defaultLog.copy(
            id = "log_2",
            action = OutfitAction.RATED,
            ratingValue = OutfitRatingLevel.LOVE.reward,
        )
        assertEquals(OutfitAction.RATED, ratedLog.action)
        assertEquals(0.90, ratedLog.ratingValue)
        assertEquals(-1.0, defaultLog.copy(ratingValue = -1.0).ratingValue)
        assertEquals(1.0, defaultLog.copy(ratingValue = 1.0).ratingValue)

        assertThrows(IllegalArgumentException::class.java) { defaultLog.copy(ratingValue = -1.01) }
        assertThrows(IllegalArgumentException::class.java) { defaultLog.copy(ratingValue = 1.01) }
        assertThrows(IllegalArgumentException::class.java) { defaultLog.copy(ratingValue = Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { defaultLog.copy(ratingValue = Double.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { defaultLog.copy(ratingValue = Double.NEGATIVE_INFINITY) }

        val defaultContext = ScoringContext(lane = OccasionLane.COLLEGE)
        assertNull(defaultContext.banditState)

        val defaultFromProfiles = ScoringContext.fromProfiles(lane = OccasionLane.REGULAR)
        assertNull(defaultFromProfiles.banditState)

        val state = UserTasteModelState.initial().copy(updateCount = 3)
        val ctxWithState = ScoringContext(lane = OccasionLane.DATE, banditState = state)
        assertEquals(state, ctxWithState.banditState)

        val fromProfilesWithState = ScoringContext.fromProfiles(
            lane = OccasionLane.OUTING,
            profiles = listOf(UserColorProfile(ColorBucket.OLIVE, faceModifier = 0.5)),
            banditState = state,
        )
        assertEquals(state, fromProfilesWithState.banditState)
        assertEquals(0.5, fromProfilesWithState.faceModifiers[ColorBucket.OLIVE])
    }

    @Test
    fun `mannequin anchor offset validates bounds, coerces inputs, and attaches cleanly to garment`() {
        assertEquals(-0.5f, MannequinAnchorOffset.MIN_OFFSET)
        assertEquals(0.5f, MannequinAnchorOffset.MAX_OFFSET)
        assertEquals(0.75f, MannequinAnchorOffset.MIN_SCALE)
        assertEquals(1.35f, MannequinAnchorOffset.MAX_SCALE)

        val identity = MannequinAnchorOffset()
        assertEquals(0f, identity.offsetX)
        assertEquals(0f, identity.offsetY)
        assertEquals(1f, identity.scale)
        assertEquals(MannequinAnchorOffset.IDENTITY, identity)

        val minBoundary = MannequinAnchorOffset(offsetX = -0.5f, offsetY = -0.5f, scale = 0.75f, rotationDegrees = -45f)
        val maxBoundary = MannequinAnchorOffset(offsetX = 0.5f, offsetY = 0.5f, scale = 1.35f, rotationDegrees = 45f)
        assertEquals(-0.5f, minBoundary.offsetX)
        assertEquals(1.35f, maxBoundary.scale)
        assertEquals(-45f, minBoundary.rotationDegrees)
        assertEquals(45f, maxBoundary.rotationDegrees)

        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetX = -0.501f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetX = 0.501f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetY = -0.501f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetY = 0.501f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(scale = 0.749f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(scale = 1.351f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(rotationDegrees = -45.1f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(rotationDegrees = 45.1f) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetX = Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(offsetY = Float.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(scale = Float.NEGATIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { MannequinAnchorOffset(rotationDegrees = Float.NaN) }

        assertEquals(
            MannequinAnchorOffset(offsetX = -0.5f, offsetY = 0.5f, scale = 0.75f, rotationDegrees = -45f),
            MannequinAnchorOffset.coerce(offsetX = -2.0f, offsetY = 1.25f, scale = 0.2f, rotationDegrees = -90f),
        )
        assertEquals(
            MannequinAnchorOffset(offsetX = 0.2f, offsetY = -0.3f, scale = 1.35f, rotationDegrees = 45f),
            MannequinAnchorOffset.coerce(offsetX = 0.2f, offsetY = -0.3f, scale = 2.5f, rotationDegrees = 120f),
        )
        assertEquals(
            MannequinAnchorOffset.IDENTITY,
            MannequinAnchorOffset.coerce(
                offsetX = Float.NaN,
                offsetY = Float.POSITIVE_INFINITY,
                scale = Float.NEGATIVE_INFINITY,
                rotationDegrees = Float.NaN,
            ),
        )
        assertEquals(
            MannequinAnchorOffset.IDENTITY,
            MannequinAnchorOffset.coerce(offsetX = -0.0f, offsetY = -0.0f, scale = 1.0f, rotationDegrees = -0.0f),
        )

        val garment = Garment(
            id = "g_anchor",
            name = "White Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE),
        )
        assertEquals(MannequinAnchorOffset.IDENTITY, garment.mannequinOffset)

        val custom = MannequinAnchorOffset(offsetX = 0.12f, offsetY = -0.18f, scale = 1.15f)
        val nudged = garment.copy(mannequinOffset = custom)
        assertEquals(custom, nudged.mannequinOffset)
    }
}
