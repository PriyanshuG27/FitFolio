package com.fitfolio.feature.morningfeed.calendar

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.feature.morningfeed.FakeMorningFeedRepository
import com.fitfolio.feature.morningfeed.FakeMorningFeedWeatherRepository
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val utc = TimeZone.getTimeZone("UTC")
    private val baseNowMs = 1_796_256_000_000L // Deterministic UTC timestamp

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun sevenDayWeatherSyncAndDayForecastSelectionWorkEndToEnd() = runTest {
        val todayIso = CalendarDateUtil.epochMsToIsoDate(baseNowMs, utc)
        val tomorrowIso = CalendarDateUtil.addDays(todayIso, 1, utc)
        val forecasts = listOf(
            DailyWeatherForecast(
                dateIso = todayIso,
                tempMinC = 16.0,
                tempMaxC = 24.0,
                precipProbPct = 10,
                weatherCode = 1,
                conditionSummary = "Mainly clear",
                fetchedEpochMs = baseNowMs,
            ),
            DailyWeatherForecast(
                dateIso = tomorrowIso,
                tempMinC = 12.0,
                tempMaxC = 17.0,
                precipProbPct = 85,
                weatherCode = 63,
                conditionSummary = "Moderate rain",
                fetchedEpochMs = baseNowMs,
            ),
        )
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val weatherRepo = FakeMorningFeedWeatherRepository(repo).apply {
            nextWeeklyForecasts = forecasts
        }

        val vm = CalendarViewModel(
            repository = repo,
            weatherRepository = weatherRepo,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { baseNowMs },
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(listOf(false), weatherRepo.weeklyForceRefreshHistory)
        assertEquals(2, vm.uiState.value.weeklyForecasts.size)
        assertEquals(todayIso, vm.uiState.value.selectedDateIso)
        assertEquals("Mainly clear", vm.uiState.value.selectedDayForecast?.conditionSummary)

        vm.selectDate(tomorrowIso)
        advanceUntilIdle()
        assertEquals(tomorrowIso, vm.uiState.value.selectedDateIso)
        assertEquals("Moderate rain", vm.uiState.value.selectedDayForecast?.conditionSummary)
        assertEquals(85, vm.uiState.value.selectedDayForecast?.precipProbPct)

        vm.refreshWeeklyForecast()
        advanceUntilIdle()
        assertEquals(listOf(false, true), weatherRepo.weeklyForceRefreshHistory)
        assertTrue(vm.uiState.value.feedbackBanner?.contains("Updated 7-day forecast") == true)
    }

    @Test
    fun autoPlanDayUsesForecastWeatherAvoidsRepeatsAndExcludesDrafts() = runTest {
        val todayIso = CalendarDateUtil.epochMsToIsoDate(baseNowMs, utc)
        val tomorrowIso = CalendarDateUtil.addDays(todayIso, 1, utc)

        val closet = listOf(
            MorningFeedFixtures.garment("t_blk", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
            MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, subCategory = "Oxford Button-Down", primaryColor = ColorBucket.NAVY, formality = 3, fabric = FabricClass.OXFORD_POPLIN),
            MorningFeedFixtures.garment("t_draft", "Draft Top", GarmentSlot.TOP, primaryColor = ColorBucket.WHITE, formality = 3, isDraft = true),
            MorningFeedFixtures.garment("b_bge", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
            MorningFeedFixtures.garment("b_dn", "Dark Denim", GarmentSlot.BOTTOM, subCategory = "Dark Jeans", primaryColor = ColorBucket.DARK_DENIM, formality = 3, fabric = FabricClass.DENIM),
            MorningFeedFixtures.garment("b_draft", "Draft Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.CHARCOAL, formality = 3, isDraft = true),
            MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, formality = 3, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
            MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, isVersatileBridge = true),
        )
        val existingTodayPlan = PlannedOutfit(
            dateIso = todayIso,
            lane = OccasionLane.COLLEGE,
            topId = "t_blk",
            bottomId = "b_bge",
            footwearId = "s_wht",
            createdAtEpochMs = baseNowMs,
        )
        val rainyTomorrow = DailyWeatherForecast(
            dateIso = tomorrowIso,
            tempMinC = 17.0,
            tempMaxC = 23.0,
            precipProbPct = 90,
            weatherCode = 65,
            conditionSummary = "Heavy rain",
            fetchedEpochMs = baseNowMs,
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialPlannedOutfits = listOf(existingTodayPlan),
            initialWeeklyForecasts = listOf(rainyTomorrow),
        )
        val vm = CalendarViewModel(
            repository = repo,
            weatherRepository = null,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { baseNowMs },
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.selectDate(tomorrowIso)
        vm.selectLane(OccasionLane.COLLEGE)
        advanceUntilIdle()

        vm.autoPlanDay()
        advanceUntilIdle()

        val savedTomorrow = repo.getPlannedOutfit(tomorrowIso)
        assertNotNull(savedTomorrow)
        assertEquals(OccasionLane.COLLEGE, savedTomorrow!!.lane)
        // Must never pick drafts
        assertFalse(savedTomorrow.topId == "t_draft" || savedTomorrow.bottomId == "b_draft")
        // Rainy tomorrow forecast vetoes rainSensitive suede loafer
        assertEquals("s_wht", savedTomorrow.footwearId)
        // Non-repeating preference avoids t_blk & b_bge already used in today's plan
        assertEquals("t_nvy", savedTomorrow.topId)
        assertEquals("b_dn", savedTomorrow.bottomId)
        assertTrue(savedTomorrow.notes?.contains("Heavy rain") == true)
        assertTrue(vm.uiState.value.selectedPlannedOutfit?.allCleanAndPresent == true)
    }

    @Test
    fun wornHistoryLogsAndFavoritesSaveScheduleMarkWornAndDeleteWorkCleanly() = runTest {
        val todayIso = CalendarDateUtil.epochMsToIsoDate(baseNowMs, utc)
        val yesterdayIso = CalendarDateUtil.addDays(todayIso, -1, utc)
        val scheduleTargetIso = CalendarDateUtil.addDays(todayIso, 2, utc)
        val yesterdayMs = baseNowMs - 86_400_000L

        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "op_dress",
                name = "Emerald Silk Dress",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Midi Dress",
                primaryColor = ColorBucket.FOREST_GREEN,
                formality = 3,
            ),
            MorningFeedFixtures.garment(
                id = "acc_watch",
                name = "Silver Watch",
                slot = GarmentSlot.ACCESSORY,
                subCategory = "Watch",
                primaryColor = ColorBucket.LIGHT_GRAY,
                formality = 3,
            ),
        )
        val yesterdayLog = OutfitLog(
            id = "worn_1",
            onePieceId = "op_dress",
            footwearId = "s_wht",
            accessoryIds = listOf("acc_watch"),
            lane = OccasionLane.OUTING,
            tempC = 22.0,
            action = OutfitAction.WORE,
            loggedAtEpochMs = yesterdayMs,
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialRecentLogs = listOf(yesterdayLog),
        )
        val vm = CalendarViewModel(
            repository = repo,
            weatherRepository = null,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { baseNowMs },
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Navigate to yesterday -> past WORE log renders cleanly including ONE_PIECE + ACCESSORY
        vm.selectDate(yesterdayIso)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.selectedDayWornLogs.size)
        val logUi = vm.uiState.value.selectedDayWornLogs.first()
        assertEquals("Emerald Silk Dress", logUi.garments.first { it.slot == GarmentSlot.ONE_PIECE }.name)

        // Save worn log as Favorite (deduplicated if saved twice)
        vm.saveLogAsFavorite(yesterdayLog)
        advanceUntilIdle()
        assertEquals(1, repo.getFavoriteOutfits().size)
        assertEquals(1, vm.uiState.value.favorites.size)

        vm.saveLogAsFavorite(yesterdayLog)
        advanceUntilIdle()
        assertEquals(1, repo.getFavoriteOutfits().size)
        assertTrue(vm.uiState.value.feedbackBanner?.contains("already in Favorites") == true)

        // Schedule Favorite onto target future date
        val favoriteId = repo.getFavoriteOutfits().first().id
        vm.selectDate(scheduleTargetIso)
        advanceUntilIdle()
        vm.scheduleFavoriteToDate(favoriteId)
        advanceUntilIdle()

        val planned = repo.getPlannedOutfit(scheduleTargetIso)
        assertNotNull(planned)
        assertEquals("op_dress", planned?.onePieceId)
        assertEquals(listOf("acc_watch"), planned?.accessoryIds)

        // Mark planned outfit as worn
        vm.markPlannedAsWorn(scheduleTargetIso)
        advanceUntilIdle()
        assertEquals(1, repo.woreCalls)

        // Clear planned outfit & delete favorite
        vm.clearPlannedOutfit(scheduleTargetIso)
        advanceUntilIdle()
        assertNull(repo.getPlannedOutfit(scheduleTargetIso))

        vm.deleteFavorite(favoriteId)
        advanceUntilIdle()
        assertTrue(repo.getFavoriteOutfits().isEmpty())
        assertTrue(vm.uiState.value.favorites.isEmpty())
    }

    @Test
    fun weekAndMonthGridNavigationUpdatesDisplayedCellsAndDate() = runTest {
        val todayIso = CalendarDateUtil.epochMsToIsoDate(baseNowMs, utc)
        val repo = FakeMorningFeedRepository(initialGarments = MorningFeedFixtures.seedCloset())
        val vm = CalendarViewModel(
            repository = repo,
            weatherRepository = null,
            scoringEngine = OutfitScoringEngine.Default,
            clockMs = { baseNowMs },
            timeZone = utc,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()

        // Collapsed shows 7-day strip centered around selected week
        assertFalse(vm.uiState.value.isMonthExpanded)
        assertEquals(7, vm.uiState.value.dayCells.size)
        assertTrue(vm.uiState.value.dayCells.any { it.dateIso == todayIso && it.isSelected && it.isToday })

        // Expand month -> 35 or 42 day grid
        vm.toggleMonthExpanded()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isMonthExpanded)
        assertTrue(vm.uiState.value.dayCells.size >= 28 && vm.uiState.value.dayCells.size % 7 == 0)
        val initialTitle = vm.uiState.value.displayedMonthTitle

        vm.stepPeriod(1)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.displayedMonthTitle == initialTitle)

        vm.jumpToToday()
        advanceUntilIdle()
        assertEquals(todayIso, vm.uiState.value.selectedDateIso)
        assertEquals(initialTitle, vm.uiState.value.displayedMonthTitle)
    }
}
