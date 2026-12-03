package com.fitfolio.core.database.backup

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLiteConnection
import com.fitfolio.core.database.FitFolioDatabase
import com.fitfolio.core.database.FitFolioDatabaseManager
import com.fitfolio.core.database.entity.UserTasteModelEntity
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.MannequinAnchorOffset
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
 * - Stages inside private `cacheDir`, never overwriting live DB/cutouts directly.
 * - Strict Zip-Slip containment (`canonicalPath` prefix check) + path whitelist
 *   (`manifest.json`, `database/fitfolio.db`, `cutouts/<safe>.webp`), rejecting `\`, `/`, `..`, NUL, and duplicates.
 * - Counts actual streaming decompressed bytes (ignores untrusted `ZipEntry.size`) against zip-bomb limits.
 * - Strict `manifest.json` schema (`<= 1 MB`, `ignoreUnknownKeys = false`) + SHA-256 verification.
 * - Verifies SQLite magic header, `PRAGMA integrity_check`, required tables, `item_pair_graph` key ordering,
 *   and second-order `garments.image_cutout_path` containment before closing Room DB and performing an atomic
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
                val cutoutFiles = collectValidCutouts(storagePaths.cutoutsDir)
                val cutoutChecksums = LinkedHashMap<String, String>(cutoutFiles.size)
                for (file in cutoutFiles) {
                    cutoutChecksums[file.name] = sha256Hex(file)
                }

                val manifest = BackupManifest(
                    schemaVersion = FitFolioDatabase.SCHEMA_VERSION,
                    appVersion = appVersion.ifBlank { "1.0.0" }.take(MAX_APP_VERSION_LENGTH),
                    createdAtEpochMs = nowEpochMs,
                    dbSha256 = dbSha256,
                    cutoutChecksums = cutoutChecksums,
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

                    zipOut.finish()
                    zipOut.flush()
                }

                BackupExportResult(
                    manifest = manifest,
                    cutoutCount = cutoutFiles.size,
                    dbBytes = snapshotDbFile.length(),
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
                )

                verifySha256(staged.dbFile, manifest.dbSha256, "database checksum mismatch")
                for ((name, file) in staged.cutoutFiles) {
                    val expectedSha = manifest.cutoutChecksums[name]
                        ?: throw BackupValidationException("Unexpected cutout missing from manifest")
                    verifySha256(file, expectedSha, "cutout checksum mismatch")
                }

                verifySqliteMagicHeader(staged.dbFile)
                verifyStagedDatabase(staged.dbFile)

                performAtomicSwap(staged.dbFile, staged.cutoutFiles)

                BackupRestoreResult(
                    manifest = manifest,
                    restoredCutouts = staged.cutoutFiles.size,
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
        if (manifest.cutoutChecksums.size > limits.maxEntries) {
            throw BackupValidationException("Too many cutouts listed in backup manifest")
        }
        for ((cutoutName, sha) in manifest.cutoutChecksums) {
            if (!CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(cutoutName)) {
                throw BackupSecurityException("Unsafe cutout filename in backup manifest")
            }
            if (!SHA256_HEX_REGEX.matches(sha)) {
                throw BackupValidationException("Invalid cutout SHA-256 format in backup manifest")
            }
        }
        if (manifest.cutoutChecksums.keys != extractedCutouts) {
            throw BackupValidationException("Manifest cutout list does not match archive contents")
        }
        return manifest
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
            val requiredTables = if (userVersion >= 2L) {
                FitFolioDatabase.REQUIRED_TABLES
            } else {
                FitFolioDatabase.V1_REQUIRED_TABLES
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
            validateOutfitLogRatings(connection, userVersion)
            if ("user_taste_model" in presentTables) {
                validateUserTasteModelTable(connection)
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

    private fun validateOutfitLogRatings(connection: SQLiteConnection, userVersion: Long) {
        val columns = readTableColumns(connection, "outfit_logs")
        if (userVersion >= 2L && "rating_value" !in columns) {
            throw BackupValidationException("Backup v$userVersion outfit_logs missing rating_value column")
        }
        if ("rating_value" !in columns) return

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
    ) {
        databaseManager.withExclusiveDatabaseReset {
            val rollbackDir = File(storagePaths.restoreStagingRoot, "rollback_${UUID.randomUUID()}")
                .apply { mkdirs() }
            val liveDb = storagePaths.databaseFile
            val liveCutoutsDir = storagePaths.cutoutsDir
            val rollbackDb = File(rollbackDir, liveDb.name)
            val rollbackCutoutsDir = File(rollbackDir, "cutouts").apply { mkdirs() }

            try {
                if (liveDb.exists()) {
                    copyFile(liveDb, rollbackDb)
                }
                for (existingCutout in collectValidCutouts(liveCutoutsDir)) {
                    copyFile(existingCutout, File(rollbackCutoutsDir, existingCutout.name))
                }

                deleteWalSiblings(liveDb)
                copyFile(stagedDbFile, liveDb)

                liveCutoutsDir.mkdirs()
                for (existingFile in liveCutoutsDir.listFiles().orEmpty()) {
                    if (existingFile.isFile) {
                        existingFile.delete()
                    }
                }
                for ((name, stagedFile) in stagedCutouts) {
                    val dest = CutoutPathValidator.resolveCutoutFile(liveCutoutsDir, name)
                    copyFile(stagedFile, dest)
                }
            } catch (swapError: Throwable) {
                runCatching {
                    deleteWalSiblings(liveDb)
                    if (rollbackDb.exists()) {
                        copyFile(rollbackDb, liveDb)
                    } else {
                        liveDb.delete()
                    }
                    for (existingFile in liveCutoutsDir.listFiles().orEmpty()) {
                        if (existingFile.isFile) existingFile.delete()
                    }
                    for (prevCutout in rollbackCutoutsDir.listFiles().orEmpty()) {
                        if (prevCutout.isFile) {
                            val dest = CutoutPathValidator.resolveCutoutFile(liveCutoutsDir, prevCutout.name)
                            copyFile(prevCutout, dest)
                        }
                    }
                }
                throw swapError
            } finally {
                rollbackDir.deleteRecursively()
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

    private fun collectValidCutouts(cutoutsDir: File): List<File> {
        if (!cutoutsDir.exists() || !cutoutsDir.isDirectory) return emptyList()
        return cutoutsDir.listFiles()
            .orEmpty()
            .filter { file ->
                file.isFile &&
                    CutoutPathValidator.SAFE_CUTOUT_FILENAME_REGEX.matches(file.name) &&
                    runCatching {
                        CutoutPathValidator.resolveCutoutFile(cutoutsDir, file.name)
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
        private const val IO_BUFFER_SIZE = 8192
        private const val MAX_APP_VERSION_LENGTH = 64
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
        private val SQLITE_HEADER_BYTES = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
