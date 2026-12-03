package com.fitfolio.core.model

import kotlin.math.abs

/**
 * Wardrobe slot occupied by a garment in either `(Top, Bottom, Footwear, Layer?, Accessory?)`
 * or `(OnePiece, Footwear, Layer?, Accessory?)`.
 */
enum class GarmentSlot {
    TOP,
    BOTTOM,
    LAYER,
    FOOTWEAR,
    ONE_PIECE,
    ACCESSORY,
}

/**
 * Broad grouping of the 20-color perceptual fashion vocabulary.
 */
enum class ColorGroup {
    CORE_NEUTRAL,
    DENIM_NEUTRAL,
    MUTED_ACCENT,
    STATEMENT_ACCENT,
}

/**
 * Perceived garment lightness tier ordered from darkest (0) to lightest (2).
 */
enum class LightnessTier(val rank: Int) {
    DARK(0),
    MID(1),
    LIGHT(2),
}

/**
 * 20-Color Fashion Vocabulary used for CIELAB color snapping and 20x20 harmony scoring.
 */
enum class ColorBucket(
    val group: ColorGroup,
    val defaultLightness: LightnessTier,
    val argbHex: Long,
) {
    // Core Neutrals (8)
    WHITE(ColorGroup.CORE_NEUTRAL, LightnessTier.LIGHT, 0xFFFFFFFFL),
    OFF_WHITE_CREAM(ColorGroup.CORE_NEUTRAL, LightnessTier.LIGHT, 0xFFF5F1E6L),
    LIGHT_GRAY(ColorGroup.CORE_NEUTRAL, LightnessTier.MID, 0xFFC8CCD0L),
    CHARCOAL(ColorGroup.CORE_NEUTRAL, LightnessTier.DARK, 0xFF36393FL),
    BLACK(ColorGroup.CORE_NEUTRAL, LightnessTier.DARK, 0xFF141414L),
    BEIGE_KHAKI(ColorGroup.CORE_NEUTRAL, LightnessTier.LIGHT, 0xFFD4C4A8L),
    BROWN_TAN(ColorGroup.CORE_NEUTRAL, LightnessTier.MID, 0xFF8B5A2BL),
    NAVY(ColorGroup.CORE_NEUTRAL, LightnessTier.DARK, 0xFF1B2A4AL),

    // Denim Neutrals (3)
    LIGHT_DENIM(ColorGroup.DENIM_NEUTRAL, LightnessTier.LIGHT, 0xFF7FA6C9L),
    MID_DENIM(ColorGroup.DENIM_NEUTRAL, LightnessTier.MID, 0xFF426A93L),
    DARK_DENIM(ColorGroup.DENIM_NEUTRAL, LightnessTier.DARK, 0xFF1F3048L),

    // Muted Earth & Everyday Accents (6)
    OLIVE(ColorGroup.MUTED_ACCENT, LightnessTier.MID, 0xFF556B2FL),
    FOREST_GREEN(ColorGroup.MUTED_ACCENT, LightnessTier.DARK, 0xFF224C34L),
    MAROON_BURGUNDY(ColorGroup.MUTED_ACCENT, LightnessTier.DARK, 0xFF6B1D2FL),
    RUST_TERRACOTTA(ColorGroup.MUTED_ACCENT, LightnessTier.MID, 0xFFB85435L),
    PASTEL_BLUE(ColorGroup.MUTED_ACCENT, LightnessTier.LIGHT, 0xFF9AC5E5L),
    DUSTY_PINK_LAVENDER(ColorGroup.MUTED_ACCENT, LightnessTier.LIGHT, 0xFFC79CA8L),

    // High-Saturation / Statement Accents (3)
    BRIGHT_RED_ORANGE(ColorGroup.STATEMENT_ACCENT, LightnessTier.MID, 0xFFE6482EL),
    BRIGHT_YELLOW_MUSTARD(ColorGroup.STATEMENT_ACCENT, LightnessTier.LIGHT, 0xFFE5B12AL),
    BRIGHT_BLUE_GREEN(ColorGroup.STATEMENT_ACCENT, LightnessTier.MID, 0xFF009B9EL);

    val isCoreNeutral: Boolean
        get() = group == ColorGroup.CORE_NEUTRAL

    val isDenim: Boolean
        get() = group == ColorGroup.DENIM_NEUTRAL

    val isNeutral: Boolean
        get() = group == ColorGroup.CORE_NEUTRAL || group == ColorGroup.DENIM_NEUTRAL

    val isMutedAccent: Boolean
        get() = group == ColorGroup.MUTED_ACCENT

    val isStatementAccent: Boolean
        get() = group == ColorGroup.STATEMENT_ACCENT

    val isBroadNeutralFootwear: Boolean
        get() = this == WHITE ||
            this == OFF_WHITE_CREAM ||
            this == BLACK ||
            this == CHARCOAL ||
            this == LIGHT_GRAY
}

/**
 * Silhouette / garment cut classification.
 */
enum class GarmentFit {
    SLIM,
    REGULAR,
    RELAXED_OVERSIZED,
    ATHLETIC,
}

/**
 * Visual pattern intensity.
 */
enum class GarmentPattern {
    SOLID,
    SUBTLE,
    BUSY,
}

/**
 * Thermal insulation tier ordered from lightest (0) to heaviest (2).
 */
enum class WarmthTier(val rank: Int) {
    LIGHT(0),
    MID(1),
    HEAVY(2),
}

/**
 * Fabric family used for compatibility and clash detection.
 */
enum class FabricClass(val isStructuredFormal: Boolean) {
    COTTON_KNIT(false),
    DENIM(false),
    CHINO_TWILL(false),
    OXFORD_POPLIN(true),
    FLEECE(false),
    POLY_ATHLETIC(false),
    LEATHER_SUEDE(false),
    CANVAS(false),
    WOOL(true),
    LEATHER_DRESS(true),
}

/**
 * The 5 grounded daily occasion lanes with bitmask flags matching Room storage.
 */
enum class OccasionLane(val bit: Int, val displayName: String) {
    GYM(1, "Gym"),
    REGULAR(2, "Regular"),
    COLLEGE(4, "College"),
    OUTING(8, "Friends Outings"),
    DATE(16, "Dates");

    companion object {
        fun toBitmask(lanes: Iterable<OccasionLane>): Int {
            var mask = 0
            for (lane in lanes) {
                mask = mask or lane.bit
            }
            return mask
        }

        fun fromBitmask(bitmask: Int): Set<OccasionLane> {
            if (bitmask == 0) return emptySet()
            val result = LinkedHashSet<OccasionLane>(entries.size)
            for (lane in entries) {
                if ((bitmask and lane.bit) != 0) {
                    result.add(lane)
                }
            }
            return result
        }

        fun fromWireName(raw: String): OccasionLane {
            val normalized = raw.trim().uppercase()
            return when (normalized) {
                "GYM" -> GYM
                "REGULAR" -> REGULAR
                "COLLEGE" -> COLLEGE
                "OUTING", "FRIENDS OUTINGS", "FRIENDS_OUTINGS" -> OUTING
                "DATE", "DATES" -> DATE
                else -> valueOf(normalized)
            }
        }
    }
}

/**
 * User feedback action recorded in outfit logs.
 */
enum class OutfitAction {
    WORE,
    SWAPPED,
    REJECTED,
    RATED,
}

/**
 * 4-level explicit outfit rating preset mapped to bandit reward in [-1.0, 1.0].
 */
enum class OutfitRatingLevel(val label: String, val reward: Double) {
    PASS("Pass", -0.80),
    MEH("Meh", -0.25),
    GOOD("Good", 0.45),
    LOVE("Love", 0.90);

    companion object {
        fun fromReward(value: Double?): OutfitRatingLevel? {
            if (value == null || !value.isFinite()) return null
            return entries.firstOrNull { abs(it.reward - value) <= 1e-4 }
        }
    }
}

/**
 * Origin of a color entry in [UserColorProfile].
 */
enum class ColorProfileSource {
    AUTO_SCAN,
    USER_OVERRIDE,
}

/**
 * Stage 1 hard veto identifiers matching Phase 0 string codes 1:1.
 */
enum class VetoReason(val code: String) {
    COOLDOWN("cooldown"),
    LANE_LOCK("lane_lock"),
    PERMANENT_PAIR_VETO("permanent_pair_veto"),
    FORMALITY_BAND("formality_band"),
    PATTERN_CLASH("pattern_clash"),
    DOUBLE_DENIM_LOW_CONTRAST("double_denim_low_contrast"),
    FABRIC_CLASH("fabric_clash"),
    WEATHER_TOO_WARM_FOR_HEAVY_LAYER("weather_too_warm_for_heavy_layer"),
    WEATHER_REQUIRES_WARM_LAYER("weather_requires_warm_layer"),
    RAIN_SENSITIVE_FOOTWEAR("rain_sensitive_footwear"),
    BULKY_HOODIE_LAYER("bulky_hoodie_layer"),
}

/**
 * Scoring evaluation mode:
 * - [RULES_ONLY]: Exact deterministic Phase 0 `S_rules` scoring (1:1 parity with `scorer.py`).
 * - [HYBRID_TASTE]: Full ensemble combining `S_rules`, `S_personal`, optional `S_neural`, and UCB1 novelty.
 */
enum class ScoringMode {
    RULES_ONLY,
    HYBRID_TASTE,
}
