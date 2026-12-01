package com.fitfolio.core.ml

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.neural.LiteRtVictorCompatibilityScorer
import com.fitfolio.core.ml.neural.VictorHeadBackend
import com.fitfolio.core.ml.neural.VictorRawOutput
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VictorCompatibilityScorerAndAssetTest {

    private fun resolveAppAssetsDir(): File {
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (File(candidate, "victor_mtl_head.tflite").isFile) {
                return candidate
            }
            cursor = cursor.parentFile
        }
        error("Could not locate app/src/main/assets/victor_mtl_head.tflite from ${System.getProperty("user.dir")}")
    }

    private fun testGarment(id: String, slot: GarmentSlot): Garment = Garment(
        id = id,
        name = "Test $id",
        slot = slot,
        subCategory = "Test",
        primaryColor = ColorBucket.NAVY,
        lightnessTier = LightnessTier.DARK,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
    )

    private fun embedding768(id: String, seed: Float): GarmentEmbedding {
        val vec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            if (idx == 0) seed else ((idx % 17) - 8) * 0.01f
        }
        val unit = Float16Codec.l2Normalize(vec)
        return GarmentEmbedding(id, Float16Codec.encodeEmbedding(unit))
    }

    @Test
    fun `generatedVictorMtlTfliteAssetIsUnder3MbAndValidSchemaV3`() {
        val tflite = File(resolveAppAssetsDir(), "victor_mtl_head.tflite")
        assertTrue(tflite.isFile)
        val bytes = tflite.readBytes()
        assertTrue("Expected < 3 MB asset, got ${bytes.size}", bytes.size in 1024 until 3 * 1024 * 1024)
        // Bytes 4..7 in FlatBuffer with file_identifier "TFL3"
        assertEquals("TFL3", bytes.copyOfRange(4, 8).toString(Charsets.US_ASCII))
        val rootOffset = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertTrue("Invalid FlatBuffer root offset: $rootOffset", rootOffset in 8 until bytes.size)
    }

    @Test
    fun `scorerHandlesMissingModelMissingEmbeddingsDimensionMismatchAndNonFiniteSafely`() {
        val top = testGarment("t1", GarmentSlot.TOP)
        val bottom = testGarment("b1", GarmentSlot.BOTTOM)
        val footwear = testGarment("f1", GarmentSlot.FOOTWEAR)
        val layer = testGarment("l1", GarmentSlot.LAYER)
        val tuple3 = NeuralOutfitTuple(top, bottom, footwear)

        val validEmbeddings = mapOf(
            "t1" to embedding768("t1", 1f),
            "b1" to embedding768("b1", 2f),
            "f1" to embedding768("f1", 3f),
            "l1" to embedding768("l1", 4f),
        )

        // 1. Unloaded backend -> returns null cleanly
        val unloadedBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = false
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput? = null
        }
        val unloadedScorer = LiteRtVictorCompatibilityScorer(unloadedBackend)
        assertFalse(unloadedScorer.isModelLoaded)
        assertNull(unloadedScorer.scoreOutfit(tuple3, validEmbeddings))
        assertEquals(listOf(null), unloadedScorer.scoreOutfits(listOf(tuple3), validEmbeddings))

        // 2. Loaded backend with missing embedding or 512-dim mismatch -> returns null
        val loadedBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput =
                VictorRawOutput(82.5f, floatArrayOf(0.05f, 0.10f, 0.78f, 0.0f))
        }
        val scorer = LiteRtVictorCompatibilityScorer(loadedBackend)
        assertNull(scorer.scoreOutfit(tuple3, validEmbeddings - "f1"))

        val wrongDim512 = GarmentEmbedding("f1", Float16Codec.encode(FloatArray(512) { 0.1f }))
        assertNull(scorer.scoreOutfit(tuple3, validEmbeddings + ("f1" to wrongDim512)))

        // 3. Layer missing embedding returns null while 3-slot without layer succeeds
        val tuple4 = NeuralOutfitTuple(top, bottom, footwear, layer)
        assertNull(scorer.scoreOutfit(tuple4, validEmbeddings - "l1"))
        assertNotNull(scorer.scoreOutfit(tuple3, validEmbeddings - "l1"))

        // 4. Non-finite output from backend returns null cleanly
        val nanBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput =
                VictorRawOutput(Float.NaN, floatArrayOf(0.1f, 0.1f, 0.1f, 0.0f))
        }
        assertNull(LiteRtVictorCompatibilityScorer(nanBackend).scoreOutfit(tuple3, validEmbeddings))
    }

    @Test
    fun `scorerClampsScoreBoundsAndPropagatesSlotMaskAndMismatchProbs`() {
        var lastMask: FloatArray? = null
        val clampingBackend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput {
                assertEquals(4 * Float16Codec.EMBEDDING_DIMENSIONS, slotEmbeddings.size)
                lastMask = slotMask.copyOf()
                return VictorRawOutput(
                    compatScore = 114.2f,
                    mismatchProbs = floatArrayOf(-0.2f, 0.42f, 1.3f, 0.72f),
                )
            }
        }
        val scorer = LiteRtVictorCompatibilityScorer(clampingBackend)
        val top = testGarment("t1", GarmentSlot.TOP)
        val bottom = testGarment("b1", GarmentSlot.BOTTOM)
        val footwear = testGarment("f1", GarmentSlot.FOOTWEAR)
        val layer = testGarment("l1", GarmentSlot.LAYER)
        val embeddings = mapOf(
            "t1" to embedding768("t1", 1f),
            "b1" to embedding768("b1", 2f),
            "f1" to embedding768("f1", 3f),
            "l1" to embedding768("l1", 4f),
        )

        // 3-slot outfit: mask[3] == 0f, slotMismatchProbs omits LAYER
        val pred3 = scorer.scoreOutfit(NeuralOutfitTuple(top, bottom, footwear), embeddings)!!
        assertEquals(100.0, pred3.neuralScore, 1e-6)
        assertEquals(listOf(1f, 1f, 1f, 0f), lastMask?.toList())
        assertEquals(setOf(GarmentSlot.TOP, GarmentSlot.BOTTOM, GarmentSlot.FOOTWEAR), pred3.slotMismatchProbs.keys)
        assertEquals(0.0, pred3.slotMismatchProbs.getValue(GarmentSlot.TOP), 1e-6)
        assertEquals(0.42, pred3.slotMismatchProbs.getValue(GarmentSlot.BOTTOM), 1e-4)
        assertEquals(1.0, pred3.slotMismatchProbs.getValue(GarmentSlot.FOOTWEAR), 1e-6)

        // 4-slot outfit: mask[3] == 1f, slotMismatchProbs includes LAYER
        val pred4 = scorer.scoreOutfit(NeuralOutfitTuple(top, bottom, footwear, layer), embeddings)!!
        assertEquals(listOf(1f, 1f, 1f, 1f), lastMask?.toList())
        assertEquals(0.72, pred4.slotMismatchProbs.getValue(GarmentSlot.LAYER), 1e-4)
    }
}
