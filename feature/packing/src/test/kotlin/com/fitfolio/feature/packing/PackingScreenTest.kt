package com.fitfolio.feature.packing

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import com.fitfolio.core.ui.theme.FitFolioTheme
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
class PackingScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun packingScreenRendersChecklistAndHidesEdgeAiWhenUnavailable() {
        val repo = FakePackingRepository(seedPackingCloset())
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                PackingScreen(
                    uiState = state,
                    onBackClick = {},
                    onTitleChange = vm::updateTitle,
                    onDaysChange = vm::updateDays,
                    onTargetTempChange = vm::updateTargetTempC,
                    onPrecipProbChange = vm::updatePrecipProb,
                    onLaneCountChange = vm::updateLaneCount,
                    onWildcardPromptChange = vm::updateWildcardPrompt,
                    onParseWildcard = vm::parseWildcardOccasion,
                    onSolvePlan = vm::generatePlan,
                    onToggleGarmentChecked = vm::toggleGarmentChecked,
                    onSavePlan = vm::saveCurrentPlan,
                    onLoadPack = vm::loadSavedPack,
                    onDeletePack = vm::deleteSavedPack,
                    onOpenGarmentDetail = {},
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.onNodeWithText("Trip Packing").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Edge-AI Trip Parser").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("Solve Packing List").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Save Pack").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Save Pack").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Saved Trip Packs").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Load").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun packingScreenDisplaysOnePieceAndAccessorySectionsWithoutDrafts() {
        val repo = FakePackingRepository(
            listOf(
                packingGarment("op_nvy", "Navy Midi Dress", GarmentSlot.ONE_PIECE, ColorBucket.NAVY, formality = 3),
                packingGarment("op_olv", "Olive Jumpsuit", GarmentSlot.ONE_PIECE, ColorBucket.OLIVE, formality = 3),
                packingGarment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 3, isBridge = true),
                packingGarment("acc_watch", "Black Watch", GarmentSlot.ACCESSORY, ColorBucket.BLACK, formality = 3, isBridge = true),
                packingGarment("op_draft", "Draft Dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK, formality = 3, isDraft = true),
                packingGarment("acc_draft", "Draft Tote", GarmentSlot.ACCESSORY, ColorBucket.BEIGE_KHAKI, formality = 3, isDraft = true),
            ),
        )
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                PackingScreen(
                    uiState = state,
                    onBackClick = {},
                    onTitleChange = vm::updateTitle,
                    onDaysChange = vm::updateDays,
                    onTargetTempChange = vm::updateTargetTempC,
                    onPrecipProbChange = vm::updatePrecipProb,
                    onLaneCountChange = vm::updateLaneCount,
                    onWildcardPromptChange = vm::updateWildcardPrompt,
                    onParseWildcard = vm::parseWildcardOccasion,
                    onSolvePlan = vm::generatePlan,
                    onToggleGarmentChecked = vm::toggleGarmentChecked,
                    onSavePlan = vm::saveCurrentPlan,
                    onLoadPack = vm::loadSavedPack,
                    onDeletePack = vm::deleteSavedPack,
                    onOpenGarmentDetail = {},
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.onNodeWithText("Solve Packing List").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Save Pack").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("ONE-PIECE (", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ACCESSORY (1)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Black Watch").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Day 1:", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Draft Dress").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Draft Tote").fetchSemanticsNodes().isEmpty())
    }
}
