package com.musictracker.app

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.musictracker.app.di.AppContainer
import com.musictracker.app.tracking.MusicNotificationListenerService
import com.musictracker.app.worker.TrackingWatchdogScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class MusicTrackerApplication : Application(), ImageLoaderFactory {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        if (appContainer.systemPermissionHelper.isNotificationAccessGranted()) {
            TrackingWatchdogScheduler.schedule(this)
            MusicNotificationListenerService.ensureConnectedOrSync(this)
            appContainer.applicationScope.launch(appContainer.ioDispatcher) {
                runCatching {
                    appContainer.trackingHealthPreferencesStore.markNotificationAccessGranted()
                }
            }
        } else {
            appContainer.applicationScope.launch(appContainer.ioDispatcher) {
                val everGranted = runCatching {
                    appContainer.trackingHealthPreferencesStore.hasEverGrantedNotificationAccess.first()
                }.getOrDefault(false)
                if (!everGranted) {
                    TrackingWatchdogScheduler.cancel(this@MusicTrackerApplication)
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(32L * 1024L * 1024L)
                    .build()
            }
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            clearImageMemoryCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        clearImageMemoryCaches()
    }

    private fun clearImageMemoryCaches() {
        if (::appContainer.isInitialized) {
            appContainer.artworkCacheManager.clearMemoryCache()
        }
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }
}
