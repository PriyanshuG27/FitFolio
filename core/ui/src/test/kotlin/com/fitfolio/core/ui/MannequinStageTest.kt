package com.fitfolio.core.ui

import android.graphics.Bitmap
import android.os.Build
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.MANNEQUIN_SHEEN_AGSL
import com.fitfolio.core.ui.components.MannequinStage
import com.fitfolio.core.ui.components.MannequinStudioStage
import com.fitfolio.core.ui.components.mannequinSlotAnchorFor
import com.fitfolio.core.ui.components.probeMannequinSheenShader
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.LocalCutoutsDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MannequinStageTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun staticMannequinStageRendersThreePieceSlotsAndTriggersGarmentClicks() {
        val outfit = sampleOutfit(withLayer = false)
        val clickedIds = mutableListOf<String>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                MannequinStage(
                    outfit = outfit,
                    modifier = Modifier.width(240.dp),
                    onGarmentClick = { clickedIds.add(it.id) },
                    skinToneTint = Color(0xFFDDC5AD),
                )
            }
        }

        composeRule.onNodeWithContentDescription("White Tee").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Beige Chinos").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("White Sneakers").assertIsDisplayed().performClick()

        assertEquals(listOf("t1", "b1", "f1"), clickedIds)
    }

    @Test
    fun staticMannequinStageZOrdersLayerAboveTopWithOpenLayerOverlay() {
        val outfit = sampleOutfit(withLayer = true)
        val clickedIds = mutableListOf<String>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                MannequinStage(
                    outfit = outfit,
                    modifier = Modifier.width(240.dp),
                    onGarmentClick = { clickedIds.add(it.id) },
                    openLayerOverlay = true,
                    skinToneTint = Color(0xFFDDC5AD),
                )
            }
        }

        composeRule.onNodeWithContentDescription("Olive Jacket").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Beige Chinos").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("White Sneakers").assertIsDisplayed().performClick()
        // Tapping the center torso area where z=4 LAYER overlaps z=3 TOP resolves to the frontmost LAYER
        composeRule.onNodeWithContentDescription("White Tee").assertIsDisplayed().performClick()

        assertEquals(listOf("l1", "b1", "f1", "l1"), clickedIds)
    }

    @Test
    fun mannequinStudioStageSupportsBandSwipesStepButtonsLocksNoLayerAndLaundryBadge() {
        val jacket = garment("l1", "Olive Jacket", GarmentSlot.LAYER)
        val top1 = garment("t1", "White Tee", GarmentSlot.TOP, fit = GarmentFit.RELAXED_OVERSIZED)
        val top2 = garment("t2", "Navy Henley", GarmentSlot.TOP, cooldownUntilEpochMs = 5_000L)
        val bottom1 = garment("b1", "Beige Chinos", GarmentSlot.BOTTOM)
        val bottom2 = garment("b2", "Dark Jeans", GarmentSlot.BOTTOM)
        val shoe1 = garment("f1", "White Sneakers", GarmentSlot.FOOTWEAR)

        val layerItems = listOf<Garment?>(null, jacket)
        val topItems = listOf(top1, top2)
        val bottomItems = listOf(bottom1, bottom2)
        val footwearItems = listOf(shoe1)

        var topLocked by mutableStateOf(false)
        var bottomLocked by mutableStateOf(true)
        var layerLocked by mutableStateOf(false)
        var footwearLocked by mutableStateOf(false)
        val tappedIds = mutableListOf<String>()
        var currentTopPage = 0
        var currentBottomPage = 0

        composeRule.setContent {
            val layerPager = rememberPagerState(initialPage = 0, pageCount = { layerItems.size })
            val topPager = rememberPagerState(initialPage = 0, pageCount = { topItems.size })
            val bottomPager = rememberPagerState(initialPage = 0, pageCount = { bottomItems.size })
            val footwearPager = rememberPagerState(initialPage = 0, pageCount = { footwearItems.size })
            currentTopPage = topPager.currentPage
            currentBottomPage = bottomPager.currentPage

            FitFolioTheme(darkTheme = true) {
                MannequinStudioStage(
                    layerItems = layerItems,
                    layerPagerState = layerPager,
                    layerLocked = layerLocked,
                    onToggleLayerLock = { layerLocked = !layerLocked },
                    topItems = topItems,
                    topPagerState = topPager,
                    topLocked = topLocked,
                    onToggleTopLock = { topLocked = !topLocked },
                    bottomItems = bottomItems,
                    bottomPagerState = bottomPager,
                    bottomLocked = bottomLocked,
                    onToggleBottomLock = { bottomLocked = !bottomLocked },
                    footwearItems = footwearItems,
                    footwearPagerState = footwearPager,
                    footwearLocked = footwearLocked,
                    onToggleFootwearLock = { footwearLocked = !footwearLocked },
                    modifier = Modifier.fillMaxWidth(),
                    openLayerOverlay = true,
                    nowEpochMs = 1_000L,
                    onGarmentTap = { tappedIds.add(it.id) },
                )
            }
        }

        // Initially layer index 0 is null -> "No Layer" pill visible
        composeRule.onNodeWithText("No Layer").assertIsDisplayed()
        composeRule.onNodeWithText("Laundry").assertDoesNotExist()

        // Tap active garments on studio stage
        composeRule.onNodeWithContentDescription("White Tee").performClick()
        composeRule.onNodeWithContentDescription("Beige Chinos").performClick()
        composeRule.onNodeWithContentDescription("White Sneakers").performClick()
        assertEquals(listOf("t1", "b1", "f1"), tappedIds)

        // Advance LAYER to index 1 via Next Layer button -> Olive Jacket appears & becomes tappable
        composeRule.onNodeWithContentDescription("Next Layer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No Layer").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Olive Jacket").performClick()
        assertEquals(listOf("t1", "b1", "f1", "l1"), tappedIds)

        // Swipe unlocked TOP pager left -> advances to Navy Henley (which is on cooldown at nowEpochMs=1_000L)
        composeRule.onNodeWithTag("studio_pager_TOP").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(1, currentTopPage)
        composeRule.onNodeWithText("Laundry").assertIsDisplayed()

        // Locked BOTTOM pager ignores swipe
        composeRule.onNodeWithTag("studio_lock_BOTTOM").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Unlock Bottom").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_pager_BOTTOM").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(0, currentBottomPage)

        // Unlock BOTTOM via lock button -> swipe now works
        composeRule.onNodeWithTag("studio_lock_BOTTOM").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Lock Bottom").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_pager_BOTTOM").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(1, currentBottomPage)

        // Lock TOP via contentDescription
        composeRule.onNodeWithContentDescription("Lock Top").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Unlock Top").assertIsDisplayed()
    }

    @Test
    fun onePieceAndAccessoryAnchorsAndStaticMannequinStageWorkCleanly() {
        val onePieceAnchor = mannequinSlotAnchorFor(GarmentSlot.ONE_PIECE)
        assertEquals(0.170f, onePieceAnchor.yTop, 0.001f)
        assertEquals(0.850f, onePieceAnchor.yBottom, 0.001f)

        val watchAnchor = mannequinSlotAnchorFor(GarmentSlot.ACCESSORY, subCategory = "Watch")
        val necklaceAnchor = mannequinSlotAnchorFor(GarmentSlot.ACCESSORY, subCategory = "Gold Necklace")
        val beltAnchor = mannequinSlotAnchorFor(GarmentSlot.ACCESSORY, subCategory = "Leather Belt")
        assertTrue(watchAnchor.zIndex > onePieceAnchor.zIndex)
        assertTrue(watchAnchor.xCenterFraction > 0.6f)
        assertTrue(necklaceAnchor.yTop < beltAnchor.yTop)

        val onePiece = garment("op1", "Emerald Slip Dress", GarmentSlot.ONE_PIECE)
        val footwear = garment("f1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val accessory = garment("a1", "Silver Watch", GarmentSlot.ACCESSORY).copy(subCategory = "Watch")
        val outfit = OutfitCandidate(
            top = null,
            bottom = null,
            onePiece = onePiece,
            footwear = footwear,
            layer = null,
            accessory = accessory,
            score = 88.0,
            ruleScore = 88.0,
            colorScore = 88.0,
            silhouetteScore = 88.0,
            footwearScore = 85.0,
            faceScore = 80.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        val clicked = mutableListOf<String>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                MannequinStage(
                    outfit = outfit,
                    modifier = Modifier.width(240.dp),
                    onGarmentClick = { clicked.add(it.id) },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Emerald Slip Dress").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("White Sneakers").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Silver Watch").assertIsDisplayed().performClick()
        assertEquals(listOf("op1", "f1", "a1"), clicked)
    }

    @Test
    fun interactiveStudioStageSupportsOnePieceModeAndAccessoryPager() {
        val onePiece = garment("op1", "Navy Jumpsuit", GarmentSlot.ONE_PIECE)
        val footwear = garment("f1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val accessory = garment("a1", "Leather Belt", GarmentSlot.ACCESSORY).copy(subCategory = "Belt")
        val tappedIds = mutableListOf<String>()
        var onePieceLocked by mutableStateOf(false)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                val layerPager = rememberPagerState(initialPage = 0) { 1 }
                val topPager = rememberPagerState(initialPage = 0) { 0 }
                val bottomPager = rememberPagerState(initialPage = 0) { 0 }
                val onePiecePager = rememberPagerState(initialPage = 0) { 1 }
                val footwearPager = rememberPagerState(initialPage = 0) { 1 }
                val accessoryPager = rememberPagerState(initialPage = 1) { 2 }

                MannequinStudioStage(
                    layerItems = listOf(null),
                    layerPagerState = layerPager,
                    layerLocked = false,
                    onToggleLayerLock = {},
                    topItems = emptyList(),
                    topPagerState = topPager,
                    topLocked = false,
                    onToggleTopLock = {},
                    bottomItems = emptyList(),
                    bottomPagerState = bottomPager,
                    bottomLocked = false,
                    onToggleBottomLock = {},
                    footwearItems = listOf(footwear),
                    footwearPagerState = footwearPager,
                    footwearLocked = false,
                    onToggleFootwearLock = {},
                    openLayerOverlay = false,
                    onGarmentTap = { tappedIds.add(it.id) },
                    isOnePieceMode = true,
                    onePieceItems = listOf(onePiece),
                    onePiecePagerState = onePiecePager,
                    onePieceLocked = onePieceLocked,
                    onToggleOnePieceLock = { onePieceLocked = !onePieceLocked },
                    accessoryItems = listOf(null, accessory),
                    accessoryPagerState = accessoryPager,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        composeRule.onNodeWithTag("studio_pager_ONE_PIECE").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_layer_ACCESSORY").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Navy Jumpsuit").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Leather Belt").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("White Sneakers").assertIsDisplayed().performClick()
        assertEquals(listOf("op1", "a1", "f1"), tappedIds)

        composeRule.onNodeWithContentDescription("Lock One-Piece").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Unlock One-Piece").assertIsDisplayed()
    }

    @Test
    fun mannequinSheenAgslProbeSafelyFallsBackAndExcludesIdleBreathing() {
        assertTrue(MANNEQUIN_SHEEN_AGSL.contains("uTiltOffset"))
        assertTrue(MANNEQUIN_SHEEN_AGSL.contains("uDragHighlight"))
        assertTrue(MANNEQUIN_SHEEN_AGSL.contains("0.02"))
        assertFalse(MANNEQUIN_SHEEN_AGSL.contains("uBreathe"))

        assertNull(probeMannequinSheenShader(sdkInt = Build.VERSION_CODES.S_V2))
        assertNull(probeMannequinSheenShader(shaderSource = "invalid { shader", sdkInt = 35))
        // Probing valid AGSL in Robolectric never throws (returns RuntimeShader or null cleanly)
        runCatching { probeMannequinSheenShader(sdkInt = Build.VERSION_CODES.TIRAMISU) }.getOrThrow()
    }

    @Test
    fun mannequinStudioStageEmitsSegmentTickHapticOnPagerSnap() {
        val top1 = garment("t1", "White Tee", GarmentSlot.TOP)
        val top2 = garment("t2", "Black Polo", GarmentSlot.TOP)
        val bottom = garment("b1", "Beige Chinos", GarmentSlot.BOTTOM)
        val shoe = garment("f1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val recordedHaptics = mutableListOf<Int>()
        val spyView = object : FrameLayout(ApplicationProvider.getApplicationContext()) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                recordedHaptics.add(feedbackConstant)
                return true
            }
        }

        composeRule.setContent {
            val layerPager = rememberPagerState(initialPage = 0) { 1 }
            val topPager = rememberPagerState(initialPage = 0) { 2 }
            val bottomPager = rememberPagerState(initialPage = 0) { 1 }
            val footwearPager = rememberPagerState(initialPage = 0) { 1 }

            CompositionLocalProvider(LocalView provides spyView) {
                FitFolioTheme(darkTheme = false) {
                    MannequinStudioStage(
                        layerItems = listOf(null),
                        layerPagerState = layerPager,
                        layerLocked = false,
                        onToggleLayerLock = {},
                        topItems = listOf(top1, top2),
                        topPagerState = topPager,
                        topLocked = false,
                        onToggleTopLock = {},
                        bottomItems = listOf(bottom),
                        bottomPagerState = bottomPager,
                        bottomLocked = false,
                        onToggleBottomLock = {},
                        footwearItems = listOf(shoe),
                        footwearPagerState = footwearPager,
                        footwearLocked = false,
                        onToggleFootwearLock = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(recordedHaptics.isEmpty())

        composeRule.onNodeWithContentDescription("Next Top").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(AtelierHaptics.resolveSegmentTickConstant()), recordedHaptics)
    }

    @Test
    fun cutoutImageWithCastShadowRendersAllSixGarmentSlotsCleanly() {
        assertCutoutShadowSlotsRenderCleanly()
    }

    @Test
    @Config(sdk = [28])
    fun cutoutImageApi28ShadowFallbackRendersAllSixGarmentSlotsCleanly() {
        assertCutoutShadowSlotsRenderCleanly()
    }

    private fun assertCutoutShadowSlotsRenderCleanly() {
        val cutoutsDir = File(
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir,
            "test_cutouts_${System.nanoTime()}",
        ).apply { mkdirs() }
        val sampleFile = File(cutoutsDir, "sample_cutout.webp")
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.argb(255, 40, 40, 40))
        FileOutputStream(sampleFile).use { out ->
            @Suppress("DEPRECATION")
            bmp.compress(Bitmap.CompressFormat.WEBP, 90, out)
        }
        bmp.recycle()

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalCutoutsDir provides cutoutsDir) {
                    FitFolioTheme(darkTheme = true) {
                        Column {
                            GarmentSlot.entries.forEach { slot ->
                                CutoutImage(
                                    imageCutoutPath = "sample_cutout.webp",
                                    contentDescription = "Cutout_${slot.name}",
                                    slotFallback = slot,
                                    castShadow = true,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }
                    }
                }
            }

            composeRule.waitForIdle()
            GarmentSlot.entries.forEach { slot ->
                composeRule.onNodeWithContentDescription("Cutout_${slot.name}").assertIsDisplayed()
            }
        } finally {
            cutoutsDir.deleteRecursively()
        }
    }

    private fun sampleOutfit(withLayer: Boolean): OutfitCandidate {
        val top = garment(
            id = "t1",
            name = "White Tee",
            slot = GarmentSlot.TOP,
            mannequinOffset = MannequinAnchorOffset(offsetX = 0.04f, offsetY = -0.02f, scale = 1.05f),
        )
        val bottom = garment("b1", "Beige Chinos", GarmentSlot.BOTTOM)
        val footwear = garment("f1", "White Sneakers", GarmentSlot.FOOTWEAR)
        val layer = if (withLayer) {
            garment("l1", "Olive Jacket", GarmentSlot.LAYER)
        } else {
            null
        }
        return OutfitCandidate(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            score = 86.0,
            ruleScore = 85.0,
            colorScore = 88.0,
            silhouetteScore = 84.0,
            footwearScore = 82.0,
            faceScore = 85.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
    }

    private fun garment(
        id: String,
        name: String,
        slot: GarmentSlot,
        fit: GarmentFit = GarmentFit.REGULAR,
        cooldownUntilEpochMs: Long = 0L,
        mannequinOffset: MannequinAnchorOffset = MannequinAnchorOffset.IDENTITY,
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = slot.name,
        primaryColor = ColorBucket.WHITE,
        lightnessTier = ColorBucket.WHITE.defaultLightness,
        formality = 2,
        fit = fit,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        cooldownUntilEpochMs = cooldownUntilEpochMs,
        mannequinOffset = mannequinOffset,
    )
}
