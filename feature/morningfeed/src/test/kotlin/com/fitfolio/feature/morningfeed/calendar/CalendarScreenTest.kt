package com.fitfolio.feature.morningfeed.calendar

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.DailyWeatherForecast
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.OutfitAction
import com.fitfolio.core.model.OutfitLog
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.scoring.OutfitScoringEngine
import com.fitfolio.core.ui.theme.FitFolioTheme
import com.fitfolio.feature.morningfeed.FakeMorningFeedRepository
import com.fitfolio.feature.morningfeed.FakeMorningFeedWeatherRepository
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val utc = TimeZone.getTimeZone("UTC")
    private val baseNowMs = 1_796_256_000_000L

    @Test
    fun calendarScreenDisplaysWeatherAutoPlansSavesFavoriteAndShowsWornHistory() {
        val todayIso = CalendarDateUtil.epochMsToIsoDate(baseNowMs, utc)
        val tomorrowIso = CalendarDateUtil.addDays(todayIso, 1, utc)
        val forecasts = listOf(
            DailyWeatherForecast(
                dateIso = todayIso,
                tempMinC = 17.0,
                tempMaxC = 25.0,
                precipProbPct = 10,
                weatherCode = 1,
                conditionSummary = "Clear sky",
                fetchedEpochMs = baseNowMs,
            ),
            DailyWeatherForecast(
                dateIso = tomorrowIso,
                tempMinC = 14.0,
                tempMaxC = 20.0,
                precipProbPct = 60,
                weatherCode = 61,
                conditionSummary = "Light showers",
                fetchedEpochMs = baseNowMs,
            ),
        )
        val closet = MorningFeedFixtures.seedCloset() + listOf(
            MorningFeedFixtures.garment(
                id = "op_1",
                name = "Navy Linen Jumpsuit",
                slot = GarmentSlot.ONE_PIECE,
                subCategory = "Jumpsuit",
                primaryColor = ColorBucket.NAVY,
                formality = 3,
            ),
        )
        val todayWornLog = OutfitLog(
            id = "log_today_1",
            onePieceId = "op_1",
            footwearId = "s_wht",
            lane = OccasionLane.OUTING,
            tempC = 21.0,
            action = OutfitAction.WORE,
            loggedAtEpochMs = baseNowMs,
        )
        val repo = FakeMorningFeedRepository(
            initialGarments = closet,
            initialRecentLogs = listOf(todayWornLog),
        )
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
        val studioOpenedPlans = mutableListOf<PlannedOutfit>()
        val openedGarmentIds = mutableListOf<String>()

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            FitFolioTheme(darkTheme = false) {
                CalendarScreen(
                    uiState = state,
                    onBackClick = {},
                    onOpenGarmentDetail = { openedGarmentIds.add(it) },
                    onSelectDate = vm::selectDate,
                    onSelectLane = vm::selectLane,
                    onToggleMonthExpanded = vm::toggleMonthExpanded,
                    onStepPeriod = vm::stepPeriod,
                    onJumpToToday = vm::jumpToToday,
                    onRefreshWeeklyForecast = vm::refreshWeeklyForecast,
                    onAutoPlanDay = { vm.autoPlanDay() },
                    onClearPlannedOutfit = { vm.clearPlannedOutfit() },
                    onMarkPlannedAsWorn = { vm.markPlannedAsWorn() },
                    onSavePlannedAsFavorite = { vm.savePlannedAsFavorite() },
                    onSaveLogAsFavorite = vm::saveLogAsFavorite,
                    onScheduleFavoriteToSelectedDay = { favId -> vm.scheduleFavoriteToDate(favId) },
                    onDeleteFavorite = vm::deleteFavorite,
                    onDismissBanner = vm::dismissBanner,
                    onOpenMannequinStudio = { studioOpenedPlans.add(it) },
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Clear sky", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Top header, tabular forecast summary, and past WORE history render
        composeRule.onNodeWithText("Outfit Calendar").assertIsDisplayed()
        composeRule.onNodeWithText("· TODAY").assertIsDisplayed()
        composeRule.onNodeWithText("25°C").assertIsDisplayed()
        composeRule.onNodeWithText(" · 10% rain · Clear sky").assertIsDisplayed()
        composeRule.onNodeWithText("Auto-Plan Day").assertIsDisplayed()
        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("worn_log_today_1")
        composeRule.onNodeWithText("Navy Linen Jumpsuit").assertIsDisplayed()
        composeRule.onNodeWithText("Navy Linen Jumpsuit").performClick()
        assertEquals(listOf("op_1"), openedGarmentIds)

        // Tap Auto-Plan Day -> plans look for today and exposes Wore This, Favorite, Studio & Clear
        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("planned_outfit_section")
        composeRule.onNodeWithTag("auto_plan_day_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Open in Mannequin Studio").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(" Match", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Wore This").assertIsDisplayed()
        composeRule.onNodeWithText("Favorite").assertIsDisplayed()
        composeRule.onNodeWithText("Open in Mannequin Studio").performClick()
        assertEquals(1, studioOpenedPlans.size)

        // Save planned look as Favorite
        composeRule.onNodeWithText("Favorite").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.favoriteOutfitsFlow.value.isNotEmpty()
        }
        val favId = repo.favoriteOutfitsFlow.value.first().id

        // Scroll back to calendar strip, select tomorrow, then scroll to Favorite and schedule it onto tomorrow
        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("calendar_grid")
        composeRule.onNodeWithTag("calendar_day_$tomorrowIso").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Light showers", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("20°C").assertIsDisplayed()
        composeRule.onNodeWithText("25°C").assertDoesNotExist()
        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("fav_$favId")
        composeRule.onNodeWithTag("schedule_favorite_$favId").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.plannedOutfitsFlow.value.any { it.dateIso == tomorrowIso }
        }
        assertTrue(repo.plannedOutfitsFlow.value.any { it.dateIso == tomorrowIso })

        // Toggle Week -> Month grid and delete Favorite
        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("calendar_grid")
        composeRule.onNodeWithTag("calendar_view_mode_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Week").assertIsDisplayed()

        composeRule.onNodeWithTag("calendar_lazy_list").performScrollToKey("fav_$favId")
        composeRule.onAllNodesWithContentDescription("Delete favorite", substring = true)
            .onFirst()
            .performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            repo.favoriteOutfitsFlow.value.isEmpty()
        }
    }
}
