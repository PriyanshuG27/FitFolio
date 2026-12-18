package com.fitfolio.feature.wardrobe

import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.pm.ServiceInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.classifier.FashionClassification
import com.fitfolio.core.ml.classifier.VisualClassificationHints
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ml.segmentation.ForegroundSegmenter
import com.fitfolio.core.ml.segmentation.OutfitPartSegmenter
import com.fitfolio.core.ml.segmentation.SegmentedOutfitPart
import com.fitfolio.core.ml.vision.GarmentVisionTagger
import com.fitfolio.core.ml.vision.VisionBatchOutcome
import com.fitfolio.core.ml.vision.VisionTagPrediction
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.feature.wardrobe.batch.BatchIngestionStatus
import com.fitfolio.feature.wardrobe.batch.BatchIngestionWorker
import com.fitfolio.feature.wardrobe.batch.HiltBatchIngestionGateway
import org.robolectric.shadows.ShadowContentResolver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class BatchIngestionWorkerTest {

    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths
    private lateinit var tempHelper: CameraTempFileHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "batch_worker_test.db").apply {
            cutoutsDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
        tempHelper = CameraTempFileHelper(storagePaths)
    }

    @After
    fun tearDown() {
        runCatching { WorkManagerTestInitHelper.closeWorkDatabase() }
        storagePaths.cutoutsDir.deleteRecursively()
        storagePaths.cameraTempDir.deleteRecursively()
    }

    private fun createExifJpeg(targetFile: File, width: Int, height: Int, color: Int): File {
        targetFile.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(targetFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        val exif = ExifInterface(targetFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, "FitFolioBatchCam")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "28/1,36/1,50/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.saveAttributes()
        return targetFile
    }

    @Test
    fun batchWorkerProcesses20UrisSequentiallyWithMutexRecycleIsolationAndIsDraftTrue() = runBlocking {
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
                    delay(2L)
                    val out = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
                    val pixels = IntArray(sourceBitmap.width * sourceBitmap.height)
                    sourceBitmap.getPixels(pixels, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    out.setPixels(pixels, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    trackedOutputBitmaps.add(out)
                    return out
                } finally {
                    activeOps.decrementAndGet()
                }
            }
        }

        val dressPreset = CategoryDefaults.findBySubCategory("Dress")!!
        val unitEmbedding = Float16Codec.l2Normalize(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == 0) 1f else 0f },
        )
        val fp16Embedding = Float16Codec.encodeEmbedding(unitEmbedding)
        val stubClassification = FashionClassification(
            suggestedPreset = dressPreset,
            predictedSubCategory = dressPreset.subCategory,
            predictedSlot = GarmentSlot.ONE_PIECE,
            predictedPattern = GarmentPattern.SOLID,
            predictedFabric = dressPreset.fabric,
            predictedFit = dressPreset.fit,
            formality = dressPreset.formality,
            warmth = dressPreset.warmth,
            occasions = dressPreset.occasions,
            isVersatileBridge = dressPreset.isVersatileBridge,
            rainSensitive = dressPreset.rainSensitive,
            wearLimit = dressPreset.wearLimit,
            subcategoryConfidence = 0.92f,
            subcategoryMargin = 0.45f,
        )
        val stubVisionTagger = object : GarmentVisionTagger {
            override suspend fun tagCutouts(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
            ): VisionBatchOutcome = VisionBatchOutcome.Success(
                cutoutBitmaps.map {
                    VisionTagPrediction(
                        embeddingFp16 = fp16Embedding,
                        normalizedEmbedding = unitEmbedding,
                        classification = stubClassification,
                    )
                },
            )

            override suspend fun tagCutoutsWithHints(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
                visualHintsPerCutout: List<VisualClassificationHints?>,
            ): VisionBatchOutcome = tagCutouts(cutoutBitmaps, allowedSlotsPerCutout)
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = trackingSegmenter,
            cameraTempFileHelper = tempHelper,
            visionTagger = stubVisionTagger,
        )
        val repository = FakeWardrobe1DRepository()

        val palette = listOf(
            Color.rgb(0x14, 0x14, 0x14),
            Color.rgb(0xF5, 0xF1, 0xE6),
            Color.rgb(0x1B, 0x2A, 0x4A),
            Color.rgb(0x6B, 0x1D, 0x2F),
            Color.rgb(0x55, 0x6B, 0x2F),
        )
        val failingIndices = setOf(4, 15)
        val uris = mutableListOf<Uri>()
        val stagedFiles = mutableListOf<File>()

        for (i in 0 until 20) {
            if (i in failingIndices) {
                uris.add(Uri.fromFile(File(storagePaths.cameraTempDir, "batch_staging/missing_$i.jpg")))
            } else {
                val raw = createExifJpeg(
                    targetFile = File(storagePaths.cameraTempDir, "raw_$i.jpg"),
                    width = 1600,
                    height = 1200,
                    color = palette[i % palette.size],
                )
                val staged = tempHelper.stageUriToTempFile(context, Uri.fromFile(raw))
                raw.delete()
                stagedFiles.add(staged)
                uris.add(Uri.fromFile(staged))
            }
        }

        val progressSnapshots = mutableListOf<Data>()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            ).apply {
                clockMs = { 1_750_000_000_000L }
                forceForegroundErrorForTest = IllegalStateException("Simulated Android 14 FGS restriction")
                onProgressForTest = { progressSnapshots.add(it) }
            }
        }

        val worker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(BatchIngestionWorker.buildInputData(uris))
            .build()

        val result = worker.startWork().await()
        assertTrue("Batch worker should succeed with partial failure isolation, got $result", result is ListenableWorker.Result.Success)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertEquals(20, output.getInt(BatchIngestionWorker.KEY_COMPLETED_COUNT, -1))
        assertEquals(20, output.getInt(BatchIngestionWorker.KEY_TOTAL_COUNT, -1))
        assertEquals(2, output.getInt(BatchIngestionWorker.KEY_FAILED_COUNT, -1))
        assertEquals(18, output.getInt(BatchIngestionWorker.KEY_SUCCEEDED_COUNT, -1))

        // Strictly sequential single-model mutex execution
        assertEquals(1, maxConcurrent.get())
        assertEquals(18, observedDimensions.size)
        assertTrue(
            "All decoded images must be downscaled to <= 1024 px",
            observedDimensions.all { (w, h) -> maxOf(w, h) <= GarmentIngestionProcessor.MAX_DIMENSION_PX },
        )

        // Deterministic Bitmap.recycle() & staged file cleanup
        assertEquals(18, trackedInputBitmaps.size)
        assertEquals(18, trackedOutputBitmaps.size)
        assertTrue("All upright bitmaps must be recycled", trackedInputBitmaps.all { it.isRecycled })
        assertTrue("All segmented bitmaps must be recycled", trackedOutputBitmaps.all { it.isRecycled })
        assertTrue("All staged temp files must be deleted", stagedFiles.none { it.exists() })

        // Progress emissions stepped from 0..20 with exact totalCount and failedCount
        assertEquals(21, progressSnapshots.size)
        assertEquals(0, progressSnapshots.first().getInt(BatchIngestionWorker.KEY_COMPLETED_COUNT, -1))
        assertEquals(20, progressSnapshots.last().getInt(BatchIngestionWorker.KEY_COMPLETED_COUNT, -1))
        assertEquals(2, progressSnapshots.last().getInt(BatchIngestionWorker.KEY_FAILED_COUNT, -1))
        assertEquals(18, progressSnapshots.last().getInt(BatchIngestionWorker.KEY_SUCCEEDED_COUNT, -1))

        // Persisted items are strictly isolated as drafts with embeddings intact
        assertEquals(0, repository.observeGarments().first().size)
        val savedDrafts = repository.observeDraftGarments().first()
        assertEquals(18, savedDrafts.size)
        assertTrue(savedDrafts.all { it.isDraft })
        assertTrue(savedDrafts.all { File(storagePaths.cutoutsDir, it.imageCutoutPath).exists() })
        assertTrue(
            savedDrafts.all { draft ->
                repository.getGarmentEmbedding(draft.id)?.vectorFp16?.size == Float16Codec.EMBEDDING_BYTE_SIZE
            },
        )
    }

    @Test
    fun batchWorkerPropagatesCancellationRecyclesBitmapsAndCleansRemainingTempFiles() = runBlocking {
        val enteredFirst = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val capturedInputs = mutableListOf<Bitmap>()

        val suspendingSegmenter = object : ForegroundSegmenter {
            override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                capturedInputs.add(sourceBitmap)
                enteredFirst.complete(Unit)
                releaseFirst.await()
                return Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
            }
        }
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = suspendingSegmenter,
            cameraTempFileHelper = tempHelper,
        )
        val repository = FakeWardrobe1DRepository()

        val stagedFiles = (0 until 3).map { idx ->
            val raw = createExifJpeg(File(storagePaths.cameraTempDir, "cancel_$idx.jpg"), 400, 400, Color.DKGRAY)
            val staged = tempHelper.stageUriToTempFile(context, Uri.fromFile(raw))
            raw.delete()
            staged
        }
        val uris = stagedFiles.map { Uri.fromFile(it) }

        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }
        val worker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(BatchIngestionWorker.buildInputData(uris))
            .build()

        val job = async { worker.doWork() }
        enteredFirst.await()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertTrue("Active upright bitmap must be recycled on cancellation", capturedInputs.all { it.isRecycled })
        assertTrue("All staged files (active + remaining) must be cleaned on cancellation", stagedFiles.none { it.exists() })
        assertTrue("No partial cutout may remain after cancellation", storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
        assertTrue(repository.observeDraftGarments().first().isEmpty())
    }

    @Test
    fun batchWorkerReturnsFailureOnEmptyOrAllFailedUris() = runBlocking {
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap = sourceBitmap
            },
            cameraTempFileHelper = tempHelper,
        )
        val repository = FakeWardrobe1DRepository()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }

        val emptyWorker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .build()
        val emptyResult = emptyWorker.startWork().await()
        assertTrue(emptyResult is ListenableWorker.Result.Failure)

        val missingUris = listOf(
            Uri.fromFile(File(storagePaths.cameraTempDir, "nope_1.jpg")),
            Uri.fromFile(File(storagePaths.cameraTempDir, "nope_2.jpg")),
        )
        val allFailWorker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(BatchIngestionWorker.buildInputData(missingUris))
            .build()
        val allFailResult = allFailWorker.startWork().await()
        assertTrue(allFailResult is ListenableWorker.Result.Failure)
        val outData = (allFailResult as ListenableWorker.Result.Failure).outputData
        assertEquals(2, outData.getInt(BatchIngestionWorker.KEY_FAILED_COUNT, -1))
        assertEquals(0, outData.getInt(BatchIngestionWorker.KEY_SUCCEEDED_COUNT, -1))
    }

    @Test
    fun hiltBatchIngestionGatewayStagesEnqueuesCapsAt30AndMapsWorkManagerProgress() = runBlocking {
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap {
                    val out = Bitmap.createBitmap(
                        sourceBitmap.width,
                        sourceBitmap.height,
                        Bitmap.Config.ARGB_8888,
                    )
                    val pixels = IntArray(sourceBitmap.width * sourceBitmap.height)
                    sourceBitmap.getPixels(pixels, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    out.setPixels(pixels, 0, sourceBitmap.width, 0, 0, sourceBitmap.width, sourceBitmap.height)
                    return out
                }
            },
            cameraTempFileHelper = tempHelper,
        )
        val repository = FakeWardrobe1DRepository()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }

        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(factory)
                .setExecutor(SynchronousExecutor())
                .build(),
        )

        val gateway = HiltBatchIngestionGateway(context, tempHelper)
        val sourceUris = (0 until 35).map { idx ->
            val f = createExifJpeg(File(storagePaths.cameraTempDir, "wm_$idx.jpg"), 256, 256, Color.BLUE)
            Uri.fromFile(f)
        }

        val workId = gateway.enqueueBatch(sourceUris)
        val info = WorkManager.getInstance(context)
            .getWorkInfoByIdFlow(workId)
            .first { it != null && it.state.isFinished }!!
        assertEquals(WorkInfo.State.SUCCEEDED, info.state)
        val progress = gateway.observeBatchProgress().first { it.status == BatchIngestionStatus.SUCCEEDED }
        assertEquals(BatchIngestionWorker.MAX_BATCH_SIZE, progress.totalCount)
        assertEquals(BatchIngestionWorker.MAX_BATCH_SIZE, progress.completedCount)
        assertEquals(BatchIngestionWorker.MAX_BATCH_SIZE, progress.succeededCount)
        assertEquals(0, progress.failedCount)
        assertEquals(BatchIngestionWorker.MAX_BATCH_SIZE, repository.observeDraftGarments().first().size)
        assertEquals(0, repository.observeGarments().first().size)
    }

    @Test
    fun createNotificationBuildsChannelAndPre36ProgressNotificationsAndForegroundInfo() = runBlocking {
        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap = sourceBitmap
            },
            cameraTempFileHelper = tempHelper,
        )
        val repository = FakeWardrobe1DRepository()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }
        val worker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .build()

        val indeterminateNotification = worker.createNotification(completedCount = 0, totalCount = 0)
        assertEquals("Importing Wardrobe Photos", indeterminateNotification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Preparing wardrobe batch import...", indeterminateNotification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(indeterminateNotification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false))
        assertTrue((indeterminateNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((indeterminateNotification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)

        val determinateNotification = worker.createNotification(completedCount = 7, totalCount = 20)
        assertEquals("Processed 7 of 20 garments", determinateNotification.extras.getString(Notification.EXTRA_TEXT))
        assertFalse(determinateNotification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, true))
        assertEquals(7, determinateNotification.extras.getInt(Notification.EXTRA_PROGRESS, -1))
        assertEquals(20, determinateNotification.extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1))

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(manager.getNotificationChannel(BatchIngestionWorker.NOTIFICATION_CHANNEL_ID))

        val fgInfo = worker.getForegroundInfo()
        assertEquals(BatchIngestionWorker.NOTIFICATION_ID, fgInfo.notificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, fgInfo.foregroundServiceType)
    }

    @Test
    fun batchWorkerWithDeduplicateClustersCollapsesOver085CosineAndPreservesUnique() = runBlocking {
        val vecA1 = Float16Codec.l2Normalize(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == 0) 1f else 0f },
        )
        val vecA2 = Float16Codec.l2Normalize(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
                when (idx) {
                    0 -> 0.92f
                    1 -> 0.39f
                    else -> 0f
                }
            },
        )
        val vecB = Float16Codec.l2Normalize(
            FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == 2) 1f else 0f },
        )

        val topPreset = CategoryDefaults.forSlot(GarmentSlot.TOP).first()
        val bottomPreset = CategoryDefaults.forSlot(GarmentSlot.BOTTOM).first()

        var callIdx = 0
        val vectors = listOf(vecA1, vecA2, vecB)
        val presets = listOf(topPreset, topPreset, bottomPreset)
        val slots = listOf(GarmentSlot.TOP, GarmentSlot.TOP, GarmentSlot.BOTTOM)

        val stubTagger = object : GarmentVisionTagger {
            override suspend fun tagCutouts(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
            ): VisionBatchOutcome {
                val i = callIdx++
                val vec = vectors[i]
                val preset = presets[i]
                val slot = slots[i]
                return VisionBatchOutcome.Success(
                    listOf(
                        VisionTagPrediction(
                            embeddingFp16 = Float16Codec.encodeEmbedding(vec),
                            normalizedEmbedding = vec,
                            classification = FashionClassification(
                                suggestedPreset = preset,
                                predictedSubCategory = preset.subCategory,
                                predictedSlot = slot,
                                predictedPattern = GarmentPattern.SOLID,
                                predictedFabric = preset.fabric,
                                predictedFit = preset.fit,
                                formality = preset.formality,
                                warmth = preset.warmth,
                                occasions = preset.occasions,
                                isVersatileBridge = preset.isVersatileBridge,
                                rainSensitive = preset.rainSensitive,
                                wearLimit = preset.wearLimit,
                                subcategoryConfidence = 0.91f,
                                subcategoryMargin = 0.40f,
                            ),
                        ),
                    ),
                )
            }

            override suspend fun tagCutoutsWithHints(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
                visualHintsPerCutout: List<VisualClassificationHints?>,
            ): VisionBatchOutcome = tagCutouts(cutoutBitmaps, allowedSlotsPerCutout)
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap =
                    Bitmap.createBitmap(sourceBitmap)
            },
            cameraTempFileHelper = tempHelper,
            visionTagger = stubTagger,
        )
        val repository = FakeWardrobe1DRepository()

        val palette = listOf(Color.BLACK, Color.BLACK, Color.rgb(0xC8, 0xB8, 0x9A))
        val uris = palette.mapIndexed { idx, color ->
            val raw = createExifJpeg(
                File(storagePaths.cameraTempDir, "dedupe_$idx.jpg"),
                width = 256,
                height = 256,
                color = color,
            )
            Uri.fromFile(raw)
        }

        lateinit var workerRef: BatchIngestionWorker
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            ).also { workerRef = it }
        }

        val worker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(BatchIngestionWorker.buildInputData(uris, deduplicate = true))
            .build()

        val result = worker.startWork().await()
        assertTrue(result is ListenableWorker.Result.Success)
        val out = (result as ListenableWorker.Result.Success).outputData
        assertEquals(2, out.getInt(BatchIngestionWorker.KEY_SUCCEEDED_COUNT, -1))
        assertEquals(2, out.getInt(BatchIngestionWorker.KEY_CLUSTER_COUNT, -1))
        assertEquals(1, out.getInt(BatchIngestionWorker.KEY_DEDUPLICATED_COUNT, -1))
        assertEquals(2, repository.observeDraftGarments().first().size)
        assertEquals(2, workerRef.lastClustersForTest.size)
        assertEquals(2, workerRef.lastClustersForTest.first().occurrenceCount)
    }

    @Test
    fun hiltBatchIngestionGatewayEnforcesContentSchemeMimeHeaderAnd25MibSharedBounds() = runBlocking {
        val validJpeg = createExifJpeg(File(storagePaths.cameraTempDir, "share_valid.jpg"), 128, 128, Color.BLACK)
        val textFile = File(storagePaths.cameraTempDir, "share_spoof.txt").apply {
            writeText("not a jpeg payload")
        }
        val oversizedFile = File(storagePaths.cameraTempDir, "share_huge.jpg")
        FileOutputStream(oversizedFile).use { fos ->
            fos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
            val chunk = ByteArray(1024 * 1024)
            repeat(26) { fos.write(chunk) }
            fos.flush()
        }

        val authority = "com.fitfolio.test.shareprovider"
        val filesByPath = mapOf(
            "/valid.jpg" to (validJpeg to "image/jpeg"),
            "/spoof_mime.jpg" to (textFile to "image/jpeg"),
            "/wrong_mime.txt" to (validJpeg to "text/plain"),
            "/huge.jpg" to (oversizedFile to "image/jpeg"),
        )
        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
            override fun getType(uri: Uri): String? = filesByPath[uri.path]?.second
            override fun insert(u: Uri, v: ContentValues?): Uri? = null
            override fun delete(u: Uri, s: String?, a: Array<out String>?): Int = 0
            override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
                val f = filesByPath[uri.path]?.first ?: return null
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                this.exported = true
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
        assertEquals("image/jpeg", context.contentResolver.getType(Uri.parse("content://$authority/valid.jpg")))

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap = Bitmap.createBitmap(sourceBitmap)
            },
            cameraTempFileHelper = tempHelper,
        )
        val repository = FakeWardrobe1DRepository()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setWorkerFactory(factory)
                .setExecutor(SynchronousExecutor())
                .build(),
        )

        val gateway = HiltBatchIngestionGateway(context, tempHelper)

        // All invalid (file://, wrong MIME, spoofed header, >25 MiB) -> rejected cleanly
        val allRejected = gateway.enqueueSharedBatch(
            listOf(
                Uri.fromFile(validJpeg),
                Uri.parse("content://$authority/wrong_mime.txt"),
                Uri.parse("content://$authority/spoof_mime.jpg"),
                Uri.parse("content://$authority/huge.jpg"),
            ),
        )
        assertEquals(0, allRejected.acceptedCount)
        assertEquals(4, allRejected.rejectedCount)
        assertEquals(null, allRejected.workId)

        // Mixed batch: 1 valid content:// JPEG + 2 invalid -> stages only valid URI & enables deduplication
        val mixed = gateway.enqueueSharedBatch(
            listOf(
                Uri.fromFile(validJpeg),
                Uri.parse("content://$authority/huge.jpg"),
                Uri.parse("content://$authority/valid.jpg"),
            ),
        )
        assertEquals(1, mixed.acceptedCount)
        assertEquals(2, mixed.rejectedCount)
        assertNotNull(mixed.workId)

        val info = WorkManager.getInstance(context)
            .getWorkInfoByIdFlow(mixed.workId!!)
            .first { it != null && it.state.isFinished }!!
        assertEquals(WorkInfo.State.SUCCEEDED, info.state)
        assertEquals(1, repository.observeDraftGarments().first().size)
    }

    @Test
    fun batchWorkerAutoClassifiesMixedBatchSplittingOutfitPhotosAndDeduplicating() = runBlocking {
        val topPreset = CategoryDefaults.forSlot(GarmentSlot.TOP).first()
        val bottomPreset = CategoryDefaults.forSlot(GarmentSlot.BOTTOM).first()
        val footwearPreset = CategoryDefaults.forSlot(GarmentSlot.FOOTWEAR).first()

        val hoodieVec = Float16Codec.l2Normalize(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 0) 1f else 0f })
        val teeVec = Float16Codec.l2Normalize(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 1) 1f else 0f })
        val jeansVec = Float16Codec.l2Normalize(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 2) 1f else 0f })
        val shoeVec = Float16Codec.l2Normalize(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 3) 1f else 0f })

        fun prediction(slot: GarmentSlot, preset: com.fitfolio.core.model.CategoryDefault, vec: FloatArray) =
            VisionTagPrediction(
                embeddingFp16 = Float16Codec.encodeEmbedding(vec),
                normalizedEmbedding = vec,
                classification = FashionClassification(
                    suggestedPreset = preset,
                    predictedSubCategory = preset.subCategory,
                    predictedSlot = slot,
                    predictedPattern = GarmentPattern.SOLID,
                    predictedFabric = preset.fabric,
                    predictedFit = preset.fit,
                    formality = preset.formality,
                    warmth = preset.warmth,
                    occasions = preset.occasions,
                    isVersatileBridge = preset.isVersatileBridge,
                    rainSensitive = preset.rainSensitive,
                    wearLimit = preset.wearLimit,
                    subcategoryConfidence = 0.92f,
                    subcategoryMargin = 0.45f,
                ),
            )

        val stubTagger = object : GarmentVisionTagger {
            override suspend fun tagCutouts(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
            ): VisionBatchOutcome {
                val preds = cutoutBitmaps.mapIndexed { idx, _ ->
                    when {
                        cutoutBitmaps.size == 1 -> prediction(GarmentSlot.TOP, topPreset, hoodieVec)
                        idx == 0 -> prediction(GarmentSlot.TOP, topPreset, teeVec)
                        idx == 1 -> prediction(GarmentSlot.BOTTOM, bottomPreset, jeansVec)
                        else -> prediction(GarmentSlot.FOOTWEAR, footwearPreset, shoeVec)
                    }
                }
                return VisionBatchOutcome.Success(preds)
            }

            override suspend fun tagCutoutsWithHints(
                cutoutBitmaps: List<Bitmap>,
                allowedSlotsPerCutout: List<Set<GarmentSlot>?>,
                visualHintsPerCutout: List<VisualClassificationHints?>,
            ): VisionBatchOutcome = tagCutouts(cutoutBitmaps, allowedSlotsPerCutout)
        }

        fun partBitmap(color: Int): Bitmap =
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawColor(color) }

        val outfitPartSegmenter = object : OutfitPartSegmenter {
            override suspend fun segmentOutfitParts(sourceBitmap: Bitmap): List<SegmentedOutfitPart> {
                val center = sourceBitmap.getPixel(sourceBitmap.width / 2, sourceBitmap.height / 2)
                val isOutfit = Color.green(center) > Color.blue(center) && Color.green(center) > 120
                return if (isOutfit) {
                    listOf(
                        SegmentedOutfitPart(GarmentSlot.TOP, partBitmap(Color.rgb(0xF2, 0xF2, 0xF2)), 20, 20, 220, 220, 12_000),
                        SegmentedOutfitPart(GarmentSlot.BOTTOM, partBitmap(Color.rgb(0x1B, 0x2A, 0x4A)), 30, 225, 210, 420, 14_000),
                        SegmentedOutfitPart(GarmentSlot.FOOTWEAR, partBitmap(Color.rgb(0xC8, 0xB8, 0x9A)), 40, 425, 200, 490, 3_000),
                    )
                } else {
                    listOf(
                        SegmentedOutfitPart(GarmentSlot.TOP, partBitmap(Color.rgb(0x14, 0x14, 0x14)), 10, 10, 118, 118, 9_000),
                    )
                }
            }
        }

        val processor = GarmentIngestionProcessor(
            context = context,
            storagePaths = storagePaths,
            foregroundSegmenter = object : ForegroundSegmenter {
                override suspend fun segmentForeground(sourceBitmap: Bitmap): Bitmap = Bitmap.createBitmap(sourceBitmap)
            },
            cameraTempFileHelper = tempHelper,
            visionTagger = stubTagger,
            outfitPartSegmenter = outfitPartSegmenter,
        )
        val repository = FakeWardrobe1DRepository()

        val singleUri = Uri.fromFile(createExifJpeg(File(storagePaths.cameraTempDir, "single.jpg"), 128, 128, Color.rgb(0x14, 0x14, 0x14)))
        val outfitUri1 = Uri.fromFile(createExifJpeg(File(storagePaths.cameraTempDir, "outfit1.jpg"), 256, 512, Color.rgb(0x20, 0xA0, 0x20)))
        val missingUri = Uri.fromFile(File(storagePaths.cameraTempDir, "missing.jpg"))
        val outfitUri2 = Uri.fromFile(createExifJpeg(File(storagePaths.cameraTempDir, "outfit2.jpg"), 256, 512, Color.rgb(0x20, 0xA0, 0x20)))

        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = BatchIngestionWorker(
                appContext = appContext,
                workerParams = workerParameters,
                ingestionProcessor = processor,
                wardrobeRepository = repository,
            )
        }
        val worker = TestListenableWorkerBuilder.from(context, BatchIngestionWorker::class.java)
            .setWorkerFactory(factory)
            .setInputData(BatchIngestionWorker.buildInputData(listOf(singleUri, outfitUri1, missingUri, outfitUri2), deduplicate = true))
            .build()

        val result = worker.startWork().await()
        assertTrue(result is ListenableWorker.Result.Success)
        val out = (result as ListenableWorker.Result.Success).outputData
        assertEquals(4, out.getInt(BatchIngestionWorker.KEY_COMPLETED_COUNT, -1))
        assertEquals(4, out.getInt(BatchIngestionWorker.KEY_TOTAL_COUNT, -1))
        assertEquals(1, out.getInt(BatchIngestionWorker.KEY_FAILED_COUNT, -1))
        assertEquals(2, out.getInt(BatchIngestionWorker.KEY_SPLIT_PHOTO_COUNT, -1))
        assertEquals(4, out.getInt(BatchIngestionWorker.KEY_SUCCEEDED_COUNT, -1)) // 1 single hoodie + 3 distinct outfit pieces
        assertEquals(3, out.getInt(BatchIngestionWorker.KEY_DEDUPLICATED_COUNT, -1)) // outfit2 collapsed across all 3 slots

        val savedDrafts = repository.observeDraftGarments().first()
        assertEquals(4, savedDrafts.size)
        assertTrue(savedDrafts.all { it.isDraft })
    }
}
