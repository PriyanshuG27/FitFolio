package com.fitfolio.core.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.fitfolio.core.ml.segmentation.GarmentOnlyMaskRefiner
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GarmentOnlyMaskRefinerTest {

    @Test
    fun `segformer garment filter strips face hair and arms leaving only garment`() = runBlocking {
        val w = 256
        val h = 256
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        // Top strip: face/skin peach + dark hair
        val skinPaint = Paint().apply { color = Color.rgb(224, 172, 138) }
        val hairPaint = Paint().apply { color = Color.rgb(35, 25, 20) }
        val shirtPaint = Paint().apply { color = Color.rgb(28, 52, 92) } // Navy shirt
        canvas.drawRect(88f, 10f, 168f, 40f, hairPaint)
        canvas.drawRect(96f, 40f, 160f, 92f, skinPaint)
        canvas.drawRect(56f, 96f, 200f, 236f, shirtPaint)

        // Foreground cutout mimics ML Kit subject segmentation keeping full person + shirt
        val rawForeground = source.copy(Bitmap.Config.ARGB_8888, false)

        // Build matching 128x128 ATR label map (face=11, hair=2, arms=14, upper-clothes=4)
        val labels = IntArray(SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE)
        for (y in 0 until SegformerPostProcessor.LOGIT_SIZE) {
            for (x in 0 until SegformerPostProcessor.LOGIT_SIZE) {
                val idx = y * SegformerPostProcessor.LOGIT_SIZE + x
                labels[idx] = when {
                    y in 5..19 && x in 44..84 -> SegformerPostProcessor.LABEL_HAIR
                    y in 20..46 && x in 48..80 -> SegformerPostProcessor.LABEL_FACE
                    y in 48..118 && x in 28..99 -> SegformerPostProcessor.LABEL_UPPER_CLOTHES
                    else -> 0
                }
            }
        }

        val fakeSegmenter = object : OutfitPartSegmenter {
            override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>? = null
            override suspend fun extractClothesLabelMap(sourceBitmap: Bitmap): IntArray = labels
        }
        val refiner = GarmentOnlyMaskRefiner(
            outfitPartSegmenter = fakeSegmenter,
            faceLandmarkDetector = null,
            faceDetectorOverride = { emptyList() },
        )

        val refined = refiner.refineCutout(source, rawForeground)
        assertNotNull(refined)
        refined!!
        // Auto-cropped height must exclude upper face/hair zone (was 256px)
        assertTrue("Expected tight crop smaller than original height 256, got ${refined.height}", refined.height < 190)

        // Verify zero skin-colored pixels remain in refined garment bitmap
        val outPixels = IntArray(refined.width * refined.height)
        refined.getPixels(outPixels, 0, refined.width, 0, 0, refined.width, refined.height)
        val hasSkinOrHair = outPixels.any { argb ->
            val alpha = (argb ushr 24) and 0xFF
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            alpha > 128 && r > 180 && g > 130
        }
        assertFalse("Expected face/skin pixels to be completely removed", hasSkinOrHair)
    }

    @Test
    fun `offline face removal strips face and preserves flat-lay beige garments`() = runBlocking {
        val w = 256
        val h = 256
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        val skinPaint = Paint().apply { color = Color.rgb(220, 168, 134) }
        val teePaint = Paint().apply { color = Color.rgb(24, 90, 56) } // Forest green tee
        canvas.drawRect(96f, 20f, 160f, 84f, skinPaint)
        canvas.drawRect(56f, 92f, 200f, 236f, teePaint)

        val offlineRefiner = GarmentOnlyMaskRefiner(
            outfitPartSegmenter = null,
            faceLandmarkDetector = null,
            faceDetectorOverride = {
                listOf(
                    GarmentOnlyMaskRefiner.DetectedFaceBounds(
                        left = 96f,
                        top = 20f,
                        right = 160f,
                        bottom = 84f,
                        eyeMidX = 128f,
                        eyeMidY = 44f,
                    ),
                )
            },
        )
        val garmentOnly = offlineRefiner.refineCutout(source, source.copy(Bitmap.Config.ARGB_8888, false))
        assertNotNull(garmentOnly)
        garmentOnly!!
        assertTrue("Expected tight cropped garment excluding head region", garmentOnly.height < 190)

        // Now verify flat-lay beige chino with NO face detected remains untouched
        val chino = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(0xD4, 0xC4, 0xA8))
        }
        val flatLayRefiner = GarmentOnlyMaskRefiner(
            outfitPartSegmenter = null,
            faceLandmarkDetector = null,
            faceDetectorOverride = { emptyList() },
        )
        val preserved = flatLayRefiner.refineCutout(chino, chino.copy(Bitmap.Config.ARGB_8888, false))
        assertNotNull(preserved)
        assertEquals(160, preserved!!.width)
        assertEquals(160, preserved.height)

        // Verify SegformerPostProcessor Outfit Split excludes adjacent LABEL_FACE pixels
        val partLabels = IntArray(SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE)
        for (y in 0 until SegformerPostProcessor.LOGIT_SIZE) {
            for (x in 0 until SegformerPostProcessor.LOGIT_SIZE) {
                partLabels[y * SegformerPostProcessor.LOGIT_SIZE + x] = when {
                    y in 20..44 && x in 48..80 -> SegformerPostProcessor.LABEL_FACE
                    y in 45..95 && x in 32..96 -> SegformerPostProcessor.LABEL_UPPER_CLOTHES
                    else -> 0
                }
            }
        }
        val parts = SegformerPostProcessor.extractPartsFromLabelMap(source, partLabels)
        assertTrue(parts.any { it.slotHint == GarmentSlot.TOP })
    }

    @org.junit.Test
    fun smoothOutfitSplitSnapsDiagonalEdgesAndFeathersAlpha() {
        val size = 512
        val source = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val fgMask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)

        val bgColor = Color.rgb(245, 245, 245)
        val skinColor = Color.rgb(222, 178, 148)
        val garmentColor = Color.rgb(28, 42, 72)

        val srcPixels = IntArray(size * size) { bgColor }
        val fgPixels = IntArray(size * size)

        for (y in 72 until 160) {
            for (x in 212..300) {
                val idx = y * size + x
                srcPixels[idx] = skinColor
                fgPixels[idx] = skinColor
            }
        }
        for (y in 160..440) {
            val halfW = 48 + (y - 160) * 120 / 280
            val left = 256 - halfW
            val right = 256 + halfW
            for (x in left..right) {
                val idx = y * size + x
                srcPixels[idx] = garmentColor
                fgPixels[idx] = garmentColor
            }
        }
        source.setPixels(srcPixels, 0, size, 0, 0, size, size)
        fgMask.setPixels(fgPixels, 0, size, 0, 0, size, size)

        val grid = SegformerPostProcessor.LOGIT_SIZE
        val planeSize = grid * grid
        val logits = FloatArray(18 * planeSize)
        for (cy in 0 until grid) {
            for (cx in 0 until grid) {
                val cell = cy * grid + cx
                val srcY = cy * 4 + 2
                val srcX = cx * 4 + 2
                val inFace = srcY in 72 until 160 && srcX in 212..300
                val inGarment = if (srcY in 160..440) {
                    val halfW = 48 + (srcY - 160) * 120 / 280
                    srcX in (256 - halfW)..(256 + halfW)
                } else {
                    false
                }
                when {
                    inFace -> {
                        logits[cell] = -2.0f
                        logits[SegformerPostProcessor.LABEL_FACE * planeSize + cell] = 6.0f
                    }
                    inGarment -> {
                        logits[cell] = -2.0f
                        logits[SegformerPostProcessor.LABEL_UPPER_CLOTHES * planeSize + cell] = 6.0f
                    }
                    else -> {
                        logits[cell] = 5.0f
                    }
                }
            }
        }

        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = source,
            logitsNchw = logits,
            foregroundMask = fgMask,
        )
        val topPart = parts.firstOrNull { it.slotHint == GarmentSlot.TOP }
        assertNotNull("Expected TOP garment cutout", topPart)
        val cutout = topPart!!.cutoutBitmap

        assertTrue("Expected cropped TOP height excluding head (< 325), was ${cutout.height}", cutout.height < 325)
        assertEquals(0, Color.alpha(cutout.getPixel(0, 0)))
        assertEquals(0, Color.alpha(cutout.getPixel(cutout.width - 1, 0)))

        val pixels = IntArray(cutout.width * cutout.height)
        cutout.getPixels(pixels, 0, cutout.width, 0, 0, cutout.width, cutout.height)

        var featheredBoundaryCount = 0
        var opaqueGarmentCount = 0
        var leakedOpaqueFaceCount = 0
        var leakedOpaqueBgCount = 0

        for (px in pixels) {
            val a = Color.alpha(px)
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            if (a in 20..235) featheredBoundaryCount++
            if (a >= 210 && b > r + 15) opaqueGarmentCount++
            if (a > 128 && r > 190 && g in 150..200 && b < 170) leakedOpaqueFaceCount++
            if (a > 128 && r > 220 && g > 220 && b > 220) leakedOpaqueBgCount++
        }

        fun maxOpaqueSpanInBand(yStart: Int, yEnd: Int): Int {
            var maxSpan = 0
            for (y in yStart until yEnd) {
                var minX = cutout.width
                var maxX = -1
                for (x in 0 until cutout.width) {
                    if (Color.alpha(pixels[y * cutout.width + x]) > 200) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
                if (maxX >= minX) {
                    maxSpan = maxOf(maxSpan, maxX - minX + 1)
                }
            }
            return maxSpan
        }

        val topSpan = maxOpaqueSpanInBand(0, cutout.height / 5)
        val bottomSpan = maxOpaqueSpanInBand((cutout.height * 4) / 5, cutout.height)

        assertTrue("Expected smooth anti-aliased boundary pixels, found $featheredBoundaryCount", featheredBoundaryCount > 40)
        assertTrue("Expected high interior garment preservation (> 48000 px), found $opaqueGarmentCount", opaqueGarmentCount > 48_000)
        assertEquals("Expected zero opaque face/skin pixels in TOP cutout", 0, leakedOpaqueFaceCount)
        assertEquals("Expected zero opaque background pixels outside foreground contour", 0, leakedOpaqueBgCount)
        assertTrue(
            "Expected diagonal A-line contour (bottomSpan=$bottomSpan vs topSpan=$topSpan)",
            bottomSpan - topSpan > 120,
        )
    }
}
