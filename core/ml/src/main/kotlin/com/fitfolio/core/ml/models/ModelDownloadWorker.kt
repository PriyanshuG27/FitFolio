package com.fitfolio.core.ml.models

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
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

        val resolver = specResolverForTest ?: ModelCatalog::specFor
        for ((index, kind) in requestedKinds.withIndex()) {
            val spec = resolver(kind)
            if (downloader.verifyExistingFile(spec) != null) {
                val frac = (index + 1).toFloat() / totalModels.toFloat()
                defaultManager?.onWorkerProgress(ModelDownloadState.DOWNLOADING, frac, "${spec.displayName} verified")
                continue
            }

            defaultManager?.onWorkerProgress(
                ModelDownloadState.DOWNLOADING,
                index.toFloat() / totalModels.toFloat(),
                "Downloading ${spec.displayName}...",
            )

            try {
                downloader.downloadAndVerify(spec) { bytesRead, totalBytes ->
                    val perFile = if (totalBytes > 0L) bytesRead.toFloat() / totalBytes.toFloat() else 0f
                    val overall = (index.toFloat() + perFile) / totalModels.toFloat()
                    defaultManager?.onWorkerProgress(
                        ModelDownloadState.DOWNLOADING,
                        overall,
                        "Downloading ${spec.displayName}...",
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
        return Result.success()
    }

    private fun errorData(message: String): Data =
        Data.Builder().putString(KEY_ERROR_MESSAGE, message).build()

    companion object {
        const val KEY_MODEL_KINDS = "model_kinds"
        const val KEY_CURRENT_MODEL = "current_model"
        const val KEY_COMPLETED_COUNT = "completed_count"
        const val KEY_TOTAL_COUNT = "total_count"
        const val KEY_ERROR_MESSAGE = "error_message"
        private const val MAX_NETWORK_RETRIES = 3
    }
}
