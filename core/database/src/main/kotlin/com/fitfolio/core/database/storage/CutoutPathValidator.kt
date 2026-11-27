package com.fitfolio.core.database.storage

import java.io.File

/**
 * Enforces strict private-directory containment for garment cutout paths so neither
 * database rows nor imported ZIP archives can escape `filesDir/cutouts/`.
 */
object CutoutPathValidator {
    val SAFE_CUTOUT_FILENAME_REGEX = Regex("^[A-Za-z0-9_-]{1,64}\\.webp$")

    /**
     * Validates that [rawPath] is either empty (when [allowEmpty] is true) or a single-segment
     * `.webp` filename without path separators, traversal segments, or control characters.
     */
    fun validateRelativeCutoutName(rawPath: String, allowEmpty: Boolean = true): String {
        if (rawPath.isEmpty()) {
            require(allowEmpty) { "Cutout filename must not be empty" }
            return ""
        }
        require(!rawPath.contains('\u0000')) { "Invalid NUL character in cutout path" }
        require(!rawPath.contains('/') && !rawPath.contains('\\')) {
            "Cutout path must be a flat relative filename without directory separators"
        }
        require(!rawPath.contains("..")) {
            "Cutout path must not contain traversal sequences"
        }
        require(SAFE_CUTOUT_FILENAME_REGEX.matches(rawPath)) {
            "Cutout filename must match safe .webp pattern"
        }
        return rawPath
    }

    /**
     * Resolves [relativeName] inside [cutoutsDir] and verifies canonical containment.
     */
    fun resolveCutoutFile(cutoutsDir: File, relativeName: String): File {
        val safeName = validateRelativeCutoutName(relativeName, allowEmpty = false)
        val canonicalDir = cutoutsDir.canonicalFile
        val resolved = File(canonicalDir, safeName).canonicalFile
        val expectedPrefix = canonicalDir.path + File.separator
        if (!resolved.path.startsWith(expectedPrefix) || resolved.parentFile != canonicalDir) {
            throw SecurityException("Cutout path escapes private cutouts directory")
        }
        return resolved
    }
}
