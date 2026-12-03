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
import com.fitfolio.core.model.PlannedOutfit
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
    fun `all 12 Navigation 3 keys including MannequinStudioKey and OnboardingKey variants round-trip via Kotlinx Serialization`() {
        val keys: List<FitFolioNavKey> = listOf(
            MorningFeedKey,
            WardrobeKey,
            CalendarKey,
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
                seedAccessoryId = "acc_1",
            ),
            MannequinStudioKey(
                seedOnePieceId = "op_1",
                seedFootwearId = "shoe_2",
                seedLayerId = "layer_2",
                seedAccessoryId = "acc_2",
                lockedSlot = GarmentSlot.ONE_PIECE,
            ),
            MannequinStudioKey(seedTopId = "top_locked", lockedSlot = GarmentSlot.TOP),
            MannequinStudioKey(seedBottomId = "bottom_locked", lockedSlot = GarmentSlot.BOTTOM),
            MannequinStudioKey(seedFootwearId = "shoe_locked", lockedSlot = GarmentSlot.FOOTWEAR),
            MannequinStudioKey(seedLayerId = "layer_locked", lockedSlot = GarmentSlot.LAYER),
            MannequinStudioKey(seedOnePieceId = "op_locked", lockedSlot = GarmentSlot.ONE_PIECE),
            MannequinStudioKey(seedAccessoryId = "acc_locked", lockedSlot = GarmentSlot.ACCESSORY),
            StoreScannerKey,
            BackupRestoreKey,
            OnboardingKey(startInCalibration = false),
            OnboardingKey(startInCalibration = true),
            OnboardingKey(startWithAiSetup = true),
            OnboardingKey(startWithWelcome = true),
            PackingKey,
            SettingsKey,
        )
        val encoded = Json.encodeToString(keys)
        val decoded = Json.decodeFromString<List<FitFolioNavKey>>(encoded)
        assertEquals(keys, decoded)
    }

    @Test
    fun `OutfitCandidate toMannequinStudioKey maps two-piece and one-piece slots with accessory and leaves lockedSlot null`() {
        val top = testGarment(id = "t_1", slot = GarmentSlot.TOP)
        val bottom = testGarment(id = "b_1", slot = GarmentSlot.BOTTOM)
        val onePiece = testGarment(id = "op_1", slot = GarmentSlot.ONE_PIECE)
        val footwear = testGarment(id = "f_1", slot = GarmentSlot.FOOTWEAR)
        val layer = testGarment(id = "l_1", slot = GarmentSlot.LAYER)
        val accessory = testGarment(id = "a_1", slot = GarmentSlot.ACCESSORY)

        val withoutLayer = testCandidate(top = top, bottom = bottom, footwear = footwear, layer = null)
        assertEquals(
            MannequinStudioKey(
                seedTopId = "t_1",
                seedBottomId = "b_1",
                seedFootwearId = "f_1",
                seedLayerId = null,
                lockedSlot = null,
                seedOnePieceId = null,
                seedAccessoryId = null,
            ),
            withoutLayer.toMannequinStudioKey(),
        )

        val withLayerAndAccessory = testCandidate(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
        )
        assertEquals(
            MannequinStudioKey(
                seedTopId = "t_1",
                seedBottomId = "b_1",
                seedFootwearId = "f_1",
                seedLayerId = "l_1",
                lockedSlot = null,
                seedOnePieceId = null,
                seedAccessoryId = "a_1",
            ),
            withLayerAndAccessory.toMannequinStudioKey(),
        )

        val onePieceWithAccessory = testOnePieceCandidate(
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
        )
        assertEquals(
            MannequinStudioKey(
                seedTopId = null,
                seedBottomId = null,
                seedFootwearId = "f_1",
                seedLayerId = "l_1",
                lockedSlot = null,
                seedOnePieceId = "op_1",
                seedAccessoryId = "a_1",
            ),
            onePieceWithAccessory.toMannequinStudioKey(),
        )
    }

    @Test
    fun `PlannedOutfit toMannequinStudioKey maps two-piece and one-piece schedules including first accessory`() {
        val twoPiecePlan = PlannedOutfit(
            dateIso = "2026-12-04",
            lane = OccasionLane.COLLEGE,
            topId = "t_1",
            bottomId = "b_1",
            footwearId = "f_1",
            layerId = "l_1",
            accessoryIds = listOf("a_1", "a_2"),
        )
        assertEquals(
            MannequinStudioKey(
                seedTopId = "t_1",
                seedBottomId = "b_1",
                seedFootwearId = "f_1",
                seedLayerId = "l_1",
                lockedSlot = null,
                seedOnePieceId = null,
                seedAccessoryId = "a_1",
            ),
            twoPiecePlan.toMannequinStudioKey(),
        )

        val onePiecePlan = PlannedOutfit(
            dateIso = "2026-12-05",
            lane = OccasionLane.DATE,
            onePieceId = "op_1",
            footwearId = "f_2",
            layerId = null,
            accessoryIds = emptyList(),
        )
        assertEquals(
            MannequinStudioKey(
                seedTopId = null,
                seedBottomId = null,
                seedFootwearId = "f_2",
                seedLayerId = null,
                lockedSlot = null,
                seedOnePieceId = "op_1",
                seedAccessoryId = null,
            ),
            onePiecePlan.toMannequinStudioKey(),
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
            MannequinStudioKey(seedOnePieceId = "g_one_piece", lockedSlot = GarmentSlot.ONE_PIECE),
            lockBuilderToMannequinStudioKey("g_one_piece", GarmentSlot.ONE_PIECE),
        )
        assertEquals(
            MannequinStudioKey(seedAccessoryId = "g_accessory", lockedSlot = GarmentSlot.ACCESSORY),
            lockBuilderToMannequinStudioKey("g_accessory", GarmentSlot.ACCESSORY),
        )
        assertEquals(
            MannequinStudioKey(),
            lockBuilderToMannequinStudioKey("g_unknown", null),
        )
    }

    @Test
    fun `shouldShowBottomDock shows 4 top-level tabs including CalendarKey and hides detail or setup routes`() {
        assertTrue(shouldShowBottomDock(MorningFeedKey))
        assertTrue(shouldShowBottomDock(WardrobeKey))
        assertTrue(shouldShowBottomDock(CalendarKey))
        assertTrue(shouldShowBottomDock(StoreScannerKey))

        assertFalse(shouldShowBottomDock(BackupRestoreKey))
        assertFalse(shouldShowBottomDock(SettingsKey))
        assertFalse(shouldShowBottomDock(OnboardingKey()))
        assertFalse(shouldShowBottomDock(OnboardingKey(startWithWelcome = true)))
        assertFalse(shouldShowBottomDock(MannequinStudioKey()))
        assertFalse(
            shouldShowBottomDock(
                MannequinStudioKey(seedBottomId = "g_bottom", lockedSlot = GarmentSlot.BOTTOM),
            ),
        )
        assertFalse(shouldShowBottomDock(AddGarmentKey))
        assertFalse(shouldShowBottomDock(GarmentDetailKey("g_1")))
        assertFalse(shouldShowBottomDock(LockItemBuilderKey("g_1")))
        assertFalse(shouldShowBottomDock(PackingKey))
        assertFalse(shouldShowBottomDock(null))
    }

    @Test
    fun `resolveInitialBackStack gates first-run welcome, fallback AI setup, and completed returning users`() {
        val expectedWelcome = listOf(MorningFeedKey, OnboardingKey(startWithWelcome = true))
        assertEquals(
            expectedWelcome,
            resolveInitialBackStack(
                hasCompletedOnboarding = false,
                hasCompletedModelOnboarding = false,
                allFullStackReady = false,
            ),
        )
        assertEquals(
            expectedWelcome,
            resolveInitialBackStack(
                hasCompletedOnboarding = false,
                hasCompletedModelOnboarding = true,
                allFullStackReady = true,
            ),
        )

        assertEquals(
            listOf(MorningFeedKey, OnboardingKey(startWithAiSetup = true)),
            resolveInitialBackStack(
                hasCompletedOnboarding = true,
                hasCompletedModelOnboarding = false,
                allFullStackReady = false,
            ),
        )

        assertEquals(
            listOf(MorningFeedKey),
            resolveInitialBackStack(
                hasCompletedOnboarding = true,
                hasCompletedModelOnboarding = true,
                allFullStackReady = false,
            ),
        )
        assertEquals(
            listOf(MorningFeedKey),
            resolveInitialBackStack(
                hasCompletedOnboarding = true,
                hasCompletedModelOnboarding = false,
                allFullStackReady = true,
            ),
        )
        assertEquals(
            listOf(MorningFeedKey),
            resolveInitialBackStack(
                hasCompletedOnboarding = true,
                hasCompletedModelOnboarding = true,
                allFullStackReady = true,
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
        accessory: Garment? = null,
    ): OutfitCandidate = OutfitCandidate(
        top = top,
        bottom = bottom,
        footwear = footwear,
        layer = layer,
        accessory = accessory,
        score = 88.0,
        ruleScore = 90.0,
        colorScore = 85.0,
        silhouetteScore = 86.0,
        footwearScore = 92.0,
        faceScore = 80.0,
        untriedMatch = UntriedMatchMetadata(isUntried = false),
    )

    private fun testOnePieceCandidate(
        onePiece: Garment,
        footwear: Garment,
        layer: Garment?,
        accessory: Garment? = null,
    ): OutfitCandidate = OutfitCandidate(
        onePiece = onePiece,
        footwear = footwear,
        layer = layer,
        accessory = accessory,
        score = 90.0,
        ruleScore = 91.0,
        colorScore = 87.0,
        silhouetteScore = 88.0,
        footwearScore = 93.0,
        faceScore = 82.0,
        untriedMatch = UntriedMatchMetadata(isUntried = false),
    )
}
