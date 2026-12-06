package com.musictracker.desktop

import com.musictracker.desktop.tracking.BrowserMediaGuard
import com.musictracker.desktop.tracking.MediaSourceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserMediaGuardTest {

    @Test
    fun dedicatedNativeMusicPlayersAreAllowedByDefault() {
        val spotify = BrowserMediaGuard.evaluate(
            aumid = "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            browserTrackingEnabled = false
        )
        assertTrue(spotify.allowed)
        assertEquals(MediaSourceCategory.NATIVE_MUSIC_PLAYER, spotify.category)
        assertEquals("Spotify", spotify.friendlyName)

        val foobar = BrowserMediaGuard.evaluate(
            aumid = "foobar2000.exe",
            title = "Everything In Its Right Place",
            artist = "Radiohead",
            album = "Kid A",
            browserTrackingEnabled = false
        )
        assertTrue(foobar.allowed)
        assertEquals(MediaSourceCategory.NATIVE_MUSIC_PLAYER, foobar.category)
        assertEquals("foobar2000", foobar.friendlyName)
    }

    @Test
    fun installedMusicPwasAreAllowedByDefault() {
        val ytmPwa = BrowserMediaGuard.evaluate(
            aumid = "msedge.exe!YouTubeMusic",
            title = "Starboy",
            artist = "The Weeknd",
            browserTrackingEnabled = false
        )
        assertTrue(ytmPwa.allowed)
        assertEquals(MediaSourceCategory.MUSIC_PWA, ytmPwa.category)
        assertEquals("YouTube Music", ytmPwa.friendlyName)
    }

    @Test
    fun fullBrowsersAreOptInAndSuggestAllowlistForMusic() {
        val chromeMusic = BrowserMediaGuard.evaluate(
            aumid = "Chrome.exe",
            title = "Instant Crush",
            artist = "Daft Punk",
            browserTrackingEnabled = false
        )
        assertFalse(chromeMusic.allowed)
        assertEquals(MediaSourceCategory.BROWSER, chromeMusic.category)
        assertTrue(chromeMusic.suggestAllowlist)

        val chromePodcast = BrowserMediaGuard.evaluate(
            aumid = "Chrome.exe",
            title = "Episode 42: Distributed Systems Podcast",
            artist = "Tech Talk",
            browserTrackingEnabled = false
        )
        assertFalse(chromePodcast.allowed)
        assertFalse(chromePodcast.suggestAllowlist)
    }

    @Test
    fun enabledBrowserTrackingFiltersNonMusicAndAds() {
        val validSong = BrowserMediaGuard.evaluate(
            aumid = "msedge.exe",
            title = "Nights",
            artist = "Frank Ocean",
            album = "Blonde",
            browserTrackingEnabled = true
        )
        assertTrue(validSong.allowed)

        val emptyArtist = BrowserMediaGuard.evaluate(
            aumid = "chrome.exe",
            title = "Some Video Title",
            artist = "",
            browserTrackingEnabled = true
        )
        assertFalse(emptyArtist.allowed)

        val youtubeVideo = BrowserMediaGuard.evaluate(
            aumid = "firefox.exe",
            title = "Official Trailer — Upcoming Game",
            artist = "Game Studio",
            browserTrackingEnabled = true
        )
        assertFalse(youtubeVideo.allowed)

        val podcastEpisode = BrowserMediaGuard.evaluate(
            aumid = "brave.exe",
            title = "Deep Dive #128: Audio Engineering",
            artist = "Audio Show",
            browserTrackingEnabled = true
        )
        assertFalse(podcastEpisode.allowed)

        val adEvent = BrowserMediaGuard.evaluate(
            aumid = "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify",
            title = "Advertisement",
            artist = "Spotify",
            browserTrackingEnabled = true
        )
        assertFalse(adEvent.allowed)
    }
}
