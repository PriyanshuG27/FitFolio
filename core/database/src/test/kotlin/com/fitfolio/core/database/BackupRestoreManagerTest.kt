package com.fitfolio.core.database

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.backup.BackupLimits
import com.fitfolio.core.database.backup.BackupManifest
import com.fitfolio.core.database.backup.BackupRestoreManager
import com.fitfolio.core.database.backup.BackupSecurityException
import com.fitfolio.core.database.backup.BackupValidationException
import com.fitfolio.core.database.repository.RoomWardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.database.util.TasteModelBlobCodec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.StoreWishlistItem
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupRestoreManagerTest {

    private lateinit var context: Context
    private lateinit var tempCacheDir: File
    private lateinit var storagePaths: StoragePaths
    private lateinit var dbManager: FitFolioDatabaseManager
    private lateinit var repository: RoomWardrobeRepository
    private lateinit var backupManager: BackupRestoreManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempCacheDir = Files.createTempDirectory("ffbr").toFile()
        storagePaths = StoragePaths.fromContext(context, databaseName = "test_backup.db")
            .copy(cacheDir = tempCacheDir)
            .apply { ensureDirectories() }
        dbManager = FitFolioDatabaseManager(
            storagePaths = storagePaths,
            databaseFactory = {
                Room.databaseBuilder(
                    context,
                    FitFolioDatabase::class.java,
                    storagePaths.databaseName,
                )
                    .addMigrations(
                        FitFolioDatabase.MIGRATION_1_2,
                        FitFolioDatabase.MIGRATION_2_3,
                        FitFolioDatabase.MIGRATION_3_4,
                        FitFolioDatabase.MIGRATION_4_5,
                        FitFolioDatabase.MIGRATION_5_6,
                    )
                    .setDriver(BundledSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()
            },
            sqliteDriver = BundledSQLiteDriver(),
        )
        repository = RoomWardrobeRepository(dbManager, clockMs = { 50_000L })
        backupManager = BackupRestoreManager(dbManager)
    }

    @After
    fun tearDown() {
        dbManager.close()
        tempCacheDir.deleteRecursively()
    }

    private fun testGarment(
        id: String,
        name: String,
        slot: GarmentSlot,
        cutoutPath: String = "$id.webp",
    ): Garment = Garment(
        id = id,
        name = name,
        slot = slot,
        subCategory = "Test",
        primaryColor = ColorBucket.BLACK,
        lightnessTier = LightnessTier.DARK,
        formality = 3,
        fit = GarmentFit.REGULAR,
        pattern = GarmentPattern.SOLID,
        fabric = FabricClass.COTTON_KNIT,
        warmth = WarmthTier.MID,
        occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
        imageCutoutPath = cutoutPath,
        stockCount = 2,
        wearLimit = 1,
        createdAtEpochMs = 1_000L,
    )

    private suspend fun seedPopulatedState(): Pair<ByteArray, ByteArray> {
        val cutoutBytes1 = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x01, 0x02, 0x03)
        val cutoutBytes2 = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x04, 0x05, 0x06)
        File(storagePaths.cutoutsDir, "g1.webp").writeBytes(cutoutBytes1)
        File(storagePaths.cutoutsDir, "g2.webp").writeBytes(cutoutBytes2)

        val emb = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.1f })
        repository.upsertGarment(testGarment("g1", "Black Tee", GarmentSlot.TOP, "g1.webp"), emb)
        repository.upsertGarment(testGarment("g2", "Korean Pants", GarmentSlot.BOTTOM, "g2.webp"))
        repository.upsertGarment(testGarment("g3", "White Sneakers", GarmentSlot.FOOTWEAR, ""))

        repository.recordWoreThis("g1", "g2", "g3", lane = OccasionLane.COLLEGE, nowEpochMs = 10_000L)
        repository.recordNeverPair("g2", "g3", nowEpochMs = 11_000L)
        repository.upsertColorProfiles(listOf(UserColorProfile(ColorBucket.OLIVE, 0.6, ColorProfileSource.USER_OVERRIDE)))
        repository.saveWeather(WeatherContext(tempC = 19.0, precipProb = 15.0, humidity = 50.0, fetchedAtEpochMs = 12_000L))
        repository.saveTripPack(TripPack("trip1", "Conference", 3, 20.0, listOf("g1", "g2", "g3"), 13_000L))

        val zipOut = ByteArrayOutputStream()
        val exportResult = backupManager.exportBackup(zipOut, appVersion = "1.0.0", nowEpochMs = 20_000L)
        assertEquals(2, exportResult.cutoutCount)
        assertTrue(exportResult.dbBytes > 0)
        return zipOut.toByteArray() to cutoutBytes1
    }

    @Test
    fun `zipBackupRestoreRoundTrip`() = runBlocking {
        val (zipBytes, cutoutBytes1) = seedPopulatedState()

        // Mutate live database & cutouts before restoring
        repository.deleteGarment("g1")
        repository.deleteGarment("g2")
        File(storagePaths.cutoutsDir, "stale_orphan.webp").writeBytes(byteArrayOf(9, 9, 9))
        assertEquals(1, repository.getAllGarments(50_000L).size)

        val genBefore = dbManager.generation.value
        val restoreResult = backupManager.restoreBackup(ByteArrayInputStream(zipBytes))
        assertEquals(2, restoreResult.restoredCutouts)
        assertEquals(genBefore + 1L, dbManager.generation.value)

        // Reactive observation + direct queries reflect restored state
        val garments = repository.observeGarments().first()
        assertEquals(3, garments.size)
        assertNotNullEmbeddingAndData(cutoutBytes1)
        assertFalse(File(storagePaths.cutoutsDir, "stale_orphan.webp").exists())
        assertTrue(File(storagePaths.cutoutsDir, "g1.webp").exists())
        assertTrue(File(storagePaths.cutoutsDir, "g2.webp").exists())
        assertTrue(repository.getPairEdge("g2", "g3")!!.vetoed)
        assertEquals(1, repository.getTotalWoreCount())
        assertEquals(1, repository.getColorProfiles().size)
        assertEquals(19.0, repository.getWeather()!!.tempC, 1e-6)
        assertEquals(listOf("g1", "g2", "g3"), repository.getTripPack("trip1")!!.garmentIds)
        assertTrue(storagePaths.restoreStagingRoot.listFiles().isNullOrEmpty())
    }

    private fun notNullOrFail(bytes: ByteArray?): ByteArray {
        org.junit.Assert.assertNotNull("Missing restored embedding", bytes)
        return bytes!!
    }

    private suspend fun assertNotNullEmbeddingAndData(expectedCutout1: ByteArray) {
        val emb = notNullOrFail(repository.getGarmentEmbedding("g1")?.vectorFp16)
        assertEquals(Float16Codec.EMBEDDING_BYTE_SIZE, emb.size)
        assertArrayEquals(expectedCutout1, File(storagePaths.cutoutsDir, "g1.webp").readBytes())
    }

    @Test
    fun `zipSlipAndBombRejected`() = runBlocking {
        val (validZip, expectedCutout1) = seedPopulatedState()
        val entries = readZipEntries(validZip)

        // 1. Zip-Slip ../ traversal
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("../../evil.txt" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("cutouts/../../evil.webp" to "pwn".toByteArray())),
            expectedCutout1,
        )

        // 2. Backslash traversal & non-whitelisted paths
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("cutouts\\..\\..\\evil.webp" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("/etc/passwd" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("cutouts/nested/g1.webp" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("cutouts/g1.png" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("extra_payload.txt" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries + ("cutouts/g\u00001.webp" to "pwn".toByteArray())),
            expectedCutout1,
        )
        assertRejects<BackupSecurityException>(
            buildZip(entries.toList() + ("cutouts/G1.webp" to expectedCutout1)),
            expectedCutout1,
        )

        // 3. > 1 MB manifest rejection under default limits
        val hugeManifest = ("{\"schemaVersion\":1,\"appVersion\":\"1.0.0\",\"createdAtEpochMs\":1," +
            "\"dbSha256\":\"${"0".repeat(64)}\",\"cutoutChecksums\":{},\"pad\":\"" +
            "a".repeat(BackupLimits.DEFAULT_MAX_MANIFEST_BYTES.toInt() + 128) + "\"}").toByteArray()
        assertRejects<BackupSecurityException>(
            buildZip(listOf("manifest.json" to hugeManifest, "database/fitfolio.db" to entries.getValue("database/fitfolio.db"))),
            expectedCutout1,
        )

        // 4. Zip-bomb stream limits (forging small ZipEntry.size while streaming more bytes than allowed)
        val tightBackupManager = BackupRestoreManager(
            databaseManager = dbManager,
            limits = BackupLimits(
                maxEntries = 5,
                maxManifestBytes = 4_096L,
                maxDbBytes = 256_000L,
                maxCutoutBytes = 256L,
                maxTotalUncompressedBytes = 256_000L,
            ),
        )
        val bombPayload = ByteArray(1_024) { 0x41 }
        val bombZip = buildZipWithForgedSize(
            listOf(
                Triple("manifest.json", entries.getValue("manifest.json"), 10L),
                Triple("database/fitfolio.db", entries.getValue("database/fitfolio.db"), 10L),
                Triple("cutouts/g1.webp", bombPayload, 5L),
            ),
        )
        try {
            tightBackupManager.restoreBackup(ByteArrayInputStream(bombZip))
            fail("Expected zip-bomb BackupSecurityException")
        } catch (_: BackupSecurityException) {
            // expected
        }
        assertLiveStateIntact(expectedCutout1)

        // Exceeding maxEntries
        val tooManyEntries = (1..4).map { "cutouts/extra_$it.webp" to byteArrayOf(1, 2) }
        try {
            tightBackupManager.restoreBackup(
                ByteArrayInputStream(buildZip(entries.toList() + tooManyEntries)),
            )
            fail("Expected maxEntries BackupSecurityException")
        } catch (_: BackupSecurityException) {
            // expected
        }
        assertLiveStateIntact(expectedCutout1)
    }

    @Test
    fun `tamperAndSqlRejected`() = runBlocking {
        val (validZip, expectedCutout1) = seedPopulatedState()
        val entries = readZipEntries(validZip)

        // 1. Tamper DB bytes without updating manifest SHA-256
        val tamperedDb = entries.getValue("database/fitfolio.db").copyOf().also { it[it.size - 1] = (it.last().toInt() xor 0xFF).toByte() }
        assertRejects<BackupValidationException>(
            buildZip(entries + ("database/fitfolio.db" to tamperedDb)),
            expectedCutout1,
        )

        // 2. Tamper cutout bytes
        assertRejects<BackupValidationException>(
            buildZip(entries + ("cutouts/g1.webp" to byteArrayOf(0x01, 0x02, 0x03))),
            expectedCutout1,
        )

        // 3. Unknown JSON property in manifest
        val unknownFieldManifest = entries.getValue("manifest.json").toString(Charsets.UTF_8)
            .dropLast(1) + ",\"unexpected\":true}"
        assertRejects<BackupValidationException>(
            buildZip(entries + ("manifest.json" to unknownFieldManifest.toByteArray())),
            expectedCutout1,
        )

        // 4. Invalid SQLite magic header WITH valid matching SHA-256
        val fakeDb = "NOT_A_SQLITE_DATABASE_HEADER_AT_ALL".toByteArray()
        val fakeManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_000L,
                dbSha256 = sha256Hex(fakeDb),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to fakeManifest, "database/fitfolio.db" to fakeDb)),
            expectedCutout1,
        )

        // 5. Second-order traversal inside SQLite DB WITH valid matching SHA-256
        val poisonedDbBytes = createPoisonedSqliteCopy(
            sourceDb = storagePaths.databaseFile,
            sql = "UPDATE garments SET image_cutout_path = '../../evil.webp' WHERE id = 'g1'",
        )
        val poisonedManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_000L,
                dbSha256 = sha256Hex(poisonedDbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<IllegalArgumentException>(
            buildZip(listOf("manifest.json" to poisonedManifest, "database/fitfolio.db" to poisonedDbBytes)),
            expectedCutout1,
        )

        // 6. Non-canonical item_pair_graph key inside SQLite DB WITH valid SHA-256
        val nonCanonicalDbBytes = createPoisonedSqliteCopy(
            sourceDb = storagePaths.databaseFile,
            sql = "INSERT INTO item_pair_graph (item_a_id, item_b_id, affinity_score, pair_wear_count, vetoed, updated_at) VALUES ('z_bad', 'a_bad', 0.0, 0, 0, 1)",
        )
        val nonCanonicalManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_000L,
                dbSha256 = sha256Hex(nonCanonicalDbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to nonCanonicalManifest, "database/fitfolio.db" to nonCanonicalDbBytes)),
            expectedCutout1,
        )

        // 7. Malicious SQLite trigger inside staged DB WITH valid matching SHA-256
        val triggerDbBytes = createPoisonedSqliteCopy(
            sourceDb = storagePaths.databaseFile,
            sql = "CREATE TRIGGER evil_trig AFTER INSERT ON garments BEGIN SELECT 1; END",
        )
        val triggerManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_000L,
                dbSha256 = sha256Hex(triggerDbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<BackupSecurityException>(
            buildZip(listOf("manifest.json" to triggerManifest, "database/fitfolio.db" to triggerDbBytes)),
            expectedCutout1,
        )

        // 8. Mismatched PRAGMA user_version inside staged DB WITH valid matching SHA-256
        val badVersionDbBytes = createPoisonedSqliteCopy(
            sourceDb = storagePaths.databaseFile,
            sql = "PRAGMA user_version = 99",
        )
        val badVersionManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "1.0.0",
                createdAtEpochMs = 1_000L,
                dbSha256 = sha256Hex(badVersionDbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to badVersionManifest, "database/fitfolio.db" to badVersionDbBytes)),
            expectedCutout1,
        )
    }

    /**
     * Verifies v2 ZIP backup/restore round-trips user_taste_model and outfit_logs.rating_value,
     * and legacy v1 ZIP backups restore cleanly and upgrade via MIGRATION_1_2 on open.
     */
    @Test
    fun v2AndLegacyV1Backup() = runBlocking {
        val (baseZipBytes, cutoutBytes1) = seedPopulatedState()
        assertTrue(baseZipBytes.isNotEmpty())

        val baseState = UserTasteModelState.initial()
        val trainedState = UserTasteModelState(
            weights = baseState.weights.copyOf().apply {
                this[0] = 0.75f
                this[47] = -0.42f
            },
            covInv = baseState.covInv.copyOf().apply {
                this[0] = 0.65f
                this[48 * 47 + 47] = 0.88f
            },
            updateCount = 7,
        )
        repository.recordOutfitRating(
            topId = "g1",
            bottomId = "g2",
            footwearId = "g3",
            lane = OccasionLane.DATE,
            tempC = 19.0,
            ratingValue = OutfitRatingLevel.LOVE.reward,
            updatedTasteModel = trainedState,
            ruleScore = 91.0,
            nowEpochMs = 25_000L,
        )

        val v2ZipOut = ByteArrayOutputStream()
        val v2Export = backupManager.exportBackup(v2ZipOut, appVersion = "2.0.0", nowEpochMs = 30_000L)
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, v2Export.manifest.schemaVersion)
        val v2ZipBytes = v2ZipOut.toByteArray()

        // Mutate live taste state & garments before restoring v2/v3 backup
        repository.saveUserTasteModel(UserTasteModelState.initial().copy(updateCount = 99))
        repository.deleteGarment("g1")

        val v2Restore = backupManager.restoreBackup(ByteArrayInputStream(v2ZipBytes))
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, v2Restore.manifest.schemaVersion)
        assertEquals(trainedState, repository.getUserTasteModel())
        assertEquals(trainedState, repository.observeUserTasteModel().first())

        val restoredLogs = repository.observeRecentLogs(10).first()
        val ratedLog = restoredLogs.first { it.action == OutfitAction.RATED }
        assertEquals(OutfitRatingLevel.LOVE.reward, ratedLog.ratingValue!!, 1e-6)
        assertEquals(91.0, ratedLog.ruleScore!!, 1e-6)
        assertArrayEquals(cutoutBytes1, File(storagePaths.cutoutsDir, "g1.webp").readBytes())

        // Legacy v1 backup (schemaVersion = 1, PRAGMA user_version = 1, no user_taste_model / rating_value)
        val v1TempDb = File(storagePaths.cacheDir, "v1_${System.nanoTime()}.db")
        try {
            FitFolioDatabaseMigrationTest.createSeededV1DatabaseFile(v1TempDb)
            val v1DbBytes = v1TempDb.readBytes()
            val v1Manifest = Json.encodeToString(
                BackupManifest(
                    schemaVersion = 1,
                    appVersion = "1.0.0",
                    createdAtEpochMs = 10_000L,
                    dbSha256 = sha256Hex(v1DbBytes),
                    cutoutChecksums = emptyMap(),
                ),
            ).toByteArray()
            val v1Zip = buildZip(listOf("manifest.json" to v1Manifest, "database/fitfolio.db" to v1DbBytes))

            val v1Restore = backupManager.restoreBackup(ByteArrayInputStream(v1Zip))
            assertEquals(1, v1Restore.manifest.schemaVersion)

            // Opening after restore upgrades v1 -> v2 via MIGRATION_1_2 cleanly
            assertEquals(setOf("t1", "b1", "s1"), repository.getAllGarments(2_000L).map { it.id }.toSet())
            val v1Log = repository.observeRecentLogs(10).first().single()
            assertNull(v1Log.ratingValue)
            assertNull(repository.getUserTasteModel())

            repository.saveUserTasteModel(trainedState)
            assertEquals(trainedState, repository.getUserTasteModel())
        } finally {
            v1TempDb.delete()
        }
    }

    /**
     * Verifies BackupRestoreManager rejects tampered/malformed user_taste_model blobs,
     * non-singleton ids, negative update counts, out-of-range/non-finite rating values,
     * and v2 archives missing user_taste_model without mutating live state.
     */
    @Test
    fun badTasteAndRatings() = runBlocking {
        val (_, expectedCutout1) = seedPopulatedState()
        val validState = UserTasteModelState.initial().copy(updateCount = 3)
        repository.recordOutfitRating(
            topId = "g1",
            bottomId = "g2",
            footwearId = "g3",
            lane = OccasionLane.COLLEGE,
            ratingValue = OutfitRatingLevel.GOOD.reward,
            updatedTasteModel = validState,
            nowEpochMs = 26_000L,
        )

        fun buildManifestForDb(dbBytes: ByteArray): ByteArray = Json.encodeToString(
            BackupManifest(
                schemaVersion = 2,
                appVersion = "2.0.0",
                createdAtEpochMs = 30_000L,
                dbSha256 = sha256Hex(dbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()

        // 1. Short theta_blob (< 192 bytes)
        val shortThetaDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE user_taste_model SET theta_blob = zeroblob(16) WHERE id = 1")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(shortThetaDb), "database/fitfolio.db" to shortThetaDb)),
            expectedCutout1,
        )

        // 2. Short cov_inv_blob (< 9216 bytes)
        val shortCovDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE user_taste_model SET cov_inv_blob = zeroblob(128) WHERE id = 1")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(shortCovDb), "database/fitfolio.db" to shortCovDb)),
            expectedCutout1,
        )

        // 3. NaN inside 192-byte theta_blob
        val nanThetaBlob = TasteModelBlobCodec.encodeWeights(validState.weights).apply {
            this[0] = 0x00
            this[1] = 0x00
            this[2] = 0xC0.toByte()
            this[3] = 0x7F
        }
        val nanThetaDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.prepare("UPDATE user_taste_model SET theta_blob = ? WHERE id = 1").use { stmt ->
                stmt.bindBlob(1, nanThetaBlob)
                stmt.step()
            }
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(nanThetaDb), "database/fitfolio.db" to nanThetaDb)),
            expectedCutout1,
        )

        // 4. -Infinity inside 9216-byte cov_inv_blob
        val infCovBlob = TasteModelBlobCodec.encodeCovInv(validState.covInv).apply {
            this[0] = 0x00
            this[1] = 0x00
            this[2] = 0x80.toByte()
            this[3] = 0xFF.toByte()
        }
        val infCovDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.prepare("UPDATE user_taste_model SET cov_inv_blob = ? WHERE id = 1").use { stmt ->
                stmt.bindBlob(1, infCovBlob)
                stmt.step()
            }
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(infCovDb), "database/fitfolio.db" to infCovDb)),
            expectedCutout1,
        )

        // 5. Non-singleton id != 1
        val badIdDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE user_taste_model SET id = 2 WHERE id = 1")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(badIdDb), "database/fitfolio.db" to badIdDb)),
            expectedCutout1,
        )

        // 6. Negative update_count
        val badCountDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE user_taste_model SET update_count = -1 WHERE id = 1")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(badCountDb), "database/fitfolio.db" to badCountDb)),
            expectedCutout1,
        )

        // 7. Out-of-range and non-finite outfit_logs.rating_value
        val badRatingDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE outfit_logs SET rating_value = 1.5 WHERE action = 'RATED'")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(badRatingDb), "database/fitfolio.db" to badRatingDb)),
            expectedCutout1,
        )
        val infRatingDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("UPDATE outfit_logs SET rating_value = 9e999 WHERE action = 'RATED'")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(infRatingDb), "database/fitfolio.db" to infRatingDb)),
            expectedCutout1,
        )

        // 8. v2 backup missing user_taste_model table
        val missingTableDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL("DROP TABLE user_taste_model")
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildManifestForDb(missingTableDb), "database/fitfolio.db" to missingTableDb)),
            expectedCutout1,
        )

        assertEquals(validState, repository.getUserTasteModel())
    }

    /**
     * Verifies v4 ZIP backup/restore round-trips MannequinAnchorOffset values (including boundary
     * -0.5f, 0.5f, 0.75f, 1.35f, -45f, 45f).
     */
    @Test
    fun `v3MannequinRoundTrip`() = runBlocking {
        val (_, cutoutBytes1) = seedPopulatedState()
        val offset1 = MannequinAnchorOffset(offsetX = -0.5f, offsetY = 0.5f, scale = 0.75f, rotationDegrees = -45f)
        val offset2 = MannequinAnchorOffset(offsetX = 0.5f, offsetY = -0.5f, scale = 1.35f, rotationDegrees = 45f)
        val offset3 = MannequinAnchorOffset(offsetX = -0.18f, offsetY = 0.24f, scale = 1.12f, rotationDegrees = 14f)

        repository.upsertGarment(testGarment("g1", "Black Tee", GarmentSlot.TOP, "g1.webp").copy(mannequinOffset = offset1))
        repository.upsertGarment(testGarment("g2", "Korean Pants", GarmentSlot.BOTTOM, "g2.webp").copy(mannequinOffset = offset2))
        repository.upsertGarment(testGarment("g3", "White Sneakers", GarmentSlot.FOOTWEAR, "").copy(mannequinOffset = offset3))

        val v4ZipOut = ByteArrayOutputStream()
        val v4Export = backupManager.exportBackup(v4ZipOut, appVersion = "4.0.0", nowEpochMs = 35_000L)
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, v4Export.manifest.schemaVersion)
        val v4ZipBytes = v4ZipOut.toByteArray()

        // Mutate live offsets & delete one garment before restore
        repository.upsertGarment(testGarment("g1", "Black Tee", GarmentSlot.TOP, "g1.webp").copy(mannequinOffset = MannequinAnchorOffset.IDENTITY))
        repository.deleteGarment("g2")

        val v4Restore = backupManager.restoreBackup(ByteArrayInputStream(v4ZipBytes))
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, v4Restore.manifest.schemaVersion)
        assertEquals(offset1, repository.getGarmentById("g1")!!.mannequinOffset)
        assertEquals(offset2, repository.getGarmentById("g2")!!.mannequinOffset)
        assertEquals(offset3, repository.getGarmentById("g3")!!.mannequinOffset)
        val observed = repository.observeGarments().first().associateBy { it.id }
        assertEquals(offset1, observed.getValue("g1").mannequinOffset)
        assertEquals(offset2, observed.getValue("g2").mannequinOffset)
        assertEquals(offset3, observed.getValue("g3").mannequinOffset)
        assertArrayEquals(cutoutBytes1, File(storagePaths.cutoutsDir, "g1.webp").readBytes())
    }

    /**
     * Verifies legacy v2 ZIP backups (without mannequin columns) restore cleanly and upgrade
     * to v3 via MIGRATION_2_3 on open.
     */
    @Test
    fun `legacyV2BackupUpgrade`() = runBlocking {
        val v2TempDb = File(storagePaths.cacheDir, "v2_${System.nanoTime()}.db")
        try {
            val baseTaste = UserTasteModelState.initial()
            val v2Taste = baseTaste.copy(
                weights = baseTaste.weights.copyOf().apply { this[0] = 0.61f },
                updateCount = 6,
            )
            FitFolioDatabaseMigrationTest.createSeededV2DatabaseFile(v2TempDb, tasteState = v2Taste)
            val v2DbBytes = v2TempDb.readBytes()
            val v2Manifest = Json.encodeToString(
                BackupManifest(
                    schemaVersion = 2,
                    appVersion = "2.0.0",
                    createdAtEpochMs = 20_000L,
                    dbSha256 = sha256Hex(v2DbBytes),
                    cutoutChecksums = emptyMap(),
                ),
            ).toByteArray()
            val v2Zip = buildZip(listOf("manifest.json" to v2Manifest, "database/fitfolio.db" to v2DbBytes))

            val v2Restore = backupManager.restoreBackup(ByteArrayInputStream(v2Zip))
            assertEquals(2, v2Restore.manifest.schemaVersion)

            val upgradedGarments = repository.getAllGarments(2_000L)
            assertEquals(setOf("t1", "b1", "s1"), upgradedGarments.map { it.id }.toSet())
            assertTrue(upgradedGarments.all { it.mannequinOffset == MannequinAnchorOffset.IDENTITY })
            assertEquals(v2Taste, repository.getUserTasteModel())

            val custom = MannequinAnchorOffset(offsetX = 0.15f, offsetY = -0.2f, scale = 1.2f)
            repository.upsertGarment(upgradedGarments.first { it.id == "t1" }.copy(mannequinOffset = custom))
            assertEquals(custom, repository.getGarmentById("t1", 2_000L)!!.mannequinOffset)
        } finally {
            v2TempDb.delete()
        }
    }

    @Test
    fun `v5WishlistPlannedFavoritesAndDraftsRoundTrip`() = runBlocking {
        val (_, cutoutBytes1) = seedPopulatedState()
        val wishBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x11, 0x22, 0x33)
        File(storagePaths.wishlistDir, "wish_1.webp").writeBytes(wishBytes)

        val wishEmb = Float16Codec.encodeEmbedding(FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { 0.25f })
        val wishItem = StoreWishlistItem(
            id = "wish_1",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = LightnessTier.MID,
            formality = 3,
            warmth = WarmthTier.MID,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.OUTING),
            cutoutPath = "wishlist/wish_1.webp",
            embeddingFp16 = wishEmb,
            priceNote = "$45",
            brandNote = "Uniqlo",
            addedEpochMs = 21_000L,
            lastVersatilityPct = 82,
            lastNewOutfitsCount = 16,
        )
        repository.upsertWishlistItem(wishItem)

        val dress = testGarment("op1", "Navy Dress", GarmentSlot.ONE_PIECE, cutoutPath = "")
        val watch = testGarment("acc1", "Watch", GarmentSlot.ACCESSORY, cutoutPath = "").copy(wearLimit = 0)
        val draft = testGarment("draft1", "Draft Tee", GarmentSlot.TOP, cutoutPath = "").copy(isDraft = true)
        repository.upsertGarment(dress)
        repository.upsertGarment(watch)
        repository.upsertGarment(draft)
        repository.recordWoreOutfit(
            onePieceId = dress.id,
            footwearId = "g3",
            accessoryIds = listOf(watch.id),
            lane = OccasionLane.DATE,
            nowEpochMs = 22_000L,
        )

        val planned = PlannedOutfit(
            dateIso = "2026-12-06",
            lane = OccasionLane.DATE,
            onePieceId = dress.id,
            footwearId = "g3",
            accessoryIds = listOf(watch.id),
            notes = "Weekend dinner",
            createdAtEpochMs = 23_000L,
        )
        repository.upsertPlannedOutfit(planned)

        val favorite = FavoriteOutfit(
            id = "fav_v5",
            title = "Clean Date Look",
            lane = OccasionLane.DATE,
            onePieceId = dress.id,
            footwearId = "g3",
            accessoryIds = listOf(watch.id),
            createdAtEpochMs = 24_000L,
        )
        repository.upsertFavoriteOutfit(favorite)

        val forecast = DailyWeatherForecast(
            dateIso = "2026-12-06",
            tempMinC = 13.0,
            tempMaxC = 22.0,
            precipProbPct = 10,
            weatherCode = 0,
            conditionSummary = "Clear sky",
            fetchedEpochMs = 25_000L,
        )
        repository.saveWeeklyForecastCache(listOf(forecast))

        val exportOut = ByteArrayOutputStream()
        val exportResult = backupManager.exportBackup(exportOut, appVersion = "5.0.0", nowEpochMs = 30_000L)
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, exportResult.manifest.schemaVersion)
        assertEquals(1, exportResult.wishlistCount)
        assertEquals(setOf("wish_1.webp"), exportResult.manifest.wishlistChecksums.keys)
        val zipBytes = exportOut.toByteArray()
        assertTrue("wishlist/wish_1.webp" in readZipEntries(zipBytes).keys)

        // Mutate live state + drop stale wishlist cutout before restore
        repository.deleteWishlistItem("wish_1")
        repository.deletePlannedOutfit("2026-12-06")
        repository.deleteFavoriteOutfit("fav_v5")
        repository.discardDraftGarment("draft1")
        repository.saveWeeklyForecastCache(emptyList())
        File(storagePaths.wishlistDir, "stale_wish.webp").writeBytes(byteArrayOf(7, 7, 7))

        val restoreResult = backupManager.restoreBackup(ByteArrayInputStream(zipBytes))
        assertEquals(FitFolioDatabase.SCHEMA_VERSION, restoreResult.manifest.schemaVersion)
        assertEquals(1, restoreResult.restoredWishlistCutouts)
        assertFalse(File(storagePaths.wishlistDir, "stale_wish.webp").exists())
        assertArrayEquals(wishBytes, File(storagePaths.wishlistDir, "wish_1.webp").readBytes())
        assertArrayEquals(cutoutBytes1, File(storagePaths.cutoutsDir, "g1.webp").readBytes())

        assertEquals(wishItem, repository.getWishlistItem("wish_1"))
        assertEquals(planned, repository.getPlannedOutfit("2026-12-06"))
        assertEquals(favorite, repository.getFavoriteOutfit("fav_v5"))
        assertEquals(listOf(forecast), repository.getWeeklyForecastCache())
        assertEquals(listOf("draft1"), repository.getDraftGarments(50_000L).map { it.id })
        val recentOnePieceLog = repository.observeRecentLogs(10).first().first { it.onePieceId != null }
        assertEquals(dress.id, recentOnePieceLog.onePieceId)
        assertEquals(listOf(watch.id), recentOnePieceLog.accessoryIds)
    }

    @Test
    fun `wishlistZipSlipAndSecondOrderTraversalRejected`() = runBlocking {
        val (validZip, expectedCutout1) = seedPopulatedState()
        val entries = readZipEntries(validZip)

        // Reject Zip-Slip / disallowed wishlist paths in archive
        for (badEntry in listOf(
            "wishlist/../../evil.webp",
            "wishlist\\evil.webp",
            "wishlist/nested/w1.webp",
            "wishlist/w1.png",
            "wishlist/bad\u0000.webp",
        )) {
            assertRejects<BackupSecurityException>(
                buildZip(entries + (badEntry to "pwn".toByteArray())),
                expectedCutout1,
            )
        }

        // Second-order path traversal inside store_wishlist.cutout_path
        val poisonedWishlistDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.prepare(
                "INSERT INTO store_wishlist (id, slot, sub_category, primary_color, lightness_tier, formality_level, warmth_tier, fit, fabric, occasions_json, cutout_path, embedding_fp16, price_note, brand_note, added_epoch_ms, last_versatility_pct, last_new_outfits_count) " +
                    "VALUES ('w_bad', 'LAYER', 'Overshirt/Shacket', 'OLIVE', 'MID', 3, 'MID', 'REGULAR', 'CHINO_TWILL', '[\"COLLEGE\"]', '../../evil.webp', X'', NULL, NULL, 1000, 50, 5)",
            ).use { it.step() }
        }
        val poisonedManifest = Json.encodeToString(
            BackupManifest(
                schemaVersion = 5,
                appVersion = "5.0.0",
                createdAtEpochMs = 40_000L,
                dbSha256 = sha256Hex(poisonedWishlistDb),
                cutoutChecksums = emptyMap(),
                wishlistChecksums = emptyMap(),
            ),
        ).toByteArray()
        assertRejects<IllegalArgumentException>(
            buildZip(listOf("manifest.json" to poisonedManifest, "database/fitfolio.db" to poisonedWishlistDb)),
            expectedCutout1,
        )
    }

    @Test
    fun `legacyV4BackupUpgrade`() = runBlocking {
        val v4TempDb = File(storagePaths.cacheDir, "v4_${System.nanoTime()}.db")
        try {
            FitFolioDatabaseMigrationTest.createSeededV4DatabaseFile(v4TempDb)
            val v4DbBytes = v4TempDb.readBytes()
            val v4Manifest = Json.encodeToString(
                BackupManifest(
                    schemaVersion = 4,
                    appVersion = "4.0.0",
                    createdAtEpochMs = 30_000L,
                    dbSha256 = sha256Hex(v4DbBytes),
                    cutoutChecksums = emptyMap(),
                ),
            ).toByteArray()
            val v4Zip = buildZip(listOf("manifest.json" to v4Manifest, "database/fitfolio.db" to v4DbBytes))

            val restoreResult = backupManager.restoreBackup(ByteArrayInputStream(v4Zip))
            assertEquals(4, restoreResult.manifest.schemaVersion)

            val garments = repository.getAllGarments(2_000L)
            assertEquals(setOf("t1", "b1", "s1"), garments.map { it.id }.toSet())
            assertTrue(garments.none { it.isDraft })
            assertEquals(12f, garments.first { it.id == "t1" }.mannequinOffset.rotationDegrees)
        } finally {
            v4TempDb.delete()
        }
    }

    /**
     * Verifies BackupRestoreManager rejects out-of-range, non-finite/NaN, non-numeric, NULL, and
     * missing v3 mannequin columns without mutating live DB or cutouts.
     */
    @Test
    fun `badV3MannequinColumnsRejected`() = runBlocking {
        val (_, expectedCutout1) = seedPopulatedState()
        val liveOffset = MannequinAnchorOffset(offsetX = -0.2f, offsetY = 0.3f, scale = 1.15f, rotationDegrees = 10f)
        repository.upsertGarment(
            testGarment("g1", "Black Tee", GarmentSlot.TOP, "g1.webp").copy(mannequinOffset = liveOffset),
        )

        fun buildV4ManifestForDb(dbBytes: ByteArray): ByteArray = Json.encodeToString(
            BackupManifest(
                schemaVersion = 4,
                appVersion = "4.0.0",
                createdAtEpochMs = 40_000L,
                dbSha256 = sha256Hex(dbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray()

        val badSqlMutations = listOf(
            "UPDATE garments SET mannequin_offset_x = -0.51 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_x = 0.51 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_y = -0.55 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_y = 0.60 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_scale = 0.74 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_scale = 1.36 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_rotation_deg = -45.5 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_rotation_deg = 45.5 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_x = 9e999 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_y = -9e999 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_scale = 9e999 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_rotation_deg = 9e999 WHERE id = 'g1'",
            "UPDATE garments SET mannequin_offset_x = 'bad_float' WHERE id = 'g1'",
            "UPDATE garments SET mannequin_scale = X'DEADBEEF' WHERE id = 'g1'",
            "UPDATE garments SET mannequin_rotation_deg = 'bad_rot' WHERE id = 'g1'",
            "ALTER TABLE garments DROP COLUMN mannequin_rotation_deg",
            "ALTER TABLE garments DROP COLUMN mannequin_scale",
            "ALTER TABLE garments DROP COLUMN mannequin_offset_x",
        )

        for (sql in badSqlMutations) {
            val poisonedDb = createPoisonedSqliteCopy(storagePaths.databaseFile, sql)
            assertRejects<BackupValidationException>(
                buildZip(listOf("manifest.json" to buildV4ManifestForDb(poisonedDb), "database/fitfolio.db" to poisonedDb)),
                expectedCutout1,
            )
            assertEquals(liveOffset, repository.getGarmentById("g1", 50_000L)!!.mannequinOffset)
        }

        // NULL / NaN inside a crafted nullable garments table (SQLite converts bound NaN to NULL)
        val nullableNullDb = createPoisonedSqliteCopy(storagePaths.databaseFile) { conn ->
            conn.execSQL(
                "CREATE TABLE garments_tmp AS SELECT * FROM garments",
            )
            conn.execSQL("DROP TABLE garments")
            conn.execSQL(
                "CREATE TABLE `garments` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `image_cutout_path` TEXT NOT NULL, `slot` TEXT NOT NULL, `subcategory` TEXT NOT NULL, `primary_color` TEXT NOT NULL, `secondary_color` TEXT, `lightness_tier` TEXT NOT NULL, `is_neutral` INTEGER NOT NULL, `is_denim` INTEGER NOT NULL, `formality` INTEGER NOT NULL, `is_versatile_bridge` INTEGER NOT NULL DEFAULT 0, `fit` TEXT NOT NULL, `pattern` TEXT NOT NULL, `fabric` TEXT NOT NULL, `warmth` TEXT NOT NULL, `rain_sensitive` INTEGER NOT NULL DEFAULT 0, `lanes_bitmask` INTEGER NOT NULL, `stock_count` INTEGER NOT NULL DEFAULT 1, `embedding_fp16` BLOB, `wears_since_wash` INTEGER NOT NULL DEFAULT 0, `wear_limit` INTEGER NOT NULL DEFAULT 1, `cooldown_until_epoch` INTEGER NOT NULL DEFAULT 0, `is_available` INTEGER NOT NULL DEFAULT 1, `total_wears` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL, `mannequin_offset_x` REAL, `mannequin_offset_y` REAL, `mannequin_scale` REAL, `mannequin_rotation_deg` REAL, `is_draft` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
            )
            conn.execSQL("INSERT INTO garments SELECT * FROM garments_tmp")
            conn.execSQL("DROP TABLE garments_tmp")
            conn.prepare("UPDATE garments SET mannequin_offset_x = ? WHERE id = 'g1'").use { stmt ->
                stmt.bindDouble(1, Double.NaN)
                stmt.step()
            }
        }
        assertRejects<BackupValidationException>(
            buildZip(listOf("manifest.json" to buildV4ManifestForDb(nullableNullDb), "database/fitfolio.db" to nullableNullDb)),
            expectedCutout1,
        )
        assertEquals(liveOffset, repository.getGarmentById("g1", 50_000L)!!.mannequinOffset)

        // Legacy v2 database that nevertheless contains an invalid mannequin column is still rejected
        val v2TempDb = File(storagePaths.cacheDir, "v2_bad_col_${System.nanoTime()}.db")
        try {
            FitFolioDatabaseMigrationTest.createSeededV2DatabaseFile(v2TempDb)
            val conn = BundledSQLiteDriver().open(v2TempDb.absolutePath)
            try {
                conn.execSQL("ALTER TABLE garments ADD COLUMN mannequin_offset_x REAL NOT NULL DEFAULT 0.95")
            } finally {
                conn.close()
            }
            val badV2DbBytes = v2TempDb.readBytes()
            val badV2Manifest = Json.encodeToString(
                BackupManifest(
                    schemaVersion = 2,
                    appVersion = "2.0.0",
                    createdAtEpochMs = 20_000L,
                    dbSha256 = sha256Hex(badV2DbBytes),
                    cutoutChecksums = emptyMap(),
                ),
            ).toByteArray()
            assertRejects<BackupValidationException>(
                buildZip(listOf("manifest.json" to badV2Manifest, "database/fitfolio.db" to badV2DbBytes)),
                expectedCutout1,
            )
            assertEquals(liveOffset, repository.getGarmentById("g1", 50_000L)!!.mannequinOffset)
        } finally {
            v2TempDb.delete()
        }
    }

    @Test
    fun `legacyV5BackupRestoresOntoV6AndUpgradesCleanly`() = runBlocking {
        val v5TempDb = File(storagePaths.cacheDir, "v5_${System.nanoTime()}.db")
        try {
            FitFolioDatabaseMigrationTest.createSeededV5DatabaseFile(v5TempDb)
            val v5DbBytes = v5TempDb.readBytes()
            val v5Manifest = Json.encodeToString(
                BackupManifest(
                    schemaVersion = 5,
                    appVersion = "5.0.0",
                    createdAtEpochMs = 40_000L,
                    dbSha256 = sha256Hex(v5DbBytes),
                    cutoutChecksums = emptyMap(),
                    wishlistChecksums = emptyMap(),
                ),
            ).toByteArray()
            val v5Zip = buildZip(listOf("manifest.json" to v5Manifest, "database/fitfolio.db" to v5DbBytes))

            val restoreResult = backupManager.restoreBackup(ByteArrayInputStream(v5Zip))
            assertEquals(5, restoreResult.manifest.schemaVersion)

            assertEquals(setOf("t1", "b1", "s1"), repository.getAllGarments(2_000L).map { it.id }.toSet())
            assertEquals("Library day", repository.getPlannedOutfit("2026-12-05")!!.notes)
            assertEquals("College Uniform", repository.getFavoriteOutfit("fav_v5")!!.title)
            assertEquals("COS", repository.getWishlistItem("wish_v5")!!.brandNote)
            assertEquals(1, repository.getWeeklyForecastCache().size)

            // v6 writes succeed after restoring a legacy v5 ZIP
            val rule = TasteRule(
                id = "rule_post_v5",
                ruleKey = "avoid_heavy_above_24c",
                description = "Skip heavy outer layers above 24C",
                scopeLane = OccasionLane.REGULAR,
                targetSlot = GarmentSlot.LAYER,
                createdAtEpochMs = 45_000L,
            )
            repository.upsertTasteRule(rule)
            assertEquals(rule, repository.getTasteRule("rule_post_v5"))
        } finally {
            v5TempDb.delete()
        }
    }

    @Test
    fun `v6TasteRulesAndAgentBriefingsRoundTripAndInvalidTablesRejected`() = runBlocking {
        val (_, expectedCutout1) = seedPopulatedState()

        val rule = TasteRule(
            id = "rule_rt",
            ruleKey = "no_sneakers_pitch",
            description = "Avoid athletic sneakers for formal client pitches",
            scopeLane = OccasionLane.DATE,
            targetSlot = GarmentSlot.FOOTWEAR,
            targetGarmentId = "g3",
            isExclusion = true,
            weight = -1.5,
            isActive = true,
            createdAtEpochMs = 31_000L,
            updatedAtEpochMs = 31_500L,
        )
        val mutation = AgentDiffMutation(
            actionLabel = "Swap Footwear",
            slot = GarmentSlot.FOOTWEAR,
            previousGarmentId = "g3",
            previousLabel = "White Sneakers",
            nextGarmentId = "g_boots",
            nextLabel = "Chelsea Boots",
            scoreDelta = -1.0,
            reason = "Rain probability 75%",
        )
        val briefing = AgentBriefing(
            id = "brief_rt",
            type = AgentBriefingType.WEATHER_SHIFT_ALERT,
            status = AgentBriefingStatus.PENDING,
            title = "Weather Shift Alert",
            summary = "Rain expected today — swap White Sneakers for Chelsea Boots.",
            actionLabel = "Apply Swap",
            targetDateIso = "2026-12-10",
            targetGarmentIds = listOf("g3", "g_boots"),
            diffMutations = listOf(mutation),
            scoreImpact = -1.0,
            createdAtEpochMs = 32_000L,
            updatedAtEpochMs = 32_000L,
            expiresAtEpochMs = 42_000L,
        )
        repository.upsertTasteRule(rule)
        repository.upsertAgentBriefing(briefing)

        val v6Out = ByteArrayOutputStream()
        val exportResult = backupManager.exportBackup(v6Out, appVersion = "6.0.0", nowEpochMs = 33_000L)
        assertEquals(6, exportResult.manifest.schemaVersion)
        val v6ZipBytes = v6Out.toByteArray()

        // Mutate live v6 tables before restoring
        repository.deleteTasteRule(rule.id)
        repository.deleteAgentBriefing(briefing.id)
        assertTrue(repository.getTasteRules().isEmpty())
        assertTrue(repository.getAgentBriefings().isEmpty())

        val restoreResult = backupManager.restoreBackup(ByteArrayInputStream(v6ZipBytes))
        assertEquals(6, restoreResult.manifest.schemaVersion)
        assertEquals(listOf(rule), repository.observeActiveTasteRules().first())
        assertEquals(listOf(briefing), repository.observePendingAgentBriefings().first())

        fun buildV6Manifest(dbBytes: ByteArray): ByteArray = Json.encodeToString(
            BackupManifest(
                schemaVersion = 6,
                appVersion = "6.0.0",
                createdAtEpochMs = 40_000L,
                dbSha256 = sha256Hex(dbBytes),
                cutoutChecksums = emptyMap(),
                wishlistChecksums = emptyMap(),
            ),
        ).toByteArray()

        val badV6SqlMutations = listOf(
            "DROP TABLE taste_rules",
            "DROP TABLE agent_briefings",
            "UPDATE taste_rules SET scope_lane = 'INVALID_LANE' WHERE id = 'rule_rt'",
            "UPDATE taste_rules SET target_slot = 'HAT' WHERE id = 'rule_rt'",
            "UPDATE taste_rules SET weight = 3.5 WHERE id = 'rule_rt'",
            "UPDATE taste_rules SET weight = 9e999 WHERE id = 'rule_rt'",
            "UPDATE taste_rules SET is_active = 2 WHERE id = 'rule_rt'",
            "UPDATE taste_rules SET rule_key = '  ' WHERE id = 'rule_rt'",
            "ALTER TABLE taste_rules DROP COLUMN weight",
            "UPDATE agent_briefings SET type = 'BOGUS_TYPE' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET status = 'UNKNOWN_STATUS' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET target_date_iso = '2026/12/10' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET diff_mutations_json = '{not-json}' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET diff_mutations_json = '[{\"actionLabel\":\"   \"}]' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET target_garment_ids_json = '[\"\"]' WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET score_impact = 9e999 WHERE id = 'brief_rt'",
            "UPDATE agent_briefings SET created_at_epoch_ms = -1 WHERE id = 'brief_rt'",
            "ALTER TABLE agent_briefings DROP COLUMN diff_mutations_json",
        )

        for (sql in badV6SqlMutations) {
            val poisonedDb = createPoisonedSqliteCopy(storagePaths.databaseFile, sql)
            assertRejects<BackupValidationException>(
                buildZip(listOf("manifest.json" to buildV6Manifest(poisonedDb), "database/fitfolio.db" to poisonedDb)),
                expectedCutout1,
            )
            assertEquals(listOf(rule), repository.getTasteRules())
            assertEquals(listOf(briefing), repository.getAgentBriefings())
        }
    }

    private suspend inline fun <reified T : Throwable> assertRejects(
        zipBytes: ByteArray,
        expectedCutout1: ByteArray,
    ) {
        try {
            backupManager.restoreBackup(ByteArrayInputStream(zipBytes))
            fail("Expected ${T::class.java.simpleName} to be thrown")
        } catch (t: Throwable) {
            assertTrue(
                "Expected ${T::class.java.simpleName}, got ${t::class.java.simpleName}: ${t.message}",
                T::class.java.isInstance(t),
            )
        }
        assertLiveStateIntact(expectedCutout1)
    }

    private suspend fun assertLiveStateIntact(expectedCutout1: ByteArray) {
        assertEquals(3, repository.getAllGarments(50_000L).size)
        assertArrayEquals(expectedCutout1, File(storagePaths.cutoutsDir, "g1.webp").readBytes())
        assertTrue(storagePaths.restoreStagingRoot.listFiles().isNullOrEmpty())
    }

    private fun createPoisonedSqliteCopy(sourceDb: File, sql: String): ByteArray =
        createPoisonedSqliteCopy(sourceDb) { conn ->
            conn.prepare(sql).use { stmt -> stmt.step() }
        }

    private fun createPoisonedSqliteCopy(
        sourceDb: File,
        configure: (SQLiteConnection) -> Unit,
    ): ByteArray {
        val tempDb = File(storagePaths.cacheDir, "poison_${System.nanoTime()}.db")
        try {
            runBlocking {
                dbManager.withCheckpointLock {
                    sourceDb.copyTo(tempDb, overwrite = true)
                }
            }
            val conn = BundledSQLiteDriver().open(tempDb.absolutePath)
            try {
                configure(conn)
            } finally {
                conn.close()
            }
            return tempDb.readBytes()
        } finally {
            tempDb.delete()
            File(tempDb.parentFile, "${tempDb.name}-wal").delete()
            File(tempDb.parentFile, "${tempDb.name}-shm").delete()
        }
    }

    private fun readZipEntries(zipBytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                out[entry.name] = zis.readBytes()
                zis.closeEntry()
            }
        }
        return out
    }

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray =
        buildZip(entries.entries.map { it.key to it.value })

    private fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun buildZipWithForgedSize(entries: List<Triple<String, ByteArray, Long>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes, forgedSize) in entries) {
                val entry = ZipEntry(name).apply {
                    size = forgedSize
                }
                zos.putNextEntry(entry)
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
