package com.fitfolio.feature.morningfeed

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.OutfitRatingLevel
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MorningFeedViewModelTest {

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
    fun fiveLaneAndGymIsolation() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val collegeOutfits = vm.uiState.value.outfits
        assertTrue(collegeOutfits.isNotEmpty())
        assertTrue(collegeOutfits.none { it.top.id == "t_gym" || it.bottom.id == "b_gym" || it.footwear.id == "s_gym" })

        for (lane in listOf(OccasionLane.REGULAR, OccasionLane.DATE, OccasionLane.OUTING)) {
            vm.selectLane(lane)
            advanceUntilIdle()
            assertEquals(lane, vm.uiState.value.selectedLane)
            assertTrue(vm.uiState.value.outfits.isNotEmpty())
            assertTrue(vm.uiState.value.outfits.none { it.top.id == "t_gym" })
        }

        vm.selectLane(OccasionLane.GYM)
        advanceUntilIdle()
        val gymOutfits = vm.uiState.value.outfits
        assertEquals(OccasionLane.GYM, vm.uiState.value.selectedLane)
        assertTrue(gymOutfits.isNotEmpty())
        assertTrue(gymOutfits.all { it.top.id == "t_gym" && it.bottom.id == "b_gym" && it.footwear.id == "s_gym" })
        assertNotNull(MorningFeedViewModel.defaultLaneForTime(1_000_000L))
    }

    @Test
    fun weatherRainAndWarmth() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.DATE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.outfits.any { it.footwear.id == "s_suede" || it.footwear.id == "s_wht" })

        vm.openWeatherSheet()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showWeatherSheet)
        vm.updateWeather(tempC = 18.0, precipProb = 85.0)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showWeatherSheet)
        assertEquals(85.0, vm.uiState.value.weather.precipProb, 1e-6)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())
        assertTrue(vm.uiState.value.outfits.none { it.footwear.id == "s_suede" })
    }

    @Test
    fun woreSwapAndNeverPair() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val firstOutfit = vm.uiState.value.outfits.first()
        vm.openSwapSheet(firstOutfit, GarmentSlot.TOP)
        advanceUntilIdle()
        val swapState = vm.uiState.value.activeSwapState
        assertNotNull(swapState)
        assertTrue(swapState!!.candidates.isNotEmpty())

        val replacement = swapState.candidates.first()
        vm.confirmSwap(firstOutfit, GarmentSlot.TOP, replacement)
        advanceUntilIdle()
        assertNull(vm.uiState.value.activeSwapState)
        assertEquals(1, repo.swapCalls)
        // Swapped combination must immediately appear in-place on card 0 with a comparison rating bar
        val displayedAfterSwap = vm.uiState.value.outfits.first()
        assertEquals(replacement.top.id, displayedAfterSwap.top.id)
        val swappedKey = MorningFeedViewModel.outfitKey(displayedAfterSwap)
        assertNotNull(vm.uiState.value.swapComparisonsByOutfitKey[swappedKey])

        // Rate swapped look as "Looks Better" -> ML updates positive affinity for the new pair
        vm.rateSwap(displayedAfterSwap, preferSwapped = true)
        advanceUntilIdle()
        assertEquals(1, repo.swapPreferenceCalls)
        val (sA, sB) = PairEdge.canonicalKey(replacement.top.id, replacement.bottom.id)
        assertTrue((repo.getPairEdge(sA, sB)?.affinityScore ?: 0.0) > 0.0)
        assertEquals(
            com.fitfolio.core.ui.components.SwapPreference.BETTER,
            vm.uiState.value.swapComparisonsByOutfitKey[swappedKey]?.preference,
        )

        val neverTarget = vm.uiState.value.outfits.first()
        vm.openNeverPairDialog(neverTarget)
        advanceUntilIdle()
        assertEquals(neverTarget, vm.uiState.value.neverPairTarget)
        vm.confirmNeverPair(neverTarget, neverTarget.top.id, neverTarget.bottom.id)
        advanceUntilIdle()
        assertNull(vm.uiState.value.neverPairTarget)
        assertEquals(1, repo.neverPairCalls)
        val (kA, kB) = PairEdge.canonicalKey(neverTarget.top.id, neverTarget.bottom.id)
        assertTrue(repo.getPairEdge(kA, kB)?.vetoed == true)
        assertTrue(vm.uiState.value.outfits.none { it.top.id == neverTarget.top.id && it.bottom.id == neverTarget.bottom.id })

        val nextOutfit = vm.uiState.value.outfits.first()
        vm.onWoreThis(nextOutfit)
        advanceUntilIdle()
        assertEquals(1, repo.woreCalls)
        assertEquals(1, repo.getTotalWoreCount())
    }

    @Test
    fun untriedAndEmptyCloset() = runTest {
        val emptyRepo = FakeMorningFeedRepository(initialGarments = emptyList())
        val emptyVm = MorningFeedViewModel(
            repository = emptyRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { emptyVm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(0, emptyVm.uiState.value.totalGarments)
        assertTrue(emptyVm.uiState.value.outfits.isEmpty())
        assertNull(emptyVm.uiState.value.emptyReason)

        // Populated closet with all items in laundry produces non-null veto diagnosis
        val laundryRepo = FakeMorningFeedRepository(
            initialGarments = MorningFeedFixtures.seedCloset().map {
                it.copy(inLaundry = true, cooldownUntilEpochMs = 9_999_999L)
            },
        )
        val laundryVm = MorningFeedViewModel(
            repository = laundryRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { laundryVm.uiState.collect {} }
        advanceUntilIdle()
        assertTrue(laundryVm.uiState.value.totalGarments > 0)
        assertTrue(laundryVm.uiState.value.outfits.isEmpty())
        assertNotNull(laundryVm.uiState.value.emptyReason)

        val populatedRepo = FakeMorningFeedRepository(
            initialGarments = MorningFeedFixtures.seedCloset(),
            initialWoreCount = 10,
        )
        val populatedVm = MorningFeedViewModel(
            repository = populatedRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { populatedVm.uiState.collect {} }
        advanceUntilIdle()

        assertNull(populatedVm.uiState.value.emptyReason)
        assertTrue(populatedVm.uiState.value.outfits.any { it.isUntriedMatch })
    }

    @Test
    fun openMeteoSyncCitySearchAndOfflineFallback() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val fakeWeatherRepo = FakeWeatherRepository(repo)
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
            weatherRepository = fakeWeatherRepo,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(1, fakeWeatherRepo.syncCalls)
        assertEquals(listOf(false), fakeWeatherRepo.forceRefreshHistory)
        assertEquals(WeatherLocation.DEFAULT.displayLabel, vm.uiState.value.weatherLocationName)
        assertTrue(vm.uiState.value.presetCities.contains("Tokyo"))
        assertEquals(24.0, vm.uiState.value.weather.tempC, 1e-6)
        assertTrue(vm.uiState.value.weatherStatusMessage?.contains("New Delhi") == true)

        // Preset city selection triggers selectLocationAndRefresh and updates weather
        fakeWeatherRepo.nextTempC = 12.0
        vm.selectPresetCity("Tokyo")
        advanceUntilIdle()
        assertEquals("Tokyo", fakeWeatherRepo.selectedLocation.value.name)
        assertTrue(vm.uiState.value.weatherLocationName?.contains("Tokyo") == true)
        assertEquals(12.0, vm.uiState.value.weather.tempC, 1e-6)

        // City search & selecting a searched city
        val mumbai = WeatherLocation("Mumbai", 19.0760, 72.8777, "India", "Maharashtra")
        fakeWeatherRepo.searchResults = listOf(mumbai)
        vm.updateCitySearchQuery("Mum")
        advanceUntilIdle()
        assertEquals(listOf("Mumbai, Maharashtra, India"), vm.uiState.value.citySearchResults)

        fakeWeatherRepo.nextTempC = 31.0
        vm.selectSearchedCity(0)
        advanceUntilIdle()
        assertEquals("", vm.uiState.value.citySearchQuery)
        assertTrue(vm.uiState.value.citySearchResults.isEmpty())
        assertEquals("Mumbai", fakeWeatherRepo.selectedLocation.value.name)
        assertEquals(31.0, vm.uiState.value.weather.tempC, 1e-6)

        // Offline refresh falls back gracefully without crashing and retains cached weather
        fakeWeatherRepo.simulateOffline = true
        vm.refreshLiveWeather()
        advanceUntilIdle()
        assertEquals(31.0, vm.uiState.value.weather.tempC, 1e-6)
        assertFalse(vm.uiState.value.isRefreshingWeather)
        assertTrue(vm.uiState.value.weatherStatusMessage?.contains("Offline") == true)
    }

    @Test
    fun neuralScorerWeakestPieceInstantSwapAndEdgeAiHooks() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val fakeNeural = object : NeuralCompatibilityScorer {
            override val isModelLoaded: Boolean = true
            override fun scoreOutfit(
                outfit: NeuralOutfitTuple,
                embeddingsByGarmentId: Map<String, GarmentEmbedding>,
            ): NeuralOutfitPrediction = NeuralOutfitPrediction(
                neuralScore = 82.0,
                slotMismatchProbs = if (outfit.footwear.id == "s_suede") {
                    mapOf(GarmentSlot.FOOTWEAR to 0.78)
                } else {
                    mapOf(GarmentSlot.FOOTWEAR to 0.12)
                },
                modelLoaded = true,
            )
        }
        val fakeAdvisor = object : EdgeAiAdvisor {
            override suspend fun checkCapability(): EdgeAiCapability = EdgeAiCapability.AVAILABLE
            override suspend fun parseWildcardContext(request: WildcardContextRequest): WildcardContextResult =
                WildcardContextResult(
                    lane = OccasionLane.DATE,
                    targetTempC = 19.0,
                    precipProb = 80.0,
                    summary = "Rainy date filter",
                    usedEdgeAi = true,
                )
            override suspend fun generateStylingTip(outfit: OutfitCandidate, context: ScoringContext): StylingTipResult =
                StylingTipResult(tip = "Roll the cuffs slightly for clean sneaker proportion.", usedEdgeAi = true)
        }

        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
            neuralScorer = fakeNeural,
            edgeAiAdvisor = fakeAdvisor,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(vm.uiState.value.edgeAiAvailable)
        val diagnosed = vm.uiState.value.outfits.firstOrNull { it.weakestPieceDiagnosis != null }
        assertNotNull(diagnosed)
        val diagnosis = diagnosed!!.weakestPieceDiagnosis!!
        assertEquals(GarmentSlot.FOOTWEAR, diagnosis.slot)
        assertTrue(diagnosis.suggestedSwapIds.isNotEmpty())

        val swapTargetId = diagnosis.suggestedSwapIds.first()
        vm.onInstantSwapSuggestion(diagnosed, diagnosis.slot, swapTargetId)
        advanceUntilIdle()
        assertEquals(1, repo.swapCalls)
        assertTrue(vm.uiState.value.outfits.any { it.footwear.id == swapTargetId })

        val topOutfit = vm.uiState.value.outfits.first()
        vm.requestStylingTip(topOutfit)
        advanceUntilIdle()
        val key = MorningFeedViewModel.outfitKey(topOutfit)
        assertEquals("Roll the cuffs slightly for clean sneaker proportion.", vm.uiState.value.stylingTipsByOutfitKey[key])

        vm.updateWildcardQuery("rainy coffee date")
        vm.applyWildcardFilter()
        advanceUntilIdle()
        assertEquals(OccasionLane.DATE, vm.uiState.value.selectedLane)
        assertTrue(vm.uiState.value.outfits.none { it.footwear.id == "s_suede" })
    }

    @Test
    fun rateOutfitPersistsAndToggles() = runTest {
        val seed = MorningFeedFixtures.seedCloset().map {
            it.copy(wearsSinceWash = 1, totalWears = 4, cooldownUntilEpochMs = 0L)
        }
        val repo = FakeMorningFeedRepository(initialGarments = seed)
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val outfit = vm.uiState.value.outfits.first()
        val key = MorningFeedViewModel.outfitKey(outfit)
        assertTrue(vm.uiState.value.ratedOutfitsByKey.isEmpty())
        assertNull(repo.getUserTasteModel())

        // 1. Tap LOVE -> updates UI, LinUCB updateCount=1, pair affinity = +0.27, no laundry/wear mutation
        vm.onRateOutfit(outfit, OutfitRatingLevel.LOVE)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.LOVE, vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(1, repo.ratingCalls)
        assertEquals(0, repo.getTotalWoreCount())
        assertEquals(1, repo.getUserTasteModel()?.updateCount)
        val (abA, abB) = PairEdge.canonicalKey(outfit.top.id, outfit.bottom.id)
        assertEquals(
            TasteGraphEngine.RATING_PAIR_SCALE * OutfitRatingLevel.LOVE.reward,
            repo.getPairEdge(abA, abB)!!.affinityScore,
            1e-6,
        )
        assertEquals(0, repo.getPairEdge(abA, abB)!!.pairWearCount)
        assertTrue(repo.garmentsFlow.value.all { it.wearsSinceWash == 1 && it.totalWears == 4 && it.cooldownUntilEpochMs == 0L })

        // 2. Change rating to PASS -> updates LinUCB updateCount=2, delta reverses LOVE and applies PASS without veto
        vm.onRateOutfit(outfit, OutfitRatingLevel.PASS)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.PASS, vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(2, repo.getUserTasteModel()?.updateCount)
        val passEdge = repo.getPairEdge(abA, abB)!!
        assertFalse(passEdge.vetoed)
        assertEquals(
            TasteGraphEngine.RATING_PAIR_SCALE * OutfitRatingLevel.PASS.reward,
            passEdge.affinityScore,
            1e-6,
        )

        // 3. Tap PASS again -> toggles OFF without inflating updateCount and reverses pair affinity to 0.0
        vm.onRateOutfit(outfit, OutfitRatingLevel.PASS)
        advanceUntilIdle()
        assertNull(vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals(2, repo.getUserTasteModel()?.updateCount)
        assertEquals(0.0, repo.getPairEdge(abA, abB)!!.affinityScore, 1e-6)
        val latestLog = repo.recentLogsFlow.value.first()
        assertEquals(OutfitAction.RATED, latestLog.action)
        assertNull(latestLog.ratingValue)

        // 4. Rate GOOD and verify persisted rating survives ViewModel reload
        vm.onRateOutfit(outfit, OutfitRatingLevel.GOOD)
        advanceUntilIdle()
        val reloadedVm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 2_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { reloadedVm.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.GOOD, reloadedVm.uiState.value.ratedOutfitsByKey[key])
        assertTrue(repo.garmentsFlow.value.all { it.wearsSinceWash == 1 && it.totalWears == 4 && it.cooldownUntilEpochMs == 0L })
    }

    @Test
    fun linUcbReranksWithEmbeddings() = runTest {
        val embA = Float16Codec.encodeEmbedding(Float16Codec.l2Normalize(FloatArray(768) { if (it < 384) 1f else 0f }))
        val embB = Float16Codec.encodeEmbedding(Float16Codec.l2Normalize(FloatArray(768) { if (it < 384) -1f else 0f }))
        val embC = Float16Codec.encodeEmbedding(Float16Codec.l2Normalize(FloatArray(768) { if (it % 2 == 0) 1f else 0f }))

        val bottom = MorningFeedFixtures.garment(
            id = "b_eval",
            name = "Beige Chinos",
            slot = GarmentSlot.BOTTOM,
            primaryColor = ColorBucket.BEIGE_KHAKI,
            formality = 3,
        )
        val shoe = MorningFeedFixtures.garment(
            id = "s_eval",
            name = "White Sneaker",
            slot = GarmentSlot.FOOTWEAR,
            primaryColor = ColorBucket.WHITE,
            formality = 3,
        )
        val topA1 = MorningFeedFixtures.garment(
            id = "t_a1",
            name = "Navy Oxford A1",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.NAVY,
            formality = 3,
            fabric = FabricClass.OXFORD_POPLIN,
        )
        val topA2 = topA1.copy(id = "t_a2", name = "Navy Oxford A2")
        val topA3 = topA1.copy(id = "t_a3", name = "Navy Oxford A3")
        val topB1 = MorningFeedFixtures.garment(
            id = "t_b1",
            name = "Navy Oxford B1",
            slot = GarmentSlot.TOP,
            subCategory = "Oxford Button-Down",
            primaryColor = ColorBucket.NAVY,
            formality = 3,
            fabric = FabricClass.OXFORD_POPLIN,
        )
        val topB2 = topB1.copy(id = "t_b2", name = "Navy Oxford B2")
        val topB3 = topB1.copy(id = "t_b3", name = "Navy Oxford B3")

        // Train with neuralScorer = null so embeddings must still be loaded for PersonalTasteBandit
        val trainRepo = FakeMorningFeedRepository(
            initialGarments = listOf(topA1, topA2, topA3, topB1, topB2, topB3, bottom, shoe),
            initialWoreCount = 30,
            initialEmbeddings = listOf(
                GarmentEmbedding("t_a1", embA),
                GarmentEmbedding("t_a2", embA),
                GarmentEmbedding("t_a3", embA),
                GarmentEmbedding("t_b1", embB),
                GarmentEmbedding("t_b2", embB),
                GarmentEmbedding("t_b3", embB),
                GarmentEmbedding("b_eval", embC),
                GarmentEmbedding("s_eval", embC),
            ),
        )
        val trainVm = MorningFeedViewModel(
            repository = trainRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
            neuralScorer = null,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { trainVm.uiState.collect {} }
        advanceUntilIdle()

        listOf("t_a1", "t_a2", "t_a3").forEach { topId ->
            val outfit = trainVm.uiState.value.outfits.first { it.top.id == topId }
            trainVm.onRateOutfit(outfit, OutfitRatingLevel.LOVE)
            advanceUntilIdle()
        }
        listOf("t_b1", "t_b2", "t_b3").forEach { topId ->
            val outfit = trainVm.uiState.value.outfits.first { it.top.id == topId }
            trainVm.onRateOutfit(outfit, OutfitRatingLevel.PASS)
            advanceUntilIdle()
        }

        val learnedTaste = requireNotNull(trainRepo.getUserTasteModel())
        assertEquals(6, learnedTaste.updateCount)
        assertTrue((0 until 24).any { learnedTaste.weights[it] != 0f })

        // Brand-new unseen garments with identical deterministic rules & zero pair edges
        val unseenA = topA1.copy(id = "t_a_eval", name = "Unseen Oxford A")
        val unseenB = topB1.copy(id = "t_b_eval", name = "Unseen Oxford B")
        val evalRepo = FakeMorningFeedRepository(
            initialGarments = listOf(unseenA, unseenB, bottom, shoe),
            initialWoreCount = 30,
            initialTasteModel = learnedTaste,
            initialEmbeddings = listOf(
                GarmentEmbedding("t_a_eval", embA),
                GarmentEmbedding("t_b_eval", embB),
                GarmentEmbedding("b_eval", embC),
                GarmentEmbedding("s_eval", embC),
            ),
        )
        val evalVm = MorningFeedViewModel(
            repository = evalRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 2_000_000L },
            initialLane = OccasionLane.COLLEGE,
            neuralScorer = null,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { evalVm.uiState.collect {} }
        advanceUntilIdle()

        val ranked = evalVm.uiState.value.outfits
        val scoredA = ranked.first { it.top.id == "t_a_eval" }
        val scoredB = ranked.first { it.top.id == "t_b_eval" }
        assertTrue("Expected scoredA.personalScore > 50, got ${scoredA.personalScore}", scoredA.personalScore > 50.0)
        assertTrue("Expected scoredB.personalScore < 50, got ${scoredB.personalScore}", scoredB.personalScore < 50.0)
        assertTrue("Expected scoredA.score (${scoredA.score}) > scoredB.score (${scoredB.score})", scoredA.score > scoredB.score)
        assertEquals("t_a_eval", ranked.first().top.id)
    }

    @Test
    fun rateOutfitRollbackOnError() = runTest {
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val outfit = vm.uiState.value.outfits.first()
        val key = MorningFeedViewModel.outfitKey(outfit)
        repo.failNextRating = true
        vm.onRateOutfit(outfit, OutfitRatingLevel.LOVE)
        advanceUntilIdle()

        assertNull(vm.uiState.value.ratedOutfitsByKey[key])
        assertFalse(vm.uiState.value.isSubmittingFeedback)
        assertEquals("Could not save outfit rating.", vm.uiState.value.feedbackBanner)

        // Succeed with GOOD, then fail on LOVE -> rolls back to GOOD
        vm.onRateOutfit(outfit, OutfitRatingLevel.GOOD)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.GOOD, vm.uiState.value.ratedOutfitsByKey[key])

        repo.failNextRating = true
        vm.onRateOutfit(outfit, OutfitRatingLevel.LOVE)
        advanceUntilIdle()
        assertEquals(OutfitRatingLevel.GOOD, vm.uiState.value.ratedOutfitsByKey[key])
        assertEquals("Could not save outfit rating.", vm.uiState.value.feedbackBanner)
    }

    @Test
    fun persistedLogsReconstructLatest() = runTest {
        val seed = MorningFeedFixtures.seedCloset()
        val logsDescWithTies = listOf(
            // Newest -> oldest (Room DESC order), including tied timestamps
            OutfitLog(
                id = "l4",
                topId = "t_nvy",
                bottomId = "b_bge",
                footwearId = "s_wht",
                layerId = null,
                lane = OccasionLane.COLLEGE,
                action = OutfitAction.RATED,
                loggedAtEpochMs = 2_000L,
                ratingValue = OutfitRatingLevel.LOVE.reward,
            ),
            OutfitLog(
                id = "l3",
                topId = "t_blk",
                bottomId = "b_bge",
                footwearId = "s_wht",
                layerId = null,
                lane = OccasionLane.COLLEGE,
                action = OutfitAction.RATED,
                loggedAtEpochMs = 1_500L,
                ratingValue = null,
            ),
            OutfitLog(
                id = "l2",
                topId = "t_blk",
                bottomId = "b_bge",
                footwearId = "s_wht",
                layerId = null,
                lane = OccasionLane.COLLEGE,
                action = OutfitAction.RATED,
                loggedAtEpochMs = 1_500L,
                ratingValue = OutfitRatingLevel.PASS.reward,
            ),
            OutfitLog(
                id = "l1",
                topId = "t_nvy",
                bottomId = "b_bge",
                footwearId = "s_wht",
                layerId = null,
                lane = OccasionLane.COLLEGE,
                action = OutfitAction.RATED,
                loggedAtEpochMs = 1_000L,
                ratingValue = OutfitRatingLevel.MEH.reward,
            ),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = seed,
            initialRecentLogs = logsDescWithTies,
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 3_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val toggledKey = MorningFeedViewModel.outfitKey("t_blk", "b_bge", "s_wht", null)
        val survivingKey = MorningFeedViewModel.outfitKey("t_nvy", "b_bge", "s_wht", null)
        assertNull(vm.uiState.value.ratedOutfitsByKey[toggledKey])
        assertEquals(OutfitRatingLevel.LOVE, vm.uiState.value.ratedOutfitsByKey[survivingKey])
    }

    private class FakeWeatherRepository(
        private val repo: FakeMorningFeedRepository,
    ) : WeatherRepository {
        private val _selectedLocation = MutableStateFlow(WeatherLocation.DEFAULT)
        override val selectedLocation: StateFlow<WeatherLocation> = _selectedLocation.asStateFlow()

        var syncCalls = 0
        val forceRefreshHistory = mutableListOf<Boolean>()
        var nextTempC = 24.0
        var nextPrecipProb = 10.0
        var simulateOffline = false
        var searchResults: List<WeatherLocation> = emptyList()

        override fun observeWeather(): Flow<WeatherContext?> = repo.observeWeather()

        override fun presetCities(): List<WeatherLocation> = WeatherLocation.CURATED_PRESETS

        override fun isCacheStale(weather: WeatherContext?, nowEpochMs: Long): Boolean = true

        override suspend fun syncIfStale(forceRefresh: Boolean): WeatherSyncResult {
            syncCalls += 1
            forceRefreshHistory.add(forceRefresh)
            val loc = _selectedLocation.value
            if (simulateOffline) {
                val cached = repo.getWeather() ?: WeatherContext(fetchedAtEpochMs = 0L)
                return WeatherSyncResult(
                    weather = cached,
                    location = loc,
                    source = WeatherSyncSource.OFFLINE_CACHE_FALLBACK,
                    isStale = true,
                    errorMessage = "Offline or weather service unreachable; using cached weather.",
                )
            }
            val fresh = WeatherContext(
                tempC = nextTempC,
                apparentTempC = nextTempC,
                precipProb = nextPrecipProb,
                humidity = 55.0,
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
                Result.failure(IllegalStateException("Offline or weather service unreachable; using cached weather."))
            } else {
                Result.success(searchResults)
            }
    }
}
