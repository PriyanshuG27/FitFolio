package com.fitfolio.core.scoring

import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.VetoReason
import com.fitfolio.core.model.WarmthTier
import kotlin.math.abs

/**
 * Stage 1 deterministic hard vetoes matching `phase0_smoke_test/scorer.py` (`check_veto`) 1:1.
 * Evaluates every rule with zero heap allocations on the hot path.
 */
internal object Stage1VetoChecker {

    fun check(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        context: ScoringContext,
        edgeIndex: PairEdgeIndex,
        topDenseId: Int,
        bottomDenseId: Int,
        footwearDenseId: Int,
        layerDenseId: Int,
        skipCooldownMask: Int = 0,
    ): VetoReason? {
        val now = context.nowEpochMs
        // 1. Laundry / availability cooldown
        val topCooldown = (skipCooldownMask and SLOT_TOP_BIT) == 0 && top.isOnCooldown(now)
        val bottomCooldown = (skipCooldownMask and SLOT_BOTTOM_BIT) == 0 && bottom.isOnCooldown(now)
        val footwearCooldown = (skipCooldownMask and SLOT_FOOTWEAR_BIT) == 0 && footwear.isOnCooldown(now)
        val layerCooldown = layer != null && (skipCooldownMask and SLOT_LAYER_BIT) == 0 && layer.isOnCooldown(now)
        if (topCooldown || bottomCooldown || footwearCooldown || layerCooldown) {
            return VetoReason.COOLDOWN
        }

        // 2. Strict lane lock (e.g., GYM isolation)
        val laneBit = context.lane.bit
        if ((top.lanesBitmask and laneBit) == 0 ||
            (bottom.lanesBitmask and laneBit) == 0 ||
            (footwear.lanesBitmask and laneBit) == 0 ||
            (layer != null && (layer.lanesBitmask and laneBit) == 0)
        ) {
            return VetoReason.LANE_LOCK
        }

        // 3. Permanent user "Never Pair" vetoes
        if (!edgeIndex.isEmpty) {
            if (edgeIndex.isVetoed(edgeIndex.findEdgeSlot(topDenseId, bottomDenseId)) ||
                edgeIndex.isVetoed(edgeIndex.findEdgeSlot(topDenseId, footwearDenseId)) ||
                edgeIndex.isVetoed(edgeIndex.findEdgeSlot(bottomDenseId, footwearDenseId))
            ) {
                return VetoReason.PERMANENT_PAIR_VETO
            }
            if (layer != null && layerDenseId >= 0) {
                if (edgeIndex.isVetoed(edgeIndex.findEdgeSlot(topDenseId, layerDenseId)) ||
                    edgeIndex.isVetoed(edgeIndex.findEdgeSlot(bottomDenseId, layerDenseId)) ||
                    edgeIndex.isVetoed(edgeIndex.findEdgeSlot(footwearDenseId, layerDenseId))
                ) {
                    return VetoReason.PERMANENT_PAIR_VETO
                }
            }
        }

        // 4. Formality band veto: max - min > 1, with versatile bridge (levels 2..4) exception
        var minNonBridge = Int.MAX_VALUE
        var maxNonBridge = Int.MIN_VALUE
        val hasAnyBridge = top.isVersatileBridge ||
            bottom.isVersatileBridge ||
            footwear.isVersatileBridge ||
            (layer?.isVersatileBridge == true)

        if (!(top.isVersatileBridge && top.formality in 2..4)) {
            if (top.formality < minNonBridge) minNonBridge = top.formality
            if (top.formality > maxNonBridge) maxNonBridge = top.formality
        }

        if (!(bottom.isVersatileBridge && bottom.formality in 2..4)) {
            if (bottom.formality < minNonBridge) minNonBridge = bottom.formality
            if (bottom.formality > maxNonBridge) maxNonBridge = bottom.formality
        }

        if (!(footwear.isVersatileBridge && footwear.formality in 2..4)) {
            if (footwear.formality < minNonBridge) minNonBridge = footwear.formality
            if (footwear.formality > maxNonBridge) maxNonBridge = footwear.formality
        }

        if (layer != null && !(layer.isVersatileBridge && layer.formality in 2..4)) {
            if (layer.formality < minNonBridge) minNonBridge = layer.formality
            if (layer.formality > maxNonBridge) maxNonBridge = layer.formality
        }

        val hasNonBridge = minNonBridge <= maxNonBridge
        if (hasNonBridge) {
            if (maxNonBridge - minNonBridge > 1) {
                return VetoReason.FORMALITY_BAND
            }
            if (hasAnyBridge && (minNonBridge < 2 || maxNonBridge > 4)) {
                return VetoReason.FORMALITY_BAND
            }
        }

        // 5. Pattern clash veto: max 1 BUSY item
        var busyCount = 0
        if (top.pattern == GarmentPattern.BUSY) busyCount++
        if (bottom.pattern == GarmentPattern.BUSY) busyCount++
        if (footwear.pattern == GarmentPattern.BUSY) busyCount++
        if (layer != null && layer.pattern == GarmentPattern.BUSY) busyCount++
        if (busyCount > 1) {
            return VetoReason.PATTERN_CLASH
        }

        // 6. Double denim guardrail: block low-contrast denim-on-denim
        if (bottom.isDenim) {
            if (top.isDenim && abs(top.lightnessTier.rank - bottom.lightnessTier.rank) < 2) {
                return VetoReason.DOUBLE_DENIM_LOW_CONTRAST
            }
            if (layer != null && layer.isDenim && abs(layer.lightnessTier.rank - bottom.lightnessTier.rank) < 2) {
                return VetoReason.DOUBLE_DENIM_LOW_CONTRAST
            }
        }

        // 7. Fabric clash veto: POLY_ATHLETIC vs {WOOL, LEATHER_DRESS, OXFORD_POPLIN}
        val hasPolyAthletic = top.fabric == FabricClass.POLY_ATHLETIC ||
            bottom.fabric == FabricClass.POLY_ATHLETIC ||
            footwear.fabric == FabricClass.POLY_ATHLETIC ||
            (layer != null && layer.fabric == FabricClass.POLY_ATHLETIC)
        if (hasPolyAthletic) {
            val hasStructuredFormal = top.fabric.isStructuredFormal ||
                bottom.fabric.isStructuredFormal ||
                footwear.fabric.isStructuredFormal ||
                (layer != null && layer.fabric.isStructuredFormal)
            if (hasStructuredFormal) {
                return VetoReason.FABRIC_CLASH
            }
        }

        // 8. Weather & rain vetoes
        val weather = context.weather
        if (weather.tempC > 24.0 && layer != null && layer.warmth == WarmthTier.HEAVY) {
            return VetoReason.WEATHER_TOO_WARM_FOR_HEAVY_LAYER
        }
        val upperWarmth = maxOf(top.warmth.rank, layer?.warmth?.rank ?: 0)
        if (weather.tempC < 16.0 && upperWarmth < WarmthTier.MID.rank) {
            return VetoReason.WEATHER_REQUIRES_WARM_LAYER
        }
        if (weather.precipProb > 50.0 && footwear.rainSensitive) {
            return VetoReason.RAIN_SENSITIVE_FOOTWEAR
        }

        // 9. Bulky hoodie layering guard: hoodie needs relaxed/oversized outer layer (or none)
        if (layer != null && isHoodieSubCategory(top.subCategory) && layer.fit != GarmentFit.RELAXED_OVERSIZED) {
            return VetoReason.BULKY_HOODIE_LAYER
        }

        return null
    }

    internal fun isHoodieSubCategory(subCategory: String): Boolean =
        subCategory.contains("hoodie", ignoreCase = true)

    const val SLOT_TOP_BIT = 1
    const val SLOT_BOTTOM_BIT = 2
    const val SLOT_FOOTWEAR_BIT = 4
    const val SLOT_LAYER_BIT = 8
}
