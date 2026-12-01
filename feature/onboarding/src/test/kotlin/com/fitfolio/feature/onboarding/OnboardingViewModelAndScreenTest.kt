package com.fitfolio.feature.onboarding

import android.net.Uri
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.face.FaceScanOutcome
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.ColorProfileSource
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FaceColorModifierGenerator
import com.fitfolio.core.model.FaceUndertoneProfile
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.SkinDepth
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.Undertone
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.ValueContrast
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.feature.onboarding.di.FaceScanGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingViewModelAndScreenTest {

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
    fun faceScanDeletesTempFilesBlocksBackDuringProcessingAndPreservesOverrides() = runTest {
        val repo = FakeOnboardingRepository()
        val gateway = FakeFaceScanGateway()
        val modelManager = FakeFaceModelManager()
        val vm = OnboardingViewModel(repo, gateway, modelManager)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Manual override saved before auto-scan must survive subsequent auto-scan
        vm.setUserColorOverride(ColorBucket.NAVY, -1.0)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.overrideCount)

        // Capture failure deletes temp file immediately
        val failedTemp = File("selfie_failed.jpg")
        vm.onCaptureStarted(failedTemp)
        runCurrent()
        assertTrue(vm.uiState.value.isBackBlocked)
        vm.onCaptureFailed(failedTemp)
        runCurrent()
        assertFalse(vm.uiState.value.isBackBlocked)
        assertTrue(failedTemp in gateway.deletedTempFiles)

        // Deferred scan checks BackHandler safety flag while PROCESSING
        val scanGate = CompletableDeferred<FaceScanOutcome>()
        gateway.deferredOutcome = scanGate
        val liveTemp = File("selfie_live.jpg")
        vm.onCaptureStarted(liveTemp)
        vm.onSelfieCaptured(Uri.parse("content://temp/selfie_live.jpg"))
        runCurrent()
        assertEquals(FaceScanStage.PROCESSING, vm.uiState.value.scanStage)
        assertTrue(vm.uiState.value.isBackBlocked)

        // Exiting while processing is blocked
        var exitCalled = false
        vm.cleanupAndExit { exitCalled = true }
        runCurrent()
        assertFalse(exitCalled)

        val profile = FaceUndertoneProfile(
            skinDepth = SkinDepth.MEDIUM,
            undertone = Undertone.WARM,
            valueContrast = ValueContrast.HIGH,
        )
        scanGate.complete(
            FaceScanOutcome.Success(
                profile = profile,
                colorProfiles = FaceColorModifierGenerator.generateColorProfiles(profile),
            ),
        )
        advanceUntilIdle()

        assertEquals(FaceScanStage.RESULT, vm.uiState.value.scanStage)
        assertFalse(vm.uiState.value.isBackBlocked)
        assertTrue(liveTemp in gateway.deletedTempFiles)
        assertEquals(profile, vm.uiState.value.derivedProfile)

        // All 20 buckets stored, and NAVY keeps USER_OVERRIDE (-1.0)
        val stored = vm.uiState.value.colorProfilesByBucket
        assertEquals(20, stored.size)
        assertEquals(ColorProfileSource.USER_OVERRIDE, stored[ColorBucket.NAVY]?.source)
        assertEquals(-1.0, stored[ColorBucket.NAVY]?.faceModifier ?: 0.0, 1e-6)
        assertEquals(ColorProfileSource.AUTO_SCAN, stored[ColorBucket.OLIVE]?.source)

        // Overriding OLIVE to +1.0 immediately increases S_face for Olive top
        vm.setUserColorOverride(ColorBucket.OLIVE, 1.0)
        advanceUntilIdle()
        val oliveScore = scoreOliveTop(repo.getColorProfiles())
        vm.setUserColorOverride(ColorBucket.OLIVE, -1.0)
        advanceUntilIdle()
        val washedScore = scoreOliveTop(repo.getColorProfiles())
        assertTrue("Expected +1 Flatters me ($oliveScore) > -1 Washes me out ($washedScore)", oliveScore > washedScore)

        vm.cleanupAndExit { exitCalled = true }
        advanceUntilIdle()
        assertTrue(exitCalled)
    }

    private fun scoreOliveTop(profiles: List<UserColorProfile>): Double {
        val top = Garment(
            id = "t_olv",
            name = "Olive Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Tee",
            primaryColor = ColorBucket.OLIVE,
            lightnessTier = ColorBucket.OLIVE.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
        )
        val bottom = Garment(
            id = "b_blk",
            name = "Black Pants",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Chinos",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = ColorBucket.BLACK.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
        )
        val shoe = Garment(
            id = "s_wht",
            name = "White Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Sneaker",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = ColorBucket.WHITE.defaultLightness,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_SUEDE,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
            isVersatileBridge = true,
        )
        val ctx = ScoringContext.fromProfiles(
            lane = OccasionLane.REGULAR,
            profiles = profiles,
        )
        return OutfitScoringEngine.Default.scoreOutfit(top, bottom, shoe, null, ctx).faceScore
    }
}

internal class FakeFaceScanGateway : FaceScanGateway {
    val deletedTempFiles = mutableListOf<File?>()
    var immediateOutcome: FaceScanOutcome = FaceScanOutcome.NoFaceDetected
    var deferredOutcome: CompletableDeferred<FaceScanOutcome>? = null

    override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget {
        val file = File("fake_selfie.jpg")
        return CameraTempFileHelper.CameraCaptureTarget(file, Uri.fromFile(file))
    }

    override fun deleteTempFile(file: File?) {
        deletedTempFiles.add(file)
    }

    override suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome {
        val deferred = deferredOutcome
        return if (deferred != null) {
            deferredOutcome = null
            deferred.await()
        } else {
            immediateOutcome
        }
    }
}

internal class FakeFaceModelManager(faceReady: Boolean = false) : ModelManager {
    private val _status = MutableStateFlow(MlModelsStatus(faceLandmarkerReady = faceReady))
    override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

    override fun refreshStatus() {}
    override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_Q4F16
    override fun setActiveVisionModelKind(kind: ModelKind) {}
    override fun isModelPresentOnDisk(kind: ModelKind): Boolean =
        kind == ModelKind.FACE_LANDMARKER && _status.value.faceLandmarkerReady
    override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
    override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID =
        UUID.randomUUID()
    override fun enqueueOptionalModelDownload(kinds: Set<ModelKind>): UUID {
        _status.value = _status.value.copy(downloadState = ModelDownloadState.QUEUED_WIFI)
        return UUID.randomUUID()
    }
    override fun cancelDownloads() {}
    override fun deleteDownloadedModels() {}
}

internal class FakeOnboardingRepository : WardrobeRepository {
    private val profilesFlow = MutableStateFlow<List<UserColorProfile>>(emptyList())

    override fun observeGarments(): Flow<List<Garment>> = emptyFlow()
    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = emptyFlow()
    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = emptyList()
    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = emptyList()
    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = null
    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {}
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

    override fun observeColorProfiles(): Flow<List<UserColorProfile>> = profilesFlow
    override suspend fun getColorProfiles(): List<UserColorProfile> = profilesFlow.value
    override suspend fun upsertColorProfiles(profiles: List<UserColorProfile>) {
        val overrides = profilesFlow.value
            .filter { it.source == ColorProfileSource.USER_OVERRIDE }
            .associateBy { it.colorBucket }
        val incoming = profiles.associateBy { it.colorBucket }
        val merged = LinkedHashMap<ColorBucket, UserColorProfile>()
        merged.putAll(overrides)
        for ((bucket, p) in incoming) {
            if (p.source == ColorProfileSource.USER_OVERRIDE || bucket !in overrides) {
                merged[bucket] = p
            }
        }
        profilesFlow.value = merged.values.toList()
    }

    override suspend fun resetAutoScan(clearOverrides: Boolean) {
        profilesFlow.value = if (clearOverrides) {
            emptyList()
        } else {
            profilesFlow.value.filter { it.source == ColorProfileSource.USER_OVERRIDE }
        }
    }

    override fun observeWeather(): Flow<WeatherContext?> = emptyFlow()
    override suspend fun getWeather(): WeatherContext? = null
    override suspend fun saveWeather(weather: WeatherContext) {}
    override fun observeTripPacks(): Flow<List<TripPack>> = emptyFlow()
    override suspend fun getTripPack(id: String): TripPack? = null
    override suspend fun saveTripPack(tripPack: TripPack) {}
    override suspend fun deleteTripPack(id: String) {}
}
