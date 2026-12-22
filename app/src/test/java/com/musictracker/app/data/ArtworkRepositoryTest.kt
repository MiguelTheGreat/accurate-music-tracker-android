package com.musictracker.app.data

import android.graphics.Bitmap
import android.graphics.Color
import com.musictracker.app.data.artwork.ArtworkCacheManager
import com.musictracker.app.data.artwork.ArtworkHttpClient
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.artwork.OnlineArtworkFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArtworkRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var currentTimeMs = 1_000_000L
    private lateinit var cacheManager: ArtworkCacheManager
    private lateinit var fakeHttpClient: FakeArtworkHttpClient
    private lateinit var onlineEnabled: MutableStateFlow<Boolean>
    private lateinit var repository: ArtworkRepository

    @Before
    fun setUp() {
        currentTimeMs = 1_000_000L
        cacheManager = ArtworkCacheManager(
            cacheRootDir = tempFolder.newFolder("artwork"),
            negativeCacheTtlMs = 60_000L,
            nowMsProvider = { currentTimeMs }
        )
        fakeHttpClient = FakeArtworkHttpClient()
        onlineEnabled = MutableStateFlow(true)
        repository = ArtworkRepository(
            cacheManager = cacheManager,
            onlineFetcher = OnlineArtworkFetcher(fakeHttpClient),
            onlineArtworkEnabledFlow = onlineEnabled,
            contentResolver = null,
            ioDispatcher = Dispatchers.Unconfined
        )
    }

    @Test
    fun resolveTrackArtwork_returnsCachedWebpOfflineFirst_withoutHttpCalls() = runTest {
        val dedupKey = "daft punk::instant crush"
        val saved = repository.saveTrackArtworkBitmap(dedupKey, createSampleBitmap(Color.BLUE))
        assertNotNull(saved)
        assertTrue(saved!!.name.endsWith(".webp"))

        val resolved = repository.resolveTrackArtwork(
            dedupKey = dedupKey,
            artist = "Daft Punk",
            title = "Instant Crush",
            rawArtworkUri = null
        )

        assertEquals(saved.absolutePath, resolved?.absolutePath)
        assertTrue("Expected zero HTTP calls on local cache hit", fakeHttpClient.requestedUrls.isEmpty())
    }

    @Test
    fun resolveTrackArtwork_whenOnlineToggleOff_skipsHttpFallback() = runTest {
        onlineEnabled.value = false

        val resolved = repository.resolveTrackArtwork(
            dedupKey = "radiohead::reckoner",
            artist = "Radiohead",
            title = "Reckoner",
            rawArtworkUri = "https://example.com/cover.jpg"
        )

        assertNull(resolved)
        assertTrue("Expected zero HTTP calls when online artwork toggle is OFF", fakeHttpClient.requestedUrls.isEmpty())
    }

    @Test
    fun resolveTrackArtwork_usesDeezerCover_andPersistsLocalWebp() = runTest {
        val imageBytes = createSamplePngBytes(Color.MAGENTA)
        fakeHttpClient.textResponses["api.deezer.com/search?"] = """
            {"data":[{"album":{"cover_xl":"https://cdn.deezer.com/cover_xl.jpg"}}]}
        """.trimIndent()
        fakeHttpClient.byteResponses["https://cdn.deezer.com/cover_xl.jpg"] = imageBytes

        val initialRevision = repository.artworkRevision.value
        val file = repository.resolveTrackArtwork(
            dedupKey = "the weeknd::blinding lights",
            artist = "The Weeknd",
            title = "Blinding Lights",
            rawArtworkUri = null
        )

        assertNotNull(file)
        assertTrue(file!!.exists() && file.length() > 0L)
        assertTrue(file.name.endsWith(".webp"))
        assertEquals(initialRevision + 1, repository.artworkRevision.value)
        assertEquals(file.absolutePath, repository.getCachedTrackArtworkFile("the weeknd::blinding lights")?.absolutePath)
    }

    @Test
    fun resolveTrackArtwork_fallsBackToItunesWhenDeezerEmpty() = runTest {
        val imageBytes = createSamplePngBytes(Color.CYAN)
        fakeHttpClient.textResponses["api.deezer.com/search?"] = """{"data":[]}"""
        fakeHttpClient.textResponses["itunes.apple.com/search?"] = """
            {"results":[{"artworkUrl100":"https://is1-ssl.mzstatic.com/image/100x100bb.jpg"}]}
        """.trimIndent()
        fakeHttpClient.byteResponses["https://is1-ssl.mzstatic.com/image/600x600bb.jpg"] = imageBytes

        val file = repository.resolveTrackArtwork(
            dedupKey = "nujabes::arurian dance",
            artist = "Nujabes",
            title = "Aruarian Dance",
            rawArtworkUri = null
        )

        assertNotNull(file)
        assertTrue(fakeHttpClient.requestedUrls.any { it.contains("itunes.apple.com/search") })
        assertTrue(fakeHttpClient.requestedUrls.any { it == "https://is1-ssl.mzstatic.com/image/600x600bb.jpg" })
    }

    @Test
    fun resolveTrackArtwork_cachesNegativeMissWithinTtl_thenRetriesAfterExpiry() = runTest {
        fakeHttpClient.textResponses["api.deezer.com/search?"] = """{"data":[]}"""
        fakeHttpClient.textResponses["itunes.apple.com/search?"] = """{"results":[]}"""

        val first = repository.resolveTrackArtwork(
            dedupKey = "obscure::unreleased",
            artist = "Obscure",
            title = "Unreleased",
            rawArtworkUri = null
        )
        assertNull(first)
        val callsAfterFirstMiss = fakeHttpClient.requestedUrls.size
        assertEquals(2, callsAfterFirstMiss)

        // Within 60s negative TTL: should not hit HTTP again.
        currentTimeMs += 30_000L
        val second = repository.resolveTrackArtwork(
            dedupKey = "obscure::unreleased",
            artist = "Obscure",
            title = "Unreleased",
            rawArtworkUri = null
        )
        assertNull(second)
        assertEquals(callsAfterFirstMiss, fakeHttpClient.requestedUrls.size)

        // Past 60s negative TTL: should retry HTTP.
        currentTimeMs += 31_000L
        repository.resolveTrackArtwork(
            dedupKey = "obscure::unreleased",
            artist = "Obscure",
            title = "Unreleased",
            rawArtworkUri = null
        )
        assertTrue(fakeHttpClient.requestedUrls.size > callsAfterFirstMiss)
    }

    @Test
    fun resolveArtistArtwork_fetchesDeezerPortrait_andServesSubsequentCallsFromCache() = runTest {
        val imageBytes = createSamplePngBytes(Color.GREEN)
        fakeHttpClient.textResponses["api.deezer.com/search/artist?"] = """
            {"data":[{"picture_xl":"https://cdn.deezer.com/artist_xl.jpg"}]}
        """.trimIndent()
        fakeHttpClient.byteResponses["https://cdn.deezer.com/artist_xl.jpg"] = imageBytes

        val first = repository.resolveArtistArtwork(
            artistKey = "frank ocean",
            artistName = "Frank Ocean"
        )
        assertNotNull(first)
        assertTrue(first!!.name.endsWith(".webp"))
        val callsAfterFetch = fakeHttpClient.requestedUrls.size
        assertEquals(2, callsAfterFetch)

        val second = repository.resolveArtistArtwork(
            artistKey = "frank ocean",
            artistName = "Frank Ocean"
        )
        assertEquals(first.absolutePath, second?.absolutePath)
        assertEquals(callsAfterFetch, fakeHttpClient.requestedUrls.size)
    }

    @Test
    fun resolveArtistArtwork_fallsBackToCachedTrackCover_whenOnlineUnavailable() = runTest {
        onlineEnabled.value = false
        val trackDedupKey = "tame impala::let it happen"
        val cachedTrackFile = repository.saveTrackArtworkBitmap(trackDedupKey, createSampleBitmap(Color.RED))
        assertNotNull(cachedTrackFile)

        val resolved = repository.resolveArtistArtwork(
            artistKey = "tame impala",
            artistName = "Tame Impala",
            fallbackTrackDedupKey = trackDedupKey
        )

        assertEquals(cachedTrackFile!!.absolutePath, resolved?.absolutePath)
        assertTrue(fakeHttpClient.requestedUrls.isEmpty())
    }

    @Test
    fun resolveTrackArtwork_cachesDeezerGenreAlbumTrackCountAndTrackNumber() = runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.musictracker.app.data.db.MusicTrackerDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dedupKey = "daft punk::instant crush"
            db.trackDao().insertIgnore(
                com.musictracker.app.data.db.TrackEntity(
                    dedupKey = dedupKey,
                    normalizedTitle = "Instant Crush",
                    normalizedArtist = "Daft Punk",
                    album = "Random Access Memories",
                    rawTitle = "Instant Crush",
                    rawArtist = "Daft Punk"
                )
            )
            val repoWithDb = ArtworkRepository(
                cacheManager = cacheManager,
                onlineFetcher = OnlineArtworkFetcher(fakeHttpClient),
                onlineArtworkEnabledFlow = onlineEnabled,
                contentResolver = null,
                ioDispatcher = Dispatchers.Unconfined,
                trackDao = db.trackDao(),
                artistMetadataDao = db.artistMetadataDao(),
                nowMsProvider = { currentTimeMs }
            )

            val imageBytes = createSamplePngBytes(Color.YELLOW)
            fakeHttpClient.textResponses["api.deezer.com/search?"] = """
                {
                  "data": [
                    {
                      "id": 67238735,
                      "album": {
                        "id": 6575789,
                        "cover_xl": "https://cdn.deezer.com/ram_xl.jpg"
                      }
                    }
                  ]
                }
            """.trimIndent()
            fakeHttpClient.textResponses["api.deezer.com/album/6575789"] = """
                {
                  "id": 6575789,
                  "nb_tracks": 13,
                  "genres": { "data": [{ "name": "Electronic" }] },
                  "tracks": {
                    "data": [
                      { "id": 111, "title": "Give Life Back to Music" },
                      { "id": 222, "title": "The Game of Love" },
                      { "id": 333, "title": "Giorgio by Moroder" },
                      { "id": 444, "title": "Within" },
                      { "id": 67238735, "title": "Instant Crush" }
                    ]
                  }
                }
            """.trimIndent()
            fakeHttpClient.byteResponses["https://cdn.deezer.com/ram_xl.jpg"] = imageBytes

            val file = repoWithDb.resolveTrackArtwork(
                dedupKey = dedupKey,
                artist = "Daft Punk",
                title = "Instant Crush",
                rawArtworkUri = null
            )

            assertNotNull(file)
            val updatedTrack = db.trackDao().findByDedupKey(dedupKey)
            assertNotNull(updatedTrack)
            assertEquals("Electronic", updatedTrack!!.genre)
            assertEquals(13, updatedTrack.albumTrackCount)
            assertEquals(5, updatedTrack.trackNumber)

            val artistMeta = db.artistMetadataDao().findByArtist("daft punk")
            assertNotNull(artistMeta)
            assertEquals("Electronic", artistMeta!!.primaryGenre)
            assertEquals(currentTimeMs, artistMeta.fetchedAtEpochMs)
        } finally {
            db.close()
        }
    }

    @Test
    fun resolveTrackArtwork_cachesItunesMetadataOnDeezerFallback() = runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.musictracker.app.data.db.MusicTrackerDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dedupKey = "nujabes::feather"
            db.trackDao().insertIgnore(
                com.musictracker.app.data.db.TrackEntity(
                    dedupKey = dedupKey,
                    normalizedTitle = "Feather",
                    normalizedArtist = "Nujabes",
                    album = "Modal Soul",
                    rawTitle = "Feather",
                    rawArtist = "Nujabes"
                )
            )
            val repoWithDb = ArtworkRepository(
                cacheManager = cacheManager,
                onlineFetcher = OnlineArtworkFetcher(fakeHttpClient),
                onlineArtworkEnabledFlow = onlineEnabled,
                contentResolver = null,
                ioDispatcher = Dispatchers.Unconfined,
                trackDao = db.trackDao(),
                artistMetadataDao = db.artistMetadataDao(),
                nowMsProvider = { currentTimeMs }
            )

            val imageBytes = createSamplePngBytes(Color.CYAN)
            fakeHttpClient.textResponses["api.deezer.com/search?"] = """{"data":[]}"""
            fakeHttpClient.textResponses["itunes.apple.com/search?"] = """
                {
                  "results": [
                    {
                      "artworkUrl100": "https://is1-ssl.mzstatic.com/image/100x100bb.jpg",
                      "primaryGenreName": "Hip-Hop/Rap",
                      "trackCount": 14,
                      "trackNumber": 1
                    }
                  ]
                }
            """.trimIndent()
            fakeHttpClient.byteResponses["https://is1-ssl.mzstatic.com/image/600x600bb.jpg"] = imageBytes

            val file = repoWithDb.resolveTrackArtwork(
                dedupKey = dedupKey,
                artist = "Nujabes",
                title = "Feather",
                rawArtworkUri = null
            )

            assertNotNull(file)
            val updated = db.trackDao().findByDedupKey(dedupKey)!!
            assertEquals("Hip-Hop/Rap", updated.genre)
            assertEquals(14, updated.albumTrackCount)
            assertEquals(1, updated.trackNumber)

            val artistMeta = db.artistMetadataDao().findByArtist("nujabes")
            assertNotNull(artistMeta)
            assertEquals("Hip-Hop/Rap", artistMeta!!.primaryGenre)
        } finally {
            db.close()
        }
    }

    @Test
    fun enrichTrackMetadataIfMissing_respectsToggleAndSkipsAlreadyEnrichedTracks() = runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.musictracker.app.data.db.MusicTrackerDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dedupKey = "frank ocean::nights"
            db.trackDao().insertIgnore(
                com.musictracker.app.data.db.TrackEntity(
                    dedupKey = dedupKey,
                    normalizedTitle = "Nights",
                    normalizedArtist = "Frank Ocean",
                    album = "Blonde",
                    rawTitle = "Nights",
                    rawArtist = "Frank Ocean"
                )
            )
            val repoWithDb = ArtworkRepository(
                cacheManager = cacheManager,
                onlineFetcher = OnlineArtworkFetcher(fakeHttpClient),
                onlineArtworkEnabledFlow = onlineEnabled,
                contentResolver = null,
                ioDispatcher = Dispatchers.Unconfined,
                trackDao = db.trackDao(),
                artistMetadataDao = db.artistMetadataDao(),
                nowMsProvider = { currentTimeMs }
            )

            // Toggle OFF -> zero HTTP calls
            onlineEnabled.value = false
            repoWithDb.enrichTrackMetadataIfMissing(dedupKey, "Frank Ocean", "Nights")
            assertTrue(fakeHttpClient.requestedUrls.isEmpty())

            // Toggle ON -> fetches and persists metadata
            onlineEnabled.value = true
            fakeHttpClient.textResponses["api.deezer.com/search?"] = """{"data":[]}"""
            fakeHttpClient.textResponses["itunes.apple.com/search?"] = """
                {
                  "results": [
                    {
                      "primaryGenreName": "R&B/Soul",
                      "trackCount": 17,
                      "trackNumber": 9
                    }
                  ]
                }
            """.trimIndent()

            repoWithDb.enrichTrackMetadataIfMissing(dedupKey, "Frank Ocean", "Nights")
            val enriched = db.trackDao().findByDedupKey(dedupKey)!!
            assertEquals("R&B/Soul", enriched.genre)
            assertEquals(17, enriched.albumTrackCount)
            assertEquals(9, enriched.trackNumber)
            val callsAfterEnrich = fakeHttpClient.requestedUrls.size
            assertEquals(2, callsAfterEnrich)

            // Subsequent call when all 3 fields are populated -> skipped with zero new HTTP calls
            repoWithDb.enrichTrackMetadataIfMissing(dedupKey, "Frank Ocean", "Nights")
            assertEquals(callsAfterEnrich, fakeHttpClient.requestedUrls.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun resolveAlbumArtwork_doesNotCrossContaminateSameTitleAlbumAcrossDifferentArtists() = runTest {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.musictracker.app.data.db.MusicTrackerDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val artistATrackKey = "queen::bohemian rhapsody"
            db.trackDao().insertIgnore(
                com.musictracker.app.data.db.TrackEntity(
                    dedupKey = artistATrackKey,
                    normalizedTitle = "Bohemian Rhapsody",
                    normalizedArtist = "Queen",
                    album = "Greatest Hits",
                    albumArtist = "Queen",
                    rawTitle = "Bohemian Rhapsody",
                    rawArtist = "Queen"
                )
            )
            // Cache Artist A's track artwork locally
            cacheManager.saveTrackBytes(artistATrackKey, createSamplePngBytes(Color.RED))

            onlineEnabled.value = false
            val repoWithDb = ArtworkRepository(
                cacheManager = cacheManager,
                onlineFetcher = OnlineArtworkFetcher(fakeHttpClient),
                onlineArtworkEnabledFlow = onlineEnabled,
                contentResolver = null,
                ioDispatcher = Dispatchers.Unconfined,
                trackDao = db.trackDao(),
                artistMetadataDao = db.artistMetadataDao(),
                nowMsProvider = { currentTimeMs }
            )

            // Artist B shares the album title "Greatest Hits" -> must NOT copy Queen's cover!
            val artistBAlbumKey = "tupac::greatest hits"
            val resolved = repoWithDb.resolveAlbumArtwork(
                dedupKey = artistBAlbumKey,
                artist = "2Pac",
                album = "Greatest Hits",
                rawArtworkUri = null
            )

            org.junit.Assert.assertNull(
                "Cross-artist same-title album must not copy another artist's cached cover",
                resolved
            )
            org.junit.Assert.assertNull(cacheManager.getTrackFile(artistBAlbumKey))
        } finally {
            db.close()
        }
    }

    private fun createSampleBitmap(color: Int): Bitmap {
        return Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
    }

    private fun createSamplePngBytes(color: Int): ByteArray {
        val bitmap = createSampleBitmap(color)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private class FakeArtworkHttpClient : ArtworkHttpClient {
        val requestedUrls = mutableListOf<String>()
        val textResponses = mutableMapOf<String, String>()
        val byteResponses = mutableMapOf<String, ByteArray>()

        override suspend fun getText(url: String): String? {
            requestedUrls += url
            return textResponses.entries.firstOrNull { (prefix, _) -> url.contains(prefix) }?.value
        }

        override suspend fun getBytes(url: String): ByteArray? {
            requestedUrls += url
            return byteResponses[url]
        }
    }
}
