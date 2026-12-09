package com.fitfolio.widget

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fitfolio.core.database.repository.WardrobeRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Lightweight periodic morning (~7:30 AM local) refresh worker.
 * Preserves each widget's persisted [com.fitfolio.core.model.OccasionLane], prioritizes today's
 * scheduled [com.fitfolio.core.model.PlannedOutfit], and evaluates weather-filtered picks in pure Kotlin.
 */
@HiltWorker
class MorningWidgetRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: WardrobeRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            WidgetRefreshHelper.refreshAllWidgets(
                context = applicationContext,
                repository = repository,
                nowEpochMs = System.currentTimeMillis(),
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
 * Schedules daily ~7:30 AM local periodic refresh for [FitFolioWidget].
 */
object MorningWidgetScheduler {
    const val UNIQUE_WORK_NAME = "fitfolio_morning_widget_refresh"
    const val WORK_TAG = "fitfolio_widget_refresh"
    const val TARGET_HOUR = 7
    const val TARGET_MINUTE = 30

    fun computeInitialDelayMs(
        nowEpochMs: Long,
        targetHour: Int = TARGET_HOUR,
        targetMinute: Int = TARGET_MINUTE,
    ): Long {
        val next = Calendar.getInstance().apply {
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

    fun schedulePeriodicMorningRefresh(
        context: Context,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): UUID {
        val initialDelayMs = computeInitialDelayMs(nowEpochMs = nowEpochMs)
        val request = PeriodicWorkRequestBuilder<MorningWidgetRefreshWorker>(24L, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .addTag(WORK_TAG)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
        return request.id
    }
}
