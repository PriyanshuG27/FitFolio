package com.fitfolio.core.database.backup

import kotlinx.serialization.Serializable

/**
 * Strict schema for `manifest.json` inside `fitfolio_backup_YYYYMMDD.zip`.
 */
@Serializable
data class BackupManifest(
    val schemaVersion: Int,
    val appVersion: String,
    val createdAtEpochMs: Long,
    val dbSha256: String,
    val cutoutChecksums: Map<String, String> = emptyMap(),
    val wishlistChecksums: Map<String, String> = emptyMap(),
)

data class BackupLimits(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxManifestBytes: Long = DEFAULT_MAX_MANIFEST_BYTES,
    val maxDbBytes: Long = DEFAULT_MAX_DB_BYTES,
    val maxCutoutBytes: Long = DEFAULT_MAX_CUTOUT_BYTES,
    val maxTotalUncompressedBytes: Long = DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
) {
    init {
        require(maxEntries >= 2) { "maxEntries must allow manifest and DB" }
        require(maxManifestBytes in 1..DEFAULT_MAX_MANIFEST_BYTES) {
            "maxManifestBytes must be in 1..$DEFAULT_MAX_MANIFEST_BYTES"
        }
        require(maxDbBytes > 0) { "maxDbBytes must be > 0" }
        require(maxCutoutBytes > 0) { "maxCutoutBytes must be > 0" }
        require(maxTotalUncompressedBytes >= maxDbBytes) {
            "maxTotalUncompressedBytes must be >= maxDbBytes"
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 5_000
        const val DEFAULT_MAX_MANIFEST_BYTES = 1L * 1024L * 1024L
        const val DEFAULT_MAX_DB_BYTES = 64L * 1024L * 1024L
        const val DEFAULT_MAX_CUTOUT_BYTES = 10L * 1024L * 1024L
        const val DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES = 256L * 1024L * 1024L
    }
}

data class BackupExportResult(
    val manifest: BackupManifest,
    val cutoutCount: Int,
    val dbBytes: Long,
    val wishlistCount: Int = 0,
)

data class BackupRestoreResult(
    val manifest: BackupManifest,
    val restoredCutouts: Int,
    val restoredWishlistCutouts: Int = 0,
)

class BackupSecurityException(message: String, cause: Throwable? = null) :
    SecurityException(message, cause)

class BackupValidationException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)
