package com.fitfolio.feature.wardrobe

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.fitfolio.core.ml.ingestion.MlModelAvailability
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.model.CareTagFiber
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.LightnessTier
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.components.AtelierSpeechEngineKind
import com.fitfolio.core.ui.components.AtelierSpeechStatus
import com.fitfolio.core.ui.components.displayName
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.core.ui.theme.LocalAtelierAnimatedVisibilityScope
import com.fitfolio.core.ui.theme.LocalAtelierSharedTransitionScope
import com.fitfolio.feature.wardrobe.add.AddGarmentScreen
import com.fitfolio.feature.wardrobe.add.AddGarmentStage
import com.fitfolio.feature.wardrobe.add.AddGarmentUiState
import com.fitfolio.feature.wardrobe.add.CaptureIngestionMode
import com.fitfolio.feature.wardrobe.add.DraftGarmentReview
import com.fitfolio.feature.wardrobe.backup.BackupRestoreScreen
import com.fitfolio.feature.wardrobe.backup.BackupRestoreViewModel
import com.fitfolio.feature.wardrobe.batch.BatchIngestionGateway
import com.fitfolio.feature.wardrobe.batch.BatchIngestionProgress
import com.fitfolio.feature.wardrobe.batch.BatchIngestionStatus
import com.fitfolio.feature.wardrobe.detail.GarmentDetailScreen
import com.fitfolio.feature.wardrobe.detail.GarmentDetailViewModel
import com.fitfolio.feature.wardrobe.grid.WardrobeGridScreen
import com.fitfolio.feature.wardrobe.grid.WardrobeGridViewModel
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderScreen
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderViewModel
import com.fitfolio.feature.wardrobe.settings.SettingsScreen
import com.fitfolio.feature.wardrobe.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Wardrobe1DScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun gridScreenRenders() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        var scanClicked = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenGarmentDetail = {},
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectLaneFilter = vm::selectLaneFilter,
                    onToggleLaundryOnly = vm::toggleLaundryOnly,
                    onClearFilters = vm::clearFilters,
                    onDidLaundry = vm::markDidLaundry,
                    onCleanNow = vm::markCleanNow,
                    onDismissStatus = vm::dismissStatusMessage,
                    onOpenStoreScanner = { scanClicked = true },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Black Tee Pack").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("WARDROBE").assertIsDisplayed()
        composeRule.onNodeWithText("Closet").assertIsDisplayed()
        composeRule.onNodeWithText("3x").assertIsDisplayed()
        composeRule.onNodeWithText("Did Laundry (1)").assertIsDisplayed()
        composeRule.onAllNodesWithText("Clean Now").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Scan").performClick()
        assertTrue(scanClicked)
    }

    @Test
    fun gridEmptyClosetShowsCta() {
        val repo = FakeWardrobe1DRepository(initialGarments = emptyList())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        var addClicked = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = { addClicked = true },
                    onOpenGarmentDetail = {},
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = {},
                    onSelectLaneFilter = {},
                    onToggleLaundryOnly = {},
                    onClearFilters = {},
                    onDidLaundry = {},
                    onCleanNow = {},
                    onDismissStatus = {},
                )
            }
        }

        composeRule.onNodeWithText("Start your 14-day lazy closet").assertIsDisplayed()
        composeRule.onNodeWithText("Add First Garment").performClick()
        assertTrue(addClicked)
    }

    @Test
    fun detailScreenRenders() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })
        vm.loadGarment("t_laundry")

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                GarmentDetailScreen(
                    uiState = state,
                    onBackClick = {},
                    onBuildOutfitWithThis = {},
                    onCleanNow = vm::markCleanNow,
                    onUpdateName = vm::updateName,
                    onUpdateStockCount = vm::updateStockCount,
                    onUpdatePrimaryColor = vm::updatePrimaryColor,
                    onUpdateSecondaryColor = vm::updateSecondaryColor,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleVersatileBridge = vm::toggleVersatileBridge,
                    onToggleRainSensitive = vm::toggleRainSensitive,
                    onSaveChanges = vm::saveChanges,
                    onRequestDelete = vm::requestDeleteConfirmation,
                    onDismissDelete = vm::dismissDeleteConfirmation,
                    onConfirmDelete = { vm.confirmDelete {} },
                    onDismissStatus = vm::dismissStatusMessage,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Lock & Build").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Lock & Build").assertIsDisplayed()
        composeRule.onNodeWithText("Adjust Mannequin Fit").assertIsDisplayed()
        composeRule.onNodeWithText("Clean Now").assertIsDisplayed()
        composeRule.onNodeWithText("Save Changes").assertIsDisplayed()
    }

    @Test
    fun detailScreenAdjustMannequinFitModalRendersControlsAndSaves() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })
        vm.loadGarment("t_blk")

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                GarmentDetailScreen(
                    uiState = state,
                    onBackClick = {},
                    onBuildOutfitWithThis = {},
                    onCleanNow = vm::markCleanNow,
                    onUpdateName = vm::updateName,
                    onUpdateStockCount = vm::updateStockCount,
                    onUpdatePrimaryColor = vm::updatePrimaryColor,
                    onUpdateSecondaryColor = vm::updateSecondaryColor,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleVersatileBridge = vm::toggleVersatileBridge,
                    onToggleRainSensitive = vm::toggleRainSensitive,
                    onSaveChanges = vm::saveChanges,
                    onRequestDelete = vm::requestDeleteConfirmation,
                    onDismissDelete = vm::dismissDeleteConfirmation,
                    onConfirmDelete = { vm.confirmDelete {} },
                    onDismissStatus = vm::dismissStatusMessage,
                    onOpenMannequinFitModal = vm::openMannequinFitModal,
                    onDismissMannequinFitModal = vm::dismissMannequinFitModal,
                    onSaveMannequinFit = { x, y, scale -> vm.saveMannequinFit(x, y, scale) },
                    onSaveMannequinFitWithRotation = vm::saveMannequinFit,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Adjust Mannequin Fit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Adjust Mannequin Fit").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Save Fit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("MANNEQUIN CALIBRATION").assertIsDisplayed()
        composeRule.onNodeWithTag("mannequin_fit_preview_canvas").assertIsDisplayed()
        composeRule.onNodeWithText("Cutout Rotation Picker").assertIsDisplayed()
        composeRule.onNodeWithTag("mannequin_auto_fit_chip").assertIsDisplayed()
        composeRule.onNodeWithText("Horizontal Nudge").assertIsDisplayed()
        composeRule.onNodeWithText("Vertical Nudge").assertIsDisplayed()
        composeRule.onNodeWithText("Scale").assertIsDisplayed()
        composeRule.onNodeWithText("Rotation").assertIsDisplayed()
        composeRule.onNodeWithText("Reset Fit").assertIsDisplayed()
        composeRule.onNodeWithText("Save Fit").assertIsDisplayed()

        composeRule.onNodeWithTag("mannequin_slider_x")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        composeRule.onNodeWithTag("mannequin_slider_y")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(-0.15f) }
        composeRule.onNodeWithTag("mannequin_slider_scale")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.20f) }
        composeRule.onNodeWithTag("mannequin_slider_rotation")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }

        composeRule.onNodeWithText("+0.25").assertIsDisplayed()
        composeRule.onNodeWithText("-0.15").assertIsDisplayed()
        composeRule.onNodeWithText("1.20x").assertIsDisplayed()
        composeRule.onNodeWithTag("mannequin_slider_rotation_value").assertIsDisplayed()
        composeRule.onAllNodesWithText("+12°").onLast().assertIsDisplayed()

        composeRule.onNodeWithText("Reset Fit").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("1.00x").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, composeRule.onAllNodesWithText("0.00").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("0°").assertIsDisplayed()

        composeRule.onNodeWithTag("mannequin_slider_x")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.30f) }
        composeRule.onNodeWithTag("mannequin_slider_y")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(-0.20f) }
        composeRule.onNodeWithTag("mannequin_slider_scale")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.15f) }
        composeRule.onNodeWithTag("mannequin_slider_rotation")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(-8f) }

        composeRule.onNodeWithText("Save Fit").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.upsertedGarments.isNotEmpty() && !vm.uiState.value.showMannequinFitModal
        }

        val saved = repo.upsertedGarments.last().mannequinOffset
        assertEquals(0.30f, saved.offsetX, 1e-4f)
        assertEquals(-0.20f, saved.offsetY, 1e-4f)
        assertEquals(1.15f, saved.scale, 1e-4f)
        assertEquals(-8f, saved.rotationDegrees, 0.5f)
        assertFalse(vm.uiState.value.showMannequinFitModal)
    }

    @Test
    fun lockScreenRenders() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        vm.loadLockedGarment("t_laundry")

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                LockItemBuilderScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onToggleIgnoreCooldown = vm::toggleIgnoreLockedCooldown,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onWoreThis = vm::onWoreThis,
                    onOpenSwapSheet = vm::openSwapSheet,
                    onDismissSwapSheet = vm::dismissSwapSheet,
                    onConfirmSwap = vm::confirmSwap,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onDismissBanner = vm::dismissBanner,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Lock-One-Item Builder").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Lock-One-Item Builder").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Wore This").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Wore This").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Include in laundry").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Wore This").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("Include in laundry").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Wore This").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Open in Mannequin Studio").assertDoesNotExist()
    }

    @Test
    fun lockScreenOpenInMannequinStudioRendersAndInvokesCallback() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        vm.loadLockedGarment("t_blk")
        var studioClicks = 0

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                LockItemBuilderScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = vm::selectLane,
                    onToggleIgnoreCooldown = vm::toggleIgnoreLockedCooldown,
                    onOpenWeatherSheet = vm::openWeatherSheet,
                    onDismissWeatherSheet = vm::dismissWeatherSheet,
                    onApplyWeather = vm::updateWeather,
                    onWoreThis = vm::onWoreThis,
                    onOpenSwapSheet = vm::openSwapSheet,
                    onDismissSwapSheet = vm::dismissSwapSheet,
                    onConfirmSwap = vm::confirmSwap,
                    onOpenNeverPair = vm::openNeverPairDialog,
                    onDismissNeverPair = vm::dismissNeverPairDialog,
                    onConfirmNeverPair = vm::confirmNeverPair,
                    onDismissBanner = vm::dismissBanner,
                    onOpenMannequinStudio = { studioClicks += 1 },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Open in Mannequin Studio").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Open in Mannequin Studio").assertIsDisplayed().performClick()
        assertEquals(1, studioClicks)
    }

    @Test
    fun backupScreenRenders() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = BackupRestoreViewModel(
            repository = repo,
            backupGateway = FakeBackupStreamGateway(),
            clockMs = { 1_700_000_000_000L },
        )

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                BackupRestoreScreen(
                    uiState = state,
                    onExportClick = {},
                    onRestoreClick = {},
                    onDismissRestoreConfirm = vm::dismissRestoreConfirmation,
                    onConfirmRestore = vm::confirmRestoreBackup,
                    onDismissMessages = vm::dismissMessages,
                )
            }
        }

        composeRule.onNodeWithText("LOCAL BACKUP").assertIsDisplayed()
        composeRule.onNodeWithText("Local Backup & Restore").assertIsDisplayed()
        composeRule.onNodeWithText("Export Local Backup (.zip)").assertIsDisplayed()
        composeRule.onNodeWithText("Choose Backup ZIP to Restore").assertIsDisplayed()

        composeRule.runOnUiThread {
            vm.onRestoreFilePicked(Uri.parse("content://docs/backup.zip"))
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Replace current wardrobe?").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Replace & Restore").assertIsDisplayed()
    }

    @Test
    fun addGarmentPhase2CaptureAndReviewElementsRender() {
        var selectedMode: CaptureIngestionMode? = null
        var downloadRequested = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.CAPTURE_OR_PICK,
                        modelsStatus = MlModelsStatus(visionReady = false, outfitSplitterReady = false),
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                    onSelectCaptureMode = { selectedMode = it },
                    onDownloadModelsOnWifi = { downloadRequested = true },
                )
            }
        }

        composeRule.onNodeWithText("Auto Detect").assertIsDisplayed()
        composeRule.onNodeWithText("Single Item").assertIsDisplayed()
        composeRule.onNodeWithText("Outfit Split (1-4)").performClick()
        assertTrue(selectedMode == CaptureIngestionMode.OUTFIT_PHOTO)
        composeRule.onNodeWithText("Download Models").performClick()
        assertTrue(downloadRequested)
    }

    @Test
    fun addGarmentReviewAutoTaggedBadgeAndCustomSubcategoryRender() {
        val preset = CategoryDefaults.findBySubCategory("Oversized/Boxy Tee")!!
        val draft = DraftGarmentReview(
            garmentId = "g_auto",
            imageCutoutPath = "",
            detectedPrimaryColor = ColorBucket.BLACK,
            detectedLightnessTier = LightnessTier.DARK,
            top3ColorCandidates = listOf(ColorBucket.BLACK, ColorBucket.CHARCOAL, ColorBucket.NAVY),
            selectedPrimaryColor = ColorBucket.BLACK,
            selectedSecondaryColor = null,
            selectedLightnessTier = LightnessTier.DARK,
            selectedPreset = preset,
            availablePresets = CategoryDefaults.all,
            selectedSlot = GarmentSlot.TOP,
            name = "Black Oversized/Boxy Tee",
            hasCustomName = false,
            stockCount = 1,
            selectedFit = GarmentFit.RELAXED_OVERSIZED,
            selectedPattern = GarmentPattern.SOLID,
            selectedWarmth = WarmthTier.LIGHT,
            selectedFabric = FabricClass.COTTON_KNIT,
            selectedFormality = 2,
            selectedOccasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
            isVersatileBridge = false,
            rainSensitive = false,
            customSubCategory = preset.subCategory,
            autoTagged = true,
            modelStatus = MlModelAvailability.READY_AUTO_TAGGED,
            subcategoryConfidence = 0.91f,
            detectedRegionHint = GarmentSlot.TOP,
        )

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.REVIEW,
                        reviewQueue = listOf(draft),
                        currentReviewIndex = 0,
                        showMoreAttributes = true,
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                )
            }
        }

        composeRule.onNodeWithText("Auto-tagged via FashionSigLIP").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Region: Top").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Custom Subcategory").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Fabric").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreenRendersPhase3Entries() {
        var faceClicked = false
        var packClicked = false
        var backupClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                SettingsScreen(
                    uiState = SettingsUiState(
                        modelsStatus = MlModelsStatus(lumenCutoutEnabled = false, edgeAiEnabled = true),
                        edgeAiCapability = EdgeAiCapability.AVAILABLE,
                        autoScanColorCount = 20,
                        manualOverrideColorCount = 2,
                        savedTripPackCount = 1,
                    ),
                    onBackClick = {},
                    onOpenFaceScan = { faceClicked = true },
                    onOpenColorCalibration = {},
                    onOpenTripPacking = { packClicked = true },
                    onToggleLumenCutout = {},
                    onToggleEdgeAi = {},
                    onDownloadLumenCutout = {},
                    onDownloadCoreVision = {},
                    onDownloadFaceLandmarker = {},
                    onCancelDownloads = {},
                    onDeleteModels = {},
                    onDismissStatus = {},
                    onOpenBackupRestore = { backupClicked = true },
                )
            }
        }

        composeRule.onNodeWithText("PREFERENCES").assertIsDisplayed()
        composeRule.onNodeWithText("APPEARANCE").assertIsDisplayed()
        composeRule.onNodeWithText("Mannequin View (Beta)").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_mannequin_switch").assertIsDisplayed()
        composeRule.onNodeWithText("Studio Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Face Re-scan").performClick()
        assertTrue(faceClicked)
        composeRule.onNodeWithText("Open Trip Packing").performScrollTo().performClick()
        assertTrue(packClicked)
        composeRule.onNodeWithText("Local Backup & Restore").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open Backup & Restore").performScrollTo().performClick()
        assertTrue(backupClicked)
        composeRule.onNodeWithText("Lumen Cutout High-Res").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Edge-AI (AICore / SmolVLM2)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Download Full AI Suite (Vision + Cutout + Face + Edge-VLM)")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun addGarmentLowConfidenceEdgeAiFallbackButtonRenders() {
        var fallbackClicked = false

        val lowConfDraft = DraftGarmentReview(
            garmentId = "g_low_ui",
            imageCutoutPath = "",
            detectedPrimaryColor = ColorBucket.NAVY,
            detectedLightnessTier = LightnessTier.DARK,
            top3ColorCandidates = listOf(ColorBucket.NAVY, ColorBucket.BLACK, ColorBucket.CHARCOAL),
            selectedPrimaryColor = ColorBucket.NAVY,
            selectedSecondaryColor = null,
            selectedLightnessTier = LightnessTier.DARK,
            selectedPreset = CategoryDefaults.findBySubCategory("Solid Crewneck Tee")!!,
            availablePresets = CategoryDefaults.all,
            selectedSlot = GarmentSlot.TOP,
            name = "Navy Tee",
            hasCustomName = false,
            stockCount = 1,
            selectedFit = GarmentFit.REGULAR,
            selectedPattern = GarmentPattern.SOLID,
            selectedWarmth = WarmthTier.LIGHT,
            selectedFabric = FabricClass.COTTON_KNIT,
            selectedFormality = 2,
            selectedOccasions = setOf(OccasionLane.REGULAR),
            isVersatileBridge = false,
            rainSensitive = false,
            autoTagged = true,
            subcategoryConfidence = 0.04f,
        )

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.REVIEW,
                        reviewQueue = listOf(lowConfDraft),
                        currentReviewIndex = 0,
                        edgeAiAvailable = true,
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                    onRequestEdgeAiTagFallback = { fallbackClicked = true },
                )
            }
        }

        composeRule.onNodeWithText("Low Confidence — Ask Edge-AI to Tag").performScrollTo().performClick()
        assertTrue(fallbackClicked)
    }

    @Test
    fun gridSettingsIconOpensSettings() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        var settingsClicked = false

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenGarmentDetail = {},
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectLaneFilter = vm::selectLaneFilter,
                    onToggleLaundryOnly = vm::toggleLaundryOnly,
                    onClearFilters = vm::clearFilters,
                    onDidLaundry = vm::markDidLaundry,
                    onCleanNow = vm::markCleanNow,
                    onDismissStatus = vm::dismissStatusMessage,
                    onOpenSettings = { settingsClicked = true },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Settings").performClick()
        assertTrue(settingsClicked)
    }

    @Test
    fun gridPendingReviewDeckEditsSlotNameCategoryConfirmsAndDiscards() {
        val confirmed = Wardrobe1DFixtures.seedCloset()
        val drafts = listOf(
            Wardrobe1DFixtures.garment(
                id = "draft_1",
                name = "Draft Red Top",
                slot = GarmentSlot.TOP,
                primaryColor = ColorBucket.MAROON_BURGUNDY,
                isDraft = true,
            ),
            Wardrobe1DFixtures.garment(
                id = "draft_2",
                name = "Draft Discard Item",
                slot = GarmentSlot.BOTTOM,
                primaryColor = ColorBucket.BLACK,
                isDraft = true,
            ),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = confirmed + drafts)
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenGarmentDetail = {},
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectLaneFilter = vm::selectLaneFilter,
                    onToggleLaundryOnly = vm::toggleLaundryOnly,
                    onClearFilters = vm::clearFilters,
                    onDidLaundry = vm::markDidLaundry,
                    onCleanNow = vm::markCleanNow,
                    onDismissStatus = vm::dismissStatusMessage,
                    onOpenDraftReview = vm::openDraftReview,
                    onDismissDraftReview = vm::dismissDraftReview,
                    onSelectDraftIndex = vm::selectDraftIndex,
                    onPreviousDraft = vm::previousDraft,
                    onNextDraft = vm::nextDraft,
                    onUpdateDraftName = vm::updateDraftName,
                    onUpdateDraftSlot = vm::updateDraftSlot,
                    onUpdateDraftCategoryPreset = vm::updateDraftCategoryPreset,
                    onUpdateDraftPrimaryColor = vm::updateDraftPrimaryColor,
                    onConfirmDraft = vm::confirmDraft,
                    onConfirmAllDrafts = vm::confirmAllDrafts,
                    onDiscardDraft = vm::discardDraft,
                    onCancelBatchImport = vm::cancelBatchImport,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Pending Review (2)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Pending Review (2)").assertIsDisplayed()
        // Draft item stays isolated out of confirmed closet grid
        composeRule.onNodeWithText("Draft Discard Item").assertDoesNotExist()

        // Open Review Deck modal sheet, edit name & slot -> ONE_PIECE -> Jumpsuit, then confirm
        composeRule.onNodeWithText("Review Deck").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Draft label").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Draft label").performScrollTo().performTextReplacement("Wine Jumpsuit")
        composeRule.onAllNodesWithText(GarmentSlot.ONE_PIECE.displayName()).onLast().performScrollTo().performClick()
        composeRule.onNodeWithText("Jumpsuit").performScrollTo().performClick()
        composeRule.onNodeWithText("Confirm Draft").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Pending Review (1)").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(vm.uiState.value.allItems.any { it.garment.id == "draft_1" && it.garment.slot == GarmentSlot.ONE_PIECE })

        // Sheet advances automatically to Draft 1 of 1 (draft_2); discard from deck
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Draft 1 of 1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Discard").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Pending Review (1)").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(listOf("draft_2"), repo.discardedDraftIds)
    }

    @Test
    fun addGarmentBatchImportTriggerAndOnePieceAccessoryPresetsRender() {
        var batchImportClicked = false

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.CAPTURE_OR_PICK,
                        batchProgress = BatchIngestionProgress(
                            status = BatchIngestionStatus.IDLE,
                        ),
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                    onBatchImport = { batchImportClicked = true },
                )
            }
        }

        composeRule.onNodeWithText("Batch Import").performClick()
        assertTrue(batchImportClicked)
    }

    @Test
    fun addGarmentReviewOnePieceAndAccessorySlotPresetsRender() {
        val dressPreset = CategoryDefaults.findBySubCategory("Dress")!!
        val onePieceDraft = DraftGarmentReview(
            garmentId = "g_dress_ui",
            imageCutoutPath = "",
            detectedPrimaryColor = ColorBucket.MAROON_BURGUNDY,
            detectedLightnessTier = LightnessTier.DARK,
            top3ColorCandidates = listOf(ColorBucket.MAROON_BURGUNDY, ColorBucket.BLACK, ColorBucket.NAVY),
            selectedPrimaryColor = ColorBucket.MAROON_BURGUNDY,
            selectedSecondaryColor = null,
            selectedLightnessTier = LightnessTier.DARK,
            selectedPreset = dressPreset,
            availablePresets = CategoryDefaults.all,
            selectedSlot = GarmentSlot.ONE_PIECE,
            name = "Maroon Dress",
            hasCustomName = false,
            stockCount = 1,
            selectedFit = GarmentFit.REGULAR,
            selectedPattern = GarmentPattern.SOLID,
            selectedWarmth = WarmthTier.LIGHT,
            selectedFabric = FabricClass.COTTON_KNIT,
            selectedFormality = 3,
            selectedOccasions = setOf(OccasionLane.DATE, OccasionLane.OUTING),
            isVersatileBridge = false,
            rainSensitive = false,
        )
        var pickedSlot: GarmentSlot? = null

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.REVIEW,
                        reviewQueue = listOf(onePieceDraft),
                        currentReviewIndex = 0,
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = { pickedSlot = it },
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                )
            }
        }

        composeRule.onAllNodesWithText("Dress").onFirst().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Kurta Set").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(GarmentSlot.ACCESSORY.displayName()).performScrollTo().performClick()
        assertEquals(GarmentSlot.ACCESSORY, pickedSlot)
    }

    @Test
    fun detailAndLockScreenRenderOnePieceAndAccessorySafely() {
        val closet = Wardrobe1DFixtures.seedCloset() + listOf(
            Wardrobe1DFixtures.garment(
                id = "op_dress_ui",
                name = "Maroon Midi Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Dress",
                primaryColor = ColorBucket.MAROON_BURGUNDY,
            ),
            Wardrobe1DFixtures.garment(
                id = "acc_tote_ui",
                name = "Cream Tote Bag",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Tote Bag",
                primaryColor = ColorBucket.OFF_WHITE_CREAM,
                isVersatileBridge = true,
            ),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = closet)
        val lockVm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        lockVm.loadLockedGarment("op_dress_ui")

        composeRule.setContent {
            val state by lockVm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                LockItemBuilderScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = {},
                    onSelectLane = lockVm::selectLane,
                    onToggleIgnoreCooldown = lockVm::toggleIgnoreLockedCooldown,
                    onOpenWeatherSheet = lockVm::openWeatherSheet,
                    onDismissWeatherSheet = lockVm::dismissWeatherSheet,
                    onApplyWeather = lockVm::updateWeather,
                    onWoreThis = lockVm::onWoreThis,
                    onOpenSwapSheet = lockVm::openSwapSheet,
                    onDismissSwapSheet = lockVm::dismissSwapSheet,
                    onConfirmSwap = lockVm::confirmSwap,
                    onOpenNeverPair = lockVm::openNeverPairDialog,
                    onDismissNeverPair = lockVm::dismissNeverPairDialog,
                    onConfirmNeverPair = lockVm::confirmNeverPair,
                    onDismissBanner = lockVm::dismissBanner,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Wore This").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Maroon Midi Dress").assertIsDisplayed()
        composeRule.onAllNodesWithText("Wore This").onFirst().assertIsDisplayed()
    }

    @Test
    fun detailScreenRendersAccessoryBridgeSwitchAndOnePieceSlotChip() {
        val closet = Wardrobe1DFixtures.seedCloset() + Wardrobe1DFixtures.garment(
            id = "acc_tote_detail",
            name = "Cream Tote Bag",
            slot = GarmentSlot.ACCESSORY,
            subCategory = "Tote Bag",
            primaryColor = ColorBucket.OFF_WHITE_CREAM,
            isVersatileBridge = true,
        )
        val repo = FakeWardrobe1DRepository(initialGarments = closet)
        val detailVm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })
        detailVm.loadGarment("acc_tote_detail")

        composeRule.setContent {
            val state by detailVm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                GarmentDetailScreen(
                    uiState = state,
                    onBackClick = {},
                    onBuildOutfitWithThis = {},
                    onCleanNow = detailVm::markCleanNow,
                    onUpdateName = detailVm::updateName,
                    onUpdateStockCount = detailVm::updateStockCount,
                    onUpdatePrimaryColor = detailVm::updatePrimaryColor,
                    onUpdateSecondaryColor = detailVm::updateSecondaryColor,
                    onUpdateFit = detailVm::updateFit,
                    onUpdatePattern = detailVm::updatePattern,
                    onUpdateWarmth = detailVm::updateWarmth,
                    onUpdateFormality = detailVm::updateFormality,
                    onToggleOccasion = detailVm::toggleOccasion,
                    onToggleVersatileBridge = detailVm::toggleVersatileBridge,
                    onToggleRainSensitive = detailVm::toggleRainSensitive,
                    onSaveChanges = detailVm::saveChanges,
                    onRequestDelete = detailVm::requestDeleteConfirmation,
                    onDismissDelete = detailVm::dismissDeleteConfirmation,
                    onConfirmDelete = { detailVm.confirmDelete {} },
                    onDismissStatus = detailVm::dismissStatusMessage,
                    onUpdateSlot = detailVm::updateSlot,
                    onUpdateFabric = detailVm::updateFabric,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Tote Bag").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_styling_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText("Versatile bridge accessory (levels 2–4)")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(GarmentSlot.ONE_PIECE.displayName())
            .performScrollTo()
            .assertIsDisplayed()
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun gridBatchScanVeilSharedScopeAndDraftTransitionsRenderCleanly() {
        val drafts = listOf(
            Wardrobe1DFixtures.garment(
                id = "draft_a",
                name = "Draft One",
                slot = GarmentSlot.TOP,
                primaryColor = ColorBucket.BLACK,
                isDraft = true,
            ),
            Wardrobe1DFixtures.garment(
                id = "draft_b",
                name = "Draft Two",
                slot = GarmentSlot.BOTTOM,
                primaryColor = ColorBucket.NAVY,
                isDraft = true,
            ),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset() + drafts)
        val batchFlow = MutableStateFlow(
            BatchIngestionProgress(
                status = BatchIngestionStatus.RUNNING,
                completedCount = 1,
                totalCount = 3,
                succeededCount = 1,
            ),
        )
        val fakeBatchGateway = object : BatchIngestionGateway {
            override fun observeBatchProgress(): Flow<BatchIngestionProgress> = batchFlow
            override suspend fun enqueueBatch(sourceUris: List<Uri>): UUID = UUID.randomUUID()
            override fun cancelBatch() {}
        }
        val vm = WardrobeGridViewModel(
            repository = repo,
            clockMs = { 1_000_000L },
            batchGateway = fakeBatchGateway,
        )
        var openedDetailId: String? = null

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                SharedTransitionLayout {
                    AnimatedVisibility(visible = true) {
                        CompositionLocalProvider(
                            LocalAtelierSharedTransitionScope provides this@SharedTransitionLayout,
                            LocalAtelierAnimatedVisibilityScope provides this@AnimatedVisibility,
                        ) {
                            WardrobeGridScreen(
                                uiState = state,
                                onAddGarment = {},
                                onOpenGarmentDetail = { openedDetailId = it },
                                onOpenLockBuilder = {},
                                onSelectSlotFilter = vm::selectSlotFilter,
                                onSelectLaneFilter = vm::selectLaneFilter,
                                onToggleLaundryOnly = vm::toggleLaundryOnly,
                                onClearFilters = vm::clearFilters,
                                onDidLaundry = vm::markDidLaundry,
                                onCleanNow = vm::markCleanNow,
                                onDismissStatus = vm::dismissStatusMessage,
                                onOpenDraftReview = vm::openDraftReview,
                                onDismissDraftReview = vm::dismissDraftReview,
                                onSelectDraftIndex = vm::selectDraftIndex,
                                onPreviousDraft = vm::previousDraft,
                                onNextDraft = vm::nextDraft,
                                onUpdateDraftName = vm::updateDraftName,
                                onUpdateDraftSlot = vm::updateDraftSlot,
                                onUpdateDraftCategoryPreset = vm::updateDraftCategoryPreset,
                                onUpdateDraftPrimaryColor = vm::updateDraftPrimaryColor,
                                onConfirmDraft = vm::confirmDraft,
                                onConfirmAllDrafts = vm::confirmAllDrafts,
                                onDiscardDraft = vm::discardDraft,
                                onCancelBatchImport = vm::cancelBatchImport,
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Pending Review (2)").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("batch_scan_veil").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pending Review (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("batch_scan_veil").assertIsDisplayed()
        composeRule.onNodeWithText("Draft 1 of 2").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Next draft").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Draft 2 of 2").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Draft Two").assertIsDisplayed()

        composeRule.onNodeWithText("Black Tee Pack").performClick()
        assertEquals("t_blk", openedDetailId)

        composeRule.onNodeWithText("Review Deck").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("draft_review_scan_veil").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("draft_review_scan_veil").assertIsDisplayed()
    }

    @Test
    fun detailScreenWearBadgesAndCleanNowTransitionRenderCleanly() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })
        vm.loadGarment("t_laundry")

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                GarmentDetailScreen(
                    uiState = state,
                    onBackClick = {},
                    onBuildOutfitWithThis = {},
                    onCleanNow = vm::markCleanNow,
                    onUpdateName = vm::updateName,
                    onUpdateStockCount = vm::updateStockCount,
                    onUpdatePrimaryColor = vm::updatePrimaryColor,
                    onUpdateSecondaryColor = vm::updateSecondaryColor,
                    onUpdateFit = vm::updateFit,
                    onUpdatePattern = vm::updatePattern,
                    onUpdateWarmth = vm::updateWarmth,
                    onUpdateFormality = vm::updateFormality,
                    onToggleOccasion = vm::toggleOccasion,
                    onToggleVersatileBridge = vm::toggleVersatileBridge,
                    onToggleRainSensitive = vm::toggleRainSensitive,
                    onSaveChanges = vm::saveChanges,
                    onRequestDelete = vm::requestDeleteConfirmation,
                    onDismissDelete = vm::dismissDeleteConfirmation,
                    onConfirmDelete = { vm.confirmDelete {} },
                    onDismissStatus = vm::dismissStatusMessage,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("detail_wear_count_badge").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("0 wears").assertIsDisplayed()
        composeRule.onNodeWithText("1/1 clean").assertIsDisplayed()
        composeRule.onNodeWithText("1x stock").assertIsDisplayed()
        composeRule.onNodeWithText("Clean Now").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Clean & In Rotation").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Clean & In Rotation").assertIsDisplayed()
    }

    @Test
    fun addGarmentProcessingStageDisplaysScanVeilAndTransitionsSmoothly() {
        val stageState = mutableStateOf(AddGarmentStage.CAPTURE_OR_PICK)

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = stageState.value,
                        processingCount = 1,
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                )
            }
        }

        composeRule.onNodeWithText("Add Garment").assertIsDisplayed()
        composeRule.runOnIdle { stageState.value = AddGarmentStage.PROCESSING }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("processing_scan_veil").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("processing_scan_veil").assertIsDisplayed()
        composeRule.onNodeWithText("Detecting single item or outfit & extracting tags...").assertIsDisplayed()
        composeRule.onNodeWithText("Processing locally on-device.").assertIsDisplayed()
    }

    @Test
    fun gridMultiSelectLongPressAndToolbarBatchCleanLaundryPackDeleteWork() {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        val openedDetails = mutableListOf<String>()

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenGarmentDetail = { openedDetails.add(it) },
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectLaneFilter = vm::selectLaneFilter,
                    onToggleLaundryOnly = vm::toggleLaundryOnly,
                    onClearFilters = vm::clearFilters,
                    onDidLaundry = vm::markDidLaundry,
                    onCleanNow = vm::markCleanNow,
                    onDismissStatus = vm::dismissStatusMessage,
                    onEnterSelectionMode = vm::enterSelectionMode,
                    onToggleGarmentSelection = vm::toggleGarmentSelection,
                    onSelectAllVisible = vm::selectAllVisible,
                    onClearSelection = vm::clearSelection,
                    onBatchClean = vm::markSelectedClean,
                    onBatchLaundry = vm::markSelectedInLaundry,
                    onBatchPack = vm::requestBatchPack,
                    onPackSelectedIntoTrip = vm::packSelectedIntoTrip,
                    onDismissBatchPackPicker = vm::dismissBatchPackPicker,
                    onRequestBatchDelete = vm::requestBatchDelete,
                    onDismissBatchDelete = vm::dismissBatchDelete,
                    onConfirmBatchDelete = vm::confirmBatchDelete,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wardrobe_tile_t_blk").fetchSemanticsNodes().isNotEmpty()
        }

        // Single tap navigates to garment details when not in selection mode
        composeRule.onNodeWithTag("wardrobe_tile_t_blk").performClick()
        assertEquals(listOf("t_blk"), openedDetails)
        composeRule.onNodeWithTag("wardrobe_batch_action_bar").assertDoesNotExist()

        // Long-press enters selection mode, shows check & batch bar
        composeRule.onNodeWithTag("wardrobe_tile_t_blk").performTouchInput { longClick() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wardrobe_batch_action_bar").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wardrobe_tile_t_blk").assertIsSelected()
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()

        // Tap second tile to add to selection, then move both to Laundry
        composeRule.onNodeWithTag("wardrobe_tile_b_bge").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2 selected").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wardrobe_batch_laundry").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.inLaundryCount == 3 &&
                composeRule.onAllNodesWithTag("wardrobe_batch_action_bar").fetchSemanticsNodes().isEmpty()
        }

        // Enter via compact "Select" toolbar action, select laundry item, and mark Clean
        composeRule.onNodeWithTag("wardrobe_select_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wardrobe_tile_t_laundry").performClick()
        composeRule.onNodeWithTag("wardrobe_batch_clean").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.inLaundryCount == 2 &&
                composeRule.onAllNodesWithTag("wardrobe_batch_action_bar").fetchSemanticsNodes().isEmpty()
        }

        // Pack selected garment into a TripPack
        composeRule.onNodeWithTag("wardrobe_select_mode_button").performClick()
        composeRule.onNodeWithTag("wardrobe_tile_s_wht").performClick()
        composeRule.onNodeWithTag("wardrobe_batch_pack").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.tripPacksFlow.value.isNotEmpty() &&
                composeRule.onAllNodesWithTag("wardrobe_batch_action_bar").fetchSemanticsNodes().isEmpty()
        }
        assertTrue("s_wht" in repo.tripPacksFlow.value.single().garmentIds)

        // Delete with confirmation dialog
        composeRule.onNodeWithTag("wardrobe_select_mode_button").performClick()
        composeRule.onNodeWithTag("wardrobe_tile_t_gym").performClick()
        composeRule.onNodeWithTag("wardrobe_batch_delete").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wardrobe_batch_delete_confirm").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wardrobe_batch_delete_confirm").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            "t_gym" in repo.deletedIds &&
                composeRule.onAllNodesWithTag("wardrobe_tile_t_gym").fetchSemanticsNodes().isEmpty()
        }
        assertFalse(vm.uiState.value.isSelectionMode)
    }

    @Test
    fun addGarmentCareLabelLedgerAndSpeechBarRenderAndInvokeActions() {
        val preset = CategoryDefaults.findBySubCategory("Casual Solid Shirt")!!
        val draft = DraftGarmentReview(
            garmentId = "g_care_ui",
            imageCutoutPath = "",
            detectedPrimaryColor = ColorBucket.OFF_WHITE_CREAM,
            detectedLightnessTier = LightnessTier.LIGHT,
            top3ColorCandidates = listOf(ColorBucket.OFF_WHITE_CREAM, ColorBucket.WHITE),
            selectedPrimaryColor = ColorBucket.OFF_WHITE_CREAM,
            selectedSecondaryColor = null,
            selectedLightnessTier = LightnessTier.LIGHT,
            selectedPreset = preset,
            availablePresets = CategoryDefaults.all,
            selectedSlot = GarmentSlot.TOP,
            name = "Off-White / Cream Casual Solid Shirt",
            hasCustomName = false,
            stockCount = 1,
            selectedFit = GarmentFit.REGULAR,
            selectedPattern = GarmentPattern.SOLID,
            selectedWarmth = WarmthTier.LIGHT,
            selectedFabric = FabricClass.OXFORD_POPLIN,
            selectedFormality = 3,
            selectedOccasions = setOf(OccasionLane.REGULAR, OccasionLane.COLLEGE),
            isVersatileBridge = false,
            rainSensitive = true,
            careTagInfo = CareTagInfo(
                rawText = "60% Linen / 40% Cotton",
                fibers = listOf(
                    CareTagFiber("Linen", 60),
                    CareTagFiber("Cotton", 40),
                ),
                inferredFabric = FabricClass.OXFORD_POPLIN,
                inferredRainSensitive = true,
                brandName = "COS",
            ),
        )
        var scanClicked = false
        var toggleSpeechClicked = false
        var appliedVoiceName: String? = null

        composeRule.setContent {
            FitFolioTheme(darkTheme = false) {
                AddGarmentScreen(
                    uiState = AddGarmentUiState(
                        stage = AddGarmentStage.REVIEW,
                        reviewQueue = listOf(draft),
                        currentReviewIndex = 0,
                        careTagNotice = "Care label: 60% Linen · 40% Cotton · COS",
                        speechAvailable = true,
                        speechStatus = AtelierSpeechStatus(
                            engine = AtelierSpeechEngineKind.GENAI_AICORE,
                            isListening = false,
                            finalTranscript = "COS Linen Shirt",
                        ),
                    ),
                    onBackClick = {},
                    onRequestCameraPermission = {},
                    onOpenAppSettings = {},
                    onPickFromGallery = {},
                    onCapturePhoto = {},
                    onSelectPrimaryColor = {},
                    onSelectSecondaryColor = {},
                    onSelectSlotFilter = {},
                    onSelectCategoryPreset = {},
                    onUpdateName = {},
                    onUpdateStockCount = {},
                    onUpdateFit = {},
                    onUpdatePattern = {},
                    onUpdateWarmth = {},
                    onUpdateFormality = {},
                    onToggleOccasion = {},
                    onToggleVersatileBridge = {},
                    onToggleRainSensitive = {},
                    onToggleMoreAttributes = {},
                    onSaveDraft = {},
                    onDiscardDraft = {},
                    onDismissError = {},
                    onScanCareLabel = { scanClicked = true },
                    onToggleSpeechDictation = { toggleSpeechClicked = true },
                    onApplySpeechToName = { appliedVoiceName = it },
                )
            }
        }

        composeRule.onNodeWithTag("add_scan_care_label_button").performScrollTo().performClick()
        assertTrue(scanClicked)

        composeRule.onNodeWithText("60% Linen · 40% Cotton").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("COS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rain-sensitive material").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("atelier_speech_mic_button").performScrollTo().performClick()
        assertTrue(toggleSpeechClicked)
        composeRule.onNodeWithTag("atelier_speech_apply_button").performScrollTo().performClick()
        assertEquals("COS Linen Shirt", appliedVoiceName)
    }

    @Test
    fun wardrobeGridRendersDormantGemChallengeAndPlansOnlyOnExplicitClickAndSwipeDeckConfirms() {
        val nowMs = 60L * 24L * 3600_000L
        val oldMs = 15L * 24L * 3600_000L
        val garments = listOf(
            Wardrobe1DFixtures.garment("t_old", "Linen Henley", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, totalWears = 0, createdAtEpochMs = oldMs),
            Wardrobe1DFixtures.garment("b_old", "Pleated Chino", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, totalWears = 0, createdAtEpochMs = oldMs),
            Wardrobe1DFixtures.garment("s_worn", "Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, isVersatileBridge = true, totalWears = 10, createdAtEpochMs = oldMs),
            Wardrobe1DFixtures.garment("d_swipe", "Swiped Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, isDraft = true),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = garments)
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { nowMs })

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                WardrobeGridScreen(
                    uiState = state,
                    onAddGarment = {},
                    onOpenGarmentDetail = {},
                    onOpenLockBuilder = {},
                    onSelectSlotFilter = vm::selectSlotFilter,
                    onSelectLaneFilter = vm::selectLaneFilter,
                    onToggleLaundryOnly = vm::toggleLaundryOnly,
                    onClearFilters = vm::clearFilters,
                    onDidLaundry = vm::markDidLaundry,
                    onCleanNow = vm::markCleanNow,
                    onDismissStatus = vm::dismissStatusMessage,
                    onOpenDraftReview = vm::openDraftReview,
                    onDismissDraftReview = vm::dismissDraftReview,
                    onSelectDraftIndex = vm::selectDraftIndex,
                    onPreviousDraft = vm::previousDraft,
                    onNextDraft = vm::nextDraft,
                    onUpdateDraftName = vm::updateDraftName,
                    onUpdateDraftSlot = vm::updateDraftSlot,
                    onUpdateDraftCategoryPreset = vm::updateDraftCategoryPreset,
                    onUpdateDraftPrimaryColor = vm::updateDraftPrimaryColor,
                    onConfirmDraft = vm::confirmDraft,
                    onConfirmAllDrafts = vm::confirmAllDrafts,
                    onDiscardDraft = vm::discardDraft,
                    onCancelBatchImport = vm::cancelBatchImport,
                    onPlanDormantChallenge = vm::planDormantGemChallenge,
                )
            }
        }

        // Open review deck & swipe right to approve draft
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Review Deck").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Review Deck").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wardrobe_draft_swipe_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("wardrobe_draft_swipe_card").performTouchInput {
            swipeRight(startX = width * 0.1f, endX = width * 0.95f)
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.confirmedDraftGarments.any { it.id == "d_swipe" }
        }

        // After draft queue clears, 0-Wear Gem Challenge strip shows cleanly with zero silent writes
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("wardrobe_dormant_challenge_strip").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(repo.plannedOutfitsFlow.value.isEmpty())
        composeRule.onNodeWithTag("wardrobe_plan_3day_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.plannedOutfitsFlow.value.isNotEmpty()
        }
        assertTrue(repo.plannedOutfitsFlow.value.size >= 2)
    }
}
