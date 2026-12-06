package com.musictracker.desktop.tracking

import com.musictracker.app.domain.normalization.AdAndPlaceholderFilter
import java.util.Locale

enum class MediaSourceCategory {
    NATIVE_MUSIC_PLAYER,
    MUSIC_PWA,
    BROWSER,
    OTHER
}

data class GuardDecision(
    val allowed: Boolean,
    val category: MediaSourceCategory,
    val friendlyName: String,
    val reason: String,
    val suggestAllowlist: Boolean = false
)

/**
 * Filters Windows GSMTC sessions so dedicated native music players and installed music PWAs
 * are tracked automatically, while full browsers remain opt-in with strict music metadata checks.
 */
object BrowserMediaGuard {

    private val NATIVE_PLAYER_PATTERNS: List<Pair<String, String>> = listOf(
        "spotify" to "Spotify",
        "spicetify" to "Spotify",
        "applemusic" to "Apple Music",
        "appleinc.applemusic" to "Apple Music",
        "cider" to "Cider",
        "tidal" to "TIDAL",
        "amazonmusic" to "Amazon Music",
        "amazon.music" to "Amazon Music",
        "youtube-music" to "YouTube Music",
        "yt-music" to "YouTube Music",
        "ytmusic" to "YouTube Music",
        "ytmdesktop" to "YouTube Music Desktop",
        "ytmd" to "YouTube Music Desktop",
        "pear-desktop" to "Pear Music",
        "th-ch" to "YouTube Music",
        "revanced" to "YouTube Music",
        "spotube" to "Spotube",
        "plexamp" to "Plexamp",
        "feishin" to "Feishin",
        "finamp" to "Finamp",
        "sonixd" to "Sonixd",
        "supersonic" to "Supersonic",
        "dopamine" to "Dopamine",
        "harmonoid" to "Harmonoid",
        "nuclear" to "Nuclear",
        "mediamonkey" to "MediaMonkey",
        "winamp" to "Winamp",
        "strawberry" to "Strawberry",
        "audacious" to "Audacious",
        "elisa" to "Elisa",
        "foobar2000" to "foobar2000",
        "musicbee" to "MusicBee",
        "vlc" to "VLC",
        "aimp" to "AIMP",
        "itunes" to "iTunes",
        "qobuz" to "Qobuz",
        "deezer" to "Deezer"
    )

    private val MUSIC_PWA_PATTERNS: List<Pair<String, String>> = listOf(
        "youtubemusic" to "YouTube Music",
        "youtube-music" to "YouTube Music",
        "youtube music" to "YouTube Music",
        "music.youtube" to "YouTube Music",
        "soundcloud" to "SoundCloud",
        "bandcamp" to "Bandcamp",
        "open.spotify" to "Spotify Web",
        "music.apple" to "Apple Music Web",
        "listen.tidal" to "TIDAL Web"
    )

    private val BROWSER_PATTERNS: List<Pair<String, String>> = listOf(
        "msedge" to "Microsoft Edge",
        "microsoft.microsoftedge" to "Microsoft Edge",
        "chrome" to "Google Chrome",
        "firefox" to "Firefox",
        "mozilla" to "Firefox",
        "brave" to "Brave",
        "opera" to "Opera",
        "vivaldi" to "Vivaldi",
        "arc" to "Arc"
    )

    private val BROWSER_GENERIC_ARTISTS: Set<String> = setOf(
        "",
        "unknown",
        "unknown artist",
        "youtube",
        "google chrome",
        "chrome",
        "microsoft edge",
        "edge",
        "firefox",
        "brave",
        "opera",
        "vivaldi",
        "arc",
        "twitch",
        "netflix",
        "vimeo",
        "dailymotion",
        "tiktok",
        "instagram",
        "reddit",
        "x",
        "twitter"
    )

    private val NON_MUSIC_BROWSER_TITLE_REGEX = Regex(
        "(?i)\\b(?:" +
            "podcast|episode\\s*\\d*|ep\\.?\\s*\\d+|" +
            "interview|official\\s+trailer|teaser\\s+trailer|trailer|" +
            "gameplay|walkthrough|playthrough|let'?s\\s+play|" +
            "tutorial|how\\s+to\\s+|course|lecture|webinar|keynote|" +
            "unboxing|review|reaction|reacts\\s+to|" +
            "livestream|live\\s+stream|vod\\b|highlights|vlog|documentary|" +
            "breaking\\s+news|news\\s+update|q&a|ama\\b|devlog|speedrun" +
            ")\\b"
    )

    private val PODCAST_NUMBER_REGEX = Regex("(?i)(?:^|\\s)#\\d{1,4}(?:\\s|[:\\-–—]|$)")

    fun classifySource(aumid: String): Pair<MediaSourceCategory, String> {
        val lower = aumid.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return MediaSourceCategory.OTHER to "Unknown App"

        // Check installed music PWAs first (Edge/Chrome PWA AUMIDs often contain both browser + PWA name)
        for ((token, name) in MUSIC_PWA_PATTERNS) {
            if (lower.contains(token)) {
                return MediaSourceCategory.MUSIC_PWA to name
            }
        }

        // Check dedicated native players (avoid matching Chrome/Edge generic browser unless explicitly Spotify/etc. PWA)
        val isBrowserHost = BROWSER_PATTERNS.any { (token, _) -> lower.contains(token) }
        if (!isBrowserHost) {
            for ((token, name) in NATIVE_PLAYER_PATTERNS) {
                if (lower.contains(token)) {
                    return MediaSourceCategory.NATIVE_MUSIC_PLAYER to name
                }
            }
        } else {
            // Browser-hosted PWA with explicit music player token (e.g. Edge PWA for Spotify/Apple Music/Tidal)
            val isPwaSubApp = lower.contains("_crx_") || lower.contains("!app") || lower.contains("pwa")
            if (isPwaSubApp) {
                for ((token, name) in NATIVE_PLAYER_PATTERNS) {
                    if (lower.contains(token)) {
                        return MediaSourceCategory.MUSIC_PWA to name
                    }
                }
            }
            val browserName = BROWSER_PATTERNS.firstOrNull { (token, _) -> lower.contains(token) }?.second
                ?: "Browser"
            return MediaSourceCategory.BROWSER to browserName
        }

        return MediaSourceCategory.OTHER to friendlyFallbackName(aumid)
    }

    fun friendlyAppName(aumid: String): String = classifySource(aumid).second

    fun evaluate(
        aumid: String,
        title: String,
        artist: String,
        album: String = "",
        browserTrackingEnabled: Boolean,
        allowedApps: Set<String> = emptySet()
    ): GuardDecision {
        val (category, friendlyName) = classifySource(aumid)
        val normalizedAumid = aumid.trim().lowercase(Locale.ROOT)
        val isExplicitlyAllowed = allowedApps.any { it.trim().equals(normalizedAumid, ignoreCase = true) }

        if (title.isBlank() || AdAndPlaceholderFilter.isAdOrPlaceholder(title, artist, album)) {
            return GuardDecision(
                allowed = false,
                category = category,
                friendlyName = friendlyName,
                reason = "Filtered ad or placeholder metadata",
                suggestAllowlist = false
            )
        }

        return when (category) {
            MediaSourceCategory.NATIVE_MUSIC_PLAYER -> GuardDecision(
                allowed = true,
                category = category,
                friendlyName = friendlyName,
                reason = "Dedicated native music player"
            )

            MediaSourceCategory.MUSIC_PWA -> GuardDecision(
                allowed = true,
                category = category,
                friendlyName = friendlyName,
                reason = "Installed music web app"
            )

            MediaSourceCategory.BROWSER -> {
                val passesStrict = passesStrictBrowserMusicFilter(title, artist, album)
                val hasMusicAlbumMetadata = album.isNotBlank() && passesStrict
                if (hasMusicAlbumMetadata) {
                    GuardDecision(
                        allowed = true,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Browser music tab with verified album + artist metadata"
                    )
                } else if (!browserTrackingEnabled && !isExplicitlyAllowed) {
                    GuardDecision(
                        allowed = false,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Browser tracking is opt-in",
                        suggestAllowlist = passesStrict
                    )
                } else if (!passesStrict) {
                    GuardDecision(
                        allowed = false,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Rejected non-music browser media"
                    )
                } else {
                    GuardDecision(
                        allowed = true,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Browser media passed strict music filter"
                    )
                }
            }

            MediaSourceCategory.OTHER -> {
                val hasFullMusicMetadata = album.isNotBlank() && artist.isNotBlank() && title.isNotBlank()
                if (isExplicitlyAllowed) {
                    GuardDecision(
                        allowed = true,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Explicitly allowlisted app"
                    )
                } else if (hasFullMusicMetadata) {
                    GuardDecision(
                        allowed = true,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "Music app with verified album + artist metadata"
                    )
                } else {
                    GuardDecision(
                        allowed = false,
                        category = category,
                        friendlyName = friendlyName,
                        reason = "App not in allowlist",
                        suggestAllowlist = artist.isNotBlank() && title.isNotBlank()
                    )
                }
            }
        }
    }

    internal fun passesStrictBrowserMusicFilter(
        title: String,
        artist: String,
        album: String = ""
    ): Boolean {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty()) return false
        if (cleanArtist.lowercase(Locale.ROOT) in BROWSER_GENERIC_ARTISTS) return false
        if (AdAndPlaceholderFilter.isAdOrPlaceholder(cleanTitle, cleanArtist, album)) return false
        if (NON_MUSIC_BROWSER_TITLE_REGEX.containsMatchIn(cleanTitle)) return false
        if (PODCAST_NUMBER_REGEX.containsMatchIn(cleanTitle)) return false
        return true
    }

    private fun friendlyFallbackName(aumid: String): String {
        val trimmed = aumid.trim()
        val afterBang = trimmed.substringAfter('!', trimmed)
        val withoutExe = afterBang.removeSuffix(".exe").removeSuffix(".EXE")
        val tail = withoutExe.substringAfterLast('\\').substringAfterLast('/').substringAfterLast('.')
        return tail.ifBlank { trimmed }
    }
}
