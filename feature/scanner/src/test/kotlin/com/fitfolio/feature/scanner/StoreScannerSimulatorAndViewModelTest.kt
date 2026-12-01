package com.fitfolio.feature.scanner

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.WeatherContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StoreScannerSimulatorAndViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var storagePaths: StoragePaths

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        storagePaths = StoragePaths.fromContext(context, databaseName = "scanner_vm_test.db").apply {
            cutoutsDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        storagePaths.cutoutsDir.deleteRecursively()
        storagePaths.cameraTempDir.deleteRecursively()
    }

    @Test
    fun `simulator evaluates beyond top15 ignores laundry cooldowns and caps previews at 8`() {
        val simulator = StoreScannerSimulator()
        val closet = StoreScannerFixtures.largeClosetWithLaundry() + listOf(
            StoreScannerFixtures.makeGarment(
                id = "b_archived_unavailable",
                name = "Archived Trousers",
                slot = GarmentSlot.BOTTOM,
                primaryColor = ColorBucket.BLACK,
                isAvailable = false,
            ),
        )
        val candidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "White Casual Solid Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Casual Solid Shirt",
            primaryColor = ColorBucket.WHITE,
            formality = 3,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.OXFORD_POPLIN,
        )

        val report = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = null,
            closet = closet,
            closetEmbeddings = emptyList(),
            scoringContext = ScoringContext.fromProfiles(
                lane = OccasionLane.COLLEGE,
                weather = WeatherContext(tempC = 21.0, precipProb = 0.0),
                nowEpochMs = 1_000_000L,
                profiles = StoreScannerFixtures.defaultColorProfiles(),
                totalLoggedWears = 10,
            ),
        )

        // 5 available bottoms (including b_denim_laundry) x 4 footwears (including s_gray_laundry) = 20 combos
        assertEquals(20, report.totalCleanOutfitsCount)
        assertTrue(
            "Expected unlocked82PlusCount > 15, got ${report.unlocked82PlusCount}",
            report.unlocked82PlusCount > 15,
        )
        assertEquals(8, report.topComboPreviews.size)
        // Both b_denim_laundry and s_gray_laundry are counted even though they are on cooldown
        assertEquals(2, report.laundryIncludedCount)
        assertTrue(report.laundryIncludedOutfitsCount > 0)
        assertTrue(
            report.topComboPreviews.none { it.bottom.id == "b_archived_unavailable" },
        )
    }

    @Test
    fun `simulator detects cosine redundancy over 0_90 strictly for same slot and primary color`() {
        val simulator = StoreScannerSimulator()
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val candidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "Black Oversized Tee",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.BLACK,
            formality = 2,
        )

        val closet = listOf(
            StoreScannerFixtures.makeGarment("t_blk_dup_high", "Black Tee A", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK),
            StoreScannerFixtures.makeGarment("t_blk_dup_mid", "Black Tee B", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK),
            StoreScannerFixtures.makeGarment("t_blk_below", "Black Tee C", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK),
            StoreScannerFixtures.makeGarment("t_wht_same_vec", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE),
            StoreScannerFixtures.makeGarment("b_blk_same_vec", "Black Pants", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK),
            StoreScannerFixtures.makeGarment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE),
        )

        val embeddings = listOf(
            GarmentEmbedding("t_blk_dup_high", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.98f))),
            GarmentEmbedding("t_blk_dup_mid", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.92f))),
            GarmentEmbedding("t_blk_below", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.88f))),
            GarmentEmbedding("t_wht_same_vec", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.99f))),
            GarmentEmbedding("b_blk_same_vec", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.99f))),
            // Corrupted payload must be ignored without throwing
            GarmentEmbedding("t_blk_dup_high", byteArrayOf(1, 2, 3)),
        )

        val strongReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = embeddings,
            scoringContext = ScoringContext(lane = OccasionLane.REGULAR, nowEpochMs = 1_000L),
        )

        assertTrue(strongReport.hasCandidateEmbedding)
        assertTrue(strongReport.isStrongSkipWarning)
        assertEquals(listOf("t_blk_dup_high", "t_blk_dup_mid"), strongReport.redundantMatches.map { it.garment.id })
        assertTrue(strongReport.redundantMatches[0].cosineSimilarity > strongReport.redundantMatches[1].cosineSimilarity)

        // Single match distinguishes isStrongSkipWarning == false
        val singleMatchReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = embeddings.drop(1),
            scoringContext = ScoringContext(lane = OccasionLane.REGULAR, nowEpochMs = 1_000L),
        )
        assertEquals(1, singleMatchReport.redundantMatches.size)
        assertFalse(singleMatchReport.isStrongSkipWarning)
    }

    @Test
    fun `viewmodel analyzes ephemerally recalculates tags and clears memory and temp files on reset`() = runTest {
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val candidateFp16 = Float16Codec.encodeEmbedding(candidateVec)
        val previewBytes = StoreScannerFixtures.inMemoryWebpBytes()
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val embeddings = listOf(
            GarmentEmbedding("t_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.97f))),
            GarmentEmbedding("t_black_2", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.93f))),
        )
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialEmbeddings = embeddings,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            initialWoreCount = 10,
        )
        val gateway = FakeStoreScannerGateway()
        val modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = false))
        val uri = Uri.parse("content://picker/store_rack_tee")
        val teePreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!

        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.BLACK,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.NAVY),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = teePreset,
                embeddingFp16 = candidateFp16,
                normalizedEmbedding = candidateVec,
                suggestedPattern = GarmentPattern.SOLID,
                suggestedFabric = FabricClass.COTTON_KNIT,
                suggestedFit = GarmentFit.REGULAR,
                suggestedSlot = GarmentSlot.TOP,
                autoTagged = true,
                subcategoryConfidence = 0.89f,
                modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
                previewCutoutWebpBytes = previewBytes,
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = modelManager,
            clockMs = { 1_000_000L },
        )
        advanceUntilIdle()

        // Wi-Fi model prompt trigger
        vm.downloadModelsOnWifi()
        advanceUntilIdle()
        assertEquals(1, modelManager.wifiDownloadRequests)
        assertEquals(ModelDownloadState.QUEUED_WIFI, vm.uiState.value.modelsStatus.downloadState)

        // Run ephemeral scan
        vm.onImageSelected(uri)
        advanceUntilIdle()

        val reportState = vm.uiState.value
        assertEquals(StoreScannerStage.REPORT, reportState.stage)
        assertNotNull(reportState.previewCutoutWebpBytes)
        assertNotNull(reportState.normalizedEmbedding)
        assertNotNull(reportState.embeddingFp16)
        val initialReport = reportState.report!!
        assertTrue(initialReport.unlocked82PlusCount > 0)
        assertTrue(initialReport.isStrongSkipWarning)
        assertEquals(2, initialReport.redundantMatches.size)
        assertTrue(
            "cutoutsDir must remain untouched",
            storagePaths.cutoutsDir.listFiles().isNullOrEmpty(),
        )

        // Tweaking ColorBucket updates redundancy matches immediately (<15 ms)
        vm.selectPrimaryColor(ColorBucket.WHITE)
        advanceUntilIdle()
        val whiteReport = vm.uiState.value.report!!
        assertEquals(0, whiteReport.redundantMatches.size)
        assertFalse(whiteReport.isStrongSkipWarning)

        // Switching OccasionLane to GYM blocks non-gym tee immediately
        vm.selectLane(OccasionLane.GYM)
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.report!!.totalCleanOutfitsCount)

        // Tweaking customSubCategory & fit & pattern works cleanly
        vm.selectLane(OccasionLane.REGULAR)
        vm.updateFit(GarmentFit.RELAXED_OVERSIZED)
        vm.updatePattern(GarmentPattern.SUBTLE)
        vm.updateCustomSubCategory("Boxy Heavyweight Tee")
        advanceUntilIdle()
        val editedCandidate = vm.uiState.value.report!!.candidate
        assertEquals(GarmentFit.RELAXED_OVERSIZED, editedCandidate.fit)
        assertEquals(GarmentPattern.SUBTLE, editedCandidate.pattern)
        assertEquals("Boxy Heavyweight Tee", editedCandidate.subCategory)

        // Switching Slot recalculates against other slots
        vm.selectSlotFilter(GarmentSlot.BOTTOM)
        advanceUntilIdle()
        assertEquals(GarmentSlot.BOTTOM, vm.uiState.value.report!!.candidate.slot)

        // Pending camera temp file + in-memory bytes cleared on resetScan()
        val pendingFile = File(storagePaths.cameraTempDir, "pending_rack.jpg").apply { writeText("temp") }
        vm.onCaptureStarted(pendingFile)
        vm.resetScan()
        advanceUntilIdle()

        val resetState = vm.uiState.value
        assertEquals(StoreScannerStage.CAPTURE, resetState.stage)
        assertNull(resetState.draft)
        assertNull(resetState.report)
        assertNull(resetState.previewCutoutWebpBytes)
        assertNull(resetState.normalizedEmbedding)
        assertNull(resetState.embeddingFp16)
        assertTrue(gateway.deletedTempFiles.contains(pendingFile))
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `onCleared removes in-memory buffers and deletes pending camera capture file`() = runTest {
        val repo = FakeScannerRepository(initialGarments = StoreScannerFixtures.largeClosetWithLaundry())
        val gateway = FakeStoreScannerGateway()
        val uri = Uri.parse("content://picker/clear_test")
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.WHITE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.WHITE),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
                embeddingFp16 = Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)),
                normalizedEmbedding = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f),
                previewCutoutWebpBytes = StoreScannerFixtures.inMemoryWebpBytes(),
            ),
        )

        val vmStore = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = vmStore
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                StoreScannerViewModel(
                    repository = repo,
                    scannerGateway = gateway,
                    modelManager = FakeScannerModelManager(),
                    clockMs = { 1_000_000L },
                ) as T
        }
        val vm = ViewModelProvider(owner, factory)[StoreScannerViewModel::class.java]

        vm.onImageSelected(uri)
        advanceUntilIdle()
        assertEquals(StoreScannerStage.REPORT, vm.uiState.value.stage)
        assertNotNull(vm.uiState.value.previewCutoutWebpBytes)

        val pendingCapture = File(storagePaths.cameraTempDir, "unfinished.jpg")
        vm.onCaptureStarted(pendingCapture)

        // Clearing ViewModelStore triggers ViewModel.onCleared()
        vmStore.clear()

        val clearedState = vm.uiState.value
        assertEquals(StoreScannerStage.CAPTURE, clearedState.stage)
        assertNull(clearedState.draft)
        assertNull(clearedState.report)
        assertNull(clearedState.previewCutoutWebpBytes)
        assertNull(clearedState.normalizedEmbedding)
        assertNull(clearedState.embeddingFp16)
        assertTrue(gateway.deletedTempFiles.contains(pendingCapture))
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
    }
}
