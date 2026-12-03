package com.fitfolio.core.ui

import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.ui.components.analyzeCutoutFitFromAlpha
import com.fitfolio.core.ui.components.analyzeCutoutFitFromArgb
import com.fitfolio.core.ui.components.evaluateRotationVariantFromAlpha
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class CutoutMannequinFitterTest {

    @Test
    fun `upright symmetrical tee keeps 0 degree recommendation and zero horizontal nudge`() {
        val w = 48
        val h = 48
        val alphas = IntArray(w * h)
        // Symmetrical T-shirt silhouette centered horizontally at 0.5
        for (y in 4..42) {
            for (x in 14..33) {
                alphas[y * w + x] = 255
            }
        }
        for (y in 4..18) {
            for (x in 8..39) {
                alphas[y * w + x] = 255
            }
        }

        val result = analyzeCutoutFitFromAlpha(alphas, w, h, GarmentSlot.TOP, boxAspect = 1f)
        assertEquals(0f, result.bestRotationDegrees, 0.01f)
        assertTrue(result.variants.count { it.isRecommended } == 1)
        assertEquals(0f, result.bestVariant.autoOffsetX, 0.02f)
        assertTrue(result.bestVariant.autoOffsetY < 0.02f)
    }

    @Test
    fun `diagonal sneaker alpha mask receives non-zero corrective rotation and levels sole`() {
        val w = 48
        val h = 48
        val alphas = IntArray(w * h)
        // Draw rectangular sneaker rotated +20 deg inside bitmap
        val rad = Math.toRadians(22.0)
        val c = cos(rad)
        val s = sin(rad)
        for (py in -5..5) {
            for (px in -16..16) {
                val gx = (24 + px * c - py * s).toInt()
                val gy = (26 + px * s + py * c).toInt()
                if (gx in 0 until w && gy in 0 until h) {
                    alphas[gy * w + gx] = 255
                }
            }
        }

        val result = analyzeCutoutFitFromAlpha(alphas, w, h, GarmentSlot.FOOTWEAR, boxAspect = 1.6f)
        assertTrue(
            result.bestRotationDegrees <= -12f,
            "Expected +22 deg diagonal footwear to recommend counter-rotation <= -12 deg, got ${result.bestRotationDegrees}",
        )
        assertTrue(
            result.bestVariant.autoOffsetY > 0.08f,
            "Expected bottom-padded footwear to shift downward (+Y) onto mannequin sole, got ${result.bestVariant.autoOffsetY}",
        )
    }

    @Test
    fun `tilted shirt alpha mask picks corrective counter-rotation toward vertical alignment`() {
        val w = 48
        val h = 48
        val alphas = IntArray(w * h)
        // Draw T-shape tilted -11 deg counter-clockwise; corrective rotation should be +8..+12 deg
        val rad = Math.toRadians(-11.0)
        val c = cos(rad)
        val s = sin(rad)
        for (py in -16..16) {
            val halfW = if (py < -6) 15 else 9
            for (px in -halfW..halfW) {
                val gx = (24 + px * c - py * s).toInt()
                val gy = (24 + px * s + py * c).toInt()
                if (gx in 0 until w && gy in 0 until h) {
                    alphas[gy * w + gx] = 255
                }
            }
        }

        val result = analyzeCutoutFitFromAlpha(alphas, w, h, GarmentSlot.TOP, boxAspect = 0.85f)
        assertTrue(
            result.bestRotationDegrees >= 6f,
            "Expected -11 deg tilted top to recommend clockwise straightening >= +6 deg, got ${result.bestRotationDegrees}",
        )
    }

    @Test
    fun `left-shifted padded pullover computes positive spine alignment shift and boosts scale`() {
        val w = 48
        val h = 48
        val argb = IntArray(w * h)
        val opaque = 0xFFE5DCCB.toInt()
        // Shirt occupies only left-upper corner (x=4..22, y=10..34)
        for (y in 10..34) {
            for (x in 4..22) {
                argb[y * w + x] = opaque
            }
        }

        val result = analyzeCutoutFitFromArgb(argb, w, h, GarmentSlot.TOP, boxAspect = 0.9f)
        assertTrue(
            result.bestVariant.autoOffsetX > 0.08f,
            "Expected positive autoOffsetX to pull left-padded cutout onto spine, got ${result.bestVariant.autoOffsetX}",
        )
        assertTrue(
            result.bestVariant.autoScale > 1.02f,
            "Expected trim autoScale boost > 1.02f for heavily padded cutout, got ${result.bestVariant.autoScale}",
        )
        val zeroCheck = evaluateRotationVariantFromAlpha(
            alphas = IntArray(w * h) { if (argb[it] != 0) 255 else 0 },
            width = w,
            height = h,
            slot = GarmentSlot.TOP,
            rotationDegrees = 0f,
            boxAspect = 0.9f,
        )
        assertTrue(zeroCheck.spineCenterX in 0f..1f)
    }

    @Test
    fun `one piece and accessory slots evaluate cleanly with bounded fit adjustments`() {
        val w = 48
        val h = 64
        val dressAlphas = IntArray(w * h)
        // Symmetrical full-length A-line dress silhouette
        for (y in 4..58) {
            val halfW = if (y < 24) 8 else 12
            for (x in (24 - halfW)..(23 + halfW)) {
                dressAlphas[y * w + x] = 255
            }
        }
        val dressFit = analyzeCutoutFitFromAlpha(dressAlphas, w, h, GarmentSlot.ONE_PIECE, boxAspect = 0.72f)
        assertEquals(0f, dressFit.bestRotationDegrees, 0.01f)
        assertTrue(dressFit.bestVariant.autoScale in 0.75f..1.45f)
        assertTrue(abs(dressFit.bestVariant.autoOffsetX) <= 0.25f)

        val accAlphas = IntArray(32 * 32)
        for (y in 8..23) {
            for (x in 10..21) {
                accAlphas[y * 32 + x] = 255
            }
        }
        val accFit = analyzeCutoutFitFromAlpha(accAlphas, 32, 32, GarmentSlot.ACCESSORY, boxAspect = 1.0f)
        assertEquals(0f, accFit.bestRotationDegrees, 0.01f)
        assertTrue(accFit.bestVariant.spineCenterX in 0f..1f)
        assertTrue(accFit.bestVariant.autoScale in 0.75f..1.45f)
    }
}
