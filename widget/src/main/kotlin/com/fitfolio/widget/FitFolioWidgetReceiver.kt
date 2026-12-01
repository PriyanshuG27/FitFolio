package com.fitfolio.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Broadcast receiver for [FitFolioWidget] handling standard Android `APPWIDGET_UPDATE` broadcasts.
 */
class FitFolioWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = FitFolioWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        runCatching {
            MorningWidgetScheduler.schedulePeriodicMorningRefresh(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        runCatching {
            MorningWidgetScheduler.schedulePeriodicMorningRefresh(context)
        }
    }
}
