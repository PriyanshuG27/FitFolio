package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.ingestion.GarmentIngestionException
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.DefaultGarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionEmbeddingExtractor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OutfitSplitterAndPhase2IngestionTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper
    private lateinit var classifier: FashionPromptClassifier

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "ml_phase2_test.db").apply {
            cutoutsDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
        tempHelper = CameraTempFileHelper(storagePaths)
        val assetsDir = resolveAppAssetsDir()
        classifier = FashionPromptClassifier { name -> File(assetsDir, name).inputStream() }
    }

    private fun resolveAppAssetsDir(): File {
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (File(candidate, FashionPromptClassifier.BIN_ASSET_NAME).isFile) return candidate
            cursor = cursor.parentFile
        }
        error("Could not locate app/src/main/assets")
    }

    private fun createJpeg(targetFile: File, width: Int, height: Int, color: Int): File {
        targetFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(targetFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        val exif = ExifInterface(targetFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "TestCam")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "28/1,36/1,50/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.saveAttributes()
        return targetFile
    }

    private fun promptVectorForRow(rowIndex: Int): FloatArray {
        val bank = classifier.ensureLoaded()
        val vec = FloatArray(bank.dim)
        val base = rowIndex * bank.dim
        System.arraycopy(bank.matrixFloat32, base, vec, 0, bank.dim)
        return vec
    }

    private fun combinedVector(vararg rows: Int): FloatArray {
        val bank = classifier.ensureLoaded()
        val vec = FloatArray(bank.dim)
        for (row in rows) {
            val base = row * bank.dim
            for (d in 0 until bank.dim) {
                vec[d] += bank.matrixFloat32[base + d]
            }
        }
        return Float16Codec.l2Normalize(vec)
    }

    private class FakeForegroundSegmenter : ForegroundSegmenter {
        override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
            val w = sourceBitmap.width
            val h = sourceBitmap.height
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(w * h)
            sourceBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    if (x < 3 || y < 3 || x >= w - 3 || y >= h - 3) {
                        pixels[y * w + x] = Color.TRANSPARENT
                    }
                }
            }
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out
        }
    }

    @Test
    fun `segformerPostProcessorGroupsMergedMasksAndRejectsNoise`() {
        val src = Bitmap.createBitmap(256, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.WHITE)
        val paint = android.graphics.Paint()
        // Top half: navy upper-clothes, bottom middle: olive pants, bottom feet: black shoes
        paint.color = Color.rgb(0x1B, 0x2A, 0x4A)
        canvas.drawRect(32f, 40f, 224f, 220f, paint)
        paint.color = Color.rgb(0x55, 0x6B, 0x2F)
        canvas.drawRect(48f, 220f, 208f, 430f, paint)
        paint.color = Color.rgb(0x14, 0x14, 0x14)
        canvas.drawRect(56f, 435f, 112f, 495f, paint)
        canvas.drawRect(144f, 435f, 200f, 495f, paint)

        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        val logits = FloatArray(SegformerPostProcessor.NUM_LABELS * spatial)
        // Default background (label 0) score = 1.0f
        for (i in 0 until spatial) logits[i] = 1.0f

        for (y in 0 until 128) {
            for (x in 0 until 128) {
                val pos = y * 128 + x
                when {
                    y in 12..54 && x in 20..108 -> logits[SegformerPostProcessor.LABEL_UPPER_CLOTHES * spatial + pos] = 5.0f
                    y in 56..106 && x in 28..100 -> logits[SegformerPostProcessor.LABEL_PANTS * spatial + pos] = 5.0f
                    y in 110..123 && x in 30..54 -> logits[SegformerPostProcessor.LABEL_LEFT_SHOE * spatial + pos] = 5.0f
                    y in 110..123 && x in 74..98 -> logits[SegformerPostProcessor.LABEL_RIGHT_SHOE * spatial + pos] = 5.0f
                    // Tiny 3x3 noisy skirt region (< MIN_MASK_PIXELS_128) -> must be ignored
                    y in 2..4 && x in 2..4 -> logits[SegformerPostProcessor.LABEL_SKIRT * spatial + pos] = 5.0f
                }
            }
        }

        val nchw = SegformerPostProcessor.toNormalizedNchw(src)
        assertEquals(3 * 512 * 512, nchw.size)

        val labelMap = SegformerPostProcessor.computeArgmaxLabels(logits)
        val parts = SegformerPostProcessor.extractPartsFromLabelMap(src, labelMap)
        src.recycle()

        // Skirt noise dropped; Left+Right shoe merged into single FOOTWEAR part
        assertEquals(3, parts.size)
        assertEquals(listOf(GarmentSlot.TOP, GarmentSlot.BOTTOM, GarmentSlot.FOOTWEAR), parts.map { it.slotHint })
        parts.forEach { part ->
            assertTrue(part.cutoutBitmap.width > 10 && part.cutoutBitmap.height > 10)
            part.cutoutBitmap.recycle()
        }
    }

    @Test
    fun `singleGarmentAutoTagsWhenModelReadyAndFallsBackGracefullyWhenMissing`() = runBlocking {
        // 1. Model ready: predicts Oversized/Boxy Tee + BUSY + COTTON_KNIT + RELAXED_OVERSIZED
        val inputReady = createJpeg(File(storagePaths.cameraTempDir, "ready.jpg"), 128, 128, Color.rgb(0x14, 0x14, 0x14))
        val readyExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> =
                listOf(combinedVector(9, 98, 102, 138))
        }
        val readyProcessor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(readyExtractor, classifier),
        )

        val tagged = readyProcessor.processImage(Uri.fromFile(inputReady), garmentId = "g_tagged")
        assertTrue(tagged.autoTagged)
        assertEquals(MlModelAvailability.READY_AUTO_TAGGED, tagged.modelStatus)
        assertNotNull(tagged.embeddingFp16)
        assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, tagged.embeddingFp16!!.size)
        assertEquals(GarmentPattern.BUSY, tagged.suggestedPattern)
        assertEquals(FabricClass.COTTON_KNIT, tagged.suggestedFabric)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, tagged.suggestedFit)
        assertEquals(GarmentSlot.TOP, tagged.suggestedSlot)

        // 2. Model not downloaded yet -> graceful fallback with autoTagged = false
        val inputMissing = createJpeg(File(storagePaths.cameraTempDir, "missing.jpg"), 128, 128, Color.rgb(0x14, 0x14, 0x14))
        val missingExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray>? = null
        }
        val missingProcessor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(missingExtractor, classifier),
        )
        val fallback = missingProcessor.processImage(Uri.fromFile(inputMissing), garmentId = "g_fallback")
        assertFalse(fallback.autoTagged)
        assertEquals(MlModelAvailability.FALLBACK_NO_MODEL, fallback.modelStatus)
        assertNull(fallback.embeddingFp16)
        assertEquals("Solid Crewneck Tee", fallback.suggestedPreset.subCategory)

        // 3. Inference error -> graceful fallback with FALLBACK_INFERENCE_ERROR
        val inputErr = createJpeg(File(storagePaths.cameraTempDir, "err.jpg"), 128, 128, Color.rgb(0x14, 0x14, 0x14))
        val errExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> {
                throw IllegalStateException("ORT session error")
            }
        }
        val errProcessor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(errExtractor, classifier),
        )
        val errFallback = errProcessor.processImage(Uri.fromFile(inputErr), garmentId = "g_err")
        assertFalse(errFallback.autoTagged)
        assertEquals(MlModelAvailability.FALLBACK_INFERENCE_ERROR, errFallback.modelStatus)
    }

    @Test
    fun `outfitPhotoSplitterUsesSingleMutexSingleVisionBatchAndStripsExif`() = runBlocking {
        val activeOps = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val visionBatchCalls = AtomicInteger(0)

        fun solidCutout(w: Int, h: Int, color: Int): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(color)
            return bmp
        }

        val fakePartSegmenter = object : OutfitPartSegmenter {
            override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart> {
                val active = activeOps.incrementAndGet()
                maxConcurrent.updateAndGet { prev -> maxOf(prev, active) }
                try {
                    delay(30L)
                    // Upper-clothes actually represents an Overshirt/Shacket (LAYER), plus Pants and Sneakers
                    return listOf(
                        SegmentedOutfitPart(GarmentSlot.TOP, solidCutout(64, 64, Color.rgb(0x55, 0x6B, 0x2F)), 0, 0, 64, 64, 4096),
                        SegmentedOutfitPart(GarmentSlot.BOTTOM, solidCutout(64, 64, Color.rgb(0x1F, 0x30, 0x48)), 0, 64, 64, 128, 4096),
                        SegmentedOutfitPart(GarmentSlot.FOOTWEAR, solidCutout(64, 64, Color.rgb(0xF4, 0xF4, 0xF4)), 0, 128, 64, 160, 2048),
                    )
                } finally {
                    activeOps.decrementAndGet()
                }
            }
        }

        val fakeExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> {
                visionBatchCalls.incrementAndGet()
                assertEquals(3, cutoutBitmaps.size)
                return listOf(
                    combinedVector(78, 90, 108, 138), // Overshirt/Shacket (LAYER)
                    combinedVector(42, 90, 105, 135), // Straight/Slim Jeans (BOTTOM)
                    combinedVector(57, 90, 120, 135), // Minimalist Sneaker (FOOTWEAR)
                )
            }
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(fakeExtractor, classifier),
            outfitPartSegmenter = fakePartSegmenter,
        )

        val outfitInput = createJpeg(File(storagePaths.cameraTempDir, "outfit.jpg"), 256, 512, Color.GRAY)
        val singleInput = createJpeg(File(storagePaths.cameraTempDir, "single.jpg"), 64, 64, Color.BLACK)

        val outfitJob = async { processor.processOutfitPhoto(Uri.fromFile(outfitInput)) }
        val singleJob = async {
            // Confirm mutex prevents concurrent runs
            val active = activeOps.get()
            assertTrue(active <= 1)
            processor.processImage(Uri.fromFile(singleInput), garmentId = "g_concurrent")
        }
        val splitResults = outfitJob.await()
        singleJob.await()

        assertEquals(1, maxConcurrent.get())
        assertEquals(2, visionBatchCalls.get()) // 1 batch for all 3 outfit crops + 1 for single garment
        assertEquals(3, splitResults.size)

        // Upper-clothes was refined to LAYER via FashionSigLIP!
        assertEquals(GarmentSlot.TOP, splitResults[0].detectedRegionHint)
        assertEquals(GarmentSlot.LAYER, splitResults[0].suggestedSlot)
        assertEquals(ColorBucket.OLIVE, splitResults[0].primaryColor)
        assertEquals(GarmentSlot.BOTTOM, splitResults[1].suggestedSlot)
        assertEquals(ColorBucket.DARK_DENIM, splitResults[1].primaryColor)
        assertEquals(GarmentSlot.FOOTWEAR, splitResults[2].suggestedSlot)
        assertEquals(ColorBucket.WHITE, splitResults[2].primaryColor)

        splitResults.forEach { res ->
            assertTrue(res.autoTagged)
            assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, res.embeddingFp16!!.size)
            val file = File(storagePaths.cutoutsDir, res.imageCutoutPath)
            assertTrue(file.exists())
            val exif = file.inputStream().use { ExifInterface(it) }
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        }
        assertFalse(outfitInput.exists())

        // Missing SegFormer model throws clear GarmentIngestionException
        val noSplitterProcessor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
        )
        val missingSegFile = createJpeg(File(storagePaths.cameraTempDir, "no_seg.jpg"), 64, 64, Color.BLACK)
        try {
            noSplitterProcessor.processOutfitPhoto(Uri.fromFile(missingSegFile))
            fail("Expected GarmentIngestionException when SegFormer not downloaded")
        } catch (_: GarmentIngestionException) {
            // expected
        }
        assertFalse(missingSegFile.exists())
    }

    @Test
    fun `ephemeralStoreScannerLeavesZeroFilesInCutoutsDir`() = runBlocking {
        val extractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> =
                listOf(promptVectorForRow(81)) // Denim Jacket
        }
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = FakeForegroundSegmenter(),
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(extractor, classifier),
        )

        val scanFile = createJpeg(File(storagePaths.cameraTempDir, "rack_scan.jpg"), 128, 128, Color.rgb(0x42, 0x6A, 0x93))
        val analysis = processor.analyzeEphemeralGarment(Uri.fromFile(scanFile))

        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
        assertFalse(scanFile.exists())
        assertEquals(ColorBucket.MID_DENIM, analysis.primaryColor)
        assertTrue(analysis.autoTagged)
        assertNotNull(analysis.previewCutoutWebpBytes)
        assertTrue(analysis.previewCutoutWebpBytes!!.isNotEmpty())
        assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, analysis.embeddingFp16!!.size)
        assertEquals(Float16Codec.EMBEDDING_DIMENSIONS, analysis.normalizedEmbedding!!.size)

        val candidate = analysis.toCandidateGarment()
        assertEquals("", candidate.imageCutoutPath)
        assertEquals(GarmentSlot.LAYER, candidate.slot)
    }
}
