package com.fitfolio.feature.wardrobe.batch

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class BatchIngestionStatus {
    IDLE,
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

data class BatchIngestionProgress(
    val status: BatchIngestionStatus = BatchIngestionStatus.IDLE,
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val failedCount: Int = 0,
    val succeededCount: Int = 0,
    val errorMessage: String? = null,
    val workId: UUID? = null,
) {
    val isActive: Boolean
        get() = status == BatchIngestionStatus.QUEUED || status == BatchIngestionStatus.RUNNING

    val progressFraction: Float
        get() = if (totalCount > 0) {
            (completedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Abstraction over WorkManager batch enqueueing and observation so ViewModels stay
 * cleanly unit-testable on the JVM without requiring an initialized WorkManager database.
 */
interface BatchIngestionGateway {
    fun observeBatchProgress(): Flow<BatchIngestionProgress>
    suspend fun enqueueBatch(sourceUris: List<Uri>): UUID
    fun cancelBatch()
}

class HiltBatchIngestionGateway(
    private val context: Context,
    private val cameraTempFileHelper: CameraTempFileHelper,
) : BatchIngestionGateway {

    override fun observeBatchProgress(): Flow<BatchIngestionProgress> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(BatchIngestionWorker.UNIQUE_WORK_NAME)
            .map { infos ->
                val info = infos.firstOrNull() ?: return@map BatchIngestionProgress()
                mapWorkInfo(info)
            }
            .catch {
                emit(BatchIngestionProgress())
            }

    override suspend fun enqueueBatch(sourceUris: List<Uri>): UUID {
        val bounded = sourceUris.take(BatchIngestionWorker.MAX_BATCH_SIZE)
        require(bounded.isNotEmpty()) { "At least one URI is required for batch ingestion" }

        val stagedFiles = mutableListOf<File>()
        val stagedUris = try {
            withContext(Dispatchers.IO) {
                bounded.map { uri ->
                    coroutineContext.ensureActive()
                    try {
                        val staged = cameraTempFileHelper.stageUriToTempFile(context.applicationContext, uri)
                        stagedFiles.add(staged)
                        Uri.fromFile(staged)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        uri
                    }
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                stagedFiles.forEach { runCatching { cameraTempFileHelper.deleteTempFile(it) } }
            }
            throw ce
        }

        val request = OneTimeWorkRequestBuilder<BatchIngestionWorker>()
            .setInputData(BatchIngestionWorker.buildInputData(stagedUris))
            .addTag(BatchIngestionWorker.WORK_TAG)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                BatchIngestionWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )

        return request.id
    }

    override fun cancelBatch() {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(BatchIngestionWorker.UNIQUE_WORK_NAME)
        }
    }

    internal companion object {
        fun mapWorkInfo(info: WorkInfo): BatchIngestionProgress {
            val status = when (info.state) {
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.BLOCKED -> BatchIngestionStatus.QUEUED
                WorkInfo.State.RUNNING -> BatchIngestionStatus.RUNNING
                WorkInfo.State.SUCCEEDED -> BatchIngestionStatus.SUCCEEDED
                WorkInfo.State.FAILED -> BatchIngestionStatus.FAILED
                WorkInfo.State.CANCELLED -> BatchIngestionStatus.CANCELLED
            }
            val data = if (info.state.isFinished && info.outputData.keyValueMap.isNotEmpty()) {
                info.outputData
            } else {
                info.progress
            }
            val total = data.getInt(BatchIngestionWorker.KEY_TOTAL_COUNT, 0)
            val completed = data.getInt(BatchIngestionWorker.KEY_COMPLETED_COUNT, 0)
            val failed = data.getInt(BatchIngestionWorker.KEY_FAILED_COUNT, 0)
            val succeeded = data.getInt(
                BatchIngestionWorker.KEY_SUCCEEDED_COUNT,
                (completed - failed).coerceAtLeast(0),
            )
            val error = data.getString(BatchIngestionWorker.KEY_ERROR_MESSAGE)
            return BatchIngestionProgress(
                status = status,
                completedCount = completed,
                totalCount = total,
                failedCount = failed,
                succeededCount = succeeded,
                errorMessage = error,
                workId = info.id,
            )
        }
    }
}
