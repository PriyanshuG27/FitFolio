package com.fitfolio.core.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.MannequinStage
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.theme.AtelierElasticPagerIndicator
import com.fitfolio.core.ui.theme.AtelierHeartBurstButton
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.AtelierSlidingSegmentedPill
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.perspectiveTiltCard
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import org.junit.After
import org.junit.Assert.assertEquals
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
class AtelierMotionComponentsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        runCatching {
            Settings.Global.putFloat(
                appContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }
    }

    @Test
    fun editorialRollingCounterPreservesMergedTextAcrossUpAndDownTransitions() {
        var score by mutableIntStateOf(79)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                EditorialRollingCounter(
                    value = score,
                    suffix = " Match",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("rolling_counter"),
                )
            }
        }

        composeRule.onNodeWithTag("rolling_counter").assertIsDisplayed()
        composeRule.onNodeWithText("79 Match").assertIsDisplayed()

        composeRule.runOnIdle { score = 88 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("88 Match").assertIsDisplayed()
        composeRule.onNodeWithText("79 Match").assertDoesNotExist()

        composeRule.runOnIdle { score = 72 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("72 Match").assertIsDisplayed()
        composeRule.onNodeWithText("88 Match").assertDoesNotExist()
    }

    @Test
    fun atelierSlidingSegmentedPillUpdatesSelectionAndSupportsLightAndDarkPills() {
        var stageIndex by mutableIntStateOf(0)
        var periodIndex by mutableIntStateOf(1)
        val stageSelections = mutableListOf<Int>()
        val periodSelections = mutableListOf<Int>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                Column {
                    AtelierSlidingSegmentedPill(
                        options = listOf("Flat-Lay", "Mannequin"),
                        selectedIndex = stageIndex,
                        onSelectIndex = { idx ->
                            stageIndex = idx
                            stageSelections.add(idx)
                        },
                        optionTestTag = { "stage_tab_$it" },
                        darkPill = true,
                    )
                    AtelierSlidingSegmentedPill(
                        options = listOf("Week", "Month", "Quarter"),
                        selectedIndex = periodIndex,
                        onSelectIndex = { idx ->
                            periodIndex = idx
                            periodSelections.add(idx)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        optionTestTag = { "period_tab_$it" },
                        darkPill = false,
                    )
                }
            }
        }

        composeRule.onNodeWithTag("stage_tab_0").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("stage_tab_1").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("Mannequin").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1), stageSelections)
        composeRule.onNodeWithTag("stage_tab_1").assertIsSelected()
        composeRule.onNodeWithTag("stage_tab_0").assertIsNotSelected()

        composeRule.onNodeWithTag("period_tab_1").assertIsSelected()
        composeRule.onNodeWithText("Quarter").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2), periodSelections)
        composeRule.onNodeWithTag("period_tab_2").assertIsSelected()
        composeRule.onNodeWithTag("period_tab_1").assertIsNotSelected()
    }

    @Test
    fun atelierHeartBurstButtonTogglesFavoriteSemanticsAndCompletesAnimation() {
        var favorite by mutableStateOf(false)
        var toggles = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AtelierHeartBurstButton(
                    isFavorite = favorite,
                    onToggle = {
                        favorite = !favorite
                        toggles++
                    },
                    modifier = Modifier.testTag("burst_heart_btn"),
                )
            }
        }

        composeRule.onNodeWithTag("burst_heart_btn").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithContentDescription("Save to favorites").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(1, toggles)
        assertTrue(favorite)
        composeRule.onNodeWithTag("burst_heart_btn").assertIsSelected()
        composeRule.onNodeWithContentDescription("Remove from favorites").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(2, toggles)
        assertFalse(favorite)
        composeRule.onNodeWithTag("burst_heart_btn").assertIsNotSelected()
        composeRule.onNodeWithContentDescription("Save to favorites").assertIsDisplayed()
    }

    @Test
    fun atelierElasticPagerIndicatorTracksPageAndDragOffsetCleanly() {
        var page by mutableIntStateOf(0)
        var offsetFraction by mutableStateOf(0f)
        var pageCount by mutableIntStateOf(5)

        composeRule.setContent {
            FitFolioTheme(darkTheme = true) {
                AtelierElasticPagerIndicator(
                    pageCount = pageCount,
                    currentPage = page,
                    currentPageOffsetFraction = offsetFraction,
                    maxDots = 8,
                    modifier = Modifier.testTag("elastic_pager"),
                )
            }
        }

        composeRule.onNodeWithTag("elastic_pager").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Page 1 of 5").assertIsDisplayed()

        composeRule.runOnIdle { offsetFraction = 0.45f }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("elastic_pager").assertIsDisplayed()

        composeRule.runOnIdle {
            page = 2
            offsetFraction = -0.35f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Page 3 of 5").assertIsDisplayed()

        composeRule.runOnIdle {
            pageCount = 12
            page = 10
            offsetFraction = 0.25f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Page 11 of 12").assertIsDisplayed()

        composeRule.runOnIdle { pageCount = 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("elastic_pager").assertDoesNotExist()
    }

    @Test
    fun scanVeilShimmerAndEditorialChromeRenderWithoutBlockingTestClock() {
        var emptyCtaClicks = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AtelierTopHeader(
                        eyebrow = "Atelier Edit",
                        title = "Morning Lookbook",
                        subtitle = "Tailored for today's climate",
                    )
                    AtelierScanVeil(
                        modifier = Modifier
                            .size(width = 220.dp, height = 160.dp)
                            .testTag("scan_veil"),
                    )
                    AtelierShimmerSurface(
                        modifier = Modifier
                            .size(width = 220.dp, height = 44.dp)
                            .testTag("shimmer_surface"),
                    )
                    AtelierEmptyState(
                        eyebrow = "Closet Ready",
                        title = "Add First Piece",
                        body = "Photograph a garment to unlock pairings.",
                        primaryLabel = "Capture Piece",
                        onPrimaryClick = { emptyCtaClicks++ },
                        iconRes = R.drawable.ic_fitfolio_garment,
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Morning Lookbook").assertIsDisplayed()
        composeRule.onNodeWithTag("scan_veil").assertIsDisplayed()
        composeRule.onNodeWithTag("shimmer_surface").assertIsDisplayed()
        composeRule.onNodeWithText("Add First Piece").assertIsDisplayed()
        composeRule.onNodeWithText("Capture Piece").assertIsDisplayed().performClick()
        assertEquals(1, emptyCtaClicks)
    }

    @Test
    fun rememberPrefersReducedMotionReadsAnimatorDurationScaleSafely() {
        var phase by mutableIntStateOf(0)
        var latestReduced = false

        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        composeRule.setContent {
            key(phase) {
                latestReduced = rememberPrefersReducedMotion()
            }
        }
        composeRule.waitForIdle()
        assertTrue(latestReduced)

        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        composeRule.runOnIdle { phase = 1 }
        composeRule.waitForIdle()
        assertFalse(latestReduced)
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun sharedGarmentModifierAndPerspectiveTiltCardPreserveClicksAndRenderInSharedScope() {
        var childClicks = 0
        var swappedLayer by mutableStateOf(false)
        val outfitA = sampleOutfit(withLayer = false)
        val outfitB = sampleOutfit(withLayer = true)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                SharedTransitionLayout {
                    AnimatedVisibility(visible = true) {
                        CompositionLocalProvider(
                            LocalAtelierSharedTransitionScope provides this@SharedTransitionLayout,
                            LocalAtelierAnimatedVisibilityScope provides this@AnimatedVisibility,
                        ) {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 240.dp, height = 80.dp)
                                        .perspectiveTiltCard(maxTiltDeg = 2.5f),
                                ) {
                                    Button(onClick = { childClicks++ }) {
                                        Text("Inspect Piece")
                                    }
                                }
                                CutoutImage(
                                    imageCutoutPath = "",
                                    contentDescription = "Hero Cutout",
                                    sharedKey = atelierGarmentSharedKey("g_hero"),
                                    modifier = Modifier.size(64.dp),
                                )
                                MannequinStage(
                                    outfit = if (swappedLayer) outfitB else outfitA,
                                    modifier = Modifier.width(200.dp),
                                    enableSharedGarments = true,
                                )
                                OutfitCandidateCard(
                                    outfit = if (swappedLayer) outfitB else outfitA,
                                    onWoreThis = {},
                                    onSwapOnePiece = {},
                                    onNeverPair = {},
                                    enableSharedGarments = true,
                                    sharedKeyPrefix = "feed",
                                )
                            }
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Inspect Piece").assertIsDisplayed().performClick()
        assertEquals(1, childClicks)

        composeRule.onNodeWithContentDescription("Hero Cutout").assertIsDisplayed()
        composeRule.onNodeWithText("86 Match").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Color 88").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { swappedLayer = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("86 Match").performScrollTo().assertIsDisplayed()
    }

    private fun sampleOutfit(withLayer: Boolean): OutfitCandidate {
        val top = Garment(
            id = "t1",
            name = "Ivory Knit Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Crewneck Tee",
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            lightnessTier = ColorBucket.OFF_WHITE_CREAM.defaultLightness,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        )
        val bottom = Garment(
            id = "b1",
            name = "Tailored Wool Trousers",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Trousers",
            primaryColor = ColorBucket.CHARCOAL,
            lightnessTier = ColorBucket.CHARCOAL.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.WOOL,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        )
        val footwear = Garment(
            id = "f1",
            name = "Espresso Loafers",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Loafers",
            primaryColor = ColorBucket.BROWN_TAN,
            lightnessTier = ColorBucket.BROWN_TAN.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_DRESS,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
        )
        val layer = if (withLayer) {
            Garment(
                id = "l1",
                name = "Camel Trench Coat",
                slot = GarmentSlot.LAYER,
                subCategory = "Trench Coat",
                primaryColor = ColorBucket.BEIGE_KHAKI,
                lightnessTier = ColorBucket.BEIGE_KHAKI.defaultLightness,
                formality = 4,
                fit = GarmentFit.REGULAR,
                pattern = GarmentPattern.SOLID,
                fabric = FabricClass.CHINO_TWILL,
                warmth = WarmthTier.MID,
                occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR),
            )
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
}
