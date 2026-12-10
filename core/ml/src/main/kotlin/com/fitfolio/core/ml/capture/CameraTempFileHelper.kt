package com.fitfolio.core.ml.capture

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.fitfolio.core.database.storage.StoragePaths
import java.io.File
import java.util.Locale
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
        val targetFile = createBatchStagingFile(prefix = "batch")
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IllegalArgumentException("Unable to open image stream for staging")
        return try {
            input.use { src ->
                targetFile.outputStream().use { dst ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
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

    /**
     * Hardened Share-Sheet URI validation and bounded staging into private `camera_temp/batch_staging/`.
     *
     * Enforces:
     * 1. Strict `content://` scheme with non-blank authority and zero traversal segments (rejects `file://`).
     * 2. Raster image MIME verification via [ContentResolver.getType] (rejects non-images and `image/svg+xml`).
     * 3. Image magic header verification (JPEG, PNG, WebP, GIF, BMP, HEIC/HEIF/AVIF) before persisting.
     * 4. `<= 25 MiB` bounded streaming and canonical containment inside `camera_temp/batch_staging/`.
     */
    fun validateAndStageSharedImageUri(context: Context, sourceUri: Uri): File {
        val scheme = sourceUri.scheme?.lowercase(Locale.ROOT)
        if (scheme != ContentResolver.SCHEME_CONTENT) {
            throw SecurityException("Shared URI must use content:// scheme, got '${sourceUri.scheme}'")
        }
        if (sourceUri.authority.isNullOrBlank()) {
            throw SecurityException("Shared content:// URI must declare an authority")
        }
        if (sourceUri.pathSegments.any { it == ".." || it == "." }) {
            throw SecurityException("Shared URI contains disallowed path traversal segment")
        }

        val resolver = context.contentResolver
        val declaredMime = resolver.getType(sourceUri)
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
        if (declaredMime.isNullOrBlank() || !declaredMime.startsWith("image/") || declaredMime == SVG_MIME_TYPE) {
            throw SecurityException("Shared URI must declare a raster image MIME type, got '$declaredMime'")
        }

        checkReportedSizeWithinLimit(resolver, sourceUri, MAX_SHARED_IMAGE_BYTES)

        val targetFile = createBatchStagingFile(
            prefix = "shared",
            extension = safeExtensionForMime(declaredMime),
        )
        val input = resolver.openInputStream(sourceUri)
            ?: throw IllegalArgumentException("Unable to open shared image stream")
        return try {
            input.use { src ->
                val headerProbe = ByteArray(MAGIC_PROBE_BYTES)
                var headerBytesRead = 0
                while (headerBytesRead < MAGIC_PROBE_BYTES) {
                    val n = src.read(headerProbe, headerBytesRead, MAGIC_PROBE_BYTES - headerBytesRead)
                    if (n < 0) break
                    headerBytesRead += n
                }
                if (headerBytesRead <= 0) {
                    throw IllegalArgumentException("Shared image stream was empty")
                }
                if (!hasValidImageMagicHeader(headerProbe, headerBytesRead)) {
                    throw SecurityException("Shared payload failed image magic header verification")
                }

                targetFile.outputStream().use { dst ->
                    dst.write(headerProbe, 0, headerBytesRead)
                    var totalBytes = headerBytesRead.toLong()
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = src.read(buffer)
                        if (read < 0) break
                        totalBytes += read
                        if (totalBytes > MAX_SHARED_IMAGE_BYTES) {
                            throw IllegalArgumentException(
                                "Shared image exceeds maximum allowed size of $MAX_SHARED_IMAGE_BYTES bytes",
                            )
                        }
                        dst.write(buffer, 0, read)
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

    private fun createBatchStagingFile(
        prefix: String,
        extension: String = "img",
    ): File {
        val tempDir = storagePaths.cameraTempDir.apply { mkdirs() }.canonicalFile
        val stagingDir = File(tempDir, BATCH_STAGING_DIR_NAME).apply { mkdirs() }.canonicalFile
        val stagingPrefix = stagingDir.path + File.separator
        if (!stagingDir.path.startsWith(tempDir.path + File.separator) || stagingDir.parentFile != tempDir) {
            throw SecurityException("Batch staging dir escapes private camera_temp directory")
        }
        val safeExt = extension.trim().trimStart('.').ifBlank { "img" }
        val filename = "${prefix}_${UUID.randomUUID()}.$safeExt"
        val targetFile = File(stagingDir, filename).canonicalFile
        if (!targetFile.path.startsWith(stagingPrefix) || targetFile.parentFile != stagingDir) {
            throw SecurityException("Staged batch file escapes batch_staging directory")
        }
        return targetFile
    }

    private fun checkReportedSizeWithinLimit(
        resolver: ContentResolver,
        sourceUri: Uri,
        maxBytes: Long,
    ) {
        val reportedSize = runCatching {
            resolver.query(sourceUri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: return
        if (reportedSize > maxBytes) {
            throw IllegalArgumentException("Shared image exceeds maximum allowed size of $maxBytes bytes")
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
        const val MAX_SHARED_IMAGE_BYTES = 25L * 1024L * 1024L
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val MAGIC_PROBE_BYTES = 32
        private const val SVG_MIME_TYPE = "image/svg+xml"
        private val SAFE_TEMP_NAME_REGEX = Regex("^[A-Za-z0-9_.-]{1,128}$")
        private val ISOBMFF_IMAGE_BRANDS = setOf(
            "heic",
            "heix",
            "hevc",
            "hevx",
            "mif1",
            "msf1",
            "avif",
            "avis",
        )

        internal fun safeExtensionForMime(mime: String): String = when (mime.substringBefore(';').trim().lowercase(Locale.ROOT)) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "image/avif" -> "avif"
            "image/gif" -> "gif"
            "image/bmp", "image/x-ms-bmp" -> "bmp"
            else -> "img"
        }

        fun validateAndStageSharedImageUri(context: Context, sourceUri: Uri): File =
            CameraTempFileHelper(StoragePaths.fromContext(context))
                .validateAndStageSharedImageUri(context, sourceUri)

        internal fun hasValidImageMagicHeader(header: ByteArray, length: Int = header.size): Boolean {
            if (length < 3 || header.size < length) return false
            fun u(idx: Int): Int = header[idx].toInt() and 0xFF

            // JPEG: FF D8 FF
            if (u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF) return true

            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (length >= 8 &&
                u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4E && u(3) == 0x47 &&
                u(4) == 0x0D && u(5) == 0x0A && u(6) == 0x1A && u(7) == 0x0A
            ) {
                return true
            }

            // WebP: RIFF....WEBP
            if (length >= 12 &&
                u(0) == 0x52 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x46 &&
                u(8) == 0x57 && u(9) == 0x45 && u(10) == 0x42 && u(11) == 0x50
            ) {
                return true
            }

            // GIF87a / GIF89a
            if (length >= 6 &&
                u(0) == 0x47 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x38 &&
                (u(4) == 0x37 || u(4) == 0x39) && u(5) == 0x61
            ) {
                return true
            }

            // BMP: BM + >=14 bytes header
            if (length >= 14 && u(0) == 0x42 && u(1) == 0x4D) {
                return true
            }

            // HEIC / HEIF / AVIF: ....ftyp<brand>
            if (length >= 12 &&
                u(4) == 0x66 && u(5) == 0x74 && u(6) == 0x79 && u(7) == 0x70
            ) {
                val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase(Locale.ROOT)
                if (brand in ISOBMFF_IMAGE_BRANDS) return true
            }

            return false
        }
    }
}
