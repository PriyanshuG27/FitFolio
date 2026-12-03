package com.fitfolio.core.ui.components

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext

data class SwapSheetState(
    val originalOutfit: OutfitCandidate,
    val slot: GarmentSlot,
    val candidates: List<OutfitCandidate>,
)

enum class SwapPreference {
    BETTER,
    ORIGINAL,
}

data class SwappedLookPin(
    val anchorOutfitKey: String,
    val anchorIndex: Int,
    val originalOutfit: OutfitCandidate,
    val replacementOutfit: OutfitCandidate,
    val swappedSlot: GarmentSlot,
    val replacedPieceName: String,
    val replacementPieceName: String,
    val preference: SwapPreference? = null,
)

/**
 * Shared persistence actions, swap pinning/rating state helpers, and human-readable veto
 * explanations reused across Morning Feed and Lock-One-Item Builder without duplicating logic.
 */
object OutfitActionHelper {

    fun outfitKey(outfit: OutfitCandidate): String = outfitKey(
        topId = outfit.top?.id,
        bottomId = outfit.bottom?.id,
        onePieceId = outfit.onePiece?.id,
        footwearId = outfit.footwear.id,
        layerId = outfit.layer?.id,
        accessoryIds = listOfNotNull(outfit.accessory?.id),
    )

    fun outfitKey(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String> = emptyList(),
    ): String {
        val base = if (onePieceId != null) {
            "op_${onePieceId}_${footwearId}_${layerId.orEmpty()}"
        } else {
            "${topId.orEmpty()}_${bottomId.orEmpty()}_${footwearId}_${layerId.orEmpty()}"
        }
        return if (accessoryIds.isEmpty()) base else "${base}_${accessoryIds.joinToString(",")}"
    }

    fun slotPieceName(outfit: OutfitCandidate, slot: GarmentSlot): String = when (slot) {
        GarmentSlot.TOP -> outfit.top?.name ?: "No top"
        GarmentSlot.BOTTOM -> outfit.bottom?.name ?: "No bottom"
        GarmentSlot.ONE_PIECE -> outfit.onePiece?.name ?: "No one-piece"
        GarmentSlot.FOOTWEAR -> outfit.footwear.name
        GarmentSlot.LAYER -> outfit.layer?.name ?: "No layer"
        GarmentSlot.ACCESSORY -> outfit.accessory?.name ?: "No accessory"
    }

    fun upsertPinnedSwap(
        existingPins: List<SwappedLookPin>,
        currentOutfits: List<OutfitCandidate>,
        displayedOriginal: OutfitCandidate,
        swappedSlot: GarmentSlot,
        replacement: OutfitCandidate,
    ): List<SwappedLookPin> {
        val displayedKey = outfitKey(displayedOriginal)
        val existingIdx = existingPins.indexOfFirst {
            it.anchorOutfitKey == displayedKey || outfitKey(it.replacementOutfit) == displayedKey
        }
        val anchorIndex = currentOutfits.indexOfFirst { outfitKey(it) == displayedKey }
            .takeIf { it >= 0 }
            ?: existingPins.getOrNull(existingIdx)?.anchorIndex
            ?: 0

        val newPin = SwappedLookPin(
            anchorOutfitKey = existingPins.getOrNull(existingIdx)?.anchorOutfitKey ?: displayedKey,
            anchorIndex = anchorIndex,
            originalOutfit = displayedOriginal,
            replacementOutfit = replacement,
            swappedSlot = swappedSlot,
            replacedPieceName = slotPieceName(displayedOriginal, swappedSlot),
            replacementPieceName = slotPieceName(replacement, swappedSlot),
            preference = null,
        )
        return if (existingIdx >= 0) {
            existingPins.toMutableList().apply { set(existingIdx, newPin) }
        } else {
            existingPins + newPin
        }
    }

    fun markPinnedSwapPreference(
        existingPins: List<SwappedLookPin>,
        displayedOutfit: OutfitCandidate,
        preference: SwapPreference,
    ): List<SwappedLookPin> {
        val targetKey = outfitKey(displayedOutfit)
        return existingPins.map { pin ->
            if (outfitKey(pin.replacementOutfit) == targetKey) {
                pin.copy(preference = preference)
            } else {
                pin
            }
        }
    }

    fun removePinnedSwapFor(
        existingPins: List<SwappedLookPin>,
        displayedOutfit: OutfitCandidate,
    ): List<SwappedLookPin> {
        val targetKey = outfitKey(displayedOutfit)
        return existingPins.filterNot {
            it.anchorOutfitKey == targetKey || outfitKey(it.replacementOutfit) == targetKey
        }
    }

    fun applyPinnedSwaps(
        generated: List<OutfitCandidate>,
        pins: List<SwappedLookPin>,
        rescore: ((OutfitCandidate) -> OutfitCandidate)? = null,
    ): Pair<List<OutfitCandidate>, Map<String, SwappedLookPin>> {
        if (pins.isEmpty()) return generated to emptyMap()

        val refreshedPins = pins.map { pin ->
            val refreshed = rescore?.invoke(pin.replacementOutfit) ?: pin.replacementOutfit
            pin.copy(replacementOutfit = refreshed)
        }
        val pinByAnchor = refreshedPins.associateBy { it.anchorOutfitKey }
        val reservedReplacements = refreshedPins.mapTo(HashSet()) { outfitKey(it.replacementOutfit) }
        val appliedAnchors = HashSet<String>(refreshedPins.size)
        val seenKeys = HashSet<String>(generated.size + refreshedPins.size)
        val result = ArrayList<OutfitCandidate>(generated.size + refreshedPins.size)
        val comparisonMap = LinkedHashMap<String, SwappedLookPin>(refreshedPins.size)

        for (candidate in generated) {
            val key = outfitKey(candidate)
            val pin = pinByAnchor[key]
            if (pin != null) {
                appliedAnchors.add(pin.anchorOutfitKey)
                val replKey = outfitKey(pin.replacementOutfit)
                if (seenKeys.add(replKey)) {
                    result.add(pin.replacementOutfit)
                    comparisonMap[replKey] = pin
                }
            } else if (key !in reservedReplacements && seenKeys.add(key)) {
                result.add(candidate)
            }
        }

        // Keep swapped outfits visible at their anchor slot even when penalties drop the original out of topK.
        for (pin in refreshedPins) {
            if (pin.anchorOutfitKey !in appliedAnchors) {
                val replKey = outfitKey(pin.replacementOutfit)
                if (seenKeys.add(replKey)) {
                    val insertIdx = pin.anchorIndex.coerceIn(0, result.size)
                    result.add(insertIdx, pin.replacementOutfit)
                    comparisonMap[replKey] = pin
                }
            }
        }

        return result to comparisonMap
    }

    suspend fun recordWoreThis(
        repository: WardrobeRepository,
        outfit: OutfitCandidate,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ) {
        repository.recordWoreOutfit(
            topId = outfit.top?.id,
            bottomId = outfit.bottom?.id,
            onePieceId = outfit.onePiece?.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
            accessoryIds = listOfNotNull(outfit.accessory?.id),
            lane = lane,
            tempC = weather.tempC,
            ruleScore = outfit.ruleScore,
            neuralScore = outfit.neuralScore,
            personalScore = outfit.personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    suspend fun recordOutfitRating(
        repository: WardrobeRepository,
        outfit: OutfitCandidate,
        lane: OccasionLane,
        weather: WeatherContext,
        rating: OutfitRatingLevel?,
        previousRating: OutfitRatingLevel? = null,
        updatedTasteModel: UserTasteModelState? = null,
        nowEpochMs: Long,
    ) {
        val pairRewardDelta = (rating?.reward ?: 0.0) - (previousRating?.reward ?: 0.0)
        repository.recordOutfitRatingFull(
            topId = outfit.top?.id,
            bottomId = outfit.bottom?.id,
            onePieceId = outfit.onePiece?.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
            accessoryIds = listOfNotNull(outfit.accessory?.id),
            lane = lane,
            tempC = weather.tempC,
            ratingValue = rating?.reward,
            pairRewardDelta = pairRewardDelta,
            updatedTasteModel = updatedTasteModel,
            ruleScore = outfit.ruleScore,
            neuralScore = outfit.neuralScore,
            personalScore = outfit.personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    suspend fun recordSwapOnePiece(
        repository: WardrobeRepository,
        originalOutfit: OutfitCandidate,
        swappedSlot: GarmentSlot,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ) {
        // Adding a layer or accessory when none was present has no rejected piece to penalize.
        if ((swappedSlot == GarmentSlot.LAYER && originalOutfit.layer == null) ||
            (swappedSlot == GarmentSlot.ACCESSORY && originalOutfit.accessory == null)
        ) {
            return
        }
        repository.recordSwapOutfitPiece(
            topId = originalOutfit.top?.id,
            bottomId = originalOutfit.bottom?.id,
            onePieceId = originalOutfit.onePiece?.id,
            footwearId = originalOutfit.footwear.id,
            layerId = originalOutfit.layer?.id,
            accessoryIds = listOfNotNull(originalOutfit.accessory?.id),
            swappedSlot = swappedSlot,
            lane = lane,
            tempC = weather.tempC,
            ruleScore = originalOutfit.ruleScore,
            neuralScore = originalOutfit.neuralScore,
            personalScore = originalOutfit.personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    suspend fun recordSwapPreference(
        repository: WardrobeRepository,
        pin: SwappedLookPin,
        preferSwapped: Boolean,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ) {
        val preferred = if (preferSwapped) pin.replacementOutfit else pin.originalOutfit
        val origTop = pin.originalOutfit.top?.id
        val origBottom = pin.originalOutfit.bottom?.id
        val swapTop = pin.replacementOutfit.top?.id
        val swapBottom = pin.replacementOutfit.bottom?.id

        if (origTop != null && origBottom != null && swapTop != null && swapBottom != null) {
            repository.recordSwapPreference(
                originalTopId = origTop,
                originalBottomId = origBottom,
                originalFootwearId = pin.originalOutfit.footwear.id,
                originalLayerId = pin.originalOutfit.layer?.id,
                swappedTopId = swapTop,
                swappedBottomId = swapBottom,
                swappedFootwearId = pin.replacementOutfit.footwear.id,
                swappedLayerId = pin.replacementOutfit.layer?.id,
                swappedSlot = pin.swappedSlot,
                preferSwapped = preferSwapped,
                lane = lane,
                tempC = weather.tempC,
                ruleScore = preferred.ruleScore,
                neuralScore = preferred.neuralScore,
                personalScore = preferred.personalScore,
                nowEpochMs = nowEpochMs,
            )
        } else {
            val rejected = if (preferSwapped) pin.originalOutfit else pin.replacementOutfit
            if (rejected.slotGarment(pin.swappedSlot) != null) {
                repository.recordSwapOutfitPiece(
                    topId = rejected.top?.id,
                    bottomId = rejected.bottom?.id,
                    onePieceId = rejected.onePiece?.id,
                    footwearId = rejected.footwear.id,
                    layerId = rejected.layer?.id,
                    accessoryIds = listOfNotNull(rejected.accessory?.id),
                    swappedSlot = pin.swappedSlot,
                    lane = lane,
                    tempC = weather.tempC,
                    ruleScore = preferred.ruleScore,
                    neuralScore = preferred.neuralScore,
                    personalScore = preferred.personalScore,
                    keptPairBonus = if (preferSwapped) 0.15 else 0.35,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
    }

    suspend fun recordNeverPair(
        repository: WardrobeRepository,
        outfit: OutfitCandidate,
        itemId1: String,
        itemId2: String,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ) {
        repository.recordNeverPairOutfit(
            itemId1 = itemId1,
            itemId2 = itemId2,
            topId = outfit.top?.id,
            bottomId = outfit.bottom?.id,
            onePieceId = outfit.onePiece?.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
            accessoryIds = listOfNotNull(outfit.accessory?.id),
            lane = lane,
            tempC = weather.tempC,
            ruleScore = outfit.ruleScore,
            neuralScore = outfit.neuralScore,
            personalScore = outfit.personalScore,
            nowEpochMs = nowEpochMs,
        )
    }

    suspend fun saveWeather(
        repository: WardrobeRepository,
        tempC: Double,
        precipProb: Double,
        nowEpochMs: Long,
    ) {
        val safeTemp = tempC.coerceIn(-20.0, 50.0)
        val safePrecip = precipProb.coerceIn(0.0, 100.0)
        repository.saveWeather(
            WeatherContext(
                tempC = safeTemp,
                apparentTempC = safeTemp,
                precipProb = safePrecip,
                humidity = if (safePrecip > 50.0) 80.0 else 45.0,
                fetchedAtEpochMs = nowEpochMs,
            ),
        )
    }

    fun explainDominantVeto(vetoCounts: Map<VetoReason, Int>): String {
        val topReason = vetoCounts.maxByOrNull { it.value }?.key
            ?: return "Need at least one clean Top + Bottom (or One-Piece) and Footwear eligible for this lane."
        return when (topReason) {
            VetoReason.COOLDOWN -> "Eligible items are currently in laundry cooldown. Tap Did Laundry or Clean Now in Closet."
            VetoReason.LANE_LOCK -> "No complete outfit (Top + Bottom or One-Piece, plus Footwear) matches this occasion lane yet."
            VetoReason.PERMANENT_PAIR_VETO -> "Remaining combinations were blocked by your Never Pair choices."
            VetoReason.FORMALITY_BAND -> "Available items differ too widely in formality (spread > 1)."
            VetoReason.PATTERN_CLASH -> "Available pieces have too many busy/graphic patterns paired together."
            VetoReason.DOUBLE_DENIM_LOW_CONTRAST -> "Denim upper and bottom pieces are too close in wash/lightness."
            VetoReason.FABRIC_CLASH -> "Athletic synthetic items cannot mix with wool, dress leather, or oxford fabrics."
            VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER -> "Current weather (>24°C) hides heavy winter layers."
            VetoReason.WEATHER_REQUIRES_WARM_LAYER -> "Cool weather (<16°C) needs a mid/heavy top or outer layer."
            VetoReason.RAIN_SENSITIVE_FOOTWEAR -> "Rain (>50%) hides suede/canvas footwear; try adjusting weather or adding waterproof shoes."
            VetoReason.BULKY_HOODIE_LAYER -> "A hoodie cannot layer under a slim/regular jacket; wear it solo or with a relaxed overshirt."
        }
    }
}
