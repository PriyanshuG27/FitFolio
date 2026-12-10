package com.fitfolio.core.database

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.backup.BackupManifest
import com.fitfolio.core.database.backup.BackupRestoreManager
import com.fitfolio.core.database.backup.BackupValidationException
import com.fitfolio.core.database.repository.RoomWardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.FaceColorModifierGenerator
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.ValueContrast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase3ColorProfileAndTripPackTest {

    private lateinit var tempCacheDir: File
    private lateinit var storagePaths: StoragePaths
    private lateinit var dbManager: FitFolioDatabaseManager
    private lateinit var repository: RoomWardrobeRepository
    private lateinit var backupManager: BackupRestoreManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        tempCacheDir = Files.createTempDirectory("ffp3").toFile()
        storagePaths = StoragePaths.fromContext(context, databaseName = "p3.db")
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
        repository = RoomWardrobeRepository(dbManager)
        backupManager = BackupRestoreManager(dbManager)
    }

    @After
    fun tearDown() {
        dbManager.close()
        tempCacheDir.deleteRecursively()
    }

    @Test
    fun `colorOverridePrecedence`() = runBlocking {
        val warmAuto = FaceColorModifierGenerator.generateColorProfiles(
            FaceUndertoneProfile(SkinDepth.MEDIUM, Undertone.WARM, ValueContrast.MEDIUM),
        )
        repository.saveAutoScanColorProfiles(warmAuto)

        val initial = repository.getColorProfiles().associateBy { it.colorBucket }
        assertEquals(20, initial.size)
        assertTrue(initial.values.all { it.source == ColorProfileSource.AUTO_SCAN })

        // Apply manual USER_OVERRIDE on BLACK and OLIVE
        repository.saveUserColorOverride(ColorBucket.BLACK, 0.95)
        repository.saveUserColorOverride(ColorBucket.OLIVE, -1.0)

        val afterOverride = repository.getColorProfiles().associateBy { it.colorBucket }
        assertEquals(ColorProfileSource.USER_OVERRIDE, afterOverride[ColorBucket.BLACK]?.source)
        assertEquals(0.95, afterOverride[ColorBucket.BLACK]!!.faceModifier, 1e-6)
        assertEquals(ColorProfileSource.USER_OVERRIDE, afterOverride[ColorBucket.OLIVE]?.source)
        assertEquals(-1.0, afterOverride[ColorBucket.OLIVE]!!.faceModifier, 1e-6)

        // Direct upsertColorProfiles with AUTO_SCAN must NOT overwrite USER_OVERRIDE
        repository.upsertColorProfiles(
            listOf(
                UserColorProfile(ColorBucket.BLACK, -0.4, ColorProfileSource.AUTO_SCAN),
                UserColorProfile(ColorBucket.NAVY, 0.25, ColorProfileSource.AUTO_SCAN),
            ),
        )
        val afterUpsertAttempt = repository.getColorProfiles().associateBy { it.colorBucket }
        assertEquals(ColorProfileSource.USER_OVERRIDE, afterUpsertAttempt[ColorBucket.BLACK]?.source)
        assertEquals(0.95, afterUpsertAttempt[ColorBucket.BLACK]!!.faceModifier, 1e-6)
        assertEquals(0.25, afterUpsertAttempt[ColorBucket.NAVY]!!.faceModifier, 1e-6)

        // Re-running saveAutoScanColorProfiles with cool profile preserves BLACK & OLIVE overrides,
        // updates non-overridden buckets, and removes stale AUTO_SCAN rows if partial
        val coolPartial = FaceColorModifierGenerator.generateColorProfiles(
            FaceUndertoneProfile(SkinDepth.LIGHT, Undertone.COOL, ValueContrast.HIGH),
        ).filter { it.colorBucket in setOf(ColorBucket.BLACK, ColorBucket.WHITE, ColorBucket.PASTEL_BLUE) }
        repository.saveAutoScanColorProfiles(coolPartial)

        val afterRescan = repository.getColorProfiles().associateBy { it.colorBucket }
        assertEquals(setOf(ColorBucket.BLACK, ColorBucket.OLIVE, ColorBucket.WHITE, ColorBucket.PASTEL_BLUE), afterRescan.keys)
        assertEquals(ColorProfileSource.USER_OVERRIDE, afterRescan[ColorBucket.BLACK]?.source)
        assertEquals(0.95, afterRescan[ColorBucket.BLACK]!!.faceModifier, 1e-6)
        assertEquals(ColorProfileSource.USER_OVERRIDE, afterRescan[ColorBucket.OLIVE]?.source)
        assertEquals(-1.0, afterRescan[ColorBucket.OLIVE]!!.faceModifier, 1e-6)
        assertEquals(ColorProfileSource.AUTO_SCAN, afterRescan[ColorBucket.WHITE]?.source)
        assertEquals(ColorProfileSource.AUTO_SCAN, afterRescan[ColorBucket.PASTEL_BLUE]?.source)

        // resetAutoScan(clearOverrides = false) removes only AUTO_SCAN rows
        repository.resetAutoScan(clearOverrides = false)
        val afterSoftReset = repository.getColorProfiles().associateBy { it.colorBucket }
        assertEquals(setOf(ColorBucket.BLACK, ColorBucket.OLIVE), afterSoftReset.keys)

        // resetAutoScan(clearOverrides = true) clears all rows
        repository.resetAutoScan(clearOverrides = true)
        assertTrue(repository.getColorProfiles().isEmpty())
    }

    @Test
    fun `tripPackRoundTripAndRestore`() = runBlocking {
        val pack1 = TripPack(
            id = "trip_1",
            title = "College Fest",
            days = 3,
            targetTempC = 22.0,
            garmentIds = listOf("t1", "t2", "b1", "s1"),
            createdAtEpochMs = 1_000L,
        )
        val pack2 = TripPack(
            id = "trip_2",
            title = "Shimla Winter",
            days = 5,
            targetTempC = 8.5,
            garmentIds = emptyList(),
            createdAtEpochMs = 2_000L,
        )
        repository.saveTripPack(pack1)
        repository.saveTripPack(pack2)

        assertEquals(pack1, repository.getTripPack("trip_1"))
        assertEquals(pack2, repository.getTripPack("trip_2"))
        assertEquals(listOf("trip_2", "trip_1"), repository.observeTripPacks().first().map { it.id })

        // Update existing TripPack
        val updatedPack1 = pack1.copy(title = "College Fest Updated", days = 4, garmentIds = listOf("t1", "b1", "s1"))
        repository.saveTripPack(updatedPack1)
        assertEquals(updatedPack1, repository.getTripPack("trip_1"))

        // Also seed a user color override and verify ZIP backup + restore preserves both
        repository.saveUserColorOverride(ColorBucket.MAROON_BURGUNDY, 0.8)
        val zipBytes = ByteArrayOutputStream().also { out ->
            backupManager.exportBackup(out, appVersion = "3.0.0", nowEpochMs = 5_000L)
        }.toByteArray()

        // Mutate DB after export, then restore
        repository.deleteTripPack("trip_1")
        repository.resetAutoScan(clearOverrides = true)
        assertNull(repository.getTripPack("trip_1"))
        assertTrue(repository.getColorProfiles().isEmpty())

        backupManager.restoreBackup(ByteArrayInputStream(zipBytes))
        assertEquals(updatedPack1, repository.getTripPack("trip_1"))
        assertEquals(pack2, repository.getTripPack("trip_2"))
        val restoredProfiles = repository.getColorProfiles()
        assertEquals(1, restoredProfiles.size)
        assertEquals(ColorBucket.MAROON_BURGUNDY, restoredProfiles.single().colorBucket)
        assertEquals(ColorProfileSource.USER_OVERRIDE, restoredProfiles.single().source)
        assertEquals(0.8, restoredProfiles.single().faceModifier, 1e-6)

        repository.deleteTripPack("trip_2")
        assertNull(repository.getTripPack("trip_2"))
        assertEquals(listOf("trip_1"), repository.observeTripPacks().first().map { it.id })
    }

    @Test
    fun `malformedTripPackRejected`() = runBlocking {
        val validPack = TripPack(
            id = "trip_ok",
            title = "Clean Trip",
            days = 2,
            targetTempC = 20.0,
            garmentIds = listOf("g1", "g2"),
            createdAtEpochMs = 1_000L,
        )
        repository.saveTripPack(validPack)

        val poisonedDbBytes = createPoisonedTripPackDbCopy(
            sql = "UPDATE trip_packs SET garment_ids_json = '{not-a-json-array}' WHERE id = 'trip_ok'",
        )
        val manifestBytes = Json.encodeToString(
            BackupManifest(
                schemaVersion = 1,
                appVersion = "3.0.0",
                createdAtEpochMs = 2_000L,
                dbSha256 = sha256Hex(poisonedDbBytes),
                cutoutChecksums = emptyMap(),
            ),
        ).toByteArray(Charsets.UTF_8)

        val zipBytes = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestBytes)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("database/fitfolio.db"))
                zos.write(poisonedDbBytes)
                zos.closeEntry()
            }
            out.toByteArray()
        }

        try {
            backupManager.restoreBackup(ByteArrayInputStream(zipBytes))
            fail("Expected BackupValidationException for malformed trip_packs garment_ids_json")
        } catch (_: BackupValidationException) {
            // Expected rejection
        }

        // Live state remains untouched
        assertEquals(validPack, repository.getTripPack("trip_ok"))
    }

    private suspend fun createPoisonedTripPackDbCopy(sql: String): ByteArray {
        val tempDb = File(storagePaths.cacheDir, "poison_trip_${System.nanoTime()}.db")
        try {
            dbManager.withCheckpointLock {
                storagePaths.databaseFile.copyTo(tempDb, overwrite = true)
            }
            val conn = BundledSQLiteDriver().open(tempDb.absolutePath)
            try {
                conn.prepare(sql).use { stmt -> stmt.step() }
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

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
