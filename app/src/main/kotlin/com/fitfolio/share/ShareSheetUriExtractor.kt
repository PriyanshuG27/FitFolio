package com.fitfolio.share

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import java.util.Locale

/**
 * Result of parsing an incoming Android Share-Sheet [Intent] (`ACTION_SEND` /
 * `ACTION_SEND_MULTIPLE`) into strictly validated `content://` image URIs.
 */
data class SharedImageExtractionResult(
    val acceptedContentUris: List<Uri>,
    val rejectedUriCount: Int,
)

/**
 * One-shot validated Share-Sheet import payload dispatched from `MainActivity` to navigation.
 */
data class SharedImageImportEvent(
    val eventId: Long,
    val uris: List<Uri>,
)

/**
 * Pure, testable extractor for Android Share-Sheet image URIs.
 *
 * Strictly permits `content://` URIs with a non-blank authority and zero path-traversal
 * segments (`..`, `.`, `\`, encoded `%2e`), rejecting `file://`, `http(s)://`, and malformed URIs.
 */
object ShareSheetUriExtractor {

    fun extract(intent: Intent?): SharedImageExtractionResult {
        if (intent == null) return SharedImageExtractionResult(emptyList(), 0)
        val action = intent.action ?: return SharedImageExtractionResult(emptyList(), 0)
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            return SharedImageExtractionResult(emptyList(), 0)
        }

        val mimeType = intent.type?.lowercase(Locale.US)?.trim()
        if (mimeType != null && !mimeType.startsWith("image/") && mimeType != "*/*") {
            return SharedImageExtractionResult(emptyList(), 0)
        }

        val candidates = LinkedHashSet<Uri>()
        when (action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { candidates.add(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.forEach { uri -> candidates.add(uri) }
            }
        }
        collectClipDataUris(intent.clipData, candidates)

        if (candidates.isEmpty()) {
            return SharedImageExtractionResult(emptyList(), 0)
        }

        val accepted = ArrayList<Uri>(candidates.size)
        var rejected = 0
        for (uri in candidates) {
            if (isSafeSharedContentUri(uri)) {
                accepted.add(uri)
            } else {
                rejected++
            }
        }
        return SharedImageExtractionResult(
            acceptedContentUris = accepted,
            rejectedUriCount = rejected,
        )
    }

    fun isSafeSharedContentUri(uri: Uri?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "content") return false
        val authority = uri.authority?.trim().orEmpty()
        if (authority.isEmpty()) return false

        val encodedPath = uri.encodedPath.orEmpty()
        if (containsUnsafeTraversal(encodedPath)) return false

        val decodedPath = uri.path.orEmpty()
        if (containsUnsafeTraversal(decodedPath)) return false

        val raw = uri.toString()
        if (raw.contains('\\')) return false
        val lowerRaw = raw.lowercase(Locale.US)
        if (lowerRaw.contains("%2e%2e") || lowerRaw.contains("%5c")) return false

        return true
    }

    private fun collectClipDataUris(
        clipData: ClipData?,
        out: MutableSet<Uri>,
    ) {
        if (clipData == null) return
        for (index in 0 until clipData.itemCount) {
            clipData.getItemAt(index)?.uri?.let { out.add(it) }
        }
    }

    private fun containsUnsafeTraversal(path: String): Boolean {
        if (path.isEmpty()) return false
        if (path.contains('\\')) return true
        val segments = path.split('/')
        for (segment in segments) {
            if (segment == "." || segment == "..") return true
        }
        return false
    }
}
