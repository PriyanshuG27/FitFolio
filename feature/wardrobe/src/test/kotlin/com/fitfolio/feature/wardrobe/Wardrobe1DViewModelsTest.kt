package com.fitfolio.feature.wardrobe

import android.net.Uri
import com.fitfolio.core.database.backup.BackupSecurityException
import com.fitfolio.core.database.backup.BackupValidationException
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.feature.wardrobe.backup.BackupRestoreViewModel
import com.fitfolio.feature.wardrobe.detail.GarmentDetailViewModel
import com.fitfolio.feature.wardrobe.grid.WardrobeGridViewModel
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wardrobe1DViewModelsTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun gridFilterAndLaundry() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(5, vm.uiState.value.allItems.size)
        assertEquals(1, vm.uiState.value.inLaundryCount)
        assertEquals(7, vm.uiState.value.totalStockUnits)

        vm.selectSlotFilter(GarmentSlot.TOP)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.filteredItems.size)
        vm.selectLaneFilter(OccasionLane.GYM)
        advanceUntilIdle()
        assertEquals(listOf("t_gym"), vm.uiState.value.filteredItems.map { it.garment.id })

        vm.clearFilters()
        vm.toggleLaundryOnly()
        advanceUntilIdle()
        assertEquals(listOf("t_laundry"), vm.uiState.value.filteredItems.map { it.garment.id })

        vm.markCleanNow("t_laundry")
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.inLaundryCount)
        assertEquals(listOf("t_laundry"), repo.cleanNowIds)

        // Put item back into laundry and verify Did Laundry global reset
        repo.upsertGarment(repo.getGarmentById("t_blk", 1_000_000L)!!.copy(inLaundry = true, cooldownUntilEpochMs = 9_999_999L), null)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.inLaundryCount)

        vm.markDidLaundry()
        advanceUntilIdle()
        assertEquals(1, repo.didLaundryCalls)
        assertEquals(0, vm.uiState.value.inLaundryCount)
    }

    @Test
    fun detailEditStockDelete() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })

        vm.loadGarment("t_laundry")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isInLaundry)
        assertNotNull(vm.uiState.value.garment)

        vm.markCleanNow()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isInLaundry)

        val dirtyName = "  Heavy\u0007\nOxford " + "X".repeat(120)
        vm.updateName(dirtyName)
        vm.updateStockCount(99)
        vm.updatePrimaryColor(ColorBucket.OLIVE)
        vm.saveChanges()
        advanceUntilIdle()

        val saved = repo.getGarmentById("t_laundry", 1_000_000L)!!
        assertTrue(saved.name.length <= 80)
        assertFalse(saved.name.any { it.isISOControl() })
        assertEquals(10, saved.stockCount)
        assertEquals(ColorBucket.OLIVE, saved.primaryColor)

        vm.requestDeleteConfirmation()
        assertTrue(vm.uiState.value.showDeleteConfirmation)
        var deleted = false
        vm.confirmDelete { deleted = true }
        advanceUntilIdle()
        assertTrue(deleted)
        assertEquals(listOf("t_laundry"), repo.deletedIds)
        assertNull(repo.getGarmentById("t_laundry", 1_000_000L))
    }

    @Test
    fun lockBuilderAndCooldown() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.loadLockedGarment("t_laundry")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.lockedInLaundry)
        assertTrue(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())
        assertTrue(vm.uiState.value.outfits.all { it.top.id == "t_laundry" })

        vm.toggleIgnoreLockedCooldown()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isEmpty())

        vm.toggleIgnoreLockedCooldown()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())

        val outfit = vm.uiState.value.outfits.first()
        vm.confirmNeverPair(outfit, outfit.top.id, outfit.bottom.id)
        advanceUntilIdle()
        val (kA, kB) = PairEdge.canonicalKey(outfit.top.id, outfit.bottom.id)
        assertTrue(repo.getPairEdge(kA, kB)?.vetoed == true)
        assertTrue(vm.uiState.value.outfits.isEmpty())
    }

    @Test
    fun backupVmAndSafeErrors() = runTest {
        val repo = FakeWardrobe1DRepository(
            initialGarments = Wardrobe1DFixtures.seedCloset(),
            initialWoreCount = 12,
        )
        val gateway = FakeBackupStreamGateway()
        val vm = BackupRestoreViewModel(
            repository = repo,
            backupGateway = gateway,
            clockMs = { 1_700_000_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(Regex("""fitfolio_backup_\d{8}\.zip""").matches(vm.suggestedBackupFilename()))
        assertEquals(5, vm.uiState.value.garmentCount)
        assertEquals(12, vm.uiState.value.totalLoggedWears)

        val exportUri = Uri.parse("content://com.android.externalstorage/fitfolio.zip")
        vm.exportBackup(exportUri)
        advanceUntilIdle()
        assertEquals(listOf(exportUri), gateway.exportedUris)
        assertNotNull(vm.uiState.value.statusMessage)

        val restoreUri = Uri.parse("content://com.android.externalstorage/restore.zip")
        vm.onRestoreFilePicked(restoreUri)
        advanceUntilIdle()
        assertEquals(restoreUri, vm.uiState.value.pendingRestoreUri)
        assertTrue(gateway.restoredUris.isEmpty())

        // Verify security exception never leaks raw file paths or internal details
        gateway.nextRestoreResult = Result.failure(
            BackupSecurityException("/data/user/0/com.fitfolio/cache/staging/zip_slip_secret"),
        )
        vm.confirmRestoreBackup()
        advanceUntilIdle()
        val secMsg = vm.uiState.value.errorMessage!!
        assertFalse(secMsg.contains("/data"))
        assertFalse(secMsg.contains("staging"))
        assertTrue(secMsg.contains("security checks", ignoreCase = true))

        // Verify validation exception & unexpected IOException stay redacted
        gateway.nextRestoreResult = Result.failure(
            BackupValidationException("SQLite integrity failure on fitfolio.db"),
        )
        vm.onRestoreFilePicked(restoreUri)
        vm.confirmRestoreBackup()
        advanceUntilIdle()
        val valMsg = vm.uiState.value.errorMessage!!
        assertFalse(valMsg.contains("SQLite"))
        assertFalse(valMsg.contains("fitfolio.db"))

        gateway.nextExportResult = Result.failure(
            IOException("/storage/emulated/0/Download/secret_path permission denied"),
        )
        vm.exportBackup(exportUri)
        advanceUntilIdle()
        val ioMsg = vm.uiState.value.errorMessage!!
        assertFalse(ioMsg.contains("/storage"))
        assertFalse(ioMsg.contains("secret_path"))
    }
}
