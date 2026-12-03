package com.fitfolio.feature.morningfeed.calendar

import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.scoring.OutfitScoringEngine

/**
 * Resolves persisted outfit references (`PlannedOutfit`, `FavoriteOutfit`, `OutfitLog`)
 * against the live closet, enforcing confirmed/clean constraints when promoting looks to Feed.
 */
internal object OutfitSlotResolver {

    fun resolveCandidateIfCleanAndPresent(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
        lane: OccasionLane,
        confirmedCloset: List<Garment>,
        confirmedById: Map<String, Garment>,
        scoringEngine: OutfitScoringEngine,
        scoringContext: ScoringContext,
        neuralScorer: NeuralCompatibilityScorer?,
        nowEpochMs: Long,
    ): OutfitCandidate? {
        val footwear = confirmedById[footwearId]
            ?.takeIf { it.slot == GarmentSlot.FOOTWEAR && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
            ?: return null

        val layer = if (layerId != null) {
            confirmedById[layerId]
                ?.takeIf { it.slot == GarmentSlot.LAYER && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
        } else {
            null
        }

        val resolvedAccessories = ArrayList<Garment>(accessoryIds.size)
        for (accId in accessoryIds) {
            val acc = confirmedById[accId]
                ?.takeIf { it.slot == GarmentSlot.ACCESSORY && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            resolvedAccessories.add(acc)
        }
        val primaryAccessory = resolvedAccessories.firstOrNull()
        val effectiveContext = scoringContext.copy(lane = lane)

        if (onePieceId != null) {
            if (topId != null || bottomId != null) return null
            val onePiece = confirmedById[onePieceId]
                ?.takeIf { it.slot == GarmentSlot.ONE_PIECE && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
                ?: return null
            return scoringEngine.scoreOnePieceOutfit(
                onePiece = onePiece,
                footwear = footwear,
                layer = layer,
                accessory = primaryAccessory,
                context = effectiveContext,
                neuralScorer = neuralScorer,
                closetForDiagnosis = confirmedCloset,
            )
        }

        val top = topId?.let { confirmedById[it] }
            ?.takeIf { it.slot == GarmentSlot.TOP && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
            ?: return null
        val bottom = bottomId?.let { confirmedById[it] }
            ?.takeIf { it.slot == GarmentSlot.BOTTOM && !it.isDraft && !it.isOnCooldown(nowEpochMs) }
            ?: return null

        return scoringEngine.scoreOutfit(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = primaryAccessory,
            context = effectiveContext,
            neuralScorer = neuralScorer,
            closetForDiagnosis = confirmedCloset,
        )
    }

    fun resolveExistingGarments(
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String,
        layerId: String?,
        accessoryIds: List<String>,
        garmentsById: Map<String, Garment>,
    ): List<Garment> = buildList {
        onePieceId?.let { garmentsById[it] }?.let(::add)
        topId?.let { garmentsById[it] }?.let(::add)
        bottomId?.let { garmentsById[it] }?.let(::add)
        layerId?.let { garmentsById[it] }?.let(::add)
        garmentsById[footwearId]?.let(::add)
        for (accId in accessoryIds) {
            garmentsById[accId]?.let(::add)
        }
    }
}
