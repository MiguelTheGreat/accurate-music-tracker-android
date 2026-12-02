package com.musictracker.app

import android.app.Application
import com.musictracker.app.di.AppContainer
import com.musictracker.app.tracking.MusicNotificationListenerService
import com.musictracker.app.worker.TrackingWatchdogScheduler

class MusicTrackerApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        TrackingWatchdogScheduler.schedule(this)
        if (appContainer.systemPermissionHelper.isNotificationAccessGranted()) {
            MusicNotificationListenerService.ensureConnectedOrSync(this)
        }
    }
}
