package com.fitfolio.feature.wardrobe

import android.net.Uri
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.AutoIngestionOutcome
import com.fitfolio.core.ml.ingestion.DetectedPhotoKind
import com.fitfolio.core.ml.ingestion.GarmentIngestionException
import com.fitfolio.core.ml.ingestion.IngestionResult
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.GarmentTagFallbackRequest
import com.fitfolio.core.model.GarmentTagFallbackSuggestion
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.feature.wardrobe.add.AddGarmentStage
import com.fitfolio.feature.wardrobe.add.AddGarmentViewModel
import com.fitfolio.feature.wardrobe.add.CameraPermissionState
import com.fitfolio.feature.wardrobe.add.CaptureIngestionMode
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.batch.BatchIngestionStatus
import com.fitfolio.feature.wardrobe.batch.BatchIngestionWorker
import com.fitfolio.feature.wardrobe.batch.SharedBatchEnqueueResult
import com.fitfolio.feature.wardrobe.di.GarmentIngestionGateway
import com.fitfolio.feature.wardrobe.di.WardrobeSpeechGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.util.UUID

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

    @Test
    fun `autoTaggingEmbeddingPersistenceAndCustomSubCategory`() = runTest {
        val embedding = ByteArray(Float16Codec.EMBEDDING_BYTE_SIZE) { (it % 127).toByte() }
        val flannels = CategoryDefaults.findBySubCategory("Checked/Flannel Shirt")!!
        val uri = Uri.parse("content://picker/flannel")
        fakeGateway.resultsByUri[uri] = Result.success(
            IngestionResult(
                garmentId = "g_flannel",
                imageCutoutPath = "g_flannel.webp",
                primaryColor = ColorBucket.MAROON_BURGUNDY,
                secondaryColor = ColorBucket.BLACK,
                top3ColorCandidates = listOf(ColorBucket.MAROON_BURGUNDY, ColorBucket.BLACK, ColorBucket.CHARCOAL),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = flannels,
                embeddingFp16 = embedding,
                suggestedPattern = GarmentPattern.BUSY,
                suggestedFabric = FabricClass.WOOL,
                suggestedFit = GarmentFit.RELAXED_OVERSIZED,
                suggestedSlot = GarmentSlot.LAYER,
                suggestedFormality = 4,
                suggestedWarmth = WarmthTier.HEAVY,
                suggestedOccasions = setOf(OccasionLane.OUTING, OccasionLane.DATE),
                suggestedVersatileBridge = false,
                suggestedRainSensitive = false,
                autoTagged = true,
                subcategoryConfidence = 0.89f,
                modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
                detectedRegionHint = GarmentSlot.TOP,
            ),
        )

        viewModel.onImagesSelected(listOf(uri))
        advanceUntilIdle()

        val draft = viewModel.uiState.value.currentDraft!!
        assertTrue(draft.autoTagged)
        assertEquals(MlModelAvailability.READY_AUTO_TAGGED, draft.modelStatus)
        assertEquals(0.89f, draft.subcategoryConfidence, 1e-5f)
        assertEquals(GarmentSlot.TOP, draft.detectedRegionHint)
        assertEquals(GarmentSlot.LAYER, draft.selectedSlot)
        assertEquals(GarmentPattern.BUSY, draft.selectedPattern)
        assertEquals(FabricClass.WOOL, draft.selectedFabric)
        assertEquals(GarmentFit.RELAXED_OVERSIZED, draft.selectedFit)
        assertEquals(WarmthTier.HEAVY, draft.selectedWarmth)
        assertEquals(4, draft.selectedFormality)
        assertEquals(setOf(OccasionLane.OUTING, OccasionLane.DATE), draft.selectedOccasions)
        assertEquals("Checked/Flannel Shirt", draft.customSubCategory)

        // Custom subcategory editing + fabric override update saved garment
        viewModel.updateCustomSubCategory("Heavy Brushed Flannel")
        viewModel.updateFabric(FabricClass.OXFORD_POPLIN)
        assertEquals("Heavy Brushed Flannel", viewModel.uiState.value.currentDraft!!.customSubCategory)
        assertTrue(viewModel.uiState.value.currentDraft!!.name.contains("Heavy Brushed Flannel"))

        var savedDone = false
        viewModel.saveCurrentGarment { savedDone = true }
        advanceUntilIdle()

        assertTrue(savedDone)
        val saved = fakeRepository.savedGarments.single()
        assertEquals("Heavy Brushed Flannel", saved.subCategory)
        assertEquals(FabricClass.OXFORD_POPLIN, saved.fabric)
        val persistedEmbedding = fakeRepository.savedEmbeddings["g_flannel"]
        assertNotNull(persistedEmbedding)
        assertEquals(1536, persistedEmbedding!!.size)
        assertArrayEquals(embedding, persistedEmbedding)
    }

    @Test
    fun `outfitSplitQueueSaveAndDiscardAndWifiModelDownload`() = runTest {
        val modelManager = FakeModelManager()
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 999_000L },
            modelManager = modelManager,
        )
        advanceUntilIdle()
        assertFalse(vm.uiState.value.modelsStatus.allRequiredReady)

        // Trigger Wi-Fi model download
        vm.downloadModelsOnWifi()
        advanceUntilIdle()
        assertEquals(1, modelManager.enqueueCalls)
        assertEquals(ModelDownloadState.QUEUED_WIFI, vm.uiState.value.modelsStatus.downloadState)

        // Switch to OUTFIT_PHOTO mode
        vm.selectCaptureMode(CaptureIngestionMode.OUTFIT_PHOTO)
        assertEquals(CaptureIngestionMode.OUTFIT_PHOTO, vm.uiState.value.captureMode)

        // Failure case surfaces message and stays on CAPTURE_OR_PICK
        val failUri = Uri.parse("content://picker/fail_outfit")
        fakeGateway.outfitSplitException = GarmentIngestionException("Outfit Splitter model is not downloaded yet.")
        vm.onImagesSelected(listOf(failUri))
        advanceUntilIdle()
        assertEquals(AddGarmentStage.CAPTURE_OR_PICK, vm.uiState.value.stage)
        assertTrue(vm.uiState.value.errorMessage?.contains("Outfit Splitter") == true)
        fakeGateway.outfitSplitException = null

        // Multi-part split result queues 2 items, saves first, discards second
        val outfitUri = Uri.parse("content://picker/full_outfit")
        val topPreset = CategoryDefaults.findBySubCategory("Oversized/Boxy Tee")!!
        val jeansPreset = CategoryDefaults.findBySubCategory("Baggy Jeans")!!
        val topEmb = ByteArray(1536) { 0x11 }
        val bottomEmb = ByteArray(1536) { 0x22 }
        fakeGateway.outfitSplitResults[outfitUri] = listOf(
            IngestionResult(
                garmentId = "split_top",
                imageCutoutPath = "split_top.webp",
                primaryColor = ColorBucket.WHITE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM, ColorBucket.LIGHT_GRAY),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = topPreset,
                embeddingFp16 = topEmb,
                autoTagged = true,
                modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
                detectedRegionHint = GarmentSlot.TOP,
            ),
            IngestionResult(
                garmentId = "split_bottom",
                imageCutoutPath = "split_bottom.webp",
                primaryColor = ColorBucket.DARK_DENIM,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.DARK_DENIM, ColorBucket.MID_DENIM, ColorBucket.NAVY),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = jeansPreset,
                embeddingFp16 = bottomEmb,
                autoTagged = true,
                modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
                detectedRegionHint = GarmentSlot.BOTTOM,
            ),
        )

        vm.onImagesSelected(listOf(outfitUri))
        advanceUntilIdle()

        assertEquals(AddGarmentStage.REVIEW, vm.uiState.value.stage)
        assertTrue(vm.uiState.value.isOutfitSplitResult)
        assertEquals(2, vm.uiState.value.reviewQueue.size)
        assertEquals(0, vm.uiState.value.currentReviewIndex)
        assertEquals(GarmentSlot.TOP, vm.uiState.value.currentDraft?.detectedRegionHint)

        // Preset change resets customSubCategory & fabric
        val poloPreset = CategoryDefaults.findBySubCategory("Polo")!!
        vm.updateCustomSubCategory("Custom Tee")
        vm.selectCategoryPreset(poloPreset)
        assertEquals("Polo", vm.uiState.value.currentDraft!!.customSubCategory)
        assertEquals(poloPreset.fabric, vm.uiState.value.currentDraft!!.selectedFabric)

        var allFinished = false
        vm.saveCurrentGarment { allFinished = true }
        advanceUntilIdle()

        assertFalse(allFinished)
        assertEquals(1, vm.uiState.value.currentReviewIndex)
        assertEquals(1, vm.uiState.value.savedCount)
        assertEquals("split_top", fakeRepository.savedGarments.single().id)
        assertArrayEquals(topEmb, fakeRepository.savedEmbeddings["split_top"])

        vm.discardCurrentAndProceed { allFinished = true }
        advanceUntilIdle()

        assertTrue(allFinished)
        assertEquals(AddGarmentStage.CAPTURE_OR_PICK, vm.uiState.value.stage)
        assertFalse(vm.uiState.value.isOutfitSplitResult)
        assertEquals(listOf("split_bottom.webp"), fakeGateway.discardedCutouts)
    }

    @Test
    fun `lowConfidenceEdgeAiTagFallbackUpdatesDraftWhenUnderThreshold`() = runTest {
        val advisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability = EdgeAiCapability.AVAILABLE
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(lane = request.fallbackLane)
            override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult? = null
            override suspend fun suggestLowConfidenceTags(request: GarmentTagFallbackRequest): GarmentTagFallbackSuggestion =
                GarmentTagFallbackSuggestion(
                    subCategory = "Oxford Button-Down",
                    slot = GarmentSlot.TOP,
                    fabric = FabricClass.OXFORD_POPLIN,
                    fit = GarmentFit.REGULAR,
                    formality = 4,
                    warmth = WarmthTier.LIGHT,
                    pattern = GarmentPattern.SOLID,
                    occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
                    rationale = "Collar & placket suggest Oxford Button-Down",
                    usedEdgeAi = true,
                )
        }
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 999_000L },
            modelManager = FakeModelManager(),
            edgeAiAdvisor = advisor,
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.edgeAiAvailable)

        val uri = Uri.parse("content://picker/low_conf")
        fakeGateway.resultsByUri[uri] = Result.success(
            IngestionResult(
                garmentId = "g_low",
                imageCutoutPath = "g_low.webp",
                primaryColor = ColorBucket.PASTEL_BLUE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.PASTEL_BLUE, ColorBucket.WHITE, ColorBucket.LIGHT_GRAY),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
                autoTagged = true,
                subcategoryConfidence = 0.05f,
            ),
        )

        vm.onImagesSelected(listOf(uri))
        advanceUntilIdle()
        vm.requestEdgeAiTagFallback()
        advanceUntilIdle()

        val updated = vm.uiState.value.currentDraft!!
        assertEquals("Oxford Button-Down", updated.customSubCategory)
        assertEquals(FabricClass.OXFORD_POPLIN, updated.selectedFabric)
        assertEquals(4, updated.selectedFormality)
        assertTrue(vm.uiState.value.edgeAiTagNotice?.contains("Oxford Button-Down") == true)
    }

    @Test
    fun selectPrimaryColorClearsDuplicateSecondaryAndCalibratedLowConfTriggersEdgeAi() = runTest {
        val advisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability = EdgeAiCapability.AVAILABLE
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(lane = request.fallbackLane)
            override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult? = null
            override suspend fun suggestLowConfidenceTags(request: GarmentTagFallbackRequest): GarmentTagFallbackSuggestion {
                assertTrue(request.isCalibratedConfidence)
                return GarmentTagFallbackSuggestion(
                    subCategory = "Casual Solid Shirt",
                    slot = GarmentSlot.TOP,
                    fabric = FabricClass.OXFORD_POPLIN,
                    fit = GarmentFit.REGULAR,
                    formality = 3,
                    warmth = WarmthTier.LIGHT,
                    pattern = GarmentPattern.SOLID,
                    occasions = setOf(OccasionLane.REGULAR),
                    rationale = "Collar & cuff visible",
                    usedEdgeAi = true,
                )
            }
        }
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 999_500L },
            modelManager = FakeModelManager(),
            edgeAiAdvisor = advisor,
        )
        advanceUntilIdle()

        val uri = Uri.parse("content://picker/calibrated_ambig")
        fakeGateway.resultsByUri[uri] = Result.success(
            IngestionResult(
                garmentId = "g_cal",
                imageCutoutPath = "g_cal.webp",
                primaryColor = ColorBucket.BLACK,
                secondaryColor = ColorBucket.CHARCOAL,
                top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.WHITE),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = CategoryDefaults.findBySubCategory("Overshirt/Shacket")!!,
                autoTagged = true,
                subcategoryConfidence = 0.56f,
                subcategoryMargin = 0.08f,
            ),
        )

        vm.onImagesSelected(listOf(uri))
        advanceUntilIdle()
        vm.selectPrimaryColor(ColorBucket.CHARCOAL)
        val afterColorPick = vm.uiState.value.currentDraft!!
        assertEquals(ColorBucket.CHARCOAL, afterColorPick.selectedPrimaryColor)
        assertNull("Duplicate CHARCOAL/CHARCOAL secondary color should clear cleanly", afterColorPick.selectedSecondaryColor)

        vm.requestEdgeAiTagFallback()
        advanceUntilIdle()
        assertEquals("Casual Solid Shirt", vm.uiState.value.currentDraft!!.customSubCategory)
        assertTrue(vm.uiState.value.edgeAiTagNotice?.contains("Collar & cuff visible") == true)
    }

    @Test
    fun `onePieceAndAccessoryPresetsUpdateSlotDefaultsAndPersistCleanly`() = runTest {
        val uriOnePiece = Uri.parse("content://picker/dress")
        val uriAccessory = Uri.parse("content://picker/tote")
        fakeGateway.resultsByUri[uriOnePiece] = Result.success(
            IngestionResult(
                garmentId = "g_dress",
                imageCutoutPath = "g_dress.webp",
                primaryColor = ColorBucket.MAROON_BURGUNDY,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.MAROON_BURGUNDY, ColorBucket.BLACK, ColorBucket.NAVY),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
            ),
        )
        fakeGateway.resultsByUri[uriAccessory] = Result.success(
            IngestionResult(
                garmentId = "g_tote",
                imageCutoutPath = "g_tote.webp",
                primaryColor = ColorBucket.BEIGE_KHAKI,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.BEIGE_KHAKI, ColorBucket.OFF_WHITE_CREAM, ColorBucket.BROWN_TAN),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
            ),
        )

        viewModel.onImagesSelected(listOf(uriOnePiece, uriAccessory))
        advanceUntilIdle()
        assertEquals(AddGarmentStage.REVIEW, viewModel.uiState.value.stage)

        // Switch item 1 to ONE_PIECE -> selects Dress, then switch to Kurta Set
        viewModel.selectSlotFilter(GarmentSlot.ONE_PIECE)
        val afterOnePieceSlot = viewModel.uiState.value.currentDraft!!
        assertEquals(GarmentSlot.ONE_PIECE, afterOnePieceSlot.selectedSlot)
        assertEquals("Dress", afterOnePieceSlot.customSubCategory)

        val kurtaPreset = CategoryDefaults.findBySubCategory("Kurta Set")!!
        viewModel.selectCategoryPreset(kurtaPreset)
        assertEquals(GarmentSlot.ONE_PIECE, viewModel.uiState.value.currentDraft!!.selectedSlot)
        assertEquals(FabricClass.OXFORD_POPLIN, viewModel.uiState.value.currentDraft!!.selectedFabric)
        assertEquals(4, viewModel.uiState.value.currentDraft!!.selectedFormality)

        var doneAll = false
        viewModel.saveCurrentGarment { doneAll = true }
        advanceUntilIdle()
        assertFalse(doneAll)

        // Switch item 2 to ACCESSORY -> selects Watch, then switch to Tote Bag
        viewModel.selectSlotFilter(GarmentSlot.ACCESSORY)
        assertEquals(GarmentSlot.ACCESSORY, viewModel.uiState.value.currentDraft!!.selectedSlot)
        assertEquals("Watch", viewModel.uiState.value.currentDraft!!.customSubCategory)

        val totePreset = CategoryDefaults.findBySubCategory("Tote Bag")!!
        viewModel.selectCategoryPreset(totePreset)
        assertTrue(viewModel.uiState.value.currentDraft!!.isVersatileBridge)

        viewModel.saveCurrentGarment { doneAll = true }
        advanceUntilIdle()
        assertTrue(doneAll)

        assertEquals(2, fakeRepository.savedGarments.size)
        val savedOnePiece = fakeRepository.savedGarments[0]
        val savedAccessory = fakeRepository.savedGarments[1]
        assertEquals(GarmentSlot.ONE_PIECE, savedOnePiece.slot)
        assertEquals("Kurta Set", savedOnePiece.subCategory)
        assertFalse(savedOnePiece.isDraft)
        assertEquals(GarmentSlot.ACCESSORY, savedAccessory.slot)
        assertEquals("Tote Bag", savedAccessory.subCategory)
        assertTrue(savedAccessory.isVersatileBridge)
        assertEquals(0, savedAccessory.wearLimit)
    }

    @Test
    fun `batchImportSelectedCapsAt30EnqueuesWorkAndObservesProgress`() = runTest {
        val fakeBatch = FakeBatchIngestionGateway()
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 500_000L },
            batchGateway = fakeBatch,
        )
        advanceUntilIdle()

        val uris = (0 until 35).map { Uri.parse("content://picker/batch_$it") }
        vm.onBatchImportSelected(uris)
        advanceUntilIdle()

        assertEquals(BatchIngestionWorker.MAX_BATCH_SIZE, fakeBatch.lastEnqueuedUris.size)
        assertTrue(vm.uiState.value.batchNotice?.contains("30") == true)

        fakeBatch.progressFlow.value = BatchIngestionProgress(
            status = BatchIngestionStatus.RUNNING,
            completedCount = 12,
            totalCount = 30,
            failedCount = 1,
            succeededCount = 11,
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.batchProgress.isActive)
        assertEquals(12, vm.uiState.value.batchProgress.completedCount)
        assertEquals(1, vm.uiState.value.batchProgress.failedCount)

        fakeBatch.progressFlow.value = BatchIngestionProgress(
            status = BatchIngestionStatus.SUCCEEDED,
            completedCount = 30,
            totalCount = 30,
            failedCount = 2,
            succeededCount = 28,
        )
        advanceUntilIdle()
        assertEquals(BatchIngestionStatus.SUCCEEDED, vm.uiState.value.batchProgress.status)
        assertEquals(28, vm.uiState.value.batchProgress.succeededCount)

        vm.cancelBatchImport()
        assertEquals(1, fakeBatch.cancelCalls)
        assertEquals(BatchIngestionStatus.CANCELLED, vm.uiState.value.batchProgress.status)
    }

    @Test
    fun `careTagScanMapsLinenCottonAndSuedeRainSensitiveAndPreservesUserEdits`() = runTest {
        val garmentUri = Uri.parse("content://picker/shirt_care")
        val linenTagUri = Uri.parse("content://picker/tag_linen")
        val suedeTagUri = Uri.parse("content://picker/tag_suede")
        val emptyTagUri = Uri.parse("content://picker/tag_empty")

        fakeGateway.resultsByUri[garmentUri] = Result.success(
            IngestionResult(
                garmentId = "g_care",
                imageCutoutPath = "g_care.webp",
                primaryColor = ColorBucket.OFF_WHITE_CREAM,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OFF_WHITE_CREAM, ColorBucket.WHITE),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Casual Solid Shirt")!!,
            ),
        )
        fakeGateway.careTagResultsByUri[linenTagUri] = Result.success(
            CareTagInfo(
                rawText = "60% Linen / 40% Cotton\nCOS",
                fibers = listOf(
                    CareTagFiber("Linen", 60),
                    CareTagFiber("Cotton", 40),
                ),
                inferredFabric = FabricClass.OXFORD_POPLIN,
                inferredRainSensitive = false,
                brandName = "COS",
            ),
        )
        fakeGateway.careTagResultsByUri[suedeTagUri] = Result.success(
            CareTagInfo(
                rawText = "100% Suede\nSpecialist leather clean only",
                fibers = listOf(CareTagFiber("Suede", 100)),
                inferredFabric = FabricClass.LEATHER_SUEDE,
                inferredRainSensitive = true,
                careWarnings = listOf("Specialist leather clean only"),
            ),
        )
        fakeGateway.careTagResultsByUri[emptyTagUri] = Result.success(
            CareTagInfo(
                rawText = "RN 12345",
                fibers = emptyList(),
                inferredFabric = null,
                inferredRainSensitive = null,
                brandName = null,
            ),
        )

        viewModel.onImagesSelected(listOf(garmentUri))
        advanceUntilIdle()

        // 1. "60% Linen / 40% Cotton" sets OXFORD_POPLIN and leaves rainSensitive false
        viewModel.scanCareTag(linenTagUri)
        advanceUntilIdle()
        val afterLinen = viewModel.uiState.value.currentDraft!!
        assertEquals(FabricClass.OXFORD_POPLIN, afterLinen.selectedFabric)
        assertFalse(afterLinen.rainSensitive)
        assertEquals("COS", afterLinen.careTagInfo?.brandName)
        assertTrue(viewModel.uiState.value.careTagNotice?.contains("60% Linen · 40% Cotton") == true)

        // 2. "100% Suede" sets LEATHER_SUEDE and rainSensitive = true
        viewModel.scanCareTag(suedeTagUri)
        advanceUntilIdle()
        val afterSuede = viewModel.uiState.value.currentDraft!!
        assertEquals(FabricClass.LEATHER_SUEDE, afterSuede.selectedFabric)
        assertTrue(afterSuede.rainSensitive)
        assertTrue(viewModel.uiState.value.careTagNotice?.contains("Rain-sensitive") == true)

        // 3. Null inferred fields preserve prior user edits
        viewModel.updateFabric(FabricClass.DENIM)
        viewModel.scanCareTag(emptyTagUri)
        advanceUntilIdle()
        val afterEmpty = viewModel.uiState.value.currentDraft!!
        assertEquals(FabricClass.DENIM, afterEmpty.selectedFabric)
        assertTrue("Existing rainSensitive edit must be preserved when care tag is null", afterEmpty.rainSensitive)
    }

    @Test
    fun `speechDictationStreamsTranscriptAndAppliesCustomGarmentName`() = runTest {
        val speechGateway = object : WardrobeSpeechGateway {
            override val activeEngine = AtelierSpeechEngineKind.GENAI_AICORE
            var stopCalls = 0
            override suspend fun isAvailable(): Boolean = true
            override fun listen(): Flow<AtelierSpeechStatus> = flowOf(
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.GENAI_AICORE,
                    isListening = true,
                    partialTranscript = "Cream Linen",
                ),
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.GENAI_AICORE,
                    isListening = false,
                    finalTranscript = "Cream Linen Overshirt",
                ),
            )
            override fun stop() {
                stopCalls++
            }
        }
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 500_000L },
            speechGateway = speechGateway,
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.speechAvailable)

        val garmentUri = Uri.parse("content://picker/overshirt")
        fakeGateway.resultsByUri[garmentUri] = Result.success(
            IngestionResult(
                garmentId = "g_speech",
                imageCutoutPath = "g_speech.webp",
                primaryColor = ColorBucket.OFF_WHITE_CREAM,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OFF_WHITE_CREAM),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Overshirt/Shacket")!!,
            ),
        )
        vm.onImagesSelected(listOf(garmentUri))
        advanceUntilIdle()

        vm.toggleSpeechDictation()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.speechStatus.isListening)
        assertEquals("Cream Linen Overshirt", vm.uiState.value.speechStatus.finalTranscript)

        vm.applyVoiceTranscriptToName(vm.uiState.value.speechStatus.finalTranscript!!)
        val draft = vm.uiState.value.currentDraft!!
        assertEquals("Cream Linen Overshirt", draft.name)
        assertTrue(draft.hasCustomName)

        vm.clearSpeechTranscript()
        assertNull(vm.uiState.value.speechStatus.finalTranscript)
        assertEquals("", vm.uiState.value.speechStatus.partialTranscript)
    }

    @Test
    fun `importSharedUris rejects non content schemes and queues validated shared URIs`() = runTest {
        val fakeBatch = FakeBatchIngestionGateway()
        val vm = AddGarmentViewModel(
            repository = fakeRepository,
            ingestionGateway = fakeGateway,
            clockMs = { 500_000L },
            batchGateway = fakeBatch,
        )
        advanceUntilIdle()

        vm.importSharedUris(
            listOf(
                Uri.parse("file:///sdcard/DCIM/Camera/bad.jpg"),
                Uri.parse("https://example.com/item.jpg"),
            ),
        )
        advanceUntilIdle()
        assertEquals(BatchIngestionStatus.FAILED, vm.uiState.value.batchProgress.status)
        assertTrue(fakeBatch.lastSharedUris.isEmpty())
        assertNotNull(vm.uiState.value.errorMessage)

        val validUri = Uri.parse("content://media/external/images/media/701")
        vm.importSharedUris(
            listOf(
                Uri.parse("file:///sdcard/DCIM/skip_me.jpg"),
                validUri,
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf(validUri), fakeBatch.lastSharedUris)
        assertEquals(BatchIngestionStatus.QUEUED, vm.uiState.value.batchProgress.status)
        assertEquals(1, vm.uiState.value.batchProgress.totalCount)
        assertNotNull(vm.uiState.value.batchProgress.workId)
        assertTrue(vm.uiState.value.batchNotice!!.contains("Skipped 1"))
    }

    @Test
    fun `default Auto mode classifies mixed gallery selection into single and split review drafts`() = runTest {
        assertEquals(CaptureIngestionMode.AUTO, viewModel.uiState.value.captureMode)

        val singleUri = Uri.parse("content://picker/single_hoodie")
        val outfitUri = Uri.parse("content://picker/full_outfit")
        val topPreset = CategoryDefaults.findBySubCategory("Oversized/Boxy Tee")!!
        val jeansPreset = CategoryDefaults.findBySubCategory("Baggy Jeans")!!
        val shoePreset = CategoryDefaults.findBySubCategory("Minimalist / Two-Tone Sneaker")!!

        fakeGateway.autoBatchResults[singleUri] = Result.success(
            AutoIngestionOutcome(
                detectedKind = DetectedPhotoKind.SINGLE_GARMENT,
                items = listOf(
                    IngestionResult(
                        garmentId = "auto_single",
                        imageCutoutPath = "auto_single.webp",
                        primaryColor = ColorBucket.BLACK,
                        secondaryColor = null,
                        top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.NAVY),
                        lightnessTier = LightnessTier.DARK,
                        suggestedPreset = topPreset,
                        suggestedSlot = GarmentSlot.TOP,
                    ),
                ),
            ),
        )
        fakeGateway.autoBatchResults[outfitUri] = Result.success(
            AutoIngestionOutcome(
                detectedKind = DetectedPhotoKind.OUTFIT_PHOTO,
                items = listOf(
                    IngestionResult(
                        garmentId = "auto_top",
                        imageCutoutPath = "auto_top.webp",
                        primaryColor = ColorBucket.WHITE,
                        secondaryColor = null,
                        top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM, ColorBucket.LIGHT_GRAY),
                        lightnessTier = LightnessTier.LIGHT,
                        suggestedPreset = topPreset,
                        suggestedSlot = GarmentSlot.TOP,
                    ),
                    IngestionResult(
                        garmentId = "auto_bottom",
                        imageCutoutPath = "auto_bottom.webp",
                        primaryColor = ColorBucket.DARK_DENIM,
                        secondaryColor = null,
                        top3ColorCandidates = listOf(ColorBucket.DARK_DENIM, ColorBucket.MID_DENIM, ColorBucket.NAVY),
                        lightnessTier = LightnessTier.DARK,
                        suggestedPreset = jeansPreset,
                        suggestedSlot = GarmentSlot.BOTTOM,
                    ),
                    IngestionResult(
                        garmentId = "auto_shoes",
                        imageCutoutPath = "auto_shoes.webp",
                        primaryColor = ColorBucket.OFF_WHITE_CREAM,
                        secondaryColor = null,
                        top3ColorCandidates = listOf(ColorBucket.OFF_WHITE_CREAM, ColorBucket.WHITE, ColorBucket.BEIGE_KHAKI),
                        lightnessTier = LightnessTier.LIGHT,
                        suggestedPreset = shoePreset,
                        suggestedSlot = GarmentSlot.FOOTWEAR,
                    ),
                ),
            ),
        )

        viewModel.onImagesSelected(listOf(singleUri, outfitUri))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(AddGarmentStage.REVIEW, state.stage)
        assertTrue(state.isOutfitSplitResult)
        assertEquals(4, state.reviewQueue.size)
        assertEquals(
            listOf("auto_single", "auto_top", "auto_bottom", "auto_shoes"),
            state.reviewQueue.map { it.garmentId },
        )
    }

    private class FakeBatchIngestionGateway : BatchIngestionGateway {
        val progressFlow = MutableStateFlow(BatchIngestionProgress())
        var lastEnqueuedUris: List<Uri> = emptyList()
        var lastSharedUris: List<Uri> = emptyList()
        var cancelCalls = 0

        override fun observeBatchProgress(): Flow<BatchIngestionProgress> = progressFlow

        override suspend fun enqueueBatch(sourceUris: List<Uri>): UUID {
            lastEnqueuedUris = sourceUris
            return UUID.randomUUID()
        }

        override suspend fun enqueueSharedBatch(sourceUris: List<Uri>): SharedBatchEnqueueResult {
            lastSharedUris = sourceUris
            return SharedBatchEnqueueResult(
                workId = UUID.randomUUID(),
                acceptedCount = sourceUris.size,
                rejectedCount = 0,
            )
        }

        override fun cancelBatch() {
            cancelCalls += 1
        }
    }

    private class FakeModelManager : ModelManager {
        private val _status = MutableStateFlow(MlModelsStatus())
        override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()
        var enqueueCalls = 0

        override fun refreshStatus() {}
        override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_Q4F16
        override fun setActiveVisionModelKind(kind: ModelKind) {}
        override fun isModelPresentOnDisk(kind: ModelKind): Boolean = _status.value.allRequiredReady
        override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
        override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID {
            enqueueCalls += 1
            _status.value = _status.value.copy(
                activeVisionKind = visionKind,
                downloadState = ModelDownloadState.QUEUED_WIFI,
                statusMessage = "Waiting for unmetered Wi-Fi.",
            )
            return UUID.randomUUID()
        }
        override fun cancelDownloads() {}
        override fun deleteDownloadedModels() {}
    }

    private class FakeIngestionGateway : GarmentIngestionGateway {
        val resultsByUri = LinkedHashMap<Uri, Result<IngestionResult>>()
        val autoBatchResults = LinkedHashMap<Uri, Result<AutoIngestionOutcome>>()
        val careTagResultsByUri = LinkedHashMap<Uri, Result<CareTagInfo>>()
        val outfitSplitResults = LinkedHashMap<Uri, List<IngestionResult>>()
        var outfitSplitException: Throwable? = null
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

        override suspend fun processAutoBatch(
            sourceUris: List<Uri>,
            includeAccessories: Boolean,
        ): List<Result<AutoIngestionOutcome>> =
            sourceUris.map { uri ->
                autoBatchResults[uri]
                    ?: resultsByUri[uri]?.map { single ->
                        AutoIngestionOutcome(
                            detectedKind = DetectedPhotoKind.SINGLE_GARMENT,
                            items = listOf(single),
                        )
                    }
                    ?: Result.failure(IllegalArgumentException("Missing stub for $uri"))
            }

        override suspend fun processOutfitPhoto(sourceUri: Uri): List<IngestionResult> {
            outfitSplitException?.let { throw it }
            return outfitSplitResults[sourceUri] ?: emptyList()
        }

        override suspend fun scanCareTag(sourceUri: Uri): CareTagInfo =
            careTagResultsByUri[sourceUri]?.getOrThrow() ?: CareTagInfo()

        override suspend fun discardCutout(imageCutoutPath: String) {
            discardedCutouts.add(imageCutoutPath)
        }
    }

    private class FakeWardrobeRepository : WardrobeRepository {
        val savedGarments = mutableListOf<Garment>()
        val savedEmbeddings = LinkedHashMap<String, ByteArray?>()
        private val garmentsFlow = MutableStateFlow<List<Garment>>(emptyList())

        override fun observeGarments(): Flow<List<Garment>> = garmentsFlow
        override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> = garmentsFlow
        override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = savedGarments.toList()
        override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> = savedGarments.toList()
        override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = savedGarments.find { it.id == id }
        override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {
            savedGarments.removeAll { it.id == garment.id }
            savedGarments.add(garment)
            savedEmbeddings[garment.id] = embeddingFp16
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
