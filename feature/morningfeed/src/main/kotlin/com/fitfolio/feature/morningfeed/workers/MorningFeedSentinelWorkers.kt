package com.fitfolio.feature.morningfeed.workers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.model.AgentBriefing
import com.fitfolio.core.model.AgentBriefingStatus
import com.fitfolio.core.model.AgentBriefingType
import com.fitfolio.core.model.AgentDiffMutation
import com.fitfolio.core.model.OccasionLane
import com.fitfolio.core.model.ScoringContext
import com.fitfolio.core.model.UnblockLaundryReport
import com.fitfolio.core.model.WeatherContext
import com.fitfolio.core.scoring.AtelierCounterfactualEngine
import com.fitfolio.core.scoring.TasteGraphEngine
import com.fitfolio.core.ui.R as CoreUiR
import com.fitfolio.core.weather.WeatherRepository
import com.fitfolio.feature.morningfeed.MorningFeedViewModel
import com.fitfolio.feature.morningfeed.calendar.CalendarDateUtil
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.round

/**
 * Shared counterfactual laundry bottleneck evaluator used by both [LaundryUnblockerWorker]
 * and on-demand checks from Morning Feed. Never calls `markCleanNow` silently.
 */
internal object LaundryUnblockEvaluator {

    const val BRIEFING_ID = "laundry_unblock"
    const val DEFAULT_SCORE_THRESHOLD = 85.0
    private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
    private const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS

    suspend fun evaluateAndPersist(
        repository: WardrobeRepository,
        lane: OccasionLane,
        weather: WeatherContext? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        forcePersist: Boolean = false,
        counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default,
    ): UnblockLaundryReport {
        repository.pruneExpiredAgentBriefings(nowEpochMs)
        val closet = repository.getAllGarments(nowEpochMs)
        val edges = repository.getAllPairEdges()
        val profiles = repository.getColorProfiles()
        val totalWears = repository.getTotalWoreCount()
        val tasteModel = repository.getUserTasteModel()
        val embeddings = runCatching {
            repository.getAllEmbeddings().associateBy { it.garmentId }
        }.getOrDefault(emptyMap())
        val resolvedWeather = weather ?: repository.getWeather() ?: WeatherContext()

        val scoringContext = ScoringContext.fromProfiles(
            lane = lane,
            weather = resolvedWeather,
            nowEpochMs = nowEpochMs,
            profiles = profiles,
            pairEdges = edges,
            totalLoggedWears = totalWears,
            embeddingsByGarmentId = embeddings,
            preferenceFeedbackCount = maxOf(
                TasteGraphEngine.estimatePreferenceFeedbackCount(edges),
                tasteModel?.updateCount ?: 0,
            ),
            banditState = tasteModel,
        )

        val report = counterfactualEngine.simulateUnblockLaundry(
            closet = closet,
            context = scoringContext,
            scoreThreshold = DEFAULT_SCORE_THRESHOLD,
        )

        val best = report.bestCandidate
        if (best == null) {
            expirePendingLaundryBriefings(repository, nowEpochMs)
            return report
        }

        val targetIds = best.garmentsToClean.map { it.id }
        val existing = repository.getAgentBriefing(BRIEFING_ID)
        if (!forcePersist &&
            existing != null &&
            existing.status == AgentBriefingStatus.DISMISSED &&
            existing.targetGarmentIds == targetIds &&
            (nowEpochMs - existing.updatedAtEpochMs) < ONE_DAY_MS
        ) {
            return report
        }

        val mutations = best.garmentsToClean.mapIndexed { idx, garment ->
            AgentDiffMutation(
                actionLabel = "Mark Clean",
                slot = garment.slot,
                previousGarmentId = garment.id,
                previousLabel = "${garment.name} (Laundry)",
                nextGarmentId = garment.id,
                nextLabel = "${garment.name} (Clean)",
                scoreDelta = if (idx == 0) best.unlockedHighScoreOutfitsDelta.toDouble() else 0.0,
                reason = if (idx == 0) best.summary else "",
            )
        }

        val briefing = AgentBriefing(
            id = BRIEFING_ID,
            type = AgentBriefingType.LAUNDRY_UNBLOCK,
            status = AgentBriefingStatus.PENDING,
            title = "Unblock your closet",
            summary = best.summary,
            actionLabel = "Mark Clean",
            targetDateIso = null,
            targetGarmentIds = targetIds,
            diffMutations = mutations,
            scoreImpact = best.unlockedHighScoreOutfitsDelta.toDouble(),
            createdAtEpochMs = existing?.createdAtEpochMs ?: nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
            expiresAtEpochMs = nowEpochMs + SEVEN_DAYS_MS,
        )
        repository.upsertAgentBriefing(briefing)
        return report
    }

    private suspend fun expirePendingLaundryBriefings(
        repository: WardrobeRepository,
        nowEpochMs: Long,
    ) {
        val pending = repository.getPendingAgentBriefings()
        for (item in pending) {
            if (item.type == AgentBriefingType.LAUNDRY_UNBLOCK) {
                repository.updateAgentBriefingStatus(
                    id = item.id,
                    status = AgentBriefingStatus.EXPIRED,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
    }
}

/**
 * Silent-unless-needed morning sentinel (~6:45 AM local) verifying today's [PlannedOutfit]
 * against fresh forecast weather. Persists a [AgentBriefingType.WEATHER_SHIFT_ALERT] briefing
 * and posts a concise notification only when overnight weather breaks today's planned outfit.
 */
@HiltWorker
class WeatherShiftSentinelWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: WardrobeRepository,
    private val weatherRepository: WeatherRepository,
) : CoroutineWorker(appContext, workerParams) {

    @VisibleForTesting
    internal var clockMs: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    internal var timeZone: TimeZone = TimeZone.getDefault()

    @VisibleForTesting
    internal var counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default

    @VisibleForTesting
    internal var onNotificationPostedForTest: ((title: String, body: String) -> Unit)? = null

    override suspend fun doWork(): Result {
        val now = clockMs()
        val todayIso = CalendarDateUtil.epochMsToIsoDate(now, timeZone)

        return try {
            repository.pruneExpiredAgentBriefings(now)
            expireOutdatedWeatherBriefings(todayIso = todayIso, nowEpochMs = now)

            val plannedToday = repository.getPlannedOutfit(todayIso)
            if (plannedToday == null) {
                expireWeatherBriefingsForDate(dateIso = todayIso, nowEpochMs = now)
                return Result.success()
            }

            val freshWeather = try {
                weatherRepository.syncIfStale(forceRefresh = false).weather
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                repository.getWeather()
            } ?: return Result.retry()

            val closet = repository.getAllGarments(now)
            val edges = repository.getAllPairEdges()
            val profiles = repository.getColorProfiles()
            val totalWears = repository.getTotalWoreCount()
            val tasteModel = repository.getUserTasteModel()
            val embeddings = runCatching {
                repository.getAllEmbeddings().associateBy { it.garmentId }
            }.getOrDefault(emptyMap())

            val scoringContext = ScoringContext.fromProfiles(
                lane = plannedToday.lane,
                weather = freshWeather,
                nowEpochMs = now,
                profiles = profiles,
                pairEdges = edges,
                totalLoggedWears = totalWears,
                embeddingsByGarmentId = embeddings,
                preferenceFeedbackCount = maxOf(
                    TasteGraphEngine.estimatePreferenceFeedbackCount(edges),
                    tasteModel?.updateCount ?: 0,
                ),
                banditState = tasteModel,
            )

            val riskReport = counterfactualEngine.evaluateWeatherShiftRisk(
                plannedOutfit = plannedToday,
                closet = closet,
                freshWeather = freshWeather,
                scoringContextTemplate = scoringContext,
            )

            if (riskReport == null) {
                expireWeatherBriefingsForDate(dateIso = todayIso, nowEpochMs = now)
                return Result.success()
            }

            val briefingId = briefingIdForDate(todayIso)
            val proposal = riskReport.proposal
            val targetGarmentIds = proposal?.affectedGarmentIds
                ?: riskReport.originalGarments.map { it.id }
            val scoreImpact = proposal?.scoreAfter?.let { after ->
                val before = riskReport.originalScore
                if (before != null) round((after - before) * 10.0) / 10.0 else null
            }

            val existing = repository.getAgentBriefing(briefingId)
            if (existing != null &&
                (existing.status == AgentBriefingStatus.DISMISSED || existing.status == AgentBriefingStatus.APPLIED) &&
                existing.summary == riskReport.summary &&
                existing.targetGarmentIds == targetGarmentIds
            ) {
                return Result.success()
            }

            val title = "Weather shift for today's ${plannedToday.lane.displayName} plan"
            val briefing = AgentBriefing(
                id = briefingId,
                type = AgentBriefingType.WEATHER_SHIFT_ALERT,
                status = AgentBriefingStatus.PENDING,
                title = title,
                summary = riskReport.summary,
                actionLabel = if (proposal != null) "Apply in Studio" else "Update Plan",
                targetDateIso = todayIso,
                targetGarmentIds = targetGarmentIds,
                diffMutations = proposal?.mutations.orEmpty(),
                scoreImpact = scoreImpact,
                createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                updatedAtEpochMs = now,
                expiresAtEpochMs = endOfLocalDayEpochMs(now, timeZone),
            )
            repository.upsertAgentBriefing(briefing)
            postWeatherShiftNotification(title = title, body = riskReport.summary)
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    private suspend fun expireOutdatedWeatherBriefings(todayIso: String, nowEpochMs: Long) {
        val pending = repository.getPendingAgentBriefings()
        for (item in pending) {
            if (item.type == AgentBriefingType.WEATHER_SHIFT_ALERT &&
                item.targetDateIso != null &&
                item.targetDateIso != todayIso
            ) {
                repository.updateAgentBriefingStatus(
                    id = item.id,
                    status = AgentBriefingStatus.EXPIRED,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
    }

    private suspend fun expireWeatherBriefingsForDate(dateIso: String, nowEpochMs: Long) {
        val pending = repository.getPendingAgentBriefings()
        for (item in pending) {
            if (item.type == AgentBriefingType.WEATHER_SHIFT_ALERT &&
                (item.targetDateIso == dateIso || item.id == briefingIdForDate(dateIso))
            ) {
                repository.updateAgentBriefingStatus(
                    id = item.id,
                    status = AgentBriefingStatus.EXPIRED,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
    }

    @VisibleForTesting
    internal fun buildNotification(title: String, body: String): Notification {
        ensureNotificationChannel()
        return NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(CoreUiR.drawable.ic_fitfolio_weather)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
    }

    private fun postWeatherShiftNotification(title: String, body: String) {
        onNotificationPostedForTest?.invoke(title, body)
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(title, body))
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Morning Weather-Shift Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts only when overnight weather breaks today's planned outfit."
        }
        manager.createNotificationChannel(channel)
    }

    private fun endOfLocalDayEpochMs(nowEpochMs: Long, tz: TimeZone): Long {
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowEpochMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return cal.timeInMillis
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "fitfolio_weather_shift_sentinel"
        const val NOTIFICATION_ID = 4201

        fun briefingIdForDate(dateIso: String): String = "weather_shift_$dateIso"
    }
}

/**
 * Proactive weekly WorkManager worker running [AtelierCounterfactualEngine.simulateUnblockLaundry]
 * with `scoreThreshold = 85.0` and persisting a [AgentBriefingType.LAUNDRY_UNBLOCK] briefing
 * without silently mutating laundry cooldowns.
 */
@HiltWorker
class LaundryUnblockerWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: WardrobeRepository,
) : CoroutineWorker(appContext, workerParams) {

    @VisibleForTesting
    internal var clockMs: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    internal var counterfactualEngine: AtelierCounterfactualEngine = AtelierCounterfactualEngine.Default

    override suspend fun doWork(): Result {
        val now = clockMs()
        return try {
            LaundryUnblockEvaluator.evaluateAndPersist(
                repository = repository,
                lane = MorningFeedViewModel.defaultLaneForTime(now),
                nowEpochMs = now,
                forcePersist = false,
                counterfactualEngine = counterfactualEngine,
            )
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}

/**
 * WorkManager scheduler for Morning Feed background sentinels (6:45 AM local weather-shift check
 * and weekly laundry bottleneck resolver), callable from `Application.onCreate()`.
 */
object MorningFeedSentinelScheduler {
    const val WEATHER_SENTINEL_WORK_NAME = "fitfolio_weather_shift_sentinel"
    const val WEATHER_SENTINEL_WORK_TAG = "fitfolio_weather_shift_sentinel"
    const val WEATHER_SENTINEL_TARGET_HOUR = 6
    const val WEATHER_SENTINEL_TARGET_MINUTE = 45

    const val LAUNDRY_UNBLOCKER_WORK_NAME = "fitfolio_laundry_unblocker"
    const val LAUNDRY_UNBLOCKER_WORK_TAG = "fitfolio_laundry_unblocker"

    fun computeInitialDelayMs(
        nowEpochMs: Long,
        targetHour: Int = WEATHER_SENTINEL_TARGET_HOUR,
        targetMinute: Int = WEATHER_SENTINEL_TARGET_MINUTE,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val next = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowEpochMs
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, targetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowEpochMs) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (next.timeInMillis - nowEpochMs).coerceAtLeast(0L)
    }

    fun scheduleWeatherShiftSentinel(
        context: Context,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): UUID {
        val initialDelayMs = computeInitialDelayMs(
            nowEpochMs = nowEpochMs,
            targetHour = WEATHER_SENTINEL_TARGET_HOUR,
            targetMinute = WEATHER_SENTINEL_TARGET_MINUTE,
            timeZone = timeZone,
        )
        val request = PeriodicWorkRequestBuilder<WeatherShiftSentinelWorker>(24L, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .addTag(WEATHER_SENTINEL_WORK_TAG)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            WEATHER_SENTINEL_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
        return request.id
    }

    fun scheduleWeeklyLaundryUnblocker(context: Context): UUID {
        val request = PeriodicWorkRequestBuilder<LaundryUnblockerWorker>(7L, TimeUnit.DAYS)
            .addTag(LAUNDRY_UNBLOCKER_WORK_TAG)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            LAUNDRY_UNBLOCKER_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
        return request.id
    }

    fun scheduleAll(
        context: Context,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ) {
        scheduleWeatherShiftSentinel(context = context, nowEpochMs = nowEpochMs, timeZone = timeZone)
        scheduleWeeklyLaundryUnblocker(context = context)
    }
}
