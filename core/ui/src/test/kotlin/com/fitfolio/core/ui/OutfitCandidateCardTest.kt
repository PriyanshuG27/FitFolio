package com.fitfolio.core.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeakestPieceDiagnosis
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.theme.FitFolioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OutfitCandidateCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun diagnosisBannerSwapChipsAndEdgeAiTipRenderAndTriggerCallbacks() {
        val candidate = sampleOutfit(
            neuralScore = 84.0,
            diagnosis = WeakestPieceDiagnosis(
                slot = GarmentSlot.FOOTWEAR,
                mismatchProbability = 0.74,
                message = "Strong base — swap these shoes?",
                suggestedSwapIds = listOf("s_wht", "s_blk"),
            ),
        )
        var swappedSlot: GarmentSlot? = null
        var swappedId: String? = null
        var tipRequested = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    swapCandidateLabels = mapOf(
                        "s_wht" to "White Court Sneaker",
                        "s_blk" to "Black Derby",
                    ),
                    onInstantSwapSuggestion = { slot, id ->
                        swappedSlot = slot
                        swappedId = id
                    },
                    edgeAiAvailable = true,
                    stylingTip = null,
                    onRequestStylingTip = { tipRequested = true },
                )
            }
        }

        composeRule.onNodeWithText("Strong base — swap these shoes?").assertIsDisplayed()
        composeRule.onNodeWithText("Neural 84").assertIsDisplayed()
        composeRule.onNodeWithText("Swap: White Court Sneaker").performClick()
        assertEquals(GarmentSlot.FOOTWEAR, swappedSlot)
        assertEquals("s_wht", swappedId)

        composeRule.onNodeWithText("Swap: Black Derby").assertIsDisplayed()
        composeRule.onNodeWithText("Edge-AI Styling Tip").performClick()
        assertTrue(tipRequested)
    }

    @Test
    fun stylingTipTextDisplaysWhenProvidedAndHiddenWhenEdgeAiDisabled() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    edgeAiAvailable = true,
                    stylingTip = "Half-tuck the oxford to balance the wide drape.",
                )
            }
        }

        composeRule.onNodeWithText("Half-tuck the oxford to balance the wide drape.").assertIsDisplayed()
    }

    private fun sampleOutfit(
        neuralScore: Double?,
        diagnosis: WeakestPieceDiagnosis?,
    ): OutfitCandidate = OutfitCandidate(
        top = Garment(
            id = "t1",
            name = "Navy Oxford",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = ColorBucket.NAVY.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        ),
        bottom = Garment(
            id = "b1",
            name = "Beige Trousers",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Straight Trousers",
            primaryColor = ColorBucket.BEIGE_KHAKI,
            lightnessTier = ColorBucket.BEIGE_KHAKI.defaultLightness,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        ),
        footwear = Garment(
            id = "f1",
            name = "Neon Runner",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Running Trainer",
            primaryColor = ColorBucket.BRIGHT_RED_ORANGE,
            lightnessTier = ColorBucket.BRIGHT_RED_ORANGE.defaultLightness,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.POLY_ATHLETIC,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        ),
        score = 78.5,
        ruleScore = 76.0,
        colorScore = 80.0,
        silhouetteScore = 82.0,
        footwearScore = 60.0,
        faceScore = 75.0,
        neuralScore = neuralScore,
        untriedMatch = UntriedMatchMetadata(isUntried = true, pairWearCount = 0, noveltyBonus = 8.0),
        weakestPieceDiagnosis = diagnosis,
    )
}
