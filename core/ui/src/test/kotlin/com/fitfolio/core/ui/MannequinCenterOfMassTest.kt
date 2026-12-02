package com.fitfolio.core.ui

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.ValueContrast
import com.fitfolio.core.ui.components.computeOpaqueCenterX
import com.fitfolio.core.ui.components.computeOpaqueCenterXFromArgb
import com.fitfolio.core.ui.components.deriveMannequinSkinToneTint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MannequinCenterOfMassTest {

    @Test
    fun `computeOpaqueCenterX returns 0_5f for symmetric masks`() {
        val alphas = intArrayOf(
            0, 255, 255, 0,
            0, 200, 200, 0,
        )
        assertEquals(0.5f, computeOpaqueCenterX(alphas, width = 4, height = 2), 1e-4f)

        val oddSymmetric = intArrayOf(0, 0, 255, 0, 0)
        assertEquals(0.5f, computeOpaqueCenterX(oddSymmetric, width = 5, height = 1), 1e-4f)
    }

    @Test
    fun `computeOpaqueCenterX shifts left and right proportionally`() {
        val leftShifted = intArrayOf(
            255, 0, 0, 0,
            255, 0, 0, 0,
        )
        val leftCenter = computeOpaqueCenterX(leftShifted, width = 4, height = 2)
        assertTrue(leftCenter < 0.5f, "Expected leftCenter < 0.5f, got $leftCenter")
        assertEquals(0.125f, leftCenter, 1e-4f)

        val rightShifted = intArrayOf(
            0, 0, 0, 255,
            0, 0, 0, 255,
        )
        val rightCenter = computeOpaqueCenterX(rightShifted, width = 4, height = 2)
        assertTrue(rightCenter > 0.5f, "Expected rightCenter > 0.5f, got $rightCenter")
        assertEquals(0.875f, rightCenter, 1e-4f)
    }

    @Test
    fun `computeOpaqueCenterX defaults to 0_5f when opaque count is zero or dims invalid`() {
        assertEquals(0.5f, computeOpaqueCenterX(intArrayOf(0, 10, 20, 5), width = 4, height = 1), 1e-4f)
        assertEquals(0.5f, computeOpaqueCenterX(intArrayOf(), width = 0, height = 0), 1e-4f)
        assertEquals(0.5f, computeOpaqueCenterX(intArrayOf(255, 255), width = -2, height = 1), 1e-4f)
    }

    @Test
    fun `computeOpaqueCenterXFromArgb extracts alpha channel accurately`() {
        val transparent = 0x00FFFFFF
        val thresholded = 0x10FF0000 // alpha = 16 <= 20
        val opaque = 0xFF223344.toInt()

        val symmetricArgb = intArrayOf(transparent, opaque, opaque, transparent)
        assertEquals(0.5f, computeOpaqueCenterXFromArgb(symmetricArgb, width = 4, height = 1), 1e-4f)

        val leftArgb = intArrayOf(opaque, thresholded, transparent, transparent)
        val leftX = computeOpaqueCenterXFromArgb(leftArgb, width = 4, height = 1)
        assertEquals(0.125f, leftX, 1e-4f)

        val rightArgb = intArrayOf(transparent, thresholded, transparent, opaque)
        val rightX = computeOpaqueCenterXFromArgb(rightArgb, width = 4, height = 1)
        assertEquals(0.875f, rightX, 1e-4f)

        val emptyArgb = intArrayOf(transparent, thresholded, transparent, transparent)
        assertEquals(0.5f, computeOpaqueCenterXFromArgb(emptyArgb, width = 4, height = 1), 1e-4f)
    }

    @Test
    fun `deriveMannequinSkinToneTint handles empty and profiled inputs`() {
        assertNull(deriveMannequinSkinToneTint(emptyList()))
        assertNull(deriveMannequinSkinToneTint(null as FaceUndertoneProfile?))

        val warmProfiles = listOf(
            UserColorProfile(ColorBucket.RUST_TERRACOTTA, faceModifier = 0.6),
            UserColorProfile(ColorBucket.BROWN_TAN, faceModifier = 0.5),
            UserColorProfile(ColorBucket.PASTEL_BLUE, faceModifier = -0.3),
        )
        assertNotNull(deriveMannequinSkinToneTint(warmProfiles))

        val faceProfile = FaceUndertoneProfile(
            skinDepth = SkinDepth.MEDIUM,
            undertone = Undertone.WARM,
            valueContrast = ValueContrast.MEDIUM,
        )
        assertNotNull(deriveMannequinSkinToneTint(faceProfile))
    }
}
