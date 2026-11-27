package com.fitfolio.feature.wardrobe

import android.net.Uri
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.feature.wardrobe.add.AddGarmentStage
import com.fitfolio.feature.wardrobe.add.AddGarmentViewModel
import com.fitfolio.feature.wardrobe.add.CameraPermissionState
import com.fitfolio.feature.wardrobe.di.GarmentIngestionGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
class AddGarmentViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeWardrobeRepository
    private lateinit var fakeGateway: FakeIngestionGateway
    private lateinit var viewModel: AddGarmentViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeWardrobeRepository()
        fakeGateway = FakeIngestionGateway()
        viewModel = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 123_456L },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `cameraPermissionFallback`() = runTest {
        assertEquals(CameraPermissionState.NOT_REQUESTED, viewModel.uiState.value.cameraPermission)

        viewModel.onCameraPermissionResult(granted = false, shouldShowRationale = true)
        assertEquals(CameraPermissionState.DENIED_CAN_RETRY, viewModel.uiState.value.cameraPermission)

        viewModel.onCameraPermissionResult(granted = false, shouldShowRationale = false)
        assertEquals(CameraPermissionState.PERMANENTLY_DENIED, viewModel.uiState.value.cameraPermission)

        viewModel.onResumeCameraPermissionCheck(granted = true)
        assertEquals(CameraPermissionState.GRANTED, viewModel.uiState.value.cameraPermission)

        val tempFile = File("capture_temp.jpg")
        viewModel.onCaptureStarted(tempFile)
        assertTrue(viewModel.uiState.value.isCapturingPhoto)
        viewModel.onCaptureFailed()
        assertFalse(viewModel.uiState.value.isCapturingPhoto)
        assertEquals(listOf(tempFile), fakeGateway.deletedTempFiles)
        assertNotNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `batchAndColorOverride`() = runTest {
        val uri1 = Uri.parse("content://picker/1")
        val uri2 = Uri.parse("content://picker/2")
        val whitePreset = CategoryDefaults.findBySubCategory("Minimalist / Two-Tone Sneaker")!!
        fakeGateway.resultsByUri[uri1] = Result.success(
            IngestionResult(
                garmentId = "g_sneaker",
                imageCutoutPath = "g_sneaker.webp",
                primaryColor = ColorBucket.WHITE,
                secondaryColor = ColorBucket.NAVY,
                top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM, ColorBucket.LIGHT_GRAY),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = whitePreset,
            ),
        )
        fakeGateway.resultsByUri[uri2] = Result.failure(IllegalStateException("blank subject"))

        viewModel.onImagesSelected(listOf(uri1, uri2))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(AddGarmentStage.REVIEW, state.stage)
        assertEquals(1, state.reviewQueue.size)
        assertTrue(state.errorMessage?.contains("1 photo") == true)

        val draft = state.currentDraft!!
        assertEquals(ColorBucket.WHITE, draft.selectedPrimaryColor)
        assertEquals(ColorBucket.NAVY, draft.selectedSecondaryColor)

        // 1-tap override from top3 candidates & clearing duplicate secondary color
        viewModel.selectPrimaryColor(ColorBucket.OFF_WHITE_CREAM)
        viewModel.selectSecondaryColor(ColorBucket.OFF_WHITE_CREAM)
        val updated = viewModel.uiState.value.currentDraft!!
        assertEquals(ColorBucket.OFF_WHITE_CREAM, updated.selectedPrimaryColor)
        assertNull(updated.selectedSecondaryColor)
    }

    @Test
    fun `smartDefaultsAndStockCount`() = runTest {
        val uri = Uri.parse("content://picker/tee")
        fakeGateway.resultsByUri[uri] = Result.success(
            IngestionResult(
                garmentId = "g_hoodie",
                imageCutoutPath = "g_hoodie.webp",
                primaryColor = ColorBucket.OLIVE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OLIVE, ColorBucket.FOREST_GREEN, ColorBucket.CHARCOAL),
                lightnessTier = LightnessTier.MID,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
            ),
        )

        viewModel.onImagesSelected(listOf(uri))
        advanceUntilIdle()

        val hoodiePreset = CategoryDefaults.findBySubCategory("Hoodie")!!
        val sweatshirtPreset = CategoryDefaults.findBySubCategory("Sweatshirt")!!

        viewModel.selectCategoryPreset(sweatshirtPreset)
        assertEquals(GarmentFit.REGULAR, viewModel.uiState.value.currentDraft!!.selectedFit)

        viewModel.selectCategoryPreset(hoodiePreset)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, viewModel.uiState.value.currentDraft!!.selectedFit)

        viewModel.updateStockCount(25)
        assertEquals(10, viewModel.uiState.value.currentDraft!!.stockCount)
        viewModel.updateStockCount(0)
        assertEquals(1, viewModel.uiState.value.currentDraft!!.stockCount)
        viewModel.updateStockCount(4)
        viewModel.updateName("Olive\r\nHoodie_" + "a".repeat(90))
        val sanitizedDraftName = viewModel.uiState.value.currentDraft!!.name
        assertFalse(sanitizedDraftName.contains('\n') || sanitizedDraftName.contains('\r'))
        assertEquals(80, sanitizedDraftName.length)

        var finished = false
        viewModel.saveCurrentGarment { finished = true }
        advanceUntilIdle()

        assertTrue(finished)
        assertEquals(1, fakeRepository.savedGarments.size)
        val saved = fakeRepository.savedGarments.single()
        assertEquals("g_hoodie", saved.id)
        assertEquals(sanitizedDraftName, saved.name)
        assertEquals("Hoodie", saved.subCategory)
        assertEquals(4, saved.stockCount)
        assertEquals(123_456L, saved.createdAtEpochMs)
        assertTrue(fakeGateway.discardedCutouts.isEmpty())
    }

    @Test
    fun `discardCleansCutout`() = runTest {
        val uri = Uri.parse("content://picker/discard")
        fakeGateway.resultsByUri[uri] = Result.success(
            IngestionResult(
                garmentId = "g_drop",
                imageCutoutPath = "g_drop.webp",
                primaryColor = ColorBucket.BLACK,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.NAVY),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
            ),
        )

        viewModel.onImagesSelected(listOf(uri))
        advanceUntilIdle()

        var finished = false
        viewModel.discardCurrentAndProceed { finished = true }
        advanceUntilIdle()

        assertTrue(finished)
        assertEquals(listOf("g_drop.webp"), fakeGateway.discardedCutouts)
        assertTrue(fakeRepository.savedGarments.isEmpty())
    }

    private class FakeIngestionGateway : GarmentIngestionGateway {
        val resultsByUri = LinkedHashMap<Uri, Result<IngestionResult>>()
        val deletedTempFiles = mutableListOf<File?>()
        val discardedCutouts = mutableListOf<String>()

        override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget {
            val f = File("fake_capture.jpg")
            return CameraTempFileHelper.CameraCaptureTarget(f, Uri.fromFile(f))
        }

        override fun deleteTempFile(file: File?) {
            deletedTempFiles.add(file)
        }

        override suspend fun processBatch(sourceUris: List<Uri>): List<Result<IngestionResult>> =
            sourceUris.map { uri -> resultsByUri[uri] ?: Result.failure(IllegalArgumentException("Missing stub for $uri")) }

        override suspend fun discardCutout(imageCutoutPath: String) {
            discardedCutouts.add(imageCutoutPath)
        }
    }

    private class FakeWardrobeRepository : WardrobeRepository {
        val savedGarments = mutableListOf<Garment>()
        private val garmentsFlow = MutableStateFlow<List<Garment>>(emptyList())

        override fun observeGarments(): Flow<List<Garment>> = garmentsFlow
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = garmentsFlow
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = savedGarments.toList()
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = savedGarments.toList()
        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = savedGarments.find { it.id == id }
        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
            savedGarments.removeAll { it.id == garment.id }
            savedGarments.add(garment)
            garmentsFlow.value = savedGarments.toList()
        }
        override suspend fun deleteGarment(id: String) {}
        override suspend fun updateStockCount(id: String, stockCount: Int) {}
        override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? = null
        override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = emptyList()
        override suspend fun saveEmbedding(embedding: GarmentEmbedding) {}
        override suspend fun markDidLaundry() {}
        override suspend fun markCleanNow(garmentId: String) {}
        override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}
        override fun observePairEdges(): Flow<List<PairEdge>> = emptyFlow()
        override suspend fun getAllPairEdges(): List<PairEdge> = emptyList()
        override suspend fun getPairEdge(itemId1: String, itemId2: String): PairEdge? = null
        override fun observeRecentLogs(limit: Int): Flow<List<OutfitLog>> = emptyFlow()
        override fun observeTotalWoreCount(): Flow<Int> = emptyFlow()
        override suspend fun getTotalWoreCount(): Int = 0
        override suspend fun recordWoreThis(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override suspend fun recordSwapOnePiece(topId: String, bottomId: String, footwearId: String, layerId: String?, swappedSlot: GarmentSlot, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, keptPairBonus: Double, nowEpochMs: Long) {}
        override suspend fun recordNeverPair(itemId1: String, itemId2: String, topId: String?, bottomId: String?, footwearId: String?, layerId: String?, lane: OccasionLane?, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override fun observeColorProfiles(): Flow<List<UserColorProfile>> = emptyFlow()
        override suspend fun getColorProfiles(): List<UserColorProfile> = emptyList()
        override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {}
        override fun observeWeather(): Flow<WeatherContext?> = emptyFlow()
        override suspend fun getWeather(): WeatherContext? = null
        override suspend fun saveWeather(weather: WeatherContext) {}
        override fun observeTripPacks(): Flow<List<TripPack>> = emptyFlow()
        override suspend fun getTripPack(id: String): TripPack? = null
        override suspend fun saveTripPack(tripPack: TripPack) {}
        override suspend fun deleteTripPack(id: String) {}
    }
}
