package com.fitfolio.feature.onboarding

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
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
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.scoring.StyleQuizResponse
import com.fitfolio.core.scoring.StyleQuizSeeder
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xhdpi")
class OnboardingStyleQuizTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var onboardingPrefs: FitFolioOnboardingPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        onboardingPrefs = FitFolioOnboardingPreferences(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(FitFolioOnboardingPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        Dispatchers.resetMain()
    }

    @Test
    fun welcomeSkipMarksOnboardingCompletedCleanlyWithoutTouchingWardrobe() = runTest(testDispatcher) {
        val repo = FakeStyleQuizRepository()
        val gateway = FakeQuizGateway()
        val modelManager = FakeQuizModelManager()
        val vm = OnboardingViewModel(repo, gateway, modelManager, onboardingPrefs)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.selectStep(OnboardingStep.WELCOME)
        advanceUntilIdle()
        assertFalse(onboardingPrefs.hasCompletedOnboarding)
        assertFalse(vm.uiState.value.hasCompletedOnboarding)

        var exited = false
        vm.skipOnboarding { exited = true }
        advanceUntilIdle()

        assertTrue(exited)
        assertTrue(onboardingPrefs.hasCompletedOnboarding)
        assertTrue(vm.uiState.value.hasCompletedOnboarding)
        assertTrue(modelManager.hasCompletedModelOnboarding())
        assertNull(repo.getUserTasteModel())
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(0, repo.woreCalls)
        assertEquals(0, repo.getTotalWoreCount())
        assertTrue(repo.getAllGarments().isEmpty())
    }

    @Test
    fun completingAll10StyleQuizCardsSeedsUserTasteModelWithoutTouchingGarmentsOrWoreCounts() = runTest(testDispatcher) {
        val repo = FakeStyleQuizRepository()
        val gateway = FakeQuizGateway()
        val modelManager = FakeQuizModelManager()
        val vm = OnboardingViewModel(repo, gateway, modelManager, onboardingPrefs)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.selectStep(OnboardingStep.WELCOME)
        vm.getStartedFromWelcome()
        advanceUntilIdle()

        assertEquals(OnboardingStep.STYLE_QUIZ, vm.uiState.value.step)
        assertEquals(10, vm.uiState.value.quizDeck.size)
        assertEquals(0, vm.uiState.value.quizCurrentIndex)

        val ratings = listOf(
            OutfitRatingLevel.LOVE,
            OutfitRatingLevel.GOOD,
            OutfitRatingLevel.GOOD,
            OutfitRatingLevel.LOVE,
            OutfitRatingLevel.PASS,
            OutfitRatingLevel.GOOD,
            OutfitRatingLevel.PASS,
            OutfitRatingLevel.LOVE,
            OutfitRatingLevel.LOVE,
            OutfitRatingLevel.PASS,
        )
        ratings.forEach { vm.rateStyleQuizCard(it) }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isQuizCompleted)
        assertEquals(10, vm.uiState.value.quizResponsesCount)
        assertEquals(10, vm.uiState.value.seededTasteUpdateCount)

        val savedState = repo.getUserTasteModel()
        assertNotNull(savedState)
        assertEquals(10, savedState!!.updateCount)
        assertEquals(1, repo.saveTasteCalls)

        val expectedSeeded = PersonalTasteBandit.seedFromStyleQuiz(
            initialState = UserTasteModelState.initial(),
            responses = StyleQuizSeeder.defaultDeck.zip(ratings) { archetype, rating ->
                StyleQuizResponse(archetype, rating)
            },
        )
        assertEquals(expectedSeeded, savedState)

        // Verify zero garment inserts or WORE logs occurred
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(0, repo.woreCalls)
        assertEquals(0, repo.ratingLogCalls)
        assertEquals(0, repo.getTotalWoreCount())
        assertTrue(repo.getAllGarments().isEmpty())
    }

    @Test
    fun partialSkippedAndUndoneQuizCardsSeedRatedSubsetOnTopOfExistingState() = runTest(testDispatcher) {
        val existingResponses = listOf(
            StyleQuizResponse(StyleQuizSeeder.defaultDeck[0], OutfitRatingLevel.GOOD),
            StyleQuizResponse(StyleQuizSeeder.defaultDeck[1], OutfitRatingLevel.LOVE),
            StyleQuizResponse(StyleQuizSeeder.defaultDeck[2], OutfitRatingLevel.PASS),
        )
        val initialExisting = PersonalTasteBandit.seedFromStyleQuiz(responses = existingResponses)
        val repo = FakeStyleQuizRepository(initialTasteModel = initialExisting)
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), FakeQuizModelManager(), onboardingPrefs)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.selectStep(OnboardingStep.STYLE_QUIZ)
        advanceUntilIdle()

        // Rate card 0, undo it, skip card 0, skip card 1, rate remaining 8 cards -> 8 rated + 2 skipped
        vm.rateStyleQuizCard(OutfitRatingLevel.PASS)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.quizCurrentIndex)
        vm.undoLastQuizCard()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.quizCurrentIndex)
        assertEquals(0, vm.uiState.value.quizResponsesCount)

        vm.skipStyleQuizCard() // card 0 skipped
        vm.skipStyleQuizCard() // card 1 skipped
        repeat(8) { idx ->
            vm.rateStyleQuizCard(if (idx % 2 == 0) OutfitRatingLevel.LOVE else OutfitRatingLevel.GOOD)
        }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isQuizCompleted)
        assertEquals(8, vm.uiState.value.quizResponsesCount)
        assertEquals(11, vm.uiState.value.seededTasteUpdateCount)
        assertEquals(11, repo.getUserTasteModel()?.updateCount)
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(0, repo.getTotalWoreCount())
    }

    @Test
    fun skippingAllQuizCardsOrSkippingQuizLeavesTasteModelAndWardrobeUntouched() = runTest(testDispatcher) {
        val repo = FakeStyleQuizRepository()
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), FakeQuizModelManager(), onboardingPrefs)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.selectStep(OnboardingStep.STYLE_QUIZ)
        advanceUntilIdle()

        repeat(10) { vm.skipStyleQuizCard() }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isQuizCompleted)
        assertEquals(0, vm.uiState.value.quizResponsesCount)
        assertEquals(0, vm.uiState.value.seededTasteUpdateCount)
        assertEquals(0, repo.saveTasteCalls)
        assertNull(repo.getUserTasteModel())
        assertEquals(0, repo.getTotalWoreCount())
        assertTrue(repo.getAllGarments().isEmpty())

        // Retake and skip the entire quiz to advance straight to FACE_SCAN
        vm.retakeStyleQuiz()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isQuizCompleted)
        assertEquals(0, vm.uiState.value.quizCurrentIndex)
        vm.skipStyleQuiz()
        advanceUntilIdle()

        assertEquals(OnboardingStep.FACE_SCAN, vm.uiState.value.step)
        assertEquals(0, repo.saveTasteCalls)
        assertTrue(repo.getAllGarments().isEmpty())
    }

    @Test
    fun welcomeScreenShowsMonographSpreadWifiDownloadAndSkipCompletesOnboarding() {
        val repo = FakeStyleQuizRepository()
        val modelManager = FakeQuizModelManager()
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), modelManager, onboardingPrefs)
        vm.selectStep(OnboardingStep.WELCOME)
        var doneCount = 0

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = state,
                    onBackClick = {},
                    onDoneClick = {
                        vm.completeOnboarding()
                        doneCount++
                    },
                    onSelectStep = vm::selectStep,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = vm::downloadFaceLandmarkerOnWifi,
                    onRescan = vm::rescanFace,
                    onSetColorOverride = vm::setUserColorOverride,
                    onResetProfiles = vm::resetAllProfiles,
                    onDismissBanner = vm::dismissBanner,
                    onDownloadAllModels = vm::downloadAllRecommendedModels,
                    onConfirmSkipAiSetup = vm::confirmSkipModelDownloads,
                    onGetStarted = vm::getStartedFromWelcome,
                    onSkipOnboarding = { vm.skipOnboarding { doneCount++ } },
                    onQuizRateCard = vm::rateStyleQuizCard,
                    onQuizSkipCard = vm::skipStyleQuizCard,
                    onQuizSkipAll = vm::skipStyleQuiz,
                    onQuizUndoCard = vm::undoLastQuizCard,
                    onQuizRetake = vm::retakeStyleQuiz,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("01 / 03").assertIsDisplayed()
        composeRule.onNodeWithText("Your closet, organized.").assertIsDisplayed()
        composeRule.onNodeWithText("Photograph garments").assertIsDisplayed()
        composeRule.onNodeWithText("Build daily looks").assertIsDisplayed()
        composeRule.onNodeWithText("Audit store buys").assertIsDisplayed()
        composeRule.onNodeWithText("Continue").assertIsDisplayed()
        composeRule.onNodeWithText("Skip").assertIsDisplayed()
        composeRule.onNodeWithText("Private Wardrobe AI").assertDoesNotExist()
        composeRule.onNodeWithText("OFFLINE PRIVACY PLEDGE").assertDoesNotExist()
        composeRule.onNodeWithText("$0").assertDoesNotExist()
        composeRule.onNodeWithText("Get Started").assertDoesNotExist()

        composeRule.onNodeWithText("Download Local AI on Wi-Fi").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, modelManager.enqueueAllCount)

        composeRule.onNodeWithText("Skip").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { doneCount == 1 }
        assertTrue(onboardingPrefs.hasCompletedOnboarding)
        assertTrue(modelManager.hasCompletedModelOnboarding())
        assertNull(repo.tasteModelState)
    }

    @Test
    fun styleQuizUiFlowFromWelcomeThrough10CardsSeedsModelAndIntegratesFaceScanAndCalibration() {
        val repo = FakeStyleQuizRepository()
        val modelManager = FakeQuizModelManager()
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), modelManager, onboardingPrefs)
        vm.selectStep(OnboardingStep.WELCOME)
        var doneCount = 0

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = state,
                    onBackClick = {},
                    onDoneClick = {
                        vm.completeOnboarding()
                        doneCount++
                    },
                    onSelectStep = vm::selectStep,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = vm::downloadFaceLandmarkerOnWifi,
                    onRescan = vm::rescanFace,
                    onSetColorOverride = vm::setUserColorOverride,
                    onResetProfiles = vm::resetAllProfiles,
                    onDismissBanner = vm::dismissBanner,
                    onDownloadAllModels = vm::downloadAllRecommendedModels,
                    onConfirmSkipAiSetup = vm::confirmSkipModelDownloads,
                    onGetStarted = vm::getStartedFromWelcome,
                    onSkipOnboarding = { vm.skipOnboarding { doneCount++ } },
                    onQuizRateCard = vm::rateStyleQuizCard,
                    onQuizSkipCard = vm::skipStyleQuizCard,
                    onQuizSkipAll = vm::skipStyleQuiz,
                    onQuizUndoCard = vm::undoLastQuizCard,
                    onQuizRetake = vm::retakeStyleQuiz,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Card 1 of 10").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Oversized Monochrome Streetwear").assertIsDisplayed()
        composeRule.onNodeWithText("Pass").assertIsDisplayed()
        composeRule.onNodeWithText("Skip").assertIsDisplayed()
        composeRule.onNodeWithText("Like").assertIsDisplayed()
        composeRule.onNodeWithText("Love").assertIsDisplayed()

        val buttonActions = listOf(
            "Love", "Like", "Like", "Skip", "Pass",
            "Love", "Skip", "Love", "Like", "Pass",
        )
        buttonActions.forEachIndexed { idx, label ->
            if (idx == 7) {
                // Card #8 is Burgundy Midi Dress (ONE_PIECE)
                composeRule.onNodeWithText("One-Piece").assertIsDisplayed()
            }
            composeRule.onNodeWithText(label).performClick()
            composeRule.waitForIdle()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Your Personal Taste Model is Ready").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(8, repo.tasteModelState?.updateCount)
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(0, repo.woreCalls)

        // Continue into existing Face Scan & Color Calibration flow
        composeRule.onNodeWithText("Continue to Face Scan").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Daylight Face Undertone Scan").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("3. Colors").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2-Minute Visual Color Calibration").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Apply & Return to Outfits").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { doneCount == 1 }
        assertTrue(onboardingPrefs.hasCompletedOnboarding)
    }

    @Test
    fun aiSetupStepKeepsStyleQuizFaceScanAndColorCalibrationReachable() {
        val repo = FakeStyleQuizRepository()
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), FakeQuizModelManager(), onboardingPrefs)
        vm.selectStep(OnboardingStep.AI_MODELS_SETUP)

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = state,
                    onBackClick = {},
                    onDoneClick = {},
                    onSelectStep = vm::selectStep,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = vm::downloadFaceLandmarkerOnWifi,
                    onRescan = vm::rescanFace,
                    onSetColorOverride = vm::setUserColorOverride,
                    onResetProfiles = vm::resetAllProfiles,
                    onDismissBanner = vm::dismissBanner,
                    onDownloadAllModels = vm::downloadAllRecommendedModels,
                    onConfirmSkipAiSetup = vm::confirmSkipModelDownloads,
                    onGetStarted = vm::getStartedFromWelcome,
                    onSkipOnboarding = {},
                    onQuizRateCard = vm::rateStyleQuizCard,
                    onQuizSkipCard = vm::skipStyleQuizCard,
                    onQuizSkipAll = vm::skipStyleQuiz,
                    onQuizUndoCard = vm::undoLastQuizCard,
                    onQuizRetake = vm::retakeStyleQuiz,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Download All AI Models (Required)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Style Quiz").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Card 1 of 10").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("2. Face Scan").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Daylight Face Undertone Scan").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("3. Colors").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2-Minute Visual Color Calibration").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun styleQuizLookbookDeckPeeksNextCardSnapsBackOnShortDragAndSwipesToAdvance() {
        val repo = FakeStyleQuizRepository()
        val vm = OnboardingViewModel(repo, FakeQuizGateway(), FakeQuizModelManager(), onboardingPrefs)
        vm.selectStep(OnboardingStep.STYLE_QUIZ)

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                OnboardingScreen(
                    uiState = state,
                    onBackClick = {},
                    onDoneClick = {},
                    onSelectStep = vm::selectStep,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onDownloadFaceModel = vm::downloadFaceLandmarkerOnWifi,
                    onRescan = vm::rescanFace,
                    onSetColorOverride = vm::setUserColorOverride,
                    onResetProfiles = vm::resetAllProfiles,
                    onDismissBanner = vm::dismissBanner,
                    onDownloadAllModels = vm::downloadAllRecommendedModels,
                    onConfirmSkipAiSetup = vm::confirmSkipModelDownloads,
                    onGetStarted = vm::getStartedFromWelcome,
                    onSkipOnboarding = {},
                    onQuizRateCard = vm::rateStyleQuizCard,
                    onQuizSkipCard = vm::skipStyleQuizCard,
                    onQuizSkipAll = vm::skipStyleQuiz,
                    onQuizUndoCard = vm::undoLastQuizCard,
                    onQuizRetake = vm::retakeStyleQuiz,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Card 1 of 10").assertIsDisplayed()
        composeRule.onNodeWithTag("quiz_active_card").assertIsDisplayed()
        composeRule.onNodeWithTag("quiz_next_card_peek").assertExists()

        // Short drag (< 84.dp threshold) snaps back via TactileSpring without advancing
        composeRule.onNodeWithTag("quiz_active_card").performTouchInput {
            down(center)
            moveBy(Offset(40f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Card 1 of 10").assertIsDisplayed()
        assertEquals(0, vm.uiState.value.quizCurrentIndex)

        // Full right swipe advances with LIKE (GOOD)
        composeRule.onNodeWithTag("quiz_active_card").performTouchInput { swipeRight() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Card 2 of 10").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Card 2 of 10").assertIsDisplayed()
        assertEquals(1, vm.uiState.value.quizCurrentIndex)
        assertEquals(1, vm.uiState.value.quizResponsesCount)

        // Full left swipe advances with PASS
        composeRule.onNodeWithTag("quiz_active_card").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Card 3 of 10").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Card 3 of 10").assertIsDisplayed()
        assertEquals(2, vm.uiState.value.quizCurrentIndex)
    }

    private class FakeQuizModelManager : ModelManager {
        private var onboardingDone = false
        var enqueueAllCount = 0
        private val _status = MutableStateFlow(MlModelsStatus())
        override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

        override fun refreshStatus() {}
        override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_INT8
        override fun setActiveVisionModelKind(kind: ModelKind) {}
        override fun hasCompletedModelOnboarding(): Boolean = onboardingDone
        override fun setModelOnboardingCompleted(completed: Boolean) {
            onboardingDone = completed
        }
        override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false
        override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
        override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID =
            UUID.randomUUID()
        override fun enqueueAllRecommendedDownloads(): UUID {
            enqueueAllCount++
            return UUID.randomUUID()
        }
        override fun cancelDownloads() {}
        override fun deleteDownloadedModels() {}
    }

    private class FakeQuizGateway : FaceScanGateway {
        override fun createCameraCaptureTarget(): CameraTempFileHelper.CameraCaptureTarget =
            CameraTempFileHelper.CameraCaptureTarget(File("tmp.jpg"), Uri.parse("content://tmp/selfie.jpg"))
        override fun deleteTempFile(file: File?) {}
        override suspend fun processSelfieUri(sourceUri: Uri): FaceScanOutcome =
            FaceScanOutcome.Error("Not called")
    }

    private class FakeStyleQuizRepository(
        initialTasteModel: UserTasteModelState? = null,
    ) : WardrobeRepository {
        var tasteModelState: UserTasteModelState? = initialTasteModel
        private val tasteModelFlow = MutableStateFlow(initialTasteModel)
        private val garments = mutableListOf<Garment>()
        var upsertGarmentCalls = 0
        var woreCalls = 0
        var ratingLogCalls = 0
        var saveTasteCalls = 0

        override fun observeGarments(): Flow<List<Garment>> = MutableStateFlow(garments.toList())
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = MutableStateFlow(garments.toList())
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = garments.toList()
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = garments.toList()
        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = garments.firstOrNull { it.id == id }
        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
            upsertGarmentCalls++
            garments.add(garment)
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
        override fun observeTotalWoreCount(): Flow<Int> = MutableStateFlow(woreCalls)
        override suspend fun getTotalWoreCount(): Int = woreCalls
        override suspend fun recordWoreThis(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {
            woreCalls++
        }
        override suspend fun recordWoreOutfit(topId: String?, bottomId: String?, onePieceId: String?, footwearId: String, layerId: String?, accessoryIds: List<String>, lane: OccasionLane, tempC: Double?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {
            woreCalls++
        }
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

        override fun observeUserTasteModel(): Flow<UserTasteModelState?> = tasteModelFlow
        override suspend fun getUserTasteModel(): UserTasteModelState? = tasteModelState
        override suspend fun saveUserTasteModel(state: UserTasteModelState) {
            saveTasteCalls++
            tasteModelState = state
            tasteModelFlow.value = state
        }
        override suspend fun recordOutfitRating(topId: String, bottomId: String, footwearId: String, layerId: String?, lane: OccasionLane, tempC: Double?, ratingValue: Double?, pairRewardDelta: Double, updatedTasteModel: UserTasteModelState?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {
            ratingLogCalls++
        }
        override suspend fun recordOutfitRatingFull(topId: String?, bottomId: String?, onePieceId: String?, footwearId: String, layerId: String?, accessoryIds: List<String>, lane: OccasionLane, tempC: Double?, ratingValue: Double?, pairRewardDelta: Double, updatedTasteModel: UserTasteModelState?, ruleScore: Double?, neuralScore: Double?, personalScore: Double?, nowEpochMs: Long) {
            ratingLogCalls++
        }
    }
}
