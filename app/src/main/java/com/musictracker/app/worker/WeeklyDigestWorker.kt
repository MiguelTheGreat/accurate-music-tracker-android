package com.musictracker.app.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.musictracker.app.MainActivity
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.R
import com.musictracker.app.domain.model.WeeklyDigestSummary
import kotlinx.coroutines.CancellationException

class WeeklyDigestWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val sinceEpochMs = (nowEpochMsProvider() - SEVEN_DAYS_MS).coerceAtLeast(0L)
            val summary = loadWeeklySummary(sinceEpochMs) ?: return Result.success()
            val content = WeeklyDigestFormatter.format(summary) ?: return Result.success()

            ensureNotificationChannel(applicationContext)

            if (!hasNotificationPermission(applicationContext)) {
                return Result.success()
            }

            val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_ROUTE, ROUTE_STATS)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                NOTIFICATION_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(content.title)
                .setContentText(content.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            try {
                NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
                return Result.success()
            }

            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    private suspend fun loadWeeklySummary(sinceEpochMs: Long): WeeklyDigestSummary? {
        summaryProviderOverride?.let { override ->
            return override(sinceEpochMs)
        }
        val app = applicationContext as? MusicTrackerApplication ?: return null
        return app.appContainer.listeningRepository.getWeeklyDigestSummary(sinceEpochMs)
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = CHANNEL_DESCRIPTION
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val CHANNEL_ID = "collecto_weekly_digest"
        const val CHANNEL_NAME = "Weekly Listening Digest"
        const val CHANNEL_DESCRIPTION = "Sunday morning summary of your past week's listening stats."
        const val NOTIFICATION_ID = 3001
        const val EXTRA_OPEN_ROUTE = "com.musictracker.app.extra.OPEN_ROUTE"
        const val ROUTE_STATS = "stats"

        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1_000L

        internal var summaryProviderOverride: (suspend (sinceEpochMs: Long) -> WeeklyDigestSummary)? = null
        internal var nowEpochMsProvider: () -> Long = { System.currentTimeMillis() }

        internal fun resetTestOverrides() {
            summaryProviderOverride = null
            nowEpochMsProvider = { System.currentTimeMillis() }
        }
    }
}
