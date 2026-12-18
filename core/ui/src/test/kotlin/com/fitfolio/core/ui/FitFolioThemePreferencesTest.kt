package com.fitfolio.core.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.ui.theme.DisplayStageMode
import com.fitfolio.core.ui.theme.FitFolioThemeMode
import com.fitfolio.core.ui.theme.FitFolioThemePreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioThemePreferencesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitfolio_ui_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        FitFolioThemePreferences.init(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("fitfolio_ui_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        FitFolioThemePreferences.init(context)
    }

    @Test
    fun displayStageModeFromKeyFallsBackToFlatLay() {
        assertEquals(DisplayStageMode.FLAT_LAY, DisplayStageMode.fromKey(null))
        assertEquals(DisplayStageMode.FLAT_LAY, DisplayStageMode.fromKey(""))
        assertEquals(DisplayStageMode.FLAT_LAY, DisplayStageMode.fromKey("unknown"))
        assertEquals(DisplayStageMode.FLAT_LAY, DisplayStageMode.fromKey("flat_lay"))
        assertEquals(DisplayStageMode.MANNEQUIN, DisplayStageMode.fromKey("mannequin"))
    }

    @Test
    fun displayStageModePersistsRoundTripAlongsideThemeMode() {
        assertEquals(DisplayStageMode.FLAT_LAY, FitFolioThemePreferences.displayStageMode.value)
        assertEquals(FitFolioThemeMode.EDITORIAL_LIGHT, FitFolioThemePreferences.themeMode.value)

        FitFolioThemePreferences.setThemeMode(context, FitFolioThemeMode.WARM_ESPRESSO)
        FitFolioThemePreferences.setDisplayStageMode(context, DisplayStageMode.MANNEQUIN)
        assertEquals(DisplayStageMode.MANNEQUIN, FitFolioThemePreferences.displayStageMode.value)
        assertEquals(FitFolioThemeMode.WARM_ESPRESSO, FitFolioThemePreferences.themeMode.value)

        // Verify raw SharedPreferences entry is written under display_stage_mode
        val prefs = context.getSharedPreferences("fitfolio_ui_prefs", Context.MODE_PRIVATE)
        assertEquals("mannequin", prefs.getString("display_stage_mode", null))
        assertEquals("warm_espresso", prefs.getString("theme_mode", null))

        // Re-initialize from disk after verifying round-trip
        FitFolioThemePreferences.init(context)
        assertEquals(DisplayStageMode.MANNEQUIN, FitFolioThemePreferences.displayStageMode.value)
        assertEquals(FitFolioThemeMode.WARM_ESPRESSO, FitFolioThemePreferences.themeMode.value)

        // Toggle back to FLAT_LAY and verify themeMode stays intact
        FitFolioThemePreferences.setDisplayStageMode(context, DisplayStageMode.FLAT_LAY)
        FitFolioThemePreferences.init(context)
        assertEquals(DisplayStageMode.FLAT_LAY, FitFolioThemePreferences.displayStageMode.value)
        assertEquals(FitFolioThemeMode.WARM_ESPRESSO, FitFolioThemePreferences.themeMode.value)
    }

    @Test
    fun mannequinEnabledDefaultsFalsePersistsAndResetsDisplayModeWhenDisabled() {
        assertEquals(false, FitFolioThemePreferences.mannequinEnabled.value)

        FitFolioThemePreferences.setMannequinEnabled(context, true)
        FitFolioThemePreferences.setDisplayStageMode(context, DisplayStageMode.MANNEQUIN)
        FitFolioThemePreferences.init(context)
        assertEquals(true, FitFolioThemePreferences.mannequinEnabled.value)
        assertEquals(DisplayStageMode.MANNEQUIN, FitFolioThemePreferences.displayStageMode.value)

        FitFolioThemePreferences.setMannequinEnabled(context, false)
        assertEquals(false, FitFolioThemePreferences.mannequinEnabled.value)
        assertEquals(DisplayStageMode.FLAT_LAY, FitFolioThemePreferences.displayStageMode.value)

        FitFolioThemePreferences.init(context)
        assertEquals(false, FitFolioThemePreferences.mannequinEnabled.value)
        assertEquals(DisplayStageMode.FLAT_LAY, FitFolioThemePreferences.displayStageMode.value)
    }
}
