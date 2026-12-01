package com.fitfolio.core.ml

import android.graphics.Bitmap
import android.graphics.Color
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.vision.FashionSigLipPreprocessor
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FashionPromptClassifierAndPreprocessorTest {

    private fun resolveAppAssetsDir(): File {
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (File(candidate, FashionPromptClassifier.BIN_ASSET_NAME).isFile &&
                File(candidate, FashionPromptClassifier.MANIFEST_ASSET_NAME).isFile
            ) {
                return candidate
            }
            cursor = cursor.parentFile
        }
        error("Could not locate app/src/main/assets from ${System.getProperty("user.dir")}")
    }

    @Test
    fun `realFfp2AssetsLoadAndClassifyAlignedEmbeddingsAccurately`() {
        val assetsDir = resolveAppAssetsDir()
        val classifier = FashionPromptClassifier { name ->
            File(assetsDir, name).inputStream()
        }
        val bank = classifier.ensureLoaded()
        assertEquals(144, bank.numPrompts)
        assertEquals(768, bank.dim)
        assertEquals(30, bank.subcategoryLabels.size)
        assertEquals(3, bank.patternLabels.size)
        assertEquals(10, bank.fabricLabels.size)
        assertEquals(4, bank.fitLabels.size)

        // Build synthetic query vector matching: Oversized/Boxy Tee (row 9) + BUSY (row 98) + COTTON_KNIT (row 102) + RELAXED_OVERSIZED (row 138)
        val dim = bank.dim
        val targetRows = listOf(9, 98, 102, 138)
        val synth = FloatArray(dim)
        for (row in targetRows) {
            val base = row * dim
            for (d in 0 until dim) {
                synth[d] += bank.matrixFloat32[base + d]
            }
        }
        val query = Float16Codec.l2Normalize(synth)

        val result = classifier.classify(query)
        assertEquals("Oversized/Boxy Tee", result.predictedSubCategory)
        assertEquals(GarmentSlot.TOP, result.predictedSlot)
        assertEquals(GarmentPattern.BUSY, result.predictedPattern)
        assertEquals(FabricClass.COTTON_KNIT, result.predictedFabric)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, result.predictedFit)
        assertTrue(result.subcategoryConfidence > 0.2f)

        // Slot constraint restricts subcategory predictions strictly to BOTTOM
        val bottomConstrained = classifier.classify(query, allowedSlots = setOf(GarmentSlot.BOTTOM))
        assertEquals(GarmentSlot.BOTTOM, bottomConstrained.predictedSlot)
    }

    @Test
    fun `rejectsCorruptedFfp2HeaderAndSizeMismatch`() {
        val assetsDir = resolveAppAssetsDir()
        val manifestBytes = File(assetsDir, FashionPromptClassifier.MANIFEST_ASSET_NAME).readBytes()
        val validBin = File(assetsDir, FashionPromptClassifier.BIN_ASSET_NAME).readBytes()

        val badMagic = validBin.copyOf().also { it[0] = 'X'.code.toByte() }
        val badClassifier = FashionPromptClassifier { name ->
            if (name == FashionPromptClassifier.MANIFEST_ASSET_NAME) {
                ByteArrayInputStream(manifestBytes)
            } else {
                ByteArrayInputStream(badMagic)
            }
        }
        try {
            badClassifier.ensureLoaded()
            fail("Expected IllegalArgumentException for bad FFP2 magic")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val badDim = validBin.copyOf()
        ByteBuffer.wrap(badDim, 12, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(512)
        val badDimClassifier = FashionPromptClassifier { name ->
            if (name == FashionPromptClassifier.MANIFEST_ASSET_NAME) {
                ByteArrayInputStream(manifestBytes)
            } else {
                ByteArrayInputStream(badDim)
            }
        }
        try {
            badDimClassifier.ensureLoaded()
            fail("Expected IllegalArgumentException for non-768 dim")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `siglipPreprocessorCompositesAlphaOntoWhiteAndNormalizesNchw`() {
        // 100x50 rectangular cutout: left half transparent (alpha=0), right half pure black (#000000)
        val bmp = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        for (y in 0 until 50) {
            for (x in 0 until 100) {
                bmp.setPixel(x, y, if (x < 50) Color.TRANSPARENT else Color.BLACK)
            }
        }
        val nchw = FashionSigLipPreprocessor.toNormalizedNchw(bmp)
        bmp.recycle()

        assertEquals(FashionSigLipPreprocessor.TENSOR_ELEMENT_COUNT, nchw.size)
        val plane = 224 * 224

        // Top border letterbox & left transparent region must be pure white (+1.0f across R, G, B)
        val topWhiteIdx = 5 * 224 + 112
        assertEquals(1.0f, nchw[topWhiteIdx], 1e-3f)
        assertEquals(1.0f, nchw[plane + topWhiteIdx], 1e-3f)
        assertEquals(1.0f, nchw[2 * plane + topWhiteIdx], 1e-3f)

        val leftTransparentIdx = 112 * 224 + 40
        assertEquals(1.0f, nchw[leftTransparentIdx], 1e-3f)

        // Right opaque black region must be -1.0f across R, G, B
        val rightBlackIdx = 112 * 224 + 170
        assertEquals(-1.0f, nchw[rightBlackIdx], 1e-3f)
        assertEquals(-1.0f, nchw[plane + rightBlackIdx], 1e-3f)
        assertEquals(-1.0f, nchw[2 * plane + rightBlackIdx], 1e-3f)
    }
}
