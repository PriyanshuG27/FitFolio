package com.fitfolio.feature.wardrobe

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.feature.wardrobe.backup.BackupRestoreScreen
import com.fitfolio.feature.wardrobe.backup.BackupRestoreViewModel
import com.fitfolio.feature.wardrobe.detail.GarmentDetailScreen
import com.fitfolio.feature.wardrobe.detail.GarmentDetailViewModel
import com.fitfolio.feature.wardrobe.grid.WardrobeGridScreen
import com.fitfolio.feature.wardrobe.grid.WardrobeGridViewModel
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderScreen
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderViewModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Black Tee Pack").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Closet").assertIsDisplayed()
        composeRule.onNodeWithText("3x").assertIsDisplayed()
        composeRule.onNodeWithText("Did Laundry (1)").assertIsDisplayed()
        composeRule.onAllNodesWithText("Clean Now").onFirst().assertIsDisplayed()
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
        composeRule.onNodeWithText("Clean Now").assertIsDisplayed()
        composeRule.onNodeWithText("Save Changes").assertIsDisplayed()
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
}
