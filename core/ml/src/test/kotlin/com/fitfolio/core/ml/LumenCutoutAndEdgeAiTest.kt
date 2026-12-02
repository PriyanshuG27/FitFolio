package com.fitfolio.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.edgeai.DefaultEdgeAiAdvisor
import com.fitfolio.core.ml.edgeai.EdgeAiCapabilityProbe
import com.fitfolio.core.ml.edgeai.OnDeviceGenAiClient
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelSpec
import com.fitfolio.core.ml.models.ModelVariantChecksum
import com.fitfolio.core.ml.models.ModelVerificationException
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.LumenCutoutBackend
import com.fitfolio.core.ml.segmentation.LumenCutoutPostProcessor
import com.fitfolio.core.ml.segmentation.LumenWithMlKitFallbackSegmenter
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GarmentTagFallbackRequest
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UntriedMatchMetadata
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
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
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LumenCutoutAndEdgeAiTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var modelManager: DefaultModelManager
    private lateinit var tls: MlTestTlsSupport.TlsBundle
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DefaultModelManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        storagePaths = StoragePaths.fromContext(context, databaseName = "lumen_edge_test.db").apply {
            modelsDir.deleteRecursively()
            ensureDirectories()
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        tls = MlTestTlsSupport.createLocalhostTls()
        server = MockWebServer()
        server.useHttps(tls.serverSocketFactory, false)
        server.start()

        val downloader = ModelFileDownloader(
            storagePaths = storagePaths,
            baseClient = tls.clientOkHttp,
            hostChecker = { host -> host == "localhost" },
            maxDownloadBytes = ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES,
        )
        modelManager = DefaultModelManager(context, storagePaths, downloader)
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
        server.shutdown()
    }

    @Test
    fun `lumenAndFaceCatalogSpecsEnforceHttpsAndDeleteRemovesTfliteAndTaskFiles`() = runBlocking {
        assertTrue(ModelCatalog.LUMEN_CUTOUT.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(ModelCatalog.LUMEN_CUTOUT.isChecksumVerified)
        assertTrue(ModelCatalog.LUMEN_CUTOUT.primaryChecksum.expectedSizeBytes <= ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES)
        assertTrue(ModelCatalog.FACE_LANDMARKER.downloadUrl.startsWith("https://huggingface.co/"))
        assertTrue(ModelCatalog.FACE_LANDMARKER.isChecksumVerified)

        // Unverified checksum spec must be blocked before making any HTTP calls
        val unverifiedSpec = ModelSpec(
            kind = ModelKind.LUMEN_CUTOUT,
            displayName = "Unverified Test",
            fileName = "unverified.tflite",
            downloadUrl = server.url("/unverified.tflite").newBuilder().host("localhost").build().toString(),
            primaryChecksum = ModelVariantChecksum(
                100L,
                "0".repeat(64),
            ),
            isChecksumVerified = false,
        )
        val downloader = ModelFileDownloader(
            storagePaths = storagePaths,
            baseClient = tls.clientOkHttp,
            hostChecker = { host -> host == "localhost" },
            maxDownloadBytes = ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES,
        )
        val reqBefore = server.requestCount
        try {
            downloader.downloadAndVerify(unverifiedSpec)
            fail("Expected ModelVerificationException for unverified spec")
        } catch (_: ModelVerificationException) {
            // expected
        }
        assertEquals(reqBefore, server.requestCount)
        assertNull(downloader.verifyExistingFile(unverifiedSpec))

        // Preference toggles & Wi-Fi optional download enqueue
        assertFalse(modelManager.isLumenCutoutEnabled())
        modelManager.setLumenCutoutEnabled(true)
        assertTrue(modelManager.isLumenCutoutEnabled())
        assertTrue(modelManager.status.value.lumenCutoutEnabled)

        val workId = modelManager.enqueueLumenCutoutDownload()
        val info = WorkManager.getInstance(context).getWorkInfoById(workId).await()!!
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        modelManager.cancelDownloads()

        // deleteDownloadedModels cleans .onnx, .tflite, .task, and .part
        val fOnnx = File(storagePaths.modelsDir, "a.onnx").apply { writeBytes(byteArrayOf(1)) }
        val fTflite = File(storagePaths.modelsDir, "b.tflite").apply { writeBytes(byteArrayOf(2)) }
        val fTask = File(storagePaths.modelsDir, "c.task").apply { writeBytes(byteArrayOf(3)) }
        val fPart = File(storagePaths.modelsDir, "d.part").apply { writeBytes(byteArrayOf(4)) }
        modelManager.deleteDownloadedModels()
        assertFalse(fOnnx.exists())
        assertFalse(fTflite.exists())
        assertFalse(fTask.exists())
        assertFalse(fPart.exists())
    }

    @Test
    fun `lumenSegmenterFallsBackToMlKitWhenDisabledMissingOrFailing`() = runBlocking {
        var mlKitCalls = 0
        var lumenCalls = 0
        val mlKitFallback = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                mlKitCalls++
                return Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.RED)
                }
            }
        }
        val failingLumen = object : LumenCutoutBackend {
            override suspend fun segmentMask(modelFile: File, sourceBitmap: Bitmap): Bitmap? {
                lumenCalls++
                throw IllegalStateException("Simulated LiteRT error")
            }
        }

        val segmenter = LumenWithMlKitFallbackSegmenter(modelManager, failingLumen, mlKitFallback)
        val input = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        // 1. Disabled -> ML Kit directly
        val outDisabled = segmenter.segmentForeground(input)!!
        assertEquals(1, mlKitCalls)
        assertEquals(0, lumenCalls)
        outDisabled.recycle()

        // 2. Enabled, file missing on disk -> ML Kit directly
        modelManager.setLumenCutoutEnabled(true)
        val outMissing = segmenter.segmentForeground(input)!!
        assertEquals(2, mlKitCalls)
        assertEquals(0, lumenCalls)
        outMissing.recycle()

        // 3. Enabled + verified file present -> invokes Lumen; on error falls back cleanly to ML Kit
        val payload = ByteArray(128) { 0x4A }
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val customSpec = ModelSpec(
            kind = ModelKind.LUMEN_CUTOUT,
            displayName = "Test Lumen",
            fileName = "lumen_test.tflite",
            downloadUrl = "https://huggingface.co/test/lumen_test.tflite",
            primaryChecksum = ModelVariantChecksum(payload.size.toLong(), sha),
        )
        val customFile = File(storagePaths.modelsDir, customSpec.fileName).apply { writeBytes(payload) }
        val verifiedManager = object : com.fitfolio.core.ml.models.ModelManager by modelManager {
            override fun isLumenCutoutEnabled(): Boolean = true
            override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? =
                if (kind == ModelKind.LUMEN_CUTOUT) customFile else null
        }

        val throwingSegmenter = LumenWithMlKitFallbackSegmenter(verifiedManager, failingLumen, mlKitFallback)
        val outErrorFallback = throwingSegmenter.segmentForeground(input)!!
        assertEquals(1, lumenCalls)
        assertEquals(3, mlKitCalls)
        outErrorFallback.recycle()

        // 4. Enabled + verified file + succeeding Lumen -> uses Lumen without ML Kit
        val workingLumen = object : LumenCutoutBackend {
            override suspend fun segmentMask(modelFile: File, sourceBitmap: Bitmap): Bitmap {
                lumenCalls++
                return Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            }
        }
        val workingSegmenter = LumenWithMlKitFallbackSegmenter(verifiedManager, workingLumen, mlKitFallback)
        val outLumen = workingSegmenter.segmentForeground(input)!!
        assertEquals(2, lumenCalls)
        assertEquals(3, mlKitCalls)
        assertEquals(24, outLumen.width)
        outLumen.recycle()

        // 5. LumenCutoutPostProcessor INT8 mask builds transparent background + foreground subject
        val maskSide = 16
        val qMask = ByteArray(maskSide * maskSide) { -128 }
        for (y in 4 until 12) {
            for (x in 4 until 12) {
                qMask[y * maskSide + x] = 127
            }
        }
        val masked = LumenCutoutPostProcessor.applyInt8MaskToBitmap(input, qMask, maskSide)
        assertNotNull(masked)
        assertEquals(0, Color.alpha(masked!!.getPixel(0, 0)))
        assertTrue(Color.alpha(masked.getPixel(16, 16)) > 200)
        masked.recycle()
        input.recycle()
    }

    @Test
    fun `edgeAiAdvisorIsCapabilityGatedAndFallsBackDeterministicallyWhenUnavailable`() = runBlocking {
        var capability = EdgeAiCapability.UNAVAILABLE
        val probe = EdgeAiCapabilityProbe { capability }
        var llmCalls = 0
        var jsonToReturn: String? = null
        var tipToReturn: String? = null
        var shouldThrow = false

        val fakeClient = object : OnDeviceGenAiClient {
            override suspend fun generateStructuredJson(prompt: String): String? {
                llmCalls++
                if (shouldThrow) throw IllegalStateException("AICore offline")
                return jsonToReturn
            }

            override suspend fun generateOneLineTip(prompt: String): String? {
                llmCalls++
                if (shouldThrow) throw IllegalStateException("AICore offline")
                return tipToReturn
            }
        }

        val advisor = DefaultEdgeAiAdvisor(modelManager, probe, fakeClient)
        val sampleGarment = Garment(
            id = "g1",
            name = "Navy Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.NAVY,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
        )
        val sampleOutfit = OutfitCandidate(
            top = sampleGarment,
            bottom = sampleGarment.copy(id = "g2", slot = GarmentSlot.BOTTOM, subCategory = "Chinos"),
            footwear = sampleGarment.copy(id = "g3", slot = GarmentSlot.FOOTWEAR, subCategory = "Sneakers"),
            score = 84.0,
            ruleScore = 84.0,
            colorScore = 85.0,
            silhouetteScore = 88.0,
            footwearScore = 90.0,
            faceScore = 70.0,
            untriedMatch = UntriedMatchMetadata(isUntried = true),
        )
        val ctx = ScoringContext(lane = OccasionLane.DATE, weather = WeatherContext(tempC = 18.0))

        // 1. UNAVAILABLE: zero LLM invocations, deterministic wildcard works, tips & tag fallback return null
        assertEquals(EdgeAiCapability.UNAVAILABLE, advisor.checkCapability())
        val parsedOffline = advisor.parseWildcardContext(
            WildcardContextRequest("4-day rainy beach trip and dinner date in Goa"),
        )
        assertFalse(parsedOffline.usedEdgeAi)
        assertEquals(4, parsedOffline.requestedDays)
        assertEquals(75.0, parsedOffline.precipProb!!, 0.01)
        assertEquals(32.0, parsedOffline.targetTempC!!, 0.01)
        assertTrue(parsedOffline.laneCounts.containsKey(OccasionLane.DATE))
        assertNull(advisor.generateStylingTip(sampleOutfit, ctx))
        assertNull(
            advisor.suggestLowConfidenceTags(
                GarmentTagFallbackRequest(primaryColor = ColorBucket.OLIVE, confidence = 0.03f),
            ),
        )
        assertEquals(0, llmCalls)

        // 2. DISABLED_BY_USER overrides AVAILABLE probe
        capability = EdgeAiCapability.AVAILABLE
        modelManager.setEdgeAiEnabled(false)
        assertEquals(EdgeAiCapability.DISABLED_BY_USER, advisor.checkCapability())
        assertNull(advisor.generateStylingTip(sampleOutfit, ctx))
        assertEquals(0, llmCalls)

        // 3. AVAILABLE + working client -> all 3 hooks succeed with usedEdgeAi = true
        modelManager.setEdgeAiEnabled(true)
        assertEquals(EdgeAiCapability.AVAILABLE, advisor.checkCapability())

        jsonToReturn = """{"lane":"DATE","targetTempC":14.0,"precipProb":10.0,"requestedDays":2,"summary":"Chilly city date"}"""
        val parsedLlm = advisor.parseWildcardContext(WildcardContextRequest("anniversary weekend"))
        assertTrue(parsedLlm.usedEdgeAi)
        assertEquals(OccasionLane.DATE, parsedLlm.lane)
        assertEquals(14.0, parsedLlm.targetTempC!!, 0.01)

        tipToReturn = "Tuck the navy tee neatly to sharpen the 18C date silhouette."
        val tip = advisor.generateStylingTip(sampleOutfit, ctx)
        assertNotNull(tip)
        assertTrue(tip!!.usedEdgeAi)
        assertTrue(tip.tip.length <= 140)

        // Low-confidence (< 0.08) triggers tag disambiguation; >= 0.08 skips cleanly
        assertNull(
            advisor.suggestLowConfidenceTags(
                GarmentTagFallbackRequest(primaryColor = ColorBucket.OLIVE, confidence = 0.12f),
            ),
        )
        jsonToReturn = """{"subCategory":"Overshirt/Shacket","slot":"LAYER","fabric":"CHINO_TWILL","fit":"RELAXED_OVERSIZED","formality":3,"rationale":"Structured pocket overshirt"}"""
        val tagSugg = advisor.suggestLowConfidenceTags(
            GarmentTagFallbackRequest(primaryColor = ColorBucket.OLIVE, confidence = 0.05f),
        )
        assertNotNull(tagSugg)
        assertTrue(tagSugg!!.usedEdgeAi)
        assertEquals("Overshirt/Shacket", tagSugg.subCategory)
        assertEquals(GarmentSlot.LAYER, tagSugg.slot)

        // 4. AVAILABLE + throwing client -> never crashes, falls back cleanly
        shouldThrow = true
        val safeFallback = advisor.parseWildcardContext(WildcardContextRequest("cold winter gym morning"))
        assertFalse(safeFallback.usedEdgeAi)
        assertEquals(OccasionLane.GYM, safeFallback.lane)
        assertEquals(9.0, safeFallback.targetTempC!!, 0.01)
        assertNull(advisor.generateStylingTip(sampleOutfit, ctx))
        assertNull(
            advisor.suggestLowConfidenceTags(
                GarmentTagFallbackRequest(primaryColor = ColorBucket.BLACK, confidence = 0.02f),
            ),
        )
    }

    @Test
    fun `defaultEdgeAiAdvisorPrepareModelTransitionsDownloadableToAvailable`() = runBlocking {
        var capability = EdgeAiCapability.DOWNLOADABLE
        var prepareCalls = 0
        val probe = EdgeAiCapabilityProbe { capability }
        val client = object : OnDeviceGenAiClient {
            override suspend fun generateStructuredJson(prompt: String): String? = null
            override suspend fun generateOneLineTip(prompt: String): String? = null
            override suspend fun prepareModel(): EdgeAiCapability {
                prepareCalls++
                capability = EdgeAiCapability.AVAILABLE
                return capability
            }
        }
        modelManager.setEdgeAiEnabled(true)
        val advisor = DefaultEdgeAiAdvisor(modelManager, probe, client)

        assertEquals(EdgeAiCapability.DOWNLOADABLE, advisor.checkCapability())
        assertEquals(EdgeAiCapability.AVAILABLE, advisor.prepareModel())
        assertEquals(1, prepareCalls)

        // Disabled user skips preparation
        modelManager.setEdgeAiEnabled(false)
        assertEquals(EdgeAiCapability.DISABLED_BY_USER, advisor.prepareModel())
        assertEquals(1, prepareCalls)
    }
}
