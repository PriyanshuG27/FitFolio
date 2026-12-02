package com.fitfolio.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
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
import com.fitfolio.core.ui.components.MannequinStage
import com.fitfolio.core.ui.components.MannequinStudioStage
import com.fitfolio.core.ui.theme.FitFolioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
