package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import kotlin.math.abs

/**
 * Stage 2 deterministic styling score (`S_rules` in `[0.0, 100.0]`) matching
 * `phase0_smoke_test/scorer.py` (`_score_color`, `_score_silhouette`, `_score_footwear`,
 * `score_outfit`) 1:1 with zero per-tuple allocations.
 */
internal object Stage2RuleScorer {

    private val BEIGE_SNEAKER_UPPER_MASK: Int = colorMask(
        ColorBucket.BLACK,
        ColorBucket.WHITE,
        ColorBucket.OFF_WHITE_CREAM,
        ColorBucket.NAVY,
        ColorBucket.OLIVE,
        ColorBucket.FOREST_GREEN,
        ColorBucket.BROWN_TAN,
        ColorBucket.MAROON_BURGUNDY,
    )

    private val BROWN_SHOE_UPPER_MASK: Int = colorMask(
        ColorBucket.WHITE,
        ColorBucket.OFF_WHITE_CREAM,
        ColorBucket.NAVY,
        ColorBucket.OLIVE,
        ColorBucket.PASTEL_BLUE,
        ColorBucket.BEIGE_KHAKI,
    )

    private fun colorMask(vararg buckets: ColorBucket): Int {
        var mask = 0
        for (b in buckets) {
            mask = mask or (1 shl b.ordinal)
        }
        return mask
    }

    fun scoreColor(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
    ): Double {
        var pairSum = ColorHarmonyMatrix.score(top.primaryColor, bottom.primaryColor) +
            ColorHarmonyMatrix.score(top.primaryColor, footwear.primaryColor) +
            ColorHarmonyMatrix.score(bottom.primaryColor, footwear.primaryColor)

        val avgPair = if (layer == null) {
            pairSum / 3.0
        } else {
            pairSum += ColorHarmonyMatrix.score(top.primaryColor, layer.primaryColor) +
                ColorHarmonyMatrix.score(bottom.primaryColor, layer.primaryColor) +
                ColorHarmonyMatrix.score(footwear.primaryColor, layer.primaryColor)
            pairSum / 6.0
        }

        val matrixComponent = (avgPair + 1.0) * 50.0

        val upper = layer ?: top
        val lDiff = abs(upper.lightnessTier.rank - bottom.lightnessTier.rank)
        val allNeutral = top.isNeutral &&
            bottom.isNeutral &&
            footwear.isNeutral &&
            (layer == null || layer.isNeutral)
        val sameLightness = top.lightnessTier == bottom.lightnessTier &&
            top.lightnessTier == footwear.lightnessTier &&
            (layer == null || layer.lightnessTier == top.lightnessTier)
        val allNeutralMono = allNeutral && sameLightness
        val blackMonoBase = upper.primaryColor == ColorBucket.BLACK &&
            bottom.primaryColor == ColorBucket.BLACK

        val contrastBonus = when {
            lDiff == 2 || allNeutralMono -> 10.0
            blackMonoBase -> 5.0
            lDiff == 1 -> 5.0
            else -> -8.0
        }

        val layerSepPenalty = if (layer != null &&
            layer.primaryColor == top.primaryColor &&
            layer.primaryColor != ColorBucket.BLACK
        ) {
            10.0
        } else {
            0.0
        }

        var nonNeutralMask = 0
        if (!top.isNeutral) nonNeutralMask = nonNeutralMask or (1 shl top.primaryColor.ordinal)
        if (!bottom.isNeutral) nonNeutralMask = nonNeutralMask or (1 shl bottom.primaryColor.ordinal)
        if (!footwear.isNeutral) nonNeutralMask = nonNeutralMask or (1 shl footwear.primaryColor.ordinal)
        if (layer != null && !layer.isNeutral) {
            nonNeutralMask = nonNeutralMask or (1 shl layer.primaryColor.ordinal)
        }
        val distinctNonNeutral = nonNeutralMask.countOneBits()
        val anchorPenalty = maxOf(0, distinctNonNeutral - 1) * 18.0

        return (matrixComponent + contrastBonus - anchorPenalty - layerSepPenalty)
            .coerceIn(0.0, 100.0)
    }

    fun scoreSilhouette(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        lane: OccasionLane,
    ): Double {
        val upperFit = layer?.fit ?: top.fit
        val bottomFit = bottom.fit

        if (upperFit == GarmentFit.RELAXED_OVERSIZED && bottomFit == GarmentFit.SLIM) {
            return 25.0
        }
        if (bottomFit == GarmentFit.RELAXED_OVERSIZED &&
            footwear.fabric == FabricClass.LEATHER_DRESS &&
            footwear.formality >= 4
        ) {
            return 25.0
        }

        return when (lane) {
            OccasionLane.DATE, OccasionLane.COLLEGE -> when (upperFit) {
                GarmentFit.REGULAR -> when (bottomFit) {
                    GarmentFit.REGULAR -> 92.0
                    GarmentFit.SLIM -> 85.0
                    GarmentFit.RELAXED_OVERSIZED -> if (lane == OccasionLane.COLLEGE) 86.0 else 84.0
                    GarmentFit.ATHLETIC -> 65.0
                }
                GarmentFit.SLIM -> when (bottomFit) {
                    GarmentFit.SLIM -> 88.0
                    GarmentFit.REGULAR -> 90.0
                    GarmentFit.RELAXED_OVERSIZED, GarmentFit.ATHLETIC -> 65.0
                }
                GarmentFit.RELAXED_OVERSIZED -> when (bottomFit) {
                    GarmentFit.REGULAR -> if (lane == OccasionLane.COLLEGE) 82.0 else 74.0
                    GarmentFit.RELAXED_OVERSIZED -> if (lane == OccasionLane.COLLEGE) 84.0 else 70.0
                    GarmentFit.SLIM, GarmentFit.ATHLETIC -> 65.0
                }
                GarmentFit.ATHLETIC -> 65.0
            }

            OccasionLane.REGULAR, OccasionLane.OUTING -> when (upperFit) {
                GarmentFit.RELAXED_OVERSIZED -> when (bottomFit) {
                    GarmentFit.RELAXED_OVERSIZED -> 92.0
                    GarmentFit.REGULAR -> 90.0
                    GarmentFit.SLIM, GarmentFit.ATHLETIC -> 68.0
                }
                GarmentFit.REGULAR -> when (bottomFit) {
                    GarmentFit.REGULAR -> 88.0
                    GarmentFit.SLIM -> 74.0
                    GarmentFit.RELAXED_OVERSIZED, GarmentFit.ATHLETIC -> 68.0
                }
                GarmentFit.SLIM -> when (bottomFit) {
                    GarmentFit.REGULAR -> 82.0
                    GarmentFit.SLIM -> 75.0
                    GarmentFit.RELAXED_OVERSIZED, GarmentFit.ATHLETIC -> 68.0
                }
                GarmentFit.ATHLETIC -> 68.0
            }

            OccasionLane.GYM ->
                if (upperFit == GarmentFit.ATHLETIC && bottomFit == GarmentFit.ATHLETIC) 80.0 else 60.0
        }
    }

    fun scoreFootwear(
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment?,
        accessoryAccent: ColorBucket?,
    ): Double {
        var echoMask = (1 shl top.primaryColor.ordinal) or (1 shl bottom.primaryColor.ordinal)
        if (layer != null) {
            echoMask = echoMask or (1 shl layer.primaryColor.ordinal)
        }
        if (accessoryAccent != null) {
            echoMask = echoMask or (1 shl accessoryAccent.ordinal)
        }

        val shoePrimary = footwear.primaryColor
        if (shoePrimary.isBroadNeutralFootwear) {
            var base = 90.0
            val sec = footwear.secondaryColor
            if (sec != null) {
                if ((echoMask and (1 shl sec.ordinal)) != 0) {
                    base += 4.0
                } else if (!sec.isNeutral) {
                    base -= 6.0
                }
            }
            return minOf(100.0, base)
        }

        // Classic menswear split: brown footwear clashes with formal black trousers
        if (shoePrimary == ColorBucket.BROWN_TAN &&
            bottom.primaryColor == ColorBucket.BLACK &&
            bottom.formality >= 3
        ) {
            return 35.0
        }

        if ((echoMask and (1 shl shoePrimary.ordinal)) != 0) {
            return 92.0
        }

        if (shoePrimary == ColorBucket.BEIGE_KHAKI || shoePrimary == ColorBucket.BROWN_TAN) {
            var upperMask = 1 shl top.primaryColor.ordinal
            if (layer != null) {
                upperMask = upperMask or (1 shl layer.primaryColor.ordinal)
            }
            if (shoePrimary == ColorBucket.BEIGE_KHAKI) {
                return if ((upperMask and BEIGE_SNEAKER_UPPER_MASK) != 0) 84.0 else 72.0
            }
            if ((upperMask and BROWN_SHOE_UPPER_MASK) != 0) {
                return 78.0
            }
        }

        return 45.0
    }

    fun computeTotalRulesScore(
        colorScore: Double,
        silhouetteScore: Double,
        footwearScore: Double,
        faceScore: Double,
        layer: Garment?,
        tempC: Double,
    ): Double {
        var total = 0.35 * colorScore +
            0.25 * silhouetteScore +
            0.20 * footwearScore +
            0.20 * faceScore
        if (layer != null && layer.warmth == WarmthTier.HEAVY && tempC >= 20.0) {
            total = maxOf(0.0, total - 5.0)
        }
        return total
    }
}
