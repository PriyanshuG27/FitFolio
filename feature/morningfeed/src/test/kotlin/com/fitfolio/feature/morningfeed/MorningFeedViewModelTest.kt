package com.fitfolio.feature.morningfeed

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.EdgeAiAdvisor
import com.fitfolio.core.model.EdgeAiCapability
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.FavoriteOutfit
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
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.StylingTipResult
import com.fitfolio.core.model.TasteRule
import com.fitfolio.core.model.UserTasteModelState
import com.fitfolio.core.model.WarmthTier
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.model.WildcardContextRequest
import com.fitfolio.core.model.WildcardContextResult
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.weather.WeatherLocation
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.core.weather.WeatherSyncResult
import com.fitfolio.core.weather.WeatherSyncSource
import com.fitfolio.feature.morningfeed.calendar.CalendarDateUtil
import kotlinx.coroutines.Dispatchers
import java.util.TimeZone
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
        assertTrue(collegeOutfits.none { it.top?.id == "t_gym" || it.bottom?.id == "b_gym" || it.footwear.id == "s_gym" })

        for (lane in listOf(OccasionLane.REGULAR, OccasionLane.DATE, OccasionLane.OUTING)) {
            vm.selectLane(lane)
            advanceUntilIdle()
            assertEquals(lane, vm.uiState.value.selectedLane)
            assertTrue(vm.uiState.value.outfits.isNotEmpty())
            assertTrue(vm.uiState.value.outfits.none { it.top?.id == "t_gym" })
        }

        vm.selectLane(OccasionLane.GYM)
        advanceUntilIdle()
        val gymOutfits = vm.uiState.value.outfits
        assertEquals(OccasionLane.GYM, vm.uiState.value.selectedLane)
        assertTrue(gymOutfits.isNotEmpty())
        assertTrue(gymOutfits.all { it.top?.id == "t_gym" && it.bottom?.id == "b_gym" && it.footwear.id == "s_gym" })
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
        assertEquals(requireNotNull(replacement.top).id, requireNotNull(displayedAfterSwap.top).id)
        val swappedKey = MorningFeedViewModel.outfitKey(displayedAfterSwap)
        assertNotNull(vm.uiState.value.swapComparisonsByOutfitKey[swappedKey])

        // Rate swapped look as "Looks Better" -> ML updates positive affinity for the new pair
        vm.rateSwap(displayedAfterSwap, preferSwapped = true)
        advanceUntilIdle()
        assertEquals(1, repo.swapPreferenceCalls)
        val (sA, sB) = PairEdge.canonicalKey(requireNotNull(replacement.top).id, requireNotNull(replacement.bottom).id)
        assertTrue((repo.getPairEdge(sA, sB)?.affinityScore ?: 0.0) > 0.0)
        assertEquals(
            com.fitfolio.core.ui.components.SwapPreference.BETTER,
            vm.uiState.value.swapComparisonsByOutfitKey[swappedKey]?.preference,
        )

        val neverTarget = vm.uiState.value.outfits.first()
        vm.openNeverPairDialog(neverTarget)
        advanceUntilIdle()
        assertEquals(neverTarget, vm.uiState.value.neverPairTarget)
        val neverTopId = requireNotNull(neverTarget.top).id
        val neverBottomId = requireNotNull(neverTarget.bottom).id
        vm.confirmNeverPair(neverTarget, neverTopId, neverBottomId)
        advanceUntilIdle()
        assertNull(vm.uiState.value.neverPairTarget)
        assertEquals(1, repo.neverPairCalls)
        val (kA, kB) = PairEdge.canonicalKey(neverTopId, neverBottomId)
        assertTrue(repo.getPairEdge(kA, kB)?.vetoed == true)
        assertTrue(vm.uiState.value.outfits.none { it.top?.id == neverTopId && it.bottom?.id == neverBottomId })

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
        val (abA, abB) = PairEdge.canonicalKey(requireNotNull(outfit.top).id, requireNotNull(outfit.bottom).id)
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
            val outfit = trainVm.uiState.value.outfits.first { it.top?.id == topId }
            trainVm.onRateOutfit(outfit, OutfitRatingLevel.LOVE)
            advanceUntilIdle()
        }
        listOf("t_b1", "t_b2", "t_b3").forEach { topId ->
            val outfit = trainVm.uiState.value.outfits.first { it.top?.id == topId }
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
        val scoredA = ranked.first { it.top?.id == "t_a_eval" }
        val scoredB = ranked.first { it.top?.id == "t_b_eval" }
        assertTrue("Expected scoredA.personalScore > 50, got ${scoredA.personalScore}", scoredA.personalScore > 50.0)
        assertTrue("Expected scoredB.personalScore < 50, got ${scoredB.personalScore}", scoredB.personalScore < 50.0)
        assertTrue("Expected scoredA.score (${scoredA.score}) > scoredB.score (${scoredB.score})", scoredA.score > scoredB.score)
        assertEquals("t_a_eval", ranked.first().top?.id)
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

    @Test
    fun plannedForTodayPromotedToCardZeroWhenCleanAndSkippedWhenDirtyOrDraft() = runTest {
        val now = 1_796_256_000_000L
        val utc = TimeZone.getTimeZone("UTC")
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utc)
        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "op_dress",
                name = "Olive Linen Jumpsuit",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Jumpsuit",
                primaryColor = ColorBucket.OLIVE,
                formality = 3,
            ),
            MorningFeedFixtures.garment(
                id = "acc_watch",
                name = "Silver Dress Watch",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Watch",
                primaryColor = ColorBucket.LIGHT_GRAY,
                formality = 3,
            ),
        )
        val plannedToday = PlannedOutfit(
            dateIso = todayIso,
            lane = OccasionLane.OUTING,
            onePieceId = "op_dress",
            footwearId = "s_wht",
            accessoryIds = listOf("acc_watch"),
            createdAtEpochMs = now,
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialPlannedOutfits = listOf(plannedToday),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val card0 = vm.uiState.value.outfits.first()
        val card0Key = MorningFeedViewModel.outfitKey(card0)
        assertEquals("op_dress", card0.onePiece?.id)
        assertEquals("s_wht", card0.footwear.id)
        assertEquals("acc_watch", card0.accessory?.id)
        assertEquals(card0Key, vm.uiState.value.plannedForTodayKey)
        assertEquals(OccasionLane.OUTING, vm.uiState.value.plannedForTodayLane)
        // Promoted outfit should not appear twice in the feed
        assertEquals(1, vm.uiState.value.outfits.count { MorningFeedViewModel.outfitKey(it) == card0Key })

        // Mark one constituent piece in laundry -> Card #0 promotion drops cleanly
        repo.garmentsFlow.value = repo.garmentsFlow.value.map {
            if (it.id == "op_dress") it.copy(inLaundry = true) else it
        }
        advanceUntilIdle()
        assertNull(vm.uiState.value.plannedForTodayKey)
        assertTrue(vm.uiState.value.outfits.none { it.onePiece?.id == "op_dress" })

        // Restore clean state, then mark piece as draft -> still excluded from feed & Card #0
        repo.garmentsFlow.value = repo.garmentsFlow.value.map {
            if (it.id == "op_dress") it.copy(inLaundry = false, isDraft = true) else it
        }
        advanceUntilIdle()
        assertNull(vm.uiState.value.plannedForTodayKey)
        assertTrue(vm.uiState.value.outfits.none { it.onePiece?.id == "op_dress" })
    }

    @Test
    fun favoriteToggleSavesAndDeletesTwoPieceAndOnePieceOutfits() = runTest {
        val now = 1_796_256_000_000L
        val utc = TimeZone.getTimeZone("UTC")
        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "op_slip",
                name = "Navy Midi Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Midi Dress",
                primaryColor = ColorBucket.NAVY,
                formality = 3,
            ),
            MorningFeedFixtures.garment(
                id = "acc_belt",
                name = "Leather Belt",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Belt",
                primaryColor = ColorBucket.BROWN_TAN,
                formality = 3,
            ),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            initialLane = OccasionLane.COLLEGE,
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val twoPiece = vm.uiState.value.outfits.first { it.top != null && it.bottom != null }
        val twoPieceKey = MorningFeedViewModel.outfitKey(twoPiece)
        vm.toggleFavorite(twoPiece)
        advanceUntilIdle()

        assertTrue(twoPieceKey in vm.uiState.value.favoriteOutfitKeys)
        assertEquals(1, repo.getFavoriteOutfits().size)

        val onePieceCandidate = vm.uiState.value.outfits.firstOrNull { it.onePiece?.id == "op_slip" }
            ?: OutfitCandidate(
                onePiece = closet.first { it.id == "op_slip" },
                footwear = closet.first { it.id == "s_wht" },
                accessory = closet.first { it.id == "acc_belt" },
                score = 88.0,
                ruleScore = 88.0,
                colorScore = 88.0,
                silhouetteScore = 88.0,
                footwearScore = 88.0,
                faceScore = 50.0,
                untriedMatch = com.fitfolio.core.model.UntriedMatchMetadata(isUntried = false),
            )
        val onePieceKey = MorningFeedViewModel.outfitKey(onePieceCandidate)
        vm.toggleFavorite(onePieceCandidate)
        advanceUntilIdle()

        assertTrue(onePieceKey in vm.uiState.value.favoriteOutfitKeys)
        val savedOnePiece = repo.getFavoriteOutfits().first { it.onePieceId == "op_slip" }
        assertNull(savedOnePiece.topId)
        assertNull(savedOnePiece.bottomId)
        assertEquals(listOf("acc_belt"), savedOnePiece.accessoryIds)

        // Toggle off both favorites
        vm.toggleFavorite(twoPiece)
        advanceUntilIdle()
        vm.toggleFavorite(onePieceCandidate)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.favoriteOutfitKeys.isEmpty())
        assertTrue(repo.getFavoriteOutfits().isEmpty())
    }

    @Test
    fun onePieceAndAccessoryOutfitsSupportFeedActionsAndDraftsStayExcluded() = runTest {
        val closet = listOf(
            MorningFeedFixtures.garment("op_1", "Black Jumpsuit", GarmentSlot.ONE_PIECE, subCategory = "Jumpsuit", primaryColor = ColorBucket.BLACK, formality = 3, stockCount = 2),
            MorningFeedFixtures.garment("op_2", "Navy Shirt Dress", GarmentSlot.ONE_PIECE, subCategory = "Shirt Dress", primaryColor = ColorBucket.NAVY, formality = 3, stockCount = 2),
            MorningFeedFixtures.garment("op_draft", "Draft Gown", GarmentSlot.ONE_PIECE, subCategory = "Dress", primaryColor = ColorBucket.WHITE, formality = 3, isDraft = true),
            MorningFeedFixtures.garment("acc_watch", "Silver Watch", GarmentSlot.ACCESSORY, subCategory = "Watch", primaryColor = ColorBucket.LIGHT_GRAY, formality = 3, stockCount = 2),
            MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true, stockCount = 3),
        )
        val repo = FakeMorningFeedRepository(initialGarments = closet)
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val outfits = vm.uiState.value.outfits
        assertTrue(outfits.isNotEmpty())
        assertTrue(outfits.none { it.onePiece?.id == "op_draft" })
        val onePieceLook = outfits.first { it.onePiece != null }

        // Swap ONE_PIECE slot
        vm.openSwapSheet(onePieceLook, GarmentSlot.ONE_PIECE)
        advanceUntilIdle()
        val swapState = vm.uiState.value.activeSwapState
        assertNotNull(swapState)
        assertTrue(swapState!!.candidates.isNotEmpty())
        val replacement = swapState.candidates.first()
        vm.confirmSwap(onePieceLook, GarmentSlot.ONE_PIECE, replacement)
        advanceUntilIdle()
        assertEquals(1, repo.swapCalls)

        val swappedFirst = vm.uiState.value.outfits.first()
        vm.rateSwap(swappedFirst, preferSwapped = true)
        advanceUntilIdle()

        // Rate & Wore This & Never-Pair on One-Piece look
        vm.onRateOutfit(swappedFirst, OutfitRatingLevel.LOVE)
        advanceUntilIdle()
        assertEquals(1, repo.ratingCalls)

        vm.onWoreThis(swappedFirst)
        advanceUntilIdle()
        assertEquals(1, repo.woreCalls)

        val neverTarget = vm.uiState.value.outfits.first()
        val onePieceId = requireNotNull(neverTarget.onePiece).id
        vm.confirmNeverPair(neverTarget, onePieceId, neverTarget.footwear.id)
        advanceUntilIdle()
        assertEquals(1, repo.neverPairCalls)
        assertTrue(vm.uiState.value.outfits.none { it.onePiece?.id == onePieceId && it.footwear.id == neverTarget.footwear.id })
    }

    @Test
    fun compoundConstraintRepairProducesDiffPlanWithoutSilentWrites() = runTest {
        val closet = listOf(
            MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, subCategory = "Tailored Trousers", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 4, fabric = FabricClass.WOOL, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_snk", "White Court Sneakers", GarmentSlot.FOOTWEAR, subCategory = "Minimalist Sneaker", primaryColor = ColorBucket.WHITE, formality = 3, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("s_oxf", "Espresso Leather Oxford", GarmentSlot.FOOTWEAR, subCategory = "Dress Oxford", primaryColor = ColorBucket.BROWN_TAN, formality = 4, fabric = FabricClass.LEATHER_DRESS, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
            MorningFeedFixtures.garment("l_crm", "Cream Linen Overshirt", GarmentSlot.LAYER, subCategory = "Overshirt / Shacket", primaryColor = ColorBucket.OFF_WHITE_CREAM, formality = 3, fabric = FabricClass.OXFORD_POPLIN, warmth = WarmthTier.MID, occasions = setOf(OccasionLane.COLLEGE, OccasionLane.REGULAR)),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 5.0),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.REGULAR,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        val initialTopOutfit = vm.uiState.value.outfits.first().copy(
            footwear = closet.first { it.id == "s_snk" },
            layer = closet.first { it.id == "l_crm" },
        )
        vm.updateConstraintRepairQuery("Client pitch at 10 AM, humid outside, then AC train, NO sneakers, keep cream overshirt")
        vm.submitConstraintRepair(initialTopOutfit)
        advanceUntilIdle()

        val plan = requireNotNull(vm.uiState.value.activeRepairPlan)
        assertEquals(OccasionLane.COLLEGE, plan.parsedLane)
        assertEquals("l_crm", plan.proposal.candidateOutfit?.layer?.id)
        assertEquals("s_oxf", plan.proposal.candidateOutfit?.footwear?.id)
        assertTrue(plan.proposal.mutations.isNotEmpty())
        assertNotNull(plan.suggestedRule)
        assertFalse(vm.uiState.value.isRepairRuleSaved)

        // Zero silent DB mutations on repair analysis
        assertEquals(0, repo.upsertTasteRuleCalls)
        assertEquals(0, repo.woreCalls)
        assertEquals(0, repo.markCleanCalls.size)
        assertTrue(repo.plannedOutfitsFlow.value.isEmpty())

        // Explicit save rule persists only on click & filters matching lane
        vm.saveRepairTasteRule()
        advanceUntilIdle()
        assertEquals(1, repo.upsertTasteRuleCalls)
        assertTrue(vm.uiState.value.isRepairRuleSaved)

        vm.selectLane(OccasionLane.COLLEGE)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.outfits.isNotEmpty())
        assertTrue(vm.uiState.value.outfits.none { it.footwear.id == "s_snk" })
    }

    @Test
    fun laundryUnblockAndWeatherBriefingRequireExplicitUserAction() = runTest {
        val now = 1_700_000_000_000L
        val utcZone = TimeZone.getTimeZone("UTC")
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utcZone)
        val closet = listOf(
            MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, inLaundry = true),
            MorningFeedFixtures.garment("t_blk", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3, inLaundry = false),
            MorningFeedFixtures.garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, subCategory = "Tailored Trousers", primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, inLaundry = false),
            MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, subCategory = "Loafer", primaryColor = ColorBucket.BROWN_TAN, formality = 3, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true, inLaundry = false),
            MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, rainSensitive = false, inLaundry = false),
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 75.0),
            initialPlannedOutfits = listOf(
                PlannedOutfit(
                    dateIso = todayIso,
                    lane = OccasionLane.COLLEGE,
                    topId = "t_blk",
                    bottomId = "b_bge",
                    footwearId = "s_suede",
                    createdAtEpochMs = now - 5_000L,
                ),
            ),
        )
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { now },
            timeZone = utcZone,
            initialLane = OccasionLane.COLLEGE,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Run laundry check: persists briefing ONLY, zero markClean calls
        vm.runLaundryUnblockCheck()
        advanceUntilIdle()
        assertEquals(0, repo.markCleanCalls.size)
        val laundryBriefing = vm.uiState.value.pendingBriefings.firstOrNull {
            it.type == AgentBriefingType.LAUNDRY_UNBLOCK
        }
        assertNotNull(laundryBriefing)
        assertEquals(listOf("t_nvy"), laundryBriefing?.targetGarmentIds)

        // Explicit [Mark Clean] tap cleans target and marks briefing APPLIED
        vm.markBriefingGarmentsClean(requireNotNull(laundryBriefing))
        advanceUntilIdle()
        assertEquals(listOf("t_nvy"), repo.markCleanCalls)
        assertTrue(
            repo.updateAgentBriefingStatusCalls.any {
                it.first == laundryBriefing.id && it.second == AgentBriefingStatus.APPLIED
            },
        )

        // Seed WEATHER_SHIFT_ALERT briefing and test resolve + apply + dismiss
        val weatherBriefing = AgentBriefing(
            id = "weather_shift_$todayIso",
            type = AgentBriefingType.WEATHER_SHIFT_ALERT,
            status = AgentBriefingStatus.PENDING,
            title = "Weather shift for today's College plan",
            summary = "Rain (75%) conflicts with Camel Suede Loafer.",
            actionLabel = "Apply in Studio",
            targetDateIso = todayIso,
            targetGarmentIds = listOf("s_wht"),
            diffMutations = listOf(
                AgentDiffMutation(
                    actionLabel = "Swap Footwear",
                    slot = GarmentSlot.FOOTWEAR,
                    previousGarmentId = "s_suede",
                    previousLabel = "Camel Suede Loafer",
                    nextGarmentId = "s_wht",
                    nextLabel = "White Court Sneaker",
                    scoreDelta = 3.0,
                    reason = "Dry replacement for 75% rain",
                ),
            ),
            scoreImpact = 3.0,
            createdAtEpochMs = now,
            expiresAtEpochMs = now + 86_400_000L,
        )
        repo.upsertAgentBriefing(weatherBriefing)
        advanceUntilIdle()

        val resolved = vm.resolveWeatherBriefingOutfit(weatherBriefing)
        assertEquals("s_wht", resolved?.footwear?.id)

        vm.applyWeatherBriefingToPlan(weatherBriefing)
        advanceUntilIdle()
        assertEquals("s_wht", repo.getPlannedOutfit(todayIso)?.footwearId)
        assertEquals(AgentBriefingStatus.APPLIED, repo.getAgentBriefing(weatherBriefing.id)?.status)

        val extraBriefing = AgentBriefing(
            id = "dismiss_me",
            type = AgentBriefingType.LAUNDRY_UNBLOCK,
            status = AgentBriefingStatus.PENDING,
            title = "Optional check",
            summary = "Dismiss check",
            actionLabel = "Mark Clean",
            targetGarmentIds = listOf("t_blk"),
            createdAtEpochMs = now,
        )
        repo.upsertAgentBriefing(extraBriefing)
        advanceUntilIdle()
        vm.dismissAgentBriefing(extraBriefing)
        advanceUntilIdle()
        assertEquals(AgentBriefingStatus.DISMISSED, repo.getAgentBriefing(extraBriefing.id)?.status)
    }

    @Test
    fun emptyInitialLaneAutoSwitchesToPopulatedLaneUntilUserSelectsEmptyLane() = runTest {
        val collegeAndDateCloset = listOf(
            MorningFeedFixtures.garment(
                id = "t_col",
                name = "College Tee",
                slot = GarmentSlot.TOP,
                primaryColor = ColorBucket.WHITE,
                occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
            ),
            MorningFeedFixtures.garment(
                id = "t_col2",
                name = "College Oxford",
                slot = GarmentSlot.TOP,
                primaryColor = ColorBucket.NAVY,
                occasions = setOf(OccasionLane.COLLEGE),
            ),
            MorningFeedFixtures.garment(
                id = "b_col",
                name = "Relaxed Chino",
                slot = GarmentSlot.BOTTOM,
                primaryColor = ColorBucket.BEIGE_KHAKI,
                occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
            ),
            MorningFeedFixtures.garment(
                id = "s_col",
                name = "Court Sneaker",
                slot = GarmentSlot.FOOTWEAR,
                primaryColor = ColorBucket.WHITE,
                occasions = setOf(OccasionLane.COLLEGE, OccasionLane.DATE),
            ),
        )
        val repo = FakeMorningFeedRepository(initialGarments = collegeAndDateCloset)
        val vm = MorningFeedViewModel(
            repository = repo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { 1_000_000L },
            initialLane = OccasionLane.REGULAR,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(OccasionLane.COLLEGE, vm.uiState.value.selectedLane)
        assertTrue(vm.uiState.value.outfits.isNotEmpty())
        assertTrue(vm.uiState.value.readyOutfitsByLane.isEmpty())

        vm.selectLane(OccasionLane.REGULAR)
        advanceUntilIdle()

        assertEquals(OccasionLane.REGULAR, vm.uiState.value.selectedLane)
        assertTrue(vm.uiState.value.outfits.isEmpty())
        assertTrue((vm.uiState.value.readyOutfitsByLane[OccasionLane.COLLEGE] ?: 0) >= 2)
        assertEquals(1, vm.uiState.value.readyOutfitsByLane[OccasionLane.DATE])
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
