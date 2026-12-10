package com.fitfolio.feature.morningfeed.studio

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.feature.morningfeed.FakeMorningFeedRepository
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MannequinStudioScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun independentSlotSwipesUpdateOnlySwipedSlotAndRespectLocks() {
        val closet = listOf(
            MorningFeedFixtures.garment("t_1", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
            MorningFeedFixtures.garment("t_2", "Navy Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 3, fabric = FabricClass.OXFORD_POPLIN),
            MorningFeedFixtures.garment("b_1", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
            MorningFeedFixtures.garment("b_2", "Dark Jeans", GarmentSlot.BOTTOM, primaryColor = ColorBucket.DARK_DENIM, fabric = FabricClass.DENIM, formality = 3),
            MorningFeedFixtures.garment("s_1", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
            MorningFeedFixtures.garment("l_1", "Olive Shacket", GarmentSlot.LAYER, primaryColor = ColorBucket.OLIVE, formality = 3),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        val tappedDetailIds = mutableListOf<String>()
        var backClicks = 0

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MannequinStudioScreen(
                    uiState = state,
                    onBackClick = { backClicks++ },
                    onOpenGarmentDetail = { tappedDetailIds.add(it) },
                    onSelectLane = vm::selectLane,
                    onToggleOpenLayerOverlay = vm::toggleOpenLayerOverlay,
                    onSlotPageSettled = vm::onSlotPageSettled,
                    onToggleSlotLock = vm::toggleSlotLock,
                    onRandomizeClean = vm::randomizeClean,
                    onRateOutfit = vm::onRateOutfit,
                    onWoreThis = vm::onWoreThis,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Active: ", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Initial: Beiges Chinos (b_1) + Black Crew Tee (t_1) + White Sneaker (s_1) + No Layer
        composeRule.onNodeWithText("Mannequin Studio").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_open_layer_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("Active: Black Crew Tee + Beige Chinos + White Sneaker").assertIsDisplayed()

        // Lock BOTTOM slot via studio_lock_BOTTOM
        composeRule.onNodeWithTag("studio_lock_BOTTOM").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Unlock Bottom").assertIsDisplayed()
        assertTrue(GarmentSlot.BOTTOM in vm.uiState.value.lockedSlots)

        // Swiping locked studio_pager_BOTTOM leaves BOTTOM unchanged ("b_1")
        composeRule.onNodeWithTag("studio_pager_BOTTOM").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals("b_1", vm.uiState.value.selectedBottom?.id)
        composeRule.onNodeWithText("Active: Black Crew Tee + Beige Chinos + White Sneaker").assertIsDisplayed()

        // Swiping unlocked studio_pager_TOP advances TOP to Navy Oxford without mutating locked BOTTOM
        composeRule.onNodeWithTag("studio_pager_TOP").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.selectedTop?.id == "t_2"
        }
        assertEquals("t_2", vm.uiState.value.selectedTop?.id)
        assertEquals("b_1", vm.uiState.value.selectedBottom?.id)
        composeRule.onNodeWithText("Active: Navy Oxford + Beige Chinos + White Sneaker").assertIsDisplayed()

        // Unlock BOTTOM and swipe studio_pager_BOTTOM -> updates BOTTOM to Dark Jeans while TOP stays Navy Oxford
        composeRule.onNodeWithTag("studio_lock_BOTTOM").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Lock Bottom").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_pager_BOTTOM").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.selectedBottom?.id == "b_2"
        }
        assertEquals("t_2", vm.uiState.value.selectedTop?.id)
        assertEquals("b_2", vm.uiState.value.selectedBottom?.id)
        composeRule.onNodeWithText("Active: Navy Oxford + Dark Jeans + White Sneaker").assertIsDisplayed()

        // Step LAYER to Olive Shacket -> "Open Layer" overlay toggle appears and toggles
        composeRule.onNodeWithContentDescription("Next Layer").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.selectedLayer?.id == "l_1"
        }
        composeRule.onNodeWithTag("studio_open_layer_toggle").assertIsDisplayed().assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio_open_layer_toggle").assertIsSelected()

        // Tapping Back invokes onBackClick
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backClicks)
    }

    @Test
    fun vetoBannerRatingsRandomizeWoreThisAndNeverPairWorkInUi() {
        val closet = listOf(
            MorningFeedFixtures.garment("t_1", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
            MorningFeedFixtures.garment("t_2", "White Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 3, fabric = FabricClass.OXFORD_POPLIN),
            MorningFeedFixtures.garment("b_1", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
            MorningFeedFixtures.garment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
            MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, formality = 3, rainSensitive = true),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
            random = Random(7),
        )
        vm.initialize(
            seedTopId = "t_1",
            seedBottomId = "b_1",
            seedFootwearId = "s_suede",
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MannequinStudioScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onToggleOpenLayerOverlay = vm::toggleOpenLayerOverlay,
                    onSlotPageSettled = vm::onSlotPageSettled,
                    onToggleSlotLock = vm::toggleSlotLock,
                    onRandomizeClean = vm::randomizeClean,
                    onRateOutfit = vm::onRateOutfit,
                    onWoreThis = vm::onWoreThis,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Love").fetchSemanticsNodes().isNotEmpty()
        }

        // Open weather sheet and enable Rain -> triggers RAIN_SENSITIVE_FOOTWEAR veto banner while keeping active mix visible
        composeRule.onNodeWithText("21°C · Dry").performClick()
        composeRule.onNodeWithText("Rainy 18°C").performClick()
        composeRule.onNodeWithText("Apply Weather").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Veto:", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("studio_veto_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Veto: Rain", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Active: Black Crew Tee + Beige Chinos + Camel Suede Loafer").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_utility_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_match_pill").assertIsDisplayed()
        composeRule.onNodeWithText(" Match", substring = true).assertIsDisplayed()

        // Tap Randomize Clean -> switches to clean dry-compatible footwear (White Sneaker) and clears veto
        composeRule.onNodeWithText("Randomize Clean").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.activeVeto == null && vm.uiState.value.selectedFootwear?.id == "s_wht"
        }
        composeRule.onNodeWithTag("studio_veto_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("studio_match_pill").assertIsDisplayed()
        composeRule.onNodeWithText(" Match", substring = true).assertIsDisplayed()

        // Tap Love rating -> highlights Love & shows "Saved to personal taste" without logging wear
        composeRule.onNodeWithText("Love").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Saved to personal taste").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Love").assertIsSelected()
        assertEquals(1, repo.ratingCalls)
        assertEquals(0, repo.woreCalls)

        // Tap Never Pair icon -> confirm dialog -> permanently vetoes pair while keeping outfit visible
        composeRule.onNodeWithContentDescription("Never Pair").performClick()
        composeRule.onNodeWithText("Never Pair Together").assertIsDisplayed()
        composeRule.onNodeWithText("Never Pair").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.neverPairCalls == 1 &&
                composeRule.onAllNodesWithText("Veto: Pair marked Never Pair.").fetchSemanticsNodes().isNotEmpty()
        }
        assertNotNull(vm.uiState.value.activeOutfit)

        // Tap Wore This -> logs wear event
        composeRule.onNodeWithText("Wore This").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.woreCalls == 1
        }
        assertEquals(1, repo.woreCalls)
    }

    @Test
    fun onePieceModeToggleAndAccessoryBarWorkInUi() {
        val closet = listOf(
            MorningFeedFixtures.garment("t_1", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
            MorningFeedFixtures.garment("b_1", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
            MorningFeedFixtures.garment("op_1", "Emerald Slip Dress", GarmentSlot.ONE_PIECE, subCategory = "Slip Dress", primaryColor = ColorBucket.FOREST_GREEN, formality = 3),
            MorningFeedFixtures.garment("acc_1", "Silver Watch", GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.LIGHT_GRAY, formality = 3),
            MorningFeedFixtures.garment("s_1", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MannequinStudioScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onToggleOpenLayerOverlay = vm::toggleOpenLayerOverlay,
                    onSlotPageSettled = vm::onSlotPageSettled,
                    onToggleSlotLock = vm::toggleSlotLock,
                    onRandomizeClean = vm::randomizeClean,
                    onRateOutfit = vm::onRateOutfit,
                    onWoreThis = vm::onWoreThis,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onDismissBanner = vm::dismissBanner,
                    onToggleOnePieceMode = vm::toggleOnePieceMode,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Active: ", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("studio_one_piece_toggle").assertIsDisplayed().assertIsNotSelected().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.isOnePieceMode && vm.uiState.value.activeOutfit?.onePiece?.id == "op_1"
        }
        composeRule.onNodeWithTag("studio_one_piece_toggle").assertIsSelected()
        composeRule.onNodeWithTag("studio_pager_ONE_PIECE").assertIsDisplayed()
        composeRule.onNodeWithText("Active: Emerald Slip Dress + White Sneaker").assertIsDisplayed()

        // Step accessory and lock it
        composeRule.onNodeWithTag("studio_accessory_bar").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Next Accessory").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.selectedAccessory?.id == "acc_1"
        }
        composeRule.onNodeWithText("Active: Emerald Slip Dress + White Sneaker + Silver Watch").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_lock_ACCESSORY").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Unlock Accessory").assertIsDisplayed()
    }

    @Test
    fun studioInlineConstraintRepairRendersDiffRowsAndAppliesOnExplicitTap() {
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
        val vm = MannequinStudioViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.REGULAR,
        )
        vm.initialize(
            seedTopId = "t_nvy",
            seedBottomId = "b_bge",
            seedFootwearId = "s_snk",
            seedLayerId = "l_crm",
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                MannequinStudioScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onToggleOpenLayerOverlay = vm::toggleOpenLayerOverlay,
                    onSlotPageSettled = vm::onSlotPageSettled,
                    onToggleSlotLock = vm::toggleSlotLock,
                    onRandomizeClean = vm::randomizeClean,
                    onRateOutfit = vm::onRateOutfit,
                    onWoreThis = vm::onWoreThis,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onDismissBanner = vm::dismissBanner,
                    onConstraintRepairQueryChange = vm::updateConstraintRepairQuery,
                    onSubmitConstraintRepair = vm::submitConstraintRepair,
                    onApplyRepairInStudio = vm::applyRepairInStudio,
                    onSaveRepairRule = vm::saveRepairTasteRule,
                    onDismissConstraintRepair = vm::dismissConstraintRepair,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Active: ", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("studio_constraint_repair_input").performScrollTo().performTextInput(
            "Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt",
        )
        composeRule.onNodeWithTag("studio_constraint_repair_submit").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("constraint_repair_apply_button").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("constraint_repair_diff_list").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("curated", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("magic", substring = true, ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("$0", substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("constraint_repair_apply_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.selectedFootwear?.id == "s_oxf" &&
                vm.uiState.value.selectedLayer?.id == "l_crm"
        }
        assertEquals(OccasionLane.COLLEGE, vm.uiState.value.selectedLane)
        assertEquals(0, repo.woreCalls)
    }
}
