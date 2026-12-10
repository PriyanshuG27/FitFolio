package com.fitfolio.feature.packing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import org.junit.Assert.assertFalse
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
    fun packingScreenRendersChecklistAndShowsOfflineItineraryWhenEdgeAiUnavailable() {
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
        composeRule.onNodeWithText("Trip Itinerary").assertIsDisplayed()
        composeRule.onNodeWithText("Offline parser").assertIsDisplayed()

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

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun packingScreenProgressBarCountersChecklistSpringAndRowTapWorkCleanly() {
        val repo = FakePackingRepository(seedPackingCloset())
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )
        val openedDetailIds = mutableListOf<String>()

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                SharedTransitionLayout {
                    AnimatedVisibility(visible = true) {
                        CompositionLocalProvider(
                            LocalAtelierSharedTransitionScope provides this@SharedTransitionLayout,
                            LocalAtelierAnimatedVisibilityScope provides this@AnimatedVisibility,
                        ) {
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
                                onOpenGarmentDetail = { openedDetailIds.add(it) },
                                onDismissBanner = vm::dismissBanner,
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Solve Packing List").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Save Pack").fetchSemanticsNodes().isNotEmpty()
        }

        val plan = vm.uiState.value.plan!!
        val totalItems = plan.garments.size
        val firstGarment = plan.garments.first()

        composeRule.onNodeWithTag("packing_checked_counter").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Packed 0 of $totalItems").assertIsDisplayed()
        composeRule.onNodeWithText("0% ready").assertIsDisplayed()
        composeRule.onNodeWithTag("packing_progress_bar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("packing_capsule_items").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("packing_capsule_outfits").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("packing_capsule_slots").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("packing_checkbox_${firstGarment.id}").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Packed 1 of $totalItems").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Packed 1 of $totalItems").assertIsDisplayed()

        composeRule.onNodeWithTag("packing_row_${firstGarment.id}").performScrollTo().performClick()
        assertTrue(firstGarment.id in openedDetailIds)
    }

    @Test
    fun temperatureSliderAndPresetSyncBidirectionallyAndSolvingIndicatorRenders() {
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

        composeRule.onNodeWithText("Cool 12°C").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("12°C").assertIsDisplayed()

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { action ->
                action(26f)
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("26°C").assertIsDisplayed()
        assertTrue(kotlin.math.abs(vm.uiState.value.targetTempC - 26.0) < 0.1)
    }

    @Test
    fun packingScreenOfflineItineraryParsesAndCapsuleAuditAddsRainBackup() {
        val closet = seedPackingCloset() + packingGarment(
            id = "s_rain_boot",
            name = "Rain Leather Boot",
            slot = GarmentSlot.FOOTWEAR,
            color = ColorBucket.BLACK,
            formality = 2,
            rainSensitive = false,
            isBridge = false,
        )
        val repo = FakePackingRepository(closet)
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
                    onAddBackup = vm::addBackupGarment,
                )
            }
        }

        composeRule.onNodeWithTag("packing_itinerary_input")
            .performTextReplacement("5 days Tokyo + Kyoto, rain 60%, 2 client dinners")
        composeRule.onNodeWithTag("packing_itinerary_apply_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("CAPSULE AUDIT").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("packing_audit_warning_0").performScrollTo().assertIsDisplayed()

        val backupId = vm.uiState.value.capsuleAudit!!.suggestedBackupGarments.first().id
        composeRule.onNodeWithTag("packing_add_backup_$backupId").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.capsuleAudit?.hasSinglePointFootwearReliance == false
        }
        assertFalse(vm.uiState.value.capsuleAudit!!.hasSinglePointFootwearReliance)
    }
}
