package com.musictracker.app.tracking

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.musictracker.app.MusicTrackerApplication
import kotlinx.coroutines.launch

internal interface MediaSessionGateway {
    fun addOnActiveSessionsChangedListener(
        listener: MediaSessionManager.OnActiveSessionsChangedListener,
        notificationListener: ComponentName,
        handler: Handler
    )

    fun removeOnActiveSessionsChangedListener(
        listener: MediaSessionManager.OnActiveSessionsChangedListener
    )

    fun getActiveSessions(notificationListener: ComponentName): List<MediaController>
}

private class AndroidMediaSessionGateway(
    private val manager: MediaSessionManager
) : MediaSessionGateway {
    override fun addOnActiveSessionsChangedListener(
        listener: MediaSessionManager.OnActiveSessionsChangedListener,
        notificationListener: ComponentName,
        handler: Handler
    ) {
        manager.addOnActiveSessionsChangedListener(listener, notificationListener, handler)
    }

    override fun removeOnActiveSessionsChangedListener(
        listener: MediaSessionManager.OnActiveSessionsChangedListener
    ) {
        manager.removeOnActiveSessionsChangedListener(listener)
    }

    override fun getActiveSessions(notificationListener: ComponentName): List<MediaController> =
        manager.getActiveSessions(notificationListener)
}

class MusicNotificationListenerService : NotificationListenerService() {

    internal var coordinatorOverride: MediaSessionCoordinator? = null
    internal var mediaSessionGatewayOverride: MediaSessionGateway? = null
    internal var callbackHandlerOverride: Handler? = null

    private val handlerLock = Any()
    private var callbackThread: HandlerThread? = null
    private var callbackHandler: Handler? = null
    internal val activeCallbackThread: HandlerThread?
        get() = synchronized(handlerLock) { callbackThread }

    private val componentName: ComponentName by lazy {
        ComponentName(this, MusicNotificationListenerService::class.java)
    }

    private var activeGateway: MediaSessionGateway? = null
    private var isSessionListenerRegistered: Boolean = false
    @Volatile
    private var isListenerActive: Boolean = false
    @Volatile
    private var isDestroyed: Boolean = false

    private val activeSessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            synchronized(handlerLock) {
                if (isDestroyed || !isListenerActive) return@OnActiveSessionsChangedListener
                val handler = callbackHandlerOverride ?: callbackHandler ?: return@OnActiveSessionsChangedListener
                resolveCoordinator()?.onAndroidSessionsChanged(controllers, handler)
            }
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                migrateNotificationFilter(0, emptyList())
            }
        }
        val coordinator = resolveCoordinator()
        val gateway = resolveMediaSessionGateway()
        if (gateway == null) {
            synchronized(handlerLock) {
                isListenerActive = false
            }
            coordinator?.setListenerConnected(false)
            return
        }

        var shouldRetryRebindAfterSecurityException = false
        synchronized(handlerLock) {
            if (isDestroyed) return
            val handler = ensureCallbackHandler() ?: return
            try {
                unregisterSessionListenerLocked()

                gateway.addOnActiveSessionsChangedListener(
                    activeSessionsChangedListener,
                    componentName,
                    handler
                )
                activeGateway = gateway
                isSessionListenerRegistered = true
                isListenerActive = true
                activeInstance = this
                lastRebindAttemptMs = 0L

                val activeSessions = gateway.getActiveSessions(componentName)
                coordinator?.setListenerConnected(true)
                coordinator?.start()
                coordinator?.onAndroidSessionsChanged(activeSessions, handler)
                TrackingHealthNotifier.cancel(this)
                (applicationContext as? MusicTrackerApplication)?.appContainer?.let { container ->
                    container.applicationScope.launch(container.ioDispatcher) {
                        runCatching {
                            com.musictracker.app.worker.TrackingWatchdogScheduler.schedule(
                                this@MusicNotificationListenerService
                            )
                            container.trackingHealthPreferencesStore.markNotificationAccessGranted()
                            container.trackingHealthPreferencesStore.clearDisconnectAlertCooldown()
                        }
                    }
                }
            } catch (e: SecurityException) {
                isListenerActive = false
                if (activeInstance === this) activeInstance = null
                unregisterSessionListenerLocked()
                coordinator?.setListenerConnected(false)
                coordinator?.flushAndStop()
                Log.w(TAG, "Notification listener access denied while registering MediaSessionManager", e)
                shouldRetryRebindAfterSecurityException = true
            }
        }
        if (shouldRetryRebindAfterSecurityException) {
            requestRebindIfPermitted(this, componentName)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        val pkg = sbn?.packageName ?: return
        val coordinator = resolveCoordinator() ?: return
        if (!coordinator.isPackageTracked(pkg)) return
        syncActiveSessionsInternal()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        synchronized(handlerLock) {
            isListenerActive = false
            if (activeInstance === this) activeInstance = null
            unregisterSessionListenerLocked()
            resolveCoordinator()?.let { coordinator ->
                coordinator.setListenerConnected(false)
                coordinator.flushAndStop()
            }
        }
        requestRebindWithCooldown(componentName)
        com.musictracker.app.worker.TrackingWatchdogScheduler.scheduleImmediateVerify(
            context = this,
            delaySeconds = 10L,
            forceRebindOnFailure = true
        )
    }

    override fun onDestroy() {
        val threadToQuit = synchronized(handlerLock) {
            isDestroyed = true
            isListenerActive = false
            if (activeInstance === this) activeInstance = null
            unregisterSessionListenerLocked()
            resolveCoordinator()?.let { coordinator ->
                coordinator.setListenerConnected(false)
                coordinator.flushAndStop()
            }
            val current = callbackThread
            callbackThread = null
            callbackHandler = null
            current
        }
        if (threadToQuit != null) {
            runCatching { threadToQuit.quitSafely() }
        }
        super.onDestroy()
    }

    private fun syncActiveSessionsInternal() {
        synchronized(handlerLock) {
            if (isDestroyed || !isListenerActive) return
            val gateway = activeGateway ?: return
            val handler = callbackHandlerOverride ?: callbackHandler ?: return
            val coordinator = resolveCoordinator() ?: return
            handler.post {
                val sessions = synchronized(handlerLock) {
                    if (isDestroyed || !isListenerActive) return@post
                    runCatching { gateway.getActiveSessions(componentName) }.getOrNull()
                } ?: return@post
                coordinator.onAndroidSessionsChanged(sessions, handler)
            }
        }
    }

    private fun ensureCallbackHandler(): Handler? {
        synchronized(handlerLock) {
            if (isDestroyed) return null
            callbackHandlerOverride?.let { return it }
            val existingThread = callbackThread
            val existingHandler = callbackHandler
            if (existingThread != null && existingThread.isAlive && existingHandler != null) {
                return existingHandler
            }
            val thread = HandlerThread(CALLBACK_THREAD_NAME, Process.THREAD_PRIORITY_BACKGROUND).apply {
                start()
            }
            val handler = Handler(thread.looper)
            callbackThread = thread
            callbackHandler = handler
            return handler
        }
    }

    private fun unregisterSessionListenerLocked() {
        if (isSessionListenerRegistered) {
            runCatching {
                activeGateway?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)
            }
            isSessionListenerRegistered = false
        }
        activeGateway = null
    }

    private fun resolveCoordinator(): MediaSessionCoordinator? =
        coordinatorOverride
            ?: (applicationContext as? MusicTrackerApplication)?.appContainer?.mediaSessionCoordinator

    private fun resolveMediaSessionGateway(): MediaSessionGateway? {
        mediaSessionGatewayOverride?.let { return it }
        val manager = getSystemService(MediaSessionManager::class.java) ?: return null
        return AndroidMediaSessionGateway(manager)
    }

    companion object {
        private const val TAG = "MusicNotifListenerSvc"
        private const val CALLBACK_THREAD_NAME = "CollectoMediaCallbacks"

        @Volatile
        private var activeInstance: MusicNotificationListenerService? = null

        @Volatile
        private var lastRebindAttemptMs: Long = 0L

        @Volatile
        private var lastForceRebindMs: Long = 0L

        private const val FORCE_ESCALATION_DELAY_MS = 10_000L
        private const val FORCE_REBIND_COOLDOWN_MS = 5 * 60 * 1000L

        fun requestActiveSessionSync() {
            activeInstance?.syncActiveSessionsInternal()
        }

        /**
         * Syncs active media sessions if the NotificationListenerService is currently bound.
         * If the OS (e.g. Samsung One UI / Xiaomi HyperOS) has unbound or killed the service while
         * Notification Access is still granted, requests a rebind (auto-escalating to [forceRebind]
         * if a prior rebind attempt did not restore the binding) and performs a direct
         * MediaSessionManager fallback sync so tracking resumes immediately.
         */
        fun ensureConnectedOrSync(context: Context) {
            val instance = activeInstance
            if (instance != null && instance.isListenerActive && !instance.isDestroyed) {
                instance.syncActiveSessionsInternal()
                return
            }

            val appContext = context.applicationContext ?: context
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val shouldEscalateToForce = lastRebindAttemptMs > 0L &&
                (nowMs - lastRebindAttemptMs) >= FORCE_ESCALATION_DELAY_MS &&
                (lastForceRebindMs == 0L || (nowMs - lastForceRebindMs) >= FORCE_REBIND_COOLDOWN_MS)

            if (shouldEscalateToForce) {
                lastForceRebindMs = nowMs
                forceRebind(appContext)
                return
            }

            lastRebindAttemptMs = nowMs
            val componentName = ComponentName(appContext, MusicNotificationListenerService::class.java)
            runCatching {
                requestRebind(componentName)
            }.onFailure { e ->
                Log.w(TAG, "Failed to request NotificationListenerService rebind", e)
            }

            syncSessionsDirectly(appContext, componentName)
        }

        /**
         * Forces the OS (especially HyperOS / MIUI / Samsung One UI) to re-evaluate and rebind the
         * NotificationListenerService by toggling its component state via PackageManager,
         * calling requestRebind, and immediately syncing active media sessions on a background thread.
         */
        fun forceRebind(
            context: Context,
            onComplete: (() -> Unit)? = null
        ) {
            val appContext = context.applicationContext ?: context
            val componentName = ComponentName(appContext, MusicNotificationListenerService::class.java)
            fallbackHandler.post {
                try {
                    runCatching {
                        val pm = appContext.packageManager
                        try {
                            pm.setComponentEnabledSetting(
                                componentName,
                                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                                PackageManager.DONT_KILL_APP
                            )
                        } finally {
                            runCatching {
                                pm.setComponentEnabledSetting(
                                    componentName,
                                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                                    PackageManager.DONT_KILL_APP
                                )
                            }
                        }
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to toggle NotificationListenerService component for rebind", e)
                    }

                    runCatching {
                        requestRebind(componentName)
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to request NotificationListenerService rebind", e)
                    }

                    syncSessionsDirectlyInternal(appContext, componentName)
                } finally {
                    runCatching { onComplete?.invoke() }
                }
            }
        }

        private fun requestRebindIfPermitted(context: Context, componentName: ComponentName) {
            val appContext = context.applicationContext ?: context
            if (!AndroidSystemPermissionHelper(appContext).isNotificationAccessGranted()) {
                return
            }
            requestRebindWithCooldown(componentName)
        }

        private fun requestRebindWithCooldown(componentName: ComponentName) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (lastRebindAttemptMs > 0L && (nowMs - lastRebindAttemptMs) < REBIND_MIN_INTERVAL_MS) {
                return
            }
            lastRebindAttemptMs = nowMs
            runCatching {
                requestRebind(componentName)
            }.onFailure { e ->
                Log.w(TAG, "Failed to request NotificationListenerService rebind", e)
            }
        }

        private fun syncSessionsDirectly(appContext: Context, componentName: ComponentName) {
            fallbackHandler.post {
                syncSessionsDirectlyInternal(appContext, componentName)
            }
        }

        private fun syncSessionsDirectlyInternal(appContext: Context, componentName: ComponentName) {
            val coordinator = (appContext as? MusicTrackerApplication)
                ?.appContainer
                ?.mediaSessionCoordinator
                ?: return
            val manager = appContext.getSystemService(MediaSessionManager::class.java) ?: return
            runCatching {
                val sessions = manager.getActiveSessions(componentName)
                coordinator.start()
                coordinator.onAndroidSessionsChanged(sessions, fallbackHandler)
            }.onFailure { e ->
                Log.w(TAG, "Direct MediaSessionManager fallback sync failed", e)
            }
        }

        private const val REBIND_MIN_INTERVAL_MS = 15_000L

        private val fallbackHandler: Handler by lazy {
            val thread = HandlerThread("CollectoFallbackCallbacks", Process.THREAD_PRIORITY_BACKGROUND).apply {
                start()
            }
            Handler(thread.looper)
        }
    }
}
