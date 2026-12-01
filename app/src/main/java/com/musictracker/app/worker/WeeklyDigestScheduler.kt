package com.musictracker.app.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

class WeeklyDigestScheduler(
    private val context: Context
) {
    fun computeInitialDelayToNextSundayMorningMs(
        now: ZonedDateTime = ZonedDateTime.now()
    ): Long = Companion.computeInitialDelayToNextSundayMorningMs(now)

    fun setEnabled(enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (enabled) {
            val initialDelayMs = computeInitialDelayToNextSundayMorningMs()
            val request = PeriodicWorkRequestBuilder<WeeklyDigestWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "collecto_weekly_digest_work"
        private const val TARGET_HOUR = 10

        fun computeInitialDelayToNextSundayMorningMs(
            now: ZonedDateTime = ZonedDateTime.now()
        ): Long {
            val candidate = now
                .with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                .withHour(TARGET_HOUR)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
            val target = if (candidate.isAfter(now)) {
                candidate
            } else {
                candidate.plusWeeks(1)
            }
            return Duration.between(now, target).toMillis().coerceAtLeast(1L)
        }
    }
}
