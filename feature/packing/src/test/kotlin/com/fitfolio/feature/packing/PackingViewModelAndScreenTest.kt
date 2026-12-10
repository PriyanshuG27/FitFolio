package com.fitfolio.feature.packing

import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentFit
import com.fitfolio.core.model.GarmentPattern
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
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
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.SetCoverPackingSolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

@OptIn(ExperimentalCoroutinesApi::class)
class PackingViewModelAndScreenTest {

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
    fun solveSaveLoadAndDeleteTripPack() = runTest {
        val repo = FakePackingRepository(seedPackingCloset())
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.edgeAiAvailable)

        vm.updateTitle("Kyoto\r\nAutumn_" + "z".repeat(90))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.title.contains('\n'))
        assertEquals(80, vm.uiState.value.title.length)
        vm.updateTitle("Kyoto Autumn")
        vm.updateDays(3)
        vm.updateTargetTempC(18.0)
        vm.updatePrecipProb(10.0)
        vm.updateLaneCount(OccasionLane.COLLEGE, 2)
        vm.updateLaneCount(OccasionLane.REGULAR, 1)
        vm.updateLaneCount(OccasionLane.GYM, 1)
        vm.generatePlan()
        advanceUntilIdle()

        val plan = vm.uiState.value.plan
        assertNotNull(plan)
        assertTrue(plan!!.garments.isNotEmpty())
        assertTrue(plan.coveredOutfitsByLane[OccasionLane.GYM]?.isNotEmpty() == true)
        assertTrue(plan.estimatedBagSlots > 0)

        val firstId = plan.garments.first().id
        vm.toggleGarmentChecked(firstId)
        advanceUntilIdle()
        assertTrue(firstId in vm.uiState.value.checkedGarmentIds)

        vm.saveCurrentPlan()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.savedPacks.size)
        val saved = vm.uiState.value.savedPacks.single()
        assertEquals("Kyoto Autumn", saved.title)
        assertEquals(3, saved.days)

        // Mutate state then reload saved pack
        vm.updateTitle("Different Trip")
        vm.loadSavedPack(saved)
        advanceUntilIdle()
        assertEquals("Kyoto Autumn", vm.uiState.value.title)
        assertEquals(saved.id, vm.uiState.value.loadedPackId)
        assertEquals(saved.garmentIds.toSet(), vm.uiState.value.plan!!.garments.map { it.id }.toSet())

        vm.deleteSavedPack(saved.id)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.savedPacks.isEmpty())
        assertNull(vm.uiState.value.loadedPackId)
    }

    @Test
    fun edgeAiWildcardParserPopulatesInputsWhenAvailable() = runTest {
        val repo = FakePackingRepository(seedPackingCloset())
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.AVAILABLE),
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.edgeAiAvailable)
        vm.updateWildcardPrompt("4 cold rainy days in London with 2 regular and 2 dates")
        vm.parseWildcardOccasion()
        advanceUntilIdle()

        assertEquals(4, vm.uiState.value.days)
        assertEquals(12.0, vm.uiState.value.targetTempC, 1e-6)
        assertEquals(80.0, vm.uiState.value.precipProb, 1e-6)
        assertEquals(2, vm.uiState.value.laneCounts[OccasionLane.REGULAR])
        assertEquals(2, vm.uiState.value.laneCounts[OccasionLane.DATE])
        assertNotNull(vm.uiState.value.plan)
        // Rainy >50% must exclude rain-sensitive suede loafers
        assertTrue(vm.uiState.value.plan!!.garments.none { it.id == "s_suede" })
    }

    @Test
    fun packingViewModelWiresNeuralCompatibilityScorerAndEmbeddings() = runTest {
        val closet = seedPackingCloset()
        val embVec = Float16Codec.encodeEmbedding(FloatArray(768) { idx -> if (idx == 0) 1f else 0f })
        val embeddings = closet.map { GarmentEmbedding(it.id, embVec) }
        val baseRepo = FakePackingRepository(closet)
        val repoWithEmbeddings = object : WardrobeRepository by baseRepo {
            override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = embeddings
        }
        var seenEmbedCount = 0
        var neuralCalls = 0
        val fakeNeural = object : NeuralCompatibilityScorer {
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction {
                neuralCalls++
                seenEmbedCount = maxOf(seenEmbedCount, embeddingsByGarmentId.size)
                val boosted = if (outfit.bottom.id == "b_dn") 95.0 else 44.0
                return NeuralOutfitPrediction(neuralScore = boosted)
            }
        }
        val engine = OutfitScoringEngine(neuralScorer = fakeNeural)
        val vm = PackingViewModel(
            repository = repoWithEmbeddings,
            packingSolver = SetCoverPackingSolver(engine),
            scoringEngine = engine,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.updateDays(2)
        vm.updateLaneCount(OccasionLane.REGULAR, 2)
        vm.generatePlan()
        advanceUntilIdle()

        val plan = vm.uiState.value.plan
        assertNotNull(plan)
        assertTrue("Expected NeuralCompatibilityScorer invocations in Packing", neuralCalls > 0)
        assertTrue("Expected all closet embeddings loaded", seenEmbedCount == closet.size)
        val regularOutfits = plan!!.coveredOutfitsByLane[OccasionLane.REGULAR].orEmpty()
        assertTrue(regularOutfits.isNotEmpty())
        assertTrue(regularOutfits.any { it.neuralScore == 95.0 || it.neuralScore == 44.0 })
    }

    @Test
    fun onePieceAndAccessoryPackingExcludesDraftsAndLoadsSavedPackWithoutNpe() = runTest {
        val closetWithDrafts = listOf(
            packingGarment("op_nvy", "Navy Midi Dress", GarmentSlot.ONE_PIECE, ColorBucket.NAVY, formality = 3),
            packingGarment("op_olv", "Olive Jumpsuit", GarmentSlot.ONE_PIECE, ColorBucket.OLIVE, formality = 3),
            packingGarment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 3, isBridge = true),
            packingGarment("acc_watch", "Black Watch", GarmentSlot.ACCESSORY, ColorBucket.BLACK, formality = 3, isBridge = true),
            packingGarment("l_olv", "Olive Shacket", GarmentSlot.LAYER, ColorBucket.OLIVE, formality = 3, warmth = WarmthTier.MID),
            packingGarment("t_draft", "Draft Top", GarmentSlot.TOP, ColorBucket.WHITE, formality = 3, isDraft = true),
            packingGarment("b_draft", "Draft Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM, isDraft = true),
            packingGarment("op_draft", "Draft Dress", GarmentSlot.ONE_PIECE, ColorBucket.BLACK, formality = 3, isDraft = true),
            packingGarment("s_draft", "Draft Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.BLACK, formality = 3, isBridge = true, isDraft = true),
            packingGarment("acc_draft", "Draft Tote", GarmentSlot.ACCESSORY, ColorBucket.BEIGE_KHAKI, formality = 3, isBridge = true, isDraft = true),
        )
        val baseRepo = FakePackingRepository(closetWithDrafts)
        assertEquals(5, baseRepo.getAllGarments().size)
        assertEquals(5, baseRepo.observeGarments().first().size)

        // Wrap with an unfiltered repository to also verify PackingViewModel's defense-in-depth draft exclusion.
        val unfilteredRepo = object : WardrobeRepository by baseRepo {
            private val rawFlow = MutableStateFlow(closetWithDrafts)
            override fun observeGarments(): Flow<List<Garment>> = rawFlow
            override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> = closetWithDrafts
        }

        val vm = PackingViewModel(
            repository = unfilteredRepo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = FakeEdgeAiAdvisor(EdgeAiCapability.UNAVAILABLE),
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(5, vm.uiState.value.closetSize)

        vm.updateTitle("Coastal One-Piece Weekend")
        vm.updateDays(2)
        vm.updateTargetTempC(21.0)
        vm.updatePrecipProb(10.0)
        vm.updateLaneCount(OccasionLane.COLLEGE, 1)
        vm.updateLaneCount(OccasionLane.REGULAR, 1)
        vm.generatePlan()
        advanceUntilIdle()

        val plan = vm.uiState.value.plan
        assertNotNull(plan)
        assertTrue(plan!!.isFullyCovered)
        assertTrue(plan.garments.none { it.isDraft })
        assertTrue(plan.packedBySlot[GarmentSlot.ONE_PIECE].orEmpty().isNotEmpty())
        assertTrue(plan.packedBySlot[GarmentSlot.ACCESSORY].orEmpty().any { it.id == "acc_watch" })

        val collegeOutfits = plan.coveredOutfitsByLane[OccasionLane.COLLEGE].orEmpty()
        assertTrue(collegeOutfits.isNotEmpty())
        assertTrue(collegeOutfits.all { it.isOnePiece && it.top == null && it.bottom == null && it.accessory?.id == "acc_watch" })

        vm.saveCurrentPlan()
        advanceUntilIdle()
        val saved = vm.uiState.value.savedPacks.single()

        // Reload saved pack (plus an extra stale/draft ID) to verify loadSavedPack handles null top/bottom and excludes drafts.
        val packWithDraftId = saved.copy(garmentIds = saved.garmentIds + listOf("op_draft", "t_draft"))
        vm.loadSavedPack(packWithDraftId)
        advanceUntilIdle()

        val reloaded = vm.uiState.value.plan
        assertNotNull(reloaded)
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(reloaded!!.garments.none { it.isDraft })
        assertTrue(reloaded.packedBySlot[GarmentSlot.ONE_PIECE].orEmpty().isNotEmpty())
        assertTrue(reloaded.packedBySlot[GarmentSlot.ACCESSORY].orEmpty().any { it.id == "acc_watch" })
        assertTrue(reloaded.totalUniqueOutfits >= 1)
        assertTrue(reloaded.coveredOutfitsByLane[OccasionLane.COLLEGE].orEmpty().all { it.isOnePiece })
    }

    @Test
    fun offlineItineraryParsesPromptAndAuditsRainFailureWithBackupResolution() = runTest {
        val closetWithSingleRainSafeAndBackup = listOf(
            packingGarment("t_blk", "Black Crew Tee", GarmentSlot.TOP, ColorBucket.BLACK, formality = 3),
            packingGarment("t_nvy", "Navy Oxford", GarmentSlot.TOP, ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN),
            packingGarment("b_bge", "Beige Trousers", GarmentSlot.BOTTOM, ColorBucket.BEIGE_KHAKI, formality = 3, fabric = FabricClass.CHINO_TWILL),
            packingGarment("b_dn", "Dark Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
            packingGarment("l_olv", "Olive Shacket", GarmentSlot.LAYER, ColorBucket.OLIVE, formality = 3, warmth = WarmthTier.MID),
            packingGarment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 4, isBridge = true),
            packingGarment("s_boot", "Black Leather Boot", GarmentSlot.FOOTWEAR, ColorBucket.BLACK, formality = 2, rainSensitive = false),
            packingGarment("s_suede", "Suede Loafer", GarmentSlot.FOOTWEAR, ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
        )
        val repo = FakePackingRepository(closetWithSingleRainSafeAndBackup)
        val vm = PackingViewModel(
            repository = repo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = null,
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.edgeAiAvailable)
        vm.updateWildcardPrompt("5 days Tokyo + Kyoto, rain 60%, 2 client dinners")
        vm.parseWildcardOccasion()
        advanceUntilIdle()

        assertEquals(5, vm.uiState.value.days)
        assertEquals(60.0, vm.uiState.value.precipProb, 1e-6)
        assertEquals(2, vm.uiState.value.laneCounts[OccasionLane.DATE])
        assertEquals("Tokyo + Kyoto", vm.uiState.value.title)

        val initialAudit = vm.uiState.value.capsuleAudit
        assertNotNull(initialAudit)
        assertTrue(initialAudit!!.hasSinglePointFootwearReliance)
        assertTrue(initialAudit.suggestedBackupGarments.isNotEmpty())

        val backupId = initialAudit.suggestedBackupGarments.first().id
        val initialCount = vm.uiState.value.plan!!.garments.size
        vm.addBackupGarment(backupId)
        advanceUntilIdle()

        assertEquals(initialCount + 1, vm.uiState.value.plan!!.garments.size)
        assertTrue(vm.uiState.value.plan!!.garments.any { it.id == backupId })
        assertFalse(vm.uiState.value.capsuleAudit!!.hasSinglePointFootwearReliance)
        assertFalse(vm.uiState.value.capsuleAudit!!.hasSinglePointRainFailure)

        // Verify single-point rain failure when rainSensitive suede is the only formal footwear at 45% precip
        val suedeOnlyRepo = FakePackingRepository(
            listOf(
                packingGarment("t_wht", "White Crew Tee", GarmentSlot.TOP, ColorBucket.WHITE, formality = 3),
                packingGarment("t_nvy", "Navy Oxford", GarmentSlot.TOP, ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN),
                packingGarment("b_bge", "Beige Trousers", GarmentSlot.BOTTOM, ColorBucket.BEIGE_KHAKI, formality = 3),
                packingGarment("b_dn", "Dark Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
                packingGarment("l_olv", "Olive Shacket", GarmentSlot.LAYER, ColorBucket.OLIVE, formality = 3, warmth = WarmthTier.MID),
                packingGarment("s_suede", "Black Suede Loafer", GarmentSlot.FOOTWEAR, ColorBucket.BLACK, formality = 4, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true, isBridge = true),
                packingGarment("s_rain_safe", "Weather Boot", GarmentSlot.FOOTWEAR, ColorBucket.BLACK, formality = 2, rainSensitive = false, occasions = setOf(OccasionLane.REGULAR, OccasionLane.OUTING)),
            ),
        )
        val rainVm = PackingViewModel(
            repository = suedeOnlyRepo,
            packingSolver = SetCoverPackingSolver.Default,
            scoringEngine = OutfitScoringEngine.Default,
            edgeAiAdvisor = null,
            clockMs = { 5_000_000L },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { rainVm.uiState.collect {} }
        advanceUntilIdle()
        rainVm.updateDays(4)
        rainVm.updatePrecipProb(10.0)
        rainVm.updateLaneCount(OccasionLane.DATE, 2)
        rainVm.updateLaneCount(OccasionLane.REGULAR, 2)
        rainVm.updateLaneCount(OccasionLane.COLLEGE, 0)
        rainVm.generatePlan()
        advanceUntilIdle()

        assertTrue(rainVm.uiState.value.plan!!.garments.none { it.id == "s_rain_safe" })
        assertFalse(rainVm.uiState.value.capsuleAudit!!.hasSinglePointRainFailure)

        // Shift rain probability to 60% -> flags single-point rain failure and suggests rain-safe backup
        rainVm.updatePrecipProb(60.0)
        advanceUntilIdle()

        val rainAudit = rainVm.uiState.value.capsuleAudit!!
        assertTrue(rainAudit.hasSinglePointRainFailure)
        assertTrue(rainAudit.hasSinglePointFootwearReliance)
        assertTrue(rainAudit.rainSensitiveFootwear.any { it.id == "s_suede" })
        assertTrue(rainAudit.suggestedBackupGarments.any { it.id == "s_rain_safe" })
        rainVm.addBackupGarment("s_rain_safe")
        advanceUntilIdle()
        val afterBackupAudit = rainVm.uiState.value.capsuleAudit!!
        assertEquals(2, afterBackupAudit.packedFootwearCount)
        assertTrue(afterBackupAudit.suggestedBackupGarments.isEmpty())
        assertTrue(rainVm.uiState.value.plan!!.garments.any { it.id == "s_rain_safe" })
        assertTrue(
            rainVm.uiState.value.plan!!.coveredOutfitsByLane[OccasionLane.REGULAR]
                .orEmpty()
                .any { it.footwear.id == "s_rain_safe" },
        )
    }
}

internal class FakeEdgeAiAdvisor(
    private val capability: EdgeAiCapability,
) : EdgeAiAdvisor {
    override suspend fun checkCapability(): EdgeAiCapability = capability

    override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
        WildcardContextResult(
            lane = OccasionLane.REGULAR,
            targetTempC = 12.0,
            precipProb = 80.0,
            requestedDays = 4,
            laneCounts = mapOf(
                OccasionLane.REGULAR to 2,
                OccasionLane.DATE to 2,
            ),
            summary = "Parsed 4 rainy days at 12°C",
            usedEdgeAi = true,
        )

    override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult? = null
}

internal class FakePackingRepository(initialGarments: List<Garment>) : WardrobeRepository {
    private val garmentsFlow = MutableStateFlow(initialGarments)
    private val tripPacksFlow = MutableStateFlow<List<TripPack>>(emptyList())

    override fun observeGarments(): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filterNot { it.isDraft } }
    override fun observeAvailableGarments(nowEpochMs: Long): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { !it.isDraft && !it.isOnCooldown(nowEpochMs) } }
    override suspend fun getAllGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filterNot { it.isDraft }
    override suspend fun getAvailableGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { !it.isDraft && !it.isOnCooldown(nowEpochMs) }
    override fun observeDraftGarments(): Flow<List<Garment>> =
        garmentsFlow.map { list -> list.filter { it.isDraft } }
    override suspend fun getDraftGarments(nowEpochMs: Long): List<Garment> =
        garmentsFlow.value.filter { it.isDraft }
    override suspend fun getGarmentById(id: String, nowEpochMs: Long): Garment? = garmentsFlow.value.firstOrNull { it.id == id }
    override suspend fun upsertGarment(garment: Garment, embeddingFp16: ByteArray?) {}
    override suspend fun deleteGarment(id: String) {}
    override suspend fun updateStockCount(id: String, stockCount: Int) {}
    override suspend fun getGarmentEmbedding(id: String): GarmentEmbedding? = null
    override suspend fun getAllEmbeddings(): List<GarmentEmbedding> = emptyList()
    override suspend fun saveEmbedding(embedding: GarmentEmbedding) {}
    override suspend fun markDidLaundry() {}
    override suspend fun markCleanNow(garmentId: String) {}
    override suspend fun expireFinishedCooldowns(nowEpochMs: Long) {}
    override fun observePairEdges(): Flow<List<PairEdge>> = MutableStateFlow(emptyList())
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
    override fun observeWeather(): Flow<WeatherContext?> = MutableStateFlow(null)
    override suspend fun getWeather(): WeatherContext? = null
    override suspend fun saveWeather(weather: WeatherContext) {}
    override fun observeTripPacks(): Flow<List<TripPack>> = tripPacksFlow
    override suspend fun getTripPack(id: String): TripPack? = tripPacksFlow.value.firstOrNull { it.id == id }
    override suspend fun saveTripPack(tripPack: TripPack) {
        tripPacksFlow.value = tripPacksFlow.value.filterNot { it.id == tripPack.id } + tripPack
    }
    override suspend fun deleteTripPack(id: String) {
        tripPacksFlow.value = tripPacksFlow.value.filterNot { it.id == id }
    }
}

internal fun seedPackingCloset(): List<Garment> = listOf(
    packingGarment("t_blk", "Black Crew Tee", GarmentSlot.TOP, ColorBucket.BLACK, formality = 2),
    packingGarment("t_nvy", "Navy Oxford", GarmentSlot.TOP, ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN),
    packingGarment("b_bge", "Beige Trousers", GarmentSlot.BOTTOM, ColorBucket.BEIGE_KHAKI, formality = 3, fabric = FabricClass.CHINO_TWILL),
    packingGarment("b_dn", "Dark Jeans", GarmentSlot.BOTTOM, ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
    packingGarment("s_wht", "White Sneaker", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 3, isBridge = true),
    packingGarment("s_suede", "Suede Loafer", GarmentSlot.FOOTWEAR, ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
    packingGarment("l_olv", "Olive Shacket", GarmentSlot.LAYER, ColorBucket.OLIVE, formality = 3, warmth = WarmthTier.MID),
    packingGarment("t_gym", "Gym Tee", GarmentSlot.TOP, ColorBucket.CHARCOAL, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
    packingGarment("b_gym", "Gym Shorts", GarmentSlot.BOTTOM, ColorBucket.BLACK, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
    packingGarment("s_gym", "Running Shoe", GarmentSlot.FOOTWEAR, ColorBucket.WHITE, formality = 1, fabric = FabricClass.POLY_ATHLETIC, occasions = setOf(OccasionLane.GYM)),
)

internal fun packingGarment(
    id: String,
    name: String,
    slot: GarmentSlot,
    color: ColorBucket,
    formality: Int = 3,
    fabric: FabricClass = FabricClass.COTTON_KNIT,
    warmth: WarmthTier = WarmthTier.LIGHT,
    occasions: Set<OccasionLane> = setOf(
        OccasionLane.COLLEGE,
        OccasionLane.REGULAR,
        OccasionLane.DATE,
        OccasionLane.OUTING,
    ),
    isBridge: Boolean = false,
    rainSensitive: Boolean = false,
    isDraft: Boolean = false,
): Garment = Garment(
    id = id,
    name = name,
    slot = slot,
    subCategory = name,
    primaryColor = color,
    lightnessTier = color.defaultLightness,
    formality = formality,
    fit = GarmentFit.REGULAR,
    pattern = GarmentPattern.SOLID,
    fabric = fabric,
    warmth = warmth,
    occasions = occasions,
    isVersatileBridge = isBridge,
    rainSensitive = rainSensitive,
    isDraft = isDraft,
)
