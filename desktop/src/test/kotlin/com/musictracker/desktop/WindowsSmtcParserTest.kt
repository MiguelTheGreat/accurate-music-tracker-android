package com.musictracker.desktop

import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.desktop.tracking.DesktopMediaEvent
import com.musictracker.desktop.tracking.WindowsSmtcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class WindowsSmtcParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesReadyHeartbeatSessionRemovedAndErrorEvents() {
        val parser = WindowsSmtcParser(artworkCacheDir = tempFolder.newFolder("art"))

        val ready = parser.parseLine("""{"type":"ready","protocol_version":1,"platform":"windows"}""")
        assertEquals(DesktopMediaEvent.Ready(protocolVersion = 1, platform = "windows"), ready)

        val hb = parser.parseLine("""{"type":"heartbeat","timestamp_ms":1700000001000}""")
        assertEquals(DesktopMediaEvent.Heartbeat(timestampMs = 1700000001000L), hb)

        val removed = parser.parseLine(
            """{"type":"session_removed","session_id":"smtc_abc123","aumid":"Spotify.exe","timestamp_ms":1700000002000}"""
        )
        assertEquals(
            DesktopMediaEvent.SessionRemoved("smtc_abc123", "Spotify.exe", 1700000002000L),
            removed
        )

        val err = parser.parseLine("""{"type":"error","message":"COM error","recoverable":true}""")
        assertEquals(DesktopMediaEvent.Error("COM error", true), err)

        assertNull(parser.parseLine("not-json"))
        assertNull(parser.parseLine("   "))
    }

    @Test
    fun parsesSessionUpdatedAndCachesContentHashedThumbnails() {
        val artDir = tempFolder.newFolder("art_cache")
        val parser = WindowsSmtcParser(artworkCacheDir = artDir)
        val rawBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val b64 = Base64.getEncoder().encodeToString(rawBytes)

        val firstLine = """
            {
              "type": "session_updated",
              "session_id": "smtc_01",
              "aumid": "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify",
              "title": "Midnight City",
              "artist": "M83",
              "album": "Hurry Up, We're Dreaming",
              "album_artist": "M83",
              "playback_status": "PLAYING",
              "position_ms": 42000,
              "duration_ms": 243000,
              "playback_speed": 1.0,
              "thumbnail_hash": "0123456789abcdef",
              "thumbnail_base64": "$b64",
              "timestamp_ms": 1700000000000
            }
        """.trimIndent().replace("\n", "")

        val firstEvent = parser.parseLine(firstLine) as? DesktopMediaEvent.SessionUpdated
        assertNotNull(firstEvent)
        firstEvent!!
        assertEquals("Midnight City", firstEvent.title)
        assertEquals("M83", firstEvent.artist)
        assertEquals(PlaybackStatus.PLAYING, firstEvent.playbackStatus)
        assertEquals(42_000L, firstEvent.positionMs)
        assertEquals(243_000L, firstEvent.durationMs)
        assertNotNull(firstEvent.artworkPath)
        val cachedFile = File(firstEvent.artworkPath!!)
        assertTrue(cachedFile.exists())
        assertEquals(rawBytes.size.toLong(), cachedFile.length())

        // Second emit omits thumbnail_base64 but keeps thumbnail_hash -> resolves to same cached file
        val secondLine = """
            {
              "type": "session_updated",
              "session_id": "smtc_01",
              "aumid": "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify",
              "title": "Midnight City",
              "artist": "M83",
              "album": "Hurry Up, We're Dreaming",
              "playback_status": "PAUSED",
              "position_ms": 60000,
              "duration_ms": 243000,
              "playback_speed": 1.0,
              "thumbnail_hash": "0123456789abcdef",
              "timestamp_ms": 1700000018000
            }
        """.trimIndent().replace("\n", "")

        val secondEvent = parser.parseLine(secondLine) as? DesktopMediaEvent.SessionUpdated
        assertNotNull(secondEvent)
        secondEvent!!
        assertEquals(PlaybackStatus.PAUSED, secondEvent.playbackStatus)
        assertEquals(firstEvent.artworkPath, secondEvent.artworkPath)
    }
}
