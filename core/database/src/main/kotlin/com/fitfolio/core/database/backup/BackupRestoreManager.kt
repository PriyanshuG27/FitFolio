package com.fitfolio.core.database.backup

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import com.fitfolio.core.database.FitFolioDatabase
import com.fitfolio.core.database.FitFolioDatabaseManager
import com.fitfolio.core.database.entity.UserTasteModelEntity
import com.fitfolio.core.database.mapper.AgentDiffMutationRecord
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.WarmthTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Hardened WAL-safe local ZIP backup & restore manager.
 *
 * Security invariants enforced on every restore:
 * - Stages inside private `cacheDir`, never overwriting live DB/cutouts/wishlist directly.
 * - Strict Zip-Slip containment (`canonicalPath` prefix check) + path whitelist
 *   (`manifest.json`, `database/fitfolio.db`, `cutouts/<safe>.webp`, `wishlist/<safe>.webp`),
 *   rejecting `\`, `/`, `..`, NUL, and duplicates.
 * - Counts actual streaming decompressed bytes (ignores untrusted `ZipEntry.size`) against zip-bomb limits.
 * - Strict `manifest.json` schema (`<= 1 MB`, `ignoreUnknownKeys = false`) + SHA-256 verification.
 * - Verifies SQLite magic header, `PRAGMA integrity_check`, required tables, `item_pair_graph` key ordering,
 *   v1..v5 schema columns/invariants, and second-order `garments.image_cutout_path` &
 *   `store_wishlist.cutout_path` containment before closing Room DB and performing an atomic
 *   rollback-safe swap.
 */
class BackupRestoreManager(
    private val databaseManager: FitFolioDatabaseManager,
    private val limits: BackupLimits = BackupLimits(),
) {
    private val backupMutex = Mutex()
    private val storagePaths get() = databaseManager.storagePaths

    private val strictJson = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
        encodeDefaults = true
    }

    suspend fun exportBackup(
        outputStream: OutputStream,
        appVersion: String = "1.0.0",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): BackupExportResult = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            storagePaths.ensureDirectories()
            val snapshotDir = File(storagePaths.restoreStagingRoot, "export_${UUID.randomUUID()}")
                .apply { mkdirs() }
            val snapshotDbFile = File(snapshotDir, "fitfolio.db")

            try {
                databaseManager.withCheckpointLock {
                    val liveDbFile = storagePaths.databaseFile
                    if (!liveDbFile.exists()) {
                        throw BackupValidationException("Database file does not exist for export")
                    }
                    copyFile(liveDbFile, snapshotDbFile)
                }

                val dbSha256 = sha256Hex(snapshotDbFile)
                val cutoutFiles = collectValidWebpFiles(storagePaths.cutoutsDir, isWishlist = false)
                val cutoutChecksums = LinkedHashMap<String, String>(cutoutFiles.size)
                for (file in cutoutFiles) {
                    cutoutChecksums[file.name] = sha256Hex(file)
                }

                val wishlistFiles = collectValidWebpFiles(storagePaths.wishlistDir, isWishlist = true)
                val wishlistChecksums = LinkedHashMap<String, String>(wishlistFiles.size)
                for (file in wishlistFiles) {
                    wishlistChecksums[file.name] = sha256Hex(file)
                }

                val manifest = BackupManifest(
                    schemaVersion = FitFolioDatabase.SCHEMA_VERSION,
                    appVersion = appVersion.ifBlank { "1.0.0" }.take(MAX_APP_VERSION_LENGTH),
                    createdAtEpochMs = nowEpochMs,
                    dbSha256 = dbSha256,
                    cutoutChecksums = cutoutChecksums,
                    wishlistChecksums = wishlistChecksums,
                )
                val manifestBytes = strictJson.encodeToString(manifest).toByteArray(Charsets.UTF_8)
                if (manifestBytes.size > limits.maxManifestBytes) {
                    throw BackupValidationException("Backup manifest exceeds size ceiling")
                }

                ZipOutputStream(BufferedOutputStream(outputStream)).use { zipOut ->
                    zipOut.putNextEntry(ZipEntry(MANIFEST_ENTRY).apply { time = nowEpochMs })
                    zipOut.write(manifestBytes)
                    zipOut.closeEntry()

                    zipOut.putNextEntry(ZipEntry(DB_ENTRY).apply { time = nowEpochMs })
                    writeFileToStream(snapshotDbFile, zipOut)
                    zipOut.closeEntry()

                    for (cutoutFile in cutoutFiles) {
                        zipOut.putNextEntry(
                            ZipEntry("$CUTOUTS_PREFIX${cutoutFile.name}").apply { time = nowEpochMs },
                        )
                        writeFileToStream(cutoutFile, zipOut)
                        zipOut.closeEntry()
                    }

                    for (wishlistFile in wishlistFiles) {
                        zipOut.putNextEntry(
                            ZipEntry("$WISHLIST_PREFIX${wishlistFile.name}").apply { time = nowEpochMs },
                        )
                        writeFileToStream(wishlistFile, zipOut)
                        zipOut.closeEntry()
                    }

                    zipOut.finish()
                    zipOut.flush()
                }

                BackupExportResult(
                    manifest = manifest,
                    cutoutCount = cutoutFiles.size,
                    dbBytes = snapshotDbFile.length(),
                    wishlistCount = wishlistFiles.size,
                )
            } finally {
                snapshotDir.deleteRecursively()
            }
        }
    }

    suspend fun restoreBackup(inputStream: InputStream): BackupRestoreResult = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            storagePaths.ensureDirectories()
            val stagingDir = File(storagePaths.restoreStagingRoot, "stage_${UUID.randomUUID()}")
                .apply { mkdirs() }
            val stagingCanonicalDir = stagingDir.canonicalFile
            val stagingPrefix = stagingCanonicalDir.path + File.separator

            try {
                val staged = extractAndGuardArchive(
                    inputStream = inputStream,
                    stagingCanonicalDir = stagingCanonicalDir,
                    stagingPrefix = stagingPrefix,
                )

                val manifest = parseAndValidateManifest(
                    manifestFile = staged.manifestFile,
                    extractedCutouts = staged.cutoutFiles.keys,
                    extractedWishlist = staged.wishlistFiles.keys,
                )

                verifySha256(staged.dbFile, manifest.dbSha256, "database checksum mismatch")
                for ((name, file) in staged.cutoutFiles) {
                    val expectedSha = manifest.cutoutChecksums[name]
                        ?: throw BackupValidationException("Unexpected cutout missing from manifest")
                    verifySha256(file, expectedSha, "cutout checksum mismatch")
                }
                for ((name, file) in staged.wishlistFiles) {
                    val expectedSha = manifest.wishlistChecksums[name]
                        ?: throw BackupValidationException("Unexpected wishlist cutout missing from manifest")
                    verifySha256(file, expectedSha, "wishlist cutout checksum mismatch")
                }

                verifySqliteMagicHeader(staged.dbFile)
                verifyStagedDatabase(staged.dbFile)

                performAtomicSwap(staged.dbFile, staged.cutoutFiles, staged.wishlistFiles)

                BackupRestoreResult(
                    manifest = manifest,
                    restoredCutouts = staged.cutoutFiles.size,
                    restoredWishlistCutouts = staged.wishlistFiles.size,
                )
            } finally {
                stagingDir.deleteRecursively()
            }
        }
    }

    private data class StagedArchive(
        val manifestFile: File,
        val dbFile: File,
        val cutoutFiles: Map<String, File>,
        val wishlistFiles: Map<String, File>,
    )

    private fun extractAndGuardArchive(
        inputStream: InputStream,
        stagingCanonicalDir: File,
        stagingPrefix: String,
    ): StagedArchive {
        val seenEntries = HashSet<String>()
        var manifestFile: File? = null
        var dbFile: File? = null
        val cutoutFiles = LinkedHashMap<String, File>()
        val wishlistFiles = LinkedHashMap<String, File>()

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            val buffer = ByteArray(IO_BUFFER_SIZE)
            var entryCount = 0
            var totalBytes = 0L

            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > limits.maxEntries) {
                    throw BackupSecurityException("Backup archive exceeds max entry count")
                }

                val entryName = entry.name
                validateRawEntryName(entryName, entry.isDirectory)
                if (!seenEntries.add(entryName.lowercase(Locale.ROOT))) {
                    throw BackupSecurityException("Duplicate or case-colliding entry in backup archive")
                }

                val maxEntryBytes = when {
                    entryName == MANIFEST_ENTRY -> limits.maxManifestBytes
                    entryName == DB_ENTRY -> limits.maxDbBytes
                    entryName.startsWith(CUTOUTS_PREFIX) -> {
                        val cutoutName = entryName.removePrefix(CUTOUTS_PREFIX)
                        if (!CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(cutoutName)) {
                            throw BackupSecurityException("Disallowed cutout entry name")
                        }
                        limits.maxCutoutBytes
                    }
                    entryName.startsWith(WISHLIST_PREFIX) -> {
                        val wishName = entryName.removePrefix(WISHLIST_PREFIX)
                        if (!CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(wishName)) {
                            throw BackupSecurityException("Disallowed wishlist entry name")
                        }
                        limits.maxCutoutBytes
                    }
                    else -> throw BackupSecurityException("Archive contains non-whitelisted entry")
                }

                val targetFile = File(stagingCanonicalDir, entryName).canonicalFile
                if (!targetFile.path.startsWith(stagingPrefix)) {
                    throw BackupSecurityException("Zip-Slip traversal detected")
                }
                if (targetFile.exists()) {
                    throw BackupSecurityException("Archive entry collides with existing staged file")
                }
                targetFile.parentFile?.mkdirs()

                var entryBytes = 0L
                FileOutputStream(targetFile).use { out ->
                    while (true) {
                        val read = zis.read(buffer)
                        if (read < 0) break
                        entryBytes += read
                        totalBytes += read
                        if (entryBytes > maxEntryBytes) {
                            throw BackupSecurityException("Archive entry exceeds uncompressed size limit")
                        }
                        if (totalBytes > limits.maxTotalUncompressedBytes) {
                            throw BackupSecurityException("Archive exceeds total uncompressed size limit")
                        }
                        out.write(buffer, 0, read)
                    }
                }
                zis.closeEntry()

                when {
                    entryName == MANIFEST_ENTRY -> manifestFile = targetFile
                    entryName == DB_ENTRY -> dbFile = targetFile
                    entryName.startsWith(CUTOUTS_PREFIX) -> {
                        cutoutFiles[entryName.removePrefix(CUTOUTS_PREFIX)] = targetFile
                    }
                    entryName.startsWith(WISHLIST_PREFIX) -> {
                        wishlistFiles[entryName.removePrefix(WISHLIST_PREFIX)] = targetFile
                    }
                }
            }
        }

        val resolvedManifest = manifestFile
            ?: throw BackupValidationException("Backup archive missing manifest.json")
        val resolvedDb = dbFile
            ?: throw BackupValidationException("Backup archive missing database/fitfolio.db")

        return StagedArchive(
            manifestFile = resolvedManifest,
            dbFile = resolvedDb,
            cutoutFiles = cutoutFiles,
            wishlistFiles = wishlistFiles,
        )
    }

    private fun validateRawEntryName(entryName: String, isDirectory: Boolean) {
        if (isDirectory) {
            throw BackupSecurityException("Directory entries are not permitted in backup archive")
        }
        if (entryName.isEmpty() ||
            entryName.contains('\u0000') ||
            entryName.contains('\\') ||
            entryName.startsWith("/") ||
            entryName.contains("..")
        ) {
            throw BackupSecurityException("Unsafe entry path in backup archive")
        }
    }

    private fun parseAndValidateManifest(
        manifestFile: File,
        extractedCutouts: Set<String>,
        extractedWishlist: Set<String>,
    ): BackupManifest {
        if (manifestFile.length() > limits.maxManifestBytes) {
            throw BackupSecurityException("Manifest exceeds size limit")
        }
        val rawJson = manifestFile.readText(Charsets.UTF_8)
        val manifest = try {
            strictJson.decodeFromString<BackupManifest>(rawJson)
        } catch (e: Exception) {
            throw BackupValidationException("Malformed backup manifest JSON", e)
        }

        if (manifest.schemaVersion !in 1..FitFolioDatabase.SCHEMA_VERSION) {
            throw BackupValidationException("Unsupported backup schemaVersion: ${manifest.schemaVersion}")
        }
        if (manifest.appVersion.isBlank() || manifest.appVersion.length > MAX_APP_VERSION_LENGTH) {
            throw BackupValidationException("Invalid appVersion in backup manifest")
        }
        if (manifest.createdAtEpochMs < 0L) {
            throw BackupValidationException("Invalid createdAtEpochMs in backup manifest")
        }
        if (!SHA256_HEX_REGEX.matches(manifest.dbSha256)) {
            throw BackupValidationException("Invalid dbSha256 format in backup manifest")
        }
        validateManifestChecksums(
            checksums = manifest.cutoutChecksums,
            extractedNames = extractedCutouts,
            kindLabel = "cutout",
        )
        validateManifestChecksums(
            checksums = manifest.wishlistChecksums,
            extractedNames = extractedWishlist,
            kindLabel = "wishlist",
        )
        return manifest
    }

    private fun validateManifestChecksums(
        checksums: Map<String, String>,
        extractedNames: Set<String>,
        kindLabel: String,
    ) {
        if (checksums.size > limits.maxEntries) {
            throw BackupValidationException("Too many $kindLabel files listed in backup manifest")
        }
        for ((name, sha) in checksums) {
            if (!CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(name)) {
                throw BackupSecurityException("Unsafe $kindLabel filename in backup manifest")
            }
            if (!SHA256_HEX_REGEX.matches(sha)) {
                throw BackupValidationException("Invalid $kindLabel SHA-256 format in backup manifest")
            }
        }
        if (checksums.keys != extractedNames) {
            throw BackupValidationException("Manifest $kindLabel list does not match archive contents")
        }
    }

    private fun verifySqliteMagicHeader(dbFile: File) {
        if (dbFile.length() < SQLITE_HEADER_BYTES.size) {
            throw BackupValidationException("Staged database is too small to be valid SQLite")
        }
        val header = ByteArray(SQLITE_HEADER_BYTES.size)
        FileInputStream(dbFile).use { input ->
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read < 0) break
                offset += read
            }
            if (offset != header.size || !header.contentEquals(SQLITE_HEADER_BYTES)) {
                throw BackupValidationException("Invalid SQLite file header")
            }
        }
    }

    private fun verifyStagedDatabase(stagedDbFile: File) {
        val connection = databaseManager.sqliteDriver.open(stagedDbFile.absolutePath)
        try {
            connection.prepare("PRAGMA integrity_check").use { stmt ->
                if (!stmt.step() || stmt.getText(0) != "ok") {
                    throw BackupValidationException("Database integrity_check failed")
                }
            }

            val userVersion: Long
            connection.prepare("PRAGMA user_version").use { stmt ->
                if (!stmt.step()) {
                    throw BackupValidationException("Missing SQLite user_version in backup database")
                }
                userVersion = stmt.getLong(0)
                if (userVersion !in 1L..FitFolioDatabase.SCHEMA_VERSION.toLong()) {
                    throw BackupValidationException("Unsupported SQLite user_version: $userVersion")
                }
            }

            connection.prepare("SELECT name FROM sqlite_master WHERE type IN ('trigger', 'view')").use { stmt ->
                if (stmt.step()) {
                    throw BackupSecurityException("Untrusted SQLite triggers or views are forbidden in backup database")
                }
            }

            val presentTables = HashSet<String>()
            connection.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").use { stmt ->
                while (stmt.step()) {
                    presentTables.add(stmt.getText(0))
                }
            }
            val requiredTables = when {
                userVersion >= 6L -> FitFolioDatabase.V6_REQUIRED_TABLES
                userVersion >= 5L -> FitFolioDatabase.V5_REQUIRED_TABLES
                userVersion >= 2L -> FitFolioDatabase.V2_REQUIRED_TABLES
                else -> FitFolioDatabase.V1_REQUIRED_TABLES
            }
            if (!presentTables.containsAll(requiredTables)) {
                throw BackupValidationException("Backup database is missing required schema tables")
            }

            // Second-order path traversal guard on persisted cutout paths
            connection.prepare("SELECT image_cutout_path FROM garments").use { stmt ->
                while (stmt.step()) {
                    if (stmt.isNull(0)) {
                        throw BackupValidationException("NULL image_cutout_path in backup database")
                    }
                    val path = stmt.getText(0)
                    val safe = CutoutPathValidator.validateRelativeCutoutName(path, allowEmpty = true)
                    if (safe.isNotEmpty()) {
                        CutoutPathValidator.resolveCutoutFile(storagePaths.cutoutsDir, safe)
                    }
                }
            }

            connection.prepare("SELECT item_a_id, item_b_id FROM item_pair_graph").use { stmt ->
                while (stmt.step()) {
                    if (stmt.isNull(0) || stmt.isNull(1)) {
                        throw BackupValidationException("NULL pair key in backup database")
                    }
                    val itemA = stmt.getText(0)
                    val itemB = stmt.getText(1)
                    if (itemA.isBlank() || itemB.isBlank() || itemA >= itemB) {
                        throw BackupValidationException("Invalid non-canonical pair key in backup database")
                    }
                }
            }

            connection.prepare("SELECT id, days, garment_ids_json FROM trip_packs").use { stmt ->
                while (stmt.step()) {
                    if (stmt.isNull(0) || stmt.isNull(1) || stmt.isNull(2)) {
                        throw BackupValidationException("NULL trip_packs field in backup database")
                    }
                    val packId = stmt.getText(0)
                    val days = stmt.getLong(1)
                    val garmentIdsRaw = stmt.getText(2)
                    if (packId.isBlank() || days < 1L) {
                        throw BackupValidationException("Invalid trip_packs metadata in backup database")
                    }
                    try {
                        strictJson.decodeFromString<List<String>>(garmentIdsRaw)
                    } catch (e: Exception) {
                        throw BackupValidationException("Invalid trip_packs garment_ids_json in backup database", e)
                    }
                }
            }

            validateGarmentMannequinOffsets(connection, userVersion)
            validateGarmentDraftColumn(connection, userVersion)
            validateOutfitLogRatingsAndV5Columns(connection, userVersion)
            if ("user_taste_model" in presentTables) {
                validateUserTasteModelTable(connection)
            }
            if ("planned_outfits" in presentTables) {
                validatePlannedOutfitsTable(connection)
            }
            if ("favorite_outfits" in presentTables) {
                validateFavoriteOutfitsTable(connection)
            }
            if ("store_wishlist" in presentTables) {
                validateStoreWishlistTable(connection)
            }
            if ("daily_weather_cache" in presentTables) {
                validateDailyWeatherCacheTable(connection)
            }
            if ("taste_rules" in presentTables) {
                validateTasteRulesTable(connection)
            }
            if ("agent_briefings" in presentTables) {
                validateAgentBriefingsTable(connection)
            }
        } finally {
            connection.close()
        }
    }

    private fun validateGarmentMannequinOffsets(connection: SQLiteConnection, userVersion: Long) {
        val columns = readTableColumns(connection, "garments")
        val v3Columns = listOf("mannequin_offset_x", "mannequin_offset_y", "mannequin_scale")
        val v4Columns = v3Columns + "mannequin_rotation_deg"
        val requiredForVersion = when {
            userVersion >= 4L -> v4Columns
            userVersion >= 3L -> v3Columns
            else -> emptyList()
        }
        val missingRequired = requiredForVersion.filterNot { it in columns }
        if (missingRequired.isNotEmpty()) {
            throw BackupValidationException(
                "Backup v$userVersion garments missing mannequin columns: ${missingRequired.joinToString()}",
            )
        }
        val presentColumns = v4Columns.filter { it in columns }
        if (presentColumns.isEmpty()) return

        connection.prepare("SELECT ${presentColumns.joinToString(", ")} FROM garments").use { stmt ->
            while (stmt.step()) {
                for ((index, columnName) in presentColumns.withIndex()) {
                    if (stmt.isNull(index)) {
                        throw BackupValidationException("NULL garments.$columnName in backup database")
                    }
                    val colType = stmt.getColumnType(index)
                    if (colType != SQLITE_DATA_FLOAT && colType != SQLITE_DATA_INTEGER) {
                        throw BackupValidationException(
                            "Invalid garments.$columnName column type in backup database",
                        )
                    }
                    val value = stmt.getDouble(index)
                    if (!value.isFinite()) {
                        throw BackupValidationException(
                            "Non-finite garments.$columnName in backup database: $value",
                        )
                    }
                    val (minBound, maxBound) = when (columnName) {
                        "mannequin_scale" ->
                            MannequinAnchorOffset.MIN_SCALE.toDouble() to MannequinAnchorOffset.MAX_SCALE.toDouble()
                        "mannequin_rotation_deg" ->
                            MannequinAnchorOffset.MIN_ROTATION.toDouble() to MannequinAnchorOffset.MAX_ROTATION.toDouble()
                        else ->
                            MannequinAnchorOffset.MIN_OFFSET.toDouble() to MannequinAnchorOffset.MAX_OFFSET.toDouble()
                    }
                    if (value !in minBound..maxBound) {
                        throw BackupValidationException(
                            "Invalid garments.$columnName in backup database: $value",
                        )
                    }
                }
            }
        }
    }

    private fun validateGarmentDraftColumn(connection: SQLiteConnection, userVersion: Long) {
        val columns = readTableColumns(connection, "garments")
        if (userVersion >= 5L && "is_draft" !in columns) {
            throw BackupValidationException("Backup v$userVersion garments missing is_draft column")
        }
        if ("is_draft" !in columns) return

        connection.prepare("SELECT is_draft FROM garments").use { stmt ->
            while (stmt.step()) {
                if (stmt.isNull(0) || stmt.getColumnType(0) != SQLITE_DATA_INTEGER) {
                    throw BackupValidationException("Invalid garments.is_draft value in backup database")
                }
                val flag = stmt.getLong(0)
                if (flag != 0L && flag != 1L) {
                    throw BackupValidationException("Invalid garments.is_draft flag in backup database: $flag")
                }
            }
        }
    }

    private fun validateOutfitLogRatingsAndV5Columns(connection: SQLiteConnection, userVersion: Long) {
        val columns = readTableColumns(connection, "outfit_logs")
        if (userVersion >= 2L && "rating_value" !in columns) {
            throw BackupValidationException("Backup v$userVersion outfit_logs missing rating_value column")
        }
        if (userVersion >= 5L && ("one_piece_id" !in columns || "accessory_ids_json" !in columns)) {
            throw BackupValidationException("Backup v$userVersion outfit_logs missing v5 columns")
        }

        if ("rating_value" in columns) {
            connection.prepare("SELECT rating_value FROM outfit_logs").use { stmt ->
                while (stmt.step()) {
                    if (stmt.isNull(0)) continue
                    val colType = stmt.getColumnType(0)
                    if (colType != SQLITE_DATA_FLOAT && colType != SQLITE_DATA_INTEGER) {
                        throw BackupValidationException("Invalid outfit_logs.rating_value column type in backup database")
                    }
                    val ratingValue = stmt.getDouble(0)
                    if (!ratingValue.isFinite() || ratingValue !in -1.0..1.0) {
                        throw BackupValidationException("Invalid outfit_logs.rating_value in backup database: $ratingValue")
                    }
                }
            }
        }

        if ("one_piece_id" in columns && "accessory_ids_json" in columns) {
            connection.prepare(
                "SELECT top_id, bottom_id, one_piece_id, footwear_id, accessory_ids_json FROM outfit_logs",
            ).use { stmt ->
                while (stmt.step()) {
                    val topId = if (stmt.isNull(0)) null else stmt.getText(0)
                    val bottomId = if (stmt.isNull(1)) null else stmt.getText(1)
                    val onePieceId = if (stmt.isNull(2)) null else stmt.getText(2)
                    val footwearId = if (stmt.isNull(3)) null else stmt.getText(3)
                    val accJson = if (stmt.isNull(4)) null else stmt.getText(4)

                    validateTupleColumns("outfit_logs", topId, bottomId, onePieceId, footwearId, accJson)
                }
            }
        }
    }

    private fun validatePlannedOutfitsTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "planned_outfits")
        val required = setOf(
            "date_iso", "lane", "top_id", "bottom_id", "one_piece_id",
            "footwear_id", "layer_id", "accessory_ids_json", "notes", "created_at_epoch_ms",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup planned_outfits table is missing required columns")
        }
        connection.prepare(
            "SELECT date_iso, lane, top_id, bottom_id, one_piece_id, footwear_id, accessory_ids_json, created_at_epoch_ms FROM planned_outfits",
        ).use { stmt ->
            while (stmt.step()) {
                if (stmt.isNull(0) || stmt.isNull(1) || stmt.isNull(7)) {
                    throw BackupValidationException("NULL planned_outfits required column in backup database")
                }
                val dateIso = stmt.getText(0)
                if (!ISO_DATE_REGEX.matches(dateIso)) {
                    throw BackupValidationException("Invalid planned_outfits.date_iso in backup database: $dateIso")
                }
                parseEnumOrThrow<OccasionLane>(stmt.getText(1), "planned_outfits.lane")
                val topId = if (stmt.isNull(2)) null else stmt.getText(2)
                val bottomId = if (stmt.isNull(3)) null else stmt.getText(3)
                val onePieceId = if (stmt.isNull(4)) null else stmt.getText(4)
                val footwearId = if (stmt.isNull(5)) null else stmt.getText(5)
                val accJson = if (stmt.isNull(6)) null else stmt.getText(6)
                validateTupleColumns("planned_outfits", topId, bottomId, onePieceId, footwearId, accJson)
                if (stmt.getLong(7) < 0L) {
                    throw BackupValidationException("Negative planned_outfits.created_at_epoch_ms in backup database")
                }
            }
        }
    }

    private fun validateFavoriteOutfitsTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "favorite_outfits")
        val required = setOf(
            "id", "title", "lane", "top_id", "bottom_id", "one_piece_id",
            "footwear_id", "layer_id", "accessory_ids_json", "created_at_epoch_ms",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup favorite_outfits table is missing required columns")
        }
        connection.prepare(
            "SELECT id, title, lane, top_id, bottom_id, one_piece_id, footwear_id, accessory_ids_json, created_at_epoch_ms FROM favorite_outfits",
        ).use { stmt ->
            while (stmt.step()) {
                if (stmt.isNull(0) || stmt.isNull(1) || stmt.isNull(2) || stmt.isNull(8)) {
                    throw BackupValidationException("NULL favorite_outfits required column in backup database")
                }
                if (stmt.getText(0).isBlank() || stmt.getText(1).isBlank()) {
                    throw BackupValidationException("Blank favorite_outfits id or title in backup database")
                }
                parseEnumOrThrow<OccasionLane>(stmt.getText(2), "favorite_outfits.lane")
                val topId = if (stmt.isNull(3)) null else stmt.getText(3)
                val bottomId = if (stmt.isNull(4)) null else stmt.getText(4)
                val onePieceId = if (stmt.isNull(5)) null else stmt.getText(5)
                val footwearId = if (stmt.isNull(6)) null else stmt.getText(6)
                val accJson = if (stmt.isNull(7)) null else stmt.getText(7)
                validateTupleColumns("favorite_outfits", topId, bottomId, onePieceId, footwearId, accJson)
                if (stmt.getLong(8) < 0L) {
                    throw BackupValidationException("Negative favorite_outfits.created_at_epoch_ms in backup database")
                }
            }
        }
    }

    private fun validateStoreWishlistTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "store_wishlist")
        val required = setOf(
            "id", "slot", "sub_category", "primary_color", "lightness_tier", "formality_level",
            "warmth_tier", "fit", "fabric", "occasions_json", "cutout_path", "embedding_fp16",
            "price_note", "brand_note", "added_epoch_ms", "last_versatility_pct", "last_new_outfits_count",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup store_wishlist table is missing required columns")
        }
        connection.prepare(
            "SELECT id, slot, sub_category, primary_color, lightness_tier, formality_level, " +
                "warmth_tier, fit, fabric, occasions_json, cutout_path, embedding_fp16, " +
                "added_epoch_ms, last_versatility_pct, last_new_outfits_count FROM store_wishlist",
        ).use { stmt ->
            while (stmt.step()) {
                for (colIdx in 0..14) {
                    if (stmt.isNull(colIdx)) {
                        throw BackupValidationException("NULL store_wishlist required column at index $colIdx")
                    }
                }
                if (stmt.getText(0).isBlank() || stmt.getText(2).isBlank()) {
                    throw BackupValidationException("Blank store_wishlist id or sub_category in backup database")
                }
                parseEnumOrThrow<GarmentSlot>(stmt.getText(1), "store_wishlist.slot")
                parseEnumOrThrow<ColorBucket>(stmt.getText(3), "store_wishlist.primary_color")
                parseEnumOrThrow<LightnessTier>(stmt.getText(4), "store_wishlist.lightness_tier")
                val formality = stmt.getLong(5)
                if (formality !in 1L..5L) {
                    throw BackupValidationException("Invalid store_wishlist.formality_level: $formality")
                }
                parseEnumOrThrow<WarmthTier>(stmt.getText(6), "store_wishlist.warmth_tier")
                parseEnumOrThrow<GarmentFit>(stmt.getText(7), "store_wishlist.fit")
                parseEnumOrThrow<FabricClass>(stmt.getText(8), "store_wishlist.fabric")

                val occasionsRaw = stmt.getText(9)
                try {
                    val lanes = strictJson.decodeFromString<List<String>>(occasionsRaw)
                    lanes.forEach { OccasionLane.fromWireName(it) }
                } catch (e: Exception) {
                    throw BackupValidationException("Invalid store_wishlist.occasions_json in backup database", e)
                }

                // Second-order path traversal guard on store_wishlist.cutout_path
                val cutoutPath = stmt.getText(10)
                val safePath = CutoutPathValidator.validateRelativeWishlistPath(cutoutPath, allowEmpty = true)
                if (safePath.isNotEmpty()) {
                    CutoutPathValidator.resolveWishlistFile(storagePaths.wishlistDir, safePath)
                }

                if (stmt.getColumnType(11) != SQLITE_DATA_BLOB) {
                    throw BackupValidationException("Invalid store_wishlist.embedding_fp16 column type")
                }
                val emb = stmt.getBlob(11)
                if (emb.isNotEmpty() && emb.size != Float16Codec.EMBEDDING_BYTE_SIZE) {
                    throw BackupValidationException("Invalid store_wishlist.embedding_fp16 length: ${emb.size}")
                }
                if (stmt.getLong(12) < 0L) {
                    throw BackupValidationException("Negative store_wishlist.added_epoch_ms")
                }
                if (stmt.getLong(13) !in 0L..100L) {
                    throw BackupValidationException("Out-of-range store_wishlist.last_versatility_pct")
                }
                if (stmt.getLong(14) < 0L) {
                    throw BackupValidationException("Negative store_wishlist.last_new_outfits_count")
                }
            }
        }
    }

    private fun validateDailyWeatherCacheTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "daily_weather_cache")
        val required = setOf(
            "date_iso", "temp_min_c", "temp_max_c", "precip_prob_pct",
            "weather_code", "condition_summary", "fetched_epoch_ms",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup daily_weather_cache table is missing required columns")
        }
        connection.prepare(
            "SELECT date_iso, temp_min_c, temp_max_c, precip_prob_pct, weather_code, condition_summary, fetched_epoch_ms FROM daily_weather_cache",
        ).use { stmt ->
            while (stmt.step()) {
                for (colIdx in 0..6) {
                    if (stmt.isNull(colIdx)) {
                        throw BackupValidationException("NULL daily_weather_cache required column at index $colIdx")
                    }
                }
                val dateIso = stmt.getText(0)
                if (!ISO_DATE_REGEX.matches(dateIso)) {
                    throw BackupValidationException("Invalid daily_weather_cache.date_iso: $dateIso")
                }
                val minC = stmt.getDouble(1)
                val maxC = stmt.getDouble(2)
                if (!minC.isFinite() || !maxC.isFinite() || minC !in -60.0..65.0 || maxC !in -60.0..65.0 || maxC < minC) {
                    throw BackupValidationException("Invalid daily_weather_cache temps ($minC, $maxC)")
                }
                val precip = stmt.getLong(3)
                if (precip !in 0L..100L) {
                    throw BackupValidationException("Invalid daily_weather_cache.precip_prob_pct: $precip")
                }
                val code = stmt.getLong(4)
                if (code < 0L) {
                    throw BackupValidationException("Invalid daily_weather_cache.weather_code: $code")
                }
                if (stmt.getLong(6) < 0L) {
                    throw BackupValidationException("Negative daily_weather_cache.fetched_epoch_ms")
                }
            }
        }
    }

    private fun validateTasteRulesTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "taste_rules")
        val required = setOf(
            "id", "rule_key", "description", "scope_lane", "target_slot", "target_garment_id",
            "is_exclusion", "weight", "is_active", "created_at_epoch_ms", "updated_at_epoch_ms",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup taste_rules table is missing required columns")
        }
        connection.prepare(
            "SELECT id, rule_key, description, scope_lane, target_slot, target_garment_id, " +
                "is_exclusion, weight, is_active, created_at_epoch_ms, updated_at_epoch_ms FROM taste_rules",
        ).use { stmt ->
            while (stmt.step()) {
                for (idx in listOf(0, 1, 2, 6, 7, 8, 9, 10)) {
                    if (stmt.isNull(idx)) {
                        throw BackupValidationException("NULL taste_rules required column at index $idx")
                    }
                }
                if (stmt.getColumnType(0) != SQLITE_DATA_TEXT ||
                    stmt.getColumnType(1) != SQLITE_DATA_TEXT ||
                    stmt.getColumnType(2) != SQLITE_DATA_TEXT
                ) {
                    throw BackupValidationException("Invalid taste_rules text column type in backup database")
                }
                if (stmt.getText(0).isBlank() || stmt.getText(1).isBlank() || stmt.getText(2).isBlank()) {
                    throw BackupValidationException("Blank taste_rules id, rule_key, or description in backup database")
                }
                if (!stmt.isNull(3)) {
                    if (stmt.getColumnType(3) != SQLITE_DATA_TEXT) {
                        throw BackupValidationException("Invalid taste_rules.scope_lane column type")
                    }
                    parseEnumOrThrow<OccasionLane>(stmt.getText(3), "taste_rules.scope_lane")
                }
                if (!stmt.isNull(4)) {
                    if (stmt.getColumnType(4) != SQLITE_DATA_TEXT) {
                        throw BackupValidationException("Invalid taste_rules.target_slot column type")
                    }
                    parseEnumOrThrow<GarmentSlot>(stmt.getText(4), "taste_rules.target_slot")
                }
                if (!stmt.isNull(5)) {
                    if (stmt.getColumnType(5) != SQLITE_DATA_TEXT || stmt.getText(5).isBlank()) {
                        throw BackupValidationException("Invalid taste_rules.target_garment_id in backup database")
                    }
                }
                if (stmt.getColumnType(6) != SQLITE_DATA_INTEGER || stmt.getLong(6) !in 0L..1L) {
                    throw BackupValidationException("Invalid taste_rules.is_exclusion in backup database")
                }
                val weightColType = stmt.getColumnType(7)
                if (weightColType != SQLITE_DATA_FLOAT && weightColType != SQLITE_DATA_INTEGER) {
                    throw BackupValidationException("Invalid taste_rules.weight column type in backup database")
                }
                val weight = stmt.getDouble(7)
                if (!weight.isFinite() || weight !in TasteRule.MIN_WEIGHT..TasteRule.MAX_WEIGHT) {
                    throw BackupValidationException("Invalid taste_rules.weight in backup database: $weight")
                }
                if (stmt.getColumnType(8) != SQLITE_DATA_INTEGER || stmt.getLong(8) !in 0L..1L) {
                    throw BackupValidationException("Invalid taste_rules.is_active in backup database")
                }
                if (stmt.getColumnType(9) != SQLITE_DATA_INTEGER || stmt.getLong(9) < 0L) {
                    throw BackupValidationException("Invalid taste_rules.created_at_epoch_ms in backup database")
                }
                if (stmt.getColumnType(10) != SQLITE_DATA_INTEGER || stmt.getLong(10) < 0L) {
                    throw BackupValidationException("Invalid taste_rules.updated_at_epoch_ms in backup database")
                }
            }
        }
    }

    private fun validateAgentBriefingsTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "agent_briefings")
        val required = setOf(
            "id", "type", "status", "title", "summary", "action_label", "target_date_iso",
            "target_garment_ids_json", "diff_mutations_json", "score_impact",
            "created_at_epoch_ms", "updated_at_epoch_ms", "expires_at_epoch_ms",
        )
        if (!columns.containsAll(required)) {
            throw BackupValidationException("Backup agent_briefings table is missing required columns")
        }
        connection.prepare(
            "SELECT id, type, status, title, summary, action_label, target_date_iso, " +
                "target_garment_ids_json, diff_mutations_json, score_impact, " +
                "created_at_epoch_ms, updated_at_epoch_ms, expires_at_epoch_ms FROM agent_briefings",
        ).use { stmt ->
            while (stmt.step()) {
                for (idx in listOf(0, 1, 2, 3, 4, 7, 8, 10, 11)) {
                    if (stmt.isNull(idx)) {
                        throw BackupValidationException("NULL agent_briefings required column at index $idx")
                    }
                }
                for (textIdx in listOf(0, 1, 2, 3, 4, 7, 8)) {
                    if (stmt.getColumnType(textIdx) != SQLITE_DATA_TEXT) {
                        throw BackupValidationException("Invalid agent_briefings text column type at index $textIdx")
                    }
                }
                if (stmt.getText(0).isBlank() || stmt.getText(3).isBlank() || stmt.getText(4).isBlank()) {
                    throw BackupValidationException("Blank agent_briefings id, title, or summary in backup database")
                }
                parseEnumOrThrow<AgentBriefingType>(stmt.getText(1), "agent_briefings.type")
                parseEnumOrThrow<AgentBriefingStatus>(stmt.getText(2), "agent_briefings.status")
                if (!stmt.isNull(5)) {
                    if (stmt.getColumnType(5) != SQLITE_DATA_TEXT || stmt.getText(5).isBlank()) {
                        throw BackupValidationException("Invalid agent_briefings.action_label in backup database")
                    }
                }
                if (!stmt.isNull(6)) {
                    if (stmt.getColumnType(6) != SQLITE_DATA_TEXT || !ISO_DATE_REGEX.matches(stmt.getText(6))) {
                        throw BackupValidationException("Invalid agent_briefings.target_date_iso in backup database")
                    }
                }
                try {
                    val targetIds = strictJson.decodeFromString<List<String>>(stmt.getText(7))
                    if (targetIds.any { it.isBlank() }) {
                        throw BackupValidationException("Blank garment id in agent_briefings.target_garment_ids_json")
                    }
                } catch (e: BackupValidationException) {
                    throw e
                } catch (e: Exception) {
                    throw BackupValidationException("Invalid agent_briefings.target_garment_ids_json", e)
                }
                try {
                    val mutations = strictJson.decodeFromString<List<AgentDiffMutationRecord>>(stmt.getText(8))
                    for (mutation in mutations) {
                        mutation.toDomain()
                    }
                } catch (e: BackupValidationException) {
                    throw e
                } catch (e: Exception) {
                    throw BackupValidationException("Invalid agent_briefings.diff_mutations_json", e)
                }
                if (!stmt.isNull(9)) {
                    val scoreColType = stmt.getColumnType(9)
                    if (scoreColType != SQLITE_DATA_FLOAT && scoreColType != SQLITE_DATA_INTEGER) {
                        throw BackupValidationException("Invalid agent_briefings.score_impact column type")
                    }
                    if (!stmt.getDouble(9).isFinite()) {
                        throw BackupValidationException("Non-finite agent_briefings.score_impact in backup database")
                    }
                }
                if (stmt.getColumnType(10) != SQLITE_DATA_INTEGER || stmt.getLong(10) < 0L) {
                    throw BackupValidationException("Invalid agent_briefings.created_at_epoch_ms in backup database")
                }
                if (stmt.getColumnType(11) != SQLITE_DATA_INTEGER || stmt.getLong(11) < 0L) {
                    throw BackupValidationException("Invalid agent_briefings.updated_at_epoch_ms in backup database")
                }
                if (!stmt.isNull(12)) {
                    if (stmt.getColumnType(12) != SQLITE_DATA_INTEGER || stmt.getLong(12) < 0L) {
                        throw BackupValidationException("Invalid agent_briefings.expires_at_epoch_ms in backup database")
                    }
                }
            }
        }
    }

    private fun validateTupleColumns(
        tableName: String,
        topId: String?,
        bottomId: String?,
        onePieceId: String?,
        footwearId: String?,
        accessoryIdsJson: String?,
    ) {
        if (footwearId.isNullOrBlank()) {
            throw BackupValidationException("Invalid $tableName.footwear_id in backup database")
        }
        val hasStandard = onePieceId == null && !topId.isNullOrBlank() && !bottomId.isNullOrBlank()
        val hasOnePiece = !onePieceId.isNullOrBlank() && topId == null && bottomId == null
        if (!hasStandard && !hasOnePiece) {
            throw BackupValidationException("Invalid $tableName XOR slot combination in backup database")
        }
        if (accessoryIdsJson == null) {
            throw BackupValidationException("NULL $tableName.accessory_ids_json in backup database")
        }
        try {
            val accIds = strictJson.decodeFromString<List<String>>(accessoryIdsJson)
            if (accIds.any { it.isBlank() }) {
                throw BackupValidationException("Blank accessory id in $tableName.accessory_ids_json")
            }
        } catch (e: BackupValidationException) {
            throw e
        } catch (e: Exception) {
            throw BackupValidationException("Invalid $tableName.accessory_ids_json in backup database", e)
        }
    }

    private inline fun <reified E : Enum<E>> parseEnumOrThrow(raw: String, field: String): E =
        try {
            enumValueOf<E>(raw)
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException("Invalid enum value '$raw' for $field in backup database", e)
        }

    private fun validateUserTasteModelTable(connection: SQLiteConnection) {
        val columns = readTableColumns(connection, "user_taste_model")
        val requiredColumns = setOf("id", "theta_blob", "cov_inv_blob", "update_count", "updated_at")
        if (!columns.containsAll(requiredColumns)) {
            throw BackupValidationException("Backup user_taste_model table is missing required columns")
        }

        connection.prepare(
            "SELECT id, theta_blob, cov_inv_blob, update_count, updated_at FROM user_taste_model",
        ).use { stmt ->
            while (stmt.step()) {
                if (stmt.isNull(0) || stmt.isNull(1) || stmt.isNull(2) || stmt.isNull(3) || stmt.isNull(4)) {
                    throw BackupValidationException("NULL user_taste_model field in backup database")
                }
                if (stmt.getColumnType(0) != SQLITE_DATA_INTEGER ||
                    stmt.getColumnType(1) != SQLITE_DATA_BLOB ||
                    stmt.getColumnType(2) != SQLITE_DATA_BLOB ||
                    stmt.getColumnType(3) != SQLITE_DATA_INTEGER ||
                    stmt.getColumnType(4) != SQLITE_DATA_INTEGER
                ) {
                    throw BackupValidationException("Invalid user_taste_model column type in backup database")
                }
                val id = stmt.getLong(0)
                if (id != UserTasteModelEntity.SINGLETON_ID.toLong()) {
                    throw BackupValidationException("Invalid user_taste_model id in backup database: $id")
                }
                val updateCount = stmt.getLong(3)
                if (updateCount < 0L || updateCount > Int.MAX_VALUE.toLong()) {
                    throw BackupValidationException("Invalid user_taste_model update_count in backup database: $updateCount")
                }
                val thetaBlob = stmt.getBlob(1)
                val covInvBlob = stmt.getBlob(2)
                try {
                    TasteModelBlobCodec.decodeWeights(thetaBlob)
                    TasteModelBlobCodec.decodeCovInv(covInvBlob)
                } catch (e: IllegalArgumentException) {
                    throw BackupValidationException("Malformed user_taste_model blob in backup database", e)
                }
            }
        }
    }

    private fun readTableColumns(connection: SQLiteConnection, tableName: String): Set<String> {
        val columns = HashSet<String>()
        connection.prepare("PRAGMA table_info($tableName)").use { stmt ->
            while (stmt.step()) {
                if (!stmt.isNull(1)) {
                    columns.add(stmt.getText(1))
                }
            }
        }
        return columns
    }

    private suspend fun performAtomicSwap(
        stagedDbFile: File,
        stagedCutouts: Map<String, File>,
        stagedWishlist: Map<String, File>,
    ) {
        databaseManager.withExclusiveDatabaseReset {
            val rollbackDir = File(storagePaths.restoreStagingRoot, "rollback_${UUID.randomUUID()}")
                .apply { mkdirs() }
            val liveDb = storagePaths.databaseFile
            val liveCutoutsDir = storagePaths.cutoutsDir
            val liveWishlistDir = storagePaths.wishlistDir
            val rollbackDb = File(rollbackDir, liveDb.name)
            val rollbackCutoutsDir = File(rollbackDir, "cutouts").apply { mkdirs() }
            val rollbackWishlistDir = File(rollbackDir, "wishlist").apply { mkdirs() }

            try {
                if (liveDb.exists()) {
                    copyFile(liveDb, rollbackDb)
                }
                for (existingCutout in collectValidWebpFiles(liveCutoutsDir, isWishlist = false)) {
                    copyFile(existingCutout, File(rollbackCutoutsDir, existingCutout.name))
                }
                for (existingWish in collectValidWebpFiles(liveWishlistDir, isWishlist = true)) {
                    copyFile(existingWish, File(rollbackWishlistDir, existingWish.name))
                }

                deleteWalSiblings(liveDb)
                copyFile(stagedDbFile, liveDb)

                replaceDirectoryFiles(
                    liveDir = liveCutoutsDir,
                    stagedFiles = stagedCutouts,
                    resolver = { dir, name -> CutoutPathValidator.resolveCutoutFile(dir, name) },
                )
                replaceDirectoryFiles(
                    liveDir = liveWishlistDir,
                    stagedFiles = stagedWishlist,
                    resolver = { dir, name -> CutoutPathValidator.resolveWishlistFile(dir, name) },
                )
            } catch (swapError: Throwable) {
                runCatching {
                    deleteWalSiblings(liveDb)
                    if (rollbackDb.exists()) {
                        copyFile(rollbackDb, liveDb)
                    } else {
                        liveDb.delete()
                    }
                    restoreDirectoryFiles(
                        liveDir = liveCutoutsDir,
                        rollbackDir = rollbackCutoutsDir,
                        resolver = { dir, name -> CutoutPathValidator.resolveCutoutFile(dir, name) },
                    )
                    restoreDirectoryFiles(
                        liveDir = liveWishlistDir,
                        rollbackDir = rollbackWishlistDir,
                        resolver = { dir, name -> CutoutPathValidator.resolveWishlistFile(dir, name) },
                    )
                }
                throw swapError
            } finally {
                rollbackDir.deleteRecursively()
            }
        }
    }

    private fun replaceDirectoryFiles(
        liveDir: File,
        stagedFiles: Map<String, File>,
        resolver: (File, String) -> File,
    ) {
        liveDir.mkdirs()
        for (existingFile in liveDir.listFiles().orEmpty()) {
            if (existingFile.isFile) {
                existingFile.delete()
            }
        }
        for ((name, stagedFile) in stagedFiles) {
            val dest = resolver(liveDir, name)
            copyFile(stagedFile, dest)
        }
    }

    private fun restoreDirectoryFiles(
        liveDir: File,
        rollbackDir: File,
        resolver: (File, String) -> File,
    ) {
        for (existingFile in liveDir.listFiles().orEmpty()) {
            if (existingFile.isFile) existingFile.delete()
        }
        for (prevFile in rollbackDir.listFiles().orEmpty()) {
            if (prevFile.isFile) {
                val dest = resolver(liveDir, prevFile.name)
                copyFile(prevFile, dest)
            }
        }
    }

    private fun deleteWalSiblings(dbFile: File) {
        val parent = dbFile.parentFile ?: return
        val name = dbFile.name
        File(parent, "$name-wal").delete()
        File(parent, "$name-shm").delete()
        File(parent, "$name-journal").delete()
    }

    private fun collectValidWebpFiles(dir: File, isWishlist: Boolean): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            .orEmpty()
            .filter { file ->
                file.isFile &&
                    CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(file.name) &&
                    runCatching {
                        if (isWishlist) {
                            CutoutPathValidator.resolveWishlistFile(dir, file.name)
                        } else {
                            CutoutPathValidator.resolveCutoutFile(dir, file.name)
                        }
                    }.isSuccess
            }
            .sortedBy { it.name }
    }

    private fun verifySha256(file: File, expectedHex: String, failureMessage: String) {
        val actualBytes = sha256Hex(file).toByteArray(Charsets.US_ASCII)
        val expectedBytes = expectedHex.toByteArray(Charsets.US_ASCII)
        if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
            throw BackupValidationException(failureMessage)
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun copyFile(source: File, target: File) {
        target.parentFile?.mkdirs()
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(IO_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.fd.sync()
            }
        }
    }

    private fun writeFileToStream(source: File, out: OutputStream) {
        val buffer = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(source).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        }
    }

    companion object {
        const val MANIFEST_ENTRY = "manifest.json"
        const val DB_ENTRY = "database/fitfolio.db"
        const val CUTOUTS_PREFIX = "cutouts/"
        const val WISHLIST_PREFIX = "wishlist/"
        private const val IO_BUFFER_SIZE = 8192
        private const val MAX_APP_VERSION_LENGTH = 64
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
        private val ISO_DATE_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")
        private val SQLITE_HEADER_BYTES = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
