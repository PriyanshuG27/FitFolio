package com.fitfolio.feature.onboarding

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FitFolioOnboardingPreferencesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun defaultsToFalseAndStoresZeroPii() {
        val prefs = FitFolioOnboardingPreferences(context)
        assertFalse(prefs.hasCompletedOnboarding)
        assertFalse(prefs.hasCompletedOnboardingFlow.value)

        val raw = context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue(raw.all.isEmpty())
    }

    @Test
    fun markCompletedPersistsAcrossInstancesAndResetClearsToFalse() {
        val prefs = FitFolioOnboardingPreferences(context)
        assertFalse(prefs.hasCompletedOnboarding)

        prefs.markOnboardingCompleted()
        assertTrue(prefs.hasCompletedOnboarding)
        assertTrue(prefs.hasCompletedOnboardingFlow.value)

        // Persists across a fresh instance backed by the same app-private SharedPreferences
        val reloaded = FitFolioOnboardingPreferences(context)
        assertTrue(reloaded.hasCompletedOnboarding)
        assertTrue(reloaded.hasCompletedOnboardingFlow.value)

        val raw = context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(setOf(FitFolioOnboardingPreferences.KEY_HAS_COMPLETED_ONBOARDING), raw.all.keys)
        assertEquals(true, raw.getBoolean(FitFolioOnboardingPreferences.KEY_HAS_COMPLETED_ONBOARDING, false))

        reloaded.resetOnboarding()
        assertFalse(reloaded.hasCompletedOnboarding)
        assertFalse(reloaded.hasCompletedOnboardingFlow.value)

        val afterReset = FitFolioOnboardingPreferences(context)
        assertFalse(afterReset.hasCompletedOnboarding)
        assertFalse(afterReset.hasCompletedOnboardingFlow.value)
    }
}
