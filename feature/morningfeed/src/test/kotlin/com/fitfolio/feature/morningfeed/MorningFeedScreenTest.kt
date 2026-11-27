package com.fitfolio.feature.morningfeed

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.scoring.OutfitScoringEngine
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
class MorningFeedScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyClosetShowsCta() {
        val repo = FakeMorningFeedRepository(initialGarments = emptyList())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        var addClicked = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state,
                    onAddGarment = { addClicked = true },
                    onOpenWardrobe = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onWoreThis = vm::onWoreThis,
                    onOpenSwapSheet = vm::openSwapSheet,
                    onDismissSwapSheet = vm::dismissSwapSheet,
                    onConfirmSwap = vm::confirmSwap,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.onNodeWithText("Today's Outfits").assertIsDisplayed()
        composeRule.onNodeWithText("No garments in your closet yet").assertIsDisplayed()
        composeRule.onNodeWithText("Add Garment").performClick()
        assertTrue(addClicked)
    }

    @Test
    fun rendersFeedAndDialogs() {
        val repo = FakeMorningFeedRepository(
            initialGarments = MorningFeedFixtures.seedCloset(),
            initialWoreCount = 10,
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenWardrobe = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onWoreThis = vm::onWoreThis,
                    onOpenSwapSheet = vm::openSwapSheet,
                    onDismissSwapSheet = vm::dismissSwapSheet,
                    onConfirmSwap = vm::confirmSwap,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Untried Match").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Wore This").onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("Swap 1").onFirst().performClick()
        composeRule.onNodeWithText("Swap One Piece").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("21°C • Dry").performClick()
        composeRule.onNodeWithText("Local Weather Context").assertIsDisplayed()
        composeRule.onNodeWithText("Warm 28°C").performClick()
        composeRule.onNodeWithText("Apply Weather").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("28°C • Dry").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Gym").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Gym Tee").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Gym Tee").assertIsDisplayed()
    }
}
