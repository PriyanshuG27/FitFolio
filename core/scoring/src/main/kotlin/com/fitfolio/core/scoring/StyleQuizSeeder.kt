package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.ScoringMode
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext

/**
 * Pure-Kotlin synthetic style archetype card presented during First-Run Onboarding
 * to cold-start [PersonalTasteBandit] without inserting fake DB garments or wear logs.
 */
data class StyleQuizArchetype(
    val id: String,
    val title: String,
    val subtitle: String,
    val outfit: OutfitCandidate,
    val context: ScoringContext,
)

/**
 * User swipe/tap choice on a [StyleQuizArchetype] mapped to a LinUCB reward in `[-2.0, 2.0]`.
 */
data class StyleQuizResponse(
    val archetype: StyleQuizArchetype,
    val reward: Double,
) {
    constructor(archetype: StyleQuizArchetype, rating: OutfitRatingLevel) : this(
        archetype = archetype,
        reward = rating.reward,
    )

    init {
        require(reward.isFinite() && reward in PersonalTasteBandit.MIN_REWARD..PersonalTasteBandit.MAX_REWARD) {
            "reward must be finite and in [${PersonalTasteBandit.MIN_REWARD}, ${PersonalTasteBandit.MAX_REWARD}], got $reward"
        }
    }
}

/**
 * Provides the deterministic 10-card synthetic archetype deck spanning contrasting
 * fits, color palettes, formality levels, layering, one-pieces, and accessories.
 */
object StyleQuizSeeder {
    val defaultDeck: List<StyleQuizArchetype> by lazy { buildDefaultDeck() }

    private fun buildDefaultDeck(): List<StyleQuizArchetype> = listOf(
        twoPieceCard(
            id = "quiz_oversized_monochrome",
            title = "Oversized Monochrome Streetwear",
            subtitle = "Boxy tee • Baggy black trousers • Watch",
            lane = OccasionLane.OUTING,
            top = syntheticGarment(
                id = "qz_t1",
                name = "Charcoal Boxy Tee",
                slot = GarmentSlot.TOP,
                subCategory = "Oversized/Boxy Tee",
                color = ColorBucket.CHARCOAL,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b1",
                name = "Baggy Black Trousers",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Baggy Trousers",
                color = ColorBucket.BLACK,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.CHINO_TWILL,
            ),
            footwear = syntheticGarment(
                id = "qz_s1",
                name = "Chunky White Sneakers",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Chunky Sneaker",
                color = ColorBucket.WHITE,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            accessory = syntheticGarment(
                id = "qz_a1",
                name = "Minimal Black Watch",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Watch",
                color = ColorBucket.BLACK,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
        ),
        twoPieceCard(
            id = "quiz_tailored_smart_casual",
            title = "Tailored Smart-Casual",
            subtitle = "Striped shirt • Straight dark denim • Leather belt",
            lane = OccasionLane.COLLEGE,
            top = syntheticGarment(
                id = "qz_t2",
                name = "Pastel Blue Striped Shirt",
                slot = GarmentSlot.TOP,
                subCategory = "Striped Shirt",
                color = ColorBucket.PASTEL_BLUE,
                formality = 3,
                fit = GarmentFit.REGULAR,
                pattern = GarmentPattern.SUBTLE,
                fabric = FabricClass.OXFORD_POPLIN,
            ),
            bottom = syntheticGarment(
                id = "qz_b2",
                name = "Dark Straight Jeans",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Straight/Slim Jeans",
                color = ColorBucket.DARK_DENIM,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.DENIM,
            ),
            footwear = syntheticGarment(
                id = "qz_s2",
                name = "Minimalist White Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Minimalist Sneaker",
                color = ColorBucket.WHITE,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            accessory = syntheticGarment(
                id = "qz_a2",
                name = "Brown Dress Belt",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Belt",
                color = ColorBucket.BROWN_TAN,
                formality = 3,
                fit = GarmentFit.SLIM,
                fabric = FabricClass.LEATHER_DRESS,
                isVersatileBridge = true,
            ),
        ),
        twoPieceCard(
            id = "quiz_earth_tone_layering",
            title = "Earth-Tone Layering",
            subtitle = "Cream tee • Olive overshirt • Beige chinos",
            lane = OccasionLane.COLLEGE,
            tempC = 15.0,
            top = syntheticGarment(
                id = "qz_t3",
                name = "Cream Crewneck Tee",
                slot = GarmentSlot.TOP,
                subCategory = "Solid Crewneck Tee",
                color = ColorBucket.OFF_WHITE_CREAM,
                formality = 2,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b3",
                name = "Beige Chinos",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Straight-Fit Trousers",
                color = ColorBucket.BEIGE_KHAKI,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.CHINO_TWILL,
            ),
            footwear = syntheticGarment(
                id = "qz_s3",
                name = "Brown Suede Boots",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Chelsea/Leather Boots",
                color = ColorBucket.BROWN_TAN,
                formality = 4,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
            ),
            layer = syntheticGarment(
                id = "qz_l3",
                name = "Olive Shacket",
                slot = GarmentSlot.LAYER,
                subCategory = "Overshirt/Shacket",
                color = ColorBucket.OLIVE,
                formality = 3,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.CHINO_TWILL,
                warmth = WarmthTier.MID,
            ),
            accessory = syntheticGarment(
                id = "qz_a3",
                name = "Canvas Tote Bag",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Tote Bag",
                color = ColorBucket.BEIGE_KHAKI,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.CANVAS,
                isVersatileBridge = true,
            ),
        ),
        twoPieceCard(
            id = "quiz_clean_minimalist",
            title = "Clean Minimalist Neutrals",
            subtitle = "Crisp white tee • Beige trousers • White sneakers",
            lane = OccasionLane.REGULAR,
            top = syntheticGarment(
                id = "qz_t4",
                name = "White Crewneck Tee",
                slot = GarmentSlot.TOP,
                subCategory = "Solid Crewneck Tee",
                color = ColorBucket.WHITE,
                formality = 2,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b4",
                name = "Beige Tapered Chinos",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Straight-Fit Trousers",
                color = ColorBucket.BEIGE_KHAKI,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.CHINO_TWILL,
            ),
            footwear = syntheticGarment(
                id = "qz_s4",
                name = "Minimalist White Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Minimalist Sneaker",
                color = ColorBucket.WHITE,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
        ),
        twoPieceCard(
            id = "quiz_statement_street",
            title = "Bold Statement Streetwear",
            subtitle = "Bright graphic tee • Baggy denim • Cap",
            lane = OccasionLane.OUTING,
            top = syntheticGarment(
                id = "qz_t5",
                name = "Terracotta Statement Tee",
                slot = GarmentSlot.TOP,
                subCategory = "Oversized/Boxy Tee",
                color = ColorBucket.BRIGHT_RED_ORANGE,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                pattern = GarmentPattern.BUSY,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b5",
                name = "Baggy Light Jeans",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Baggy Jeans",
                color = ColorBucket.LIGHT_DENIM,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.DENIM,
            ),
            footwear = syntheticGarment(
                id = "qz_s5",
                name = "Two-Tone Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Two-Tone Sneaker",
                color = ColorBucket.WHITE,
                formality = 2,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            accessory = syntheticGarment(
                id = "qz_a5",
                name = "Charcoal Cap",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Cap / Hat",
                color = ColorBucket.CHARCOAL,
                formality = 1,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.CANVAS,
            ),
        ),
        twoPieceCard(
            id = "quiz_evening_date_tailoring",
            title = "Sharp Evening Tailoring",
            subtitle = "Navy polo • Wool trousers • Chelsea boots",
            lane = OccasionLane.DATE,
            tempC = 17.0,
            top = syntheticGarment(
                id = "qz_t6",
                name = "Navy Knit Polo",
                slot = GarmentSlot.TOP,
                subCategory = "Polo",
                color = ColorBucket.NAVY,
                formality = 3,
                fit = GarmentFit.SLIM,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b6",
                name = "Charcoal Wool Trousers",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Korean Pleated Pants",
                color = ColorBucket.CHARCOAL,
                formality = 4,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.WOOL,
            ),
            footwear = syntheticGarment(
                id = "qz_s6",
                name = "Black Chelsea Boots",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Chelsea/Leather Boots",
                color = ColorBucket.BLACK,
                formality = 4,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_DRESS,
            ),
            layer = syntheticGarment(
                id = "qz_l6",
                name = "Structured Charcoal Jacket",
                slot = GarmentSlot.LAYER,
                subCategory = "Wool/Structured Jacket",
                color = ColorBucket.CHARCOAL,
                formality = 4,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.WOOL,
                warmth = WarmthTier.HEAVY,
            ),
        ),
        twoPieceCard(
            id = "quiz_high_contrast_denim",
            title = "High-Contrast Denim",
            subtitle = "Light denim jacket • Dark indigo jeans",
            lane = OccasionLane.COLLEGE,
            tempC = 16.0,
            top = syntheticGarment(
                id = "qz_t7",
                name = "White Crew Tee",
                slot = GarmentSlot.TOP,
                subCategory = "Solid Crewneck Tee",
                color = ColorBucket.WHITE,
                formality = 2,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.COTTON_KNIT,
            ),
            bottom = syntheticGarment(
                id = "qz_b7",
                name = "Dark Indigo Jeans",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Straight/Slim Jeans",
                color = ColorBucket.DARK_DENIM,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.DENIM,
            ),
            footwear = syntheticGarment(
                id = "qz_s7",
                name = "White Leather Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Minimalist Sneaker",
                color = ColorBucket.WHITE,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            layer = syntheticGarment(
                id = "qz_l7",
                name = "Light Wash Denim Jacket",
                slot = GarmentSlot.LAYER,
                subCategory = "Denim Jacket",
                color = ColorBucket.LIGHT_DENIM,
                formality = 2,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.DENIM,
                warmth = WarmthTier.MID,
            ),
        ),
        onePieceCard(
            id = "quiz_effortless_dress",
            title = "Effortless Minimalist Dress",
            subtitle = "Midi dress • Clean sneakers • Minimal necklace",
            lane = OccasionLane.DATE,
            onePiece = syntheticGarment(
                id = "qz_op8",
                name = "Burgundy Midi Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Dress",
                color = ColorBucket.MAROON_BURGUNDY,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.OXFORD_POPLIN,
            ),
            footwear = syntheticGarment(
                id = "qz_s8",
                name = "Minimalist Cream Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Minimalist Sneaker",
                color = ColorBucket.OFF_WHITE_CREAM,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            accessory = syntheticGarment(
                id = "qz_a8",
                name = "Minimal Necklace",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Minimal Necklace",
                color = ColorBucket.OFF_WHITE_CREAM,
                formality = 3,
                fit = GarmentFit.SLIM,
                fabric = FabricClass.LEATHER_SUEDE,
            ),
        ),
        onePieceCard(
            id = "quiz_layered_jumpsuit",
            title = "Layered Utility Jumpsuit",
            subtitle = "Navy jumpsuit • Beige overshirt • Tote bag",
            lane = OccasionLane.COLLEGE,
            tempC = 17.0,
            onePiece = syntheticGarment(
                id = "qz_op9",
                name = "Navy Utility Jumpsuit",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Jumpsuit",
                color = ColorBucket.NAVY,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.CHINO_TWILL,
                warmth = WarmthTier.MID,
            ),
            footwear = syntheticGarment(
                id = "qz_s9",
                name = "White Minimal Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Minimalist Sneaker",
                color = ColorBucket.WHITE,
                formality = 3,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.LEATHER_SUEDE,
                isVersatileBridge = true,
            ),
            layer = syntheticGarment(
                id = "qz_l9",
                name = "Beige Twill Overshirt",
                slot = GarmentSlot.LAYER,
                subCategory = "Overshirt/Shacket",
                color = ColorBucket.BEIGE_KHAKI,
                formality = 3,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.CHINO_TWILL,
                warmth = WarmthTier.MID,
            ),
            accessory = syntheticGarment(
                id = "qz_a9",
                name = "Beige Canvas Tote",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Tote Bag",
                color = ColorBucket.BEIGE_KHAKI,
                formality = 2,
                fit = GarmentFit.RELAXED_OVERSIZED,
                fabric = FabricClass.CANVAS,
                isVersatileBridge = true,
            ),
        ),
        twoPieceCard(
            id = "quiz_athletic_athleisure",
            title = "Performance Athleisure",
            subtitle = "Tech tank • Athletic joggers • Running shoes",
            lane = OccasionLane.GYM,
            top = syntheticGarment(
                id = "qz_t10",
                name = "Black Athletic Tank",
                slot = GarmentSlot.TOP,
                subCategory = "Gym Tee / Tank",
                color = ColorBucket.BLACK,
                formality = 1,
                fit = GarmentFit.ATHLETIC,
                fabric = FabricClass.POLY_ATHLETIC,
            ),
            bottom = syntheticGarment(
                id = "qz_b10",
                name = "Charcoal Track Joggers",
                slot = GarmentSlot.BOTTOM,
                subCategory = "Joggers/Track Pants",
                color = ColorBucket.CHARCOAL,
                formality = 1,
                fit = GarmentFit.ATHLETIC,
                fabric = FabricClass.POLY_ATHLETIC,
                warmth = WarmthTier.MID,
            ),
            footwear = syntheticGarment(
                id = "qz_s10",
                name = "Running Shoes",
                slot = GarmentSlot.FOOTWEAR,
                subCategory = "Running/Sports Shoes",
                color = ColorBucket.BLACK,
                formality = 1,
                fit = GarmentFit.ATHLETIC,
                fabric = FabricClass.POLY_ATHLETIC,
            ),
            accessory = syntheticGarment(
                id = "qz_a10",
                name = "Black Performance Cap",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Cap / Hat",
                color = ColorBucket.BLACK,
                formality = 1,
                fit = GarmentFit.REGULAR,
                fabric = FabricClass.CANVAS,
            ),
        ),
    )

    private fun twoPieceCard(
        id: String,
        title: String,
        subtitle: String,
        lane: OccasionLane,
        tempC: Double = 21.0,
        top: Garment,
        bottom: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
    ): StyleQuizArchetype {
        val ctx = ScoringContext(
            lane = lane,
            weather = WeatherContext(tempC = tempC, precipProb = 0.0),
            accessoryAccent = accessory?.primaryColor,
            mode = ScoringMode.RULES_ONLY,
        )
        val cScore = Stage2RuleScorer.scoreColor(top, bottom, footwear, layer, accessory)
        val sScore = Stage2RuleScorer.scoreSilhouette(top, bottom, footwear, layer, lane)
        val fScore = Stage2RuleScorer.scoreFootwear(top, bottom, footwear, layer, ctx.accessoryAccent)
        val ruleScore = Stage2RuleScorer.computeTotalRulesScore(cScore, sScore, fScore, 50.0, layer, tempC)
        val candidate = OutfitCandidate(
            top = top,
            bottom = bottom,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            score = ruleScore,
            ruleScore = ruleScore,
            colorScore = cScore,
            silhouetteScore = sScore,
            footwearScore = fScore,
            faceScore = 50.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        return StyleQuizArchetype(id = id, title = title, subtitle = subtitle, outfit = candidate, context = ctx)
    }

    private fun onePieceCard(
        id: String,
        title: String,
        subtitle: String,
        lane: OccasionLane,
        tempC: Double = 21.0,
        onePiece: Garment,
        footwear: Garment,
        layer: Garment? = null,
        accessory: Garment? = null,
    ): StyleQuizArchetype {
        val ctx = ScoringContext(
            lane = lane,
            weather = WeatherContext(tempC = tempC, precipProb = 0.0),
            accessoryAccent = accessory?.primaryColor,
            mode = ScoringMode.RULES_ONLY,
        )
        val cScore = Stage2RuleScorer.scoreColorOnePiece(onePiece, footwear, layer, accessory, ctx.accessoryAccent)
        val sScore = Stage2RuleScorer.scoreSilhouetteOnePiece(onePiece, footwear, layer, lane)
        val fScore = Stage2RuleScorer.scoreFootwearOnePiece(onePiece, footwear, layer, ctx.accessoryAccent)
        val ruleScore = Stage2RuleScorer.computeTotalRulesScore(cScore, sScore, fScore, 50.0, layer, tempC)
        val candidate = OutfitCandidate(
            onePiece = onePiece,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            score = ruleScore,
            ruleScore = ruleScore,
            colorScore = cScore,
            silhouetteScore = sScore,
            footwearScore = fScore,
            faceScore = 50.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        return StyleQuizArchetype(id = id, title = title, subtitle = subtitle, outfit = candidate, context = ctx)
    }

    private fun syntheticGarment(
        id: String,
        name: String,
        slot: GarmentSlot,
        subCategory: String,
        color: ColorBucket,
        formality: Int,
        fit: GarmentFit,
        fabric: FabricClass,
        pattern: GarmentPattern = GarmentPattern.SOLID,
        warmth: WarmthTier = WarmthTier.LIGHT,
        isVersatileBridge: Boolean = false,
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = subCategory,
        primaryColor = color,
        lightnessTier = color.defaultLightness,
        formality = formality,
        fit = fit,
        pattern = pattern,
        fabric = fabric,
        warmth = warmth,
        occasions = OccasionLane.entries.toSet(),
        isVersatileBridge = isVersatileBridge,
    )
}
