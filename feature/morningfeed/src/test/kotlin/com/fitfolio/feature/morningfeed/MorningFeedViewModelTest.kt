package com.fitfolio.feature.morningfeed

import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NeuralCompatibilityScorer
import com.fitfolio.core.model.NeuralOutfitPrediction
import com.fitfolio.core.model.NeuralOutfitTuple
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitCandidate
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.OutfitScoringEngine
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
