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
 * Single source of truth for expanded Phase 2 Category-Driven Smart Defaults (30 presets)
 * aligned 1:1 with `fashion_prompts_manifest.json` plus backward-compatible Phase 1 aliases.
 * Preserves the distinction between Hoodies (`RELAXED_OVERSIZED`) and `Sweatshirt` (`REGULAR`)
 * for `bulky_hoodie_layer`.
 */
object CategoryDefaults {
    val all: List<CategoryDefault> = listOf(
        // TOP (11)
        CategoryDefault(
            subCategory = "Striped Shirt",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.OXFORD_POPLIN,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Checked/Flannel Shirt",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.OXFORD_POPLIN,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 2,
        ),
        CategoryDefault(
            subCategory = "Casual Solid Shirt",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.OXFORD_POPLIN,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Oversized/Boxy Tee",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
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
            subCategory = "Polo",
            slot = GarmentSlot.TOP,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 1,
        ),
        CategoryDefault(
            subCategory = "Zip Hoodie",
            slot = GarmentSlot.TOP,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.FLEECE,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 3,
        ),
        CategoryDefault(
            subCategory = "Pullover Hoodie",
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

        // BOTTOM (8)
        CategoryDefault(
            subCategory = "Straight-Fit Trousers",
            slot = GarmentSlot.BOTTOM,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Baggy Trousers",
            slot = GarmentSlot.BOTTOM,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Korean Pleated Pants",
            slot = GarmentSlot.BOTTOM,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.WOOL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Straight/Slim Jeans",
            slot = GarmentSlot.BOTTOM,
            formality = 3,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.DENIM,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 4,
        ),
        CategoryDefault(
            subCategory = "Baggy Jeans",
            slot = GarmentSlot.BOTTOM,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.DENIM,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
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
            subCategory = "Joggers/Track Pants",
            slot = GarmentSlot.BOTTOM,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            warmth = WarmthTier.MID,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM, OccasionLane.REGULAR),
            wearLimit = 2,
        ),
        CategoryDefault(
            subCategory = "Shorts",
            slot = GarmentSlot.BOTTOM,
            formality = 1,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.GYM, OccasionLane.REGULAR, OccasionLane.OUTING),
            wearLimit = 2,
        ),

        // FOOTWEAR (7)
        CategoryDefault(
            subCategory = "Minimalist Sneaker",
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
            subCategory = "Two-Tone Sneaker",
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
            subCategory = "Chunky Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.LEATHER_SUEDE,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 0,
            isVersatileBridge = true,
        ),
        CategoryDefault(
            subCategory = "Running/Sports Shoes",
            slot = GarmentSlot.FOOTWEAR,
            formality = 1,
            fit = GarmentFit.ATHLETIC,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.GYM, OccasionLane.REGULAR),
            wearLimit = 0,
        ),
        CategoryDefault(
            subCategory = "Chelsea/Leather Boots",
            slot = GarmentSlot.FOOTWEAR,
            formality = 4,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.LEATHER_DRESS,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 0,
        ),
        CategoryDefault(
            subCategory = "Loafers",
            slot = GarmentSlot.FOOTWEAR,
            formality = 4,
            fit = GarmentFit.SLIM,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.LEATHER_DRESS,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 0,
            rainSensitive = true,
        ),
        CategoryDefault(
            subCategory = "Slides/Sandals",
            slot = GarmentSlot.FOOTWEAR,
            formality = 1,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.LIGHT,
            fabric = FabricClass.POLY_ATHLETIC,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.GYM),
            wearLimit = 0,
        ),

        // LAYER (4)
        CategoryDefault(
            subCategory = "Overshirt/Shacket",
            slot = GarmentSlot.LAYER,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.MID,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            wearLimit = 5,
        ),
        CategoryDefault(
            subCategory = "Denim Jacket",
            slot = GarmentSlot.LAYER,
            formality = 2,
            fit = GarmentFit.REGULAR,
            warmth = WarmthTier.MID,
            fabric = FabricClass.DENIM,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 5,
        ),
        CategoryDefault(
            subCategory = "Bomber/Puffer",
            slot = GarmentSlot.LAYER,
            formality = 2,
            fit = GarmentFit.RELAXED_OVERSIZED,
            warmth = WarmthTier.HEAVY,
            fabric = FabricClass.CANVAS,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING),
            wearLimit = 5,
        ),
        CategoryDefault(
            subCategory = "Wool/Structured Jacket",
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

    // Preserves Phase 1 saved/tested subcategory names seamlessly alongside the 30 Phase 2 presets.
    private val legacyAliasMap: Map<String, Pair<String, String>> = mapOf(
        "oversized / boxy tee" to ("Oversized / Boxy Tee" to "Oversized/Boxy Tee"),
        "polo / knit shirt" to ("Polo / Knit Shirt" to "Polo"),
        "oxford / casual shirt" to ("Oxford / Casual Shirt" to "Casual Solid Shirt"),
        "hoodie" to ("Hoodie" to "Pullover Hoodie"),
        "dark straight/slim jeans" to ("Dark Straight/Slim Jeans" to "Straight/Slim Jeans"),
        "baggy / relaxed jeans" to ("Baggy / Relaxed Jeans" to "Baggy Jeans"),
        "korean pleated / wide trousers" to ("Korean Pleated / Wide Trousers" to "Korean Pleated Pants"),
        "minimalist / two-tone sneaker" to ("Minimalist / Two-Tone Sneaker" to "Minimalist Sneaker"),
        "sports / running shoes" to ("Sports / Running Shoes" to "Running/Sports Shoes"),
        "overshirt / shacket / bomber" to ("Overshirt / Shacket / Bomber" to "Overshirt/Shacket"),
        "wool / structured jacket" to ("Wool / Structured Jacket" to "Wool/Structured Jacket"),
    )

    /** Looks up smart defaults by exact [subCategory] (case-insensitive) or Phase 1 legacy alias. */
    fun findBySubCategory(subCategory: String): CategoryDefault? {
        val normalized = subCategory.trim().lowercase()
        bySubCategoryLower[normalized]?.let { return it }
        val legacy = legacyAliasMap[normalized] ?: return null
        val target = bySubCategoryLower[legacy.second.lowercase()] ?: return null
        return target.copy(subCategory = legacy.first)
    }

    /** Returns all smart defaults belonging to [slot]. */
    fun forSlot(slot: GarmentSlot): List<CategoryDefault> =
        all.filter { it.slot == slot }
}
