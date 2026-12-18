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
import com.fitfolio.core.ml.ingestion.DetectedPhotoKind
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.ingestion.PhotoKindClassifier
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.OutfitSegmentationDetails
import com.fitfolio.core.ml.segmentation.SegformerInferenceResult
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.DefaultGarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionEmbeddingExtractor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentSlot
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class AutoPhotoClassifierAndBatchAutoTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper
    private lateinit var classifier: FashionPromptClassifier

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "ml_auto_classify_test.db").apply {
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

    private fun solidCutout(w: Int, h: Int, color: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(color)
        }

    private fun createJpeg(targetFile: File, width: Int, height: Int, color: Int): File {
        targetFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(targetFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        return targetFile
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

    private fun dummyPart(
        slot: GarmentSlot,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
        pixels: Int,
    ): SegmentedOutfitPart = SegmentedOutfitPart(
        slotHint = slot,
        cutoutBitmap = solidCutout(16, 16, Color.DKGRAY),
        boundingBoxLeft = l,
        boundingBoxTop = t,
        boundingBoxRight = r,
        boundingBoxBottom = b,
        pixelCount = pixels,
    )

    @Test
    fun `photoKindClassifier distinguishes single garments vs outfits accurately`() {
        // 1. Null / empty / 1 part -> SINGLE_GARMENT
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(null, 512, 512).kind,
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(emptyList(), 512, 512).kind,
        )

        // 2. Duplicate same-slot fragments on one patterned sweater -> SINGLE_GARMENT
        val duplicateTop = listOf(
            dummyPart(GarmentSlot.TOP, 40, 40, 240, 320, pixels = 30_000),
            dummyPart(GarmentSlot.TOP, 260, 40, 460, 320, pixels = 26_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(duplicateTop, 512, 512).kind,
        )
        duplicateTop.forEach { it.cutoutBitmap.recycle() }

        // 3. Large TOP + tiny spurious BOTTOM noise (< 10% ratio) -> SINGLE_GARMENT
        val topWithTinyNoise = listOf(
            dummyPart(GarmentSlot.TOP, 60, 30, 420, 440, pixels = 80_000),
            dummyPart(GarmentSlot.BOTTOM, 140, 430, 260, 480, pixels = 4_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(topWithTinyNoise, 512, 512).kind,
        )
        topWithTinyNoise.forEach { it.cutoutBitmap.recycle() }

        // 4. Single shirt + accessory bag only -> SINGLE_GARMENT
        val topAndBagOnly = listOf(
            dummyPart(GarmentSlot.TOP, 60, 40, 400, 420, pixels = 70_000),
            dummyPart(GarmentSlot.ACCESSORY, 320, 220, 440, 400, pixels = 15_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(topAndBagOnly, 512, 512).kind,
        )
        topAndBagOnly.forEach { it.cutoutBitmap.recycle() }

        // 5. High-IoU overlapping LAYER + TOP from single open jacket -> SINGLE_GARMENT
        val overlappingJacket = listOf(
            dummyPart(GarmentSlot.LAYER, 80, 40, 420, 450, pixels = 75_000),
            dummyPart(GarmentSlot.TOP, 110, 50, 390, 410, pixels = 30_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(overlappingJacket, 512, 512).kind,
        )
        overlappingJacket.forEach { it.cutoutBitmap.recycle() }

        // 6. Single ONE_PIECE mis-split across bodice & dress -> SINGLE_GARMENT
        val splitDress = listOf(
            dummyPart(GarmentSlot.TOP, 100, 40, 400, 220, pixels = 36_000),
            dummyPart(GarmentSlot.ONE_PIECE, 90, 220, 410, 480, pixels = 52_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(splitDress, 512, 512).kind,
        )
        splitDress.forEach { it.cutoutBitmap.recycle() }

        // 7. Footwear above torso noise -> SINGLE_GARMENT
        val highShoeAnomaly = listOf(
            dummyPart(GarmentSlot.TOP, 100, 200, 400, 460, pixels = 60_000),
            dummyPart(GarmentSlot.FOOTWEAR, 120, 30, 200, 110, pixels = 4_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(highShoeAnomaly, 512, 512).kind,
        )
        highShoeAnomaly.forEach { it.cutoutBitmap.recycle() }

        // 8. Close-up sneaker product photo where largest region is FOOTWEAR and a hallucinated
        // upper region overlaps or is smaller than the sneakers -> SINGLE_GARMENT
        val sneakerProductNoise = listOf(
            dummyPart(GarmentSlot.FOOTWEAR, 80, 120, 440, 420, pixels = 78_000),
            dummyPart(GarmentSlot.BOTTOM, 110, 100, 390, 320, pixels = 24_000),
        )
        assertEquals(
            DetectedPhotoKind.SINGLE_GARMENT,
            PhotoKindClassifier.classify(sneakerProductNoise, 512, 512).kind,
        )
        sneakerProductNoise.forEach { it.cutoutBitmap.recycle() }

        // 9. Genuine full-body outfit (TOP + BOTTOM + FOOTWEAR) -> OUTFIT_PHOTO
        val fullOutfit = listOf(
            dummyPart(GarmentSlot.FOOTWEAR, 160, 820, 340, 960, pixels = 8_000),
            dummyPart(GarmentSlot.TOP, 110, 120, 390, 440, pixels = 68_000),
            dummyPart(GarmentSlot.BOTTOM, 130, 440, 370, 820, pixels = 72_000),
        )
        val decision = PhotoKindClassifier.classify(fullOutfit, 512, 1000)
        assertEquals(DetectedPhotoKind.OUTFIT_PHOTO, decision.kind)
        assertEquals(
            listOf(GarmentSlot.TOP, GarmentSlot.BOTTOM, GarmentSlot.FOOTWEAR),
            decision.selectedOutfitParts.map { it.slotHint },
        )
        fullOutfit.forEach { it.cutoutBitmap.recycle() }
    }

    @Test
    fun `processBatchAuto routes mixed photos splits outfits without double SegFormer pass and isolates failures`() = runBlocking {
        val activeOps = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val trackedInputBitmaps = mutableListOf<Bitmap>()
        val trackedFgBitmaps = mutableListOf<Bitmap>()
        val segformerRecomputeCalls = AtomicInteger(0)

        // Distinguish single vs outfit photo by color (BLUE = single shirt, GREEN = full outfit)
        val fakeSegmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                val active = activeOps.incrementAndGet()
                maxConcurrent.updateAndGet { maxOf(it, active) }
                try {
                    trackedInputBitmaps.add(sourceBitmap)
                    delay(5L)
                    val out = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
                    val px = IntArray(sourceBitmap.width * sourceBitmap.height)
                    sourceBitmap.getPixels(px, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    out.setPixels(px, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    trackedFgBitmaps.add(out)
                    return out
                } finally {
                    activeOps.decrementAndGet()
                }
            }
        }

        val fakePartSegmenter = object : OutfitPartSegmenter {
            override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart>? = null

            override suspend fun extractClothesInference(sourceBitmap: Bitmap): SegformerInferenceResult {
                segformerRecomputeCalls.incrementAndGet()
                error("extractClothesInference must not be re-invoked when precomputed in segmentOutfitPartsDetailed")
            }

            override suspend fun segmentOutfitPartsDetailed(
                sourceBitmap: Bitmap,
                foregroundMask: Bitmap?,
                includeAccessories: Boolean,
            ): OutfitSegmentationDetails {
                val centerPixel = sourceBitmap.getPixel(sourceBitmap.width / 2, sourceBitmap.height / 2)
                val isOutfitPhoto = Color.green(centerPixel) > Color.blue(centerPixel) && Color.green(centerPixel) > 120
                val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
                val dummyLabels = FloatArray(SegformerPostProcessor.NUM_LABELS * spatial) { 1f }
                val cachedInference = SegformerInferenceResult(dummyLabels)

                return if (isOutfitPhoto) {
                    OutfitSegmentationDetails(
                        parts = listOf(
                            SegmentedOutfitPart(GarmentSlot.TOP, solidCutout(64, 64, Color.rgb(0x55, 0x6B, 0x2F)), 20, 20, 220, 200, 12_000),
                            SegmentedOutfitPart(GarmentSlot.BOTTOM, solidCutout(64, 64, Color.rgb(0x1B, 0x2A, 0x4A)), 30, 205, 210, 410, 14_000),
                            SegmentedOutfitPart(GarmentSlot.FOOTWEAR, solidCutout(64, 32, Color.rgb(0xF4, 0xF4, 0xF4)), 40, 420, 200, 480, 3_000),
                        ),
                        segformerInference = cachedInference,
                    )
                } else {
                    OutfitSegmentationDetails(
                        parts = listOf(
                            SegmentedOutfitPart(GarmentSlot.TOP, solidCutout(64, 64, Color.rgb(0x1B, 0x2A, 0x4A)), 10, 10, 118, 118, 9_000),
                        ),
                        segformerInference = cachedInference,
                    )
                }
            }
        }

        val fakeExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> =
                if (cutoutBitmaps.size == 3) {
                    listOf(
                        combinedVector(78, 90, 108, 138),
                        combinedVector(42, 90, 105, 135),
                        combinedVector(57, 90, 120, 135),
                    )
                } else {
                    listOf(combinedVector(9, 98, 102, 138))
                }
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = fakeSegmenter,
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(fakeExtractor, classifier),
            outfitPartSegmenter = fakePartSegmenter,
        )

        val singleFile = createJpeg(File(storagePaths.cameraTempDir, "single_shirt.jpg"), 128, 128, Color.rgb(0x1B, 0x2A, 0x8C))
        val outfitFile = createJpeg(File(storagePaths.cameraTempDir, "full_outfit.jpg"), 256, 512, Color.rgb(0x20, 0xA0, 0x20))
        val missingFile = File(storagePaths.cameraTempDir, "missing.jpg")

        val progress = mutableListOf<Triple<Int, Int, Boolean>>()
        val outcomes = processor.processBatchAuto(
            listOf(Uri.fromFile(singleFile), Uri.fromFile(outfitFile), Uri.fromFile(missingFile)),
        ) { completed, total, _, outcome ->
            progress.add(Triple(completed, total, outcome.isSuccess))
        }

        assertEquals(3, outcomes.size)
        assertEquals(listOf(Triple(1, 3, true), Triple(2, 3, true), Triple(3, 3, false)), progress)
        assertEquals(1, maxConcurrent.get())
        assertEquals(0, segformerRecomputeCalls.get())

        val singleOutcome = outcomes[0].getOrThrow()
        assertEquals(DetectedPhotoKind.SINGLE_GARMENT, singleOutcome.detectedKind)
        assertEquals(1, singleOutcome.items.size)
        assertEquals(MlModelAvailability.READY_AUTO_TAGGED, singleOutcome.items.single().modelStatus)
        assertTrue(File(storagePaths.cutoutsDir, singleOutcome.items.single().imageCutoutPath).exists())

        val outfitOutcome = outcomes[1].getOrThrow()
        assertEquals(DetectedPhotoKind.OUTFIT_PHOTO, outfitOutcome.detectedKind)
        assertEquals(3, outfitOutcome.items.size)
        assertEquals(
            listOf(GarmentSlot.LAYER, GarmentSlot.BOTTOM, GarmentSlot.FOOTWEAR),
            outfitOutcome.items.map { it.suggestedSlot },
        )
        outfitOutcome.items.forEach { item ->
            assertTrue(File(storagePaths.cutoutsDir, item.imageCutoutPath).exists())
        }

        assertTrue(outcomes[2].isFailure)
        assertTrue(trackedInputBitmaps.all { it.isRecycled })
        assertTrue(trackedFgBitmaps.all { it.isRecycled })
        assertFalse(singleFile.exists())
        assertFalse(outfitFile.exists())

        // Verify graceful fallback when OutfitPartSegmenter returns null (no splitter models)
        val noSplitterProcessor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = fakeSegmenter,
            cameraTempFileHelper = tempHelper,
        )
        val fallbackFile = createJpeg(File(storagePaths.cameraTempDir, "no_splitter.jpg"), 128, 128, Color.rgb(0x14, 0x14, 0x14))
        val fallbackOutcome = noSplitterProcessor.processAuto(Uri.fromFile(fallbackFile))
        assertEquals(DetectedPhotoKind.SINGLE_GARMENT, fallbackOutcome.detectedKind)
        assertEquals(1, fallbackOutcome.items.size)
        assertFalse(fallbackFile.exists())
    }
}
