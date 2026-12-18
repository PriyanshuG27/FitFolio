package com.fitfolio.core.ml.models

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat

/**
 * Notification channel, Android 16+ Live Update ([Notification.ProgressStyle]), and pre-API-36
 * [NotificationCompat.Builder] helpers for [ModelDownloadWorker].
 */
internal object ModelDownloadNotifications {

    /** Creates the low-importance model download notification channel on API 26+. */
    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(ModelDownloadWorker.NOTIFICATION_CHANNEL_ID) != null) {
            return
        }
        val channel = NotificationChannel(
            ModelDownloadWorker.NOTIFICATION_CHANNEL_ID,
            ModelDownloadWorker.NOTIFICATION_CHANNEL_NAME,
            // Live Updates require importance above IMPORTANCE_MIN while keeping updates silent.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows download progress for Fitfolio on-device AI models."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Builds a progress notification using [Notification.ProgressStyle] Live Updates on API 36+
     * and [NotificationCompat.Builder] on pre-API-36 devices.
     */
    fun buildProgressNotification(
        context: Context,
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean,
    ): Notification {
        ensureNotificationChannel(context)
        val clampedPercent = percent.coerceIn(0, 100)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            Api36LiveUpdateNotificationHelper.build(
                context = context,
                channelId = ModelDownloadWorker.NOTIFICATION_CHANNEL_ID,
                title = title,
                text = text,
                percent = clampedPercent,
                indeterminate = indeterminate,
            )
        } else {
            buildLegacyProgressNotification(
                context = context,
                channelId = ModelDownloadWorker.NOTIFICATION_CHANNEL_ID,
                title = title,
                text = text,
                percent = clampedPercent,
                indeterminate = indeterminate,
            )
        }
    }

    internal fun buildLegacyProgressNotification(
        context: Context,
        channelId: String = ModelDownloadWorker.NOTIFICATION_CHANNEL_ID,
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean,
    ): Notification {
        val clampedPercent = percent.coerceIn(0, 100)
        val displayPercent = if (indeterminate) 0 else clampedPercent
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, displayPercent, indeterminate)
            .build()
    }
}

/**
 * Isolated API 36+ helper so pre-API-36 ART/Robolectric verifiers never load
 * [Notification.ProgressStyle] or Android 16 builder APIs at lower SDK levels.
 */
@RequiresApi(36)
private object Api36LiveUpdateNotificationHelper {
    // Matches android.app.Notification.EXTRA_REQUEST_PROMOTED_ONGOING for API 36.0 before the
    // dedicated Notification.Builder.setRequestPromotedOngoing(Boolean) setter in API 36.1.
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun build(
        context: Context,
        channelId: String,
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean,
    ): Notification {
        val clampedPercent = percent.coerceIn(0, 100)
        val progressStyle = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .apply {
                if (indeterminate) {
                    setProgressIndeterminate(true)
                } else {
                    setProgressIndeterminate(false)
                    setProgress(clampedPercent)
                }
            }
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setStyle(progressStyle)
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            builder.setRequestPromotedOngoing(true)
        } else {
            builder.addExtras(
                Bundle().apply {
                    putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                },
            )
        }
        if (!indeterminate) {
            builder.setShortCriticalText("$clampedPercent%")
        }
        return builder.build()
    }
}

/**
 * Throttles byte-level download progress notifications so streaming 64 KiB chunks does not flood
 * [NotificationManager.notify] while still emitting state transitions and completion immediately.
 */
internal class ProgressNotificationThrottler(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private var lastModelIndex: Int = -1
    private var lastPercent: Int = -1
    private var lastIndeterminate: Boolean? = null
    private var lastNotifyTimeMs: Long = Long.MIN_VALUE

    @Synchronized
    fun shouldNotify(
        modelIndex: Int,
        percent: Int,
        indeterminate: Boolean,
        force: Boolean = false,
    ): Boolean {
        val clampedPercent = percent.coerceIn(0, 100)
        val nowMs = clockMs()
        val elapsedMs = if (lastNotifyTimeMs == Long.MIN_VALUE) {
            Long.MAX_VALUE
        } else {
            (nowMs - lastNotifyTimeMs).coerceAtLeast(0L)
        }
        val shouldEmit = when {
            force -> true
            lastModelIndex != modelIndex -> true
            lastIndeterminate != indeterminate -> true
            indeterminate -> false
            clampedPercent != lastPercent && (elapsedMs >= minIntervalMs || clampedPercent >= 100) -> true
            else -> false
        }
        if (shouldEmit) {
            lastModelIndex = modelIndex
            lastPercent = clampedPercent
            lastIndeterminate = indeterminate
            lastNotifyTimeMs = nowMs
        }
        return shouldEmit
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 250L
    }
}
