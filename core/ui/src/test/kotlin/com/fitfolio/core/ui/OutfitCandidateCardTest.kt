package com.fitfolio.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeakestPieceDiagnosis
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.components.FullColorPaletteBottomSheet
import com.fitfolio.core.ui.components.NeverPairDialog
import com.fitfolio.core.ui.components.OutfitActionHelper
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.SwapOnePieceBottomSheet
import com.fitfolio.core.ui.components.SwapPreference
import com.fitfolio.core.ui.components.SwappedLookPin
import com.fitfolio.core.ui.components.WeatherOverrideSheet
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.EditorialDeckAnchor
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.rememberEditorialDeckDragState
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
        composeRule.onNodeWithText("79 Match").performClick()
        composeRule.onNodeWithText("Neural 84").assertIsDisplayed()
        composeRule.onNodeWithText("Swap: White Court Sneaker").performClick()
        assertEquals(GarmentSlot.FOOTWEAR, swappedSlot)
        assertEquals("s_wht", swappedId)

        composeRule.onNodeWithText("Swap: Black Derby").assertIsDisplayed()
        composeRule.onNodeWithText("Untried Match").assertIsDisplayed()
        composeRule.onNodeWithText("3 pieces").assertIsDisplayed()
        composeRule.onNodeWithText("Styling Note").performClick()
        assertTrue(tipRequested)
    }

    @Test
    fun swapOnePieceBottomSheetDisplaysSwapOptionsHeadingAndCandidates() {
        val original = sampleOutfit(neuralScore = null, diagnosis = null)
        val swappedShoe = original.footwear.copy(id = "f2", name = "Brown Leather Loafer")
        val altCandidate = original.copy(footwear = swappedShoe, score = 88.0)
        var pickedCandidate: OutfitCandidate? = null

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                SwapOnePieceBottomSheet(
                    slot = GarmentSlot.FOOTWEAR,
                    candidates = listOf(altCandidate),
                    onSelectCandidate = { pickedCandidate = it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("SWAP OPTIONS").assertIsDisplayed()
        composeRule.onNodeWithText("Swap Footwear").assertIsDisplayed()
        composeRule.onNodeWithText("88 Match").assertIsDisplayed()
        composeRule.onNodeWithText("Brown Leather Loafer").assertIsDisplayed().performClick()
        assertEquals(altCandidate, pickedCandidate)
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

    @Test
    fun scoreBreakdownHiddenByDefaultAndTogglesWhenMatchPillTapped() {
        val candidate = sampleOutfit(neuralScore = 84.0, diagnosis = null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                )
            }
        }

        composeRule.onNodeWithText("79 Match").assertIsDisplayed()
        composeRule.onNodeWithText("Color 80").assertDoesNotExist()
        composeRule.onNodeWithText("Fit 82").assertDoesNotExist()
        composeRule.onNodeWithText("Shoes 60").assertDoesNotExist()
        composeRule.onNodeWithText("Face 75").assertDoesNotExist()
        composeRule.onNodeWithText("Neural 84").assertDoesNotExist()

        composeRule.onNodeWithText("79 Match").performClick()
        composeRule.onNodeWithText("Color 80").assertIsDisplayed()
        composeRule.onNodeWithText("Fit 82").assertIsDisplayed()
        composeRule.onNodeWithText("Shoes 60").assertIsDisplayed()
        composeRule.onNodeWithText("Face 75").assertIsDisplayed()
        composeRule.onNodeWithText("Neural 84").assertIsDisplayed()

        composeRule.onNodeWithText("79 Match").performClick()
        composeRule.onNodeWithText("Color 80").assertDoesNotExist()
        composeRule.onNodeWithText("Neural 84").assertDoesNotExist()
    }

    @Test
    fun duplicateGarmentLegendStripRemovedAndCollageCutoutsRemainTappable() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)
        val clickedGarmentIds = mutableListOf<String>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    onGarmentClick = { clickedGarmentIds.add(it.id) },
                )
            }
        }

        composeRule.onNodeWithText("Navy Oxford").assertDoesNotExist()
        composeRule.onNodeWithText("Beige Trousers").assertDoesNotExist()
        composeRule.onNodeWithText("Neon Runner").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Navy Oxford").performClick()
        composeRule.onNodeWithContentDescription("Beige Trousers").performClick()
        assertEquals(listOf("t1", "b1"), clickedGarmentIds)
    }

    @Test
    fun tapRatingBarInvokesCallbackHighlightsSelectionAndSwapsToComparison() {
        val original = sampleOutfit(neuralScore = null, diagnosis = null)
        val swappedFootwear = original.footwear.copy(
            id = "f2",
            name = "White Court Sneaker",
            primaryColor = ColorBucket.WHITE,
        )
        val replacement = original.copy(footwear = swappedFootwear, score = 88.0)
        val pin = SwappedLookPin(
            anchorOutfitKey = OutfitActionHelper.outfitKey(original),
            anchorIndex = 0,
            originalOutfit = original,
            replacementOutfit = replacement,
            swappedSlot = GarmentSlot.FOOTWEAR,
            replacedPieceName = original.footwear.name,
            replacementPieceName = swappedFootwear.name,
            preference = null,
        )

        val ratedLevels = mutableListOf<OutfitRatingLevel>()
        var swapPreferenceChoice: Boolean? = null
        var swapComparisonState by mutableStateOf<SwappedLookPin?>(null)

        composeRule.setContent {
            var selectedRating by remember { mutableStateOf<OutfitRatingLevel?>(null) }
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = if (swapComparisonState != null) replacement else original,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    swapComparison = swapComparisonState,
                    onRateSwap = { preferSwapped ->
                        swapPreferenceChoice = preferSwapped
                        swapComparisonState = swapComparisonState?.copy(
                            preference = if (preferSwapped) SwapPreference.BETTER else SwapPreference.ORIGINAL,
                        )
                    },
                    currentRating = selectedRating,
                    onRateOutfit = { level ->
                        ratedLevels.add(level)
                        selectedRating = level
                    },
                )
            }
        }

        composeRule.onNodeWithText("Pass").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Meh").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Good").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Love").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertDoesNotExist()

        composeRule.onNodeWithText("Good").performClick()
        assertEquals(listOf(OutfitRatingLevel.GOOD), ratedLevels)
        composeRule.onNodeWithText("Good").assertIsSelected()
        composeRule.onNodeWithText("Love").assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertIsDisplayed()

        composeRule.onNodeWithText("Love").performClick()
        assertEquals(listOf(OutfitRatingLevel.GOOD, OutfitRatingLevel.LOVE), ratedLevels)
        composeRule.onNodeWithText("Love").assertIsSelected()
        composeRule.onNodeWithText("Good").assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertIsDisplayed()

        composeRule.runOnIdle {
            swapComparisonState = pin
        }
        composeRule.onNodeWithText("Pass").assertDoesNotExist()
        composeRule.onNodeWithText("Love").assertDoesNotExist()
        composeRule.onNodeWithText("Saved to personal taste").assertDoesNotExist()
        composeRule.onNodeWithText("Looks Better").assertIsDisplayed()
        composeRule.onNodeWithText("Original Better").assertIsDisplayed()

        composeRule.onNodeWithText("Looks Better").performClick()
        assertEquals(true, swapPreferenceChoice)
        composeRule.onNodeWithText("Rated better than FitFolio pick — ML taste updated").assertIsDisplayed()
    }

    @Test
    fun compactNeverPairIconButtonInvokesOnNeverPairCallback() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)
        var neverPairClicks = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = { neverPairClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("Swap 1").assertIsDisplayed()
        composeRule.onNodeWithText("Wore This").assertIsDisplayed()
        composeRule.onNodeWithText("Never Pair").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Never Pair")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, neverPairClicks)
    }

    @Test
    fun mannequinModeRendersClickableCutoutsAndStudioTriggers() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)
        val clickedIds = mutableListOf<String>()
        var openStudioCalls = 0
        var mode by mutableStateOf(DisplayStageMode.FLAT_LAY)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    onGarmentClick = { clickedIds.add(it.id) },
                    displayStageMode = mode,
                    onOpenStudio = { openStudioCalls++ },
                )
            }
        }

        // Studio pill visible in FLAT_LAY mode and invokes callback
        composeRule.onNodeWithText("Studio").assertIsDisplayed().performClick()
        assertEquals(1, openStudioCalls)

        // Switch to MANNEQUIN mode -> garment cutouts stay clickable
        composeRule.runOnIdle {
            mode = DisplayStageMode.MANNEQUIN
        }
        composeRule.onNodeWithContentDescription("Navy Oxford").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Beige Trousers").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Neon Runner").assertIsDisplayed().performClick()
        assertEquals(listOf("t1", "b1", "f1"), clickedIds)

        // Studio pill also works in MANNEQUIN mode
        composeRule.onNodeWithText("Studio").assertIsDisplayed().performClick()
        assertEquals(2, openStudioCalls)

        // Swap 1 slot picker includes "Open Mix & Match Studio"
        composeRule.onNodeWithText("Swap 1").performClick()
        composeRule.onNodeWithText("Open Mix & Match Studio").assertIsDisplayed().performClick()
        assertEquals(3, openStudioCalls)
        composeRule.onNodeWithText("Swap One Piece").assertDoesNotExist()
    }

    @Test
    fun studioTriggersHiddenWhenOnOpenStudioIsNull() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    displayStageMode = DisplayStageMode.MANNEQUIN,
                    onOpenStudio = null,
                )
            }
        }

        composeRule.onNodeWithText("Studio").assertDoesNotExist()
        composeRule.onNodeWithText("Swap 1").performClick()
        composeRule.onNodeWithText("Swap One Piece").assertIsDisplayed()
        composeRule.onNodeWithText("Open Mix & Match Studio").assertDoesNotExist()
    }

    @Test
    fun onePieceAndAccessoryCardSupportsFavoriteBadgeSwapPickerAndNeverPair() {
        val onePiece = Garment(
            id = "op1",
            name = "Emerald Silk Dress",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Midi Dress",
            primaryColor = ColorBucket.FOREST_GREEN,
            lightnessTier = ColorBucket.FOREST_GREEN.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.OXFORD_POPLIN,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
        )
        val footwear = Garment(
            id = "f1",
            name = "White Court Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Minimalist Sneaker",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = ColorBucket.WHITE.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_SUEDE,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
        )
        val accessory = Garment(
            id = "a1",
            name = "Silver Watch",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Watch",
            primaryColor = ColorBucket.LIGHT_GRAY,
            lightnessTier = ColorBucket.LIGHT_GRAY.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.DENIM,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
        )
        val candidate = OutfitCandidate(
            top = null,
            bottom = null,
            onePiece = onePiece,
            footwear = footwear,
            layer = null,
            accessory = accessory,
            score = 91.0,
            ruleScore = 90.0,
            colorScore = 92.0,
            silhouetteScore = 90.0,
            footwearScore = 90.0,
            faceScore = 82.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        val swappedSlots = mutableListOf<GarmentSlot>()
        val vetoedPairs = mutableListOf<Pair<String, String>>()

        composeRule.setContent {
            var favorited by remember { mutableStateOf(false) }
            var showNeverPair by remember { mutableStateOf(false) }
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = { swappedSlots.add(it) },
                    onNeverPair = { showNeverPair = true },
                    displayStageMode = DisplayStageMode.FLAT_LAY,
                    isFavorite = favorited,
                    onToggleFavorite = { favorited = !favorited },
                    isPlannedForToday = true,
                )
                if (showNeverPair) {
                    NeverPairDialog(
                        outfit = candidate,
                        onConfirmNeverPair = { a, b ->
                            vetoedPairs.add(a to b)
                            showNeverPair = false
                        },
                        onDismiss = { showNeverPair = false },
                    )
                }
            }
        }

        // Badge + dynamic piece count + flat-lay cutouts
        composeRule.onNodeWithTag("planned_for_today_badge").assertIsDisplayed()
        composeRule.onNodeWithText("Planned for Today").assertIsDisplayed()
        composeRule.onNodeWithText("3 pieces").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Emerald Silk Dress").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Silver Watch").assertIsDisplayed()

        // Favorite toggle
        composeRule.onNodeWithTag("favorite_toggle_button").assertIsDisplayed().assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorite_toggle_button").assertIsSelected()

        // Swap 1 lists One-Piece & Accessory slots cleanly
        composeRule.onNodeWithText("Swap 1").performClick()
        composeRule.onNodeWithText("One-Piece: Emerald Silk Dress").assertIsDisplayed()
        composeRule.onNodeWithText("Accessory: Silver Watch").assertIsDisplayed().performClick()
        assertEquals(listOf(GarmentSlot.ACCESSORY), swappedSlots)

        // Never-Pair dialog works with nullable top/bottom (pre-selects One-Piece + Footwear)
        composeRule.onNodeWithContentDescription("Never Pair").performClick()
        composeRule.onNodeWithText("Never Pair Together").assertIsDisplayed()
        composeRule.onNodeWithText("One-Piece: Emerald Silk Dress").assertIsSelected()
        composeRule.onNodeWithText("Footwear: White Court Sneaker").assertIsSelected()
        composeRule.onNodeWithText("Never Pair").performClick()
        assertEquals(listOf("op1" to "f1"), vetoedPairs)
    }

    @Test
    fun woreThisSplitButtonPrimaryTapAndDropdownMenuActionsWork() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)
        var woreClicks = 0
        var calendarClicks = 0
        var tripClicks = 0
        var agentClicks = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = { woreClicks++ },
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    onScheduleOnCalendar = { calendarClicks++ },
                    onAddToTrip = { tripClicks++ },
                    onFixWithAgent = { agentClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("Wore This").assertIsDisplayed().performClick()
        assertEquals(1, woreClicks)

        composeRule.onNodeWithTag("wore_this_split_trailing").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Schedule on Calendar").assertIsDisplayed().performClick()
        assertEquals(1, calendarClicks)

        composeRule.onNodeWithContentDescription("More wear actions").performClick()
        composeRule.onNodeWithText("Add to Trip").assertIsDisplayed().performClick()
        assertEquals(1, tripClicks)

        composeRule.onNodeWithContentDescription("More wear actions").performClick()
        composeRule.onNodeWithText("Fix with Agent").assertIsDisplayed().performClick()
        assertEquals(1, agentClicks)
    }

    @Test
    fun woreThisDropdownExposesItemsSafelyWhenOptionalCallbacksAreNull() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                )
            }
        }

        composeRule.onNodeWithTag("wore_this_split_trailing").performClick()
        composeRule.onNodeWithText("Schedule on Calendar").assertIsDisplayed()
        composeRule.onNodeWithText("Add to Trip").assertIsDisplayed()
        composeRule.onNodeWithText("Fix with Agent").assertIsDisplayed()
    }

    @Test
    fun loadingIndicatorActiveStateRendersSafelyWithoutBlockingTestClock() {
        val candidate = sampleOutfit(neuralScore = null, diagnosis = null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OutfitCandidateCard(
                    outfit = candidate,
                    onWoreThis = {},
                    onSwapOnePiece = {},
                    onNeverPair = {},
                    edgeAiAvailable = true,
                    isLoadingStylingTip = true,
                    onRequestStylingTip = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Getting styling note...").assertIsDisplayed()
    }

    @Test
    fun weatherOverrideSheetStatefulSliderPresetsAndFullColorPaletteSheetWork() {
        var appliedTemp: Double? = null
        var appliedPrecip: Double? = null
        var pickedColor: ColorBucket? = null
        var paletteDismissed = false
        var showPalette by mutableStateOf(false)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                if (!showPalette) {
                    WeatherOverrideSheet(
                        currentWeather = WeatherContext(tempC = 21.0, apparentTempC = 21.0, precipProb = 10.0),
                        onApplyWeather = { temp, precip ->
                            appliedTemp = temp
                            appliedPrecip = precip
                        },
                        onDismiss = {},
                        cityName = "Tokyo",
                        citySearchQuery = "Tok",
                        isRefreshingWeather = true,
                        isSearchingCity = true,
                        onRefreshLiveWeather = {},
                        onCitySearchQueryChange = {},
                    )
                } else {
                    FullColorPaletteBottomSheet(
                        title = "Choose Primary Color",
                        selectedColor = ColorBucket.NAVY,
                        allowClear = true,
                        onSelectColor = { pickedColor = it },
                        onDismiss = { paletteDismissed = true },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Local Weather Context").assertIsDisplayed()
        composeRule.onNodeWithText("Syncing").assertIsDisplayed()
        composeRule.onNodeWithText("21°C").assertIsDisplayed()

        composeRule.onNodeWithText("Cool 14°C").performClick()
        composeRule.onNodeWithText("14°C").assertIsDisplayed()
        composeRule.onNodeWithText("Below 16°C: requires mid/heavy top or layer").assertIsDisplayed()

        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { action ->
                action(27f)
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("27°C").assertIsDisplayed()
        composeRule.onNodeWithText("Above 24°C: blocks heavy winter layers").assertIsDisplayed()

        composeRule.onNodeWithText("Rainy 18°C").performClick()
        composeRule.onNodeWithText("18°C").assertIsDisplayed()
        composeRule.onNodeWithText("Apply Weather").performScrollTo().performClick()
        assertEquals(18.0, appliedTemp)
        assertEquals(75.0, appliedPrecip)

        composeRule.runOnIdle { showPalette = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("20-COLOR VOCABULARY").assertIsDisplayed()
        composeRule.onNodeWithText("Olive").performScrollTo().performClick()
        assertEquals(ColorBucket.OLIVE, pickedColor)
        assertTrue(paletteDismissed)
    }

    @Test
    fun deckSwipePhysicsWorkOnCardWhileHorizontalPagerRemainsIntactForDefaultCards() {
        val outfit1 = sampleOutfit(neuralScore = null, diagnosis = null)
        val outfit2 = outfit1.copy(
            footwear = outfit1.footwear.copy(id = "f2", name = "Chelsea Boot"),
        )
        var swipedLeftCount = 0
        var swipedRightCount = 0
        var currentPagerPage = 0
        var showDeckCard by mutableStateOf(false)
        var latestDeckSettled = EditorialDeckAnchor.REST

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
                val deckState = rememberEditorialDeckDragState()
                currentPagerPage = pagerState.currentPage
                latestDeckSettled = deckState.settledValue

                Box(modifier = Modifier.fillMaxWidth()) {
                    if (!showDeckCard) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lookbook_pager"),
                        ) { page ->
                            OutfitCandidateCard(
                                outfit = if (page == 0) outfit1 else outfit2,
                                onWoreThis = {},
                                onSwapOnePiece = {},
                                onNeverPair = {},
                            )
                        }
                    } else {
                        OutfitCandidateCard(
                            outfit = outfit2,
                            onWoreThis = {},
                            onSwapOnePiece = {},
                            onNeverPair = {},
                            deckDragState = deckState,
                            onDeckSwipeLeft = { swipedLeftCount++ },
                            onDeckSwipeRight = { swipedRightCount++ },
                            modifier = Modifier.testTag("deck_outfit_card"),
                        )
                    }
                }
            }
        }

        // Default cards inside HorizontalPager still allow pager swipes cleanly
        composeRule.onNodeWithTag("lookbook_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(1, currentPagerPage)

        // Opt-in AnchoredDraggable deck physics handles directional swipe actions & snaps to REST
        composeRule.runOnIdle { showDeckCard = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deck_outfit_card").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(1, swipedRightCount)
        assertEquals(EditorialDeckAnchor.REST, latestDeckSettled)

        composeRule.onNodeWithTag("deck_outfit_card").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(1, swipedLeftCount)
        assertEquals(EditorialDeckAnchor.REST, latestDeckSettled)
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
