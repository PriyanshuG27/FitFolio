package com.fitfolio.feature.wardrobe.batch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.ui.R as CoreUiR
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sequential WorkManager worker for importing up to [MAX_BATCH_SIZE] gallery photos.
 *
 * Enforces the single-model-in-RAM invariant via [GarmentIngestionProcessor.processBatch]
 * (`pipelineMutex`, `<= 1024 px` decode downscaling, deterministic `Bitmap.recycle()`),
 * persists successfully segmented items with `isDraft = true` so drafts stay isolated
 * from Morning Feed scoring until confirmed, isolates per-URI failures, and reports
 * live WorkManager progress.
 */
@HiltWorker
class BatchIngestionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val ingestionProcessor: GarmentIngestionProcessor,
    private val wardrobeRepository: WardrobeRepository,
) : CoroutineWorker(appContext, workerParams) {

    @VisibleForTesting
    internal var clockMs: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    internal var onProgressForTest: ((Data) -> Unit)? = null

    @VisibleForTesting
    internal var forceForegroundErrorForTest: Throwable? = null

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo(completedCount = 0, totalCount = 0)

    override suspend fun doWork(): Result {
        val rawUris = inputData.getStringArray(KEY_SOURCE_URIS).orEmpty()
        val uris = rawUris
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_BATCH_SIZE)
            .map { Uri.parse(it) }
            .toList()

        if (uris.isEmpty()) {
            return Result.failure(errorData("No photos selected for batch import."))
        }

        val totalCount = uris.size
        val processedRef = AtomicInteger(0)
        var succeededCount = 0
        var failedCount = 0
        var foregroundPromoted = false

        foregroundPromoted = tryPromoteToForeground(completedCount = 0, totalCount = totalCount)
        emitProgress(
            buildProgressData(
                completedCount = 0,
                totalCount = totalCount,
                failedCount = 0,
                succeededCount = 0,
            ),
        )

        try {
            ingestionProcessor.processBatch(uris) { processedIndex, _, _, outcome ->
                if (isStopped || !currentCoroutineContext().isActive) {
                    outcome.getOrNull()?.let { created ->
                        withContext(NonCancellable) {
                            runCatching { ingestionProcessor.discardCutout(created.imageCutoutPath) }
                        }
                    }
                    throw CancellationException("Batch ingestion cancelled")
                }

                val ingestion = outcome.getOrNull()
                if (ingestion != null) {
                    try {
                        val draftGarment = ingestion.toDraftGarment(
                            isDraft = true,
                            nowEpochMs = clockMs(),
                        )
                        wardrobeRepository.upsertGarment(
                            garment = draftGarment,
                            embeddingFp16 = ingestion.embeddingFp16,
                        )
                        succeededCount++
                    } catch (ce: CancellationException) {
                        withContext(NonCancellable) {
                            runCatching { ingestionProcessor.discardCutout(ingestion.imageCutoutPath) }
                        }
                        throw ce
                    } catch (_: Throwable) {
                        withContext(NonCancellable) {
                            runCatching { ingestionProcessor.discardCutout(ingestion.imageCutoutPath) }
                        }
                        failedCount++
                    }
                } else {
                    failedCount++
                }

                processedRef.set(processedIndex)
                if (foregroundPromoted) {
                    tryUpdateNotification(completedCount = processedIndex, totalCount = totalCount)
                }

                emitProgress(
                    buildProgressData(
                        completedCount = processedIndex,
                        totalCount = totalCount,
                        failedCount = failedCount,
                        succeededCount = succeededCount,
                    ),
                )

                if (isStopped || !currentCoroutineContext().isActive) {
                    throw CancellationException("Batch ingestion stopped")
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                cleanupRemainingStagedUris(uris.drop(processedRef.get()))
            }
            throw ce
        } catch (_: Throwable) {
            withContext(NonCancellable) {
                cleanupRemainingStagedUris(uris.drop(processedRef.get()))
            }
            val finalCompleted = processedRef.get()
            return Result.failure(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = (totalCount - succeededCount).coerceAtLeast(failedCount),
                    succeededCount = succeededCount,
                    errorMessage = "Batch import stopped unexpectedly.",
                ),
            )
        }

        val finalCompleted = processedRef.get()
        return if (succeededCount == 0) {
            Result.failure(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = failedCount,
                    succeededCount = 0,
                    errorMessage = "Could not isolate garments from any selected photos.",
                ),
            )
        } else {
            Result.success(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = failedCount,
                    succeededCount = succeededCount,
                ),
            )
        }
    }

    private suspend fun emitProgress(data: Data) {
        onProgressForTest?.invoke(data)
        setProgress(data)
    }

    private suspend fun tryPromoteToForeground(completedCount: Int, totalCount: Int): Boolean {
        return try {
            forceForegroundErrorForTest?.let { throw it }
            setForeground(createForegroundInfo(completedCount, totalCount))
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Safe when ForegroundUpdater is absent in tests or Android 14+ restricts FGS start.
            false
        }
    }

    private fun tryUpdateNotification(completedCount: Int, totalCount: Int) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            manager.notify(NOTIFICATION_ID, createNotification(completedCount, totalCount))
        }
    }

    private fun createForegroundInfo(completedCount: Int, totalCount: Int): ForegroundInfo {
        val notification = createNotification(completedCount, totalCount)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    @VisibleForTesting
    internal fun createNotification(completedCount: Int, totalCount: Int): Notification {
        ensureNotificationChannel()
        val safeTotal = totalCount.coerceAtLeast(0)
        val safeCompleted = completedCount.coerceIn(0, safeTotal)
        val contentText = if (safeTotal > 0) {
            "Processed $safeCompleted of $safeTotal garments"
        } else {
            "Preparing wardrobe batch import..."
        }
        return if (Build.VERSION.SDK_INT >= 36) {
            Api36ProgressNotificationHelper.build(
                context = applicationContext,
                channelId = NOTIFICATION_CHANNEL_ID,
                title = "Importing Wardrobe Photos",
                contentText = contentText,
                completedCount = safeCompleted,
                totalCount = safeTotal,
                smallIconRes = CoreUiR.drawable.ic_fitfolio_garment,
            )
        } else {
            NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(CoreUiR.drawable.ic_fitfolio_garment)
                .setContentTitle("Importing Wardrobe Photos")
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(safeTotal, safeCompleted, safeTotal <= 0)
                .build()
        }
    }

    @RequiresApi(36)
    private object Api36ProgressNotificationHelper {
        fun build(
            context: Context,
            channelId: String,
            title: String,
            contentText: String,
            completedCount: Int,
            totalCount: Int,
            smallIconRes: Int,
        ): Notification {
            val style = Notification.ProgressStyle().apply {
                setStyledByProgress(true)
                if (totalCount > 0) {
                    val percent = ((completedCount.toFloat() / totalCount.toFloat()) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                    setProgressSegments(listOf(Notification.ProgressStyle.Segment(100)))
                    setProgress(percent)
                } else {
                    setProgressIndeterminate(true)
                }
            }
            val builder = Notification.Builder(context, channelId)
                .setSmallIcon(smallIconRes)
                .setContentTitle(title)
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setStyle(style)
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                Api361PromotedOngoingHelper.apply(builder)
            } else {
                builder.addExtras(
                    Bundle().apply {
                        putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                    },
                )
            }
            return builder.build()
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private object Api361PromotedOngoingHelper {
        fun apply(builder: Notification.Builder) {
            builder.setRequestPromotedOngoing(true)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Wardrobe Batch Import",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress while importing photos into FitFolio drafts."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun cleanupRemainingStagedUris(remaining: List<Uri>) {
        if (remaining.isEmpty()) return
        val helper = CameraTempFileHelper(StoragePaths.fromContext(applicationContext))
        for (uri in remaining) {
            runCatching { helper.deleteIfOwnedTempUri(applicationContext, uri) }
        }
    }

    private fun buildProgressData(
        completedCount: Int,
        totalCount: Int,
        failedCount: Int,
        succeededCount: Int,
        errorMessage: String? = null,
    ): Data = Data.Builder()
        .putInt(KEY_COMPLETED_COUNT, completedCount)
        .putInt(KEY_TOTAL_COUNT, totalCount)
        .putInt(KEY_FAILED_COUNT, failedCount)
        .putInt(KEY_SUCCEEDED_COUNT, succeededCount)
        .apply {
            if (!errorMessage.isNullOrBlank()) {
                putString(KEY_ERROR_MESSAGE, errorMessage)
            }
        }
        .build()

    private fun errorData(message: String): Data =
        Data.Builder().putString(KEY_ERROR_MESSAGE, message).build()

    companion object {
        const val MAX_BATCH_SIZE = 30
        const val KEY_SOURCE_URIS = "source_uris"
        const val KEY_COMPLETED_COUNT = "completed_count"
        const val KEY_TOTAL_COUNT = "total_count"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_SUCCEEDED_COUNT = "succeeded_count"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val UNIQUE_WORK_NAME = "fitfolio_batch_garment_ingestion"
        const val WORK_TAG = "fitfolio_batch_ingestion"
        const val NOTIFICATION_CHANNEL_ID = "fitfolio_batch_ingestion"
        const val NOTIFICATION_ID = 4102
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

        fun buildInputData(uris: List<Uri>): Data = Data.Builder()
            .putStringArray(
                KEY_SOURCE_URIS,
                uris.take(MAX_BATCH_SIZE).map { it.toString() }.toTypedArray(),
            )
            .build()
    }
}
