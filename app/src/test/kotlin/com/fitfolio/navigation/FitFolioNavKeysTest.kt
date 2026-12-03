package com.fitfolio.navigation

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FitFolioNavKeysTest {

    @Test
    fun `all 11 Navigation 3 keys including MannequinStudioKey variants round-trip via Kotlinx Serialization`() {
        val keys: List<FitFolioNavKey> = listOf(
            MorningFeedKey,
            WardrobeKey,
            AddGarmentKey,
            GarmentDetailKey("g_detail_1"),
            LockItemBuilderKey("g_lock_2"),
            MannequinStudioKey(),
            MannequinStudioKey(
                seedTopId = "top_1",
                seedBottomId = "bottom_1",
                seedFootwearId = "shoe_1",
                seedLayerId = "layer_1",
                lockedSlot = GarmentSlot.BOTTOM,
            ),
            MannequinStudioKey(seedTopId = "top_locked", lockedSlot = GarmentSlot.TOP),
            MannequinStudioKey(seedBottomId = "bottom_locked", lockedSlot = GarmentSlot.BOTTOM),
            MannequinStudioKey(seedFootwearId = "shoe_locked", lockedSlot = GarmentSlot.FOOTWEAR),
            MannequinStudioKey(seedLayerId = "layer_locked", lockedSlot = GarmentSlot.LAYER),
            StoreScannerKey,
            BackupRestoreKey,
            OnboardingKey(startInCalibration = false),
            OnboardingKey(startInCalibration = true),
            PackingKey,
            SettingsKey,
        )
        val encoded = Json.encodeToString(keys)
        val decoded = Json.decodeFromString<List<FitFolioNavKey>>(encoded)
        assertEquals(keys, decoded)
    }

    @Test
    fun `OutfitCandidate toMannequinStudioKey maps slots with and without layer and leaves lockedSlot null`() {
        val top = testGarment(id = "t_1", slot = GarmentSlot.TOP)
        val bottom = testGarment(id = "b_1", slot = GarmentSlot.BOTTOM)
        val footwear = testGarment(id = "f_1", slot = GarmentSlot.FOOTWEAR)
        val layer = testGarment(id = "l_1", slot = GarmentSlot.LAYER)

        val withoutLayer = testCandidate(top = top, bottom = bottom, footwear = footwear, layer = null)
        assertEquals(
            MannequinStudioKey(
                seedTopId = "t_1",
                seedBottomId = "b_1",
                seedFootwearId = "f_1",
                seedLayerId = null,
                lockedSlot = null,
            ),
            withoutLayer.toMannequinStudioKey(),
        )

        val withLayer = testCandidate(top = top, bottom = bottom, footwear = footwear, layer = layer)
        assertEquals(
            MannequinStudioKey(
                seedTopId = "t_1",
                seedBottomId = "b_1",
                seedFootwearId = "f_1",
                seedLayerId = "l_1",
                lockedSlot = null,
            ),
            withLayer.toMannequinStudioKey(),
        )
    }

    @Test
    fun `lockBuilderToMannequinStudioKey routes each GarmentSlot and handles null slot safely`() {
        assertEquals(
            MannequinStudioKey(seedTopId = "g_top", lockedSlot = GarmentSlot.TOP),
            lockBuilderToMannequinStudioKey("g_top", GarmentSlot.TOP),
        )
        assertEquals(
            MannequinStudioKey(seedBottomId = "g_bottom", lockedSlot = GarmentSlot.BOTTOM),
            lockBuilderToMannequinStudioKey("g_bottom", GarmentSlot.BOTTOM),
        )
        assertEquals(
            MannequinStudioKey(seedFootwearId = "g_shoe", lockedSlot = GarmentSlot.FOOTWEAR),
            lockBuilderToMannequinStudioKey("g_shoe", GarmentSlot.FOOTWEAR),
        )
        assertEquals(
            MannequinStudioKey(seedLayerId = "g_layer", lockedSlot = GarmentSlot.LAYER),
            lockBuilderToMannequinStudioKey("g_layer", GarmentSlot.LAYER),
        )
        assertEquals(
            MannequinStudioKey(),
            lockBuilderToMannequinStudioKey("g_unknown", null),
        )
    }

    @Test
    fun `MannequinStudioKey hides bottom dock while top-level tabs show it`() {
        assertTrue(shouldShowBottomDock(MorningFeedKey))
        assertTrue(shouldShowBottomDock(WardrobeKey))
        assertFalse(shouldShowBottomDock(MannequinStudioKey()))
        assertFalse(
            shouldShowBottomDock(
                MannequinStudioKey(seedBottomId = "g_bottom", lockedSlot = GarmentSlot.BOTTOM),
            ),
        )
    }

    private fun testGarment(id: String, slot: GarmentSlot): Garment = Garment(
        id = id,
        name = "Garment $id",
        slot = slot,
        subCategory = "Test",
        primaryColor = ColorBucket.WHITE,
        lightnessTier = LightnessTier.LIGHT,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.MID,
        occasions = setOf(OccasionLane.COLLEGE),
    )

    private fun testCandidate(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
    ): OutfitCandidate = OutfitCandidate(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        score = 88.0,
        ruleScore = 90.0,
        colorScore = 85.0,
        silhouetteScore = 86.0,
        footwearScore = 92.0,
        faceScore = 80.0,
        untriedMatch = UntriedMatchMetadata(isUntried = false),
    )
}
