package com.fitfolio.core.database.storage

import java.io.File

/**
 * Enforces strict private-directory containment for garment cutout and wishlist cutout paths
 * so neither database rows nor imported ZIP archives can escape `filesDir/cutouts/` or
 * `filesDir/wishlist/`.
 */
object CutoutPathValidator {
    val SAFE_CUTOUT_FILENAME_REGEX = Regex("^[A-Za-z0-9_-]{1,64}\\.webp$")
    const val WISHLIST_SUBDIR_PREFIX = "wishlist/"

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
     * Validates a persisted `store_wishlist.cutout_path`, accepting either a flat `.webp` filename
     * (e.g. `"wish_1.webp"`) or `"wishlist/<safe>.webp"`, while blocking traversal, backslashes,
     * leading slashes, NUL characters, nested subdirectories, or non-webp extensions.
     */
    fun validateRelativeWishlistPath(rawPath: String, allowEmpty: Boolean = true): String {
        if (rawPath.isEmpty()) {
            require(allowEmpty) { "Wishlist cutout path must not be empty" }
            return ""
        }
        require(!rawPath.contains('\u0000')) { "Invalid NUL character in wishlist cutout path" }
        require(!rawPath.contains('\\')) { "Wishlist cutout path must not contain backslashes" }
        require(!rawPath.startsWith('/')) { "Wishlist cutout path must not be absolute" }
        require(!rawPath.contains("..")) { "Wishlist cutout path must not contain traversal sequences" }

        val leafName = if (rawPath.startsWith(WISHLIST_SUBDIR_PREFIX)) {
            rawPath.removePrefix(WISHLIST_SUBDIR_PREFIX)
        } else {
            rawPath
        }
        require(!leafName.contains('/')) {
            "Wishlist cutout path must stay directly inside wishlist directory"
        }
        require(SAFE_CUTOUT_FILENAME_REGEX.matches(leafName)) {
            "Wishlist cutout filename must match safe .webp pattern"
        }
        return rawPath
    }

    /**
     * Extracts the safe flat `.webp` filename from either `"wish_1.webp"` or `"wishlist/wish_1.webp"`.
     */
    fun extractWishlistFilename(rawPath: String, allowEmpty: Boolean = false): String {
        val validated = validateRelativeWishlistPath(rawPath, allowEmpty = allowEmpty)
        if (validated.isEmpty()) return ""
        return validated.removePrefix(WISHLIST_SUBDIR_PREFIX)
    }

    /**
     * Resolves [relativeName] inside [cutoutsDir] and verifies canonical containment.
     */
    fun resolveCutoutFile(cutoutsDir: File, relativeName: String): File {
        val safeName = validateRelativeCutoutName(relativeName, allowEmpty = false)
        return resolveContainedChild(cutoutsDir, safeName, "Cutout path escapes private cutouts directory")
    }

    /**
     * Resolves [rawPath] (either `"wish_1.webp"` or `"wishlist/wish_1.webp"`) directly inside
     * [wishlistDir] and verifies canonical containment.
     */
    fun resolveWishlistFile(wishlistDir: File, rawPath: String): File {
        val safeName = extractWishlistFilename(rawPath, allowEmpty = false)
        return resolveContainedChild(wishlistDir, safeName, "Wishlist path escapes private wishlist directory")
    }

    private fun resolveContainedChild(dir: File, safeLeafName: String, escapeMessage: String): File {
        val canonicalDir = dir.canonicalFile
        val resolved = File(canonicalDir, safeLeafName).canonicalFile
        val expectedPrefix = canonicalDir.path + File.separator
        if (!resolved.path.startsWith(expectedPrefix) || resolved.parentFile != canonicalDir) {
            throw SecurityException(escapeMessage)
        }
        return resolved
    }
}
