package com.musictracker.app.worker

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.musictracker.app.MainActivity
import com.musictracker.app.data.preferences.DigestPreferencesStore
import com.musictracker.app.domain.model.WeeklyDigestSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeeklyDigestWorkerTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        WeeklyDigestWorker.resetTestOverrides()
    }

    @Test
    fun formatter_returnsNullForEmptyOrZeroListeningWeek() {
        assertNull(WeeklyDigestFormatter.format(WeeklyDigestSummary()))
        assertNull(
            WeeklyDigestFormatter.format(
                WeeklyDigestSummary(totalListenedMs = 0L, playCount = 5, topArtist = "Radiohead")
            )
        )
        assertNull(
            WeeklyDigestFormatter.format(
                WeeklyDigestSummary(totalListenedMs = 120_000L, playCount = 0, topArtist = "Radiohead")
            )
        )
    }

    @Test
    fun formatter_formatsActiveWeekWithDurationPlaysTopArtistAndTrack() {
        val totalMs = ((4L * 60L) + 25L) * 60_000L // 4h 25m
        val summary = WeeklyDigestSummary(
            totalListenedMs = totalMs,
            playCount = 68,
            topArtist = "Radiohead",
            topTrackTitle = "Weird Fishes",
            topTrackArtist = "Radiohead"
        )

        val content = WeeklyDigestFormatter.format(summary)
        assertNotNull(content)
        content!!

        assertEquals("Your Weekly Listening Digest", content.title)
        assertTrue(content.body.contains("4h 25m across 68 plays"))
        assertTrue(content.body.contains("Top artist: Radiohead"))
        assertTrue(content.body.contains("Top track: Weird Fishes"))
        assertFalse(content.title.contains("Liquid Glass", ignoreCase = true))
        assertFalse(content.body.contains("Liquid Glass", ignoreCase = true))
    }

    @Test
    fun formatter_handlesSingularPlayAndDifferentTopTrackArtist() {
        val summary = WeeklyDigestSummary(
            totalListenedMs = 12L * 60_000L,
            playCount = 1,
            topArtist = "Frank Ocean",
            topTrackTitle = "Nights",
            topTrackArtist = "Blonde Sessions"
        )

        val content = WeeklyDigestFormatter.format(summary)
        assertNotNull(content)
        content!!

        assertTrue(content.body.contains("12m across 1 play"))
        assertTrue(content.body.contains("Top artist: Frank Ocean"))
        assertTrue(content.body.contains("Top track: Nights by Blonde Sessions"))
    }

    @Test
    fun scheduler_computeInitialDelay_weekdaySchedulesUpcomingSundayMorning() {
        val zone = ZoneId.of("UTC")
        // Wednesday, 2026-12-02 14:30 UTC -> Sunday, 2026-12-06 10:00 UTC
        val wednesday = ZonedDateTime.of(2026, 12, 2, 14, 30, 0, 0, zone)
        val expectedTarget = ZonedDateTime.of(2026, 12, 6, 10, 0, 0, 0, zone)

        val delayMs = WeeklyDigestScheduler.computeInitialDelayToNextSundayMorningMs(wednesday)

        assertTrue(delayMs > 0L)
        assertEquals(Duration.between(wednesday, expectedTarget).toMillis(), delayMs)
    }

    @Test
    fun scheduler_computeInitialDelay_sundayBefore10AmSchedulesSameMorning() {
        val zone = ZoneId.of("UTC")
        // Sunday, 2026-12-06 08:15 UTC -> same Sunday 10:00 UTC (1h 45m)
        val sundayEarly = ZonedDateTime.of(2026, 12, 6, 8, 15, 0, 0, zone)
        val expectedMs = ((1L * 60L) + 45L) * 60_000L

        val delayMs = WeeklyDigestScheduler.computeInitialDelayToNextSundayMorningMs(sundayEarly)

        assertEquals(expectedMs, delayMs)
    }

    @Test
    fun scheduler_computeInitialDelay_sundayAtOrAfter10AmSchedulesFollowingSunday() {
        val zone = ZoneId.of("UTC")
        val sundayExact = ZonedDateTime.of(2026, 12, 6, 10, 0, 0, 0, zone)
        val sundayAfter = ZonedDateTime.of(2026, 12, 6, 10, 30, 0, 0, zone)
        val nextSunday = ZonedDateTime.of(2026, 12, 13, 10, 0, 0, 0, zone)

        val exactDelayMs = WeeklyDigestScheduler.computeInitialDelayToNextSundayMorningMs(sundayExact)
        val afterDelayMs = WeeklyDigestScheduler.computeInitialDelayToNextSundayMorningMs(sundayAfter)

        assertEquals(Duration.ofDays(7).toMillis(), exactDelayMs)
        assertEquals(Duration.between(sundayAfter, nextSunday).toMillis(), afterDelayMs)
        assertTrue(afterDelayMs > 0L)
    }

    @Test
    fun digestPreferencesStore_defaultsToFalseAndPersistsToggle() = runTest {
        val file = File(tempFolder.root, "digest_prefs_${UUID.randomUUID()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { file }
        )
        val store = DigestPreferencesStore(dataStore)

        assertFalse(store.weeklyDigestEnabled.first())

        store.setWeeklyDigestEnabled(true)
        assertTrue(store.weeklyDigestEnabled.first())

        store.setWeeklyDigestEnabled(false)
        assertFalse(store.weeklyDigestEnabled.first())
    }

    @Test
    fun worker_emptySummary_returnsSuccessAndPostsNoNotification() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        notificationManager.cancelAll()

        WeeklyDigestWorker.summaryProviderOverride = {
            WeeklyDigestSummary(totalListenedMs = 0L, playCount = 0)
        }

        val worker = TestListenableWorkerBuilder<WeeklyDigestWorker>(app).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(shadowNotificationManager.allNotifications.isEmpty())
    }

    @Test
    fun worker_activeSummary_postsNotificationWithChannelAndStatsDeepLink() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        notificationManager.cancelAll()

        val fixedNow = 1_765_000_000_000L
        var capturedSince: Long? = null
        WeeklyDigestWorker.nowEpochMsProvider = { fixedNow }
        WeeklyDigestWorker.summaryProviderOverride = { sinceEpochMs ->
            capturedSince = sinceEpochMs
            WeeklyDigestSummary(
                totalListenedMs = ((2L * 60L) + 15L) * 60_000L,
                playCount = 34,
                topArtist = "Radiohead",
                topTrackTitle = "Nude",
                topTrackArtist = "Radiohead"
            )
        }

        val worker = TestListenableWorkerBuilder<WeeklyDigestWorker>(app).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(fixedNow - Duration.ofDays(7).toMillis(), capturedSince)

        val channel = notificationManager.getNotificationChannel(WeeklyDigestWorker.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)

        val posted = shadowNotificationManager.getNotification(WeeklyDigestWorker.NOTIFICATION_ID)
        assertNotNull(posted)
        assertEquals(WeeklyDigestWorker.CHANNEL_ID, posted.channelId)
        assertEquals(
            "Your Weekly Listening Digest",
            posted.extras.getString(Notification.EXTRA_TITLE)
        )
        val bodyText = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(bodyText.contains("2h 15m across 34 plays"))
        assertTrue(bodyText.contains("Top artist: Radiohead"))

        val pendingIntent = posted.contentIntent
        assertNotNull(pendingIntent)
        val launchIntent = Shadows.shadowOf(pendingIntent).savedIntent
        assertEquals(MainActivity::class.java.name, launchIntent.component?.className)
        assertEquals(
            WeeklyDigestWorker.ROUTE_STATS,
            launchIntent.getStringExtra(WeeklyDigestWorker.EXTRA_OPEN_ROUTE)
        )
    }

    @Test
    fun worker_permissionRevokedOnApi33Plus_returnsSuccessWithoutPosting() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = Shadows.shadowOf(notificationManager)
        notificationManager.cancelAll()

        WeeklyDigestWorker.summaryProviderOverride = {
            WeeklyDigestSummary(
                totalListenedMs = 3_600_000L,
                playCount = 15,
                topArtist = "Daft Punk"
            )
        }

        val worker = TestListenableWorkerBuilder<WeeklyDigestWorker>(app).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(shadowNotificationManager.allNotifications.isEmpty())
    }

    @Test
    fun scheduler_setEnabled_enqueuesAndCancelsUniquePeriodicWork() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val workManager = WorkManager.getInstance(app)
        val scheduler = WeeklyDigestScheduler(app)

        scheduler.setEnabled(true)
        val enqueued = workManager
            .getWorkInfosForUniqueWork(WeeklyDigestScheduler.UNIQUE_WORK_NAME)
            .get()
        assertEquals(1, enqueued.size)
        assertEquals(WorkInfo.State.ENQUEUED, enqueued.first().state)

        scheduler.setEnabled(false)
        val cancelled = workManager
            .getWorkInfosForUniqueWork(WeeklyDigestScheduler.UNIQUE_WORK_NAME)
            .get()
        assertEquals(1, cancelled.size)
        assertEquals(WorkInfo.State.CANCELLED, cancelled.first().state)
    }
}
