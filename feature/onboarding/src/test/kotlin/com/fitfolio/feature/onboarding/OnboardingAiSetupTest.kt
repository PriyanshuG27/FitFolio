package com.fitfolio.feature.onboarding

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.face.FaceScanOutcome
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.feature.onboarding.di.FaceScanGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingAiSetupTest {

    @get:Rule
    val composeRule = createComposeRule()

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
    fun aiSetupStepShowsRequiredDownloadAndSkipPoorResultsWarningDialog() {
        var downloadAllClicked = 0
        var confirmedSkip = 0

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = OnboardingUiState(
                        step = OnboardingStep.AI_MODELS_SETUP,
                        modelsStatus = MlModelsStatus(),
                    ),
                    onBackClick = {},
                    onDoneClick = {},
                    onSelectStep = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = {},
                    onRescan = {},
                    onSetColorOverride = { _, _ -> },
                    onResetProfiles = {},
                    onDismissBanner = {},
                    onDownloadAllModels = { downloadAllClicked++ },
                    onConfirmSkipAiSetup = { confirmedSkip++ },
                )
            }
        }

        composeRule.onNodeWithText("Download All AI Models (Required)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Skip for now").performScrollTo().assertIsDisplayed().performClick()

        // Confirmation dialog warns explicitly about poor results
        composeRule.onNodeWithText("Skip AI Model Downloads?").assertIsDisplayed()
        composeRule.onNodeWithText("If you don't download these models, you will get poor results", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Download All Now").performClick()
        assertEquals(0, confirmedSkip)
        assertEquals(1, downloadAllClicked)

        composeRule.onNodeWithText("Skip for now").performScrollTo().performClick()
        composeRule.onNodeWithText("Skip Anyway (Poor Results)").performClick()
        assertEquals(1, confirmedSkip)

        composeRule.onNodeWithText("Download All AI Models (Required)").performScrollTo().performClick()
        assertEquals(2, downloadAllClicked)
    }

    @Test
    fun onboardingViewModelEnqueuesAllDownloadsAndMarksCompleteOnSkip() = runTest {
        val repo = FakeOnboardingStubRepo()
        val gateway = FakeOnboardingStubGateway()
        val modelManager = FakeAiModelManager()
        val vm = OnboardingViewModel(repo, gateway, modelManager)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.selectStep(OnboardingStep.AI_MODELS_SETUP)
        advanceUntilIdle()
        assertEquals(OnboardingStep.AI_MODELS_SETUP, vm.uiState.value.step)
        assertFalse(modelManager.hasCompletedModelOnboarding())

        vm.downloadAllRecommendedModels()
        advanceUntilIdle()
        assertEquals(1, modelManager.enqueueAllCount)

        vm.confirmSkipModelDownloads()
        advanceUntilIdle()
        assertTrue(modelManager.hasCompletedModelOnboarding())
        assertEquals(OnboardingStep.FACE_SCAN, vm.uiState.value.step)
    }

    private class FakeAiModelManager : ModelManager {
        private var onboardingDone = false
        var enqueueAllCount = 0
        private val _status = MutableStateFlow(MlModelsStatus())
        override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

        override fun refreshStatus() {}
        override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_INT8
        override fun setActiveVisionModelKind(kind: ModelKind) {}
        override fun isLumenCutoutEnabled(): Boolean = true
        override fun setLumenCutoutEnabled(enabled: Boolean) {}
        override fun isEdgeAiEnabled(): Boolean = true
        override fun setEdgeAiEnabled(enabled: Boolean) {}
        override fun hasCompletedModelOnboarding(): Boolean = onboardingDone
        override fun setModelOnboardingCompleted(completed: Boolean) {
            onboardingDone = completed
        }
        override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false
        override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
        override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID = UUID.randomUUID()
        override fun enqueueAllRecommendedDownloads(): UUID {
            enqueueAllCount++
            return UUID.randomUUID()
        }
        override fun cancelDownloads() {}
        override fun deleteDownloadedModels() {}
    }

    private class FakeOnboardingStubGateway : FaceScanGateway {
        override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
            CameraTempFileHelper.CameraCaptureTarget(File("tmp.jpg"), Uri.parse("content://tmp/selfie.jpg"))
        override fun deleteTempFile(file: File?) {}
        override suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome =
            FaceScanOutcome.Error("Not called")
    }

    private class FakeOnboardingStubRepo : WardrobeRepository {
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
        override fun observeTotalWoreCount(): Flow<Int> = MutableStateFlow(0)
        override suspend fun getTotalWoreCount(): Int = 0
        override suspend fun recordWoreThis(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override suspend fun recordSwapOnePiece(topId: String, bottomId: String, footwearId: String, layerId: String?, swappedSlot: GarmentSlot, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, keptPairBonus: Double, nowEpochMs: Long) {}
        override suspend fun recordNeverPair(itemId1: String, itemId2: String, topId: String?, bottomId: String?, footwearId: String?, layerId: String?, lane: OccasionLane?, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {}
        override fun observeColorProfiles(): Flow<List<UserColorProfile>> = MutableStateFlow(emptyList())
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
