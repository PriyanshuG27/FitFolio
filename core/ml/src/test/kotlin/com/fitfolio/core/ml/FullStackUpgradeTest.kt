package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.classifier.GarmentTaggerHeadBackend
import com.fitfolio.core.ml.classifier.LiteRtGarmentTaggerBackend
import com.fitfolio.core.ml.classifier.SupervisedTaggerPredictions
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.edgeai.AndroidAiCoreCapabilityProbe
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.ml.segmentation.SegformerB3Mapper
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.YoloSegPostProcessor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FullStackUpgradeTest {

    @Test
    fun modelCatalogCoversBundledSegmentersAndOfflineSmolVlm2() {
        assertTrue(ModelCatalog.YOLO_FASHION_SEG.bundledAssetPath?.endsWith(".onnx") == true)
        assertTrue(ModelCatalog.YOLO_FASHION_SEG.isChecksumVerified)
        assertTrue(ModelCatalog.SEGFORMER_B3_FASHION.bundledAssetPath?.endsWith(".onnx") == true)
        assertTrue(ModelCatalog.SEGFORMER_B3_FASHION.isChecksumVerified)
        assertTrue(ModelCatalog.SMOLVLM2_500M.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(ModelCatalog.SMOLVLM2_500M.isChecksumVerified)
        assertTrue(
            ModelCatalog.SMOLVLM2_500M.primaryChecksum.expectedSizeBytes <= ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES,
        )
    }

    @Test
    fun yoloSegPostProcessorPreservesOverlappingLayerAndTopMergesShoesAndDropsBag() {
        assertEquals(GarmentSlot.LAYER, YoloSegPostProcessor.slotForClass(4))
        assertEquals(GarmentSlot.TOP, YoloSegPostProcessor.slotForClass(1))
        assertEquals(GarmentSlot.BOTTOM, YoloSegPostProcessor.slotForClass(6))
        assertEquals(GarmentSlot.FOOTWEAR, YoloSegPostProcessor.slotForClass(11))
        assertNull(YoloSegPostProcessor.slotForClass(12))

        val bmp = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            val c = Canvas(this)
            val p = android.graphics.Paint()
            p.color = Color.BLUE
            c.drawRect(180f, 80f, 460f, 340f, p)
            p.color = Color.BLACK
            c.drawRect(190f, 460f, 290f, 590f, p)
            c.drawRect(350f, 460f, 450f, 590f, p)
        }

        val numAnchors = YoloSegPostProcessor.NUM_ANCHORS
        val numFeats = YoloSegPostProcessor.NUM_BOX_FEATURES
        val output0 = FloatArray(numFeats * numAnchors)
        val protos = FloatArray(YoloSegPostProcessor.PROTO_CHANNELS * 160 * 160)

        fun setAnchor(a: Int, cls: Int, conf: Float, cx: Float, cy: Float, w: Float, h: Float, protoIdx: Int) {
            output0[0 * numAnchors + a] = cx
            output0[1 * numAnchors + a] = cy
            output0[2 * numAnchors + a] = w
            output0[3 * numAnchors + a] = h
            output0[(4 + cls) * numAnchors + a] = conf
            output0[(4 + YoloSegPostProcessor.NUM_CLASSES + protoIdx) * numAnchors + a] = 8.0f
            val x1 = ((cx - w * 0.5f) * 0.25f).toInt().coerceIn(0, 159)
            val x2 = ((cx + w * 0.5f) * 0.25f).toInt().coerceIn(x1, 159)
            val y1 = ((cy - h * 0.5f) * 0.25f).toInt().coerceIn(0, 159)
            val y2 = ((cy + h * 0.5f) * 0.25f).toInt().coerceIn(y1, 159)
            val plane = 160 * 160
            for (py in y1..y2) {
                for (px in x1..x2) {
                    protos[protoIdx * plane + py * 160 + px] = 1.0f
                }
            }
        }

        // Overlapping jacket (LAYER) and t-shirt (TOP), two shoes (FOOTWEAR), and bag (12, ignored)
        setAnchor(a = 10, cls = 4, conf = 0.92f, cx = 320f, cy = 210f, w = 260f, h = 240f, protoIdx = 0)
        setAnchor(a = 11, cls = 1, conf = 0.88f, cx = 320f, cy = 210f, w = 240f, h = 220f, protoIdx = 1)
        setAnchor(a = 12, cls = 11, conf = 0.86f, cx = 240f, cy = 525f, w = 100f, h = 130f, protoIdx = 2)
        setAnchor(a = 13, cls = 11, conf = 0.84f, cx = 400f, cy = 525f, w = 100f, h = 130f, protoIdx = 2)
        setAnchor(a = 14, cls = 12, conf = 0.99f, cx = 450f, cy = 280f, w = 120f, h = 140f, protoIdx = 3)

        val parts = YoloSegPostProcessor.extractSegmentedParts(
            sourceBitmap = bmp,
            output0 = output0,
            protos = protos,
            foregroundMask = null,
            letterbox = YoloSegPostProcessor.LetterboxTransform.FULL_FRAME,
        )
        bmp.recycle()
        try {
            val slots = parts.map { it.slotHint }.toSet()
            assertTrue("Overlapping LAYER must be kept alongside TOP", GarmentSlot.LAYER in slots)
            assertTrue("Overlapping TOP must NOT be suppressed by LAYER", GarmentSlot.TOP in slots)
            assertTrue("Merged FOOTWEAR must be present", GarmentSlot.FOOTWEAR in slots)
            assertEquals("Two shoes must merge into 1 FOOTWEAR part", 1, parts.count { it.slotHint == GarmentSlot.FOOTWEAR })
            assertEquals(3, parts.size)
        } finally {
            parts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun segformerB3MapperRoutesDressSleevesToDressAndStripsBag() {
        val side = SegformerPostProcessor.LOGIT_SIZE
        val spatial = side * side
        assertTrue(SegformerB3Mapper.isB3OutputLength(SegformerB3Mapper.B3_NUM_LABELS * spatial))
        assertFalse(SegformerB3Mapper.isB3OutputLength(SegformerPostProcessor.NUM_LABELS * spatial))

        val logits47 = FloatArray(SegformerB3Mapper.B3_NUM_LABELS * spatial) { -5.0f }
        for (y in 0 until side) {
            for (x in 0 until side) {
                logits47[0 * spatial + y * side + x] = 4.0f // background
            }
        }
        // Dress body (class 11) in x=[40..70], y=[20..70]
        for (y in 20..70) {
            for (x in 40..70) {
                logits47[11 * spatial + y * side + x] = 9.0f
            }
        }
        // Adjacent sleeve detail (class 32) at x=39, y=30 (within 5x5 of dress)
        for (y in 28..34) {
            logits47[32 * spatial + y * side + 39] = 9.0f
        }
        // Bag (class 17) at x=[95..110], y=[40..60]
        for (y in 40..60) {
            for (x in 95..110) {
                logits47[17 * spatial + y * side + x] = 9.0f
            }
        }

        val mapped18 = SegformerB3Mapper.project47LogitsToCanonical18(logits47)
        assertEquals(SegformerPostProcessor.NUM_LABELS * spatial, mapped18.size)

        val sleevePos = 30 * side + 39
        assertTrue(
            "Adjacent sleeve pixel should route to LABEL_DRESS over LABEL_UPPER_CLOTHES",
            mapped18[SegformerPostProcessor.LABEL_DRESS * spatial + sleevePos] >
                mapped18[SegformerPostProcessor.LABEL_UPPER_CLOTHES * spatial + sleevePos],
        )
        val bagPos = 50 * side + 102
        assertTrue(
            "Bag class should route to LABEL_BAG",
            mapped18[SegformerPostProcessor.LABEL_BAG * spatial + bagPos] >
                mapped18[SegformerPostProcessor.LABEL_DRESS * spatial + bagPos],
        )
    }

    @Test
    fun androidAiCoreProbeExposesSmolVlm2DownloadableThenAvailableWithoutSystemAiCore() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val statusFlow = MutableStateFlow(MlModelsStatus(edgeAiEnabled = true, smolVlmReady = false))
        val fakeManager = object : ModelManager {
            override val status: StateFlow<MlModelsStatus> = statusFlow.asStateFlow()
            override fun refreshStatus() {}
            override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_INT8
            override fun setActiveVisionModelKind(kind: ModelKind) {}
            override fun isLumenCutoutEnabled(): Boolean = true
            override fun setLumenCutoutEnabled(enabled: Boolean) {}
            override fun isEdgeAiEnabled(): Boolean = statusFlow.value.edgeAiEnabled
            override fun setEdgeAiEnabled(enabled: Boolean) {
                statusFlow.value = statusFlow.value.copy(edgeAiEnabled = enabled)
            }
            override fun isModelPresentOnDisk(kind: ModelKind): Boolean =
                kind == ModelKind.SMOLVLM2_500M && statusFlow.value.smolVlmReady
            override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
            override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID = UUID.randomUUID()
            override fun cancelDownloads() {}
            override fun deleteDownloadedModels() {}
        }
        val probe = AndroidAiCoreCapabilityProbe(context, fakeManager)
        assertEquals(EdgeAiCapability.DOWNLOADABLE, probe.probeCapability())

        statusFlow.value = statusFlow.value.copy(smolVlmReady = true)
        assertEquals(EdgeAiCapability.AVAILABLE, probe.probeCapability())

        fakeManager.setEdgeAiEnabled(false)
        assertEquals(EdgeAiCapability.DISABLED_BY_USER, probe.probeCapability())
    }

    @Test
    fun fashionPromptClassifierFusesSupervisedTaggerFeatures() {
        val assetsDir = resolveAssetsDir()
        var capturedFeatureDim = 0
        val baselineClassifier = FashionPromptClassifier { name -> File(assetsDir, name).inputStream() }
        val bank = baselineClassifier.ensureLoaded()
        val shirtIndex = bank.subcategoryLabels.indexOfFirst { it.key == "Casual Solid Shirt" }
        val teeIndex = bank.subcategoryLabels.indexOfFirst { it.key == "Oversized/Boxy Tee" }
        val poplinIndex = bank.fabricLabels.indexOfFirst { it.key == FabricClass.OXFORD_POPLIN.name }
        assertTrue(shirtIndex >= 0 && teeIndex >= 0 && poplinIndex >= 0)

        val fakeHead = object : GarmentTaggerHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(features: FloatArray): SupervisedTaggerPredictions {
                capturedFeatureDim = features.size
                val sub = FloatArray(LiteRtGarmentTaggerBackend.NUM_SUBCATS) { 1e-4f }
                val pat = FloatArray(LiteRtGarmentTaggerBackend.NUM_PATTERNS) { 0.05f }
                val fab = FloatArray(LiteRtGarmentTaggerBackend.NUM_FABRICS) { 1e-4f }
                val fit = FloatArray(LiteRtGarmentTaggerBackend.NUM_FITS) { 0.25f }
                sub[shirtIndex] = 0.96f
                pat[0] = 0.90f
                fab[poplinIndex] = 0.94f
                return SupervisedTaggerPredictions(sub, pat, fab, fit)
            }
        }
        val fusedClassifier = FashionPromptClassifier(
            openAsset = { name -> File(assetsDir, name).inputStream() },
            supervisedHead = fakeHead,
        )

        val shirtVec = bank.subcategoryLabels[shirtIndex].centroidUnit
        val teeVec = bank.subcategoryLabels[teeIndex].centroidUnit
        val dim = bank.dim
        val tieBreakVec = FloatArray(dim) { d -> 0.505f * teeVec[d] + 0.495f * shirtVec[d] }

        val pred = fusedClassifier.classify(
            embedding = tieBreakVec,
            allowedSlots = setOf(GarmentSlot.TOP),
            visualHints = VisualClassificationHints(
                aspectRatio = 0.72f,
                interiorChromaStd = 0.04f,
                highFreqLumDelta = 0.02f,
                primaryColor = ColorBucket.WHITE,
            ),
        )
        assertEquals(LiteRtGarmentTaggerBackend.INPUT_FEATURE_DIM, capturedFeatureDim)
        assertEquals("Casual Solid Shirt", pred.predictedSubCategory)
        assertEquals(FabricClass.OXFORD_POPLIN, pred.predictedFabric)
    }

    private fun resolveAssetsDir(): File = sequenceOf(
        File("app/src/main/assets"),
        File("../app/src/main/assets"),
        File("../../app/src/main/assets"),
    ).first { File(it, "fashion_prompts_manifest.json").isFile }
}
