package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.edgeai.EdgeAiCapabilityProbe
import com.fitfolio.core.ml.edgeai.OnDeviceGenAiClient
import com.fitfolio.core.ml.ingestion.DetectedPhotoKind
import com.fitfolio.core.ml.ingestion.PhotoKindClassifier
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.segmentation.LumenCutoutPostProcessor
import com.fitfolio.core.ml.segmentation.OrtSegformerOutfitSegmenter
import com.fitfolio.core.ml.segmentation.SegformerB3Mapper
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.segmentation.YoloSegPostProcessor
import com.fitfolio.core.ml.vision.CutoutVisualDescriptors
import com.fitfolio.core.ml.vision.FashionSigLipPreprocessor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GarmentTagFallbackRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SegmentationAndClassificationUpgradeTest {

    private fun resolveAssetsDir(): File {
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (File(candidate, FashionPromptClassifier.BIN_ASSET_NAME).isFile) {
                return candidate
            }
            cursor = cursor.parentFile
        }
        error("Could not locate app/src/main/assets/${FashionPromptClassifier.BIN_ASSET_NAME}")
    }

    private fun fillLogitRegion(
        logits: FloatArray,
        label: Int,
        xStart: Int,
        xEnd: Int,
        yStart: Int,
        yEnd: Int,
        score: Float = 8.0f,
    ) {
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        for (y in yStart..yEnd) {
            for (x in xStart..xEnd) {
                val pos = y * SegformerPostProcessor.LOGIT_SIZE + x
                for (c in 0 until SegformerPostProcessor.NUM_LABELS) {
                    logits[c * spatial + pos] = if (c == label) score else -4.0f
                }
            }
        }
    }

    @Test
    fun portraitOutfitSplitReassignsDenimIslandAndHealsBeltAndKeepsPairOfShoes() {
        val srcW = 256
        val srcH = 512
        val bmp = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(240, 240, 240))
        val paint = Paint()

        // Upper shirt (black) mapped to portrait y in [72..200] (128-grid y in [18..50])
        paint.color = Color.rgb(20, 20, 20)
        canvas.drawRect(76f, 72f, 180f, 204f, paint)
        // Waistband / belt (dark charcoal-navy) at y in [204..220] (128-grid y in [51..54])
        paint.color = Color.rgb(55, 68, 85)
        canvas.drawRect(84f, 204f, 172f, 220f, paint)
        // Blue denim jeans at y in [220..420] (128-grid y in [55..104])
        paint.color = Color.rgb(69, 81, 118)
        canvas.drawRect(84f, 220f, 172f, 420f, paint)
        // Two horizontally separated shoes at y in [432..484] (128-grid y in [108..120])
        paint.color = Color.rgb(50, 50, 54)
        canvas.drawRect(88f, 432f, 110f, 484f, paint)
        canvas.drawRect(144f, 432f, 166f, 484f, paint)

        val logits = FloatArray(SegformerPostProcessor.NUM_LABELS * 128 * 128) { -4.0f }
        fillLogitRegion(logits, 0, 0, 127, 0, 127, score = 6.0f)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 38, 90, 18, 50)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_BELT, 42, 85, 51, 54)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_PANTS, 42, 85, 55, 104)
        // Reproduce Pixel 10a bug: right-leg jeans island mislabeled UPPER_CLOTHES below shirt
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 68, 84, 68, 86)
        // Two separated shoes + 1px noise speck
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_LEFT_SHOE, 44, 54, 108, 120)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_RIGHT_SHOE, 72, 82, 108, 120)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_LEFT_SHOE, 10, 10, 114, 114)

        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        )
        bmp.recycle()

        val topPart = parts.find { it.slotHint == GarmentSlot.TOP }!!
        val bottomPart = parts.find { it.slotHint == GarmentSlot.BOTTOM }!!
        val footPart = parts.find { it.slotHint == GarmentSlot.FOOTWEAR }!!

        try {
            // 1. TOP must NOT contain the detached blue denim jeans island
            val topPixels = IntArray(topPart.cutoutBitmap.width * topPart.cutoutBitmap.height)
            topPart.cutoutBitmap.getPixels(topPixels, 0, topPart.cutoutBitmap.width, 0, 0, topPart.cutoutBitmap.width, topPart.cutoutBitmap.height)
            val blueLeakPixels = topPixels.count { argb ->
                val a = (argb ushr 24) and 0xFF
                val r = (argb ushr 16) and 0xFF
                val b = argb and 0xFF
                a > 128 && (b - r) > 15
            }
            assertEquals("Detached jeans island leaked into TOP ($blueLeakPixels px)", 0, blueLeakPixels)
            assertTrue("TOP height unexpectedly spans into pants: ${topPart.cutoutBitmap.height}", topPart.cutoutBitmap.height < 220)

            // 2. BOTTOM must preserve waistband (BELT) and absorb the reassigned right-leg denim island
            assertTrue("BOTTOM missing waistband height (${bottomPart.cutoutBitmap.height})", bottomPart.cutoutBitmap.height >= 190)
            val botW = bottomPart.cutoutBitmap.width
            val botH = bottomPart.cutoutBitmap.height
            val botPixels = IntArray(botW * botH)
            bottomPart.cutoutBitmap.getPixels(botPixels, 0, botW, 0, 0, botW, botH)
            val midY = botH / 2
            var rightLegOpaque = 0
            for (x in (botW * 0.6).toInt() until botW) {
                if (((botPixels[midY * botW + x] ushr 24) and 0xFF) > 128) rightLegOpaque++
            }
            assertTrue("Right jeans leg island not recovered into BOTTOM", rightLegOpaque >= 10)

            // 3. FOOTWEAR must preserve BOTH shoes and drop the 1px speck at x=10
            assertTrue("FOOTWEAR cutout widened by 1px speck: ${footPart.cutoutBitmap.width}", footPart.cutoutBitmap.width < 110)
            val fw = footPart.cutoutBitmap.width
            val fh = footPart.cutoutBitmap.height
            val fwPixels = IntArray(fw * fh)
            footPart.cutoutBitmap.getPixels(fwPixels, 0, fw, 0, 0, fw, fh)
            var leftShoePx = 0
            var rightShoePx = 0
            for (y in 0 until fh) {
                for (x in 0 until fw) {
                    if (((fwPixels[y * fw + x] ushr 24) and 0xFF) > 128) {
                        if (x < fw / 3) leftShoePx++
                        if (x > (fw * 2) / 3) rightShoePx++
                    }
                }
            }
            assertTrue("Left shoe lost ($leftShoePx)", leftShoePx > 50)
            assertTrue("Right shoe lost ($rightShoePx)", rightShoePx > 50)
        } finally {
            parts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun openFrontJacketPreservesBothLapelsInTop() {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.rgb(38, 42, 50) }
        // Left & right open-front lapels overlapping in Y (`40..184`)
        canvas.drawRect(60f, 40f, 112f, 184f, paint)
        canvas.drawRect(144f, 40f, 196f, 184f, paint)

        val logits = FloatArray(SegformerPostProcessor.NUM_LABELS * 128 * 128) { -4.0f }
        fillLogitRegion(logits, 0, 0, 127, 0, 127, score = 6.0f)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 30, 56, 20, 92)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 72, 98, 20, 92)

        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        )
        bmp.recycle()

        val top = parts.find { it.slotHint == GarmentSlot.TOP }!!
        try {
            assertTrue("Open-front jacket collapsed to 1 lapel: width=${top.cutoutBitmap.width}", top.cutoutBitmap.width >= 115)
        } finally {
            parts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun singleGarmentFilterDoesNotSliceCloseupShoeWithZeroSkin() {
        val w = 200
        val h = 100
        val pixels = IntArray(w * h) { Color.TRANSPARENT }
        for (y in 20 until 80) {
            for (x in 30 until 170) {
                pixels[y * w + x] = Color.argb(255, 225, 225, 228)
            }
        }
        val labelMap = IntArray(128 * 128) { 0 }
        for (y in 25 until 60) {
            for (x in 20 until 110) {
                labelMap[y * 128 + x] = SegformerPostProcessor.LABEL_UPPER_CLOTHES
            }
        }
        for (y in 60 until 102) {
            for (x in 20 until 110) {
                labelMap[y * 128 + x] = SegformerPostProcessor.LABEL_LEFT_SHOE
            }
        }

        val beforeOpaque = pixels.count { ((it ushr 24) and 0xFF) > 128 }
        SegformerPostProcessor.applySingleGarmentFilter(pixels, w, h, labelMap)
        val afterOpaque = pixels.count { ((it ushr 24) and 0xFF) > 128 }

        assertTrue(
            "Close-up shoe without human skin was sliced ($afterOpaque / $beforeOpaque)",
            afterOpaque >= beforeOpaque * 0.90,
        )
    }

    @Test
    fun fashionSigLipCroppedPreprocessorExpandsPaddedCutoutWith6PercentMargin() {
        val size = 200
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { color = Color.rgb(220, 20, 20) }
        // Small 40x80 red shirt inside large 200x200 transparent frame
        canvas.drawRect(80f, 60f, 120f, 140f, paint)

        val nchw = FashionSigLipPreprocessor.toCroppedNormalizedNchw(bmp)
        bmp.recycle()

        val plane = FashionSigLipPreprocessor.INPUT_WIDTH * FashionSigLipPreprocessor.INPUT_HEIGHT
        // Corner (2, 2) must stay pure white (#FFFFFF -> 1.0f normalized) inside 6% safety border
        val cornerR = nchw[2 * 224 + 2]
        val cornerG = nchw[plane + 2 * 224 + 2]
        assertTrue("Corner should be white margin, got R=$cornerR G=$cornerG", cornerR > 0.95f && cornerG > 0.95f)

        // Expanded tight crop places the 40x80 tall garment from y~14..210 in 224x224 canvas
        val upperIdx = 28 * 224 + 112
        val upperR = nchw[upperIdx]
        val upperG = nchw[plane + upperIdx]
        assertTrue(
            "Cropped preprocessor did not expand garment vertically to y=28 (R=$upperR G=$upperG)",
            upperR > 0.5f && upperG < -0.4f,
        )
    }

    @Test
    fun lumenCutoutPostProcessorLetterboxesPortraitAndClampsPerimeter() {
        val srcW = 1024
        val srcH = 2048
        val bmp = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(40, 90, 160))

        val encoded = LumenCutoutPostProcessor.encodeInt8Rgb(
            sourceBitmap = bmp,
            side = LumenCutoutPostProcessor.HIGH_RES_SIDE,
            scale = LumenCutoutPostProcessor.SCALE_1024,
        )
        val box = LumenCutoutPostProcessor.computeLetterboxBox(srcW, srcH, LumenCutoutPostProcessor.HIGH_RES_SIDE)
        assertEquals(256, box.offsetX)
        assertEquals(512, box.contentW)
        assertEquals(1024, box.contentH)

        // Encoded left padding bar (x=0, y=500) must equal neutral #808080 -> signed ~1
        val padBase = (500 * 1024 + 0) * 3
        assertTrue(kotlin.math.abs(encoded[padBase].toInt()) <= 2)

        // Build foreground mask = 127 strictly inside LetterboxBox and -128 in outer padding bars
        val mask = ByteArray(1024 * 1024) { (-128).toByte() }
        for (y in box.offsetY until (box.offsetY + box.contentH)) {
            val row = y * 1024
            for (x in box.offsetX until (box.offsetX + box.contentW)) {
                mask[row + x] = 127
            }
        }

        val cutout = LumenCutoutPostProcessor.applyInt8MaskToBitmap(bmp, mask, 1024)!!
        bmp.recycle()
        try {
            assertEquals(srcW, cutout.width)
            assertEquals(srcH, cutout.height)
            // Perimeter pixels x=0 and x=srcW-1 must NOT bleed -128 gray bar alpha!
            val leftPerimeterAlpha = (cutout.getPixel(0, 1000) ushr 24) and 0xFF
            val rightPerimeterAlpha = (cutout.getPixel(srcW - 1, 1000) ushr 24) and 0xFF
            assertTrue("Left perimeter lost alpha ($leftPerimeterAlpha)", leftPerimeterAlpha >= 205)
            assertTrue("Right perimeter lost alpha ($rightPerimeterAlpha)", rightPerimeterAlpha >= 205)
        } finally {
            cutout.recycle()
        }
    }

    @Test
    fun segformerDefaultResizeMatchesNativeGeometryAndOptionalLetterboxWorks() {
        val portrait = Bitmap.createBitmap(128, 256, Bitmap.Config.ARGB_8888)
        portrait.eraseColor(Color.rgb(200, 100, 50))

        val (defaultNchw, defaultSpec) = SegformerPostProcessor.toLetterboxedNchw(portrait)
        assertTrue(defaultSpec.isFullFrame)
        assertEquals(3 * 512 * 512, defaultNchw.size)

        val (lbNchw, lbSpec) = SegformerPostProcessor.toLetterboxedNchw(portrait, preserveAspect = true)
        portrait.recycle()
        assertFalse(lbSpec.isFullFrame)
        assertEquals(128, lbSpec.offsetX)
        assertEquals(256, lbSpec.contentW)
        assertEquals(512, lbSpec.contentH)
        // Letterboxed left bar stays zero post-normalization
        assertEquals(0f, lbNchw[256 * 512 + 10], 1e-5f)
    }

    @Test
    fun fashionPromptClassifierCalibrationMarginLegalFitDenimTwoToneAndOod() {
        val assetsDir = resolveAssetsDir()
        val classifier = FashionPromptClassifier { name -> File(assetsDir, name).inputStream() }
        val bank = classifier.ensureLoaded()
        val dim = bank.dim

        // 1. Minimalist Sneaker + injected RELAXED_OVERSIZED signal -> fit MUST stay slot-legal (not RELAXED_OVERSIZED)
        val sneakerCentroid = bank.subcategoryLabels.first { it.key == "Minimalist Sneaker" }.centroidUnit.copyOf()
        val oversizedCentroid = bank.fitLabels.first { it.key == GarmentFit.RELAXED_OVERSIZED.name }.centroidUnit
        val combinedSneaker = FloatArray(dim) { d -> sneakerCentroid[d] * 0.85f + oversizedCentroid[d] * 0.35f }
        val sneakerResult = classifier.classify(
            embedding = combinedSneaker,
            allowedSlots = setOf(GarmentSlot.FOOTWEAR),
            visualHints = VisualClassificationHints(primaryColor = ColorBucket.WHITE, secondaryColor = ColorBucket.BLACK),
        )
        assertEquals("Minimalist Sneaker", sneakerResult.predictedSubCategory)
        assertEquals(GarmentSlot.FOOTWEAR, sneakerResult.predictedSlot)
        assertNotEquals(GarmentFit.RELAXED_OVERSIZED, sneakerResult.predictedFit)
        assertTrue("Expected calibrated confidence > 0.45f, got ${sneakerResult.subcategoryConfidence}", sneakerResult.subcategoryConfidence > 0.45f)
        assertTrue("Expected positive calibrated margin, got ${sneakerResult.subcategoryMargin}", sneakerResult.subcategoryMargin > 0f)

        // 2. Baggy Jeans + DARK_DENIM color hint -> Denim fabric
        val jeansCentroid = bank.subcategoryLabels.first { it.key == "Baggy Jeans" }.centroidUnit.copyOf()
        val jeansResult = classifier.classify(
            embedding = jeansCentroid,
            allowedSlots = setOf(GarmentSlot.BOTTOM),
            visualHints = VisualClassificationHints(primaryColor = ColorBucket.DARK_DENIM, aspectRatio = 0.50f),
        )
        assertEquals("Baggy Jeans", jeansResult.predictedSubCategory)
        assertEquals(FabricClass.DENIM, jeansResult.predictedFabric)

        // 3. Mathematically orthogonal OOD unit vector (zero dot product with all 144 prompts) -> suppressed by relevance gate
        val ood = orthogonalUnitVector(bank.matrixFloat32, bank.numPrompts, dim)
        val oodResult = classifier.classify(ood)
        assertTrue(
            "OOD embedding must have near-zero calibrated confidence, got ${oodResult.subcategoryConfidence}",
            oodResult.subcategoryConfidence < 0.05f,
        )
    }

    @Test
    fun cutoutVisualDescriptorsDifferentiatesSolidVsStriped() {
        val solid = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        solid.eraseColor(Color.rgb(25, 38, 66))
        val solidHints = CutoutVisualDescriptors.extract(solid)!!
        solid.recycle()
        assertEquals(1f, solidHints.aspectRatio ?: -1f, 0.02f)
        assertTrue("Expected low chroma std for solid navy, got ${solidHints.interiorChromaStd}", (solidHints.interiorChromaStd ?: 1f) < 0.01f)
        assertTrue("Expected low high-freq lum delta for solid navy, got ${solidHints.highFreqLumDelta}", (solidHints.highFreqLumDelta ?: 1f) < 0.01f)

        val striped = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(striped)
        val dark = Paint().apply { color = Color.rgb(20, 30, 58) }
        val light = Paint().apply { color = Color.rgb(240, 240, 240) }
        for (band in 0 until 16) {
            canvas.drawRect(0f, band * 8f, 128f, (band + 1) * 8f, if (band % 2 == 0) dark else light)
        }
        val stripedHints = CutoutVisualDescriptors.extract(striped)!!
        striped.recycle()
        assertTrue(
            "Expected striped high freq lum delta above 0.025f solid gate (>0.06f), got ${stripedHints.highFreqLumDelta}",
            (stripedHints.highFreqLumDelta ?: 0f) > 0.06f,
        )
    }

    @Test
    fun calibratedEdgeAiThresholdAndWifiLumenCutoutEnqueueWork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val storage = StoragePaths.fromContext(context, databaseName = "upgrade_wm_test.db").apply { ensureDirectories() }
        val manager = DefaultModelManager(
            context = context,
            storagePaths = storage,
            downloader = ModelFileDownloader(storage, OkHttpClient()),
        )
        manager.setEdgeAiEnabled(true)

        val genAiClient = object : OnDeviceGenAiClient {
            override suspend fun generateStructuredJson(prompt: String): String =
                """{"subCategory":"Oxford Button-Down","slot":"TOP","fabric":"OXFORD_POPLIN","fit":"REGULAR","formality":4,"rationale":"Collar placket"}"""
            override suspend fun generateOneLineTip(prompt: String): String = "Classic clean layers."
        }
        val advisor = DefaultEdgeAiAdvisor(
            modelManager = manager,
            capabilityProbe = EdgeAiCapabilityProbe { EdgeAiCapability.AVAILABLE },
            genAiClient = genAiClient,
        )

        // Calibrated low confidence (< 0.65) triggers fallback
        val lowCalibrated = advisor.suggestLowConfidenceTags(
            GarmentTagFallbackRequest(
                primaryColor = ColorBucket.WHITE,
                confidence = 0.58f,
                confidenceMargin = 0.30f,
                isCalibratedConfidence = true,
            ),
        )
        assertNotNull(lowCalibrated)
        assertTrue(lowCalibrated!!.usedEdgeAi)

        // Narrow margin (< 0.18) triggers fallback even if top1 >= 0.65
        val narrowMargin = advisor.suggestLowConfidenceTags(
            GarmentTagFallbackRequest(
                primaryColor = ColorBucket.BLACK,
                confidence = 0.72f,
                confidenceMargin = 0.10f,
                isCalibratedConfidence = true,
            ),
        )
        assertNotNull(narrowMargin)

        // High confidence + wide margin skips fallback
        val confident = advisor.suggestLowConfidenceTags(
            GarmentTagFallbackRequest(
                primaryColor = ColorBucket.BLACK,
                confidence = 0.90f,
                confidenceMargin = 0.45f,
                isCalibratedConfidence = true,
            ),
        )
        assertNull(confident)

        // Legacy uncalibrated default (0.12f) stays suppressed unless marked calibrated
        val legacy = advisor.suggestLowConfidenceTags(
            GarmentTagFallbackRequest(
                primaryColor = ColorBucket.BLACK,
                confidence = 0.12f,
                isCalibratedConfidence = false,
            ),
        )
        assertNull(legacy)

        // ModelManager.enqueueWifiModelDownload respects lumenCutoutEnabled flag
        manager.setLumenCutoutEnabled(false)
        assertFalse(
            "LUMEN_CUTOUT must not be included when disabled",
            manager.buildWifiModelKinds(includeOutfitSplitter = true, visionKind = ModelKind.FASHION_SIGLIP_Q4F16)
                .contains(ModelKind.LUMEN_CUTOUT),
        )
        val reqNoLumen = manager.enqueueWifiModelDownload(includeOutfitSplitter = true, visionKind = ModelKind.FASHION_SIGLIP_Q4F16)
        val infoNoLumen = WorkManager.getInstance(context).getWorkInfosForUniqueWork(DefaultModelManager.UNIQUE_WORK_NAME).get().single()
        assertEquals(reqNoLumen, infoNoLumen.id)
        assertEquals(WorkInfo.State.ENQUEUED, infoNoLumen.state)

        manager.setLumenCutoutEnabled(true)
        val kindsWithLumen = manager.buildWifiModelKinds(includeOutfitSplitter = true, visionKind = ModelKind.FASHION_SIGLIP_Q4F16)
        assertTrue(
            "LUMEN_CUTOUT must be queued when enabled",
            kindsWithLumen.contains(ModelKind.LUMEN_CUTOUT),
        )
        val reqWithLumen = manager.enqueueWifiModelDownload(includeOutfitSplitter = true, visionKind = ModelKind.FASHION_SIGLIP_Q4F16)
        val infoWithLumen = WorkManager.getInstance(context).getWorkInfosForUniqueWork(DefaultModelManager.UNIQUE_WORK_NAME).get().single()
        assertEquals(reqWithLumen, infoWithLumen.id)
        assertEquals(WorkInfo.State.ENQUEUED, infoWithLumen.state)
    }

    @Test
    fun optionalModelQueueStateSurvivesRefreshStatusAndResetsOnCancel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val storage = StoragePaths.fromContext(context, databaseName = "queue_refresh_test.db").apply {
            modelsDir.deleteRecursively()
            ensureDirectories()
        }
        try {
            val requiredKinds = listOf(ModelKind.FASHION_SIGLIP_Q4F16, ModelKind.SEGFORMER_B0_CLOTHES)
            for (kind in requiredKinds) {
                val spec = ModelCatalog.specFor(kind)
                RandomAccessFile(File(storage.modelsDir, spec.fileName), "rw").use { raf ->
                    raf.setLength(spec.primaryChecksum.expectedSizeBytes)
                }
            }
            val manager = DefaultModelManager(
                context = context,
                storagePaths = storage,
                downloader = ModelFileDownloader(storage, OkHttpClient()),
            )
            assertTrue(manager.status.value.allRequiredReady)
            assertEquals(ModelDownloadState.READY, manager.status.value.downloadState)

            manager.enqueueOptionalModelDownload(setOf(ModelKind.LUMEN_CUTOUT))
            assertEquals(ModelDownloadState.QUEUED_WIFI, manager.status.value.downloadState)
            val queuedMsg = manager.status.value.statusMessage
            assertNotNull(queuedMsg)

            // Refresh status & pref toggles must NOT clobber active QUEUED_WIFI optional download state
            manager.refreshStatus()
            manager.setEdgeAiEnabled(true)
            assertEquals(ModelDownloadState.QUEUED_WIFI, manager.status.value.downloadState)
            assertEquals(queuedMsg, manager.status.value.statusMessage)

            // Cancelling downloads clears QUEUED_WIFI cleanly back to READY (since core models are present)
            manager.cancelDownloads()
            assertEquals(ModelDownloadState.READY, manager.status.value.downloadState)
            assertNull(manager.status.value.statusMessage)
        } finally {
            storage.modelsDir.deleteRecursively()
        }
    }

    @Test
    fun edgeAiAdvisorUsesMultimodalCutoutRecyclesBitmapAndEnforcesSlotLegalConstraints() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = StoragePaths.fromContext(context, databaseName = "edge_ai_mm_test.db").apply {
            cutoutsDir.deleteRecursively()
            ensureDirectories()
        }
        val manager = DefaultModelManager(
            context = context,
            storagePaths = storage,
            downloader = ModelFileDownloader(storage, OkHttpClient()),
        ).apply { setEdgeAiEnabled(true) }

        try {
            val cutoutFile = File(storage.cutoutsDir, "test_sneaker.webp")
            val srcBmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
                Canvas(this).drawRect(120f, 120f, 520f, 380f, Paint().apply { color = Color.rgb(242, 242, 242) })
            }
            cutoutFile.outputStream().use { out ->
                @Suppress("DEPRECATION")
                srcBmp.compress(Bitmap.CompressFormat.WEBP, 90, out)
            }
            srcBmp.recycle()

            var imageCalls = 0
            var textCalls = 0
            var capturedBitmap: Bitmap? = null
            var capturedCornerPixel = 0
            var capturedW = 0
            var capturedH = 0
            var nextJsonResponse =
                """{"subCategory":"Minimalist Sneaker","slot":"FOOTWEAR","fabric":"DENIM","fit":"RELAXED_OVERSIZED","pattern":"SOLID","rationale":"Clean leather sneaker"}"""

            val client = object : OnDeviceGenAiClient {
                override suspend fun generateStructuredJson(prompt: String): String {
                    textCalls++
                    return nextJsonResponse
                }

                override suspend fun generateOneLineTip(prompt: String): String = "Great pair."

                override suspend fun generateStructuredJsonWithImage(prompt: String, bitmap: Bitmap): String {
                    imageCalls++
                    capturedBitmap = bitmap
                    capturedW = bitmap.width
                    capturedH = bitmap.height
                    capturedCornerPixel = bitmap.getPixel(0, 0)
                    return nextJsonResponse
                }
            }
            val advisor = DefaultEdgeAiAdvisor(
                modelManager = manager,
                capabilityProbe = EdgeAiCapabilityProbe { EdgeAiCapability.AVAILABLE },
                genAiClient = client,
                storagePaths = storage,
            )

            val suggestion = advisor.suggestLowConfidenceTags(
                GarmentTagFallbackRequest(
                    primaryColor = ColorBucket.WHITE,
                    detectedSlot = GarmentSlot.FOOTWEAR,
                    candidateSubCategory = "Two-Tone Sneaker",
                    confidence = 0.41f,
                    confidenceMargin = 0.01f,
                    isCalibratedConfidence = true,
                    imageCutoutPath = "test_sneaker.webp",
                ),
            )
            assertNotNull(suggestion)
            assertEquals(1, imageCalls)
            assertEquals(0, textCalls)
            assertTrue("Expected bounded <=512px width, got $capturedW", capturedW in 1..512)
            assertTrue("Expected bounded <=512px height, got $capturedH", capturedH in 1..512)
            assertEquals("Expected opaque #FFFFFF background on corner", Color.WHITE, capturedCornerPixel)
            assertTrue("Edge-AI prompt bitmap was not recycled", capturedBitmap!!.isRecycled)

            // Slot-legal sanitization prevents DENIM / RELAXED_OVERSIZED on Minimalist Sneaker
            assertEquals("Minimalist Sneaker", suggestion!!.subCategory)
            assertEquals(GarmentSlot.FOOTWEAR, suggestion.slot)
            assertEquals(FabricClass.LEATHER_SUEDE, suggestion.fabric)
            assertEquals(GarmentFit.REGULAR, suggestion.fit)

            // Degenerate JSON containing only slot-illegal tokens on FOOTWEAR returns null
            nextJsonResponse = """{"fabric":"DENIM","fit":"RELAXED_OVERSIZED"}"""
            val illegalOnly = advisor.suggestLowConfidenceTags(
                GarmentTagFallbackRequest(
                    primaryColor = ColorBucket.WHITE,
                    detectedSlot = GarmentSlot.FOOTWEAR,
                    confidence = 0.30f,
                    isCalibratedConfidence = true,
                ),
            )
            assertNull(illegalOnly)
        } finally {
            storage.cutoutsDir.deleteRecursively()
        }
    }

    @Test
    fun contrastTwoToneIgnoresLightGraySoleAndSegformerExcludesBagAndPhantomBottom() {
        val assetsDir = resolveAssetsDir()
        val classifier = FashionPromptClassifier { name -> File(assetsDir, name).inputStream() }
        val bank = classifier.ensureLoaded()
        val dim = bank.dim
        val minCentroid = bank.subcategoryLabels.first { it.key == "Minimalist Sneaker" }.centroidUnit
        val twoCentroid = bank.subcategoryLabels.first { it.key == "Two-Tone Sneaker" }.centroidUnit

        // Pick largest weight toward Two-Tone Sneaker where unhinted top-1 is still Minimalist Sneaker
        var nearBoundary: FloatArray? = null
        for (step in 19 downTo 1) {
            val t = step * 0.05f
            val candidate = FloatArray(dim) { i -> (1f - t) * minCentroid[i] + t * twoCentroid[i] }
            val probe = classifier.classify(candidate, allowedSlots = setOf(GarmentSlot.FOOTWEAR))
            if (probe.predictedSubCategory == "Minimalist Sneaker") {
                nearBoundary = candidate
                break
            }
        }
        val blended = nearBoundary ?: minCentroid

        // Near-neutral sole shading (WHITE + LIGHT_GRAY, deltaE < 28) keeps Minimalist Sneaker
        val nearNeutralPred = classifier.classify(
            embedding = blended,
            allowedSlots = setOf(GarmentSlot.FOOTWEAR),
            visualHints = VisualClassificationHints(
                primaryColor = ColorBucket.WHITE,
                secondaryColor = ColorBucket.LIGHT_GRAY,
            ),
        )
        assertEquals("Minimalist Sneaker", nearNeutralPred.predictedSubCategory)

        // High-contrast colorway (WHITE + BLACK, deltaE >= 28) promotes Two-Tone Sneaker
        val highContrastPred = classifier.classify(
            embedding = blended,
            allowedSlots = setOf(GarmentSlot.FOOTWEAR),
            visualHints = VisualClassificationHints(
                primaryColor = ColorBucket.WHITE,
                secondaryColor = ColorBucket.BLACK,
            ),
        )
        assertEquals("Two-Tone Sneaker", highContrastPred.predictedSubCategory)

        // Half-body portrait with shirt + yellow detached corner island + crossbody bag (NO BOTTOM present)
        val srcW = 256
        val srcH = 512
        val bmp = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(240, 240, 240))
        val paint = Paint()
        paint.color = Color.rgb(20, 20, 20)
        canvas.drawRect(60f, 80f, 196f, 240f, paint) // black shirt
        paint.color = Color.rgb(180, 90, 40)
        canvas.drawRect(130f, 160f, 180f, 240f, paint) // brown leather crossbody bag on right hip
        paint.color = Color.rgb(230, 210, 40)
        canvas.drawRect(10f, 340f, 54f, 404f, paint) // unrelated yellow bottom-left corner prop

        val logits = FloatArray(SegformerPostProcessor.NUM_LABELS * 128 * 128) { -4.0f }
        fillLogitRegion(logits, 0, 0, 127, 0, 127, score = 6.0f)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 30, 98, 20, 60)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_BAG, 65, 90, 40, 60, score = 9.0f)
        // Detached mislabeled UPPER_CLOTHES island far below shirt when BOTTOM does NOT exist
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 5, 27, 85, 101)

        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        )
        bmp.recycle()
        try {
            assertTrue("Must NOT fabricate phantom BOTTOM slot", parts.none { it.slotHint == GarmentSlot.BOTTOM })
            val top = parts.find { it.slotHint == GarmentSlot.TOP }!!
            val px = IntArray(top.cutoutBitmap.width * top.cutoutBitmap.height)
            top.cutoutBitmap.getPixels(px, 0, top.cutoutBitmap.width, 0, 0, top.cutoutBitmap.width, top.cutoutBitmap.height)
            val brownBagPx = px.count { argb ->
                val a = (argb ushr 24) and 0xFF
                val r = (argb ushr 16) and 0xFF
                val b = argb and 0xFF
                a > 128 && (r - b) > 80
            }
            assertEquals("Crossbody bag pixels leaked into TOP cutout ($brownBagPx px)", 0, brownBagPx)
        } finally {
            parts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun `segformerB3 color aware layer extraction keeps symmetric open jacket and separates grey hoodie from green vest`() {
        val w = 256
        val h = 256
        val side = SegformerPostProcessor.LOGIT_SIZE
        val spatial = side * side
        val greenVestRgb = Color.rgb(73, 85, 71)
        val greyHoodieRgb = Color.rgb(164, 163, 161)

        // Vest sits on chest flanks x=[34..47] & x=[80..93], y=[28..76];
        // grey hoodie occupies center chest x=[50..77] plus exposed outer sleeves x=[18..33] & x=[94..109], plus hood y=[10..27]
        val srcBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        srcBmp.eraseColor(Color.WHITE)
        val canvas = Canvas(srcBmp)
        val paint = Paint()
        paint.color = greyHoodieRgb
        // Hoodie torso + hood + left/right sleeves (scale x2 from 128 -> 256)
        canvas.drawRect(98f, 56f, 158f, 154f, paint)
        canvas.drawRect(94f, 20f, 162f, 56f, paint)
        canvas.drawRect(36f, 64f, 68f, 150f, paint)
        canvas.drawRect(188f, 64f, 220f, 150f, paint)
        paint.color = greenVestRgb
        canvas.drawRect(68f, 56f, 96f, 154f, paint)
        canvas.drawRect(160f, 56f, 188f, 154f, paint)

        val logits47 = FloatArray(SegformerB3Mapper.B3_NUM_LABELS * spatial) { -8f }
        for (y in 0 until side) {
            for (x in 0 until side) {
                val pos = y * side + x
                val inLeftVest = x in 34..47 && y in 28..76
                val inRightVest = x in 80..93 && y in 28..76
                val inCenterHoodie = x in 49..78 && y in 28..76
                val inHood = x in 47..80 && y in 10..27
                val inLeftSleeve = x in 18..33 && y in 32..74
                val inRightSleeve = x in 94..109 && y in 32..74
                val cls = when {
                    inLeftVest || inRightVest -> 5 // jacket/vest
                    inCenterHoodie -> 2 // inner top/hoodie
                    inHood -> 28 // hood adjacent to vest & hoodie
                    inLeftSleeve || inRightSleeve -> 32 // exposed grey sleeves next to vest
                    else -> 0 // background
                }
                logits47[cls * spatial + pos] = 9f
            }
        }

        val guideRgb128 = SegformerPostProcessor.buildGuideRgb128FromBitmap(
            srcBmp,
            SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
        )
        val canonical19 = SegformerB3Mapper.project47LogitsToCanonical19WithLayer(logits47, guideRgb128)
        assertEquals(SegformerPostProcessor.LAYER_NUM_LABELS * spatial, canonical19.size)

        val parts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = srcBmp,
            logitsNchw = canonical19,
            includeAccessories = false,
        )
        srcBmp.recycle()
        try {
            val layer = parts.find { it.slotHint == GarmentSlot.LAYER }
            val top = parts.find { it.slotHint == GarmentSlot.TOP }
            assertNotNull("Expected open green vest as GarmentSlot.LAYER", layer)
            assertNotNull("Expected inner grey hoodie as GarmentSlot.TOP", top)
            // Symmetric vest must span BOTH left and right flanks (~68..188 out of 256)
            assertTrue(
                "Open vest LAYER must keep both left & right panels, width=${layer!!.boundingBoxRight - layer.boundingBoxLeft}",
                (layer.boundingBoxRight - layer.boundingBoxLeft) >= 100,
            )
            // Grey hoodie sleeves + hood stay routed to TOP (~36..220 out of 256), never merged into green vest
            assertTrue(
                "Grey hoodie TOP must keep its sleeves across vest width, width=${top!!.boundingBoxRight - top.boundingBoxLeft}",
                (top.boundingBoxRight - top.boundingBoxLeft) >= 150,
            )
        } finally {
            parts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun `ortSegmenter repairs halfCut yolo layer with symmetric segformer layer and preserves occluded inner tank`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = StoragePaths.fromContext(context, databaseName = "fusion_test.db").apply { ensureDirectories() }
        val manager = DefaultModelManager(
            context = context,
            storagePaths = storage,
            downloader = ModelFileDownloader(storage, OkHttpClient()),
        )
        val segmenter = OrtSegformerOutfitSegmenter(manager)

        fun dummyPart(slot: GarmentSlot, l: Int, t: Int, r: Int, b: Int, px: Int): SegmentedOutfitPart {
            val bmp = Bitmap.createBitmap((r - l).coerceAtLeast(16), (b - t).coerceAtLeast(16), Bitmap.Config.ARGB_8888)
            return SegmentedOutfitPart(slot, bmp, l, t, r, b, px)
        }

        val yoloHalfParts = listOf(
            // YOLO famously detects only left half of open brown jacket [106..297]
            dummyPart(GarmentSlot.LAYER, 106, 40, 297, 390, 42_000),
            dummyPart(GarmentSlot.TOP, 220, 85, 340, 280, 12_000),
            dummyPart(GarmentSlot.BOTTOM, 130, 385, 445, 960, 180_000),
        )
        assertTrue(segmenter.yoloNeedsUpperOrLayerRepair(yoloHalfParts))

        val segformerParts = listOf(
            // SegFormer-B3 recovers full symmetrical left+right panels [105..495]
            dummyPart(GarmentSlot.LAYER, 105, 40, 495, 395, 62_000),
            dummyPart(GarmentSlot.TOP, 225, 85, 335, 280, 10_000), // 5.5% of wide pants area
            dummyPart(GarmentSlot.BOTTOM, 135, 390, 440, 955, 170_000),
        )
        val fused = segmenter.fuseYoloAndSegformerParts(yoloHalfParts, segformerParts)
        try {
            val fusedLayer = fused.first { it.slotHint == GarmentSlot.LAYER }
            assertEquals(105, fusedLayer.boundingBoxLeft)
            assertEquals(495, fusedLayer.boundingBoxRight)
            val fusedBottom = fused.first { it.slotHint == GarmentSlot.BOTTOM }
            assertEquals(130, fusedBottom.boundingBoxLeft) // YOLO pants preserved cleanly

            // Verify PhotoKindClassifier preserves occluded small inner tank alongside open LAYER + wide jeans
            val decision = PhotoKindClassifier.classify(fused, imageWidth = 576, imageHeight = 1024)
            assertEquals(DetectedPhotoKind.OUTFIT_PHOTO, decision.kind)
            assertTrue(
                "Occluded inner tank (5.5% of wide pants) must stay when GarmentSlot.LAYER is present",
                decision.selectedOutfitParts.any { it.slotHint == GarmentSlot.TOP },
            )
            assertTrue(decision.selectedOutfitParts.any { it.slotHint == GarmentSlot.LAYER })
            assertTrue(decision.selectedOutfitParts.any { it.slotHint == GarmentSlot.BOTTOM })
        } finally {
            fused.forEach { if (!it.cutoutBitmap.isRecycled) it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun `yoloHighConfBagMask ignores weak boxes and projects confident crossbody bag`() {
        val out0 = FloatArray(YoloSegPostProcessor.NUM_BOX_FEATURES * YoloSegPostProcessor.NUM_ANCHORS)
        val protos = FloatArray(YoloSegPostProcessor.PROTO_CHANNELS * YoloSegPostProcessor.PROTO_SIZE * YoloSegPostProcessor.PROTO_SIZE)
        val protoPlane = YoloSegPostProcessor.PROTO_SIZE * YoloSegPostProcessor.PROTO_SIZE
        // Anchor 0: weak bag (0.399 < 0.52) -> must return null
        out0[0] = 390f; out0[YoloSegPostProcessor.NUM_ANCHORS] = 200f
        out0[2 * YoloSegPostProcessor.NUM_ANCHORS] = 90f; out0[3 * YoloSegPostProcessor.NUM_ANCHORS] = 160f
        out0[(4 + 12) * YoloSegPostProcessor.NUM_ANCHORS] = 0.399f
        out0[(4 + YoloSegPostProcessor.NUM_CLASSES) * YoloSegPostProcessor.NUM_ANCHORS] = 4f
        for (p in 0 until protoPlane) protos[p] = 2f

        val nullMask = YoloSegPostProcessor.extractHighConfBagMask128(
            output0 = out0,
            protos = protos,
            yoloLetterbox = YoloSegPostProcessor.LetterboxTransform.FULL_FRAME,
        )
        assertNull("Low-confidence YOLO bag (<0.52) must not blot shoulders", nullMask)

        // Elevate confidence to 0.76 -> projects clean bag mask onto 128x128 grid
        out0[(4 + 12) * YoloSegPostProcessor.NUM_ANCHORS] = 0.76f
        val bagMask = YoloSegPostProcessor.extractHighConfBagMask128(
            output0 = out0,
            protos = protos,
            yoloLetterbox = YoloSegPostProcessor.LetterboxTransform.FULL_FRAME,
        )
        assertNotNull(bagMask)
        assertEquals(SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE, bagMask!!.size)
        assertTrue("Confident YOLO bag mask must project positive cells inside box", bagMask.any { it >= 0.8f })
    }

    private fun orthogonalUnitVector(matrix: FloatArray, rows: Int, dim: Int): FloatArray {
        val basis = ArrayList<FloatArray>(rows)
        for (r in 0 until rows) {
            val rowVec = FloatArray(dim) { d -> matrix[r * dim + d] }
            for (b in basis) {
                var dot = 0f
                for (d in 0 until dim) dot += rowVec[d] * b[d]
                for (d in 0 until dim) rowVec[d] -= dot * b[d]
            }
            var nSq = 0.0
            for (d in 0 until dim) nSq += rowVec[d] * rowVec[d]
            if (nSq > 1e-6) {
                val inv = (1.0 / sqrt(nSq)).toFloat()
                for (d in 0 until dim) rowVec[d] *= inv
                basis.add(rowVec)
            }
        }
        val candidate = FloatArray(dim)
        candidate[0] = 1f
        for (attempt in 0 until dim) {
            candidate.fill(0f)
            candidate[attempt] = 1f
            for (b in basis) {
                var dot = 0f
                for (d in 0 until dim) dot += candidate[d] * b[d]
                for (d in 0 until dim) candidate[d] -= dot * b[d]
            }
            var nSq = 0.0
            for (d in 0 until dim) nSq += candidate[d] * candidate[d]
            if (nSq > 1e-4) {
                val inv = (1.0 / sqrt(nSq)).toFloat()
                for (d in 0 until dim) candidate[d] *= inv
                return candidate
            }
        }
        error("Could not construct orthogonal vector in $dim-D space")
    }
}
