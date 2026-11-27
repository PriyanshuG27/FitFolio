package com.fitfolio.feature.morningfeed

import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PairEdge
import com.fitfolio.core.scoring.OutfitScoringEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
}
