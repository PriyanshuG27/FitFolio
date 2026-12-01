package com.fitfolio.navigation

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FitFolioNavKeysTest {

    @Test
    fun `all 10 Navigation 3 keys round-trip via Kotlinx Serialization`() {
        val keys: List<FitFolioNavKey> = listOf(
            MorningFeedKey,
            WardrobeKey,
            AddGarmentKey,
            GarmentDetailKey("g_detail_1"),
            LockItemBuilderKey("g_lock_2"),
            StoreScannerKey,
            BackupRestoreKey,
            OnboardingKey(startInCalibration = false),
            OnboardingKey(startInCalibration = true),
            PackingKey,
            SettingsKey,
        )
        val encoded = Json.encodeToString(keys)
        val decoded = Json.decodeFromString<List<FitFolioNavKey>>(encoded)
        assertEquals(keys, decoded)
    }
}
