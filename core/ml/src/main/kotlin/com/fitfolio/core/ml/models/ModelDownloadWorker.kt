package com.fitfolio.core.ml.models

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * WorkManager worker downloading pinned Hugging Face ML models over Wi-Fi or mobile data into
 * `noBackupFilesDir/models/<name>.part` and verifying exact size + SHA-256 before atomic promotion.
 */
@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val downloader: ModelFileDownloader,
    private val modelManager: ModelManager,
) : CoroutineWorker(appContext, workerParams) {

    @VisibleForTesting
    internal var specResolverForTest: ((ModelKind) -> ModelSpec)? = null

    @VisibleForTesting
    internal var clockMs: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    internal var forceForegroundErrorForTest: Throwable? = null

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo(
            title = DEFAULT_NOTIFICATION_TITLE,
            text = "Preparing AI model downloads...",
            percent = 0,
            indeterminate = true,
        )

    override suspend fun doWork(): Result {
        val rawKinds = inputData.getStringArray(KEY_MODEL_KINDS)
        val requestedKinds: List<ModelKind> = if (rawKinds.isNullOrEmpty()) {
            buildList {
                add(modelManager.getActiveVisionModelKind())
                add(ModelKind.SEGFORMER_B0_CLOTHES)
                if (modelManager.isLumenCutoutEnabled()) {
                    add(ModelKind.LUMEN_CUTOUT)
                }
            }
        } else {
            rawKinds.mapNotNull { name -> runCatching { ModelKind.valueOf(name) }.getOrNull() }
                .distinct()
        }
        if (requestedKinds.isEmpty()) {
            return Result.failure(errorData("No valid ML models requested"))
        }

        val defaultManager = modelManager as? DefaultModelManager
        val totalModels = requestedKinds.size
        val throttler = ProgressNotificationThrottler(clockMs = clockMs)
        val foregroundPromoted = tryPromoteToForeground(
            createForegroundInfo(
                title = DEFAULT_NOTIFICATION_TITLE,
                text = "Preparing AI model downloads...",
                percent = 0,
                indeterminate = true,
            ),
        )

        val resolver = specResolverForTest ?: ModelCatalog::specFor
        for ((index, kind) in requestedKinds.withIndex()) {
            val spec = resolver(kind)
            if (downloader.verifyExistingFile(spec) != null) {
                val frac = (index + 1).toFloat() / totalModels.toFloat()
                defaultManager?.onWorkerProgress(ModelDownloadState.DOWNLOADING, frac, "${spec.displayName} verified")
                if (foregroundPromoted) {
                    maybeNotifyProgress(
                        throttler = throttler,
                        modelIndex = index,
                        text = "${spec.displayName} verified (${index + 1}/$totalModels)",
                        percent = (frac * 100f).toInt().coerceIn(0, 100),
                        indeterminate = false,
                        force = true,
                    )
                }
                continue
            }

            val startFrac = index.toFloat() / totalModels.toFloat()
            val startPercent = (startFrac * 100f).toInt().coerceIn(0, 100)
            defaultManager?.onWorkerProgress(
                ModelDownloadState.DOWNLOADING,
                startFrac,
                "Downloading ${spec.displayName}...",
            )
            if (foregroundPromoted) {
                maybeNotifyProgress(
                    throttler = throttler,
                    modelIndex = index,
                    text = "Downloading ${spec.displayName} (${index + 1}/$totalModels)...",
                    percent = startPercent,
                    indeterminate = index == 0,
                    force = true,
                )
            }

            try {
                downloader.downloadAndVerify(spec) { bytesRead, totalBytes ->
                    val indeterminate = totalBytes <= 0L
                    val perFile = if (!indeterminate) {
                        (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val overall = ((index.toFloat() + perFile) / totalModels.toFloat()).coerceIn(0f, 1f)
                    defaultManager?.onWorkerProgress(
                        ModelDownloadState.DOWNLOADING,
                        overall,
                        "Downloading ${spec.displayName}...",
                    )
                    if (foregroundPromoted) {
                        val percent = (overall * 100f).toInt().coerceIn(0, 100)
                        val text = if (indeterminate) {
                            "Downloading ${spec.displayName} (${index + 1}/$totalModels)..."
                        } else {
                            "Downloading ${spec.displayName} (${index + 1}/$totalModels) • $percent%"
                        }
                        maybeNotifyProgress(
                            throttler = throttler,
                            modelIndex = index,
                            text = text,
                            percent = percent,
                            indeterminate = indeterminate,
                            force = false,
                        )
                    }
                }
                val completedFrac = ((index + 1).toFloat() / totalModels.toFloat()).coerceIn(0f, 1f)
                if (foregroundPromoted) {
                    maybeNotifyProgress(
                        throttler = throttler,
                        modelIndex = index,
                        text = "Downloaded ${spec.displayName} (${index + 1}/$totalModels)",
                        percent = (completedFrac * 100f).toInt().coerceIn(0, 100),
                        indeterminate = false,
                        force = true,
                    )
                }
                setProgress(
                    Data.Builder()
                        .putString(KEY_CURRENT_MODEL, kind.name)
                        .putInt(KEY_COMPLETED_COUNT, index + 1)
                        .putInt(KEY_TOTAL_COUNT, totalModels)
                        .build(),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (sec: ModelDownloadSecurityException) {
                defaultManager?.onWorkerProgress(ModelDownloadState.FAILED, 0f, "Blocked unsafe model URL.")
                return Result.failure(errorData("Blocked unsafe model download"))
            } catch (ver: ModelVerificationException) {
                defaultManager?.onWorkerProgress(ModelDownloadState.FAILED, 0f, "Model SHA-256 check failed.")
                return Result.failure(errorData("Model checksum verification failed"))
            } catch (net: ModelNetworkException) {
                return if (runAttemptCount < MAX_NETWORK_RETRIES) {
                    Result.retry()
                } else {
                    defaultManager?.onWorkerProgress(
                        ModelDownloadState.FAILED,
                        0f,
                        "Download failed after retries. Check your connection and try again.",
                    )
                    Result.failure(errorData("Network error during model download"))
                }
            } catch (_: Throwable) {
                defaultManager?.onWorkerProgress(ModelDownloadState.FAILED, 0f, "Model download failed.")
                return Result.failure(errorData("Unexpected model download failure"))
            }
        }

        modelManager.refreshStatus()
        defaultManager?.onWorkerProgress(ModelDownloadState.READY, 1f, "On-device ML models ready")
        if (foregroundPromoted) {
            maybeNotifyProgress(
                throttler = throttler,
                modelIndex = totalModels,
                text = "On-device ML models ready",
                percent = 100,
                indeterminate = false,
                force = true,
            )
        }
        return Result.success()
    }

    private suspend fun tryPromoteToForeground(foregroundInfo: ForegroundInfo): Boolean {
        return try {
            forceForegroundErrorForTest?.let { throw it }
            setForeground(foregroundInfo)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Safe when ForegroundUpdater is absent in tests or Android 14+ restricts FGS start.
            false
        }
    }

    private fun createForegroundInfo(
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean,
    ): ForegroundInfo {
        val notification = ModelDownloadNotifications.buildProgressNotification(
            context = applicationContext,
            title = title,
            text = text,
            percent = percent,
            indeterminate = indeterminate,
        )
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

    private fun maybeNotifyProgress(
        throttler: ProgressNotificationThrottler,
        modelIndex: Int,
        text: String,
        percent: Int,
        indeterminate: Boolean,
        force: Boolean,
    ) {
        if (!throttler.shouldNotify(modelIndex = modelIndex, percent = percent, indeterminate = indeterminate, force = force)) {
            return
        }
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val notification = ModelDownloadNotifications.buildProgressNotification(
                context = applicationContext,
                title = DEFAULT_NOTIFICATION_TITLE,
                text = text,
                percent = percent,
                indeterminate = indeterminate,
            )
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun errorData(message: String): Data =
        Data.Builder().putString(KEY_ERROR_MESSAGE, message).build()

    companion object {
        const val KEY_MODEL_KINDS = "model_kinds"
        const val KEY_CURRENT_MODEL = "current_model"
        const val KEY_COMPLETED_COUNT = "completed_count"
        const val KEY_TOTAL_COUNT = "total_count"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val NOTIFICATION_CHANNEL_ID = "fitfolio_model_downloads"
        const val NOTIFICATION_CHANNEL_NAME = "AI Model Downloads"
        const val NOTIFICATION_ID = 4103
        private const val DEFAULT_NOTIFICATION_TITLE = "Downloading AI Models"
        private const val MAX_NETWORK_RETRIES = 3
    }
}
