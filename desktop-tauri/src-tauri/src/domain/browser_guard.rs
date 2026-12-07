use crate::domain::normalizer::AdAndPlaceholderFilter;
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::sync::LazyLock;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MediaSourceCategory {
    NativeMusicPlayer,
    MusicPwa,
    Browser,
    Other,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GuardDecision {
    pub allowed: bool,
    pub category: MediaSourceCategory,
    pub friendly_name: String,
    pub reason: &'static str,
    pub suggest_allowlist: bool,
}

const NATIVE_PLAYER_PATTERNS: &[(&str, &str)] = &[
    ("spotify", "Spotify"),
    ("spicetify", "Spotify"),
    ("applemusic", "Apple Music"),
    ("appleinc.applemusic", "Apple Music"),
    ("cider", "Cider"),
    ("tidal", "TIDAL"),
    ("amazonmusic", "Amazon Music"),
    ("amazon.music", "Amazon Music"),
    ("youtube-music", "YouTube Music"),
    ("yt-music", "YouTube Music"),
    ("ytmusic", "YouTube Music"),
    ("ytmdesktop", "YouTube Music Desktop"),
    ("ytmd", "YouTube Music Desktop"),
    ("pear-desktop", "YouTube Music"),
    ("th-ch", "YouTube Music"),
    ("revanced", "YouTube Music"),
    ("spotube", "Spotube"),
    ("plexamp", "Plexamp"),
    ("feishin", "Feishin"),
    ("finamp", "Finamp"),
    ("sonixd", "Sonixd"),
    ("supersonic", "Supersonic"),
    ("dopamine", "Dopamine"),
    ("harmonoid", "Harmonoid"),
    ("nuclear", "Nuclear"),
    ("mediamonkey", "MediaMonkey"),
    ("winamp", "Winamp"),
    ("strawberry", "Strawberry"),
    ("audacious", "Audacious"),
    ("elisa", "Elisa"),
    ("foobar2000", "foobar2000"),
    ("musicbee", "MusicBee"),
    ("vlc", "VLC"),
    ("aimp", "AIMP"),
    ("itunes", "iTunes"),
    ("qobuz", "Qobuz"),
    ("deezer", "Deezer"),
];

const MUSIC_PWA_PATTERNS: &[(&str, &str)] = &[
    ("youtubemusic", "YouTube Music"),
    ("youtube-music", "YouTube Music"),
    ("youtube music", "YouTube Music"),
    ("music.youtube", "YouTube Music"),
    ("soundcloud", "SoundCloud"),
    ("bandcamp", "Bandcamp"),
    ("open.spotify", "Spotify Web"),
    ("music.apple", "Apple Music Web"),
    ("listen.tidal", "TIDAL Web"),
];

const BROWSER_PATTERNS: &[(&str, &str)] = &[
    ("msedge", "Microsoft Edge"),
    ("microsoft.microsoftedge", "Microsoft Edge"),
    ("chrome", "Google Chrome"),
    ("firefox", "Firefox"),
    ("mozilla", "Firefox"),
    ("brave", "Brave"),
    ("opera", "Opera"),
    ("vivaldi", "Vivaldi"),
    ("arc", "Arc"),
];

static BROWSER_GENERIC_ARTISTS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    [
        "",
        "unknown",
        "unknown artist",
        "various",
        "various artists",
        "<unknown>",
        "artist",
        "youtube",
        "youtube music",
        "recommended for you",
        "spotify",
        "soundcloud",
        "apple music",
        "tidal",
        "deezer",
        "amazon music",
        "twitch",
        "netflix",
        "disney+",
        "hulu",
        "prime video",
        "vimeo",
    ]
    .into_iter()
    .collect()
});

static NON_MUSIC_BROWSER_TITLE_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(?:podcast|episode|ep\.?\s*\d+|gameplay|walkthrough|playthrough|let's\s+play|tutorial|how\s+to|unboxing|review|reaction|vlog|livestream|live\s+stream|news|interview|documentary|trailer|highlights|full\s+match|speedrun|stream\s+vod)\b").unwrap()
});

static PODCAST_NUMBER_REGEX: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)(?:^|\s)#\d{2,4}\b").unwrap());

pub struct BrowserMediaGuard;

impl BrowserMediaGuard {
    pub fn classify_source(aumid: &str) -> (MediaSourceCategory, String) {
        let trimmed = aumid.trim();
        if trimmed.is_empty() {
            return (MediaSourceCategory::Other, "Unknown App".to_string());
        }
        let lower = trimmed.to_lowercase();

        for (pat, name) in MUSIC_PWA_PATTERNS {
            if lower.contains(pat) {
                return (MediaSourceCategory::MusicPwa, (*name).to_string());
            }
        }

        let browser_match = BROWSER_PATTERNS
            .iter()
            .find(|(pat, _)| lower.contains(pat))
            .map(|(_, name)| *name);

        if let Some(browser_name) = browser_match {
            if lower.contains("_crx_") || lower.contains("!app") || lower.contains("pwa") {
                for (pat, name) in NATIVE_PLAYER_PATTERNS {
                    if lower.contains(pat) {
                        return (MediaSourceCategory::MusicPwa, (*name).to_string());
                    }
                }
            }
            return (MediaSourceCategory::Browser, browser_name.to_string());
        }

        for (pat, name) in NATIVE_PLAYER_PATTERNS {
            if lower.contains(pat) {
                return (MediaSourceCategory::NativeMusicPlayer, (*name).to_string());
            }
        }

        (MediaSourceCategory::Other, Self::friendly_fallback_name(trimmed))
    }

    pub fn friendly_fallback_name(aumid: &str) -> String {
        let after_bang = aumid.rsplit('!').next().unwrap_or(aumid);
        let without_exe = after_bang
            .strip_suffix(".exe")
            .or_else(|| after_bang.strip_suffix(".EXE"))
            .unwrap_or(after_bang);
        let tail = without_exe
            .rsplit(['\\', '/', '.'])
            .find(|s| !s.trim().is_empty())
            .unwrap_or(without_exe)
            .trim();
        if tail.is_empty() {
            "Unknown App".to_string()
        } else {
            tail.to_string()
        }
    }

    pub fn passes_strict_browser_music_filter(title: &str, artist: &str, album: &str) -> bool {
        let t = title.trim();
        let a = artist.trim();
        if t.is_empty() || a.is_empty() {
            return false;
        }
        if BROWSER_GENERIC_ARTISTS.contains(a.to_lowercase().as_str()) {
            return false;
        }
        if AdAndPlaceholderFilter::is_ad_or_placeholder(t, a, album, false) {
            return false;
        }
        if NON_MUSIC_BROWSER_TITLE_REGEX.is_match(t) || PODCAST_NUMBER_REGEX.is_match(t) {
            return false;
        }
        true
    }

    pub fn evaluate<S: AsRef<str>>(
        aumid: &str,
        title: &str,
        artist: &str,
        album: &str,
        browser_tracking_enabled: bool,
        allowed_apps: &[S],
    ) -> GuardDecision {
        let (category, friendly_name) = Self::classify_source(aumid);

        if title.trim().is_empty()
            || AdAndPlaceholderFilter::is_ad_or_placeholder(title, artist, album, false)
        {
            return GuardDecision {
                allowed: false,
                category,
                friendly_name,
                reason: "ad_or_placeholder",
                suggest_allowlist: false,
            };
        }

        let is_explicitly_allowed = allowed_apps
            .iter()
            .any(|app| app.as_ref().eq_ignore_ascii_case(aumid.trim()));

        match category {
            MediaSourceCategory::NativeMusicPlayer | MediaSourceCategory::MusicPwa => {
                GuardDecision {
                    allowed: true,
                    category,
                    friendly_name,
                    reason: "native_or_pwa",
                    suggest_allowlist: false,
                }
            }
            MediaSourceCategory::Browser => {
                let passes_strict = Self::passes_strict_browser_music_filter(title, artist, album);
                if !album.trim().is_empty() && passes_strict {
                    GuardDecision {
                        allowed: true,
                        category,
                        friendly_name,
                        reason: "browser_with_album",
                        suggest_allowlist: false,
                    }
                } else if !browser_tracking_enabled && !is_explicitly_allowed {
                    GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_opt_in_required",
                        suggest_allowlist: passes_strict,
                    }
                } else if !passes_strict {
                    GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_strict_filter_rejected",
                        suggest_allowlist: false,
                    }
                } else {
                    GuardDecision {
                        allowed: true,
                        category,
                        friendly_name,
                        reason: "browser_allowed",
                        suggest_allowlist: false,
                    }
                }
            }
            MediaSourceCategory::Other => {
                if is_explicitly_allowed
                    || (!album.trim().is_empty()
                        && !artist.trim().is_empty()
                        && !title.trim().is_empty())
                {
                    GuardDecision {
                        allowed: true,
                        category,
                        friendly_name,
                        reason: if is_explicitly_allowed {
                            "explicitly_allowed"
                        } else {
                            "other_with_full_metadata"
                        },
                        suggest_allowlist: false,
                    }
                } else {
                    GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "other_not_allowed",
                        suggest_allowlist: !artist.trim().is_empty() && !title.trim().is_empty(),
                    }
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn native_players_are_auto_allowed() {
        for aumid in [
            "Spotify.exe",
            "com.github.th-ch.youtube-music",
            "ytmdesktop.exe",
            "pear-desktop.exe",
            "AppleInc.AppleMusicWin_123!App",
            "foobar2000.exe",
        ] {
            let d = BrowserMediaGuard::evaluate(aumid, "Song", "Artist", "", false, &[] as &[&str]);
            assert!(d.allowed, "expected {aumid} to be allowed");
            assert!(
                matches!(
                    d.category,
                    MediaSourceCategory::NativeMusicPlayer | MediaSourceCategory::MusicPwa
                ),
                "unexpected category for {aumid}: {:?}",
                d.category
            );
        }
    }

    #[test]
    fn music_pwas_are_auto_allowed() {
        let d1 = BrowserMediaGuard::evaluate(
            "MSEdge._crx_spotify_pwa",
            "Song",
            "Artist",
            "",
            false,
            &[] as &[&str],
        );
        assert!(d1.allowed);
        assert_eq!(d1.category, MediaSourceCategory::MusicPwa);

        let d2 = BrowserMediaGuard::evaluate(
            "music.youtube.com",
            "Song",
            "Artist",
            "",
            false,
            &[] as &[&str],
        );
        assert!(d2.allowed);
        assert_eq!(d2.category, MediaSourceCategory::MusicPwa);
    }

    #[test]
    fn browser_opt_in_and_strict_filter() {
        // Without album and opt-in disabled -> rejected with suggest_allowlist = true
        let d1 = BrowserMediaGuard::evaluate(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "",
            false,
            &[] as &[&str],
        );
        assert!(!d1.allowed);
        assert!(d1.suggest_allowlist);

        // With album present -> auto-allowed
        let d2 = BrowserMediaGuard::evaluate(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "A Night at the Opera",
            false,
            &[] as &[&str],
        );
        assert!(d2.allowed);

        // Podcast / gameplay rejected even with opt-in
        let d3 = BrowserMediaGuard::evaluate(
            "chrome.exe",
            "Joe Rogan #1999",
            "JRE",
            "",
            true,
            &[] as &[&str],
        );
        assert!(!d3.allowed);

        let d4 = BrowserMediaGuard::evaluate(
            "msedge.exe",
            "Rust Tutorial for Beginners",
            "DevChannel",
            "",
            true,
            &[] as &[&str],
        );
        assert!(!d4.allowed);
    }
}
