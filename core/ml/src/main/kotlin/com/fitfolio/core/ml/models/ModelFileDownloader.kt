package com.fitfolio.core.ml.models

import com.fitfolio.core.database.storage.StoragePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class ModelDownloadSecurityException(message: String, cause: Throwable? = null) :
    SecurityException(message, cause)

class ModelVerificationException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

class ModelNetworkException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Streams pinned ML model weights into `noBackupFilesDir/models/<name>.part`, enforces a strict
 * byte ceiling and HTTPS host allowlist (including across redirects), and performs constant-time
 * SHA-256 verification before atomically renaming to the final `.onnx` path.
 */
class ModelFileDownloader internal constructor(
    private val storagePaths: StoragePaths,
    baseClient: OkHttpClient,
    private val hostChecker: (String) -> Boolean,
    private val maxDownloadBytes: Long? = null,
) {
    @Inject
    constructor(
        storagePaths: StoragePaths,
        @com.fitfolio.core.ml.di.ModelDownloaderOkHttp okHttpClient: OkHttpClient,
    ) : this(
        storagePaths = storagePaths,
        baseClient = okHttpClient,
        hostChecker = ModelCatalog::isAllowedHuggingFaceHost,
        maxDownloadBytes = null,
    )

    private val hostGuardInterceptor = Interceptor { chain ->
        val req = chain.request()
        validateRequest(req)
        chain.proceed(req)
    }

    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .addInterceptor(hostGuardInterceptor)
        .build()

    suspend fun downloadAndVerify(
        spec: ModelSpec,
        onBytesProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        if (!spec.isChecksumVerified) {
            throw ModelVerificationException("Model ${spec.fileName} lacks a verified upstream SHA-256 checksum")
        }
        storagePaths.ensureDirectories()
        val finalFile = resolveModelFile(spec.fileName)
        val partFile = resolveModelFile("${spec.fileName}.part")

        var currentUrl = runCatching { spec.downloadUrl.toHttpUrl() }.getOrElse {
            throw ModelDownloadSecurityException("Invalid model download URL", it)
        }
        validateHttpUrl(currentUrl)

        val expectedSize = spec.primaryChecksum.expectedSizeBytes
        val effectiveMaxBytes = maxDownloadBytes ?: spec.maxDownloadBytes
        if (expectedSize > effectiveMaxBytes) {
            throw ModelDownloadSecurityException("Model spec size $expectedSize exceeds cap $effectiveMaxBytes")
        }
        val expectedDigest = spec.primaryChecksum.sha256Bytes()

        var moved = false
        var shouldDeletePartOnAbort = false
        var activeCall: okhttp3.Call? = null
        val cancellationHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                activeCall?.cancel()
            }
        }
        try {
            var resumeOffset = 0L
            if (partFile.exists()) {
                val existingLen = partFile.length()
                when {
                    existingLen == expectedSize -> {
                        val existingDigest = computeFileSha256(partFile)
                        if (existingDigest != null && MessageDigest.isEqual(existingDigest, expectedDigest)) {
                            atomicReplace(partFile, finalFile)
                            moved = true
                            onBytesProgress(expectedSize, expectedSize)
                            return@withContext finalFile
                        }
                        partFile.delete()
                    }
                    existingLen in 1L until expectedSize -> {
                        resumeOffset = existingLen
                    }
                    else -> {
                        partFile.delete()
                    }
                }
            }

            var hops = 0
            lateinit var terminalResponse: okhttp3.Response
            while (true) {
                val requestBuilder = Request.Builder().url(currentUrl).get()
                if (resumeOffset > 0L) {
                    requestBuilder.header("Range", "bytes=$resumeOffset-")
                }
                val request = requestBuilder.build()
                validateRequest(request)
                val call = client.newCall(request)
                activeCall = call
                val resp = try {
                    call.execute()
                } catch (io: IOException) {
                    throw ModelNetworkException("Failed to download ${spec.fileName}: ${io.message}", io)
                }

                if (resp.code in REDIRECT_CODES) {
                    val location = resp.header("Location")
                    resp.close()
                    if (location.isNullOrBlank()) {
                        shouldDeletePartOnAbort = true
                        throw ModelDownloadSecurityException("Redirect missing Location header for ${spec.fileName}")
                    }
                    if (++hops > MAX_REDIRECT_HOPS) {
                        shouldDeletePartOnAbort = true
                        throw ModelNetworkException("Too many redirects ($hops) downloading ${spec.fileName}")
                    }
                    val nextUrl = currentUrl.resolve(location)
                        ?: run {
                            shouldDeletePartOnAbort = true
                            throw ModelDownloadSecurityException("Invalid redirect target for ${spec.fileName}")
                        }
                    // Validate redirect target HTTPS + allowlist BEFORE creating next call/connection.
                    try {
                        validateHttpUrl(nextUrl)
                    } catch (se: ModelDownloadSecurityException) {
                        shouldDeletePartOnAbort = true
                        throw se
                    }
                    currentUrl = nextUrl
                    continue
                }
                terminalResponse = resp
                break
            }

            terminalResponse.use { resp ->
                if (!resp.isSuccessful) {
                    shouldDeletePartOnAbort = true
                    throw ModelNetworkException("Model download HTTP ${resp.code} for ${spec.fileName}")
                }
                val body = resp.body
                    ?: run {
                        shouldDeletePartOnAbort = true
                        throw ModelNetworkException("Empty response body for ${spec.fileName}")
                    }

                val isPartialResume = resumeOffset > 0L && resp.code == 206
                if (!isPartialResume) {
                    resumeOffset = 0L
                } else {
                    val contentRange = resp.header("Content-Range")
                    if (!contentRange.isNullOrBlank()) {
                        val rangeMatch = CONTENT_RANGE_REGEX.find(contentRange)
                        val start = rangeMatch?.groupValues?.getOrNull(1)?.toLongOrNull()
                        val end = rangeMatch?.groupValues?.getOrNull(2)?.toLongOrNull()
                        val total = rangeMatch?.groupValues?.getOrNull(3)?.toLongOrNull()
                        if (start == null || end == null || total == null ||
                            start != resumeOffset || total != expectedSize || end < start
                        ) {
                            shouldDeletePartOnAbort = true
                            throw ModelVerificationException(
                                "Invalid Content-Range '$contentRange' for ${spec.fileName} (expected start=$resumeOffset total=$expectedSize)",
                            )
                        }
                    }
                }

                val declaredLength = body.contentLength()
                if (declaredLength > effectiveMaxBytes || (declaredLength > 0L && resumeOffset + declaredLength > effectiveMaxBytes)) {
                    shouldDeletePartOnAbort = true
                    throw ModelDownloadSecurityException(
                        "Declared model size ${resumeOffset + declaredLength} exceeds ceiling $effectiveMaxBytes",
                    )
                }
                if (declaredLength > 0L && resumeOffset + declaredLength != expectedSize) {
                    shouldDeletePartOnAbort = true
                    throw ModelVerificationException(
                        "Declared byte size ${resumeOffset + declaredLength} != expected $expectedSize for ${spec.fileName}",
                    )
                }

                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                var totalRead = resumeOffset

                if (isPartialResume) {
                    FileInputStream(partFile).use { existingIn ->
                        var hashed = 0L
                        while (hashed < resumeOffset) {
                            val toRead = minOf(buffer.size.toLong(), resumeOffset - hashed).toInt()
                            val n = existingIn.read(buffer, 0, toRead)
                            if (n <= 0) {
                                shouldDeletePartOnAbort = true
                                throw ModelVerificationException("Partial cache truncated for ${spec.fileName}")
                            }
                            digest.update(buffer, 0, n)
                            hashed += n
                        }
                    }
                    onBytesProgress(totalRead, expectedSize)
                }

                FileOutputStream(partFile, isPartialResume).use { out ->
                    try {
                        body.byteStream().use { input ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                totalRead += read
                                if (totalRead > effectiveMaxBytes || totalRead > expectedSize) {
                                    shouldDeletePartOnAbort = true
                                    throw ModelVerificationException(
                                        "Downloaded stream exceeded expected $expectedSize bytes for ${spec.fileName}",
                                    )
                                }
                                digest.update(buffer, 0, read)
                                out.write(buffer, 0, read)
                                onBytesProgress(totalRead, expectedSize)
                            }
                        }
                    } catch (io: IOException) {
                        runCatching { out.flush(); out.fd.sync() }
                        throw ModelNetworkException("Stream interrupted for ${spec.fileName}: ${io.message}", io)
                    }
                    out.fd.sync()
                }

                if (totalRead != expectedSize) {
                    shouldDeletePartOnAbort = true
                    throw ModelVerificationException(
                        "Incomplete download for ${spec.fileName}: $totalRead != $expectedSize bytes",
                    )
                }
                val actualDigest = digest.digest()
                if (!MessageDigest.isEqual(actualDigest, expectedDigest)) {
                    shouldDeletePartOnAbort = true
                    throw ModelVerificationException("SHA-256 verification failed for ${spec.fileName}")
                }
            }

            atomicReplace(partFile, finalFile)
            moved = true
            finalFile
        } catch (ve: ModelVerificationException) {
            shouldDeletePartOnAbort = true
            if (finalFile.exists()) {
                finalFile.delete()
            }
            throw ve
        } catch (se: ModelDownloadSecurityException) {
            shouldDeletePartOnAbort = true
            if (finalFile.exists()) {
                finalFile.delete()
            }
            throw se
        } finally {
            activeCall = null
            cancellationHandle?.dispose()
            if (!moved && shouldDeletePartOnAbort && partFile.exists()) {
                partFile.delete()
            }
        }
    }

    fun verifyExistingFile(spec: ModelSpec): File? {
        if (!spec.isChecksumVerified) return null
        val candidate = runCatching { resolveModelFile(spec.fileName) }.getOrNull() ?: return null
        if (!candidate.isFile) return null
        val fileLen = candidate.length()
        val matchingVariants = spec.allAcceptedChecksums.filter { it.expectedSizeBytes == fileLen }
        if (matchingVariants.isEmpty()) {
            candidate.delete()
            return null
        }

        val actualDigest = computeFileSha256(candidate)
        if (actualDigest == null) {
            candidate.delete()
            return null
        }
        val matched = matchingVariants.any { variant ->
            MessageDigest.isEqual(actualDigest, variant.sha256Bytes())
        }
        if (!matched) {
            candidate.delete()
            return null
        }
        return candidate
    }

    internal fun resolveModelFile(fileName: String): File {
        require(SAFE_MODEL_NAME_REGEX.matches(fileName)) {
            "Unsafe model file name: $fileName"
        }
        val modelsRoot = storagePaths.modelsDir.canonicalFile
        val target = File(modelsRoot, fileName).canonicalFile
        val expectedPrefix = modelsRoot.path + File.separator
        if (!target.path.startsWith(expectedPrefix) || target.parentFile != modelsRoot) {
            throw ModelDownloadSecurityException("Model path escapes private models directory: $fileName")
        }
        return target
    }

    private fun validateRequest(request: Request) {
        if (!request.method.equals("GET", ignoreCase = true)) {
            throw ModelDownloadSecurityException("Only HTTP GET allowed for model downloads")
        }
        validateHttpUrl(request.url)
    }

    private fun validateHttpUrl(url: HttpUrl) {
        if (!url.isHttps) {
            throw ModelDownloadSecurityException("HTTPS is strictly required for model downloads")
        }
        val host = url.host.lowercase(Locale.ROOT)
        if (!hostChecker(host)) {
            throw ModelDownloadSecurityException("Untrusted model host rejected: $host")
        }
    }

    private fun atomicReplace(source: File, destination: File) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
                return
            } catch (_: IOException) {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                return
            }
        }
        if (destination.exists() && !destination.delete()) {
            throw IOException("Failed to replace existing model file ${destination.name}")
        }
        if (!source.renameTo(destination)) {
            throw IOException("Failed to rename ${source.name} to ${destination.name}")
        }
    }

    private fun computeFileSha256(file: File): ByteArray? =
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest()
        }.getOrNull()

    companion object {
        private val SAFE_MODEL_NAME_REGEX = Regex("^[A-Za-z0-9_.-]{1,128}$")
        private val CONTENT_RANGE_REGEX = Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+)\s*$""", RegexOption.IGNORE_CASE)
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECT_HOPS = 5

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.MINUTES)
            .build()
    }
}
