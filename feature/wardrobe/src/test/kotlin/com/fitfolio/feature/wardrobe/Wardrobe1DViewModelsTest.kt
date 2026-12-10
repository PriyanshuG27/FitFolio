package com.fitfolio.feature.wardrobe

import android.net.Uri
import com.fitfolio.core.database.backup.BackupSecurityException
import com.fitfolio.core.database.backup.BackupValidationException
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.models.MlModelsStatus
import com.fitfolio.core.ml.models.ModelDownloadState
import com.fitfolio.core.ml.models.ModelKind
import com.fitfolio.core.ml.models.ModelManager
import com.fitfolio.core.model.CategoryDefaults
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.MannequinAnchorOffset
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.TripPack
import com.fitfolio.core.model.UserColorProfile
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.PersonalTasteBandit
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.feature.wardrobe.backup.BackupRestoreViewModel
import com.fitfolio.feature.wardrobe.detail.GarmentDetailViewModel
import com.fitfolio.feature.wardrobe.grid.WardrobeGridViewModel
import com.fitfolio.feature.wardrobe.lock.LockItemBuilderViewModel
import com.fitfolio.feature.wardrobe.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wardrobe1DViewModelsTest {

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
    fun gridFilterAndLaundry() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(5, vm.uiState.value.allItems.size)
        assertEquals(1, vm.uiState.value.inLaundryCount)
        assertEquals(7, vm.uiState.value.totalStockUnits)

        vm.selectSlotFilter(GarmentSlot.TOP)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.filteredItems.size)
        vm.selectLaneFilter(OccasionLane.GYM)
        advanceUntilIdle()
        assertEquals(listOf("t_gym"), vm.uiState.value.filteredItems.map { it.garment.id })

        vm.clearFilters()
        vm.toggleLaundryOnly()
        advanceUntilIdle()
        assertEquals(listOf("t_laundry"), vm.uiState.value.filteredItems.map { it.garment.id })

        vm.markCleanNow("t_laundry")
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.inLaundryCount)
        assertEquals(listOf("t_laundry"), repo.cleanNowIds)

        // Put item back into laundry and verify Did Laundry global reset
        repo.upsertGarment(repo.getGarmentById("t_blk", 1_000_000L)!!.copy(inLaundry = true, cooldownUntilEpochMs = 9_999_999L), null)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.inLaundryCount)

        vm.markDidLaundry()
        advanceUntilIdle()
        assertEquals(1, repo.didLaundryCalls)
        assertEquals(0, vm.uiState.value.inLaundryCount)
    }

    @Test
    fun detailEditStockDelete() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })

        vm.loadGarment("t_laundry")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isInLaundry)
        assertNotNull(vm.uiState.value.garment)

        vm.markCleanNow()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isInLaundry)

        val dirtyName = "  Heavy\u0007\nOxford " + "X".repeat(120)
        vm.updateName(dirtyName)
        vm.updateStockCount(99)
        vm.updatePrimaryColor(ColorBucket.OLIVE)
        vm.saveChanges()
        advanceUntilIdle()

        val saved = repo.getGarmentById("t_laundry", 1_000_000L)!!
        assertTrue(saved.name.length <= 80)
        assertFalse(saved.name.any { it.isISOControl() })
        assertEquals(10, saved.stockCount)
        assertEquals(ColorBucket.OLIVE, saved.primaryColor)

        vm.requestDeleteConfirmation()
        assertTrue(vm.uiState.value.showDeleteConfirmation)
        var deleted = false
        vm.confirmDelete { deleted = true }
        advanceUntilIdle()
        assertTrue(deleted)
        assertEquals(listOf("t_laundry"), repo.deletedIds)
        assertNull(repo.getGarmentById("t_laundry", 1_000_000L))
    }

    @Test
    fun detailMannequinOffsetClampResetAndPersist() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = GarmentDetailViewModel(repository = repo, clockMs = { 1_000_000L })

        vm.loadGarment("t_blk")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showMannequinFitModal)
        assertEquals(MannequinAnchorOffset.IDENTITY, vm.uiState.value.garment!!.mannequinOffset)

        vm.openMannequinFitModal()
        assertTrue(vm.uiState.value.showMannequinFitModal)
        vm.dismissMannequinFitModal()
        assertFalse(vm.uiState.value.showMannequinFitModal)

        vm.openMannequinFitModal()
        vm.updateMannequinOffset(offsetX = 1.4f, offsetY = -2.5f, scale = 0.2f, rotationDegrees = -90f)
        assertEquals(
            MannequinAnchorOffset(
                offsetX = MannequinAnchorOffset.MAX_OFFSET,
                offsetY = MannequinAnchorOffset.MIN_OFFSET,
                scale = MannequinAnchorOffset.MIN_SCALE,
                rotationDegrees = MannequinAnchorOffset.MIN_ROTATION,
            ),
            vm.uiState.value.garment!!.mannequinOffset,
        )
        assertTrue(repo.upsertedGarments.isEmpty())

        vm.updateMannequinOffset(offsetX = Float.NaN, offsetY = Float.POSITIVE_INFINITY, scale = 9.0f, rotationDegrees = 120f)
        assertEquals(
            MannequinAnchorOffset(
                offsetX = 0f,
                offsetY = 0f,
                scale = MannequinAnchorOffset.MAX_SCALE,
                rotationDegrees = MannequinAnchorOffset.MAX_ROTATION,
            ),
            vm.uiState.value.garment!!.mannequinOffset,
        )

        vm.resetMannequinOffset()
        assertEquals(MannequinAnchorOffset.IDENTITY, vm.uiState.value.garment!!.mannequinOffset)

        vm.saveMannequinFit(offsetX = 0.85f, offsetY = -0.22f, scale = 1.75f, rotationDegrees = -14f)
        advanceUntilIdle()

        assertEquals(1, repo.upsertedGarments.size)
        val expectedPersisted = MannequinAnchorOffset(
            offsetX = MannequinAnchorOffset.MAX_OFFSET,
            offsetY = -0.22f,
            scale = MannequinAnchorOffset.MAX_SCALE,
            rotationDegrees = -14f,
        )
        val persisted = repo.getGarmentById("t_blk", 1_000_000L)!!
        assertEquals(expectedPersisted, persisted.mannequinOffset)
        assertEquals(expectedPersisted, vm.uiState.value.garment!!.mannequinOffset)
        assertFalse(vm.uiState.value.showMannequinFitModal)
        assertEquals("Mannequin fit saved.", vm.uiState.value.statusMessage)

        vm.openMannequinFitModal()
        vm.saveMannequinFit(offsetX = 0f, offsetY = 0f, scale = 1f)
        advanceUntilIdle()
        assertEquals(2, repo.upsertedGarments.size)
        assertEquals(
            MannequinAnchorOffset.IDENTITY,
            repo.getGarmentById("t_blk", 1_000_000L)!!.mannequinOffset,
        )
    }

    @Test
    fun lockBuilderAndCooldown() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.loadLockedGarment("t_laundry")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.lockedInLaundry)
        assertTrue(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())
        assertTrue(vm.uiState.value.outfits.all { it.top?.id == "t_laundry" })

        vm.toggleIgnoreLockedCooldown()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isEmpty())

        vm.toggleIgnoreLockedCooldown()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.ignoreLockedCooldown)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())

        val outfit = vm.uiState.value.outfits.first()
        val topId = outfit.top!!.id
        val bottomId = outfit.bottom!!.id
        vm.confirmNeverPair(outfit, topId, bottomId)
        advanceUntilIdle()
        val (kA, kB) = PairEdge.canonicalKey(topId, bottomId)
        assertTrue(repo.getPairEdge(kA, kB)?.vetoed == true)
        assertTrue(vm.uiState.value.outfits.isEmpty())
    }

    @Test
    fun backupVmAndSafeErrors() = runTest {
        val repo = FakeWardrobe1DRepository(
            initialGarments = Wardrobe1DFixtures.seedCloset(),
            initialWoreCount = 12,
        )
        val gateway = FakeBackupStreamGateway()
        val vm = BackupRestoreViewModel(
            repository = repo,
            backupGateway = gateway,
            clockMs = { 1_700_000_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(Regex("""fitfolio_backup_\d{8}\.zip""").matches(vm.suggestedBackupFilename()))
        assertEquals(5, vm.uiState.value.garmentCount)
        assertEquals(12, vm.uiState.value.totalLoggedWears)

        val exportUri = Uri.parse("content://com.android.externalstorage/fitfolio.zip")
        vm.exportBackup(exportUri)
        advanceUntilIdle()
        assertEquals(listOf(exportUri), gateway.exportedUris)
        assertNotNull(vm.uiState.value.statusMessage)

        val restoreUri = Uri.parse("content://com.android.externalstorage/restore.zip")
        vm.onRestoreFilePicked(restoreUri)
        advanceUntilIdle()
        assertEquals(restoreUri, vm.uiState.value.pendingRestoreUri)
        assertTrue(gateway.restoredUris.isEmpty())

        // Verify security exception never leaks raw file paths or internal details
        gateway.nextRestoreResult = Result.failure(
            BackupSecurityException("/data/user/0/com.fitfolio/cache/staging/zip_slip_secret"),
        )
        vm.confirmRestoreBackup()
        advanceUntilIdle()
        val secMsg = vm.uiState.value.errorMessage!!
        assertFalse(secMsg.contains("/data"))
        assertFalse(secMsg.contains("staging"))
        assertTrue(secMsg.contains("security checks", ignoreCase = true))

        // Verify validation exception & unexpected IOException stay redacted
        gateway.nextRestoreResult = Result.failure(
            BackupValidationException("SQLite integrity failure on fitfolio.db"),
        )
        vm.onRestoreFilePicked(restoreUri)
        vm.confirmRestoreBackup()
        advanceUntilIdle()
        val valMsg = vm.uiState.value.errorMessage!!
        assertFalse(valMsg.contains("SQLite"))
        assertFalse(valMsg.contains("fitfolio.db"))

        gateway.nextExportResult = Result.failure(
            IOException("/storage/emulated/0/Download/secret_path permission denied"),
        )
        vm.exportBackup(exportUri)
        advanceUntilIdle()
        val ioMsg = vm.uiState.value.errorMessage!!
        assertFalse(ioMsg.contains("/storage"))
        assertFalse(ioMsg.contains("secret_path"))
    }

    @Test
    fun lockBuilderLiveWeatherSyncAndCitySelection() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val fakeWeather = FakeWardrobeWeatherRepository(repo)
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            weatherRepository = fakeWeather,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.loadLockedGarment("t_blk")
        advanceUntilIdle()

        assertEquals(WeatherLocation.DEFAULT.displayLabel, vm.uiState.value.weatherLocationName)
        assertTrue(vm.uiState.value.presetCities.contains("Seoul"))
        assertEquals(22.0, vm.uiState.value.weather.tempC, 1e-6)

        fakeWeather.nextTempC = 11.0
        vm.selectPresetCity("Seoul")
        advanceUntilIdle()
        assertEquals("Seoul", fakeWeather.selectedLocation.value.name)
        assertEquals(11.0, vm.uiState.value.weather.tempC, 1e-6)
        assertTrue(vm.uiState.value.weatherStatusMessage?.contains("Seoul") == true)

        val london = WeatherLocation("London", 51.5074, -0.1278, "United Kingdom", "England")
        fakeWeather.searchResults = listOf(london)
        vm.updateCitySearchQuery("Lon")
        advanceUntilIdle()
        assertEquals(listOf("London, England, United Kingdom"), vm.uiState.value.citySearchResults)

        fakeWeather.nextTempC = 16.0
        vm.selectSearchedCity(0)
        advanceUntilIdle()
        assertEquals("London", fakeWeather.selectedLocation.value.name)
        assertEquals(16.0, vm.uiState.value.weather.tempC, 1e-6)

        fakeWeather.simulateOffline = true
        vm.refreshLiveWeather()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.weatherStatusMessage?.contains("Offline") == true)
    }

    @Test
    fun settingsViewModelTogglesLumenCutoutAndEdgeAi() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        repo.colorProfilesFlow.value = listOf(
            UserColorProfile(ColorBucket.BLACK, 1.0, com.fitfolio.core.model.ColorProfileSource.USER_OVERRIDE),
        )
        val manager = object : ModelManager {
            private var lumenEnabled = false
            private var edgeEnabled = true
            private val _status = MutableStateFlow(MlModelsStatus())
            override val status: StateFlow<MlModelsStatus> = _status.asStateFlow()

            override fun refreshStatus() {}
            override fun getActiveVisionModelKind(): ModelKind = ModelKind.FASHION_SIGLIP_Q4F16
            override fun setActiveVisionModelKind(kind: ModelKind) {}
            override fun isLumenCutoutEnabled(): Boolean = lumenEnabled
            override fun setLumenCutoutEnabled(enabled: Boolean) {
                lumenEnabled = enabled
                _status.value = _status.value.copy(lumenCutoutEnabled = enabled)
            }
            override fun isEdgeAiEnabled(): Boolean = edgeEnabled
            override fun setEdgeAiEnabled(enabled: Boolean) {
                edgeEnabled = enabled
                _status.value = _status.value.copy(edgeAiEnabled = enabled)
            }
            override fun isModelPresentOnDisk(kind: ModelKind): Boolean = false
            override fun resolveVerifiedModelFile(kind: ModelKind, verifyChecksum: Boolean): File? = null
            override fun enqueueWifiModelDownload(includeOutfitSplitter: Boolean, visionKind: ModelKind): UUID = UUID.randomUUID()
            override fun enqueueOptionalModelDownload(kinds: Set<ModelKind>): UUID {
                _status.value = _status.value.copy(downloadState = ModelDownloadState.QUEUED_WIFI)
                return UUID.randomUUID()
            }
            override fun cancelDownloads() {}
            override fun deleteDownloadedModels() {
                _status.value = _status.value.copy(lumenCutoutReady = false, faceLandmarkerReady = false)
            }
        }
        val advisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability =
                if (manager.isEdgeAiEnabled()) EdgeAiCapability.AVAILABLE else EdgeAiCapability.DISABLED_BY_USER
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(lane = request.fallbackLane)
            override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult? = null
        }

        val vm = SettingsViewModel(repo, manager, advisor)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.manualOverrideColorCount)
        assertEquals(EdgeAiCapability.AVAILABLE, vm.uiState.value.edgeAiCapability)

        vm.toggleLumenCutout(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.modelsStatus.lumenCutoutEnabled)
        assertEquals(ModelDownloadState.QUEUED_WIFI, vm.uiState.value.modelsStatus.downloadState)
        assertTrue(vm.uiState.value.statusMessage?.contains("queued", ignoreCase = true) == true)

        vm.toggleEdgeAi(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.modelsStatus.edgeAiEnabled)
        assertEquals(EdgeAiCapability.DISABLED_BY_USER, vm.uiState.value.edgeAiCapability)

        vm.downloadLumenCutoutOnWifi()
        advanceUntilIdle()
        assertEquals(ModelDownloadState.QUEUED_WIFI, vm.uiState.value.modelsStatus.downloadState)
    }

    @Test
    fun lockItemBuilderWiresNeuralScorerEmbeddingsAndTasteBandit() = runTest {
        val closet = Wardrobe1DFixtures.seedCloset()
        val unitBytes = Float16Codec.encodeEmbedding(FloatArray(768) { idx -> if (idx == 0) 1f else 0f })
        val embeddings = closet.map { GarmentEmbedding(it.id, unitBytes) }
        val tasteFlow = MutableStateFlow<UserTasteModelState?>(UserTasteModelState.initial())
        val baseRepo = FakeWardrobe1DRepository(initialGarments = closet)
        val repoWithTaste = object : WardrobeRepository by baseRepo {
            override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddings
            override fun observeUserTasteModel(): Flow<UserTasteModelState?> = tasteFlow
            override suspend fun getUserTasteModel(): UserTasteModelState? = tasteFlow.value
        }

        var neuralInvoked = 0
        val fakeNeural = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction {
                neuralInvoked++
                assertEquals(closet.size, embeddingsByGarmentId.size)
                return NeuralOutfitPrediction(neuralScore = 91.5)
            }
        }
        val vm = LockItemBuilderViewModel(
            repository = repoWithTaste,
            scoringEngine = OutfitScoringEngine(neuralScorer = fakeNeural),
            clockMs = { 1_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.loadLockedGarment("t_blk")
        advanceUntilIdle()
        val initialOutfits = vm.uiState.value.outfits
        assertTrue(initialOutfits.isNotEmpty())
        assertTrue("Expected NeuralCompatibilityScorer invocation in LockItemBuilder", neuralInvoked > 0)
        val firstOutfit = initialOutfits.first()
        assertEquals(91.5, firstOutfit.neuralScore ?: -1.0, 1e-6)
        assertEquals(50.0, firstOutfit.personalScore, 1e-6)

        val ctx = ScoringContext.fromProfiles(
            lane = vm.uiState.value.selectedLane,
            weather = vm.uiState.value.weather,
            nowEpochMs = 1_000_000L,
            embeddingsByGarmentId = embeddings.associateBy { it.garmentId },
            banditState = tasteFlow.value,
        )
        val feats = PersonalTasteBandit.extractFeatures(
            outfit = firstOutfit,
            context = ctx,
        )
        var trained = UserTasteModelState.initial()
        repeat(15) {
            trained = PersonalTasteBandit.update(trained, feats, OutfitRatingLevel.LOVE.reward)
        }
        tasteFlow.value = trained
        vm.loadLockedGarment("t_blk")
        advanceUntilIdle()

        val personalizedFirst = vm.uiState.value.outfits.first {
            it.top?.id == firstOutfit.top?.id &&
                it.bottom?.id == firstOutfit.bottom?.id &&
                it.onePiece?.id == firstOutfit.onePiece?.id &&
                it.footwear.id == firstOutfit.footwear.id &&
                it.layer?.id == firstOutfit.layer?.id
        }
        assertTrue(
            "Expected LinUCB taste personalScore > 50, got ${personalizedFirst.personalScore}",
            personalizedFirst.personalScore > 50.0,
        )
    }

    @Test
    fun wardrobeGridDraftReviewIsolationEditConfirmAndDiscard() = runTest {
        val confirmed = Wardrobe1DFixtures.seedCloset()
        val drafts = listOf(
            Wardrobe1DFixtures.garment("d1", "Draft Dress", GarmentSlot.TOP, primaryColor = ColorBucket.MAROON_BURGUNDY, isDraft = true),
            Wardrobe1DFixtures.garment("d2", "Draft Duplicate", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BLACK, isDraft = true),
            Wardrobe1DFixtures.garment("d3", "Draft Bag", GarmentSlot.TOP, primaryColor = ColorBucket.BEIGE_KHAKI, isDraft = true),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = confirmed + drafts)
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 2_000_000L })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Confirmed closet is strictly isolated from drafts
        assertEquals(5, vm.uiState.value.allItems.size)
        assertTrue(vm.uiState.value.allItems.none { it.garment.isDraft })
        assertEquals(3, vm.uiState.value.draftGarments.size)

        // Open review deck, edit draft 1 (slot -> ONE_PIECE, category -> Jumpsuit, custom name), confirm individual draft
        vm.openDraftReview()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isDraftReviewOpen)
        vm.updateDraftSlot("d1", GarmentSlot.ONE_PIECE)
        val jumpsuitPreset = CategoryDefaults.findBySubCategory("Jumpsuit")!!
        vm.updateDraftCategoryPreset("d1", jumpsuitPreset)
        vm.updateDraftName("d1", "Burgundy Evening Jumpsuit")
        vm.confirmDraft("d1")
        advanceUntilIdle()

        assertEquals(6, vm.uiState.value.allItems.size)
        assertEquals(2, vm.uiState.value.draftGarments.size)
        val confirmedD1 = repo.getGarmentById("d1", 2_000_000L)!!
        assertFalse(confirmedD1.isDraft)
        assertEquals(GarmentSlot.ONE_PIECE, confirmedD1.slot)
        assertEquals("Jumpsuit", confirmedD1.subCategory)
        assertEquals("Burgundy Evening Jumpsuit", confirmedD1.name)

        // Discard draft 2
        vm.discardDraft("d2")
        advanceUntilIdle()
        assertEquals(listOf("d2"), repo.discardedDraftIds)
        assertEquals(6, vm.uiState.value.allItems.size)
        assertEquals(1, vm.uiState.value.draftGarments.size)

        // Edit draft 3 to ACCESSORY and confirm all remaining drafts
        vm.updateDraftSlot("d3", GarmentSlot.ACCESSORY)
        vm.updateDraftCategoryPreset("d3", CategoryDefaults.findBySubCategory("Tote Bag")!!)
        vm.confirmAllDrafts()
        advanceUntilIdle()

        assertEquals(7, vm.uiState.value.allItems.size)
        assertTrue(vm.uiState.value.draftGarments.isEmpty())
        assertFalse(vm.uiState.value.isDraftReviewOpen)
        val confirmedD3 = repo.getGarmentById("d3", 2_000_000L)!!
        assertFalse(confirmedD3.isDraft)
        assertEquals(GarmentSlot.ACCESSORY, confirmedD3.slot)
        assertEquals("Tote Bag", confirmedD3.subCategory)
    }

    @Test
    fun lockBuilderSupportsOnePieceAndAccessorySlotsWithoutNpe() = runTest {
        val closet = Wardrobe1DFixtures.seedCloset() + listOf(
            Wardrobe1DFixtures.garment(
                id = "op_dress",
                name = "Maroon Midi Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Dress",
                primaryColor = ColorBucket.MAROON_BURGUNDY,
                formality = 3,
                fabric = FabricClass.COTTON_KNIT,
            ),
            Wardrobe1DFixtures.garment(
                id = "acc_tote",
                name = "Cream Tote Bag",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Tote Bag",
                primaryColor = ColorBucket.OFF_WHITE_CREAM,
                formality = 3,
                fabric = FabricClass.CANVAS,
                isVersatileBridge = true,
            ),
            Wardrobe1DFixtures.garment(
                id = "op_draft",
                name = "Unconfirmed Dress",
                slot = GarmentSlot.ONE_PIECE,
                primaryColor = ColorBucket.OLIVE,
                isDraft = true,
            ),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = closet)
        val vm = LockItemBuilderViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        // 1. Lock ONE_PIECE
        vm.loadLockedGarment("op_dress")
        advanceUntilIdle()
        val onePieceOutfits = vm.uiState.value.outfits
        assertTrue(onePieceOutfits.isNotEmpty())
        assertTrue(onePieceOutfits.all { it.isOnePiece && it.onePiece?.id == "op_dress" && it.top == null && it.bottom == null })
        assertTrue(onePieceOutfits.none { cand -> cand.garments().any { it.isDraft } })

        // Verify swap & wear on ONE_PIECE outfit
        val firstOp = onePieceOutfits.first()
        vm.openSwapSheet(firstOp, GarmentSlot.FOOTWEAR)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.activeSwapState)
        vm.dismissSwapSheet()

        // 2. Lock ACCESSORY
        vm.loadLockedGarment("acc_tote")
        advanceUntilIdle()
        val accessoryOutfits = vm.uiState.value.outfits
        assertTrue(accessoryOutfits.isNotEmpty())
        assertTrue(accessoryOutfits.all { it.accessory?.id == "acc_tote" })
    }

    @Test
    fun gridMultiSelectBatchCleanLaundryPackAndDeleteWork() = runTest {
        val repo = FakeWardrobe1DRepository(initialGarments = Wardrobe1DFixtures.seedCloset())
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { 1_000_000L })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Enter via long-press seed item & toggle second item
        vm.enterSelectionMode("t_blk")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSelectionMode)
        assertEquals(setOf("t_blk"), vm.uiState.value.selectedGarmentIds)

        vm.toggleGarmentSelection("b_bge")
        advanceUntilIdle()
        assertEquals(setOf("t_blk", "b_bge"), vm.uiState.value.selectedGarmentIds)

        // Batch Laundry -> moves both clean items into laundry & clears selection
        vm.markSelectedInLaundry()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isSelectionMode)
        assertTrue(vm.uiState.value.selectedGarmentIds.isEmpty())
        assertEquals(3, vm.uiState.value.inLaundryCount)
        assertTrue(repo.getGarmentById("t_blk", 1_000_000L)!!.isOnCooldown(1_000_000L))
        assertTrue(repo.getGarmentById("b_bge", 1_000_000L)!!.isOnCooldown(1_000_000L))

        // Select all visible & Batch Clean -> marks all clean
        vm.enterSelectionMode(null)
        vm.selectAllVisible()
        advanceUntilIdle()
        assertEquals(5, vm.uiState.value.selectedGarmentIds.size)

        vm.markSelectedClean()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.inLaundryCount)
        assertTrue(vm.uiState.value.selectedGarmentIds.isEmpty())

        // Batch Pack with 0 packs -> creates a new TripPack
        vm.enterSelectionMode("t_blk")
        vm.toggleGarmentSelection("s_wht")
        vm.requestBatchPack()
        advanceUntilIdle()
        assertEquals(1, repo.tripPacksFlow.value.size)
        assertEquals(listOf("t_blk", "s_wht"), repo.tripPacksFlow.value.single().garmentIds)
        assertTrue(vm.uiState.value.selectedGarmentIds.isEmpty())

        // Batch Pack with 1 existing pack -> merges without duplicating IDs
        vm.enterSelectionMode("s_wht")
        vm.toggleGarmentSelection("b_bge")
        vm.requestBatchPack()
        advanceUntilIdle()
        assertEquals(1, repo.tripPacksFlow.value.size)
        assertEquals(listOf("t_blk", "s_wht", "b_bge"), repo.tripPacksFlow.value.single().garmentIds)

        // Batch Pack with 2+ existing packs -> opens picker, then merges into chosen pack
        repo.saveTripPack(
            TripPack(
                id = "pack_weekend",
                title = "Weekend Escape",
                days = 2,
                targetTempC = 19.0,
                garmentIds = listOf("t_laundry"),
                createdAtEpochMs = 2_000_000L,
            ),
        )
        advanceUntilIdle()
        vm.enterSelectionMode("t_gym")
        vm.requestBatchPack()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showBatchPackPicker)
        vm.packSelectedIntoTrip("pack_weekend")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showBatchPackPicker)
        assertEquals(listOf("t_laundry", "t_gym"), repo.getTripPack("pack_weekend")!!.garmentIds)

        // Batch Delete confirmation -> deletes selected items
        vm.enterSelectionMode("t_gym")
        vm.requestBatchDelete()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showBatchDeleteConfirm)
        vm.confirmBatchDelete()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showBatchDeleteConfirm)
        assertFalse(vm.uiState.value.isSelectionMode)
        assertTrue("t_gym" in repo.deletedIds)
        assertNull(repo.getGarmentById("t_gym", 1_000_000L))
    }

    @Test
    fun wardrobeGridComputesDormantGemChallengeWithZeroSilentWritesUntilPlanClicked() = runTest {
        val nowMs = 60L * 24L * 3600_000L
        val fortyDaysOldMs = 20L * 24L * 3600_000L
        val fiveDaysOldMs = 55L * 24L * 3600_000L
        val closet = listOf(
            Wardrobe1DFixtures.garment(
                "t_old",
                "Aged Linen Shirt",
                GarmentSlot.TOP,
                primaryColor = ColorBucket.WHITE,
                totalWears = 0,
                createdAtEpochMs = fortyDaysOldMs,
            ),
            Wardrobe1DFixtures.garment(
                "t_recent",
                "Fresh Navy Tee",
                GarmentSlot.TOP,
                primaryColor = ColorBucket.NAVY,
                totalWears = 0,
                createdAtEpochMs = fiveDaysOldMs,
            ),
            Wardrobe1DFixtures.garment(
                "b_old",
                "Aged Olive Chino",
                GarmentSlot.BOTTOM,
                primaryColor = ColorBucket.OLIVE,
                totalWears = 0,
                createdAtEpochMs = fortyDaysOldMs,
            ),
            Wardrobe1DFixtures.garment(
                "s_worn",
                "Daily Sneaker",
                GarmentSlot.FOOTWEAR,
                primaryColor = ColorBucket.WHITE,
                isVersatileBridge = true,
                totalWears = 12,
                createdAtEpochMs = fortyDaysOldMs,
            ),
        )
        val repo = FakeWardrobe1DRepository(initialGarments = closet)
        val vm = WardrobeGridViewModel(repository = repo, clockMs = { nowMs })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val challenge = vm.uiState.value.dormantGemChallenge
        assertNotNull(challenge)
        assertEquals(3, challenge!!.days.size)
        assertTrue(challenge.prioritized30DayCount >= 2)
        // Must have zero silent writes before explicit action
        assertTrue(repo.plannedOutfitsFlow.value.isEmpty())

        vm.planDormantGemChallenge()
        advanceUntilIdle()

        assertEquals(challenge.days.size, repo.plannedOutfitsFlow.value.size)
        assertNotNull(vm.uiState.value.statusMessage)
    }

    private class FakeWardrobeWeatherRepository(
        private val repo: FakeWardrobe1DRepository,
    ) : WeatherRepository {
        private val _selectedLocation = MutableStateFlow(WeatherLocation.DEFAULT)
        override val selectedLocation: StateFlow<WeatherLocation> = _selectedLocation.asStateFlow()

        var nextTempC = 22.0
        var simulateOffline = false
        var searchResults: List<WeatherLocation> = emptyList()

        override fun observeWeather(): Flow<WeatherContext?> = repo.observeWeather()
        override fun presetCities(): List<WeatherLocation> = WeatherLocation.CURATED_PRESETS
        override fun isCacheStale(weather: WeatherContext?, nowEpochMs: Long): Boolean = true

        override suspend fun syncIfStale(forceRefresh: Boolean): WeatherSyncResult {
            val loc = _selectedLocation.value
            if (simulateOffline) {
                val cached = repo.getWeather() ?: WeatherContext(fetchedAtEpochMs = 0L)
                return WeatherSyncResult(
                    weather = cached,
                    location = loc,
                    source = WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                    isStale = true,
                    errorMessage = "Offline; using cached weather.",
                )
            }
            val fresh = WeatherContext(
                tempC = nextTempC,
                apparentTempC = nextTempC,
                precipProb = 10.0,
                humidity = 50.0,
                fetchedAtEpochMs = 1_000_000L,
            )
            repo.saveWeather(fresh)
            return WeatherSyncResult(
                weather = fresh,
                location = loc,
                source = WeatherSyncSource.NETWORK_REFRESHED,
                isStale = false,
            )
        }

        override suspend fun selectLocationAndRefresh(location: WeatherLocation): WeatherSyncResult {
            _selectedLocation.value = location
            return syncIfStale(forceRefresh = true)
        }

        override suspend fun searchCities(query: String): Result<List<WeatherLocation>> =
            if (simulateOffline) {
                Result.failure(IllegalStateException("Offline; cannot search cities."))
            } else {
                Result.success(searchResults)
            }
    }
}
