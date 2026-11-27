package com.fitfolio.core.ui.components

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WeatherContext

data class SwapSheetState(
    val originalOutfit: OutfitCandidate,
    val slot: GarmentSlot,
    val candidates: List<OutfitCandidate>,
)

/**
 * Shared persistence actions and human-readable veto explanations reused across
 * Morning Feed and Lock-One-Item Builder without duplicating logic.
 */
object OutfitActionHelper {

    suspend fun recordWoreThis(
        repository: WardrobeRepository,
        outfit: OutfitCandidate,
        lane: OccasionLane,
        weather: WeatherContext,
        nowEpochMs: Long,
    ) {
        repository.recordWoreThis(
            topId = outfit.top.id,
            bottomId = outfit.bottom.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
            lane = lane,
            tempC = weather.tempC,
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
        // Adding a layer when none was present has no rejected layer piece to penalize.
        if (swappedSlot == GarmentSlot.LAYER && originalOutfit.layer == null) {
            return
        }
        repository.recordSwapOnePiece(
            topId = originalOutfit.top.id,
            bottomId = originalOutfit.bottom.id,
            footwearId = originalOutfit.footwear.id,
            layerId = originalOutfit.layer?.id,
            swappedSlot = swappedSlot,
            lane = lane,
            tempC = weather.tempC,
            ruleScore = originalOutfit.ruleScore,
            neuralScore = originalOutfit.neuralScore,
            personalScore = originalOutfit.personalScore,
            nowEpochMs = nowEpochMs,
        )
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
        repository.recordNeverPair(
            itemId1 = itemId1,
            itemId2 = itemId2,
            topId = outfit.top.id,
            bottomId = outfit.bottom.id,
            footwearId = outfit.footwear.id,
            layerId = outfit.layer?.id,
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
            ?: return "Need at least one clean Top, Bottom, and Footwear eligible for this lane."
        return when (topReason) {
            VetoReason.COOLDOWN -> "Eligible items are currently in laundry cooldown. Tap Did Laundry or Clean Now in Closet."
            VetoReason.LANE_LOCK -> "No complete Top + Bottom + Footwear set matches this occasion lane yet."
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
