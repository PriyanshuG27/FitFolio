package com.fitfolio.core.ml

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.edgeai.LiteRtLmGenAiClient
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelNetworkException
import com.fitfolio.core.ml.models.ModelSpec
import com.fitfolio.core.ml.models.ModelVariantChecksum
import com.fitfolio.core.ml.models.ModelVerificationException
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class WaveBMlRobolectricTest {

    private lateinit var context: Context
    private lateinit var rootDir: File
    private lateinit var storagePaths: StoragePaths

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        rootDir = File(context.cacheDir, "wave_b_test_${System.nanoTime()}")
        rootDir.mkdirs()
        storagePaths = StoragePaths(
            filesDir = File(rootDir, "files"),
            databasesDir = File(rootDir, "databases"),
            cacheDir = File(rootDir, "cache"),
            noBackupFilesDir = File(rootDir, "no_backup"),
        )
        storagePaths.ensureDirectories()
        context.getSharedPreferences(DefaultModelManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        rootDir.deleteRecursively()
    }

    @Test
    fun `lumen auto-activates when model exists on disk unless explicitly disabled`() {
        val downloader = ModelFileDownloader(
            storagePaths = storagePaths,
            baseClient = OkHttpClient(),
            hostChecker = { true },
            maxDownloadBytes = null,
        )
        val manager = DefaultModelManager(context, storagePaths, downloader)
        assertFalse(manager.isLumenCutoutEnabled())

        val lumenFile = downloader.resolveModelFile(ModelCatalog.LUMEN_CUTOUT.fileName)
        RandomAccessFile(lumenFile, "rw").use { raf ->
            raf.setLength(ModelCatalog.LUMEN_CUTOUT.primaryChecksum.expectedSizeBytes)
        }
        assertTrue(manager.isModelPresentOnDisk(ModelKind.LUMEN_CUTOUT))
        assertTrue(manager.isLumenCutoutEnabled())
        assertFalse(manager.isLumenCutoutDisabledByUser())

        manager.setLumenCutoutEnabled(false)
        assertFalse(manager.isLumenCutoutEnabled())
        assertTrue(manager.isLumenCutoutDisabledByUser())
    }

    @Test
    fun `downloader resumes HTTP 206 partial transfers across transient IO aborts and respects per-spec cap`() = runTest {
        val payload = ByteArray(1024) { idx -> ((idx * 31) and 0xFF).toByte() }
        val split = 384
        val shaHex = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val tls = MlTestTlsSupport.createLocalhostTls()
        val server = MockWebServer()
        // Force HTTP/1.1 so Content-Length mismatch on premature socket close raises IOException instead of HTTP/2 END_STREAM EOF.
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.useHttps(tls.serverSocketFactory, false)
        server.start()
        try {
            val url = server.url("/models/test_resume.bin").toString()
            val spec = ModelSpec(
                kind = ModelKind.MOONSHINE_TINY,
                displayName = "Test Resumable",
                fileName = "test_resume.bin",
                downloadUrl = url,
                primaryChecksum = ModelVariantChecksum(payload.size.toLong(), shaHex),
                isChecksumVerified = true,
                maxDownloadBytes = payload.size.toLong() + 1024L,
            )
            val http1Client = tls.clientOkHttp.newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .build()
            val downloader = ModelFileDownloader(
                storagePaths = storagePaths,
                baseClient = http1Client,
                hostChecker = { true },
                maxDownloadBytes = null,
            )

            // First attempt drops connection mid-stream after `split` bytes (Content-Length set AFTER setBody so header remains 1024)
            val partialBody = Buffer().write(payload, 0, split)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(partialBody)
                    .setHeader("Content-Length", payload.size.toString())
                    .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END),
            )
            var aborted = false
            try {
                downloader.downloadAndVerify(spec)
            } catch (_: ModelNetworkException) {
                aborted = true
            }
            assertTrue("Expected transient network abort", aborted)
            val partFile = downloader.resolveModelFile("${spec.fileName}.part")
            assertTrue("Expected .part file preserved for Range resume", partFile.exists() && partFile.length() == split.toLong())

            // Second attempt sends Range header and receives 206 Partial Content
            val remaining = Buffer().write(payload, split, payload.size - split)
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Length", (payload.size - split).toString())
                    .setHeader("Content-Range", "bytes $split-${payload.size - 1}/${payload.size}")
                    .setBody(remaining),
            )
            val req1 = server.takeRequest()
            assertEquals(null, req1.getHeader("Range"))

            val finalFile = downloader.downloadAndVerify(spec)
            val req2 = server.takeRequest()
            assertEquals("bytes=$split-", req2.getHeader("Range"))
            assertTrue(finalFile.isFile)
            assertArrayEquals(payload, finalFile.readBytes())

            // Server ignoring Range with 200 OK falls back cleanly to full stream replacement
            finalFile.delete()
            downloader.resolveModelFile("${spec.fileName}.part").writeBytes(ByteArray(128))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write(payload)),
            )
            val restarted = downloader.downloadAndVerify(spec)
            val req3 = server.takeRequest()
            assertEquals("bytes=128-", req3.getHeader("Range"))
            assertArrayEquals(payload, restarted.readBytes())

            // Per-spec cap > 512 MiB passes ceiling validation instead of hitting legacy 512 MiB cap
            val largeSpec = ModelSpec(
                kind = ModelKind.GEMMA_4_E2B,
                displayName = "Large Edge VLM",
                fileName = "large_edge.litertlm",
                downloadUrl = server.url("/models/large_edge.litertlm").toString(),
                primaryChecksum = ModelVariantChecksum(600L * 1024L * 1024L, shaHex),
                isChecksumVerified = true,
                maxDownloadBytes = 900L * 1024L * 1024L,
            )
            server.enqueue(MockResponse().setResponseCode(503))
            var failedNetworkNotCap = false
            try {
                downloader.downloadAndVerify(largeSpec)
            } catch (_: ModelNetworkException) {
                failedNetworkNotCap = true
            }
            assertTrue("Expected >512 MiB spec to pass ceiling check and reach HTTP", failedNetworkNotCap)

            // Invalid Content-Range on HTTP 206 rejects transfer and cleans up corrupt .part file
            val corruptPart = downloader.resolveModelFile("${spec.fileName}.part")
            corruptPart.writeBytes(ByteArray(128))
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Length", (payload.size - 128).toString())
                    .setHeader("Content-Range", "bytes 0-${payload.size - 1}/${payload.size}")
                    .setBody(Buffer().write(payload, 128, payload.size - 128)),
            )
            var rejectedInvalidRange = false
            try {
                downloader.downloadAndVerify(spec)
            } catch (_: ModelVerificationException) {
                rejectedInvalidRange = true
            }
            assertTrue("Expected mismatched Content-Range start offset to throw ModelVerificationException", rejectedInvalidRange)
            assertFalse("Expected corrupt .part file to be deleted on invalid Content-Range", corruptPart.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `beforePipelineAcquire closes GenAI engine before segmentation runs and onTrimMemory safely tears down`() = runTest {
        val downloader = ModelFileDownloader(
            storagePaths = storagePaths,
            baseClient = OkHttpClient(),
            hostChecker = { true },
            maxDownloadBytes = null,
        )
        val manager = DefaultModelManager(context, storagePaths, downloader)
        val genAiClient = LiteRtLmGenAiClient(context, manager)
        @Suppress("DEPRECATION")
        val trimLevel = ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        genAiClient.handleTrimMemory(trimLevel)

        val events = ArrayList<String>()
        val sourceBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xFF1B2A4A.toInt())
        }
        val inputFile = File(rootDir, "sample.png")
        FileOutputStream(inputFile).use { out ->
            sourceBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        sourceBitmap.recycle()

        val segmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                events.add("segment")
                return Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(0xFF1B2A4A.toInt())
                }
            }
        }
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = segmenter,
            cameraTempFileHelper = CameraTempFileHelper(storagePaths),
            beforePipelineAcquire = {
                genAiClient.closeEngine()
                events.add("closeEngine")
            },
        )
        val result = processor.processImage(Uri.fromFile(inputFile), garmentId = "g_trim_order")
        assertNotNull(result)
        assertEquals(listOf("closeEngine", "segment"), events)
    }
}
