package com.fitfolio.core.ui

import android.os.Build
import android.os.VibrationEffect
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.ui.components.computeCutoutOpaqueBoundsFromAlpha
import com.fitfolio.core.ui.theme.AtelierAnimatedCheckmark
import com.fitfolio.core.ui.theme.AtelierExpressiveRatingBar
import com.fitfolio.core.ui.theme.AtelierHapticSymphony
import com.fitfolio.core.ui.theme.AtelierHaptics
import com.fitfolio.core.ui.theme.AtelierMicroBurst
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.editorialShimmerSweep
import com.fitfolio.core.ui.theme.supportsAtelierGlass
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AtelierPhase1UpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun resetReducedMotion() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun supportsAtelierGlass_requiresAndroid13OrNewer() {
        assertFalse(supportsAtelierGlass(Build.VERSION_CODES.R))
        assertFalse(supportsAtelierGlass(Build.VERSION_CODES.S))
        assertTrue(supportsAtelierGlass(Build.VERSION_CODES.TIRAMISU))
        assertTrue(supportsAtelierGlass(Build.VERSION_CODES.VANILLA_ICE_CREAM))
    }

    @Test
    fun atelierHaptics_primitives_matchChoreographedSymphonies() {
        assertArrayEquals(
            intArrayOf(
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                VibrationEffect.Composition.PRIMITIVE_THUD,
            ),
            AtelierHaptics.requiredPrimitivesFor(AtelierHapticSymphony.OUTFIT_LOGGED),
        )
        assertArrayEquals(
            intArrayOf(
                VibrationEffect.Composition.PRIMITIVE_SPIN,
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            ),
            AtelierHaptics.requiredPrimitivesFor(AtelierHapticSymphony.WARDROBE_SHUFFLE),
        )
        assertArrayEquals(
            intArrayOf(
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            ),
            AtelierHaptics.requiredPrimitivesFor(AtelierHapticSymphony.SCAN_LOCK),
        )
        assertArrayEquals(
            intArrayOf(
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
            ),
            AtelierHaptics.requiredPrimitivesFor(AtelierHapticSymphony.FAVORITE_BLOOM),
        )
        assertArrayEquals(
            intArrayOf(
                VibrationEffect.Composition.PRIMITIVE_SPIN,
                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                VibrationEffect.Composition.PRIMITIVE_THUD,
            ),
            AtelierHaptics.requiredPrimitivesFor(AtelierHapticSymphony.CAPSULE_READY),
        )
    }

    @Test
    fun atelierHaptics_playSymphony_fallsBackToViewSafelyAndRespectsDisabledSetting() {
        val context = RuntimeEnvironment.getApplication()
        val view = View(context)
        @Suppress("DEPRECATION")
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
        assertTrue(AtelierHaptics.playOutfitLoggedSymphony(context, view))
        assertTrue(AtelierHaptics.playFavoriteBloomSymphony(context, view))
        assertTrue(AtelierHaptics.playCapsuleReadySymphony(context, view))
        assertFalse(AtelierHaptics.playWardrobeShuffleSymphony(context, null))

        @Suppress("DEPRECATION")
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0)
        assertFalse(AtelierHaptics.playScanLockSymphony(context, view))
    }

    @Test
    fun computeCutoutOpaqueBoundsFromAlpha_trimsTransparentMarginsAndCornerSpecks() {
        val width = 100
        val height = 100
        val alphas = IntArray(width * height) { 0 }
        // Solid garment core centered from x=25..74, y=20..79 (50x60 = 50% width, 60% height)
        for (y in 20 until 80) {
            for (x in 25 until 75) {
                alphas[y * width + x] = 255
            }
        }
        // Single faint corner speck (<1.5% alpha mass) that should be trimmed out cleanly
        alphas[0] = 220

        val bounds = computeCutoutOpaqueBoundsFromAlpha(alphas, width, height)
        assertTrue("Expected scale boost for padded cutout, got ${bounds.trimScale}", bounds.trimScale >= 1.3f)
        assertEquals(0f, bounds.offsetXFraction, 0.04f)
        assertEquals(0f, bounds.offsetYFraction, 0.04f)
        assertTrue(bounds.left >= 0.20f && bounds.right <= 0.80f)
    }

    @Test
    fun atelierExpressiveRatingBar_updatesSelectionAndShowsSavedTasteCaption() {
        var selected by mutableStateOf<OutfitRatingLevel?>(null)
        composeRule.setContent {
            FitFolioTheme {
                AtelierExpressiveRatingBar(
                    selectedRating = selected,
                    onRate = { selected = it },
                )
            }
        }

        composeRule.onNodeWithText("Pass").assertIsNotSelected()
        composeRule.onNodeWithText("Love").assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertDoesNotExist()

        composeRule.onNodeWithText("Love").performClick()
        composeRule.waitForIdle()

        assertEquals(OutfitRatingLevel.LOVE, selected)
        composeRule.onNodeWithText("Love").assertIsSelected()
        composeRule.onNodeWithText("Good").assertIsNotSelected()
        composeRule.onNodeWithText("Saved to personal taste").assertExists()
    }

    @Test
    fun microBurstCheckmarkAndShimmerSweepSettleWithoutBlockingTestClock() {
        var checked by mutableStateOf(false)
        var burstKey by mutableIntStateOf(0)

        composeRule.setContent {
            FitFolioTheme {
                Box(modifier = Modifier.size(64.dp).editorialShimmerSweep()) {
                    Text("Untried Match")
                    AtelierAnimatedCheckmark(
                        checked = checked,
                        color = Color.Black,
                        modifier = Modifier.size(20.dp),
                    )
                    AtelierMicroBurst(
                        triggerKey = burstKey,
                        modifier = Modifier.size(64.dp),
                    )
                }
            }
        }

        composeRule.waitForIdle()
        checked = true
        burstKey = 1
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Untried Match").assertIsDisplayed()
    }
}
