package com.fitfolio.feature.wardrobe.batch

import android.content.ContentResolver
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
import java.io.FileOutputStream
import java.util.Locale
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
    val clusterCount: Int = 0,
    val deduplicatedCount: Int = 0,
    val splitPhotoCount: Int = 0,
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

data class SharedBatchEnqueueResult(
    val workId: UUID?,
    val acceptedCount: Int,
    val rejectedCount: Int,
    val rejectionReason: String? = null,
)

/**
 * Abstraction over WorkManager batch enqueueing and observation so ViewModels stay
 * cleanly unit-testable on the JVM without requiring an initialized WorkManager database.
 */
interface BatchIngestionGateway {
    fun observeBatchProgress(): Flow<BatchIngestionProgress>
    suspend fun enqueueBatch(sourceUris: List<Uri>): UUID
    suspend fun enqueueSharedBatch(sourceUris: List<Uri>): SharedBatchEnqueueResult {
        val capped = sourceUris.take(BatchIngestionWorker.MAX_BATCH_SIZE)
        val accepted = capped.filter { it.scheme.equals("content", ignoreCase = true) }
        val rejected = (capped.size - accepted.size).coerceAtLeast(0)
        if (accepted.isEmpty()) {
            return SharedBatchEnqueueResult(
                workId = null,
                acceptedCount = 0,
                rejectedCount = capped.size,
                rejectionReason = "Only content:// image URIs up to 25 MiB can be imported.",
            )
        }
        val id = enqueueBatch(accepted)
        return SharedBatchEnqueueResult(
            workId = id,
            acceptedCount = accepted.size,
            rejectedCount = rejected,
            rejectionReason = if (rejected > 0) {
                "Skipped $rejected unsupported or oversized item${if (rejected == 1) "" else "s"}."
            } else {
                null
            },
        )
    }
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

        val appContext = context.applicationContext
        val stagedFiles = mutableListOf<File>()
        val stagedUris = try {
            withContext(Dispatchers.IO) {
                bounded.mapNotNull { uri ->
                    coroutineContext.ensureActive()
                    try {
                        when {
                            uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) -> {
                                val staged = stageValidatedContentUri(appContext, uri) ?: return@mapNotNull null
                                stagedFiles.add(staged)
                                Uri.fromFile(staged)
                            }
                            isOwnedInternalTempFileUri(appContext, uri) -> {
                                val staged = cameraTempFileHelper.stageUriToTempFile(appContext, uri)
                                stagedFiles.add(staged)
                                Uri.fromFile(staged)
                            }
                            else -> null
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                stagedFiles.forEach { runCatching { cameraTempFileHelper.deleteTempFile(it) } }
            }
            throw ce
        }

        if (stagedUris.isEmpty()) {
            throw IllegalArgumentException("No valid image URIs up to 25 MiB were staged for batch ingestion")
        }

        val request = OneTimeWorkRequestBuilder<BatchIngestionWorker>()
            .setInputData(BatchIngestionWorker.buildInputData(stagedUris, deduplicate = true))
            .addTag(BatchIngestionWorker.WORK_TAG)
            .build()

        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(
                BatchIngestionWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )

        return request.id
    }

    override suspend fun enqueueSharedBatch(sourceUris: List<Uri>): SharedBatchEnqueueResult {
        val bounded = sourceUris.take(BatchIngestionWorker.MAX_BATCH_SIZE)
        if (bounded.isEmpty()) {
            return SharedBatchEnqueueResult(
                workId = null,
                acceptedCount = 0,
                rejectedCount = 0,
                rejectionReason = "No shared photos received.",
            )
        }

        val appContext = context.applicationContext
        val stagedFiles = mutableListOf<File>()
        val stagedUris = ArrayList<Uri>(bounded.size)
        var rejectedCount = 0

        try {
            withContext(Dispatchers.IO) {
                for (uri in bounded) {
                    coroutineContext.ensureActive()
                    if (!uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
                        rejectedCount++
                        continue
                    }
                    val staged = runCatching { stageValidatedContentUri(appContext, uri) }.getOrNull()
                    if (staged != null) {
                        stagedFiles.add(staged)
                        stagedUris.add(Uri.fromFile(staged))
                    } else {
                        rejectedCount++
                    }
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                stagedFiles.forEach { runCatching { cameraTempFileHelper.deleteTempFile(it) } }
            }
            throw ce
        }

        if (stagedUris.isEmpty()) {
            return SharedBatchEnqueueResult(
                workId = null,
                acceptedCount = 0,
                rejectedCount = rejectedCount,
                rejectionReason = "Shared files must be content:// images (image/*) up to 25 MiB.",
            )
        }

        val request = OneTimeWorkRequestBuilder<BatchIngestionWorker>()
            .setInputData(BatchIngestionWorker.buildInputData(stagedUris, deduplicate = true))
            .addTag(BatchIngestionWorker.WORK_TAG)
            .build()

        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(
                BatchIngestionWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )

        val notice = if (rejectedCount > 0) {
            "Skipped $rejectedCount unsupported or >25 MiB shared item${if (rejectedCount == 1) "" else "s"}."
        } else {
            null
        }
        return SharedBatchEnqueueResult(
            workId = request.id,
            acceptedCount = stagedUris.size,
            rejectedCount = rejectedCount,
            rejectionReason = notice,
        )
    }

    private fun stageValidatedContentUri(appContext: Context, uri: Uri): File? {
        if (!uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) return null
        val resolver = appContext.contentResolver
        val mime = resolver.getType(uri)?.lowercase(Locale.US)?.trim()
        if (mime == null || !mime.startsWith("image/")) {
            return null
        }

        val suffix = when {
            mime.contains("png") -> ".png"
            mime.contains("webp") -> ".webp"
            mime.contains("gif") -> ".gif"
            else -> ".jpg"
        }
        val scratchDir = File(appContext.cacheDir, "shared_import_staging").apply { mkdirs() }
        val boundedScratch = File(scratchDir, "share_${UUID.randomUUID()}$suffix")
        try {
            val copiedBytes = resolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(16)
                val firstRead = readUpTo(input, header)
                if (firstRead < 4 || !hasValidImageMagicHeader(header, firstRead)) {
                    return null
                }
                var total = firstRead.toLong()
                if (total > MAX_SHARED_IMAGE_BYTES) return null
                FileOutputStream(boundedScratch).use { output ->
                    output.write(header, 0, firstRead)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_SHARED_IMAGE_BYTES) {
                            return null
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
                total
            } ?: return null

            if (copiedBytes <= 0L || copiedBytes > MAX_SHARED_IMAGE_BYTES) return null
            return cameraTempFileHelper.stageUriToTempFile(appContext, Uri.fromFile(boundedScratch))
        } finally {
            runCatching { boundedScratch.delete() }
        }
    }

    private fun isOwnedInternalTempFileUri(appContext: Context, uri: Uri): Boolean {
        if (!uri.scheme.equals(ContentResolver.SCHEME_FILE, ignoreCase = true)) return false
        val path = uri.path ?: return false
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        if (!target.exists() || !target.isFile || target.length() > MAX_SHARED_IMAGE_BYTES) return false
        val allowedRoots = listOfNotNull(
            runCatching { appContext.cacheDir.canonicalFile }.getOrNull(),
            runCatching { appContext.filesDir.canonicalFile }.getOrNull(),
        )
        return allowedRoots.any { root ->
            val rootPath = root.path.trimEnd(File.separatorChar) + File.separatorChar
            target.path == root.path || target.path.startsWith(rootPath)
        }
    }

    private fun readUpTo(input: java.io.InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read <= 0) break
            offset += read
        }
        return offset
    }

    private fun hasValidImageMagicHeader(header: ByteArray, length: Int): Boolean {
        if (length >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return true // JPEG
        }
        if (length >= 4 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte()
        ) {
            return true // PNG
        }
        if (length >= 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte()
        ) {
            return true // GIF
        }
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return true // WEBP
        }
        if (length >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            return true // HEIC / AVIF
        }
        if (length >= 2 &&
            header[0] == 'B'.code.toByte() &&
            header[1] == 'M'.code.toByte()
        ) {
            return true // BMP
        }
        return false
    }

    override fun cancelBatch() {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(BatchIngestionWorker.UNIQUE_WORK_NAME)
        }
    }

    internal companion object {
        const val MAX_SHARED_IMAGE_BYTES = 25L * 1024L * 1024L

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
            val clusterCount = data.getInt(BatchIngestionWorker.KEY_CLUSTER_COUNT, 0)
            val deduplicatedCount = data.getInt(BatchIngestionWorker.KEY_DEDUPLICATED_COUNT, 0)
            val splitPhotoCount = data.getInt(BatchIngestionWorker.KEY_SPLIT_PHOTO_COUNT, 0)
            val error = data.getString(BatchIngestionWorker.KEY_ERROR_MESSAGE)
            return BatchIngestionProgress(
                status = status,
                completedCount = completed,
                totalCount = total,
                failedCount = failed,
                succeededCount = succeeded,
                clusterCount = clusterCount,
                deduplicatedCount = deduplicatedCount,
                splitPhotoCount = splitPhotoCount,
                errorMessage = error,
                workId = info.id,
            )
        }
    }
}
