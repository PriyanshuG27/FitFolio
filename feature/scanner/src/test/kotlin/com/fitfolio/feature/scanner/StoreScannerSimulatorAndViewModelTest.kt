package com.fitfolio.feature.scanner

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.CutoutPathValidator
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FittingRoomVerdictTier
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.MirrorSwapSuggestion
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.feature.scanner.di.ScannerSpeechGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
            wishlistDir.deleteRecursively()
            cameraTempDir.deleteRecursively()
            ensureDirectories()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        storagePaths.cutoutsDir.deleteRecursively()
        storagePaths.wishlistDir.deleteRecursively()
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
            report.topComboPreviews.none { it.bottom?.id == "b_archived_unavailable" },
        )
        assertTrue(report.versatilityPct > 0)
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
    fun `simulator supports ONE_PIECE and ACCESSORY candidates and excludes draft garments`() {
        val simulator = StoreScannerSimulator()
        val draftFootwear = StoreScannerFixtures.makeGarment(
            id = "s_draft",
            name = "Draft Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            isDraft = true,
        )
        val draftDress = StoreScannerFixtures.makeGarment(
            id = "op_draft",
            name = "Draft Dress",
            slot = GarmentSlot.ONE_PIECE,
            primaryColor = ColorBucket.OLIVE,
            isDraft = true,
        )
        val closet = listOf(
            StoreScannerFixtures.makeGarment("t_white", "White Tee", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE),
            StoreScannerFixtures.makeGarment("b_navy", "Navy Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.NAVY),
            StoreScannerFixtures.makeGarment("s_white", "White Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE),
            StoreScannerFixtures.makeGarment("acc_watch", "Black Watch", GarmentSlot.ACCESSORY, primaryColor = ColorBucket.BLACK),
            draftFootwear,
            draftDress,
        )
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val closetEmbeddings = listOf(
            GarmentEmbedding(
                draftDress.id,
                Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.99f)),
            ),
        )

        val onePieceCandidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "Olive Midi Dress",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.OLIVE,
            formality = 3,
        )
        val ctx = ScoringContext.fromProfiles(
            lane = OccasionLane.DATE,
            weather = WeatherContext(tempC = 22.0, precipProb = 0.0),
            nowEpochMs = 1_000L,
            profiles = StoreScannerFixtures.defaultColorProfiles() +
                UserColorProfile(ColorBucket.OLIVE, faceModifier = 0.8),
        )

        val onePieceReport = simulator.simulate(
            candidate = onePieceCandidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = ctx,
        )

        assertEquals(1, onePieceReport.totalCleanOutfitsCount)
        assertEquals(1, onePieceReport.unlocked82PlusCount)
        assertTrue(onePieceReport.isGapFill)
        assertEquals("First One-Piece in closet", onePieceReport.gapFillSummary)
        assertTrue("Draft duplicate must be ignored", onePieceReport.redundantMatches.isEmpty())
        val preview = onePieceReport.topComboPreviews.single()
        assertNull(preview.top)
        assertNull(preview.bottom)
        assertEquals(onePieceCandidate.id, preview.onePiece?.id)
        assertEquals("s_white", preview.footwear.id)
        assertEquals("acc_watch", preview.accessory?.id)

        // Accessory candidate combines with both two-piece and confirmed one-piece closet items
        val accessoryCandidate = StoreScannerFixtures.makeGarment(
            id = "cand_acc",
            name = "Navy Tote Bag",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Tote Bag",
            primaryColor = ColorBucket.NAVY,
            formality = 3,
        )
        val accessoryReport = simulator.simulate(
            candidate = accessoryCandidate,
            candidateNormalizedEmbedding = null,
            closet = closet + StoreScannerFixtures.makeGarment(
                id = "op_confirmed",
                name = "Black Dress",
                slot = GarmentSlot.ONE_PIECE,
                primaryColor = ColorBucket.BLACK,
                formality = 3,
            ),
            closetEmbeddings = emptyList(),
            scoringContext = ctx,
        )
        assertEquals(2, accessoryReport.totalCleanOutfitsCount)
        assertTrue(accessoryReport.topComboPreviews.all { it.accessory?.id == accessoryCandidate.id })
        assertTrue(accessoryReport.topComboPreviews.any { it.isOnePiece })
        assertTrue(accessoryReport.topComboPreviews.any { !it.isOnePiece })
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
            storagePaths = storagePaths,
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
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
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

        // Tweaking ColorBucket updates redundancy matches immediately (<15 ms) and clears duplicate secondary color
        vm.selectSecondaryColor(ColorBucket.WHITE)
        advanceUntilIdle()
        assertEquals(ColorBucket.WHITE, vm.uiState.value.draft?.selectedSecondaryColor)
        vm.selectPrimaryColor(ColorBucket.WHITE)
        advanceUntilIdle()
        assertNull(vm.uiState.value.draft?.selectedSecondaryColor)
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

        // Switching Slot recalculates against other slots (including ONE_PIECE)
        vm.selectSlotFilter(GarmentSlot.ONE_PIECE)
        advanceUntilIdle()
        assertEquals(GarmentSlot.ONE_PIECE, vm.uiState.value.report!!.candidate.slot)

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
    fun `save to wishlist enforces private containment under wishlistDir without polluting garments`() = runTest {
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(0.4f)
        val candidateFp16 = Float16Codec.encodeEmbedding(candidateVec)
        val previewBytes = StoreScannerFixtures.inMemoryWebpBytes()
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway()
        val uri = Uri.parse("content://picker/olive_overshirt")
        val layerPreset = CategoryDefaults.findBySubCategory("Overshirt/Shacket")!!
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.OLIVE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OLIVE, ColorBucket.FOREST_GREEN, ColorBucket.CHARCOAL),
                lightnessTier = LightnessTier.MID,
                suggestedPreset = layerPreset,
                embeddingFp16 = candidateFp16,
                normalizedEmbedding = candidateVec,
                suggestedSlot = GarmentSlot.LAYER,
                autoTagged = true,
                previewCutoutWebpBytes = previewBytes,
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { 50_000L },
        )
        advanceUntilIdle()

        vm.onImageSelected(uri)
        advanceUntilIdle()

        vm.updateBrandNote("COS")
        vm.updatePriceNote("$68")
        vm.saveCurrentScanToWishlist()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNotNull(state.savedWishlistItemId)
        assertEquals(1, state.wishlistItems.size)
        val saved = state.wishlistItems.single()
        assertEquals("COS", saved.brandNote)
        assertEquals("$68", saved.priceNote)
        assertEquals(GarmentSlot.LAYER, saved.slot)
        assertArrayEquals(candidateFp16, saved.embeddingFp16)
        assertTrue(saved.lastNewOutfitsCount > 0)
        assertTrue(saved.lastVersatilityPct > 0)
        assertTrue(saved.cutoutPath.startsWith("wishlist/"))

        val resolvedFile = CutoutPathValidator.resolveWishlistFile(storagePaths.wishlistDir, saved.cutoutPath)
        assertTrue(resolvedFile.exists())
        assertTrue(resolvedFile.canonicalPath.startsWith(storagePaths.wishlistDir.canonicalPath + File.separator))
        assertArrayEquals(previewBytes, resolvedFile.readBytes())

        // Closet garments & cutoutsDir remain completely unpolluted
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(closet, repo.getAllGarments())
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())

        // Direct path-containment guard rejects traversal / invalid extensions
        var traversalBlocked = false
        try {
            WishlistCutoutStorage.writeCutoutWebp(storagePaths.wishlistDir, "../evil.webp", previewBytes)
        } catch (_: IllegalArgumentException) {
            traversalBlocked = true
        }
        assertTrue(traversalBlocked)
    }

    @Test
    fun `wishlist dynamically re-simulates when live confirmed closet evolves and ignores drafts`() = runTest {
        val dressWish = StoreScannerFixtures.makeWishlistItem(
            id = "wish_dress",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.OLIVE,
            warmth = WarmthTier.LIGHT,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE, OccasionLane.OUTING),
            priceNote = "$49",
            brandNote = "Uniqlo",
        )
        val initialShoe = StoreScannerFixtures.makeGarment(
            id = "s_white_1",
            name = "White Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            formality = 3,
        )
        val repo = FakeScannerRepository(
            initialGarments = listOf(initialShoe),
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles() +
                UserColorProfile(ColorBucket.OLIVE, faceModifier = 0.8),
            initialWishlistItems = listOf(dressWish),
            storagePaths = storagePaths,
        )
        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = FakeStoreScannerGateway(),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { 10_000L },
            initialLane = OccasionLane.DATE,
        )
        advanceUntilIdle()

        val initialEval = vm.uiState.value.evaluatedWishlist.single()
        assertEquals(1, initialEval.unlocked82PlusCount)

        // Adding a draft shoe must NOT change live wishlist evaluation
        val draftShoe = StoreScannerFixtures.makeGarment(
            id = "s_draft_shoe",
            name = "Draft Loafers",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.BLACK,
            formality = 3,
            isDraft = true,
        )
        repo.garmentsFlow.value = listOf(initialShoe, draftShoe)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.evaluatedWishlist.single().unlocked82PlusCount)

        // Confirming a new layer & shoe dynamically boosts unlocked 82+ combos on the wishlist item
        val confirmedLoafers = draftShoe.copy(isDraft = false, name = "Black Leather Loafers")
        val confirmedLayer = StoreScannerFixtures.makeGarment(
            id = "l_beige",
            name = "Beige Overshirt",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.BEIGE_KHAKI,
            formality = 3,
            fit = GarmentFit.RELAXED_OVERSIZED,
        )
        repo.garmentsFlow.value = listOf(initialShoe, confirmedLoafers, confirmedLayer)
        advanceUntilIdle()

        val updatedEval = vm.uiState.value.evaluatedWishlist.single()
        assertTrue(
            "Expected unlocked82PlusCount > 1 after closet grew, got ${updatedEval.unlocked82PlusCount}",
            updatedEval.unlocked82PlusCount > 1,
        )
        assertTrue(updatedEval.report.topComboPreviews.all { it.isOnePiece && it.top == null && it.bottom == null })

        // Switching to GYM lane immediately reflects lane lock in dynamic re-simulation
        vm.selectLane(OccasionLane.GYM)
        advanceUntilIdle()
        val gymEval = vm.uiState.value.evaluatedWishlist.single()
        assertEquals(0, gymEval.unlocked82PlusCount)
        assertFalse(gymEval.fitsSelectedLane)
    }

    @Test
    fun `side-by-side comparison ranks Candidate A vs B accurately and supports A B selection swaps`() = runTest {
        val dupVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val uniqueVec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS).apply { this[5] = 1f }
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val closetEmbeddings = listOf(
            GarmentEmbedding("t_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.98f))),
            GarmentEmbedding("t_black_2", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.95f))),
        )

        // Candidate A: versatile unique Olive Overshirt (fills missing layer gap, fits 4 lanes, 0 duplicates)
        val candidateA = StoreScannerFixtures.makeWishlistItem(
            id = "wish_a_overshirt",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OLIVE,
            formality = 3,
            warmth = WarmthTier.MID,
            fit = GarmentFit.RELAXED_OVERSIZED,
            fabric = FabricClass.CHINO_TWILL,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE, OccasionLane.OUTING, OccasionLane.DATE),
            embeddingFp16 = Float16Codec.encodeEmbedding(uniqueVec),
            brandNote = "COS",
            priceNote = "$65",
        )
        // Candidate B: redundant Black Tee (> 0.90 duplicate of 2 owned black tees, only 1 lane)
        val candidateB = StoreScannerFixtures.makeWishlistItem(
            id = "wish_b_dup_tee",
            slot = GarmentSlot.TOP,
            subCategory = "Solid Crewneck Tee",
            primaryColor = ColorBucket.BLACK,
            formality = 2,
            warmth = WarmthTier.LIGHT,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.REGULAR),
            embeddingFp16 = Float16Codec.encodeEmbedding(dupVec),
            brandNote = "Zara",
            priceNote = "$25",
        )

        val simulator = StoreScannerSimulator()
        val oliveProfiles = StoreScannerFixtures.defaultColorProfiles() +
            UserColorProfile(ColorBucket.OLIVE, faceModifier = 0.8)
        val ctx = ScoringContext.fromProfiles(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 17.0, precipProb = 0.0),
            nowEpochMs = 1_000L,
            profiles = oliveProfiles,
            embeddingsByGarmentId = closetEmbeddings.associateBy { it.garmentId },
        )

        val compAB = simulator.compareWishlistCandidates(
            itemA = candidateA,
            itemB = candidateB,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = ctx,
        )
        assertEquals(ComparisonWinner.CANDIDATE_A, compAB.winner)
        assertTrue(compAB.candidateA.compositeScore > compAB.candidateB.compositeScore)
        assertTrue(compAB.candidateA.evaluated.unlocked82PlusCount > compAB.candidateB.evaluated.unlocked82PlusCount)
        assertEquals(0, compAB.candidateA.evaluated.redundantMatches.size)
        assertEquals(2, compAB.candidateB.evaluated.redundantMatches.size)
        assertTrue(compAB.winnerReason.contains("Overshirt"))

        // Symmetry: swapping (B, A) flips winner to CANDIDATE_B
        val compBA = simulator.compareWishlistCandidates(
            itemA = candidateB,
            itemB = candidateA,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = ctx,
        )
        assertEquals(ComparisonWinner.CANDIDATE_B, compBA.winner)

        // ViewModel A/B selection and swap guard (never A == B)
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialEmbeddings = closetEmbeddings,
            initialColorProfiles = oliveProfiles,
            initialWeather = WeatherContext(tempC = 17.0, precipProb = 0.0),
            initialWishlistItems = listOf(candidateA, candidateB),
            storagePaths = storagePaths,
        )
        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = FakeStoreScannerGateway(),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            initialLane = OccasionLane.COLLEGE,
        )
        advanceUntilIdle()

        assertEquals(candidateA.id, vm.uiState.value.compareCandidateAId)
        assertEquals(candidateB.id, vm.uiState.value.compareCandidateBId)
        assertEquals(ComparisonWinner.CANDIDATE_A, vm.uiState.value.comparison?.winner)

        // Selecting B as Candidate A swaps A <-> B cleanly
        vm.selectCompareCandidateA(candidateB.id)
        advanceUntilIdle()
        assertEquals(candidateB.id, vm.uiState.value.compareCandidateAId)
        assertEquals(candidateA.id, vm.uiState.value.compareCandidateBId)
        assertEquals(ComparisonWinner.CANDIDATE_B, vm.uiState.value.comparison?.winner)
    }

    @Test
    fun `bought this promotes wishlist item atomically to closet and delete cleans wishlist file`() = runTest {
        val bytesA = StoreScannerFixtures.inMemoryWebpBytes()
        val bytesB = StoreScannerFixtures.inMemoryWebpBytes()
        val embA = Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.3f))
        val pathA = WishlistCutoutStorage.writeCutoutWebp(storagePaths.wishlistDir, "wish_a.webp", bytesA)
        val pathB = WishlistCutoutStorage.writeCutoutWebp(storagePaths.wishlistDir, "wish_b.webp", bytesB)

        val wishA = StoreScannerFixtures.makeWishlistItem(
            id = "wish_a",
            slot = GarmentSlot.LAYER,
            subCategory = "Overshirt/Shacket",
            primaryColor = ColorBucket.OLIVE,
            cutoutPath = pathA,
            embeddingFp16 = embA,
            brandNote = "COS",
        )
        val wishB = StoreScannerFixtures.makeWishlistItem(
            id = "wish_b",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.NAVY,
            cutoutPath = pathB,
            brandNote = null,
        )

        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            initialWishlistItems = listOf(wishA, wishB),
            storagePaths = storagePaths,
        )
        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = FakeStoreScannerGateway(),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { 70_000L },
        )
        advanceUntilIdle()

        // 1-tap "Bought This" on wishA
        vm.promoteWishlistItemToCloset(wishA.id)
        advanceUntilIdle()

        assertEquals(1, repo.promoteWishlistCalls)
        assertEquals(listOf(wishB.id), vm.uiState.value.wishlistItems.map { it.id })
        val promoted = repo.getAllGarments().firstOrNull { it.subCategory == "Overshirt/Shacket" && it.primaryColor == ColorBucket.OLIVE }
        assertNotNull(promoted)
        assertFalse(promoted!!.isDraft)
        assertEquals("wish_a.webp", promoted.imageCutoutPath)
        assertFalse(File(storagePaths.wishlistDir, "wish_a.webp").exists())
        val movedCutout = File(storagePaths.cutoutsDir, "wish_a.webp")
        assertTrue(movedCutout.exists())
        assertArrayEquals(bytesA, movedCutout.readBytes())
        assertArrayEquals(embA, repo.getGarmentEmbedding(promoted.id)!!.vectorFp16)
        assertEquals(closet.size + 1, vm.uiState.value.closetSize)

        // Delete wishB from wishlist cleans up wishlist file without adding to closet
        vm.deleteWishlistItem(wishB.id)
        advanceUntilIdle()

        assertEquals(1, repo.deleteWishlistCalls)
        assertTrue(vm.uiState.value.wishlistItems.isEmpty())
        assertFalse(File(storagePaths.wishlistDir, "wish_b.webp").exists())
        assertEquals(closet.size + 1, repo.getAllGarments().size)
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
                    storagePaths = storagePaths,
                    ioDispatcher = testDispatcher,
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

    @Test
    fun banditChangesSimulatorScores() {
        val simulator = StoreScannerSimulator()
        val closet = listOf(
            StoreScannerFixtures.makeGarment("b_blk_1", "Black Straight Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, formality = 3),
            StoreScannerFixtures.makeGarment("b_nvy_1", "Navy Straight Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.NAVY, formality = 3),
            StoreScannerFixtures.makeGarment("s_white_1", "White Court Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
            StoreScannerFixtures.makeGarment("s_black_1", "Black Leather Sneakers", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BLACK, formality = 3),
        )
        val closetEmbeddings = listOf(
            GarmentEmbedding("b_blk_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.85f))),
            GarmentEmbedding("b_nvy_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.80f))),
            GarmentEmbedding("s_white_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.75f))),
            GarmentEmbedding("s_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.70f))),
        )
        val candidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "White Casual Solid Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Casual Solid Shirt",
            primaryColor = ColorBucket.WHITE,
            formality = 3,
        )
        val vecPos = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val vecNeg = StoreScannerFixtures.vectorAtCosineFromBasis0(-1.0f)

        val baselineContext = ScoringContext.fromProfiles(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 0.0),
            nowEpochMs = 1_000_000L,
            profiles = StoreScannerFixtures.defaultColorProfiles(),
            totalLoggedWears = 30,
        )
        val baselineReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = vecPos,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = baselineContext,
        )

        val closetEmbMap = closetEmbeddings.associateBy { it.garmentId }
        val posTrainContext = baselineContext.copy(
            embeddingsByGarmentId = closetEmbMap + (candidate.id to GarmentEmbedding(candidate.id, Float16Codec.encodeEmbedding(vecPos))),
        )
        val negTrainContext = baselineContext.copy(
            embeddingsByGarmentId = closetEmbMap + (candidate.id to GarmentEmbedding(candidate.id, Float16Codec.encodeEmbedding(vecNeg))),
        )

        var trainedState = UserTasteModelState.initial()
        val targetBottom = closet[0]
        val targetFootwear = closet[2]
        val posFeatures = PersonalTasteBandit.extractFeatures(
            top = candidate,
            bottom = targetBottom,
            footwear = targetFootwear,
            context = posTrainContext,
        )
        val negFeatures = PersonalTasteBandit.extractFeatures(
            top = candidate,
            bottom = targetBottom,
            footwear = targetFootwear,
            context = negTrainContext,
        )
        repeat(15) {
            trainedState = PersonalTasteBandit.update(trainedState, posFeatures, OutfitRatingLevel.LOVE.reward)
            trainedState = PersonalTasteBandit.update(trainedState, negFeatures, OutfitRatingLevel.PASS.reward)
        }

        val trainedContext = baselineContext.copy(banditState = trainedState)
        val likedReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = vecPos,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = trainedContext,
        )
        val dislikedReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = vecNeg,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = trainedContext,
        )

        val baseCombo = baselineReport.topComboPreviews.first { it.bottom?.id == "b_blk_1" && it.footwear.id == "s_white_1" }
        val likedCombo = likedReport.topComboPreviews.first { it.bottom?.id == "b_blk_1" && it.footwear.id == "s_white_1" }
        val dislikedCombo = dislikedReport.topComboPreviews.first { it.bottom?.id == "b_blk_1" && it.footwear.id == "s_white_1" }

        assertEquals(50.0, baseCombo.personalScore, 1e-6)
        assertTrue("Expected liked personalScore > 50, got ${likedCombo.personalScore}", likedCombo.personalScore > baseCombo.personalScore)
        assertTrue("Expected disliked personalScore < 50, got ${dislikedCombo.personalScore}", dislikedCombo.personalScore < baseCombo.personalScore)
        assertTrue("Expected liked score (${likedCombo.score}) > base (${baseCombo.score})", likedCombo.score > baseCombo.score)
        assertTrue("Expected disliked score (${dislikedCombo.score}) < base (${baseCombo.score})", dislikedCombo.score < baseCombo.score)

        // When candidate.id is already present in scoringContext.embeddingsByGarmentId, retain it.
        val prePopulatedReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = vecPos,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = trainedContext.copy(
                embeddingsByGarmentId = mapOf(
                    candidate.id to GarmentEmbedding(candidate.id, Float16Codec.encodeEmbedding(vecNeg)),
                ),
            ),
        )
        val prePopulatedCombo = prePopulatedReport.topComboPreviews.first { it.bottom?.id == "b_blk_1" && it.footwear.id == "s_white_1" }
        assertEquals(dislikedCombo.score, prePopulatedCombo.score, 1e-6)
        assertTrue(baselineContext.embeddingsByGarmentId.isEmpty())
        assertTrue(trainedContext.embeddingsByGarmentId.isEmpty())
    }

    @Test
    fun viewmodelReactsToTasteModel() = runTest {
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val candidateFp16 = Float16Codec.encodeEmbedding(candidateVec)
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val closetEmbeddings = listOf(
            GarmentEmbedding("b_blk_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.85f))),
            GarmentEmbedding("b_nvy_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.80f))),
            GarmentEmbedding("s_white_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.75f))),
            GarmentEmbedding("s_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.70f))),
        )
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialEmbeddings = closetEmbeddings,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            initialWoreCount = 0,
            initialTasteModel = null,
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway()
        val uri = Uri.parse("content://picker/bandit_react_tee")
        val teePreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.WHITE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM, ColorBucket.LIGHT_GRAY),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = teePreset,
                embeddingFp16 = candidateFp16,
                normalizedEmbedding = candidateVec,
                suggestedPattern = GarmentPattern.SOLID,
                suggestedFabric = FabricClass.COTTON_KNIT,
                suggestedFit = GarmentFit.REGULAR,
                suggestedSlot = GarmentSlot.TOP,
                autoTagged = true,
                modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
                previewCutoutWebpBytes = StoreScannerFixtures.inMemoryWebpBytes(),
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { 1_000_000L },
        )
        advanceUntilIdle()

        vm.onImageSelected(uri)
        advanceUntilIdle()

        val baselineReport = vm.uiState.value.report!!
        val baselineTop = baselineReport.topComboPreviews.first()
        assertEquals(50.0, baselineTop.personalScore, 1e-6)

        val trainCandidate = vm.uiState.value.draft!!.toCandidateGarment()
        val trainContext = ScoringContext.fromProfiles(
            lane = OccasionLane.COLLEGE,
            weather = repo.getWeather()!!,
            nowEpochMs = 1_000_000L,
            profiles = StoreScannerFixtures.defaultColorProfiles(),
            embeddingsByGarmentId = closetEmbeddings.associateBy { it.garmentId } +
                (trainCandidate.id to GarmentEmbedding(trainCandidate.id, candidateFp16)),
        )
        val targetBottom = closet.first { it.id == "b_blk_1" }
        val targetFootwear = closet.first { it.id == "s_white_1" }
        val altBottom = closet.first { it.id == "b_olive" }
        val altFootwear = closet.first { it.id == "s_white_2" }
        val trainFeatures = PersonalTasteBandit.extractFeatures(
            top = trainCandidate,
            bottom = targetBottom,
            footwear = targetFootwear,
            context = trainContext,
        )
        val altFeatures = PersonalTasteBandit.extractFeatures(
            top = trainCandidate,
            bottom = altBottom,
            footwear = altFootwear,
            context = trainContext,
        )

        var positiveModel = UserTasteModelState.initial()
        var negativeModel = UserTasteModelState.initial()
        repeat(20) {
            positiveModel = PersonalTasteBandit.update(positiveModel, trainFeatures, OutfitRatingLevel.LOVE.reward)
        }
        repeat(10) {
            negativeModel = PersonalTasteBandit.update(negativeModel, trainFeatures, OutfitRatingLevel.PASS.reward)
            negativeModel = PersonalTasteBandit.update(negativeModel, altFeatures, OutfitRatingLevel.PASS.reward)
        }

        // Reactive taste model update recomputes report without rescanning
        repo.tasteModelFlow.value = positiveModel
        advanceUntilIdle()
        val positiveReport = vm.uiState.value.report!!
        val positiveTop = positiveReport.topComboPreviews.first()
        assertTrue("Expected personalScore > 50, got ${positiveTop.personalScore}", positiveTop.personalScore > 50.0)

        repo.tasteModelFlow.value = negativeModel
        advanceUntilIdle()
        val negativeReport = vm.uiState.value.report!!
        val negativeTop = negativeReport.topComboPreviews.first()
        assertTrue("Expected personalScore < 50, got ${negativeTop.personalScore}", negativeTop.personalScore < 50.0)
        assertTrue("Expected positive score (${positiveTop.score}) > negative (${negativeTop.score})", positiveTop.score > negativeTop.score)
        assertTrue("Expected negative score (${negativeTop.score}) < baseline (${baselineTop.score})", negativeTop.score < baselineTop.score)

        // Zero persistence or disk side effects from scanning or taste-model simulation
        assertEquals(0, repo.saveTasteModelCalls)
        assertEquals(0, repo.recordRatingCalls)
        assertEquals(0, repo.upsertGarmentCalls)
        assertEquals(0, repo.saveEmbeddingCalls)
        assertEquals(closet, repo.getAllGarments())
        assertEquals(closetEmbeddings, repo.getAllEmbeddings())
        assertTrue(repo.getAllPairEdges().isEmpty())
        assertEquals(negativeModel, repo.getUserTasteModel())
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `simulator applies injected NeuralCompatibilityScorer and embeddings`() {
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val normVec = FloatArray(768) { idx -> if (idx == 0) 1f else 0f }
        val unitBytes = Float16Codec.encodeEmbedding(normVec)
        val closetEmbeddings = closet.map { GarmentEmbedding(it.id, unitBytes) }
        val embeddingsMap = (closetEmbeddings +
            GarmentEmbedding(CandidateScanDraft.CANDIDATE_GARMENT_ID, unitBytes)).associateBy { it.garmentId }
        val candidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "Navy Solid Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Casual Solid Shirt",
            primaryColor = ColorBucket.NAVY,
        )
        var calls = 0
        val fakeNeural = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction {
                calls++
                return NeuralOutfitPrediction(neuralScore = 88.0)
            }
        }
        val simulator = StoreScannerSimulator(OutfitScoringEngine(neuralScorer = fakeNeural))
        val report = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = normVec,
            closet = closet,
            closetEmbeddings = closetEmbeddings,
            scoringContext = ScoringContext.fromProfiles(
                lane = OccasionLane.COLLEGE,
                weather = WeatherContext(tempC = 22.0),
                profiles = StoreScannerFixtures.defaultColorProfiles(),
                embeddingsByGarmentId = embeddingsMap,
            ),
        )
        assertTrue(calls > 0)
        assertTrue(report.topComboPreviews.isNotEmpty())
        assertEquals(88.0, report.topComboPreviews.first().neuralScore ?: -1.0, 1e-6)
    }

    @Test
    fun `simulator resolves StoreCheckVerdict and closestOwnedMatch accurately`() {
        val simulator = StoreScannerSimulator()
        val closet = StoreScannerFixtures.largeClosetWithLaundry()
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val candidate = StoreScannerFixtures.makeGarment(
            id = CandidateScanDraft.CANDIDATE_GARMENT_ID,
            name = "Black Solid Crewneck Tee",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.BLACK,
            formality = 2,
        )
        val baseContext = ScoringContext.fromProfiles(
            lane = OccasionLane.COLLEGE,
            weather = WeatherContext(tempC = 21.0, precipProb = 0.0),
            nowEpochMs = 1_000L,
            profiles = StoreScannerFixtures.defaultColorProfiles(),
        )

        // 1. Unique addition unlocking > 15 high-score outfits -> BUY
        val uniqueVec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS).apply { this[7] = 1f }
        val uniqueEmbeddings = listOf(
            GarmentEmbedding("t_white_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.80f))),
        )
        val buyReport = simulator.simulate(
            candidate = candidate.copy(primaryColor = ColorBucket.WHITE),
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = uniqueEmbeddings,
            scoringContext = baseContext,
        )
        assertEquals(StoreCheckVerdict.BUY, buyReport.verdict)
        assertEquals("t_white_1", buyReport.closestOwnedMatch?.garment?.id)
        assertEquals(0.80f, buyReport.closestOwnedMatch?.cosineSimilarity ?: 0f, 0.01f)

        // 2. Single > 90% redundant match -> SLEEP_ON_IT
        val singleMatchReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = listOf(
                GarmentEmbedding("t_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.94f))),
            ),
            scoringContext = baseContext,
        )
        assertEquals(StoreCheckVerdict.SLEEP_ON_IT, singleMatchReport.verdict)
        assertEquals("t_black_1", singleMatchReport.closestOwnedMatch?.garment?.id)

        // 3. Two > 90% redundant matches -> SKIP
        val strongSkipReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = candidateVec,
            closet = closet,
            closetEmbeddings = listOf(
                GarmentEmbedding("t_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.97f))),
                GarmentEmbedding("t_black_2", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.92f))),
            ),
            scoringContext = baseContext,
        )
        assertEquals(StoreCheckVerdict.SKIP, strongSkipReport.verdict)
        assertEquals("t_black_1", strongSkipReport.closestOwnedMatch?.garment?.id)

        // 4. Zero clean outfits in lane -> SKIP
        val blockedLaneReport = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = uniqueVec,
            closet = closet,
            closetEmbeddings = emptyList(),
            scoringContext = baseContext.copy(lane = OccasionLane.GYM),
        )
        assertEquals(0, blockedLaneReport.totalCleanOutfitsCount)
        assertEquals(StoreCheckVerdict.SKIP, blockedLaneReport.verdict)
        assertEquals("t_black_1", blockedLaneReport.closestSameSlotGarment?.id)
    }

    @Test
    fun `hang tag OCR extracts brand price fabric rain sensitivity and preserves edits`() = runTest {
        val repo = FakeScannerRepository(
            initialGarments = StoreScannerFixtures.largeClosetWithLaundry(),
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway()
        val garmentUri = Uri.parse("content://picker/rack_shirt")
        val linenTagUri = Uri.parse("content://picker/hang_tag_linen")
        val suedeTagUri = Uri.parse("content://picker/hang_tag_suede")

        gateway.analysisByUri[garmentUri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.WHITE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM),
                lightnessTier = LightnessTier.LIGHT,
                suggestedPreset = CategoryDefaults.findBySubCategory("Casual Solid Shirt")!!,
                suggestedFabric = FabricClass.COTTON_KNIT,
                suggestedSlot = GarmentSlot.TOP,
            ),
        )
        gateway.hangTagByUri[linenTagUri] = Result.success(
            CareTagInfo(
                rawText = "Massimo Dutti\n$89.00\n60% Linen / 40% Cotton",
                fibers = listOf(CareTagFiber("Linen", 60), CareTagFiber("Cotton", 40)),
                inferredFabric = FabricClass.OXFORD_POPLIN,
                inferredRainSensitive = false,
                brandName = "Massimo Dutti",
                retailPriceAmount = 89.0,
                retailCurrencyCode = "USD",
            ),
        )
        gateway.hangTagByUri[suedeTagUri] = Result.success(
            CareTagInfo(
                rawText = "100% Suede",
                fibers = listOf(CareTagFiber("Suede", 100)),
                inferredFabric = FabricClass.LEATHER_SUEDE,
                inferredRainSensitive = true,
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { 10_000L },
        )
        advanceUntilIdle()

        vm.onImageSelected(garmentUri)
        advanceUntilIdle()
        assertEquals(StoreScannerStage.REPORT, vm.uiState.value.stage)

        vm.scanHangTag(linenTagUri)
        advanceUntilIdle()

        assertEquals("Massimo Dutti", vm.uiState.value.brandNoteInput)
        assertEquals("$89", vm.uiState.value.priceNoteInput)
        assertEquals(FabricClass.OXFORD_POPLIN, vm.uiState.value.draft!!.selectedFabric)
        assertFalse(vm.uiState.value.draft!!.rainSensitive)

        // Second scan with null brand & price must preserve Massimo Dutti / $89 while setting suede + rainSensitive
        vm.scanHangTag(suedeTagUri)
        advanceUntilIdle()
        assertEquals("Massimo Dutti", vm.uiState.value.brandNoteInput)
        assertEquals("$89", vm.uiState.value.priceNoteInput)
        assertEquals(FabricClass.LEATHER_SUEDE, vm.uiState.value.draft!!.selectedFabric)
        assertTrue(vm.uiState.value.draft!!.rainSensitive)
    }

    @Test
    fun `mirror 800ms stillness tracker resets on framing drop or motion and triggers auto capture at 800ms`() = runTest {
        var nowMs = 1_000L
        var currentVisible = true
        var analysisCalls = 0
        val repo = FakeScannerRepository(
            initialGarments = StoreScannerFixtures.largeClosetWithLaundry(),
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway().apply {
            framingAssessmentHandler = {
                MirrorFramingAssessment(
                    isFullBodyVisible = currentVisible,
                    confidence = if (currentVisible) 0.94f else 0.25f,
                    message = if (currentVisible) "Hold steady" else "Step back",
                )
            }
            mirrorCheckHandler = { _, _, _, _ ->
                analysisCalls++
                LiveMirrorCheckResult(
                    matchedPieces = listOf(
                        MirrorMatchedPiece(
                            slot = GarmentSlot.TOP,
                            matchedGarmentId = "t_white_1",
                            matchedTitle = "White Crew Tee",
                            cosineSimilarity = 0.91f,
                            matchedCloset = true,
                        ),
                    ),
                    overallScore = 88.0,
                    summary = "Balanced neutral fit",
                    swapSuggestion = MirrorSwapSuggestion(
                        slotToSwap = GarmentSlot.FOOTWEAR,
                        suggestedGarmentId = "s_white_1",
                        suggestedTitle = "White Court Sneakers",
                        scoreDelta = 6.5,
                        reason = "Brightens contrast with trousers",
                    ),
                    isFullBodyFraming = true,
                )
            }
        }

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            clockMs = { nowMs },
        )
        advanceUntilIdle()

        vm.selectTab(StoreScannerTab.MIRROR_CHECK)
        advanceUntilIdle()
        assertEquals(StoreScannerTab.MIRROR_CHECK, vm.uiState.value.activeTab)
        assertEquals(MirrorCheckStage.PREVIEW_FRAMING, vm.uiState.value.mirrorStage)

        // 1. Initial steady frame at t=1000ms -> hold starts, not triggered yet
        assertFalse(vm.updateMirrorFramingTick(isFullBodyVisible = true, confidence = 0.9f, motionDelta = 0.01f, nowEpochMs = 1_000L))
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.mirrorStillness.elapsedStillMs)

        // 2. At t=1450ms -> 450ms elapsed (< 800ms)
        assertFalse(vm.updateMirrorFramingTick(isFullBodyVisible = true, confidence = 0.9f, motionDelta = 0.01f, nowEpochMs = 1_450L))
        advanceUntilIdle()
        assertEquals(450L, vm.uiState.value.mirrorStillness.elapsedStillMs)

        // 3. Full-body framing drops at t=1500ms -> resets to 0
        assertFalse(vm.updateMirrorFramingTick(isFullBodyVisible = false, confidence = 0.2f, motionDelta = 0.01f, nowEpochMs = 1_500L))
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.mirrorStillness.elapsedStillMs)
        assertNull(vm.uiState.value.mirrorStillness.holdStartEpochMs)

        // 4. Re-acquired at t=2000ms, then excessive movement at t=2500ms -> resets to 0
        assertFalse(vm.updateMirrorFramingTick(isFullBodyVisible = true, confidence = 0.9f, motionDelta = 0.01f, nowEpochMs = 2_000L))
        assertFalse(vm.updateMirrorFramingTick(isFullBodyVisible = true, confidence = 0.9f, motionDelta = 0.25f, nowEpochMs = 2_500L))
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.mirrorStillness.elapsedStillMs)
        assertNull(vm.uiState.value.mirrorStillness.holdStartEpochMs)

        // 5. Re-acquired at t=3000ms and held steady past 800ms via processMirrorPreviewFrame -> auto-triggers analysis!
        currentVisible = true
        nowMs = 3_000L
        vm.processMirrorPreviewFrame(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), motionDelta = 0.01f, nowEpochMs = 3_000L)
        advanceUntilIdle()
        assertEquals(MirrorCheckStage.PREVIEW_FRAMING, vm.uiState.value.mirrorStage)
        assertEquals(0, analysisCalls)

        nowMs = 3_800L
        vm.processMirrorPreviewFrame(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), motionDelta = 0.01f, nowEpochMs = 3_800L)
        advanceUntilIdle()

        assertEquals(1, analysisCalls)
        assertEquals(MirrorCheckStage.RESULT, vm.uiState.value.mirrorStage)
        val result = vm.uiState.value.mirrorCheckResult!!
        assertEquals(88.0, result.overallScore, 1e-6)
        assertEquals("s_white_1", result.swapSuggestion?.suggestedGarmentId)
    }

    @Test
    fun `speech gateway applies brand note and mirror lane voice query`() = runTest {
        val speechGateway = object : ScannerSpeechGateway {
            override val activeEngine = AtelierSpeechEngineKind.MOONSHINE_TINY
            override suspend fun isAvailable(): Boolean = true
            override fun listen(): Flow<AtelierSpeechStatus> = flowOf(
                AtelierSpeechStatus(
                    engine = AtelierSpeechEngineKind.MOONSHINE_TINY,
                    isListening = false,
                    finalTranscript = "Date night outfit",
                ),
            )
            override fun stop() = Unit
        }
        val vm = StoreScannerViewModel(
            repository = FakeScannerRepository(initialGarments = StoreScannerFixtures.largeClosetWithLaundry()),
            scannerGateway = FakeStoreScannerGateway(),
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
            speechGateway = speechGateway,
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.speechAvailable)

        vm.toggleSpeechDictation()
        advanceUntilIdle()
        assertEquals("Date night outfit", vm.uiState.value.speechStatus.finalTranscript)

        vm.applyVoiceTranscriptToMirrorQuery("Date night outfit")
        advanceUntilIdle()
        assertEquals(OccasionLane.DATE, vm.uiState.value.selectedLane)

        vm.applyVoiceTranscriptToBrandNote("Uniqlo U")
        advanceUntilIdle()
        assertEquals("Uniqlo U", vm.uiState.value.brandNoteInput)
    }

    @Test
    fun `simulate computes over-0_85 nearDuplicates dependency warning costPerWear and careRisk`() {
        val simulator = StoreScannerSimulator(OutfitScoringEngine.Default)
        val vecA = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == 0) 1f else 0f }
        val vec087 = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx ->
            when (idx) {
                0 -> 0.87f
                1 -> kotlin.math.sqrt(1f - 0.87f * 0.87f)
                else -> 0f
            }
        }
        val vecOther = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { idx -> if (idx == 2) 1f else 0f }

        val ownedTwin = Garment(
            id = "t_twin",
            name = "Black Knit Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Knit Tee",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
            totalWears = 6,
        )
        val bottleneckBottom = Garment(
            id = "b_only",
            name = "Single Charcoal Chino",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Chino",
            primaryColor = ColorBucket.CHARCOAL,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fit = GarmentFit.SLIM,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
        )
        val sneaker = Garment(
            id = "s_white",
            name = "White Leather Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Minimalist Sneaker",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
            isVersatileBridge = true,
        )
        val extraShoe = Garment(
            id = "s_boot",
            name = "Black Derby",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Derby",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.LEATHER_SUEDE,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
        )
        val candidate = Garment(
            id = "cand_tee",
            name = "Candidate Heavy Tee",
            slot = GarmentSlot.TOP,
            subCategory = "Crewneck Tee",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
        )
        val closet = listOf(ownedTwin, bottleneckBottom, sneaker, extraShoe)
        val embeddings = listOf(
            GarmentEmbedding("t_twin", Float16Codec.encodeEmbedding(vec087)),
            GarmentEmbedding("b_only", Float16Codec.encodeEmbedding(vecOther)),
            GarmentEmbedding("s_white", Float16Codec.encodeEmbedding(vecOther)),
            GarmentEmbedding("s_boot", Float16Codec.encodeEmbedding(vecOther)),
        )
        val context = ScoringContext.fromProfiles(
            lane = OccasionLane.REGULAR,
            weather = WeatherContext(tempC = 20.0, precipProb = 10.0),
            nowEpochMs = 1_000_000L,
            profiles = emptyList(),
            pairEdges = emptyList(),
            totalLoggedWears = 10,
            embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
        )

        val report = simulator.simulate(
            candidate = candidate,
            candidateNormalizedEmbedding = vecA,
            closet = closet,
            closetEmbeddings = embeddings,
            scoringContext = context,
            retailPriceAmount = 78.0,
            careTagInfo = CareTagInfo(
                rawText = "100% Silk Dry Clean Only",
                careWarnings = listOf("Dry clean recommended"),
            ),
        )

        // 0.87 is <= 0.90 legacy threshold but > 0.85 near-duplicate threshold
        assertTrue(report.redundantMatches.isEmpty())
        assertEquals(1, report.nearDuplicates.size)
        assertEquals("t_twin", report.nearDuplicates.single().garment.id)
        assertEquals(6, report.nearDuplicates.single().totalWears)

        val verdict = report.fittingRoomVerdict!!
        assertEquals(FittingRoomVerdictTier.SKIP, verdict.tier)
        assertEquals("b_only", verdict.singlePointDependency?.bottleneckGarment?.id)
        assertEquals(100.0, verdict.singlePointDependency!!.dependencySharePct, 0.01)
        assertNotNull(verdict.projectedCostPerWear)
        assertTrue(verdict.projectedCostPerWear!! > 0.0)
        assertTrue(verdict.careRiskWarnings.contains("Dry clean recommended"))
    }

    @Test
    fun `viewmodel updates FittingRoomVerdict live from price note and OCR hang tag`() = runTest {
        val repo = FakeScannerRepository(initialGarments = StoreScannerFixtures.largeClosetWithLaundry())
        val gateway = FakeStoreScannerGateway()
        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            storagePaths = storagePaths,
            ioDispatcher = testDispatcher,
        )
        advanceUntilIdle()

        val uri = Uri.parse("content://media/external/images/media/44")
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.OLIVE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OLIVE),
                lightnessTier = LightnessTier.MID,
                suggestedPreset = CategoryDefaults.forSlot(GarmentSlot.TOP).first(),
                embeddingFp16 = Float16Codec.encodeEmbedding(
                    FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 5) 1f else 0f },
                ),
                normalizedEmbedding = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 5) 1f else 0f },
                suggestedFabric = FabricClass.COTTON_KNIT,
                autoTagged = true,
            ),
        )

        vm.onImageSelected(uri)
        advanceUntilIdle()
        assertEquals(StoreScannerStage.REPORT, vm.uiState.value.stage)

        vm.updatePriceNote("$90")
        vm.applyHangTagResult(
            CareTagInfo(
                rawText = "100% Silk · Dry Clean Only · $90",
                brandName = "Theory",
                retailPriceAmount = 90.0,
                careWarnings = listOf("Dry clean only"),
            ),
        )
        advanceUntilIdle()

        val verdict = vm.uiState.value.report?.fittingRoomVerdict
        assertNotNull(verdict)
        assertNotNull(verdict!!.projectedCostPerWear)
        assertTrue(verdict.careRiskWarnings.contains("Dry clean only"))
    }
}
