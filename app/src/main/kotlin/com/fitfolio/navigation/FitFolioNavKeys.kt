package com.fitfolio.navigation

import androidx.navigation3.runtime.NavKey
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PlannedOutfit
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
data object CalendarKey : FitFolioNavKey

@Serializable
data object StoreScannerKey : FitFolioNavKey

@Serializable
data object AddGarmentKey : FitFolioNavKey

@Serializable
data class GarmentDetailKey(val garmentId: String) : FitFolioNavKey

@Serializable
data class LockItemBuilderKey(val garmentId: String) : FitFolioNavKey

@Serializable
data class MannequinStudioKey(
    val seedTopId: String? = null,
    val seedBottomId: String? = null,
    val seedFootwearId: String? = null,
    val seedLayerId: String? = null,
    val lockedSlot: GarmentSlot? = null,
    val seedOnePieceId: String? = null,
    val seedAccessoryId: String? = null,
) : FitFolioNavKey

@Serializable
data object BackupRestoreKey : FitFolioNavKey

@Serializable
data class OnboardingKey(
    val startInCalibration: Boolean = false,
    val startWithAiSetup: Boolean = false,
    val startWithWelcome: Boolean = false,
) : FitFolioNavKey

@Serializable
data object PackingKey : FitFolioNavKey

@Serializable
data object SettingsKey : FitFolioNavKey

/**
 * Maps an [OutfitCandidate] from Morning Feed into a seeded [MannequinStudioKey] with no locked slots.
 */
internal fun OutfitCandidate.toMannequinStudioKey(): MannequinStudioKey = MannequinStudioKey(
    seedTopId = top?.id,
    seedBottomId = bottom?.id,
    seedFootwearId = footwear.id,
    seedLayerId = layer?.id,
    lockedSlot = null,
    seedOnePieceId = onePiece?.id,
    seedAccessoryId = accessory?.id,
)

/**
 * Maps a [PlannedOutfit] from Outfit Calendar into a seeded [MannequinStudioKey] with no locked slots.
 */
internal fun PlannedOutfit.toMannequinStudioKey(): MannequinStudioKey = MannequinStudioKey(
    seedTopId = topId,
    seedBottomId = bottomId,
    seedFootwearId = footwearId,
    seedLayerId = layerId,
    lockedSlot = null,
    seedOnePieceId = onePieceId,
    seedAccessoryId = accessoryIds.firstOrNull(),
)

/**
 * Maps a locked garment from Lock Item Builder into the matching [MannequinStudioKey] slot.
 * Returns an empty [MannequinStudioKey] when [slot] is null so a non-top ID is never placed in `seedTopId`.
 */
internal fun lockBuilderToMannequinStudioKey(
    garmentId: String,
    slot: GarmentSlot?,
): MannequinStudioKey = when (slot) {
    GarmentSlot.TOP -> MannequinStudioKey(seedTopId = garmentId, lockedSlot = GarmentSlot.TOP)
    GarmentSlot.BOTTOM -> MannequinStudioKey(seedBottomId = garmentId, lockedSlot = GarmentSlot.BOTTOM)
    GarmentSlot.FOOTWEAR -> MannequinStudioKey(seedFootwearId = garmentId, lockedSlot = GarmentSlot.FOOTWEAR)
    GarmentSlot.LAYER -> MannequinStudioKey(seedLayerId = garmentId, lockedSlot = GarmentSlot.LAYER)
    GarmentSlot.ONE_PIECE -> MannequinStudioKey(seedOnePieceId = garmentId, lockedSlot = GarmentSlot.ONE_PIECE)
    GarmentSlot.ACCESSORY -> MannequinStudioKey(seedAccessoryId = garmentId, lockedSlot = GarmentSlot.ACCESSORY)
    null -> MannequinStudioKey()
}
