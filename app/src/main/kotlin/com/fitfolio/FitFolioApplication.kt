package com.fitfolio

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.fitfolio.feature.morningfeed.workers.MorningFeedSentinelScheduler
import com.fitfolio.widget.MorningWidgetScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application root for FitFolio's Hilt dependency graph and Hilt-backed WorkManager initialization.
 */
@HiltAndroidApp
class FitFolioApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        runCatching {
            MorningWidgetScheduler.schedulePeriodicMorningRefresh(this)
            MorningFeedSentinelScheduler.scheduleAll(this)
        }
    }
}
