package com.fitfolio.core.ml.classifier

import com.fitfolio.core.ml.color.CielabColorExtractor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot

/**
 * Shared slot-legal attribute constraints and perceptual color contrast rules used by both
 * [FashionPromptClassifier] and [com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor].
 */
internal object GarmentTagConstraints {
    // CIELAB deltaE >= 28.0 separates genuine two-tone colorways (e.g. WHITE+BLACK dE=93.7,
    // BLACK+TAN dE=52.6) from near-neutral lighting/sole shifts (WHITE+CREAM dE=7.5,
    // WHITE+LIGHT_GRAY dE=18.3, WHITE+BEIGE dE=25.9, BLACK+CHARCOAL dE=18.1).
    private const val MIN_TWO_TONE_DELTA_E_SQ = 28.0 * 28.0

    val ALLOWED_FABRICS: Map<GarmentSlot, Set<FabricClass>> = mapOf(
        GarmentSlot.TOP to setOf(
            FabricClass.COTTON_KNIT,
            FabricClass.OXFORD_POPLIN,
            FabricClass.FLEECE,
            FabricClass.POLY_ATHLETIC,
            FabricClass.WOOL,
            FabricClass.DENIM,
            FabricClass.CHINO_TWILL,
        ),
        GarmentSlot.BOTTOM to setOf(
            FabricClass.DENIM,
            FabricClass.CHINO_TWILL,
            FabricClass.POLY_ATHLETIC,
            FabricClass.FLEECE,
            FabricClass.WOOL,
            FabricClass.CANVAS,
            FabricClass.COTTON_KNIT,
        ),
        GarmentSlot.FOOTWEAR to setOf(
            FabricClass.LEATHER_SUEDE,
            FabricClass.LEATHER_DRESS,
            FabricClass.POLY_ATHLETIC,
            FabricClass.CANVAS,
        ),
        GarmentSlot.LAYER to setOf(
            FabricClass.CHINO_TWILL,
            FabricClass.DENIM,
            FabricClass.CANVAS,
            FabricClass.WOOL,
            FabricClass.FLEECE,
            FabricClass.POLY_ATHLETIC,
            FabricClass.LEATHER_SUEDE,
            FabricClass.COTTON_KNIT,
        ),
        GarmentSlot.ONE_PIECE to setOf(
            FabricClass.COTTON_KNIT,
            FabricClass.OXFORD_POPLIN,
            FabricClass.CHINO_TWILL,
            FabricClass.DENIM,
            FabricClass.WOOL,
            FabricClass.FLEECE,
            FabricClass.POLY_ATHLETIC,
            FabricClass.CANVAS,
        ),
        GarmentSlot.ACCESSORY to setOf(
            FabricClass.LEATHER_SUEDE,
            FabricClass.LEATHER_DRESS,
            FabricClass.CANVAS,
            FabricClass.WOOL,
            FabricClass.COTTON_KNIT,
            FabricClass.DENIM,
            FabricClass.CHINO_TWILL,
            FabricClass.POLY_ATHLETIC,
            FabricClass.FLEECE,
        ),
    )

    val FOOTWEAR_STANDARD_FITS: Set<GarmentFit> = setOf(
        GarmentFit.SLIM,
        GarmentFit.REGULAR,
        GarmentFit.ATHLETIC,
    )

    val ACCESSORY_STANDARD_FITS: Set<GarmentFit> = setOf(
        GarmentFit.SLIM,
        GarmentFit.REGULAR,
        GarmentFit.RELAXED_OVERSIZED,
    )

    fun legalFabricsFor(slot: GarmentSlot?): Set<FabricClass> =
        if (slot == null) FabricClass.entries.toSet() else (ALLOWED_FABRICS[slot] ?: FabricClass.entries.toSet())

    fun legalFitsFor(slot: GarmentSlot?, subCategory: String? = null): Set<GarmentFit> = when (slot) {
        null -> GarmentFit.entries.toSet()
        GarmentSlot.FOOTWEAR -> if (subCategory == "Chunky Sneaker") {
            GarmentFit.entries.toSet()
        } else {
            FOOTWEAR_STANDARD_FITS
        }
        GarmentSlot.ACCESSORY -> ACCESSORY_STANDARD_FITS
        GarmentSlot.TOP,
        GarmentSlot.BOTTOM,
        GarmentSlot.LAYER,
        GarmentSlot.ONE_PIECE -> GarmentFit.entries.toSet()
    }

    fun hasHighContrastTwoTone(
        primary: ColorBucket?,
        secondary: ColorBucket?,
    ): Boolean {
        if (primary == null || secondary == null || primary == secondary) return false
        val lab1 = bucketPrototypeLab(primary)
        val lab2 = bucketPrototypeLab(secondary)
        return lab1.squaredDistanceTo(lab2) >= MIN_TWO_TONE_DELTA_E_SQ
    }

    private fun bucketPrototypeLab(bucket: ColorBucket): CielabColorExtractor.LabColor {
        val argb = bucket.argbHex
        val r = ((argb shr 16) and 0xFF).toDouble()
        val g = ((argb shr 8) and 0xFF).toDouble()
        val b = (argb and 0xFF).toDouble()
        return CielabColorExtractor.rgbToLab(r, g, b)
    }
}
