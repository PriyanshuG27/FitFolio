package com.fitfolio.navigation

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.ui.components.CutoutImage
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import com.fitfolio.core.ui.theme.atelierGarmentSharedKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FitFolioNavChromeTest {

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
    fun groundedBottomBarGlidesUnderlineEmitsInactiveTabHapticsAndRemovesOrbAura() {
        var currentKey by mutableStateOf<FitFolioNavKey>(MorningFeedKey)
        var addGarmentClicks = 0
        val performedHaptics = mutableListOf<HapticFeedbackType>()
        val recordingHaptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                performedHaptics.add(hapticFeedbackType)
            }
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recordingHaptics) {
                FitFolioTheme(darkTheme = false) {
                    AtelierFloatingBottomDock(
                        currentKey = currentKey,
                        onSelectTab = { currentKey = it },
                        onQuickAddGarment = { addGarmentClicks++ },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("atelier_floating_bottom_dock").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertIsDisplayed()
        composeRule.onNodeWithText("Closet").assertIsDisplayed()
        composeRule.onNodeWithText("Calendar").assertIsDisplayed()
        composeRule.onNodeWithText("Check").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add garment").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_capture_orb_aura").assertDoesNotExist()
        composeRule.onNodeWithTag("dock_active_capsule").assertIsDisplayed()

        composeRule.onNodeWithTag("dock_tab_MORNING_FEED").assertIsSelected()
        composeRule.onNodeWithTag("dock_tab_WARDROBE").assertIsNotSelected()
        composeRule.onNodeWithTag("dock_tab_CALENDAR").assertIsNotSelected()
        composeRule.onNodeWithTag("dock_tab_SCANNER").assertIsNotSelected()

        val dockBounds = composeRule.onNodeWithTag("atelier_floating_bottom_dock").fetchSemanticsNode().boundsInRoot
        assertEquals(0f, dockBounds.left, 0.5f)

        val morningBounds = composeRule.onNodeWithTag("dock_tab_MORNING_FEED").fetchSemanticsNode().boundsInRoot
        val morningCapsule = composeRule.onNodeWithTag("dock_active_capsule").fetchSemanticsNode().boundsInRoot
        assertTrue(abs(morningCapsule.left - morningBounds.left) <= 2f)
        assertTrue(abs(morningCapsule.width - morningBounds.width) <= 2f)
        assertTrue(abs(morningCapsule.height - morningBounds.height) <= 2f)
        assertTrue(abs(morningCapsule.bottom - morningBounds.bottom) <= 2f)

        // Tapping the already-selected tab should not emit TextHandleMove haptic
        composeRule.onNodeWithText("Today").performClick()
        composeRule.waitForIdle()
        assertTrue(performedHaptics.isEmpty())

        // Tapping an inactive tab across the center orb emits TextHandleMove and glides the capsule
        composeRule.onNodeWithText("Calendar").performClick()
        composeRule.waitForIdle()
        assertEquals(CalendarKey, currentKey)
        assertEquals(listOf(HapticFeedbackType.TextHandleMove), performedHaptics)
        composeRule.onNodeWithTag("dock_tab_CALENDAR").assertIsSelected()
        composeRule.onNodeWithTag("dock_tab_MORNING_FEED").assertIsNotSelected()

        val calendarBounds = composeRule.onNodeWithTag("dock_tab_CALENDAR").fetchSemanticsNode().boundsInRoot
        val calendarCapsule = composeRule.onNodeWithTag("dock_active_capsule").fetchSemanticsNode().boundsInRoot
        assertTrue(calendarCapsule.left > morningCapsule.left)
        assertTrue(abs(calendarCapsule.left - calendarBounds.left) <= 2f)
        assertTrue(abs(calendarCapsule.width - calendarBounds.width) <= 2f)
        assertTrue(abs(calendarCapsule.height - calendarBounds.height) <= 2f)
        assertTrue(abs(calendarCapsule.bottom - calendarBounds.bottom) <= 2f)

        // Tapping Closet glides capsule back across the center orb
        composeRule.onNodeWithText("Closet").performClick()
        composeRule.waitForIdle()
        assertEquals(WardrobeKey, currentKey)
        assertEquals(
            listOf(HapticFeedbackType.TextHandleMove, HapticFeedbackType.TextHandleMove),
            performedHaptics,
        )
        val closetBounds = composeRule.onNodeWithTag("dock_tab_WARDROBE").fetchSemanticsNode().boundsInRoot
        val closetCapsule = composeRule.onNodeWithTag("dock_active_capsule").fetchSemanticsNode().boundsInRoot
        assertTrue(closetCapsule.left > morningCapsule.left && closetCapsule.left < calendarCapsule.left)
        assertTrue(abs(closetCapsule.left - closetBounds.left) <= 2f)
        assertTrue(abs(closetCapsule.width - closetBounds.width) <= 2f)
        assertTrue(abs(closetCapsule.height - closetBounds.height) <= 2f)
        assertTrue(abs(closetCapsule.bottom - closetBounds.bottom) <= 2f)

        // Tapping center add orb emits LongPress haptic and triggers quick add
        composeRule.onNodeWithContentDescription("Add garment").performClick()
        composeRule.waitForIdle()
        assertEquals(1, addGarmentClicks)
        assertEquals(HapticFeedbackType.LongPress, performedHaptics.last())
    }

    @Test
    fun navShellProvidesSharedTransitionScopesAndHidesDockOnDetailRoute() {
        val backStack = mutableStateListOf<NavKey>(MorningFeedKey)
        val observedScopes = mutableMapOf<String, Boolean>()

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                FitFolioNavShell(
                    backStack = backStack,
                    entryProvider = entryProvider<NavKey> {
                        entry<MorningFeedKey> {
                            AtelierNavEntryScope {
                                val shared = LocalAtelierSharedTransitionScope.current
                                val animated = LocalAtelierAnimatedVisibilityScope.current
                                observedScopes["feed"] = (shared != null && animated != null)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CutoutImage(
                                        imageCutoutPath = "",
                                        contentDescription = "Feed Hero Cutout",
                                        sharedKey = atelierGarmentSharedKey("g_hero_1", "garment_hero"),
                                        modifier = Modifier.size(64.dp),
                                    )
                                    Button(onClick = { backStack.add(GarmentDetailKey("g_hero_1")) }) {
                                        Text("Open Hero Detail")
                                    }
                                }
                            }
                        }
                        entry<WardrobeKey> {
                            AtelierNavEntryScope {
                                observedScopes["wardrobe"] = (
                                    LocalAtelierSharedTransitionScope.current != null &&
                                        LocalAtelierAnimatedVisibilityScope.current != null
                                    )
                                Text("Wardrobe Route")
                            }
                        }
                        entry<CalendarKey> {
                            AtelierNavEntryScope {
                                Text("Calendar Route")
                            }
                        }
                        entry<StoreScannerKey> {
                            AtelierNavEntryScope {
                                Text("Scanner Route")
                            }
                        }
                        entry<GarmentDetailKey> { key ->
                            AtelierNavEntryScope {
                                val shared = LocalAtelierSharedTransitionScope.current
                                val animated = LocalAtelierAnimatedVisibilityScope.current
                                observedScopes["detail"] = (shared != null && animated != null)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CutoutImage(
                                        imageCutoutPath = "",
                                        contentDescription = "Detail Hero Cutout",
                                        sharedKey = atelierGarmentSharedKey(key.garmentId, "garment_hero"),
                                        modifier = Modifier.size(120.dp),
                                    )
                                    Text("Garment Detail ${key.garmentId}")
                                    Button(onClick = { backStack.removeLastOrNull() }) {
                                        Text("Pop Detail")
                                    }
                                }
                            }
                        }
                        entry<AddGarmentKey> {
                            AtelierNavEntryScope {
                                Text("Add Garment Route")
                            }
                        }
                    },
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(true, observedScopes["feed"])
        composeRule.onNodeWithContentDescription("Feed Hero Cutout").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add garment").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_capture_orb_aura").assertDoesNotExist()

        // Switch to Closet via floating dock
        composeRule.onNodeWithText("Closet").performClick()
        composeRule.waitForIdle()
        assertEquals(WardrobeKey, backStack.lastOrNull())
        assertEquals(true, observedScopes["wardrobe"])
        composeRule.onNodeWithText("Wardrobe Route").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add garment").assertIsDisplayed()

        // Switch back to Today and push GarmentDetailKey
        composeRule.onNodeWithText("Today").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Open Hero Detail").performClick()
        composeRule.waitForIdle()

        assertEquals(GarmentDetailKey("g_hero_1"), backStack.lastOrNull())
        assertEquals(true, observedScopes["detail"])
        composeRule.onNodeWithText("Garment Detail g_hero_1").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Detail Hero Cutout").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Add garment").assertDoesNotExist()

        // Pop back to Today and confirm dock returns cleanly
        composeRule.onNodeWithText("Pop Detail").performClick()
        composeRule.waitForIdle()
        assertEquals(MorningFeedKey, backStack.lastOrNull())
        assertNotNull(observedScopes["feed"])
        composeRule.onNodeWithContentDescription("Add garment").assertIsDisplayed()
    }

    @Test
    fun floatingBottomDockRespectsReducedMotionSettingWithoutBlockingClock() {
        Settings.Global.putFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        var currentKey by mutableStateOf<FitFolioNavKey>(MorningFeedKey)

        composeRule.setContent {
            FitFolioTheme(darkTheme = true) {
                AtelierFloatingBottomDock(
                    currentKey = currentKey,
                    onSelectTab = { currentKey = it },
                    onQuickAddGarment = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dock_capture_orb_aura").assertDoesNotExist()
        composeRule.onNodeWithText("Check").performClick()
        composeRule.waitForIdle()

        assertEquals(StoreScannerKey, currentKey)
        composeRule.onNodeWithTag("dock_tab_SCANNER").assertIsSelected()
        val scannerBounds = composeRule.onNodeWithTag("dock_tab_SCANNER").fetchSemanticsNode().boundsInRoot
        val capsuleBounds = composeRule.onNodeWithTag("dock_active_capsule").fetchSemanticsNode().boundsInRoot
        assertTrue(abs(capsuleBounds.left - scannerBounds.left) <= 2f)
        assertTrue(abs(capsuleBounds.width - scannerBounds.width) <= 2f)
        assertTrue(abs(capsuleBounds.height - scannerBounds.height) <= 2f)
        assertTrue(abs(capsuleBounds.bottom - scannerBounds.bottom) <= 2f)
    }
}
