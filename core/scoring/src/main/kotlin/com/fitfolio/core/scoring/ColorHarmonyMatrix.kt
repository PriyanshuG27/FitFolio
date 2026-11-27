package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorGroup

/**
 * Full 20x20 symmetric perceptual color compatibility lookup in `[-1.0, +1.0]`.
 * Matches `phase0_smoke_test/scorer.py` (`build_color_matrix`) 1:1 and stores entries
 * in a flat `DoubleArray(400)` for O(1), zero-allocation hot-path lookups.
 */
object ColorHarmonyMatrix {
    private const val SIZE = 20
    private val matrix: DoubleArray = buildMatrix()

    /** Returns color harmony score in `[-1.0, +1.0]` for any pair of [ColorBucket]s. */
    fun score(first: ColorBucket, second: ColorBucket): Double =
        matrix[first.ordinal * SIZE + second.ordinal]

    private fun buildMatrix(): DoubleArray {
        val values = DoubleArray(SIZE * SIZE)
        val explicitPairs = buildExplicitPairs()
        val colors = ColorBucket.entries

        for (i in 0 until SIZE) {
            val c1 = colors[i]
            for (j in 0 until SIZE) {
                val c2 = colors[j]
                val s = when {
                    c1 == c2 -> when {
                        c1 == ColorBucket.BLACK -> 0.85
                        c1.group == ColorGroup.CORE_NEUTRAL ->
                            if (c1 == ColorBucket.NAVY || c1 == ColorBucket.CHARCOAL || c1 == ColorBucket.WHITE) 0.65 else 0.5
                        c1.group == ColorGroup.DENIM_NEUTRAL -> -0.5
                        else -> -0.3
                    }
                    else -> {
                        val key = pairIndex(c1, c2)
                        val explicit = explicitPairs[key]
                        when {
                            explicit != null -> explicit
                            c1.isNeutral && c2.isNeutral -> 0.65
                            (c1.isNeutral && c2.isMutedAccent) || (c2.isNeutral && c1.isMutedAccent) -> 0.65
                            (c1.isNeutral && c2.isStatementAccent) || (c2.isNeutral && c1.isStatementAccent) ->
                                if (isHighContrastNeutral(c1) || isHighContrastNeutral(c2)) 0.55 else 0.15
                            c1.isStatementAccent || c2.isStatementAccent -> -0.75
                            else -> -0.25
                        }
                    }
                }
                values[i * SIZE + j] = s
            }
        }
        return values
    }

    private fun isHighContrastNeutral(c: ColorBucket): Boolean =
        c == ColorBucket.WHITE ||
            c == ColorBucket.BLACK ||
            c == ColorBucket.CHARCOAL ||
            c == ColorBucket.DARK_DENIM

    private fun pairIndex(a: ColorBucket, b: ColorBucket): Int {
        val o1 = a.ordinal
        val o2 = b.ordinal
        return if (o1 < o2) o1 * SIZE + o2 else o2 * SIZE + o1
    }

    private fun buildExplicitPairs(): Map<Int, Double> {
        val map = HashMap<Int, Double>(64)
        fun put(a: ColorBucket, b: ColorBucket, score: Double) {
            map[pairIndex(a, b)] = score
        }

        // High-confidence anchors & harmonious pairings
        put(ColorBucket.NAVY, ColorBucket.BEIGE_KHAKI, 1.0)
        put(ColorBucket.NAVY, ColorBucket.WHITE, 1.0)
        put(ColorBucket.NAVY, ColorBucket.OFF_WHITE_CREAM, 0.95)
        put(ColorBucket.NAVY, ColorBucket.LIGHT_GRAY, 0.85)
        put(ColorBucket.NAVY, ColorBucket.BROWN_TAN, 0.85)
        put(ColorBucket.NAVY, ColorBucket.OLIVE, 0.8)
        put(ColorBucket.NAVY, ColorBucket.PASTEL_BLUE, 0.8)
        put(ColorBucket.NAVY, ColorBucket.MAROON_BURGUNDY, 0.75)
        put(ColorBucket.NAVY, ColorBucket.RUST_TERRACOTTA, 0.7)

        put(ColorBucket.WHITE, ColorBucket.DARK_DENIM, 1.0)
        put(ColorBucket.WHITE, ColorBucket.MID_DENIM, 0.9)
        put(ColorBucket.WHITE, ColorBucket.LIGHT_DENIM, 0.85)
        put(ColorBucket.WHITE, ColorBucket.BLACK, 0.95)
        put(ColorBucket.WHITE, ColorBucket.CHARCOAL, 0.9)
        put(ColorBucket.WHITE, ColorBucket.OLIVE, 0.9)
        put(ColorBucket.WHITE, ColorBucket.BEIGE_KHAKI, 0.9)

        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.OLIVE, 0.95)
        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.BROWN_TAN, 0.95)
        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.DARK_DENIM, 0.95)
        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.FOREST_GREEN, 0.9)
        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.MAROON_BURGUNDY, 0.85)
        put(ColorBucket.OFF_WHITE_CREAM, ColorBucket.RUST_TERRACOTTA, 0.85)

        put(ColorBucket.OLIVE, ColorBucket.BLACK, 0.9)
        put(ColorBucket.OLIVE, ColorBucket.BEIGE_KHAKI, 0.9)
        put(ColorBucket.OLIVE, ColorBucket.BROWN_TAN, 0.85)
        put(ColorBucket.OLIVE, ColorBucket.DARK_DENIM, 0.85)
        put(ColorBucket.OLIVE, ColorBucket.CHARCOAL, 0.85)

        put(ColorBucket.FOREST_GREEN, ColorBucket.BEIGE_KHAKI, 0.9)
        put(ColorBucket.FOREST_GREEN, ColorBucket.BROWN_TAN, 0.85)
        put(ColorBucket.FOREST_GREEN, ColorBucket.DARK_DENIM, 0.85)

        put(ColorBucket.PASTEL_BLUE, ColorBucket.BEIGE_KHAKI, 0.9)
        put(ColorBucket.PASTEL_BLUE, ColorBucket.CHARCOAL, 0.85)
        put(ColorBucket.PASTEL_BLUE, ColorBucket.DARK_DENIM, 0.8)
        put(ColorBucket.PASTEL_BLUE, ColorBucket.BROWN_TAN, 0.8)

        put(ColorBucket.MAROON_BURGUNDY, ColorBucket.CHARCOAL, 0.85)
        put(ColorBucket.MAROON_BURGUNDY, ColorBucket.BEIGE_KHAKI, 0.85)
        put(ColorBucket.MAROON_BURGUNDY, ColorBucket.LIGHT_GRAY, 0.8)

        put(ColorBucket.BLACK, ColorBucket.CHARCOAL, 0.65)
        put(ColorBucket.BLACK, ColorBucket.LIGHT_GRAY, 0.85)
        put(ColorBucket.BLACK, ColorBucket.BEIGE_KHAKI, 0.8)
        put(ColorBucket.BLACK, ColorBucket.DARK_DENIM, 0.65)
        put(ColorBucket.BLACK, ColorBucket.LIGHT_DENIM, 0.85)

        // Clashes, brown-knit vs black-pants neutrality, & muddy dark-on-dark pairings
        put(ColorBucket.BLACK, ColorBucket.NAVY, -0.6)
        put(ColorBucket.BLACK, ColorBucket.BROWN_TAN, 0.4)
        put(ColorBucket.CHARCOAL, ColorBucket.NAVY, -0.25)
        put(ColorBucket.OLIVE, ColorBucket.FOREST_GREEN, -0.45)
        put(ColorBucket.MAROON_BURGUNDY, ColorBucket.RUST_TERRACOTTA, -0.5)
        put(ColorBucket.BRIGHT_RED_ORANGE, ColorBucket.BRIGHT_BLUE_GREEN, -0.85)
        put(ColorBucket.BRIGHT_RED_ORANGE, ColorBucket.BRIGHT_YELLOW_MUSTARD, -0.8)
        put(ColorBucket.BRIGHT_YELLOW_MUSTARD, ColorBucket.BRIGHT_BLUE_GREEN, -0.8)
        put(ColorBucket.BRIGHT_RED_ORANGE, ColorBucket.MAROON_BURGUNDY, -0.7)
        put(ColorBucket.BRIGHT_RED_ORANGE, ColorBucket.DUSTY_PINK_LAVENDER, -0.6)
        put(ColorBucket.BRIGHT_YELLOW_MUSTARD, ColorBucket.BEIGE_KHAKI, -0.35)

        return map
    }
}
