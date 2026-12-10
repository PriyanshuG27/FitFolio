package com.fitfolio.feature.scanner

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.LiveMirrorCheckResult
import com.fitfolio.core.model.MirrorMatchedPiece
import com.fitfolio.core.model.MirrorSwapSuggestion
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.theme.FitFolioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreScannerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val mainTestDispatcher = UnconfinedTestDispatcher()
    private lateinit var storagePaths: StoragePaths

    @Before
    fun setUp() {
        Dispatchers.setMain(mainTestDispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storagePaths = StoragePaths.fromContext(context, databaseName = "scanner_screen_test.db").apply {
            cutoutsDir.deleteRecursively()
            wishlistDir.deleteRecursively()
            ensureDirectories()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        storagePaths.cutoutsDir.deleteRecursively()
        storagePaths.wishlistDir.deleteRecursively()
    }

    @Test
    fun captureStageDisplaysCtasAndWifiModelPrompt() {
        var galleryClicked = false
        var cameraPermissionClicked = false
        var downloadClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        stage = StoreScannerStage.CAPTURE,
                        cameraPermission = ScannerCameraPermissionState.NOT_REQUESTED,
                        closetSize = 14,
                        modelsStatus = MlModelsStatus(visionReady = false),
                    ),
                    onRequestCameraPermission = { cameraPermissionClicked = true },
                    onOpenAppSettings = {},
                    onPickFromGallery = { galleryClicked = true },
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = { downloadClicked = true },
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = {},
                    onDismissError = {},
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.onNodeWithText("BUY CHECK").assertIsDisplayed()
        composeRule.onNodeWithText("Should I Buy This?").assertIsDisplayed()
        composeRule.onNodeWithText("Scan a store rack item").assertIsDisplayed()
        composeRule.onNodeWithText("Download AI Models").performClick()
        composeRule.onNodeWithText("Import via Photo Picker").performClick()
        composeRule.onNodeWithText("Enable Camera").performClick()

        assertTrue(downloadClicked)
        assertTrue(galleryClicked)
        assertTrue(cameraPermissionClicked)
    }

    @Test
    fun reportStageRendersHeadlineRedundancyLaneSwitchAndZeroDiskLeaks() {
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val closet = StoreScannerFixtures.largeClosetWithLaundry() + StoreScannerFixtures.makeGarment(
            id = "t_oxford_f3",
            name = "White Oxford Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Casual Solid Shirt",
            primaryColor = ColorBucket.WHITE,
            formality = 3,
        )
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
        val uri = Uri.parse("content://picker/black_tee")
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.BLACK,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.NAVY),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
                embeddingFp16 = Float16Codec.encodeEmbedding(candidateVec),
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
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        val openedGarmentIds = mutableListOf<String>()

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = state,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectTab = vm::selectTab,
                    onSelectLane = vm::selectLane,
                    onSelectPrimaryColor = vm::selectPrimaryColor,
                    onSelectSecondaryColor = vm::selectSecondaryColor,
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectCategoryPreset = vm::selectCategoryPreset,
                    onUpdateCustomSubCategory = vm::updateCustomSubCategory,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateFabric = vm::updateFabric,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleMoreAttributes = vm::toggleShowMoreAttributes,
                    onUpdateBrandNote = vm::updateBrandNote,
                    onUpdatePriceNote = vm::updatePriceNote,
                    onSaveToWishlist = { vm.saveCurrentScanToWishlist() },
                    onSelectCompareCandidateA = vm::selectCompareCandidateA,
                    onSelectCompareCandidateB = vm::selectCompareCandidateB,
                    onBoughtThis = { vm.promoteWishlistItemToCloset(it) },
                    onDeleteWishlistItem = vm::deleteWishlistItem,
                    onDownloadModelsOnWifi = vm::downloadModelsOnWifi,
                    onCancelDownloads = vm::cancelModelDownloads,
                    onResetScan = vm::resetScan,
                    onOpenGarmentDetail = { openedGarmentIds.add(it) },
                    onDismissError = vm::dismissError,
                    onDismissStatusMessage = vm::dismissStatusMessage,
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.runOnUiThread {
            vm.onImageSelected(uri)
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("outfits >= 82", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        val initialCount = vm.uiState.value.report!!.unlocked82PlusCount
        val totalCleanCount = vm.uiState.value.report!!.totalCleanOutfitsCount
        assertTrue(initialCount > 15)
        composeRule.onNodeWithTag("scanner_verdict_headline").assertTextEquals("SKIP").assertIsDisplayed()
        composeRule.onNodeWithText("STORE PIECE").assertIsDisplayed()
        composeRule.onNodeWithText("OWNED MATCH").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_blunt_ledger")
            .assertTextEquals("+$totalCleanCount Clean Outfits · 97% Twin · Rain Safe")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_versatility_gauge").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_versatility_counter").assertIsDisplayed()
        composeRule.onNodeWithText("Unlocks $initialCount outfits >= 82").assertIsDisplayed()
        composeRule.onNodeWithText("Skip unless replacing").assertIsDisplayed()
        composeRule.onNodeWithText("97% match").assertIsDisplayed()

        // Tap an owned redundant item to navigate to detail
        composeRule.onAllNodesWithText("Black Boxy Tee").onFirst().performClick()
        assertEquals(listOf("t_black_1"), openedGarmentIds)

        // Switch OccasionLane to Gym -> instant re-simulation updates headline
        composeRule.onNodeWithText("Gym").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Unlocks 0 outfits >= 82").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Unlocks 0 outfits >= 82").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_verdict_headline").assertTextEquals("SKIP").assertIsDisplayed()

        // Zero files written to cutouts/
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())

        // Reset via "Scan Another" clears ephemeral bytes & returns to CAPTURE
        composeRule.onNodeWithText("Scan Another").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Scan a store rack item").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(vm.uiState.value.previewCutoutWebpBytes)
        assertNull(vm.uiState.value.normalizedEmbedding)
        assertNull(vm.uiState.value.embeddingFp16)
        assertTrue(storagePaths.cutoutsDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun wishlistSaveCompareAndBoughtThisFlowWorksEndToEnd() {
        val uniqueVec = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS).apply { this[4] = 1f }
        val bytes = StoreScannerFixtures.inMemoryWebpBytes()
        val existingWishPath = WishlistCutoutStorage.writeCutoutWebp(
            storagePaths.wishlistDir,
            "wish_dress.webp",
            bytes,
        )
        val existingDressWish = StoreScannerFixtures.makeWishlistItem(
            id = "wish_dress",
            slot = GarmentSlot.ONE_PIECE,
            subCategory = "Dress",
            primaryColor = ColorBucket.NAVY,
            warmth = WarmthTier.LIGHT,
            fit = GarmentFit.REGULAR,
            fabric = FabricClass.COTTON_KNIT,
            occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
            cutoutPath = existingWishPath,
            priceNote = "$45",
            brandNote = "Everlane",
            addedEpochMs = 5_000L,
        )
        val closet = StoreScannerFixtures.mixedClosetWithOnePieceAndAccessory()
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles() +
                UserColorProfile(ColorBucket.OLIVE, faceModifier = 0.8),
            initialWishlistItems = listOf(existingDressWish),
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway()
        val uri = Uri.parse("content://picker/olive_overshirt")
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.OLIVE,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.OLIVE, ColorBucket.CHARCOAL, ColorBucket.NAVY),
                lightnessTier = LightnessTier.MID,
                suggestedPreset = CategoryDefaults.findBySubCategory("Overshirt/Shacket")!!,
                embeddingFp16 = Float16Codec.encodeEmbedding(uniqueVec),
                normalizedEmbedding = uniqueVec,
                suggestedSlot = GarmentSlot.LAYER,
                autoTagged = true,
                previewCutoutWebpBytes = bytes,
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = Dispatchers.Unconfined,
            clockMs = { 20_000L },
            initialLane = OccasionLane.COLLEGE,
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = state,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectTab = vm::selectTab,
                    onSelectLane = vm::selectLane,
                    onSelectPrimaryColor = vm::selectPrimaryColor,
                    onSelectSecondaryColor = vm::selectSecondaryColor,
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectCategoryPreset = vm::selectCategoryPreset,
                    onUpdateCustomSubCategory = vm::updateCustomSubCategory,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateFabric = vm::updateFabric,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleMoreAttributes = vm::toggleShowMoreAttributes,
                    onUpdateBrandNote = vm::updateBrandNote,
                    onUpdatePriceNote = vm::updatePriceNote,
                    onSaveToWishlist = { vm.saveCurrentScanToWishlist() },
                    onSelectCompareCandidateA = vm::selectCompareCandidateA,
                    onSelectCompareCandidateB = vm::selectCompareCandidateB,
                    onBoughtThis = { vm.promoteWishlistItemToCloset(it) },
                    onDeleteWishlistItem = vm::deleteWishlistItem,
                    onDownloadModelsOnWifi = vm::downloadModelsOnWifi,
                    onCancelDownloads = vm::cancelModelDownloads,
                    onResetScan = vm::resetScan,
                    onOpenGarmentDetail = {},
                    onDismissError = vm::dismissError,
                    onDismissStatusMessage = vm::dismissStatusMessage,
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        // Scan an item and save to Wishlist with brand & price notes
        composeRule.runOnUiThread {
            vm.onImageSelected(uri)
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Save to Wishlist").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("scanner_verdict_headline").assertTextEquals("BUY").assertIsDisplayed()
        composeRule.onNodeWithText("STORE PIECE").assertIsDisplayed()
        composeRule.onNodeWithText("OWNED MATCH").assertIsDisplayed()
        composeRule.onNodeWithText("Beige Linen Overshirt").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_brand_note_input")
            .performScrollTo()
            .performTextReplacement("COS")
        composeRule.onNodeWithTag("scanner_price_note_input")
            .performScrollTo()
            .performTextReplacement("$68")
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.brandNoteInput == "COS" &&
                vm.uiState.value.priceNoteInput == "$68"
        }
        assertNull(vm.uiState.value.errorMessage)

        composeRule.onNodeWithTag("scanner_save_to_wishlist_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)

        try {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                val state = vm.uiState.value
                state.errorMessage != null || (
                    state.wishlistItems.size == 2 &&
                        state.savedWishlistItemId != null &&
                        composeRule.onAllNodesWithText("Saved · View Wishlist").fetchSemanticsNodes().isNotEmpty()
                    )
            }
        } catch (t: Throwable) {
            val s = vm.uiState.value
            throw AssertionError(
                "Save to Wishlist timed out: stage=${s.stage}, tab=${s.activeTab}, " +
                    "err=${s.errorMessage}, savedId=${s.savedWishlistItemId}, count=${s.wishlistItems.size}, " +
                    "saving=${s.isSavingToWishlist}, brand='${s.brandNoteInput}', price='${s.priceNoteInput}', " +
                    "status=${s.statusMessage}",
                t,
            )
        }
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(2, vm.uiState.value.wishlistItems.size)
        assertTrue(vm.uiState.value.savedWishlistItemId != null)
        composeRule.onNodeWithTag("scanner_saved_view_wishlist_button").performScrollTo().assertIsDisplayed()
        assertEquals("COS", vm.uiState.value.wishlistItems.first().brandNote)
        assertEquals("$68", vm.uiState.value.wishlistItems.first().priceNote)
        assertTrue("cutoutsDir must still be empty", storagePaths.cutoutsDir.listFiles().isNullOrEmpty())

        // Switch to Wishlist tab and verify 2-up Side-by-Side Comparison card
        composeRule.onNodeWithText("WISHLIST (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_tab_wishlist").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.activeTab == StoreScannerTab.WISHLIST &&
                composeRule.onAllNodesWithText("Compare A vs B").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wishlist_comparison_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Compare A vs B").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("Winner:", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        assertEquals(2, composeRule.onAllNodesWithText("Bought This").fetchSemanticsNodes().size)

        // Tap 1-tap "Bought This" on first wishlist card -> promotes to garments & moves cutout
        val firstWishlistId = vm.uiState.value.wishlistItems.first().id
        composeRule.onNodeWithTag("wishlist_bought_this_$firstWishlistId")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        try {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                val state = vm.uiState.value
                state.errorMessage != null || (
                    state.wishlistItems.size == 1 &&
                        state.wishlistItems.none { it.id == firstWishlistId } &&
                        composeRule.onAllNodesWithText("Remove").fetchSemanticsNodes().size == 1
                    )
            }
        } catch (t: Throwable) {
            val s = vm.uiState.value
            throw AssertionError(
                "Bought This timed out: err=${s.errorMessage}, promoting=${s.promotingWishlistId}, " +
                    "count=${s.wishlistItems.size}, closet=${s.closetSize}, status=${s.statusMessage}",
                t,
            )
        }
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(closet.size + 1, repo.garmentsFlow.value.size)

        // Tap "Remove" on the remaining wishlist item -> deletes row and cleans up file
        val remainingWishlistId = vm.uiState.value.wishlistItems.single().id
        composeRule.onNodeWithTag("wishlist_remove_$remainingWishlistId")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val state = vm.uiState.value
            state.errorMessage != null || state.wishlistItems.isEmpty()
        }
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(vm.uiState.value.wishlistItems.isEmpty())
        assertFalse(File(storagePaths.wishlistDir, "wish_dress.webp").exists())
    }

    @Test
    fun analyzingStageRendersScanVeilAndCaptionsWithoutBlockingTestClock() {
        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        activeTab = StoreScannerTab.SCAN,
                        stage = StoreScannerStage.ANALYZING,
                        closetSize = 10,
                    ),
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = {},
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = {},
                    onDismissError = {},
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scanner_analyzing_scan_veil").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_analyzing_caption").assertIsDisplayed()
        composeRule.onNodeWithText("Evaluating against your whole closet...").assertIsDisplayed()
    }

    @Test
    fun scannerTabPillDisplaysScannerWishlistBadgeCountAndSelectionState() {
        val wishA = StoreScannerFixtures.makeWishlistItem(
            id = "wish_tab_a",
            slot = GarmentSlot.LAYER,
            primaryColor = ColorBucket.OLIVE,
        )
        val wishB = StoreScannerFixtures.makeWishlistItem(
            id = "wish_tab_b",
            slot = GarmentSlot.TOP,
            primaryColor = ColorBucket.WHITE,
        )
        val repo = FakeScannerRepository(
            initialGarments = StoreScannerFixtures.largeClosetWithLaundry(),
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            initialWishlistItems = listOf(wishA, wishB),
            storagePaths = storagePaths,
        )
        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = FakeStoreScannerGateway(),
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            ioDispatcher = Dispatchers.Unconfined,
            clockMs = { 30_000L },
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = state,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectTab = vm::selectTab,
                    onSelectLane = vm::selectLane,
                    onSelectPrimaryColor = vm::selectPrimaryColor,
                    onSelectSecondaryColor = vm::selectSecondaryColor,
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectCategoryPreset = vm::selectCategoryPreset,
                    onUpdateCustomSubCategory = vm::updateCustomSubCategory,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateFabric = vm::updateFabric,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleMoreAttributes = vm::toggleShowMoreAttributes,
                    onDownloadModelsOnWifi = vm::downloadModelsOnWifi,
                    onCancelDownloads = vm::cancelModelDownloads,
                    onResetScan = vm::resetScan,
                    onOpenGarmentDetail = {},
                    onDismissError = vm::dismissError,
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.wishlistItems.size == 2 &&
                composeRule.onAllNodesWithText("WISHLIST (2)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("STORE BUY").assertIsDisplayed()
        composeRule.onNodeWithText("MIRROR CHECK").assertIsDisplayed()
        composeRule.onNodeWithText("WISHLIST (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_tab_scan").assertIsSelected()
        composeRule.onNodeWithTag("scanner_tab_mirror_check").assertIsNotSelected()
        composeRule.onNodeWithTag("scanner_tab_wishlist").assertIsNotSelected()

        composeRule.onNodeWithTag("scanner_tab_mirror_check").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scanner_tab_mirror_check").assertIsSelected()
        composeRule.onNodeWithTag("scanner_tab_scan").assertIsNotSelected()

        composeRule.onNodeWithTag("scanner_tab_wishlist").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scanner_tab_wishlist").assertIsSelected()
        composeRule.onNodeWithTag("scanner_tab_mirror_check").assertIsNotSelected()
    }

    @Test
    fun reportStageDisplaysSleepOnItVerdictAndRainRiskForSingleMatchSuedeFootwear() {
        val candidateVec = StoreScannerFixtures.vectorAtCosineFromBasis0(1.0f)
        val closet = StoreScannerFixtures.largeClosetWithLaundry() + StoreScannerFixtures.makeGarment(
            id = "t_oxford_f3",
            name = "White Oxford Shirt",
            slot = GarmentSlot.TOP,
            subCategory = "Casual Solid Shirt",
            primaryColor = ColorBucket.WHITE,
            formality = 3,
        )
        val embeddings = listOf(
            GarmentEmbedding("s_black_1", Float16Codec.encodeEmbedding(StoreScannerFixtures.vectorAtCosineFromBasis0(0.93f))),
        )
        val repo = FakeScannerRepository(
            initialGarments = closet,
            initialEmbeddings = embeddings,
            initialColorProfiles = StoreScannerFixtures.defaultColorProfiles(),
            storagePaths = storagePaths,
        )
        val gateway = FakeStoreScannerGateway()
        val uri = Uri.parse("content://picker/black_suede_boot")
        gateway.analysisByUri[uri] = Result.success(
            EphemeralGarmentAnalysis(
                primaryColor = ColorBucket.BLACK,
                secondaryColor = null,
                top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL),
                lightnessTier = LightnessTier.DARK,
                suggestedPreset = CategoryDefaults.findBySubCategory("Chelsea/Leather Boots")!!,
                embeddingFp16 = Float16Codec.encodeEmbedding(candidateVec),
                normalizedEmbedding = candidateVec,
                suggestedPattern = GarmentPattern.SOLID,
                suggestedFabric = FabricClass.LEATHER_SUEDE,
                suggestedFit = GarmentFit.REGULAR,
                suggestedSlot = GarmentSlot.FOOTWEAR,
                suggestedRainSensitive = true,
                autoTagged = true,
                previewCutoutWebpBytes = StoreScannerFixtures.inMemoryWebpBytes(),
            ),
        )

        val vm = StoreScannerViewModel(
            repository = repo,
            scannerGateway = gateway,
            modelManager = FakeScannerModelManager(MlModelsStatus(visionReady = true)),
            storagePaths = storagePaths,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = state,
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = vm::selectLane,
                    onSelectPrimaryColor = vm::selectPrimaryColor,
                    onSelectSecondaryColor = vm::selectSecondaryColor,
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectCategoryPreset = vm::selectCategoryPreset,
                    onUpdateCustomSubCategory = vm::updateCustomSubCategory,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateFabric = vm::updateFabric,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleMoreAttributes = vm::toggleShowMoreAttributes,
                    onDownloadModelsOnWifi = vm::downloadModelsOnWifi,
                    onCancelDownloads = vm::cancelModelDownloads,
                    onResetScan = vm::resetScan,
                    onOpenGarmentDetail = {},
                    onDismissError = vm::dismissError,
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.runOnUiThread {
            vm.onImageSelected(uri)
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("SLEEP ON IT").fetchSemanticsNodes().isNotEmpty()
        }

        val totalCleanCount = vm.uiState.value.report!!.totalCleanOutfitsCount
        composeRule.onNodeWithTag("scanner_verdict_headline").assertTextEquals("SLEEP ON IT").assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_blunt_ledger")
            .assertTextEquals("+$totalCleanCount Clean Outfits · 93% Twin · Rain Risk")
            .assertIsDisplayed()
        composeRule.onNodeWithText("1 similar item already in closet").assertIsDisplayed()
    }

    @Test
    fun mirrorCheckFramingAndResultAndHangTagControlsRenderCleanly() {
        val mirrorResult = LiveMirrorCheckResult(
            matchedPieces = listOf(
                MirrorMatchedPiece(
                    slot = GarmentSlot.TOP,
                    matchedGarmentId = "t_oxford",
                    matchedTitle = "Navy Oxford Shirt",
                    cosineSimilarity = 0.91f,
                    matchedCloset = true,
                ),
                MirrorMatchedPiece(
                    slot = GarmentSlot.BOTTOM,
                    matchedGarmentId = null,
                    matchedTitle = "Ecru Chinos",
                    cosineSimilarity = 0.72f,
                    matchedCloset = false,
                ),
            ),
            overallScore = 87.0,
            summary = "Clean proportions for College lane",
            swapSuggestion = MirrorSwapSuggestion(
                slotToSwap = GarmentSlot.FOOTWEAR,
                suggestedGarmentId = "s_loafers",
                suggestedTitle = "Brown Leather Loafers",
                scoreDelta = 9.0,
                reason = "Matches structured collar formality",
            ),
            isFullBodyFraming = true,
        )
        var openedDetailId: String? = null
        var resetClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        activeTab = StoreScannerTab.MIRROR_CHECK,
                        mirrorStage = MirrorCheckStage.RESULT,
                        mirrorCheckResult = mirrorResult,
                        selectedLane = OccasionLane.COLLEGE,
                        speechAvailable = true,
                        speechStatus = AtelierSpeechStatus(
                            engine = AtelierSpeechEngineKind.GENAI_AICORE,
                            isListening = false,
                        ),
                    ),
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = {},
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = { openedDetailId = it },
                    onDismissError = {},
                    onResetMirrorCheck = { resetClicked = true },
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.onNodeWithText("87 / 100").assertIsDisplayed()
        composeRule.onNodeWithText("Clean proportions for College lane").assertIsDisplayed()
        composeRule.onNodeWithText("Navy Oxford Shirt").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("91% CLOSET MATCH").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("72% SIMILARITY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mirror_swap_delta").performScrollTo().assertTextEquals("+9 PTS")
        composeRule.onNodeWithText("Brown Leather Loafers").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Matches structured collar formality").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("mirror_swap_view_piece_button").performScrollTo().performClick()
        assertEquals("s_loafers", openedDetailId)

        composeRule.onNodeWithTag("mirror_reset_button").performScrollTo().performClick()
        assertTrue(resetClicked)
    }

    @Test
    fun reportStageRendersScanHangTagButtonAndParsedLedger() {
        val analysis = EphemeralGarmentAnalysis(
            primaryColor = ColorBucket.WHITE,
            secondaryColor = null,
            top3ColorCandidates = listOf(ColorBucket.WHITE, ColorBucket.OFF_WHITE_CREAM),
            lightnessTier = LightnessTier.LIGHT,
            suggestedPreset = CategoryDefaults.findBySubCategory("Casual Solid Shirt")!!,
            suggestedFabric = FabricClass.OXFORD_POPLIN,
            suggestedSlot = GarmentSlot.TOP,
        )
        val draft = CandidateScanDraft.fromAnalysis(analysis)
        val report = StoreScannerSimulator().simulate(
            candidate = draft.toCandidateGarment(),
            candidateNormalizedEmbedding = null,
            closet = StoreScannerFixtures.largeClosetWithLaundry(),
            closetEmbeddings = emptyList(),
            scoringContext = com.fitfolio.core.model.ScoringContext(lane = OccasionLane.COLLEGE),
        )
        var scanHangTagClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        activeTab = StoreScannerTab.SCAN,
                        stage = StoreScannerStage.REPORT,
                        draft = draft,
                        report = report,
                        brandNoteInput = "COS",
                        priceNoteInput = "$75",
                        scannedHangTag = CareTagInfo(
                            rawText = "COS $75 60% Linen / 40% Cotton",
                            fibers = listOf(
                                CareTagFiber("Linen", 60),
                                CareTagFiber("Cotton", 40),
                            ),
                            inferredFabric = FabricClass.OXFORD_POPLIN,
                            brandName = "COS",
                            retailPriceAmount = 75.0,
                            retailCurrencyCode = "USD",
                        ),
                    ),
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = {},
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = {},
                    onDismissError = {},
                    onScanHangTag = { scanHangTagClicked = true },
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.onNodeWithTag("scanner_scan_hang_tag_button").performScrollTo().performClick()
        assertTrue(scanHangTagClicked)
        composeRule.onNodeWithText("60% Linen · 40% Cotton").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("atelier_speech_input_bar").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun mirrorCheckPreviewFramingDisplaysHairlineGaugeAndManualPhotoFallback() {
        var pickPhotoClicked = false
        var enableCameraClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        activeTab = StoreScannerTab.MIRROR_CHECK,
                        mirrorStage = MirrorCheckStage.PREVIEW_FRAMING,
                        cameraPermission = ScannerCameraPermissionState.NOT_REQUESTED,
                        mirrorStillness = MirrorStillnessState(
                            isFullBodyVisible = true,
                            framingConfidence = 0.92f,
                            framingMessage = "Hold still (480 / 800 ms)",
                            holdStartEpochMs = 1_000L,
                            elapsedStillMs = 480L,
                        ),
                    ),
                    onRequestCameraPermission = { enableCameraClicked = true },
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = {},
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = {},
                    onDismissError = {},
                    onPickMirrorPhoto = { pickPhotoClicked = true },
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.onNodeWithText("LIVE MIRROR CHECK").assertIsDisplayed()
        composeRule.onNodeWithText("Full-body outfit check").assertIsDisplayed()
        composeRule.onNodeWithTag("mirror_pick_photo_button").performClick()
        assertTrue(pickPhotoClicked)
        composeRule.onNodeWithTag("mirror_enable_camera_button").performClick()
        assertTrue(enableCameraClicked)
    }

    @Test
    fun reportStageRendersCriticDependencyCostPerWearNearDuplicateWearsAndCareRisk() {
        val storagePaths = StoragePaths.fromContext(
            ApplicationProvider.getApplicationContext(),
            databaseName = "scanner_critic_ui_test.db",
        ).apply { ensureDirectories() }

        val vecA = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 0) 1f else 0f }
        val vec087 = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) {
            when (it) {
                0 -> 0.87f
                1 -> kotlin.math.sqrt(1f - 0.87f * 0.87f)
                else -> 0f
            }
        }
        val vecOther = FloatArray(Float16Codec.EMBEDDING_DIMENSIONS) { if (it == 2) 1f else 0f }

        val ownedTwin = Garment(
            id = "t_twin",
            name = "Black Merino Top",
            slot = GarmentSlot.TOP,
            subCategory = "Knit Tee",
            primaryColor = ColorBucket.BLACK,
            lightnessTier = LightnessTier.DARK,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.WOOL,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.REGULAR),
            totalWears = 7,
        )
        val bottleneckBottom = Garment(
            id = "b_anchor",
            name = "Anchor Charcoal Chino",
            slot = GarmentSlot.BOTTOM,
            subCategory = "Chino",
            primaryColor = ColorBucket.CHARCOAL,
            lightnessTier = LightnessTier.DARK,
            formality = 3,
            fit = GarmentFit.SLIM,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.CHINO_TWILL,
            warmth = WarmthTier.MID,
            occasions = setOf(OccasionLane.REGULAR),
        )
        val sneaker = Garment(
            id = "s_white",
            name = "White Court Shoe",
            slot = GarmentSlot.FOOTWEAR,
            subCategory = "Sneaker",
            primaryColor = ColorBucket.WHITE,
            lightnessTier = LightnessTier.LIGHT,
            formality = 2,
            fit = GarmentFit.REGULAR,
            pattern = GarmentPattern.SOLID,
            fabric = FabricClass.COTTON_KNIT,
            warmth = WarmthTier.LIGHT,
            occasions = setOf(OccasionLane.REGULAR),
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
            occasions = setOf(OccasionLane.REGULAR),
        )
        val preset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")
            ?: CategoryDefaults.forSlot(GarmentSlot.TOP).first()
        val analysis = EphemeralGarmentAnalysis(
            primaryColor = ColorBucket.BLACK,
            secondaryColor = null,
            top3ColorCandidates = listOf(ColorBucket.BLACK),
            lightnessTier = LightnessTier.DARK,
            suggestedPreset = preset,
            embeddingFp16 = Float16Codec.encodeEmbedding(vecA),
            normalizedEmbedding = vecA,
            suggestedFabric = FabricClass.COTTON_KNIT,
            suggestedWarmth = WarmthTier.LIGHT,
            suggestedFormality = 2,
            suggestedOccasions = setOf(OccasionLane.REGULAR),
            autoTagged = true,
        )
        val draft = CandidateScanDraft.fromAnalysis(analysis)
        val closet = listOf(ownedTwin, bottleneckBottom, sneaker, extraShoe)
        val embeddings = listOf(
            GarmentEmbedding("t_twin", Float16Codec.encodeEmbedding(vec087)),
            GarmentEmbedding("b_anchor", Float16Codec.encodeEmbedding(vecOther)),
            GarmentEmbedding("s_white", Float16Codec.encodeEmbedding(vecOther)),
            GarmentEmbedding("s_boot", Float16Codec.encodeEmbedding(vecOther)),
        )
        val report = StoreScannerSimulator(OutfitScoringEngine.Default).simulate(
            candidate = draft.toCandidateGarment(),
            candidateNormalizedEmbedding = vecA,
            closet = closet,
            closetEmbeddings = embeddings,
            scoringContext = ScoringContext.fromProfiles(
                lane = OccasionLane.REGULAR,
                weather = WeatherContext(tempC = 20.0, precipProb = 10.0),
                nowEpochMs = 1_000_000L,
                profiles = emptyList(),
                pairEdges = emptyList(),
                totalLoggedWears = 10,
                embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
            ),
            retailPriceAmount = 96.0,
            careTagInfo = CareTagInfo(
                rawText = "100% Silk · Dry Clean Only",
                careWarnings = listOf("Dry clean only"),
            ),
        )
        assertTrue(report.fittingRoomVerdict?.projectedCostPerWear != null)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false, cutoutsDir = storagePaths.cutoutsDir) {
                StoreScannerScreen(
                    uiState = StoreScannerUiState(
                        activeTab = StoreScannerTab.SCAN,
                        stage = StoreScannerStage.REPORT,
                        selectedLane = OccasionLane.REGULAR,
                        draft = draft,
                        report = report,
                        priceNoteInput = "$96",
                        scannedHangTag = CareTagInfo(
                            rawText = "100% Silk · Dry Clean Only",
                            careWarnings = listOf("Dry clean only"),
                        ),
                    ),
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectLane = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateCustomSubCategory = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateFabric = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleMoreAttributes = {},
                    onDownloadModelsOnWifi = {},
                    onCancelDownloads = {},
                    onResetScan = {},
                    onOpenGarmentDetail = {},
                    onDismissError = {},
                    wishlistDir = storagePaths.wishlistDir,
                )
            }
        }

        composeRule.onNodeWithTag("scanner_verdict_headline").assertTextEquals("SKIP")
        composeRule.onNodeWithTag("scanner_owned_match_wears", useUnmergedTree = true)
            .assertTextEquals("87% Twin · 7 wears")
        composeRule.onNodeWithTag("scanner_cost_per_wear_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_single_point_dependency_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_care_risk_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("scanner_near_duplicate_row_t_twin").performScrollTo().assertIsDisplayed()
    }
}
