package com.fitfolio.core.model

import kotlin.math.round

/**
 * Perceived facial skin depth extracted from CIELAB `L*` over cheek/forehead skin polygons.
 */
enum class SkinDepth {
    LIGHT,
    MEDIUM,
    DEEP,
}

/**
 * Facial skin undertone derived from CIELAB `a* / b*` warmth balance & hue angle.
 */
enum class Undertone {
    WARM,
    COOL,
    NEUTRAL,
}

/**
 * Perceived lightness contrast `|L*_skin - L*_hair_or_brow|`.
 */
enum class ValueContrast {
    LOW,
    MEDIUM,
    HIGH,
}

/**
 * Ephemeral, non-identifying facial color traits derived locally in daylight.
 * Never persists raw face images or landmark coordinates.
 */
data class FaceUndertoneProfile(
    val skinDepth: SkinDepth,
    val undertone: Undertone,
    val valueContrast: ValueContrast,
    val skinL: Double? = null,
    val skinA: Double? = null,
    val skinB: Double? = null,
    val hairL: Double? = null,
    val hueAngleDeg: Double? = null,
) {
    init {
        skinL?.let {
            require(it.isFinite() && it in 0.0..100.0) { "skinL must be in [0.0, 100.0], got $it" }
        }
        skinA?.let { require(it.isFinite()) { "skinA must be finite, got $it" } }
        skinB?.let { require(it.isFinite()) { "skinB must be finite, got $it" } }
        hairL?.let {
            require(it.isFinite() && it in 0.0..100.0) { "hairL must be in [0.0, 100.0], got $it" }
        }
        hueAngleDeg?.let { require(it.isFinite()) { "hueAngleDeg must be finite, got $it" } }
    }
}

/**
 * Maps facial [FaceUndertoneProfile] traits into bounded `[-0.8, +0.8]` modifiers across all
 * 20 [ColorBucket] entries (applied strictly to face-adjacent Tops and Outer Layers via `S_face`).
 */
object FaceColorModifierGenerator {
    const val MIN_MODIFIER: Double = -0.8
    const val MAX_MODIFIER: Double = 0.8

    private val warmDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to -0.25,
        ColorBucket.OFF_WHITE_CREAM to 0.45,
        ColorBucket.LIGHT_GRAY to -0.30,
        ColorBucket.CHARCOAL to 0.05,
        ColorBucket.BLACK to -0.10,
        ColorBucket.BEIGE_KHAKI to 0.45,
        ColorBucket.BROWN_TAN to 0.50,
        ColorBucket.NAVY to 0.15,
        ColorBucket.LIGHT_DENIM to -0.05,
        ColorBucket.MID_DENIM to 0.10,
        ColorBucket.DARK_DENIM to 0.15,
        ColorBucket.OLIVE to 0.55,
        ColorBucket.FOREST_GREEN to 0.20,
        ColorBucket.MAROON_BURGUNDY to 0.15,
        ColorBucket.RUST_TERRACOTTA to 0.55,
        ColorBucket.PASTEL_BLUE to -0.25,
        ColorBucket.DUSTY_PINK_LAVENDER to -0.20,
        ColorBucket.BRIGHT_RED_ORANGE to 0.35,
        ColorBucket.BRIGHT_YELLOW_MUSTARD to 0.40,
        ColorBucket.BRIGHT_BLUE_GREEN to -0.10,
    )

    private val coolDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to 0.45,
        ColorBucket.OFF_WHITE_CREAM to -0.15,
        ColorBucket.LIGHT_GRAY to 0.35,
        ColorBucket.CHARCOAL to 0.40,
        ColorBucket.BLACK to 0.30,
        ColorBucket.BEIGE_KHAKI to -0.30,
        ColorBucket.BROWN_TAN to -0.25,
        ColorBucket.NAVY to 0.50,
        ColorBucket.LIGHT_DENIM to 0.25,
        ColorBucket.MID_DENIM to 0.25,
        ColorBucket.DARK_DENIM to 0.30,
        ColorBucket.OLIVE to -0.25,
        ColorBucket.FOREST_GREEN to 0.35,
        ColorBucket.MAROON_BURGUNDY to 0.45,
        ColorBucket.RUST_TERRACOTTA to -0.45,
        ColorBucket.PASTEL_BLUE to 0.50,
        ColorBucket.DUSTY_PINK_LAVENDER to 0.45,
        ColorBucket.BRIGHT_RED_ORANGE to -0.20,
        ColorBucket.BRIGHT_YELLOW_MUSTARD to -0.50,
        ColorBucket.BRIGHT_BLUE_GREEN to 0.40,
    )

    private val neutralDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to 0.25,
        ColorBucket.OFF_WHITE_CREAM to 0.30,
        ColorBucket.LIGHT_GRAY to 0.15,
        ColorBucket.CHARCOAL to 0.30,
        ColorBucket.BLACK to 0.20,
        ColorBucket.BEIGE_KHAKI to 0.15,
        ColorBucket.BROWN_TAN to 0.20,
        ColorBucket.NAVY to 0.35,
        ColorBucket.LIGHT_DENIM to 0.20,
        ColorBucket.MID_DENIM to 0.25,
        ColorBucket.DARK_DENIM to 0.30,
        ColorBucket.OLIVE to 0.25,
        ColorBucket.FOREST_GREEN to 0.30,
        ColorBucket.MAROON_BURGUNDY to 0.30,
        ColorBucket.RUST_TERRACOTTA to 0.05,
        ColorBucket.PASTEL_BLUE to 0.20,
        ColorBucket.DUSTY_PINK_LAVENDER to 0.25,
        ColorBucket.BRIGHT_RED_ORANGE to 0.05,
        ColorBucket.BRIGHT_YELLOW_MUSTARD to -0.10,
        ColorBucket.BRIGHT_BLUE_GREEN to 0.20,
    )

    private val lowContrastDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to -0.10,
        ColorBucket.OFF_WHITE_CREAM to 0.15,
        ColorBucket.LIGHT_GRAY to 0.20,
        ColorBucket.CHARCOAL to -0.05,
        ColorBucket.BLACK to -0.30,
        ColorBucket.BEIGE_KHAKI to 0.20,
        ColorBucket.BROWN_TAN to 0.10,
        ColorBucket.LIGHT_DENIM to 0.15,
        ColorBucket.MID_DENIM to 0.15,
        ColorBucket.OLIVE to 0.15,
        ColorBucket.PASTEL_BLUE to 0.20,
        ColorBucket.DUSTY_PINK_LAVENDER to 0.20,
        ColorBucket.BRIGHT_RED_ORANGE to -0.25,
        ColorBucket.BRIGHT_YELLOW_MUSTARD to -0.15,
        ColorBucket.BRIGHT_BLUE_GREEN to -0.15,
    )

    private val mediumContrastDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.OFF_WHITE_CREAM to 0.10,
        ColorBucket.CHARCOAL to 0.10,
        ColorBucket.NAVY to 0.10,
        ColorBucket.MID_DENIM to 0.10,
        ColorBucket.OLIVE to 0.10,
        ColorBucket.FOREST_GREEN to 0.10,
        ColorBucket.MAROON_BURGUNDY to 0.10,
    )

    private val highContrastDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to 0.25,
        ColorBucket.LIGHT_GRAY to -0.20,
        ColorBucket.CHARCOAL to 0.20,
        ColorBucket.BLACK to 0.30,
        ColorBucket.BEIGE_KHAKI to -0.15,
        ColorBucket.NAVY to 0.20,
        ColorBucket.DARK_DENIM to 0.15,
        ColorBucket.FOREST_GREEN to 0.15,
        ColorBucket.MAROON_BURGUNDY to 0.15,
        ColorBucket.PASTEL_BLUE to -0.15,
        ColorBucket.DUSTY_PINK_LAVENDER to -0.15,
        ColorBucket.BRIGHT_RED_ORANGE to 0.15,
        ColorBucket.BRIGHT_BLUE_GREEN to 0.15,
    )

    private val lightSkinDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.LIGHT_GRAY to -0.05,
        ColorBucket.BEIGE_KHAKI to -0.10,
        ColorBucket.NAVY to 0.10,
        ColorBucket.MID_DENIM to 0.10,
        ColorBucket.FOREST_GREEN to 0.10,
        ColorBucket.MAROON_BURGUNDY to 0.10,
        ColorBucket.PASTEL_BLUE to 0.10,
        ColorBucket.DUSTY_PINK_LAVENDER to 0.10,
    )

    private val mediumSkinDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.OFF_WHITE_CREAM to 0.10,
        ColorBucket.BROWN_TAN to 0.15,
        ColorBucket.OLIVE to 0.15,
        ColorBucket.MAROON_BURGUNDY to 0.10,
        ColorBucket.RUST_TERRACOTTA to 0.15,
        ColorBucket.BRIGHT_BLUE_GREEN to 0.10,
    )

    private val deepSkinDeltas: Map<ColorBucket, Double> = mapOf(
        ColorBucket.WHITE to 0.20,
        ColorBucket.OFF_WHITE_CREAM to 0.20,
        ColorBucket.CHARCOAL to -0.10,
        ColorBucket.BROWN_TAN to -0.10,
        ColorBucket.FOREST_GREEN to 0.15,
        ColorBucket.MAROON_BURGUNDY to 0.15,
        ColorBucket.RUST_TERRACOTTA to 0.15,
        ColorBucket.PASTEL_BLUE to 0.15,
        ColorBucket.BRIGHT_RED_ORANGE to 0.20,
        ColorBucket.BRIGHT_YELLOW_MUSTARD to 0.25,
        ColorBucket.BRIGHT_BLUE_GREEN to 0.20,
    )

    /**
     * Returns an ordered map covering all 20 [ColorBucket] entries with values in `[-0.8, +0.8]`.
     */
    fun generateModifiers(profile: FaceUndertoneProfile): Map<ColorBucket, Double> {
        val baseMap = when (profile.undertone) {
            Undertone.WARM -> warmDeltas
            Undertone.COOL -> coolDeltas
            Undertone.NEUTRAL -> neutralDeltas
        }
        val contrastMap = when (profile.valueContrast) {
            ValueContrast.LOW -> lowContrastDeltas
            ValueContrast.MEDIUM -> mediumContrastDeltas
            ValueContrast.HIGH -> highContrastDeltas
        }
        val depthMap = when (profile.skinDepth) {
            SkinDepth.LIGHT -> lightSkinDeltas
            SkinDepth.MEDIUM -> mediumSkinDeltas
            SkinDepth.DEEP -> deepSkinDeltas
        }

        val result = LinkedHashMap<ColorBucket, Double>(ColorBucket.entries.size)
        for (bucket in ColorBucket.entries) {
            val raw = (baseMap[bucket] ?: 0.0) +
                (contrastMap[bucket] ?: 0.0) +
                (depthMap[bucket] ?: 0.0)
            val rounded = round(raw * 100.0) / 100.0
            result[bucket] = rounded.coerceIn(MIN_MODIFIER, MAX_MODIFIER)
        }
        return result
    }

    /**
     * Generates persistable [UserColorProfile] entries (`source = AUTO_SCAN`) for all 20 buckets.
     */
    fun generateColorProfiles(profile: FaceUndertoneProfile): List<UserColorProfile> =
        generateModifiers(profile).map { (bucket, modifier) ->
            UserColorProfile(
                colorBucket = bucket,
                faceModifier = modifier,
                source = ColorProfileSource.AUTO_SCAN,
            )
        }
}
