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

    @Test
    fun `OnlineArtworkFetcher upgrades cleartext http cover URLs to https`() = runTest {
        val fetcher = OnlineArtworkFetcher(
            httpClient = FakeArtworkHttpClient(
                textResponses = mapOf(
                    "api.deezer.com/search?" to """
                        {
                          "data": [
                            {
                              "id": 301,
                              "title": "Midnight City",
                              "artist": { "name": "M83" },
                              "album": {
                                "id": 401,
                                "title": "Hurry Up, We're Dreaming",
                                "cover_xl": "http://cdn.example.com/m83.jpg"
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                )
            )
        )

        val meta = fetcher.fetchTrackMetadata(
            artist = "M83",
            title = "Midnight City",
            album = "Hurry Up, We're Dreaming"
        )
        assertEquals("https://cdn.example.com/m83.jpg", meta?.coverUrl)
    }

    @Test
    fun `rapid concurrent captureArtworkBitmap updates drain cleanly without losing latest bitmap`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val cacheManager = ArtworkCacheManager(cacheRootDir = tempFolder.newFolder("art_drain"))
        val repo = ArtworkRepository(
            cacheManager = cacheManager,
            onlineFetcher = OnlineArtworkFetcher(FakeArtworkHttpClient()),
            onlineArtworkEnabledFlow = flowOf(false),
            ioDispatcher = dispatcher
        )
        val clock = object : TrackerClock {
            override fun currentTimeMillis(): Long = 1_760_000_000_000L
            override fun elapsedRealtimeMs(): Long = 10_000L
        }
        val allowlist = object : AllowlistRepository {
            override val allowedPackages: Flow<Set<String>> = MutableStateFlow(DefaultAllowlist.packages).asStateFlow()
            override val dismissedSuggestionPackages: Flow<Set<String>> = MutableStateFlow(emptySet<String>()).asStateFlow()
            override suspend fun setPackageAllowed(packageName: String, allowed: Boolean) {}
            override suspend fun dismissSuggestion(packageName: String) {}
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

        val snapshot = MediaMetadataSnapshot(title = "Burst Track", artist = "Burst Artist", album = "Burst Album")
        val key = MusicMetadataNormalizer().normalize(snapshot.title, snapshot.artist).dedupKey

        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.MAGENTA)
        colors.forEach { c ->
            coordinator.captureArtworkBitmap(bitmap = solidBitmap(c), snapshot = snapshot)
        }

        assertNotNull("Expected burst artwork capture to persist final bitmap", repo.getCachedTrackArtworkFile(key))
    }

    @Test
    fun `isPrivateLanOrTailscaleHost distinguishes private LAN and Tailscale hosts from public internet IPs`() {
        // Valid private LAN, Tailscale, loopback, and IPv6 ULA/link-local hosts
        val validPrivateHosts = listOf(
            "192.168.1.42",
            "10.0.0.5",
            "127.0.0.1",
            "169.254.1.1",
            "172.16.0.0",
            "172.31.255.255",
            "100.64.0.0",
            "100.100.50.1",
            "100.127.255.255",
            "my-pc.local",
            "my-pc.lan",
            "my-pc.home",
            "my-pc.ts.net",
            "localhost",
            "::1",
            "[::1]",
            "fe80::1",
            "[fe80::1]",
            "fe80::1%wlan0",
            "[fd00::1]",
            "fc00::1"
        )
        for (host in validPrivateHosts) {
            assertTrue(
                "Expected '$host' to be classified as private LAN/Tailscale",
                com.musictracker.app.ui.screens.settings.isPrivateLanOrTailscaleHost(host)
            )
        }

        // Public hosts, boundary misses, and all 13 adversarial bypass cases
        val rejectedHosts = listOf(
            "1.2.3.4",
            "8.8.8.8",
            "100.63.255.255",
            "100.128.0.0",
            "172.15.255.255",
            "172.32.0.0",
            "evil.example.com",
            "192.168.1.1.evil.com",
            "[2001:db8::1]",
            "::ffff:1.2.3.4",
            "evil.com/.local",
            "evil.com?.local",
            "evil.com#.local",
            "evil.com/.ts.net",
            "evil.com@pc.local",
            ".local",
            "fc::1",
            "fd::1",
            "fc1::1",
            "fc.evil.com:443",
            "fd.evil.com:80",
            "fe80:evil.com",
            "+10.0.0.1"
        )
        for (host in rejectedHosts) {
            assertFalse(
                "Expected '$host' to be rejected as non-private/malformed",
                com.musictracker.app.ui.screens.settings.isPrivateLanOrTailscaleHost(host)
            )
        }
    }

    @Test
    fun `OnlineArtworkFetcher upgrades cleartext http URLs in downloadImageBytes and all iTunes parsers`() = runTest {
        val fakeBytes = byteArrayOf(1, 2, 3, 4)
        val fakeHttp = FakeArtworkHttpClient(
            byteResponses = mapOf(
                "https://cdn.example.com/art.jpg?ref=http://keep.me/1" to fakeBytes
            )
        )
        val fetcher = OnlineArtworkFetcher(fakeHttp)

        // downloadImageBytes must upgrade http:// -> https:// while preserving query params
        val downloaded = fetcher.downloadImageBytes("http://cdn.example.com/art.jpg?ref=http://keep.me/1")
        assertNotNull(downloaded)
        assertEquals(listOf("https://cdn.example.com/art.jpg?ref=http://keep.me/1"), fakeHttp.requestedUrls)

        // parseItunesTrackMetadata must upgrade http:// -> https://
        val itunesTrackJson = """
            {
              "results": [
                {
                  "artistName": "Daft Punk",
                  "collectionName": "Discovery",
                  "artworkUrl100": "http://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg",
                  "primaryGenreName": "Electronic",
                  "trackCount": 14,
                  "trackNumber": 1
                }
              ]
            }
        """.trimIndent()
        val trackMeta = fetcher.parseItunesTrackMetadata(itunesTrackJson, targetAlbum = "Discovery", targetArtist = "Daft Punk")
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", trackMeta?.coverUrl)

        // parseItunesAlbumLookup must upgrade http:// -> https://
        val itunesAlbumLookupJson = """
            {
              "results": [
                {
                  "wrapperType": "collection",
                  "collectionName": "Discovery",
                  "artistName": "Daft Punk",
                  "primaryGenreName": "Electronic",
                  "trackCount": 2,
                  "artworkUrl100": "HTTP://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"
                },
                { "wrapperType": "track", "kind": "song", "trackName": "One More Time", "discNumber": 1, "trackNumber": 1 },
                { "wrapperType": "track", "kind": "song", "trackName": "Aerodynamic", "discNumber": 1, "trackNumber": 2 }
              ]
            }
        """.trimIndent()
        val albumTracklist = fetcher.parseItunesAlbumLookup(itunesAlbumLookupJson)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", albumTracklist?.coverUrl)

        // parseBestItunesAlbumCoverUrl must upgrade http:// -> https://
        val bestAlbumCover = fetcher.parseBestItunesAlbumCoverUrl(
            jsonText = itunesTrackJson,
            targetArtist = "Daft Punk",
            targetAlbum = "Discovery"
        )
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", bestAlbumCover)
    }
}
