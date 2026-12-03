package com.fitfolio.core.ml.capture

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.fitfolio.core.database.storage.StoragePaths
import java.io.File
import java.util.UUID

/**
 * Manages temporary CameraX capture files strictly inside private `cacheDir/camera_temp/`
 * shared exclusively through scoped `FileProvider` URIs (`${applicationId}.fileprovider`).
 */
class CameraTempFileHelper(
    private val storagePaths: StoragePaths,
) {
    data class CameraCaptureTarget(
        val file: File,
        val contentUri: Uri,
    )

    fun createCaptureTarget(context: Context): CameraCaptureTarget {
        val tempDir = storagePaths.cameraTempDir.apply { mkdirs() }.canonicalFile
        val filename = "capture_${UUID.randomUUID()}.jpg"
        val targetFile = File(tempDir, filename).canonicalFile
        val expectedPrefix = tempDir.path + File.separator
        if (!targetFile.path.startsWith(expectedPrefix) || targetFile.parentFile != tempDir) {
            throw SecurityException("Camera temp file escapes private camera_temp directory")
        }
        val authority = "${context.packageName}$FILE_PROVIDER_SUFFIX"
        val uri = FileProvider.getUriForFile(context, authority, targetFile)
        return CameraCaptureTarget(file = targetFile, contentUri = uri)
    }

    fun stageUriToTempFile(context: Context, sourceUri: Uri): File {
        val tempDir = storagePaths.cameraTempDir.apply { mkdirs() }.canonicalFile
        val stagingDir = File(tempDir, BATCH_STAGING_DIR_NAME).apply { mkdirs() }.canonicalFile
        val stagingPrefix = stagingDir.path + File.separator
        if (!stagingDir.path.startsWith(tempDir.path + File.separator) || stagingDir.parentFile != tempDir) {
            throw SecurityException("Batch staging dir escapes private camera_temp directory")
        }
        val filename = "batch_${UUID.randomUUID()}.img"
        val targetFile = File(stagingDir, filename).canonicalFile
        if (!targetFile.path.startsWith(stagingPrefix) || targetFile.parentFile != stagingDir) {
            throw SecurityException("Staged batch file escapes batch_staging directory")
        }
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IllegalArgumentException("Unable to open image stream for staging")
        return try {
            input.use { src ->
                targetFile.outputStream().use { dst ->
                    val buffer = ByteArray(16 * 1024)
                    var totalBytes = 0L
                    while (true) {
                        val read = src.read(buffer)
                        if (read < 0) break
                        totalBytes += read
                        if (totalBytes > MAX_STAGED_IMAGE_BYTES) {
                            throw IllegalArgumentException("Image exceeds maximum staged size of $MAX_STAGED_IMAGE_BYTES bytes")
                        }
                        dst.write(buffer, 0, read)
                    }
                    if (totalBytes <= 0L) {
                        throw IllegalArgumentException("Staged image stream was empty")
                    }
                    dst.fd.sync()
                }
            }
            targetFile
        } catch (t: Throwable) {
            if (targetFile.exists()) {
                targetFile.delete()
            }
            throw t
        }
    }

    fun deleteTempFile(file: File?) {
        if (file == null) return
        val tempDir = storagePaths.cameraTempDir.canonicalFile
        val canonicalFile = runCatching { file.canonicalFile }.getOrNull() ?: return
        val expectedPrefix = tempDir.path + File.separator
        if (canonicalFile.path.startsWith(expectedPrefix) && canonicalFile.isFile) {
            canonicalFile.delete()
        }
    }

    fun deleteIfOwnedTempUri(context: Context, uri: Uri) {
        val tempDir = storagePaths.cameraTempDir.canonicalFile
        val candidate: File? = when (uri.scheme?.lowercase()) {
            "file" -> uri.path?.let { File(it) }
            "content" -> {
                val expectedAuthority = "${context.packageName}$FILE_PROVIDER_SUFFIX"
                if (uri.authority == expectedAuthority) {
                    val segments = uri.pathSegments
                    when {
                        segments.size == 2 &&
                            segments[0] == StoragePaths.CAMERA_TEMP_DIR_NAME &&
                            SAFE_TEMP_NAME_REGEX.matches(segments[1]) ->
                            File(tempDir, segments[1])
                        segments.size == 3 &&
                            segments[0] == StoragePaths.CAMERA_TEMP_DIR_NAME &&
                            segments[1] == BATCH_STAGING_DIR_NAME &&
                            SAFE_TEMP_NAME_REGEX.matches(segments[2]) ->
                            File(File(tempDir, BATCH_STAGING_DIR_NAME), segments[2])
                        else -> null
                    }
                } else {
                    null
                }
            }
            else -> null
        }
        deleteTempFile(candidate)
    }

    fun cleanupStaleTempFiles(
        maxAgeMs: Long = DEFAULT_STALE_AGE_MS,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val tempDir = storagePaths.cameraTempDir
        if (!tempDir.exists() || !tempDir.isDirectory) return
        val cutoff = nowEpochMs - maxAgeMs
        val batchCutoff = nowEpochMs - maxOf(maxAgeMs, BATCH_STAGING_STALE_AGE_MS)
        for (entry in tempDir.listFiles().orEmpty()) {
            if (entry.isFile && entry.lastModified() <= cutoff) {
                entry.delete()
            } else if (entry.isDirectory && entry.name == BATCH_STAGING_DIR_NAME) {
                for (staged in entry.listFiles().orEmpty()) {
                    if (staged.isFile && staged.lastModified() <= batchCutoff) {
                        staged.delete()
                    }
                }
            }
        }
    }

    companion object {
        const val FILE_PROVIDER_SUFFIX = ".fileprovider"
        const val BATCH_STAGING_DIR_NAME = "batch_staging"
        const val DEFAULT_STALE_AGE_MS = 60L * 60L * 1000L
        const val BATCH_STAGING_STALE_AGE_MS = 24L * 60L * 60L * 1000L
        const val MAX_STAGED_IMAGE_BYTES = 50L * 1024L * 1024L
        private val SAFE_TEMP_NAME_REGEX = Regex("^[A-Za-z0-9_.-]{1,128}$")
    }
}
