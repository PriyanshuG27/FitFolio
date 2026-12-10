package com.fitfolio.feature.morningfeed.workers

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.FabricClass
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.PlannedOutfit
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.feature.morningfeed.FakeMorningFeedRepository
import com.fitfolio.feature.morningfeed.FakeMorningFeedWeatherRepository
import com.fitfolio.feature.morningfeed.MorningFeedFixtures
import com.fitfolio.feature.morningfeed.calendar.CalendarDateUtil
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MorningFeedSentinelWorkersTest {

    private lateinit var context: Context
    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    @After
    fun tearDown() {
        runCatching { WorkManagerTestInitHelper.closeWorkDatabase() }
    }

    private fun utcEpochMs(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utcZone).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun buildWeatherWorker(
        repo: FakeMorningFeedRepository,
        weatherRepo: FakeMorningFeedWeatherRepository,
        nowEpochMs: Long,
        onNotification: ((String, String) -> Unit)? = null,
    ): WeatherShiftSentinelWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = WeatherShiftSentinelWorker(
                appContext = appContext,
                workerParams = workerParameters,
                repository = repo,
                weatherRepository = weatherRepo,
            ).apply {
                clockMs = { nowEpochMs }
                timeZone = utcZone
                onNotificationPostedForTest = onNotification
            }
        }
        return TestListenableWorkerBuilder<WeatherShiftSentinelWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    private fun buildLaundryWorker(
        repo: FakeMorningFeedRepository,
        nowEpochMs: Long,
    ): LaundryUnblockerWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = LaundryUnblockerWorker(
                appContext = appContext,
                workerParams = workerParameters,
                repository = repo,
            ).apply {
                clockMs = { nowEpochMs }
            }
        }
        return TestListenableWorkerBuilder<LaundryUnblockerWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    @Test
    fun schedulerComputesSixFortyFiveAmDelayAndEnqueuesUniquePeriodicWork() {
        val beforeTargetMs = utcEpochMs(2026, Calendar.APRIL, 10, 6, 15)
        val afterTargetMs = utcEpochMs(2026, Calendar.APRIL, 10, 8, 0)

        assertEquals(
            TimeUnit.MINUTES.toMillis(30),
            MorningFeedSentinelScheduler.computeInitialDelayMs(
                nowEpochMs = beforeTargetMs,
                timeZone = utcZone,
            ),
        )
        assertEquals(
            TimeUnit.HOURS.toMillis(22) + TimeUnit.MINUTES.toMillis(45),
            MorningFeedSentinelScheduler.computeInitialDelayMs(
                nowEpochMs = afterTargetMs,
                timeZone = utcZone,
            ),
        )

        MorningFeedSentinelScheduler.scheduleAll(
            context = context,
            nowEpochMs = beforeTargetMs,
            timeZone = utcZone,
        )

        val workManager = WorkManager.getInstance(context)
        val weatherInfos = workManager.getWorkInfosForUniqueWork(
            MorningFeedSentinelScheduler.WEATHER_SENTINEL_WORK_NAME,
        ).get()
        val laundryInfos = workManager.getWorkInfosForUniqueWork(
            MorningFeedSentinelScheduler.LAUNDRY_UNBLOCKER_WORK_NAME,
        ).get()

        assertEquals(1, weatherInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, weatherInfos.first().state)
        assertEquals(1, laundryInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, laundryInfos.first().state)
    }

    @Test
    fun weatherSentinelIsSilentWhenPlanRemainsStage1ValidAndExpiresStaleAlert() = runTest {
        val now = utcEpochMs(2026, Calendar.APRIL, 10, 6, 45)
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utcZone)
        val repo = FakeMorningFeedRepository(
            initialGarments = listOf(
                MorningFeedFixtures.garment("t_blk", "Black Crew Tee", GarmentSlot.TOP, primaryColor = ColorBucket.BLACK, formality = 3),
                MorningFeedFixtures.garment("b_bge", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
                MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3),
            ),
        )
        repo.upsertPlannedOutfit(
            PlannedOutfit(
                dateIso = todayIso,
                lane = OccasionLane.COLLEGE,
                topId = "t_blk",
                bottomId = "b_bge",
                footwearId = "s_wht",
                createdAtEpochMs = now - 10_000L,
            ),
        )
        val staleBriefingId = WeatherShiftSentinelWorker.briefingIdForDate(todayIso)
        repo.upsertAgentBriefing(
            AgentBriefing(
                id = staleBriefingId,
                type = AgentBriefingType.WEATHER_SHIFT_ALERT,
                status = AgentBriefingStatus.PENDING,
                title = "Old alert",
                summary = "Old alert summary",
                targetDateIso = todayIso,
                createdAtEpochMs = now - 60_000L,
            ),
        )
        val weatherRepo = FakeMorningFeedWeatherRepository(repo).apply {
            nextTempC = 22.0
            nextPrecipProb = 5.0
        }

        var notified = false
        val worker = buildWeatherWorker(repo, weatherRepo, now) { _, _ -> notified = true }
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, weatherRepo.syncCalls)
        assertEquals(false, notified)
        assertEquals(
            AgentBriefingStatus.EXPIRED,
            repo.getAgentBriefing(staleBriefingId)?.status,
        )
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test
    fun weatherSentinelPersistsBriefingAndNotificationWhenRainBreaksPlannedSuedeShoes() = runTest {
        val now = utcEpochMs(2026, Calendar.APRIL, 10, 6, 45)
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utcZone)
        val repo = FakeMorningFeedRepository(
            initialGarments = listOf(
                MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 3, fabric = FabricClass.OXFORD_POPLIN),
                MorningFeedFixtures.garment("b_bge", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
                MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, formality = 3, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
                MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, rainSensitive = false),
            ),
            initialWeather = WeatherContext(tempC = 21.0, apparentTempC = 21.0, precipProb = 5.0),
        )
        repo.upsertPlannedOutfit(
            PlannedOutfit(
                dateIso = todayIso,
                lane = OccasionLane.COLLEGE,
                topId = "t_nvy",
                bottomId = "b_bge",
                footwearId = "s_suede",
                createdAtEpochMs = now - 10_000L,
            ),
        )
        val weatherRepo = FakeMorningFeedWeatherRepository(repo).apply {
            nextTempC = 20.0
            nextPrecipProb = 80.0
        }

        var postedTitle: String? = null
        var postedBody: String? = null
        val worker = buildWeatherWorker(repo, weatherRepo, now) { title, body ->
            postedTitle = title
            postedBody = body
        }

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val saved = repo.getAgentBriefing(WeatherShiftSentinelWorker.briefingIdForDate(todayIso))
        assertNotNull(saved)
        assertEquals(AgentBriefingType.WEATHER_SHIFT_ALERT, saved?.type)
        assertEquals(AgentBriefingStatus.PENDING, saved?.status)
        assertEquals(todayIso, saved?.targetDateIso)
        assertNotNull(postedTitle)
        assertNotNull(postedBody)
        assertTrue(saved?.diffMutations?.any { it.nextGarmentId == "s_wht" } == true)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(notificationManager).allNotifications.isNotEmpty())
    }

    @Test
    fun weatherSentinelDoesNotReopenDismissedAlertWithSamePayload() = runTest {
        val now = utcEpochMs(2026, Calendar.APRIL, 10, 6, 45)
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, utcZone)
        val repo = FakeMorningFeedRepository(
            initialGarments = listOf(
                MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 3, fabric = FabricClass.OXFORD_POPLIN),
                MorningFeedFixtures.garment("b_bge", "Beige Chinos", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3),
                MorningFeedFixtures.garment("s_suede", "Camel Suede Loafer", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.BROWN_TAN, formality = 3, fabric = FabricClass.LEATHER_SUEDE, rainSensitive = true),
                MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, rainSensitive = false),
            ),
        )
        repo.upsertPlannedOutfit(
            PlannedOutfit(
                dateIso = todayIso,
                lane = OccasionLane.COLLEGE,
                topId = "t_nvy",
                bottomId = "b_bge",
                footwearId = "s_suede",
                createdAtEpochMs = now - 10_000L,
            ),
        )
        val weatherRepo = FakeMorningFeedWeatherRepository(repo).apply {
            nextTempC = 20.0
            nextPrecipProb = 80.0
        }

        // First run creates PENDING briefing
        buildWeatherWorker(repo, weatherRepo, now).doWork()
        val briefingId = WeatherShiftSentinelWorker.briefingIdForDate(todayIso)
        repo.updateAgentBriefingStatus(briefingId, AgentBriefingStatus.DISMISSED, now + 1_000L)

        // Second run with identical weather & summary should keep it DISMISSED without notifying again
        var renotified = false
        buildWeatherWorker(repo, weatherRepo, now + 2_000L) { _, _ -> renotified = true }.doWork()

        assertEquals(false, renotified)
        assertEquals(AgentBriefingStatus.DISMISSED, repo.getAgentBriefing(briefingId)?.status)
    }

    @Test
    fun laundryUnblockerPersistsPendingBriefingWithoutSilentMarkClean() = runTest {
        val now = utcEpochMs(2026, Calendar.APRIL, 10, 9, 0)
        val repo = FakeMorningFeedRepository(
            initialGarments = listOf(
                MorningFeedFixtures.garment("t_nvy", "Navy Oxford", GarmentSlot.TOP, primaryColor = ColorBucket.NAVY, formality = 4, fabric = FabricClass.OXFORD_POPLIN, inLaundry = true),
                MorningFeedFixtures.garment("b_bge", "Beige Korean Trousers", GarmentSlot.BOTTOM, primaryColor = ColorBucket.BEIGE_KHAKI, formality = 3, inLaundry = false),
                MorningFeedFixtures.garment("s_wht", "White Court Sneaker", GarmentSlot.FOOTWEAR, primaryColor = ColorBucket.WHITE, formality = 3, inLaundry = false),
            ),
            initialWeather = WeatherContext(tempC = 22.0, apparentTempC = 22.0, precipProb = 0.0),
        )

        val worker = buildLaundryWorker(repo, now)
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(0, repo.markCleanCalls.size)
        val briefing = repo.getAgentBriefing(LaundryUnblockEvaluator.BRIEFING_ID)
        assertNotNull(briefing)
        assertEquals(AgentBriefingType.LAUNDRY_UNBLOCK, briefing?.type)
        assertEquals(AgentBriefingStatus.PENDING, briefing?.status)
        assertEquals("Mark Clean", briefing?.actionLabel)
        assertEquals(listOf("t_nvy"), briefing?.targetGarmentIds)
    }
}
