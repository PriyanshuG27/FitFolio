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

    fun deleteTempFile(file: File?) {
        if (file == null) return
        val tempDir = storagePaths.cameraTempDir.canonicalFile
        val canonicalFile = runCatching { file.canonicalFile }.getOrNull() ?: return
        if (canonicalFile.parentFile == tempDir && canonicalFile.isFile) {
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
                    if (segments.size == 2 && segments[0] == StoragePaths.CAMERA_TEMP_DIR_NAME) {
                        val name = segments[1]
                        if (SAFE_TEMP_NAME_REGEX.matches(name)) {
                            File(tempDir, name)
                        } else {
                            null
                        }
                    } else {
                        null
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
        for (file in tempDir.listFiles().orEmpty()) {
            if (file.isFile && file.lastModified() <= cutoff) {
                file.delete()
            }
        }
    }

    companion object {
        const val FILE_PROVIDER_SUFFIX = ".fileprovider"
        const val DEFAULT_STALE_AGE_MS = 60L * 60L * 1000L
        private val SAFE_TEMP_NAME_REGEX = Regex("^[A-Za-z0-9_.-]{1,128}$")
    }
}
