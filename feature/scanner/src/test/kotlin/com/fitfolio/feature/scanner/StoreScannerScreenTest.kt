package com.fitfolio.feature.scanner

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.ingestion.EphemeralGarmentAnalysis
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.ui.theme.FitFolioTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreScannerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var storagePaths: StoragePaths

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storagePaths = StoragePaths.fromContext(context, databaseName = "scanner_screen_test.db").apply {
            cutoutsDir.deleteRecursively()
            ensureDirectories()
        }
    }

    @After
    fun tearDown() {
        storagePaths.cutoutsDir.deleteRecursively()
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
                )
            }
        }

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
                    onOpenGarmentDetail = { openedGarmentIds.add(it) },
                    onDismissError = vm::dismissError,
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
        assertTrue(initialCount > 15)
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
}
