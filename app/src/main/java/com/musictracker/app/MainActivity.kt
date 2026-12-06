package com.musictracker.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.ui.blend.BlendCalculator
import com.musictracker.app.ui.navigation.MusicTrackerNavHost
import com.musictracker.app.ui.theme.MusicTrackerTheme
import com.musictracker.app.worker.WeeklyDigestWorker

class MainActivity : ComponentActivity() {
    private val pendingBlendCode = mutableStateOf<String?>(null)
    private val pendingSyncPayload = mutableStateOf<String?>(null)
    private val pendingOpenRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        val appContainer = (application as MusicTrackerApplication).appContainer

        setContent {
            val reduceTransparency by appContainer.accessibilityPreferencesStore
                .reduceTransparencyEnabled
                .collectAsStateWithLifecycle(initialValue = false)
            val themeMode by appContainer.themePreferencesStore
                .themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val appearanceConfig by appContainer.appearancePreferencesStore
                .appearanceConfig
                .collectAsStateWithLifecycle(
                    initialValue = com.musictracker.app.data.preferences.AppearanceConfig()
                )
            val nowTracking by appContainer.mediaSessionCoordinator.nowTracking
                .collectAsStateWithLifecycle(initialValue = null)
            val isDarkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.AMOLED -> true
            }
            val isAmoledBlack = themeMode == ThemeMode.AMOLED

            val dynamicArtworkColor = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.Color?>(
                initialValue = null,
                key1 = appearanceConfig.accentSource,
                key2 = nowTracking?.let { "${it.normalizedArtist}::${it.normalizedTitle}" },
                key3 = isDarkTheme
            ) {
                if (appearanceConfig.accentSource != com.musictracker.app.data.preferences.AccentSource.DYNAMIC_ARTWORK) {
                    value = null
                    return@produceState
                }
                val active = nowTracking
                if (active == null) {
                    value = null
                    return@produceState
                }
                val dedupKey = appContainer.metadataNormalizer
                    .normalize(active.normalizedTitle, active.normalizedArtist)
                    .dedupKey
                if (dedupKey.isBlank()) {
                    value = null
                    return@produceState
                }
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val file = appContainer.artworkRepository.getCachedTrackArtworkFile(dedupKey)
                            ?: return@runCatching null
                        val boundsOptions = android.graphics.BitmapFactory.Options().apply {
                            inJustDecodeBounds = true
                        }
                        android.graphics.BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
                        val maxDim = maxOf(boundsOptions.outWidth, boundsOptions.outHeight)
                        if (maxDim <= 0) return@runCatching null
                        var sampleSize = 1
                        while (maxDim / (sampleSize * 2) >= 128) {
                            sampleSize *= 2
                        }
                        val decodeOptions = android.graphics.BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                        }
                        val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
                            ?: return@runCatching null
                        val palette = try {
                            androidx.palette.graphics.Palette.from(bitmap).generate()
                        } finally {
                            bitmap.recycle()
                        }
                        val swatch = if (isDarkTheme) {
                            palette.lightVibrantSwatch ?: palette.vibrantSwatch ?: palette.lightMutedSwatch ?: palette.mutedSwatch
                        } else {
                            palette.darkVibrantSwatch ?: palette.vibrantSwatch ?: palette.darkMutedSwatch ?: palette.mutedSwatch
                        }
                        swatch?.rgb?.let { androidx.compose.ui.graphics.Color(it) }
                    }.getOrNull()
                }
            }.value

            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            MusicTrackerTheme(
                darkTheme = isDarkTheme,
                amoledBlack = isAmoledBlack,
                reduceTransparency = reduceTransparency,
                appearanceConfig = appearanceConfig,
                dynamicArtworkColor = dynamicArtworkColor
            ) {
                MusicTrackerNavHost(
                    appContainer = appContainer,
                    incomingBlendCode = pendingBlendCode.value,
                    onConsumeIncomingBlendCode = { pendingBlendCode.value = null },
                    incomingSyncPayload = pendingSyncPayload.value,
                    onConsumeIncomingSyncPayload = { pendingSyncPayload.value = null },
                    incomingOpenRoute = pendingOpenRoute.value,
                    onConsumeIncomingOpenRoute = { pendingOpenRoute.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val uriRoute = intent?.data
            ?.takeIf { it.scheme == "collecto" && it.host == "widget" }
            ?.lastPathSegment
            ?.trim()
        val openRoute = intent?.getStringExtra(WeeklyDigestWorker.EXTRA_OPEN_ROUTE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: uriRoute
        if (!openRoute.isNullOrBlank()) {
            pendingOpenRoute.value = openRoute
        }
        val data = intent?.dataString?.trim() ?: return
        if (com.musictracker.app.sync.SyncPairingPayload.isSyncPayload(data)) {
            pendingSyncPayload.value = data
            return
        }
        if (data.startsWith(BlendCalculator.PREFIX, ignoreCase = true)) {
            pendingBlendCode.value = data
        }
    }
}
