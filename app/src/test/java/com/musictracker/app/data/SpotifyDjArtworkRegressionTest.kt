package com.musictracker.app.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.musictracker.app.data.artwork.ArtworkCacheManager
import com.musictracker.app.data.artwork.ArtworkHttpClient
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.artwork.OnlineArtworkFetcher
import com.musictracker.app.data.preferences.AllowlistRepository
import com.musictracker.app.data.preferences.DefaultAllowlist
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.normalization.AdAndPlaceholderFilter
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import com.musictracker.app.tracking.MediaSessionCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SpotifyDjArtworkRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeArtworkHttpClient(
        private val textResponses: Map<String, String> = emptyMap(),
        private val byteResponses: Map<String, ByteArray> = emptyMap()
    ) : ArtworkHttpClient {
        val requestedUrls = mutableListOf<String>()

        override suspend fun getText(url: String): String? {
            requestedUrls += url
            return textResponses.entries.firstOrNull { (key, _) -> url.contains(key) }?.value
        }

        override suspend fun getBytes(url: String): ByteArray? {
            requestedUrls += url
            return byteResponses[url]
                ?: byteResponses.entries.firstOrNull { (key, _) -> url.contains(key) }?.value
        }
    }

    private fun solidBitmap(color: Int, size: Int = 64): Bitmap {
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
    }

    private fun pngBytes(color: Int): ByteArray {
        val bmp = solidBitmap(color, size = 32)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    @Test
    fun `AdAndPlaceholderFilter filters Spotify DJ voice clip but not real songs titled DJ`() {
        assertTrue(AdAndPlaceholderFilter.isAdOrPlaceholder(rawTitle = "DJ", rawArtist = "Spotify"))
        assertTrue(AdAndPlaceholderFilter.isAdOrPlaceholder(rawTitle = "DJ X", rawArtist = ""))
        assertFalse(AdAndPlaceholderFilter.isAdOrPlaceholder(rawTitle = "DJ", rawArtist = "David Bowie"))
    }

    @Test
    fun `OnlineArtworkFetcher matches Spotify multi-artist collabs and accented names`() = runTest {
        val fetcher = OnlineArtworkFetcher(
            httpClient = FakeArtworkHttpClient(
                textResponses = mapOf(
                    "api.deezer.com/search?" to """
                        {
                          "data": [
                            {
                              "id": 101,
                              "title": "APT.",
                              "artist": { "name": "ROSE" },
                              "album": {
                                "id": 201,
                                "title": "rosie",
                                "cover_xl": "https://cdn.example.com/apt.jpg"
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                )
            )
        )

        val meta = fetcher.fetchTrackMetadata(
            artist = "ROSÉ, Bruno Mars",
            title = "APT. (with Bruno Mars)",
            album = "rosie"
        )
        assertNotNull("Accented comma-separated collab must match", meta)
        assertEquals("https://cdn.example.com/apt.jpg", meta?.coverUrl)

        // Also verify reversed iTunes ampersand format matches
        val score = fetcher.scoreArtistMatch(
            candArtist = fetcher.normalizeTitleForMatch("Bruno Mars & ROSÉ"),
            targetArtist = fetcher.normalizeTitleForMatch("ROSÉ, Bruno Mars")
        )
        assertTrue("Expected positive collab artist match score, got $score", score > 0)
    }

    @Test
    fun `ArtworkRepository resolves spotify image URIs via i_scdn_co CDN and album endpoint`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val imageBytes = pngBytes(Color.CYAN)
        val fakeHttp = FakeArtworkHttpClient(
            textResponses = mapOf(
                "api.deezer.com/search/album" to """
                    {
                      "data": [
                        {
                          "id": 999,
                          "title": "Short n' Sweet",
                          "artist": { "name": "Sabrina Carpenter" },
                          "cover_xl": "https://cdn.example.com/sns.jpg"
                        }
                      ]
                    }
                """.trimIndent()
            ),
            byteResponses = mapOf(
                "https://i.scdn.co/image/ab67616d0000b2731234abcd" to imageBytes,
                "https://cdn.example.com/sns.jpg" to imageBytes
            )
        )
        val cacheManager = ArtworkCacheManager(cacheRootDir = tempFolder.newFolder("art"))
        val repo = ArtworkRepository(
            cacheManager = cacheManager,
            onlineFetcher = OnlineArtworkFetcher(fakeHttp),
            onlineArtworkEnabledFlow = flowOf(true),
            ioDispatcher = dispatcher
        )

        val spotifyFile = repo.resolveTrackArtwork(
            dedupKey = "sabrina carpenter::espresso",
            artist = "Sabrina Carpenter",
            title = "Espresso",
            rawArtworkUri = "spotify:image:ab67616d0000b2731234abcd"
        )
        assertNotNull("spotify:image: URI should resolve via i.scdn.co", spotifyFile)
        assertTrue(fakeHttp.requestedUrls.any { it == "https://i.scdn.co/image/ab67616d0000b2731234abcd" })

        val albumFile = repo.resolveAlbumArtwork(
            dedupKey = "sabrina carpenter::short n sweet",
            artist = "Sabrina Carpenter",
            album = "Short n' Sweet",
            rawArtworkUri = null
        )
        assertNotNull("resolveAlbumArtwork should resolve via album endpoint", albumFile)
        assertTrue(fakeHttp.requestedUrls.any { it.contains("api.deezer.com/search/album") })

        val revBeforeClear = repo.artworkCacheClearRevision.value
        val deleted = repo.clearAllCachedArtwork()
        assertTrue("Expected cached artwork files to be deleted", deleted >= 2)
        assertNull(repo.getCachedTrackArtworkFile("sabrina carpenter::espresso"))
        assertEquals(revBeforeClear + 1, repo.artworkCacheClearRevision.value)
    }

    @Test
    fun `MediaSessionCoordinator rejects stale Spotify DJ orb bitmap and saves late real cover`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val cacheManager = ArtworkCacheManager(cacheRootDir = tempFolder.newFolder("dj_art"))
        val repo = ArtworkRepository(
            cacheManager = cacheManager,
            onlineFetcher = OnlineArtworkFetcher(FakeArtworkHttpClient()),
            onlineArtworkEnabledFlow = flowOf(false),
            ioDispatcher = dispatcher
        )
        val clock = object : TrackerClock {
            override fun elapsedRealtimeMs(): Long = 1_000L
            override fun currentTimeMillis(): Long = 1_700_000_000_000L
        }
        val allowlist = object : AllowlistRepository {
            private val flow = MutableStateFlow(DefaultAllowlist.packages)
            override val allowedPackages: Flow<Set<String>> = flow.asStateFlow()
            override suspend fun setPackageAllowed(packageName: String, allowed: Boolean) {}
            override suspend fun resetToDefaults() {}
        }
        val coordinator = MediaSessionCoordinator(
            playSessionEngine = PlaySessionStateMachine(clock, MusicMetadataNormalizer()),
            allowlistRepository = allowlist,
            listeningRepository = com.musictracker.app.ui.FakeListeningRepository(),
            clock = clock,
            scope = backgroundScope,
            ioDispatcher = dispatcher,
            schedulerDispatcher = dispatcher,
            artworkRepository = repo
        )

        val djOrbBitmap = solidBitmap(Color.BLUE)
        val songRealBitmap = solidBitmap(Color.RED)
        val albumTwoBitmap = solidBitmap(Color.GREEN)

        // 1. Spotify DJ voice clip plays with DJ orb bitmap
        coordinator.captureArtworkBitmap(
            bitmap = djOrbBitmap,
            snapshot = MediaMetadataSnapshot(title = "DJ", artist = "Spotify", album = "")
        )

        // 2. Real song starts, but Spotify initially sends the stale DJ orb bitmap -> MUST be rejected
        val song1 = MediaMetadataSnapshot(title = "Espresso", artist = "Sabrina Carpenter", album = "Short n' Sweet")
        coordinator.captureArtworkBitmap(bitmap = djOrbBitmap, snapshot = song1)
        val song1Key = MusicMetadataNormalizer().normalize(song1.title, song1.artist).dedupKey
        assertNull("Stale DJ orb bitmap must not poison track cache", repo.getCachedTrackArtworkFile(song1Key))

        // 3. 500ms later Spotify sends the real cover -> MUST be saved
        coordinator.captureArtworkBitmap(bitmap = songRealBitmap, snapshot = song1)
        val savedSong1 = repo.getCachedTrackArtworkFile(song1Key)
        assertNotNull("Real cover arriving after DJ transition must be saved", savedSong1)

        // 4. Next track on the SAME album sharing the exact same album bitmap -> MUST also be saved
        val song2SameAlbum = MediaMetadataSnapshot(title = "Taste", artist = "Sabrina Carpenter", album = "Short n' Sweet")
        coordinator.captureArtworkBitmap(bitmap = songRealBitmap, snapshot = song2SameAlbum)
        val song2Key = MusicMetadataNormalizer().normalize(song2SameAlbum.title, song2SameAlbum.artist).dedupKey
        assertNotNull("Same-album track should still cache shared album art", repo.getCachedTrackArtworkFile(song2Key))

        // 5. Next track on a DIFFERENT album initially carries song1's stale bitmap -> MUST be rejected
        val song3DiffAlbum = MediaMetadataSnapshot(title = "APT.", artist = "ROSÉ, Bruno Mars", album = "rosie")
        coordinator.captureArtworkBitmap(bitmap = songRealBitmap, snapshot = song3DiffAlbum)
        val song3Key = MusicMetadataNormalizer().normalize(song3DiffAlbum.title, song3DiffAlbum.artist).dedupKey
        assertNull("Stale previous-album bitmap must not poison different album track", repo.getCachedTrackArtworkFile(song3Key))

        // 6. Real cover for song3 arrives -> saved cleanly
        coordinator.captureArtworkBitmap(bitmap = albumTwoBitmap, snapshot = song3DiffAlbum)
        assertNotNull(repo.getCachedTrackArtworkFile(song3Key))
        assertNotEquals(
            repo.computeVisualFingerprint(djOrbBitmap),
            repo.computeVisualFingerprint(songRealBitmap)
        )
    }
}
