package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.classifier.FashionPromptClassifier
import com.fitfolio.core.ml.classifier.GarmentTagConstraints
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.edgeai.EdgeAiCapabilityProbe
import com.fitfolio.core.ml.edgeai.OnDeviceGenAiClient
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.neural.LiteRtVictorCompatibilityScorer
import com.fitfolio.core.ml.neural.VictorHeadBackend
import com.fitfolio.core.ml.neural.VictorRawOutput
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegformerPostProcessor
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.segmentation.YoloSegPostProcessor
import com.fitfolio.core.ml.vision.DefaultGarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionEmbeddingExtractor
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Phase3SlotsAndBatchIngestionTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper
    private lateinit var classifier: FashionPromptClassifier

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "phase3_ml_test.db").apply {
            cutoutsDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
        tempHelper = CameraTempFileHelper(storagePaths)
        val assetsDir = resolveAssetsDir()
        classifier = FashionPromptClassifier { name -> File(assetsDir, name).inputStream() }
    }

    @After
    fun tearDown() {
        storagePaths.cutoutsDir.deleteRecursively()
        storagePaths.cameraTempDir.deleteRecursively()
    }

    private fun resolveAssetsDir(): File {
        var cursor: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cursor != null) {
            val candidate = File(cursor, "app/src/main/assets")
            if (File(candidate, FashionPromptClassifier.BIN_ASSET_NAME).isFile) {
                return candidate
            }
            cursor = cursor.parentFile
        }
        error("Could not locate app/src/main/assets")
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

    private fun testGarment(
        id: String,
        slot: GarmentSlot,
        subCategory: String = "Test $slot",
        color: ColorBucket = ColorBucket.NAVY,
    ): Garment = Garment(
        id = id,
        name = "Test $id",
        slot = slot,
        subCategory = subCategory,
        primaryColor = color,
        lightnessTier = color.defaultLightness,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = CategoryDefaults.forSlot(slot).first().fabric,
        warmth = WarmthTier.LIGHT,
        occasions = setOf(OccasionLane.REGULAR, OccasionLane.OUTING, OccasionLane.DATE),
    )

    private fun embedding768(id: String, seed: Float): GarmentEmbedding {
        val vec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            if (idx == 0) seed else ((idx % 19) - 9) * 0.01f
        }
        val unit = Float16Codec.l2Normalize(vec)
        return GarmentEmbedding(id, Float16Codec.encodeEmbedding(unit))
    }

    private fun createJpeg(targetFile: File, width: Int, height: Int, color: Int): File {
        targetFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(targetFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        val exif = ExifInterface(targetFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "BatchTestCam")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "28/1,36/1,50/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.saveAttributes()
        return targetFile
    }

    @Test
    fun segformerRoutesDressToOnePieceAndOptionalAccessoriesWithoutMisroutingTwoPiece() {
        val srcW = 256
        val srcH = 512
        val bmp = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(245, 245, 245))
        val paint = Paint()

        // Hat at head (128-grid y in [4..15], x in [44..84])
        paint.color = Color.rgb(60, 50, 40)
        canvas.drawRect(88f, 16f, 168f, 60f, paint)
        // Dress body (128-grid y in [22..96], x in [38..90])
        paint.color = Color.rgb(107, 29, 47)
        canvas.drawRect(76f, 88f, 180f, 384f, paint)
        // Tote bag at right hip (128-grid y in [50..74], x in [92..114])
        paint.color = Color.rgb(180, 130, 80)
        canvas.drawRect(184f, 200f, 228f, 296f, paint)
        // Scarf at neck (128-grid y in [18..25], x in [50..78])
        paint.color = Color.rgb(212, 196, 168)
        canvas.drawRect(100f, 72f, 156f, 100f, paint)
        // Two shoes at bottom (128-grid y in [108..120])
        paint.color = Color.rgb(30, 30, 34)
        canvas.drawRect(88f, 432f, 112f, 484f, paint)
        canvas.drawRect(144f, 432f, 168f, 484f, paint)

        val logits = FloatArray(SegformerPostProcessor.NUM_LABELS * 128 * 128) { -4.0f }
        fillLogitRegion(logits, 0, 0, 127, 0, 127, score = 6.0f)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_HAT, 44, 84, 4, 15)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_SCARF, 50, 78, 18, 25)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_DRESS, 38, 90, 26, 96)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_BAG, 92, 114, 50, 74)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_LEFT_SHOE, 44, 56, 108, 120)
        fillLogitRegion(logits, SegformerPostProcessor.LABEL_RIGHT_SHOE, 72, 84, 108, 120)

        // 1. Default mode: LABEL_DRESS -> ONE_PIECE (never BOTTOM), accessories omitted
        val baseParts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
            includeAccessories = false,
        )
        try {
            assertEquals(
                listOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR),
                baseParts.map { it.slotHint },
            )
            assertTrue(baseParts.none { it.slotHint == GarmentSlot.BOTTOM })
            assertTrue(baseParts.none { it.slotHint == GarmentSlot.ACCESSORY })
        } finally {
            baseParts.forEach { it.cutoutBitmap.recycle() }
        }

        // 2. Optional accessory extraction mode: extracts ONE_PIECE, FOOTWEAR, and separate ACCESSORY cutouts
        val withAccessories = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = logits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
            includeAccessories = true,
        )
        try {
            assertEquals(1, withAccessories.count { it.slotHint == GarmentSlot.ONE_PIECE })
            assertEquals(1, withAccessories.count { it.slotHint == GarmentSlot.FOOTWEAR })
            assertTrue(withAccessories.none { it.slotHint == GarmentSlot.BOTTOM })
            val accessoryParts = withAccessories.filter { it.slotHint == GarmentSlot.ACCESSORY }
            assertEquals("Expected HAT, SCARF, and BAG as separate accessory cutouts", 3, accessoryParts.size)
            // Verify hat (top) and bag (mid) kept separate tight bounds rather than merging
            assertTrue(accessoryParts.all { it.cutoutBitmap.height < 160 })
        } finally {
            withAccessories.forEach { it.cutoutBitmap.recycle() }
        }

        // 3. Two-piece outfit (UPPER_CLOTHES + PANTS) is never misrouted to ONE_PIECE or ACCESSORY
        val twoPieceLogits = FloatArray(SegformerPostProcessor.NUM_LABELS * 128 * 128) { -4.0f }
        fillLogitRegion(twoPieceLogits, 0, 0, 127, 0, 127, score = 6.0f)
        fillLogitRegion(twoPieceLogits, SegformerPostProcessor.LABEL_UPPER_CLOTHES, 38, 90, 20, 52)
        fillLogitRegion(twoPieceLogits, SegformerPostProcessor.LABEL_PANTS, 42, 86, 54, 102)
        val twoPieceParts = SegformerPostProcessor.extractSmoothParts(
            sourceBitmap = bmp,
            logitsNchw = twoPieceLogits,
            letterbox = SegformerPostProcessor.LetterboxSpec.FULL_FRAME,
            includeAccessories = true,
        )
        bmp.recycle()
        try {
            assertEquals(listOf(GarmentSlot.TOP, GarmentSlot.BOTTOM), twoPieceParts.map { it.slotHint })
        } finally {
            twoPieceParts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun yoloSegPostProcessorRoutesDressAndJumpsuitToOnePieceAndOptionalBagToAccessory() {
        assertEquals(GarmentSlot.ONE_PIECE, YoloSegPostProcessor.slotForClass(9))
        assertEquals(GarmentSlot.ONE_PIECE, YoloSegPostProcessor.slotForClass(10))
        assertNull(YoloSegPostProcessor.slotForClass(12))
        assertEquals(GarmentSlot.ACCESSORY, YoloSegPostProcessor.slotForClass(12, includeAccessories = true))

        val bmp = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            val c = Canvas(this)
            val p = Paint()
            p.color = Color.rgb(40, 80, 120)
            c.drawRect(190f, 90f, 430f, 440f, p) // dress
            p.color = Color.rgb(160, 100, 50)
            c.drawRect(440f, 230f, 560f, 380f, p) // bag
            p.color = Color.BLACK
            c.drawRect(210f, 470f, 290f, 590f, p) // left shoe
            c.drawRect(340f, 470f, 420f, 590f, p) // right shoe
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

        setAnchor(a = 5, cls = 9, conf = 0.91f, cx = 310f, cy = 265f, w = 240f, h = 350f, protoIdx = 0)
        setAnchor(a = 6, cls = 12, conf = 0.89f, cx = 500f, cy = 305f, w = 120f, h = 150f, protoIdx = 1)
        setAnchor(a = 7, cls = 11, conf = 0.86f, cx = 250f, cy = 530f, w = 80f, h = 120f, protoIdx = 2)
        setAnchor(a = 8, cls = 11, conf = 0.85f, cx = 380f, cy = 530f, w = 80f, h = 120f, protoIdx = 2)

        val defaultParts = YoloSegPostProcessor.extractSegmentedParts(
            sourceBitmap = bmp,
            output0 = output0,
            protos = protos,
            letterbox = YoloSegPostProcessor.LetterboxTransform.FULL_FRAME,
            includeAccessories = false,
        )
        try {
            assertEquals(listOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR), defaultParts.map { it.slotHint })
        } finally {
            defaultParts.forEach { it.cutoutBitmap.recycle() }
        }

        val accessoryParts = YoloSegPostProcessor.extractSegmentedParts(
            sourceBitmap = bmp,
            output0 = output0,
            protos = protos,
            letterbox = YoloSegPostProcessor.LetterboxTransform.FULL_FRAME,
            includeAccessories = true,
        )
        bmp.recycle()
        try {
            assertEquals(
                listOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR, GarmentSlot.ACCESSORY),
                accessoryParts.map { it.slotHint },
            )
        } finally {
            accessoryParts.forEach { it.cutoutBitmap.recycle() }
        }
    }

    @Test
    fun tagConstraintsClassifierAndOutfitSplitterSupportOnePieceAndAccessory() = runBlocking {
        // 1. Every preset fabric & fit in CategoryDefaults for ONE_PIECE & ACCESSORY is slot-legal
        for (slot in listOf(GarmentSlot.ONE_PIECE, GarmentSlot.ACCESSORY)) {
            val legalFabrics = GarmentTagConstraints.legalFabricsFor(slot)
            for (preset in CategoryDefaults.forSlot(slot)) {
                assertTrue("${preset.subCategory} fabric ${preset.fabric} must be legal for $slot", preset.fabric in legalFabrics)
                val legalFits = GarmentTagConstraints.legalFitsFor(slot, preset.subCategory)
                assertTrue("${preset.subCategory} fit ${preset.fit} must be legal for $slot", preset.fit in legalFits)
            }
        }

        // 2. FashionPromptClassifier classifies strictly within ONE_PIECE or ACCESSORY when constrained
        val bank = classifier.ensureLoaded()
        val woolVec = bank.fabricLabels.first { it.key == FabricClass.WOOL.name }.centroidUnit.copyOf()
        val cottonVec = bank.fabricLabels.first { it.key == FabricClass.OXFORD_POPLIN.name }.centroidUnit.copyOf()

        val onePiecePred = classifier.classify(
            embedding = cottonVec,
            allowedSlots = setOf(GarmentSlot.ONE_PIECE),
            visualHints = VisualClassificationHints(aspectRatio = 0.48f, primaryColor = ColorBucket.MAROON_BURGUNDY),
        )
        assertEquals(GarmentSlot.ONE_PIECE, onePiecePred.predictedSlot)
        assertEquals(GarmentSlot.ONE_PIECE, onePiecePred.suggestedPreset.slot)
        assertTrue(onePiecePred.predictedFabric in GarmentTagConstraints.legalFabricsFor(GarmentSlot.ONE_PIECE))
        assertTrue(onePiecePred.subcategoryConfidence > 0.10f)

        val accessoryPred = classifier.classify(
            embedding = woolVec,
            allowedSlots = setOf(GarmentSlot.ACCESSORY),
            visualHints = VisualClassificationHints(aspectRatio = 0.35f, primaryColor = ColorBucket.BEIGE_KHAKI),
        )
        assertEquals(GarmentSlot.ACCESSORY, accessoryPred.predictedSlot)
        assertEquals("Scarf", accessoryPred.predictedSubCategory)
        assertTrue(accessoryPred.predictedFabric in GarmentTagConstraints.legalFabricsFor(GarmentSlot.ACCESSORY))
        assertTrue(accessoryPred.subcategoryConfidence > 0.10f)

        // Orthogonal OOD vector stays gated even for ONE_PIECE
        val ood = orthogonalUnitVector(bank.matrixFloat32, bank.numPrompts, bank.dim)
        val oodOnePiece = classifier.classify(ood, allowedSlots = setOf(GarmentSlot.ONE_PIECE))
        assertEquals(GarmentSlot.ONE_PIECE, oodOnePiece.predictedSlot)
        assertTrue(oodOnePiece.subcategoryConfidence < 0.05f)

        // 3. End-to-end OutfitPhotoSplitter with ONE_PIECE + ACCESSORY + FOOTWEAR
        fun solidCutout(w: Int, h: Int, color: Int): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).drawColor(color)
            return b
        }
        val fakeSegmenter = object : OutfitPartSegmenter {
            override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart> = emptyList()
            override suspend fun segmentOutfitPartsWithForeground(
                sourceBitmap: Bitmap,
                foregroundMask: Bitmap?,
                includeAccessories: Boolean,
            ): List<SegmentedOutfitPart> {
                assertTrue("processOutfitPhoto(includeAccessories = true) must forward flag", includeAccessories)
                return listOf(
                    SegmentedOutfitPart(GarmentSlot.ONE_PIECE, solidCutout(64, 140, Color.rgb(0x6B, 0x1D, 0x2F)), 0, 0, 64, 140, 8960),
                    SegmentedOutfitPart(GarmentSlot.FOOTWEAR, solidCutout(64, 48, Color.rgb(0xF4, 0xF4, 0xF4)), 0, 140, 64, 188, 3072),
                    SegmentedOutfitPart(GarmentSlot.ACCESSORY, solidCutout(64, 64, Color.rgb(0xD4, 0xC4, 0xA8)), 64, 80, 128, 144, 4096),
                )
            }
        }
        val fakeExtractor = object : VisionEmbeddingExtractor {
            override suspend fun extractEmbeddings(cutoutBitmaps: List<Bitmap>): List<FloatArray> = listOf(
                cottonVec,
                bank.subcategoryLabels.first { it.key == "Minimalist Sneaker" }.centroidUnit.copyOf(),
                woolVec,
            )
        }
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap =
                    Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            },
            cameraTempFileHelper = tempHelper,
            visionTagger = DefaultGarmentVisionTagger(fakeExtractor, classifier),
            outfitPartSegmenter = fakeSegmenter,
        )
        val inputFile = createJpeg(File(storagePaths.cameraTempDir, "onepiece_outfit.jpg"), 256, 512, Color.GRAY)
        val results = processor.processOutfitPhoto(Uri.fromFile(inputFile), includeAccessories = true)
        assertEquals(3, results.size)
        assertEquals(GarmentSlot.ONE_PIECE, results[0].suggestedSlot)
        assertEquals(GarmentSlot.FOOTWEAR, results[1].suggestedSlot)
        assertEquals(GarmentSlot.ACCESSORY, results[2].suggestedSlot)
        assertTrue(results.all { it.autoTagged && File(storagePaths.cutoutsDir, it.imageCutoutPath).exists() })
    }

    @Test
    fun edgeAiAdvisorHandlesOnePieceAndAccessoryOutfitPromptSafelyWithoutNpe() = runBlocking {
        val manager = DefaultModelManager(
            context = context,
            storagePaths = storagePaths,
            downloader = ModelFileDownloader(storagePaths, OkHttpClient()),
        ).apply { setEdgeAiEnabled(true) }

        val capturedPrompts = mutableListOf<String>()
        val client = object : OnDeviceGenAiClient {
            override suspend fun generateStructuredJson(prompt: String): String? = null
            override suspend fun generateOneLineTip(prompt: String): String {
                capturedPrompts.add(prompt)
                return "Cinch the dress waist with a crisp cardigan."
            }
        }
        val advisor = DefaultEdgeAiAdvisor(
            modelManager = manager,
            capabilityProbe = EdgeAiCapabilityProbe { EdgeAiCapability.AVAILABLE },
            genAiClient = client,
        )

        val dress = testGarment("op1", GarmentSlot.ONE_PIECE, subCategory = "Dress", color = ColorBucket.MAROON_BURGUNDY)
        val footwear = testGarment("f1", GarmentSlot.FOOTWEAR, subCategory = "Loafers", color = ColorBucket.BLACK)
        val layer = testGarment("l1", GarmentSlot.LAYER, subCategory = "Wool/Structured Jacket", color = ColorBucket.BEIGE_KHAKI)
        val accessory = testGarment("a1", GarmentSlot.ACCESSORY, subCategory = "Tote Bag", color = ColorBucket.OFF_WHITE_CREAM)

        val onePieceFull = OutfitCandidate(
            onePiece = dress,
            footwear = footwear,
            layer = layer,
            accessory = accessory,
            score = 88.0,
            ruleScore = 88.0,
            colorScore = 90.0,
            silhouetteScore = 85.0,
            footwearScore = 92.0,
            faceScore = 70.0,
            untriedMatch = UntriedMatchMetadata(isUntried = true),
        )
        val ctx = ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 19.0))
        val tipFull = advisor.generateStylingTip(onePieceFull, ctx)
        assertNotNull(tipFull)
        assertTrue(tipFull!!.usedEdgeAi)
        assertEquals(1, capturedPrompts.size)
        val fullPrompt = capturedPrompts.first()
        assertTrue(fullPrompt.contains("Dress (MAROON_BURGUNDY)"))
        assertTrue(fullPrompt.contains("Loafers (BLACK)"))
        assertTrue(fullPrompt.contains("layer Wool/Structured Jacket"))
        assertTrue(fullPrompt.contains("accessory Tote Bag"))

        // Minimal one-piece without layer or accessory also builds cleanly
        val onePieceMinimal = OutfitCandidate(
            onePiece = dress,
            footwear = footwear,
            score = 82.0,
            ruleScore = 82.0,
            colorScore = 84.0,
            silhouetteScore = 80.0,
            footwearScore = 85.0,
            faceScore = 70.0,
            untriedMatch = UntriedMatchMetadata(isUntried = false),
        )
        val tipMin = advisor.generateStylingTip(onePieceMinimal, ctx)
        assertNotNull(tipMin)
        assertFalse(capturedPrompts[1].contains("layer"))
        assertFalse(capturedPrompts[1].contains("accessory"))
    }

    @Test
    fun victorScorerMapsFourSlotOnePieceTupleCleanlyWhilePreservingTwoPieceBehavior() {
        var lastSlotEmbeddings: FloatArray? = null
        var lastSlotMask: FloatArray? = null
        val backend = object : VictorHeadBackend {
            override val isLoaded: Boolean = true
            override fun infer(slotEmbeddings: FloatArray, slotMask: FloatArray): VictorRawOutput {
                lastSlotEmbeddings = slotEmbeddings.copyOf()
                lastSlotMask = slotMask.copyOf()
                return VictorRawOutput(
                    compatScore = 87.5f,
                    mismatchProbs = floatArrayOf(0.74f, 0.31f, 0.18f, 0.68f),
                )
            }
        }
        val scorer = LiteRtVictorCompatibilityScorer(backend)
        val onePiece = testGarment("op1", GarmentSlot.ONE_PIECE, subCategory = "Dress")
        val top = testGarment("t1", GarmentSlot.TOP, subCategory = "Solid Crewneck Tee")
        val bottom = testGarment("b1", GarmentSlot.BOTTOM, subCategory = "Straight/Slim Jeans")
        val footwear = testGarment("f1", GarmentSlot.FOOTWEAR, subCategory = "Minimalist Sneaker")
        val layer = testGarment("l1", GarmentSlot.LAYER, subCategory = "Denim Jacket")

        val embeddings = mapOf(
            "op1" to embedding768("op1", 5f),
            "t1" to embedding768("t1", 1f),
            "b1" to embedding768("b1", 2f),
            "f1" to embedding768("f1", 3f),
            "l1" to embedding768("l1", 4f),
        )
        val opVec = Float16Codec.l2Normalize(Float16Codec.decode(embeddings.getValue("op1").vectorFp16))
        val dim = Float16Codec.EMBEDDING_DIMENSIONS

        // 1. 3-item one-piece tuple [onePiece, onePiece, footwear, null]
        val predOnePiece3 = scorer.scoreOutfit(
            NeuralOutfitTuple(top = onePiece, bottom = onePiece, footwear = footwear),
            embeddings,
        )!!
        assertEquals(87.5, predOnePiece3.neuralScore, 1e-4)
        assertEquals(listOf(1f, 1f, 1f, 0f), lastSlotMask?.toList())
        assertEquals(
            setOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR),
            predOnePiece3.slotMismatchProbs.keys,
        )
        assertEquals(0.74, predOnePiece3.slotMismatchProbs.getValue(GarmentSlot.ONE_PIECE), 1e-4)
        assertEquals(0.18, predOnePiece3.slotMismatchProbs.getValue(GarmentSlot.FOOTWEAR), 1e-4)
        // Slots 0 and 1 both carry the onePiece embedding
        val capturedEmbeddings = lastSlotEmbeddings!!
        for (d in 0 until dim) {
            assertEquals(opVec[d], capturedEmbeddings[d], 1e-5f)
            assertEquals(opVec[d], capturedEmbeddings[dim + d], 1e-5f)
        }

        // 2. 4-item one-piece tuple [onePiece, onePiece, footwear, layer]
        val predOnePiece4 = scorer.scoreOutfit(
            NeuralOutfitTuple(top = onePiece, bottom = onePiece, footwear = footwear, layer = layer),
            embeddings,
        )!!
        assertEquals(listOf(1f, 1f, 1f, 1f), lastSlotMask?.toList())
        assertEquals(
            setOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR, GarmentSlot.LAYER),
            predOnePiece4.slotMismatchProbs.keys,
        )
        assertEquals(0.68, predOnePiece4.slotMismatchProbs.getValue(GarmentSlot.LAYER), 1e-4)

        // 3. Batch scoring mixed [2-piece, 1-piece] keeps 2-piece behavior identical
        val batch = scorer.scoreOutfits(
            listOf(
                NeuralOutfitTuple(top = top, bottom = bottom, footwear = footwear),
                NeuralOutfitTuple(top = onePiece, bottom = onePiece, footwear = footwear, layer = layer),
            ),
            embeddings,
        )
        assertEquals(
            setOf(GarmentSlot.TOP, GarmentSlot.BOTTOM, GarmentSlot.FOOTWEAR),
            batch[0]!!.slotMismatchProbs.keys,
        )
        assertEquals(
            setOf(GarmentSlot.ONE_PIECE, GarmentSlot.FOOTWEAR, GarmentSlot.LAYER),
            batch[1]!!.slotMismatchProbs.keys,
        )

        // 4. Missing onePiece embedding returns null cleanly
        assertNull(scorer.scoreOutfit(NeuralOutfitTuple(onePiece, onePiece, footwear), embeddings - "op1"))
    }

    @Test
    fun batchIngestionEnforcesMutexDownscaleProgressFailureIsolationAndBitmapRecycle() = runBlocking {
        val activeOps = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val trackedInputBitmaps = mutableListOf<Bitmap>()
        val trackedOutputBitmaps = mutableListOf<Bitmap>()
        val observedDimensions = mutableListOf<Pair<Int, Int>>()

        val trackingSegmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                val active = activeOps.incrementAndGet()
                maxConcurrent.updateAndGet { prev -> maxOf(prev, active) }
                try {
                    trackedInputBitmaps.add(sourceBitmap)
                    observedDimensions.add(sourceBitmap.width to sourceBitmap.height)
                    delay(10L)
                    val out = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
                    val px = IntArray(sourceBitmap.width * sourceBitmap.height)
                    sourceBitmap.getPixels(px, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    out.setPixels(px, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    trackedOutputBitmaps.add(out)
                    return out
                } finally {
                    activeOps.decrementAndGet()
                }
            }
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = trackingSegmenter,
            cameraTempFileHelper = tempHelper,
        )

        val uris = mutableListOf<Uri>()
        val stagedFiles = mutableListOf<File>()
        val colors = listOf(
            Color.rgb(0x14, 0x14, 0x14),
            Color.rgb(0xF4, 0xF4, 0xF4),
            Color.rgb(0x55, 0x6B, 0x2F),
            Color.rgb(0x1B, 0x2A, 0x4A),
            Color.rgb(0xD4, 0xC4, 0xA8),
        )
        for (idx in 0 until 6) {
            if (idx == 2) {
                val missingUri = Uri.fromFile(File(storagePaths.cameraTempDir, "batch_staging/does_not_exist.jpg"))
                uris.add(missingUri)
            } else {
                val rawFile = createJpeg(
                    targetFile = File(storagePaths.cameraTempDir, "src_$idx.jpg"),
                    width = 1600,
                    height = 1200,
                    color = colors[if (idx > 2) idx - 1 else idx],
                )
                val staged = tempHelper.stageUriToTempFile(context, Uri.fromFile(rawFile))
                rawFile.delete()
                assertTrue(staged.exists())
                stagedFiles.add(staged)
                uris.add(Uri.fromFile(staged))
            }
        }

        val progressUpdates = mutableListOf<Triple<Int, Int, Boolean>>()
        val outcomes = processor.processBatch(uris) { completed, total, _, outcome ->
            progressUpdates.add(Triple(completed, total, outcome.isSuccess))
        }

        assertEquals(6, outcomes.size)
        assertEquals(6, progressUpdates.size)
        assertEquals(
            listOf(
                Triple(1, 6, true),
                Triple(2, 6, true),
                Triple(3, 6, false),
                Triple(4, 6, true),
                Triple(5, 6, true),
                Triple(6, 6, true),
            ),
            progressUpdates,
        )
        assertTrue(outcomes[2].isFailure)
        assertEquals(1, maxConcurrent.get())
        assertEquals(5, observedDimensions.size)
        assertTrue(
            "Every decoded bitmap must be downscaled to <= 1024 px",
            observedDimensions.all { (w, h) -> maxOf(w, h) <= GarmentIngestionProcessor.MAX_DIMENSION_PX },
        )
        assertTrue("All input bitmaps must be recycled", trackedInputBitmaps.all { it.isRecycled })
        assertTrue("All segmented bitmaps must be recycled", trackedOutputBitmaps.all { it.isRecycled })
        assertTrue("All staged batch temp files must be deleted after processing", stagedFiles.none { it.exists() })

        val validResults = outcomes.mapNotNull { it.getOrNull() }
        assertEquals(5, validResults.size)
        assertTrue(validResults.all { File(storagePaths.cutoutsDir, it.imageCutoutPath).exists() })
        assertTrue(validResults.all { it.toDraftGarment(isDraft = true).isDraft })
        assertFalse(validResults.first().toDraftGarment().isDraft)
    }

    @Test
    fun batchIngestionPropagatesCoroutineCancellationAndStillRecyclesBitmaps() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val capturedBitmaps = mutableListOf<Bitmap>()

        val suspendingSegmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                capturedBitmaps.add(sourceBitmap)
                entered.complete(Unit)
                release.await()
                return Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            }
        }
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = suspendingSegmenter,
            cameraTempFileHelper = tempHelper,
        )
        val input = createJpeg(File(storagePaths.cameraTempDir, "cancel_test.jpg"), 256, 256, Color.BLACK)

        val job = async {
            processor.processBatch(listOf(Uri.fromFile(input)))
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue("Upright bitmap must be recycled on cancellation", capturedBitmaps.all { it.isRecycled })
        assertFalse("Staged/temp source must be deleted on cancellation", input.exists())
        assertTrue("No partial cutout may remain on cancellation", storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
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
