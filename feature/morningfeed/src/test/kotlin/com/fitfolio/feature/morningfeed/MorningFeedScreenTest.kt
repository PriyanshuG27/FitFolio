package com.fitfolio.feature.morningfeed

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.feature.morningfeed.calendar.CalendarDateUtil
import java.util.TimeZone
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

        composeRule.onNodeWithText("TODAY").assertIsDisplayed()
        composeRule.onNodeWithText("Today's Outfits").assertIsDisplayed()
        composeRule.onNodeWithText("Buy Check").assertDoesNotExist()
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

        composeRule.onNodeWithText("21°C · Dry").performClick()
        composeRule.onNodeWithText("Local Weather Context").assertIsDisplayed()
        composeRule.onNodeWithText("Warm 28°C").performClick()
        composeRule.onNodeWithText("Apply Weather").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("28°C · Dry").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Gym").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithContentDescription("Gym Tee").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Gym Tee").assertIsDisplayed()
        composeRule.onNodeWithText("Gym Tee").assertDoesNotExist()
    }

    @Test
    fun headerAndLiveWeatherSheetWork() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        var refreshed = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state.copy(
                        weatherLocationName = "New Delhi, Delhi, India",
                        presetCities = listOf("New Delhi", "Tokyo"),
                        weatherStatusMessage = "Synced New Delhi via Open-Meteo",
                    ),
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
                    onRefreshLiveWeather = { refreshed = true },
                    onSelectPresetCity = {},
                    onCitySearchQueryChange = {},
                    onSelectSearchedCity = {},
                    onOpenStoreScanner = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Untried Match").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Buy Check").assertDoesNotExist()
        composeRule.onNodeWithText("TODAY · COLLEGE").assertIsDisplayed()
        composeRule.onNodeWithText("clean in", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(" ms", substring = true).assertDoesNotExist()

        composeRule.onNodeWithText("21°C · Dry").performClick()
        composeRule.onNodeWithText("Open-Meteo Live Weather (No GPS)").assertIsDisplayed()
        composeRule.onNodeWithText("New Delhi, Delhi, India").assertIsDisplayed()
        composeRule.onNodeWithText("Synced New Delhi via Open-Meteo").assertIsDisplayed()
        composeRule.onNodeWithText("Tokyo").assertIsDisplayed()
        composeRule.onNodeWithText("Refresh").performClick()
        assertTrue(refreshed)
    }

    @Test
    fun settingsAndAiFilterDrawerWork() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        var settingsOpened = false
        var wildcardApplied = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state.copy(
                        edgeAiAvailable = true,
                        wildcardQuery = "date night",
                    ),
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
                    onRequestStylingTip = {},
                    onOpenSettings = { settingsOpened = true },
                    onWildcardQueryChange = {},
                    onApplyWildcardFilter = { wildcardApplied = true },
                    onClearWildcardFilter = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Settings").performClick()
        assertTrue(settingsOpened)

        // Filter bar is collapsed behind context filter toggle by default
        composeRule.onNodeWithText("Filter").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Context filter")
            .assertIsDisplayed()
            .assertIsNotSelected()
            .performClick()

        composeRule.onNodeWithContentDescription("Context filter").assertIsSelected()
        composeRule.onNodeWithText("Filter").assertIsDisplayed().performClick()
        assertTrue(wildcardApplied)

        composeRule.onNodeWithContentDescription("Context filter").performClick()
        composeRule.onNodeWithText("Filter").assertDoesNotExist()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Styling Note").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun swapDisplaysReplacementInCardAndLooksBetterRatingTrainsMl() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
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
                    onRateSwap = vm::rateSwap,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Swap 1").fetchSemanticsNodes().isNotEmpty()
        }

        // Open slot picker -> choose Top -> click replacement card directly inside SwapOnePieceBottomSheet
        composeRule.onAllNodesWithText("Swap 1").onFirst().performClick()
        composeRule.onNodeWithText("Swap One Piece").assertIsDisplayed()
        composeRule.onAllNodesWithText("Top:", substring = true).onFirst().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("SWAP OPTIONS").fetchSemanticsNodes().isNotEmpty()
        }
        val firstCandidate = vm.uiState.value.activeSwapState!!.candidates.first()
        composeRule.onAllNodesWithText(requireNotNull(firstCandidate.top).name).onLast().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Looks Better").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Original Better").assertIsDisplayed()
        composeRule.onNodeWithText("Looks Better").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Rated better than Fitfolio pick — ML taste updated").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, repo.swapPreferenceCalls)
    }

    @Test
    fun declutteredChromeHidesClutter() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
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

        composeRule.onNodeWithText("Buy Check").assertDoesNotExist()
        composeRule.onNodeWithText("Show different look").assertDoesNotExist()
        composeRule.onNodeWithText("#1 •", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("clean in", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(" ms", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Never Pair").assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("Never Pair").onFirst().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Context filter").assertDoesNotExist()

        // Score breakdown pills stay collapsed until Page 0 Match badge is tapped
        composeRule.onNodeWithText("Color ", substring = true).assertDoesNotExist()
        composeRule.onAllNodesWithText("Match", substring = true).onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Color ", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Color ", substring = true).onFirst().assertIsDisplayed()

        composeRule.onNodeWithText("LOOK 1 OF", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Next look").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("LOOK 2 OF", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("LOOK 2 OF", substring = true).assertIsDisplayed()
    }

    @Test
    fun tapRatingBarAndToggleOffWork() {
        val seed = MorningFeedFixtures.seedCloset().map {
            it.copy(wearsSinceWash = 1, totalWears = 3, cooldownUntilEpochMs = 0L)
        }
        val repo = FakeMorningFeedRepository(initialGarments = seed)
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
                    onRateOutfit = vm::onRateOutfit,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Love").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Pass").onFirst().assertIsDisplayed().assertIsNotSelected()
        composeRule.onAllNodesWithText("Meh").onFirst().assertIsDisplayed().assertIsNotSelected()
        composeRule.onAllNodesWithText("Good").onFirst().assertIsDisplayed().assertIsNotSelected()
        composeRule.onAllNodesWithText("Love").onFirst().assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertDoesNotExist()

        fun waitForRatingCommit(expectedCalls: Int) {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                repo.ratingCalls == expectedCalls && !vm.uiState.value.isSubmittingFeedback
            }
        }

        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Love").onFirst().performClick()
        waitForRatingCommit(expectedCalls = 1)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Saved to personal taste").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Love").onFirst().assertIsSelected()
        composeRule.onAllNodesWithText("Good").onFirst().assertIsNotSelected()
        assertEquals(1, repo.ratingCalls)
        assertEquals(0, repo.woreCalls)
        assertEquals(1, repo.tasteModelFlow.value?.updateCount)
        assertTrue(repo.garmentsFlow.value.all { it.wearsSinceWash == 1 && it.totalWears == 3 && it.cooldownUntilEpochMs == 0L })

        composeRule.onAllNodesWithText("Good").onFirst().performClick()
        waitForRatingCommit(expectedCalls = 2)
        composeRule.onAllNodesWithText("Good").onFirst().assertIsSelected()
        composeRule.onAllNodesWithText("Love").onFirst().assertIsNotSelected()

        // Tap Good again -> toggle off without inflating updateCount
        composeRule.onAllNodesWithText("Good").onFirst().performClick()
        waitForRatingCommit(expectedCalls = 3)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Saved to personal taste").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onAllNodesWithText("Good").onFirst().assertIsNotSelected()
        assertEquals(2, repo.tasteModelFlow.value?.updateCount)
        assertEquals(0, repo.woreCalls)
    }

    @Test
    fun activeWildcardKeepsDrawerOpen() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.DATE,
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state.copy(
                        edgeAiAvailable = true,
                        wildcardQuery = "rainy coffee date",
                        activeWildcardFilter = WildcardContextResult(
                            lane = OccasionLane.DATE,
                            precipProb = 80.0,
                            summary = "Rainy date filter",
                        ),
                    ),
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
                    onWildcardQueryChange = {},
                    onApplyWildcardFilter = {},
                    onClearWildcardFilter = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Context filter").assertIsSelected()
        composeRule.onNodeWithText("Filter").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear filter").assertIsDisplayed()
    }

    @Test
    fun flatLayMannequinTogglePreservesLookPagerPageAndKeepsTopBarVisible() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        val clickedGarments = mutableListOf<String>()
        val openedStudioLooks = mutableListOf<OutfitCandidate>()

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            var stageMode by remember { mutableStateOf(DisplayStageMode.FLAT_LAY) }
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenWardrobe = {},
                    onOpenGarmentDetail = { clickedGarments.add(it) },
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
                    mannequinEnabled = true,
                    displayStageMode = stageMode,
                    onSelectDisplayStageMode = { stageMode = it },
                    onOpenStudio = { openedStudioLooks.add(it) },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("LOOK 1 OF", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Top bar controls stay visible and unsqueezed on w411dp alongside the stage mode toggle
        composeRule.onNodeWithText("21°C · Dry").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
        composeRule.onNodeWithTag("display_stage_mode_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("display_stage_mode_FLAT_LAY").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("display_stage_mode_MANNEQUIN").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Flat-Lay").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText("Mannequin").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("lookbook_page_counter").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Page 1 of", substring = true).assertIsDisplayed()

        // Advance pager to Look 2
        composeRule.onNodeWithContentDescription("Next look").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("LOOK 2 OF", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Page 2 of", substring = true).assertIsDisplayed()
        val look2 = vm.uiState.value.outfits[1]

        // Toggle to Mannequin -> Look 2 stays Look 2 and cutouts remain interactive
        composeRule.onNodeWithText("Mannequin").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mannequin").assertIsSelected()
        composeRule.onNodeWithText("Flat-Lay").assertIsNotSelected()
        composeRule.onNodeWithTag("display_stage_mode_MANNEQUIN").assertIsSelected()
        composeRule.onNodeWithTag("display_stage_mode_FLAT_LAY").assertIsNotSelected()
        composeRule.onNodeWithText("LOOK 2 OF", substring = true).assertIsDisplayed()
        val look2Bottom = requireNotNull(look2.bottom)
        composeRule.onAllNodesWithContentDescription(look2Bottom.name)
            .firstDisplayed()
            .performClick()
        assertEquals(listOf(look2Bottom.id), clickedGarments)

        // Studio pill on Look 2 triggers callback with Look 2
        composeRule.onAllNodesWithText("Studio").firstDisplayed().performClick()
        assertEquals(listOf(look2), openedStudioLooks)

        // Toggle back to Flat-Lay -> Look 2 is still preserved
        composeRule.onNodeWithText("Flat-Lay").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Flat-Lay").assertIsSelected()
        composeRule.onNodeWithText("LOOK 2 OF", substring = true).assertIsDisplayed()

        // Swap 1 dialog also triggers Studio callback with Look 2
        composeRule.onAllNodesWithText("Swap 1").firstDisplayed().performClick()
        composeRule.onNodeWithText("Open Mix & Match Studio").assertIsDisplayed().performClick()
        assertEquals(listOf(look2, look2), openedStudioLooks)
    }

    @Test
    fun plannedForTodayBadgeFavoriteToggleAndCalendarButtonWorkInUi() {
        val now = 1_796_256_000_000L
        val utc = TimeZone.getTimeZone("UTC")
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utc)
        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "op_dress",
                name = "Emerald Silk Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Midi Dress",
                primaryColor = ColorBucket.FOREST_GREEN,
                formality = 3,
            ),
            MorningFeedFixtures.garment(
                id = "acc_watch",
                name = "Silver Watch",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Watch",
                primaryColor = ColorBucket.LIGHT_GRAY,
                formality = 3,
            ),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialPlannedOutfits = listOf(
                PlannedOutfit(
                    dateIso = todayIso,
                    lane = OccasionLane.OUTING,
                    onePieceId = "op_dress",
                    footwearId = "s_wht",
                    accessoryIds = listOf("acc_watch"),
                    createdAtEpochMs = now,
                ),
            ),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
            timeZone = utc,
        )
        var calendarClicks = 0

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
                    onToggleFavorite = vm::toggleFavorite,
                    onOpenCalendar = { calendarClicks++ },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("planned_for_today_badge").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("planned_for_today_badge").assertIsDisplayed()
        composeRule.onNodeWithText("Planned for Today").assertIsDisplayed()

        // Toggle favorite ON on Card #0
        composeRule.onAllNodesWithTag("favorite_toggle_button").firstDisplayed().assertIsNotSelected().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.favoriteOutfitsFlow.value.size == 1 && vm.uiState.value.favoriteOutfitKeys.size == 1
        }
        composeRule.onAllNodesWithTag("favorite_toggle_button").firstDisplayed().assertIsSelected()

        // Tap Calendar top-bar action
        composeRule.onNodeWithTag("morning_feed_calendar_button").assertIsDisplayed().performClick()
        assertEquals(1, calendarClicks)
    }

    @Test
    fun loadingStateRendersEditorialLookbookSkeletonWithoutBlockingTestClock() {
        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = MorningFeedUiState(isLoading = true),
                    onAddGarment = {},
                    onOpenWardrobe = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = {},
                    onOpenWeatherSheet = {},
                    onDismissWeatherSheet = {},
                    onApplyWeather = { _, _ -> },
                    onWoreThis = {},
                    onOpenSwapSheet = { _, _ -> },
                    onDismissSwapSheet = {},
                    onConfirmSwap = { _, _, _ -> },
                    onOpenNeverPair = {},
                    onDismissNeverPair = {},
                    onConfirmNeverPair = { _, _, _ -> },
                    onDismissBanner = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("morning_feed_loading_skeleton").assertIsDisplayed()
    }

    @Test
    fun applyingWildcardRendersAtelierLoadingIndicatorWithoutBlockingTestClock() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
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
                    uiState = state.copy(
                        edgeAiAvailable = true,
                        wildcardQuery = "coffee run",
                        isApplyingWildcard = true,
                    ),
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
                    onWildcardQueryChange = {},
                    onApplyWildcardFilter = {},
                    onClearWildcardFilter = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Context filter").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("coffee run").assertIsDisplayed()
        composeRule.onNodeWithTag("morning_feed_wildcard_loading").assertIsDisplayed()
        composeRule.onNodeWithText("Filter").assertDoesNotExist()
    }

    @Test
    fun constraintRepairDiffRowsRenderApplyInStudioSaveRuleAndZeroBannedCopy() {
        val closet = listOf(
            MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, subCategory = "Tailored Trousers", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 4, fabric = FabricClass.WOOL, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_snk", "White Court Sneakers", GarmentSlot.FOOTWEAR, subCategory = "Minimalist Sneaker", primaryColor = ColorBucket.WHITE, formality = 3, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_oxf", "Espresso Leather Oxford", GarmentSlot.FOOTWEAR, subCategory = "Dress Oxford", primaryColor = ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_DRESS, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("l_crm", "Cream Linen Overshirt", GarmentSlot.LAYER, subCategory = "Overshirt / Shacket", primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, fabric = FabricClass.OXFORD_POPLIN, warmth = WarmthTier.MID, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 5.0),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        var openedStudioOutfit: OutfitCandidate? = null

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
                    onOpenStudio = { openedStudioOutfit = it },
                    onConstraintRepairQueryChange = vm::updateConstraintRepairQuery,
                    onSubmitConstraintRepair = vm::submitConstraintRepair,
                    onAnchorConstraintRepair = vm::anchorConstraintRepairToOutfit,
                    onDismissConstraintRepair = vm::dismissConstraintRepair,
                    onSaveRepairRule = vm::saveRepairTasteRule,
                    onRunLaundryUnblockCheck = vm::runLaundryUnblockCheck,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_toggle").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("constraint_repair_input").assertDoesNotExist()
        composeRule.onNodeWithTag("constraint_repair_toggle").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_input").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("constraint_repair_input").performScrollTo().performTextInput(
            "Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt",
        )
        composeRule.onNodeWithTag("constraint_repair_submit").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_apply_button").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("constraint_repair_diff_list").assertIsDisplayed()
        composeRule.onNodeWithText("Apply in Studio").assertIsDisplayed()
        composeRule.onNodeWithText("Save Rule").assertIsDisplayed()
        composeRule.onNodeWithText("curated", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("magic", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("$0", substring = true).assertDoesNotExist()

        // Explicit [Save Rule] saves TasteRule
        composeRule.onNodeWithTag("constraint_repair_save_rule_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_rule_saved_label").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, repo.upsertTasteRuleCalls)

        // Explicit [Apply in Studio] opens Studio seeded with repaired look
        composeRule.onNodeWithTag("constraint_repair_apply_button").performClick()
        composeRule.waitForIdle()
        assertEquals("s_oxf", openedStudioOutfit?.footwear?.id)
        assertEquals("l_crm", openedStudioOutfit?.layer?.id)
    }

    @Test
    fun agentBriefingStripsRenderLaundryMarkCleanAndWeatherUpdatePlanActions() {
        val now = 1_700_000_000_000L
        val utcZone = TimeZone.getTimeZone("UTC")
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utcZone)
        val weatherBriefing = AgentBriefing(
            id = "weather_shift_$todayIso",
            type = AgentBriefingType.WEATHER_SHIFT_ALERT,
            status = AgentBriefingStatus.PENDING,
            title = "Weather shift for today's College plan",
            summary = "Rain (80%) conflicts with Camel Suede Loafer.",
            actionLabel = "Apply in Studio",
            targetDateIso = todayIso,
            targetGarmentIds = listOf("s_wht"),
            diffMutations = listOf(
                AgentDiffMutation(
                    actionLabel = "Swap Footwear",
                    slot = GarmentSlot.FOOTWEAR,
                    previousGarmentId = "s_suede",
                    previousLabel = "Camel Suede Loafer",
                    nextGarmentId = "s_wht",
                    nextLabel = "White Court Sneaker",
                    scoreDelta = 3.0,
                    reason = "Rain-safe replacement",
                ),
            ),
            scoreImpact = 3.0,
            createdAtEpochMs = now,
        )
        val laundryBriefing = AgentBriefing(
            id = "laundry_unblock",
            type = AgentBriefingType.LAUNDRY_UNBLOCK,
            status = AgentBriefingStatus.PENDING,
            title = "Unblock 2 high-match looks",
            summary = "Wash Navy Oxford to unlock 2 looks >= 85 Match.",
            actionLabel = "Mark Clean",
            targetGarmentIds = listOf("t_nvy"),
            diffMutations = listOf(
                AgentDiffMutation(
                    actionLabel = "Mark Clean",
                    slot = GarmentSlot.TOP,
                    nextGarmentId = "t_nvy",
                    nextLabel = "Navy Oxford",
                    scoreDelta = 6.0,
                    reason = "Unlocks 2 looks (>= 85)",
                ),
            ),
            scoreImpact = 6.0,
            createdAtEpochMs = now - 1_000L,
        )

        val repo = FakeMorningFeedRepository(
            initialGarments = listOf(
                MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, inLaundry = true),
                MorningFeedFixtures.garment("t_blk", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
                MorningFeedFixtures.garment("b_bge", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
                MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, subCategory = "Loafer", primaryColor = ColorBucket.BROWN_TAN, formality = 3, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
                MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, rainSensitive = false),
            ),
            initialWeather = WeatherContext(tempC = 20.0, apparentTempC = 20.0, precipProb = 80.0),
            initialPlannedOutfits = listOf(
                PlannedOutfit(
                    dateIso = todayIso,
                    lane = OccasionLane.COLLEGE,
                    topId = "t_blk",
                    bottomId = "b_bge",
                    footwearId = "s_suede",
                    createdAtEpochMs = now - 5_000L,
                ),
            ),
            initialAgentBriefings = listOf(weatherBriefing, laundryBriefing),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            timeZone = utcZone,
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
                    onOpenStudio = {},
                    onMarkBriefingClean = vm::markBriefingGarmentsClean,
                    onResolveWeatherBriefingOutfit = vm::resolveWeatherBriefingOutfit,
                    onUpdateWeatherBriefingPlan = vm::applyWeatherBriefingToPlan,
                    onDismissBriefing = vm::dismissAgentBriefing,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("weather_briefing_update_plan").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("laundry_briefing_mark_clean").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("weather_briefing_apply_studio").assertIsDisplayed()
        composeRule.onNodeWithTag("weather_briefing_update_plan").assertIsDisplayed()
        composeRule.onNodeWithTag("laundry_briefing_mark_clean").assertIsDisplayed()
        composeRule.onNodeWithText("curated", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("magic", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("$0", substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("laundry_briefing_mark_clean").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.markCleanCalls.contains("t_nvy")
        }

        composeRule.onNodeWithTag("weather_briefing_update_plan").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.plannedOutfitsFlow.value.firstOrNull { it.dateIso == todayIso }?.footwearId == "s_wht"
        }
        assertEquals(AgentBriefingStatus.APPLIED, repo.agentBriefingsFlow.value.first { it.id == "laundry_unblock" }.status)
        assertEquals(AgentBriefingStatus.APPLIED, repo.agentBriefingsFlow.value.first { it.id == "weather_shift_$todayIso" }.status)
    }

    @Test
    fun whenMannequinDisabledTodayHidesStageSwitcherStudioPillAndForcesFlatLay() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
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
                    mannequinEnabled = false,
                    displayStageMode = DisplayStageMode.MANNEQUIN,
                    onSelectDisplayStageMode = {},
                    onOpenStudio = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("LOOK 1 OF", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("display_stage_mode_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("display_stage_mode_MANNEQUIN").assertDoesNotExist()
        composeRule.onNodeWithText("Studio").assertDoesNotExist()
        composeRule.onNodeWithText("Today's Outfits").assertIsDisplayed()
    }

    @Test
    fun emptyLaneRendersEditorialPanelAndQuickSwitchCardsForReadyLanes() {
        var selectedLane: OccasionLane? = null
        var openClosetClicks = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                MorningFeedScreen(
                    uiState = MorningFeedUiState(
                        selectedLane = OccasionLane.REGULAR,
                        totalGarments = 12,
                        outfits = emptyList(),
                        readyOutfitsByLane = mapOf(
                            OccasionLane.COLLEGE to 15,
                            OccasionLane.DATE to 12,
                        ),
                        emptyReason = "No complete outfit (Top + Bottom or One-Piece, plus Footwear) matches this occasion lane yet.",
                        isLoading = false,
                    ),
                    onAddGarment = {},
                    onOpenWardrobe = { openClosetClicks++ },
                    onOpenGarmentDetail = {},
                    onSelectLane = { selectedLane = it },
                    onOpenWeatherSheet = {},
                    onDismissWeatherSheet = {},
                    onApplyWeather = { _, _ -> },
                    onWoreThis = {},
                    onOpenSwapSheet = { _, _ -> },
                    onDismissSwapSheet = {},
                    onConfirmSwap = { _, _, _ -> },
                    onOpenNeverPair = {},
                    onDismissNeverPair = {},
                    onConfirmNeverPair = { _, _, _ -> },
                    onDismissBanner = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("today_empty_hero_card").assertIsDisplayed()
        composeRule.onNodeWithText("No outfits ready for Regular").assertIsDisplayed()
        composeRule.onNodeWithTag("today_ready_lanes_section").assertIsDisplayed()
        composeRule.onNodeWithText("15 complete outfits ready today").assertIsDisplayed()
        composeRule.onNodeWithText("12 complete outfits ready today").assertIsDisplayed()
        composeRule.onNodeWithText("Open Closet").performClick()
        assertEquals(1, openClosetClicks)

        composeRule.onNodeWithTag("empty_lane_switch_COLLEGE").performScrollTo().performClick()
        assertEquals(OccasionLane.COLLEGE, selectedLane)
    }

    @Test
    fun fixWithAgentExpandsAnchoredConstraintRepairPanel() {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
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
                    onOpenStudio = {},
                    onConstraintRepairQueryChange = vm::updateConstraintRepairQuery,
                    onSubmitConstraintRepair = vm::submitConstraintRepair,
                    onAnchorConstraintRepair = vm::anchorConstraintRepairToOutfit,
                    onDismissConstraintRepair = vm::dismissConstraintRepair,
                    onSaveRepairRule = vm::saveRepairTasteRule,
                    onRunLaundryUnblockCheck = vm::runLaundryUnblockCheck,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wore_this_split_trailing").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("constraint_repair_input").assertDoesNotExist()
        composeRule.onAllNodesWithTag("wore_this_split_trailing").firstDisplayed().performClick()
        composeRule.onNodeWithText("Fix with Agent").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("CONSTRAINT REPAIR ·", substring = true).assertIsDisplayed()

        // Tapping Tune collapses cleanly
        composeRule.onNodeWithTag("constraint_repair_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("constraint_repair_input").assertDoesNotExist()
    }

    private fun SemanticsNodeInteractionCollection.firstDisplayed(): SemanticsNodeInteraction {
        val count = fetchSemanticsNodes().size
        return (0 until count)
            .map { get(it) }
            .first { runCatching { it.assertIsDisplayed() }.isSuccess }
    }
}
