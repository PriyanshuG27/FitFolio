package com.fitfolio.core.model

/**
 * Category-driven smart default preset for fast ~10-second garment ingestion.
 */
data class CategoryDefault(
    val subCategory: String,
    val slot: GarmentSlot,
    val formality: Int,
    val fit: GarmentFit,
    val warmth: WarmthTier,
    val fabric: FabricClass,
    val occasions: Set<OccasionLane>,
    val wearLimit: Int,
    val isVersatileBridge: Boolean = false,
    val rainSensitive: Boolean = false,
)

/**
 * Single source of truth for Doc 05 Section 2 Category-Driven Smart Defaults.
 * Preserves the distinction between "Hoodie" and "Sweatshirt" for `bulky_hoodie_layer`.
 */
object CategoryDefaults {
    val all: List<CategoryDefault> = listOf(
        CategoryDefault(
            subCategory = "Gym Tee / Tank",
            slot = GarmentSlot.TOP,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Solid Crewneck Tee",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Oversized / Boxy Tee",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Polo / Knit Shirt",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Oxford / Casual Shirt",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.OXFORD_POPLIN,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Hoodie",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.FLEECE,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 3,
        ),
        CategoryDefault(
            subCategory = "Sweatshirt",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.FLEECE,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 3,
        ),
        CategoryDefault(
            subCategory = "Knit Pullover",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 3,
        ),
        CategoryDefault(
            subCategory = "Dark Straight/Slim Jeans",
            slot = GarmentSlot.BOTTOM,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.DENIM,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Baggy / Relaxed Jeans",
            slot = GarmentSlot.BOTTOM,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.DENIM,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Korean Pleated / Wide Trousers",
            slot = GarmentSlot.BOTTOM,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.WOOL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Cargo Pants",
            slot = GarmentSlot.BOTTOM,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 3,
        ),
        CategoryDefault(
            subCategory = "Minimalist / Two-Tone Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.LEATHER_SUEDE,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 0,
            isVersatileBridge = true,
        ),
        CategoryDefault(
            subCategory = "Sports / Running Shoes",
            slot = GarmentSlot.FOOTWEAR,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM, OccasionLane.REGULAR),
            wearLimit = 0,
        ),
        CategoryDefault(
            subCategory = "Overshirt / Shacket / Bomber",
            slot = GarmentSlot.LAYER,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 5,
        ),
        CategoryDefault(
            subCategory = "Wool / Structured Jacket",
            slot = GarmentSlot.LAYER,
            formality = 4,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.HEAVY,
            fabric = FabricClass.WOOL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 6,
        ),
    )

    private val bySubCategoryLower: Map<String, CategoryDefault> =
        all.associateBy { it.subCategory.lowercase() }

    /** Looks up smart defaults by exact [subCategory] (case-insensitive). */
    fun findBySubCategory(subCategory: String): CategoryDefault? =
        bySubCategoryLower[subCategory.trim().lowercase()]

    /** Returns all smart defaults belonging to [slot]. */
    fun forSlot(slot: GarmentSlot): List<CategoryDefault> =
        all.filter { it.slot == slot }
}
