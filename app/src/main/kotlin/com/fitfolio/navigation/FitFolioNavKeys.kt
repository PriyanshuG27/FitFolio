package com.fitfolio.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Top-level and detail Navigation 3 keys owned as declarative Compose state.
 */
@Serializable
sealed interface FitFolioNavKey : NavKey

@Serializable
data object MorningFeedKey : FitFolioNavKey

@Serializable
data object WardrobeKey : FitFolioNavKey

@Serializable
data object StoreScannerKey : FitFolioNavKey

@Serializable
data object AddGarmentKey : FitFolioNavKey

@Serializable
data class GarmentDetailKey(val garmentId: String) : FitFolioNavKey

@Serializable
data class LockItemBuilderKey(val garmentId: String) : FitFolioNavKey

@Serializable
data object BackupRestoreKey : FitFolioNavKey

@Serializable
data class OnboardingKey(
    val startInCalibration: Boolean = false,
    val startWithAiSetup: Boolean = false,
) : FitFolioNavKey

@Serializable
data object PackingKey : FitFolioNavKey

@Serializable
data object SettingsKey : FitFolioNavKey
