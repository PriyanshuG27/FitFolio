package com.fitfolio.feature.onboarding

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-private preference store tracking whether the user has completed or skipped
 * first-run onboarding. Never stores any PII or garment/user media metadata.
 */
@Singleton
class FitFolioOnboardingPreferences @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _hasCompletedOnboardingFlow = MutableStateFlow(
        prefs.getBoolean(KEY_HAS_COMPLETED_ONBOARDING, false),
    )
    val hasCompletedOnboardingFlow: StateFlow<Boolean> = _hasCompletedOnboardingFlow.asStateFlow()

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean(KEY_HAS_COMPLETED_ONBOARDING, false)
        set(value) {
            prefs.edit {
                putBoolean(KEY_HAS_COMPLETED_ONBOARDING, value)
            }
            _hasCompletedOnboardingFlow.value = value
        }

    fun markOnboardingCompleted() {
        hasCompletedOnboarding = true
    }

    fun resetOnboarding() {
        hasCompletedOnboarding = false
    }

    companion object {
        const val PREFS_NAME = "fitfolio_onboarding_prefs"
        const val KEY_HAS_COMPLETED_ONBOARDING = "has_completed_onboarding"
    }
}
