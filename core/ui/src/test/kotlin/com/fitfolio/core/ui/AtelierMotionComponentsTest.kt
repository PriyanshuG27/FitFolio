package com.fitfolio.core.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import androidx.compose.foundation.shape.RoundedCornerShape
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.components.AtelierEmptyState
import com.fitfolio.core.ui.components.AtelierTopHeader
import com.fitfolio.core.ui.components.CameraPermissionDeniedCard
import com.fitfolio.core.ui.components.ColorSwatchChip
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.components.EditorialLedgerRow
import com.fitfolio.core.ui.components.EditorialSection
import com.fitfolio.core.ui.components.MannequinStage
import com.fitfolio.core.ui.components.OccasionLaneSelector
import com.fitfolio.core.ui.components.OutfitCandidateCard
import com.fitfolio.core.ui.components.StockCountStepper
import com.fitfolio.core.ui.components.WeatherPill
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierHeartBurstButton
import com.fitfolio.core.ui.theme.AtelierPulseIndicator
import com.fitfolio.core.ui.theme.AtelierScanVeil
import com.fitfolio.core.ui.theme.AtelierShimmerSurface
import com.fitfolio.core.ui.theme.EditorialDeckAnchor
import com.fitfolio.core.ui.theme.EditorialPageCounter
import com.fitfolio.core.ui.theme.EditorialRollingCounter
import com.fitfolio.core.ui.theme.EditorialUnderlinedTabs
import com.fitfolio.core.ui.theme.FitFolioEditorialText
import com.fitfolio.core.ui.theme.FitFolioShapes
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.FitFolioTypography
import com.fitfolio.core.ui.theme.GYRO_EMA_ALPHA
import com.fitfolio.core.ui.theme.GYRO_MAX_TILT_DEGREES
import com.fitfolio.core.ui.theme.HEADLINE_MAX_FONT_WEIGHT
import com.fitfolio.core.ui.theme.HEADLINE_MIN_FONT_WEIGHT
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import com.fitfolio.core.ui.theme.LookArchetypeNamer
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import com.fitfolio.core.ui.theme.buildEditorialScrollEdgeBlurStops
import com.fitfolio.core.ui.theme.clampAndNormalizeGyroTilt
import com.fitfolio.core.ui.theme.editorialCardDeckSwipe
import com.fitfolio.core.ui.theme.editorialScrollEdgeBlur
import com.fitfolio.core.ui.theme.gyroParallaxToTiltDegrees
import com.fitfolio.core.ui.theme.interpolateHeadlineFontWeight
import com.fitfolio.core.ui.theme.rememberEditorialDeckDragState
import com.fitfolio.core.ui.theme.rememberGyroParallaxOffset
import com.fitfolio.core.ui.theme.rememberGyroTiltDegrees
import com.fitfolio.core.ui.theme.rememberPrefersReducedMotion
import com.fitfolio.core.ui.theme.rememberScrollInterpolatedHeadlineWeight
import com.fitfolio.core.ui.theme.withScrollInterpolatedWeight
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
    fun editorialUnderlinedTabsUpdateSelectionAcrossFixedAndScrollableModes() {
        var stageIndex by mutableIntStateOf(0)
        var periodIndex by mutableIntStateOf(1)
        val stageSelections = mutableListOf<Int>()
        val periodSelections = mutableListOf<Int>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                Column {
                    EditorialUnderlinedTabs(
                        options = listOf("Flat-Lay", "Mannequin"),
                        selectedIndex = stageIndex,
                        onSelectIndex = { idx ->
                            stageIndex = idx
                            stageSelections.add(idx)
                        },
                        optionTestTag = { "stage_tab_$it" },
                    )
                    EditorialUnderlinedTabs(
                        options = listOf("Week", "Month", "Quarter"),
                        selectedIndex = periodIndex,
                        onSelectIndex = { idx ->
                            periodIndex = idx
                            periodSelections.add(idx)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        optionTestTag = { "period_tab_$it" },
                        scrollable = true,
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
    fun editorialPageCounterTracksPageAndHidesWhenSinglePage() {
        var page by mutableIntStateOf(0)
        var offsetFraction by mutableStateOf(0f)
        var pageCount by mutableIntStateOf(5)

        composeRule.setContent {
            FitFolioTheme(darkTheme = true) {
                EditorialPageCounter(
                    pageCount = pageCount,
                    currentPage = page,
                    currentPageOffsetFraction = offsetFraction,
                    modifier = Modifier.testTag("editorial_page_counter"),
                )
            }
        }

        composeRule.onNodeWithTag("editorial_page_counter").assertIsDisplayed()
        composeRule.onNodeWithText("01 / 05").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Page 1 of 5").assertIsDisplayed()

        composeRule.runOnIdle { offsetFraction = 0.45f }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editorial_page_counter").assertIsDisplayed()

        composeRule.runOnIdle {
            page = 2
            offsetFraction = -0.35f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("03 / 05").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Page 3 of 5").assertIsDisplayed()

        composeRule.runOnIdle {
            pageCount = 12
            page = 10
            offsetFraction = 0.25f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("11 / 12").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Page 11 of 12").assertIsDisplayed()

        composeRule.runOnIdle { pageCount = 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editorial_page_counter").assertDoesNotExist()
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
    fun sharedGarmentModifierAndEditorialSectionRenderCleanlyInSharedScope() {
        var childClicks = 0
        var swappedLayer by mutableStateOf(false)
        val outfitA = sampleOutfit(withLayer = false)
        val outfitB = sampleOutfit(withLayer = true)
        val archetypeA = LookArchetypeNamer.describe(outfitA, OccasionLane.REGULAR)
        assertFalse(archetypeA.title.contains("Luxury", ignoreCase = true))
        assertFalse(archetypeA.subtitle.contains("refined drape", ignoreCase = true))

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
                                EditorialSection {
                                    EditorialLedgerRow(label = "Material", value = "100% Cotton")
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

        composeRule.onNodeWithText("MATERIAL").assertIsDisplayed()
        composeRule.onNodeWithText("100% Cotton").assertIsDisplayed()
        composeRule.onNodeWithText("Inspect Piece").assertIsDisplayed().performClick()
        assertEquals(1, childClicks)

        composeRule.onNodeWithContentDescription("Hero Cutout").assertIsDisplayed()
        composeRule.onNodeWithText("86 Match").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Color 88").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { swappedLayer = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("86 Match").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorialTokensAndComponentPrimitivesRenderAndRespondToInteractions() {
        assertEquals(RoundedCornerShape(8.dp), FitFolioShapes.extraSmall)
        assertEquals(RoundedCornerShape(12.dp), FitFolioShapes.small)
        assertEquals(RoundedCornerShape(18.dp), FitFolioShapes.medium)
        assertEquals(RoundedCornerShape(24.dp), FitFolioShapes.large)
        assertEquals(RoundedCornerShape(28.dp), FitFolioShapes.extraLarge)
        assertEquals("tnum", FitFolioEditorialText.tabularSpec.fontFeatureSettings)
        assertEquals("tnum", FitFolioTypography.labelLarge.fontFeatureSettings)
        assertEquals(23, FitFolioTypography.bodyLarge.lineHeight.value.toInt())

        var selectedLane by mutableStateOf(OccasionLane.COLLEGE)
        var stockCount by mutableIntStateOf(2)
        var selectedColor by mutableStateOf(ColorBucket.NAVY)
        var weatherClicks = 0
        var pickerClicks = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    WeatherPill(
                        weather = WeatherContext(tempC = 21.0, apparentTempC = 21.0, precipProb = 10.0),
                        onClick = { weatherClicks++ },
                    )
                    OccasionLaneSelector(
                        selectedLane = selectedLane,
                        onSelectLane = { selectedLane = it },
                    )
                    ColorSwatchChip(
                        colorBucket = ColorBucket.OLIVE,
                        selected = selectedColor == ColorBucket.OLIVE,
                        onClick = { selectedColor = ColorBucket.OLIVE },
                    )
                    StockCountStepper(
                        stockCount = stockCount,
                        onStockCountChange = { stockCount = it },
                    )
                    CameraPermissionDeniedCard(
                        isPermanentlyDenied = true,
                        onRequestPermissionAgain = {},
                        onPickFromGallery = { pickerClicks++ },
                        onOpenAppSettings = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("21°C · Dry").assertIsDisplayed().performClick()
        assertEquals(1, weatherClicks)

        composeRule.onNodeWithText(OccasionLane.DATE.displayName).performClick()
        assertEquals(OccasionLane.DATE, selectedLane)

        composeRule.onNodeWithText("Olive").performClick()
        assertEquals(ColorBucket.OLIVE, selectedColor)

        composeRule.onNodeWithContentDescription("Increase stock count").performClick()
        assertEquals(3, stockCount)

        composeRule.onNodeWithText("Import via Photo Picker").performScrollTo().performClick()
        assertEquals(1, pickerClicks)
    }

    @Test
    fun atelierHapticsResolvesVersionConstantsAndDispatchesToView() {
        assertEquals(HapticFeedbackConstants.LONG_PRESS, AtelierHaptics.resolveConfirmConstant(29))
        assertEquals(HapticFeedbackConstants.CONFIRM, AtelierHaptics.resolveConfirmConstant(30))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, AtelierHaptics.resolveRejectConstant(29))
        assertEquals(HapticFeedbackConstants.REJECT, AtelierHaptics.resolveRejectConstant(30))
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, AtelierHaptics.resolveSegmentTickConstant(33))
        assertEquals(HapticFeedbackConstants.SEGMENT_TICK, AtelierHaptics.resolveSegmentTickConstant(34))

        val recorded = mutableListOf<Int>()
        val spyView = object : View(appContext) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                recorded.add(feedbackConstant)
                return true
            }
        }
        AtelierHaptics.confirm(spyView)
        AtelierHaptics.reject(spyView)
        AtelierHaptics.segmentTick(spyView)

        assertEquals(
            listOf(
                AtelierHaptics.resolveConfirmConstant(Build.VERSION.SDK_INT),
                AtelierHaptics.resolveRejectConstant(Build.VERSION.SDK_INT),
                AtelierHaptics.resolveSegmentTickConstant(Build.VERSION.SDK_INT),
            ),
            recorded,
        )
    }

    @Test
    fun gyroParallaxClampsFourDegreeExcursionEmaAlphaAndRespectsLifecycleAndReducedMotion() {
        assertEquals(4f, GYRO_MAX_TILT_DEGREES, 0.001f)
        assertEquals(0.12f, GYRO_EMA_ALPHA, 0.001f)

        val overTiltRad = Math.toRadians(12.0).toFloat()
        val firstStep = clampAndNormalizeGyroTilt(
            deltaRollRad = overTiltRad,
            deltaPitchRad = -overTiltRad,
            previousNormalized = Offset.Zero,
        )
        assertEquals(0.12f, firstStep.x, 0.002f)
        assertEquals(-0.12f, firstStep.y, 0.002f)

        val clampedDeg = gyroParallaxToTiltDegrees(Offset(1.5f, -0.5f))
        assertEquals(4f, clampedDeg.x, 0.001f)
        assertEquals(-2f, clampedDeg.y, 0.001f)

        val lifecycleRegistryOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this).apply {
                currentState = Lifecycle.State.CREATED
            }
            override val lifecycle: Lifecycle
                get() = registry
        }
        var latestOffset = Offset(99f, 99f)
        var latestDegrees = Offset(99f, 99f)

        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleRegistryOwner) {
                val offset by rememberGyroParallaxOffset(enabled = true)
                val degrees by rememberGyroTiltDegrees(enabled = true)
                latestOffset = offset
                latestDegrees = degrees
            }
        }
        composeRule.waitForIdle()
        assertEquals(Offset.Zero, latestOffset)
        assertEquals(Offset.Zero, latestDegrees)

        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        composeRule.runOnIdle {
            lifecycleRegistryOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        composeRule.waitForIdle()
        assertEquals(Offset.Zero, latestOffset)
        composeRule.runOnIdle {
            lifecycleRegistryOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeRule.waitForIdle()
        assertEquals(Offset.Zero, latestOffset)
    }

    @Test
    fun editorialScrollEdgeBlurAndVariableFontWeightRespectScrollAndReducedMotion() {
        val stops = buildEditorialScrollEdgeBlurStops(
            scrollProgress = 1f,
            topBlurRadius = 10.dp,
            bottomBlurRadius = 6.dp,
            edgeFraction = 0.08f,
        )
        assertEquals(4, stops.size)
        assertEquals(0f, stops[0].fraction, 0.001f)
        assertEquals(10.dp, stops[0].radius)
        assertEquals(0.08f, stops[1].fraction, 0.001f)
        assertEquals(0.dp, stops[1].radius)
        assertEquals(0.92f, stops[2].fraction, 0.001f)
        assertEquals(0.dp, stops[2].radius)
        assertEquals(1f, stops[3].fraction, 0.001f)
        assertEquals(6.dp, stops[3].radius)

        assertEquals(FontWeight(HEADLINE_MIN_FONT_WEIGHT), interpolateHeadlineFontWeight(0f))
        assertEquals(FontWeight(500), interpolateHeadlineFontWeight(0.5f))
        assertEquals(FontWeight(HEADLINE_MAX_FONT_WEIGHT), interpolateHeadlineFontWeight(1f))
        assertEquals(
            FontWeight(HEADLINE_MIN_FONT_WEIGHT),
            interpolateHeadlineFontWeight(1f, prefersReducedMotion = true),
        )

        var scrollFraction by mutableFloatStateOf(0f)
        var observedWeight = FontWeight(350)
        var observedStyleWeight = FontWeight(350)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                observedWeight = rememberScrollInterpolatedHeadlineWeight(scrollFraction)
                val styled = MaterialTheme.typography.headlineLarge.withScrollInterpolatedWeight(scrollFraction)
                observedStyleWeight = styled.fontWeight ?: FontWeight.Normal

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .editorialScrollEdgeBlur(
                            enabled = true,
                            scrollProgress = scrollFraction,
                            topBlurRadius = 8.dp,
                            bottomBlurRadius = 4.dp,
                        ),
                ) {
                    AtelierTopHeader(
                        title = "Variable Headline",
                        headlineScrollFraction = scrollFraction,
                    )
                    AtelierPulseIndicator(
                        modifier = Modifier.testTag("expressive_pulse_indicator"),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertEquals(FontWeight(350), observedWeight)
        assertEquals(FontWeight(350), observedStyleWeight)
        composeRule.onNodeWithText("Variable Headline").assertIsDisplayed()
        composeRule.onNodeWithTag("expressive_pulse_indicator").assertIsDisplayed()

        composeRule.runOnIdle { scrollFraction = 1f }
        composeRule.waitForIdle()
        assertEquals(FontWeight(650), observedWeight)
        assertEquals(FontWeight(650), observedStyleWeight)

        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        composeRule.runOnIdle { scrollFraction = 0.85f }
        composeRule.waitForIdle()
        assertEquals(FontWeight(350), observedWeight)
    }

    @Test
    fun anchoredDraggableDeckHelperTriggersSwipeCallbacksAndResetsToRest() {
        var dismissCount = 0
        var confirmCount = 0
        var latestSettled = EditorialDeckAnchor.REST

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                val deckState = rememberEditorialDeckDragState()
                latestSettled = deckState.settledValue
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .testTag("deck_swipe_box")
                        .editorialCardDeckSwipe(
                            state = deckState,
                            onSwipeDismissLeft = { dismissCount++ },
                            onSwipeConfirmRight = { confirmCount++ },
                        ),
                ) {
                    Text("Deck Card")
                }
            }
        }

        composeRule.onNodeWithTag("deck_swipe_box").assertIsDisplayed().performTouchInput {
            swipeRight()
        }
        composeRule.waitForIdle()
        assertEquals(1, confirmCount)
        assertEquals(EditorialDeckAnchor.REST, latestSettled)

        composeRule.onNodeWithTag("deck_swipe_box").performTouchInput {
            swipeLeft()
        }
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertEquals(EditorialDeckAnchor.REST, latestSettled)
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
