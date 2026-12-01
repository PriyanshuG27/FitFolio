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
    fun `category defaults expose all 30 Phase 2 presets and distinguish Hoodie from Sweatshirt`() {
        assertEquals(30, CategoryDefaults.all.size)
        assertEquals(11, CategoryDefaults.forSlot(GarmentSlot.TOP).size)
        assertEquals(8, CategoryDefaults.forSlot(GarmentSlot.BOTTOM).size)
        assertEquals(7, CategoryDefaults.forSlot(GarmentSlot.FOOTWEAR).size)
        assertEquals(4, CategoryDefaults.forSlot(GarmentSlot.LAYER).size)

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
}
