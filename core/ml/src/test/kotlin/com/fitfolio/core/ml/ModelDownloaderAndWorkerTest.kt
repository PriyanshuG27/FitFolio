package com.fitfolio.core.ml

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.ProgressUpdater
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.models.DefaultModelManager
import com.fitfolio.core.ml.models.ModelCatalog
import com.fitfolio.core.ml.models.ModelDownloadNotifications
import com.fitfolio.core.ml.models.ModelDownloadSecurityException
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelDownloadWorker
import com.fitfolio.core.ml.models.ModelFileDownloader
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelNetworkException
import com.fitfolio.core.ml.models.ModelSpec
import com.fitfolio.core.ml.models.ModelVariantChecksum
import com.fitfolio.core.ml.models.ModelVerificationException
import com.fitfolio.core.ml.models.ProgressNotificationThrottler
import com.google.common.util.concurrent.Futures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelDownloaderAndWorkerTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tls: MlTestTlsSupport.TlsBundle
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DefaultModelManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        storagePaths = StoragePaths.fromContext(context, databaseName = "ml_models_test.db").apply {
            modelsDir.deleteRecursively()
            ensureDirectories()
        }
        val parkedWorkerFactory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = object : androidx.work.CoroutineWorker(appContext, workerParameters) {
                override suspend fun doWork(): Result {
                    CompletableDeferred<Unit>().await()
                    return Result.success()
                }
            }
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(parkedWorkerFactory).build(),
        )
        tls = MlTestTlsSupport.createLocalhostTls()
        server = MockWebServer()
        server.useHttps(tls.serverSocketFactory, false)
        server.start()
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
        server.shutdown()
    }

    private fun localhostUrl(path: String): String =
        server.url(path).newBuilder().host("localhost").build().toString()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun downloaderForLocalhost(maxBytes: Long = ModelCatalog.MAX_MODEL_DOWNLOAD_BYTES): ModelFileDownloader =
        ModelFileDownloader(
            storagePaths = storagePaths,
            baseClient = tls.clientOkHttp,
            hostChecker = { host -> host == "localhost" || host == "127.0.0.1" },
            maxDownloadBytes = maxBytes,
        )

    @Test
    fun `downloadsToPartVerifiesSha256AndAtomicallyPromotesInNoBackupModelsDir`() = runBlocking {
        val payload = ByteArray(4096) { (it * 31 + 7).toByte() }
        val expectedSha = sha256Hex(payload)
        val spec = ModelSpec(
            kind = ModelKind.FASHION_SIGLIP_Q4F16,
            displayName = "Test Vision Q4F16",
            fileName = "vision_model_q4f16.onnx",
            downloadUrl = localhostUrl("/onnx/vision_model_q4f16.onnx"),
            primaryChecksum = ModelVariantChecksum(payload.size.toLong(), expectedSha),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload)),
        )

        val downloader = downloaderForLocalhost()
        val resultFile = downloader.downloadAndVerify(spec)

        assertEquals(storagePaths.modelsDir.canonicalFile, resultFile.parentFile?.canonicalFile)
        assertTrue(resultFile.absolutePath.contains("no_backup"))
        assertTrue(resultFile.exists())
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())
        assertArrayEquals(payload, resultFile.readBytes())
        assertNotNull(downloader.verifyExistingFile(spec))
    }

    @Test
    fun `rejectsSha256MismatchOversizeCleartextAndUnsafeRedirectsAndCleansPartFile`() = runBlocking {
        val goodPayload = ByteArray(1024) { 0x11 }
        val badPayload = ByteArray(1024) { 0x22 }
        val expectedSha = sha256Hex(goodPayload)
        val spec = ModelSpec(
            kind = ModelKind.FASHION_SIGLIP_Q4F16,
            displayName = "Test Model",
            fileName = "vision_model_q4f16.onnx",
            downloadUrl = localhostUrl("/model.onnx"),
            primaryChecksum = ModelVariantChecksum(goodPayload.size.toLong(), expectedSha),
        )
        val downloader = downloaderForLocalhost(maxBytes = 2048L)

        // 1. SHA-256 mismatch with exact matching byte size deletes .part and creates no .onnx
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(badPayload)))
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelVerificationException on tampered SHA-256")
        } catch (ve: ModelVerificationException) {
            assertTrue(ve.message!!.contains("SHA-256"))
        }
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())
        assertFalse(File(storagePaths.modelsDir, spec.fileName).exists())

        // 2a. Pre-flight spec size over cap rejects immediately with zero HTTP calls
        val hugePayload = ByteArray(4096) { 0x33 }
        val requestsBeforePreflight = server.requestCount
        try {
            downloader.downloadAndVerify(
                spec.copy(primaryChecksum = ModelVariantChecksum(hugePayload.size.toLong(), sha256Hex(hugePayload))),
            )
            fail("Expected ModelDownloadSecurityException for spec exceeding byte cap")
        } catch (se: ModelDownloadSecurityException) {
            assertTrue(se.message!!.contains("exceeds cap"))
        }
        assertEquals(requestsBeforePreflight, server.requestCount)
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())

        // 2b. Declared Content-Length over maxBytes rejects before streaming to .part
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(hugePayload)))
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelDownloadSecurityException for declared Content-Length exceeding ceiling")
        } catch (se: ModelDownloadSecurityException) {
            assertTrue(se.message!!.contains("exceeds ceiling"))
        }
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())

        // 2c. Chunked oversize stream (without Content-Length) aborts mid-stream and deletes .part
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(Buffer().write(hugePayload), 512))
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelVerificationException on oversized chunked stream")
        } catch (ve: ModelVerificationException) {
            assertTrue(ve.message!!.contains("exceeded expected"))
        }
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())

        // 3. HTTP cleartext URL blocked pre-flight
        val cleartextSpec = spec.copy(downloadUrl = "http://huggingface.co/model.onnx")
        try {
            downloader.downloadAndVerify(cleartextSpec)
            fail("Expected ModelDownloadSecurityException for cleartext HTTP")
        } catch (se: ModelDownloadSecurityException) {
            assertTrue(se.message!!.contains("HTTPS"))
        }

        // 4. Redirect to untrusted host OR HTTP downgrade blocked pre-connect (zero calls to target)
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "https://evil.example.com/payload.onnx"),
        )
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelDownloadSecurityException on redirect to untrusted host")
        } catch (se: ModelDownloadSecurityException) {
            assertTrue(se.message!!.contains("evil.example.com"))
        }

        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "http://localhost:${server.port}/downgrade.onnx"),
        )
        val countBeforeDowngrade = server.requestCount
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelDownloadSecurityException on HTTP downgrade redirect")
        } catch (se: ModelDownloadSecurityException) {
            assertTrue(se.message!!.contains("HTTPS"))
        }
        assertEquals(countBeforeDowngrade + 1, server.requestCount)

        // 4b. Trusted HTTPS allowlisted redirect succeeds cleanly
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", localhostUrl("/redirected-final.onnx")),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(goodPayload)))
        val redirectedFile = downloader.downloadAndVerify(spec)
        assertArrayEquals(goodPayload, redirectedFile.readBytes())

        // 5. HTTP 500 throws ModelNetworkException and cleans .part
        server.enqueue(MockResponse().setResponseCode(500))
        try {
            downloader.downloadAndVerify(spec)
            fail("Expected ModelNetworkException on HTTP 500")
        } catch (_: ModelNetworkException) {
            // expected
        }
        assertFalse(File(storagePaths.modelsDir, "${spec.fileName}.part").exists())
    }

    @Test
    fun `segformerLocalPreStagedAndCatalogConstantsVerifyCleanly`() {
        val downloader = downloaderForLocalhost()

        // Verify pinned SHA-256 constants match #10/#11
        assertEquals(53_686_874L, ModelCatalog.FASHION_SIGLIP_Q4F16.primaryChecksum.expectedSizeBytes)
        assertEquals(
            "988c55937d35228f860bcc90742940ec3efe8d00054518249f6c82b66e1b4a7c",
            ModelCatalog.FASHION_SIGLIP_Q4F16.primaryChecksum.sha256Hex,
        )
        assertEquals(93_973_410L, ModelCatalog.FASHION_SIGLIP_INT8.primaryChecksum.expectedSizeBytes)
        assertEquals(4_384_537L, ModelCatalog.SEGFORMER_B0_CLOTHES.primaryChecksum.expectedSizeBytes)
        assertEquals(
            4_133_711L,
            ModelCatalog.SEGFORMER_B0_CLOTHES.acceptedPreStagedVariants.single().expectedSizeBytes,
        )

        // Pre-staged variant checksum verification test using realistic tiny test spec
        val preStagedBytes = ByteArray(512) { 0x5A }
        val customSpec = ModelSpec(
            kind = ModelKind.SEGFORMER_B0_CLOTHES,
            displayName = "SegFormer",
            fileName = "segformer_b0_clothes_int8.onnx",
            downloadUrl = localhostUrl("/segformer.onnx"),
            primaryChecksum = ModelVariantChecksum(256L, sha256Hex(ByteArray(256) { 0x1A })),
            acceptedPreStagedVariants = listOf(ModelVariantChecksum(512L, sha256Hex(preStagedBytes))),
        )
        val file = File(storagePaths.modelsDir, customSpec.fileName).apply { writeBytes(preStagedBytes) }
        assertNotNull(downloader.verifyExistingFile(customSpec))

        // Corrupt 1 byte -> verifyExistingFile returns null AND deletes corrupt file from disk
        file.writeBytes(preStagedBytes.copyOf().also { it[10] = (it[10].toInt() xor 0xFF).toByte() })
        assertNull(downloader.verifyExistingFile(customSpec))
        assertFalse(file.exists())
    }

    @Test
    fun `workManagerEnqueuesUnmeteredWifiAndWorkerHandlesSuccessVerificationFailAndRetry`() = runBlocking {
        val downloader = downloaderForLocalhost()
        val manager = DefaultModelManager(context, storagePaths, downloader)

        // 1. Enqueue enforces NetworkType.CONNECTED (allows Wi-Fi and mobile data)
        val workId = manager.enqueueWifiModelDownload(includeOutfitSplitter = true)
        val workInfo = WorkManager.getInstance(context).getWorkInfoById(workId).await()!!
        assertEquals(NetworkType.CONNECTED, workInfo.constraints.requiredNetworkType)
        assertEquals(ModelDownloadState.QUEUED_WIFI, manager.status.value.downloadState)
        manager.cancelDownloads()

        // 2. Worker succeeds and promotes verified models
        val visionBytes = ByteArray(600) { 0x42 }
        val segBytes = ByteArray(400) { 0x24 }
        val testSpecs = mapOf(
            ModelKind.FASHION_SIGLIP_Q4F16 to ModelSpec(
                kind = ModelKind.FASHION_SIGLIP_Q4F16,
                displayName = "Vision",
                fileName = "vision_model_q4f16.onnx",
                downloadUrl = localhostUrl("/vision.onnx"),
                primaryChecksum = ModelVariantChecksum(visionBytes.size.toLong(), sha256Hex(visionBytes)),
            ),
            ModelKind.SEGFORMER_B0_CLOTHES to ModelSpec(
                kind = ModelKind.SEGFORMER_B0_CLOTHES,
                displayName = "SegFormer",
                fileName = "segformer_b0_clothes_int8.onnx",
                downloadUrl = localhostUrl("/segformer.onnx"),
                primaryChecksum = ModelVariantChecksum(segBytes.size.toLong(), sha256Hex(segBytes)),
            ),
        )

        fun buildWorker(runAttempt: Int = 0): ModelDownloadWorker {
            val factory = object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = ModelDownloadWorker(
                    appContext = appContext,
                    workerParams = workerParameters,
                    downloader = downloader,
                    modelManager = manager,
                ).apply {
                    specResolverForTest = { kind -> testSpecs.getValue(kind) }
                }
            }
            return TestListenableWorkerBuilder.from(context, ModelDownloadWorker::class.java)
                .setWorkerFactory(factory)
                .setInputData(
                    workDataOf(
                        ModelDownloadWorker.KEY_MODEL_KINDS to arrayOf(
                            ModelKind.FASHION_SIGLIP_Q4F16.name,
                            ModelKind.SEGFORMER_B0_CLOTHES.name,
                        ),
                    ),
                )
                .setRunAttemptCount(runAttempt)
                .build()
        }

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(visionBytes)))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(segBytes)))
        val successResult = buildWorker().startWork().await()
        assertEquals(ListenableWorker.Result.success(), successResult)
        assertTrue(File(storagePaths.modelsDir, "vision_model_q4f16.onnx").exists())
        assertTrue(File(storagePaths.modelsDir, "segformer_b0_clothes_int8.onnx").exists())
        assertEquals(ModelDownloadState.READY, manager.status.value.downloadState)

        // 3. Transient HTTP error triggers Result.retry() when runAttempt < 3
        manager.deleteDownloadedModels()
        assertFalse(File(storagePaths.modelsDir, "vision_model_q4f16.onnx").exists())
        server.enqueue(MockResponse().setResponseCode(503))
        val retryResult = buildWorker(runAttempt = 1).startWork().await()
        assertEquals(ListenableWorker.Result.retry(), retryResult)

        // 4. Checksum tamper fails immediately without retry
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(ByteArray(600) { 0x7F })))
        val failResult = buildWorker(runAttempt = 0).startWork().await()
        assertTrue(failResult is ListenableWorker.Result.Failure)
        assertFalse(File(storagePaths.modelsDir, "vision_model_q4f16.onnx.part").exists())
    }

    @Test
    fun `notificationChannelAndPre36CompatFallbackNotificationsConfigureProgressCorrectly`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        assertNull(manager.getNotificationChannel(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID))

        val determinate = ModelDownloadNotifications.buildProgressNotification(
            context = context,
            title = "Downloading AI Models",
            text = "Downloading Vision • 42%",
            percent = 42,
            indeterminate = false,
        )
        val channel = manager.getNotificationChannel(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel!!.importance)
        assertEquals(ModelDownloadWorker.NOTIFICATION_CHANNEL_NAME, channel.name.toString())
        assertFalse(channel.canShowBadge())

        assertEquals(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID, determinate.channelId)
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, determinate.category)
        assertTrue((determinate.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((determinate.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertEquals(42, determinate.extras.getInt(Notification.EXTRA_PROGRESS, -1))
        assertEquals(100, determinate.extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1))
        assertFalse(determinate.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, true))
        val detShadow = shadowOf(determinate)
        assertTrue(detShadow.isOngoing)
        assertEquals(42, detShadow.progress)
        assertEquals(100, detShadow.max)
        assertFalse(detShadow.isIndeterminate)
        assertEquals("Downloading AI Models", detShadow.contentTitle.toString())
        assertEquals("Downloading Vision • 42%", detShadow.contentText.toString())

        val clamped = ModelDownloadNotifications.buildProgressNotification(
            context = context,
            title = "Downloading AI Models",
            text = "Completed",
            percent = 140,
            indeterminate = false,
        )
        assertEquals(100, clamped.extras.getInt(Notification.EXTRA_PROGRESS, -1))

        val indeterminate = ModelDownloadNotifications.buildProgressNotification(
            context = context,
            title = "Downloading AI Models",
            text = "Preparing download...",
            percent = 35,
            indeterminate = true,
        )
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, indeterminate.category)
        assertTrue((indeterminate.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((indeterminate.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue(indeterminate.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false))
        assertEquals(0, indeterminate.extras.getInt(Notification.EXTRA_PROGRESS, -1))
        assertEquals(100, indeterminate.extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1))
        assertTrue(shadowOf(indeterminate).isIndeterminate)
    }

    @Test
    fun `progressNotificationThrottlerDeduplicatesRapidUpdatesAndEmitsTransitions`() {
        var nowMs = 1_000L
        val throttler = ProgressNotificationThrottler(minIntervalMs = 250L, clockMs = { nowMs })

        assertTrue(throttler.shouldNotify(modelIndex = 0, percent = 0, indeterminate = true, force = true))
        // Transition from indeterminate -> determinate emits immediately.
        nowMs = 1_010L
        assertTrue(throttler.shouldNotify(modelIndex = 0, percent = 10, indeterminate = false))
        // Rapid chunk within 250ms is throttled.
        nowMs = 1_100L
        assertFalse(throttler.shouldNotify(modelIndex = 0, percent = 20, indeterminate = false))
        // After 250ms with identical percent, no duplicate notification.
        nowMs = 1_300L
        assertFalse(throttler.shouldNotify(modelIndex = 0, percent = 10, indeterminate = false))
        // After 250ms with new percent, notification emits.
        assertTrue(throttler.shouldNotify(modelIndex = 0, percent = 35, indeterminate = false))
        // Reaching 100% emits immediately even within the throttle window.
        nowMs = 1_310L
        assertTrue(throttler.shouldNotify(modelIndex = 0, percent = 100, indeterminate = false))
    }

    @Test
    fun `workerGetForegroundInfoPromotesWithDataSyncAndHandlesFgsFallbackCleanly`() = runBlocking {
        val downloader = downloaderForLocalhost()
        val manager = DefaultModelManager(context, storagePaths, downloader)
        val payload = ByteArray(256 * 1024) { (it * 13 + 3).toByte() }
        val testSpec = ModelSpec(
            kind = ModelKind.FASHION_SIGLIP_Q4F16,
            displayName = "Test Vision Q4F16",
            fileName = "vision_model_q4f16.onnx",
            downloadUrl = localhostUrl("/vision_large.onnx"),
            primaryChecksum = ModelVariantChecksum(payload.size.toLong(), sha256Hex(payload)),
        )

        val foregroundInfos = mutableListOf<ForegroundInfo>()
        val progressDataUpdates = mutableListOf<Data>()
        var fakeClockMs = 5_000L

        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = ModelDownloadWorker(
                appContext = appContext,
                workerParams = workerParameters,
                downloader = downloader,
                modelManager = manager,
            ).apply {
                specResolverForTest = { testSpec }
                clockMs = {
                    fakeClockMs += 50L
                    fakeClockMs
                }
            }
        }

        val worker = TestListenableWorkerBuilder.from(context, ModelDownloadWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL_KINDS to arrayOf(ModelKind.FASHION_SIGLIP_Q4F16.name)))
            .setForegroundUpdater(
                ForegroundUpdater { _, _: UUID, foregroundInfo: ForegroundInfo ->
                    foregroundInfos.add(foregroundInfo)
                    Futures.immediateFuture(null)
                },
            )
            .setProgressUpdater(
                ProgressUpdater { _, _: UUID, data: Data ->
                    progressDataUpdates.add(data)
                    Futures.immediateFuture(null)
                },
            )
            .build()

        val initialFgInfo = worker.getForegroundInfo()
        assertEquals(ModelDownloadWorker.NOTIFICATION_ID, initialFgInfo.notificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, initialFgInfo.foregroundServiceType)
        assertEquals(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID, initialFgInfo.notification.channelId)
        assertTrue((initialFgInfo.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, initialFgInfo.notification.category)

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(notificationManager.getNotificationChannel(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID))

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val result = worker.startWork().await()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, foregroundInfos.size)
        assertEquals(ModelDownloadWorker.NOTIFICATION_ID, foregroundInfos.single().notificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, foregroundInfos.single().foregroundServiceType)

        val postedNotification = shadowOf(notificationManager).getNotification(ModelDownloadWorker.NOTIFICATION_ID)
        assertNotNull(postedNotification)
        assertEquals(100, postedNotification!!.extras.getInt(Notification.EXTRA_PROGRESS, -1))
        assertFalse(postedNotification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, true))
        assertTrue((postedNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)

        assertEquals(1, progressDataUpdates.size)
        val progressData = progressDataUpdates.single()
        assertEquals(ModelKind.FASHION_SIGLIP_Q4F16.name, progressData.getString(ModelDownloadWorker.KEY_CURRENT_MODEL))
        assertEquals(1, progressData.getInt(ModelDownloadWorker.KEY_COMPLETED_COUNT, -1))
        assertEquals(1, progressData.getInt(ModelDownloadWorker.KEY_TOTAL_COUNT, -1))

        // Simulated Android 14+ FGS promotion denial never breaks worker execution.
        manager.deleteDownloadedModels()
        val fgsDeniedFactory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = ModelDownloadWorker(
                appContext = appContext,
                workerParams = workerParameters,
                downloader = downloader,
                modelManager = manager,
            ).apply {
                specResolverForTest = { testSpec }
                forceForegroundErrorForTest = IllegalStateException("Simulated FGS restriction")
            }
        }
        val deniedWorker = TestListenableWorkerBuilder.from(context, ModelDownloadWorker::class.java)
            .setWorkerFactory(fgsDeniedFactory)
            .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL_KINDS to arrayOf(ModelKind.FASHION_SIGLIP_Q4F16.name)))
            .build()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        assertEquals(ListenableWorker.Result.success(), deniedWorker.startWork().await())
    }
}
