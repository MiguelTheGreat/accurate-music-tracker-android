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
    ("chromium", "Chromium"),
    ("firefox", "Firefox"),
    ("mozilla", "Firefox"),
    ("brave", "Brave"),
    ("opera", "Opera"),
    ("vivaldi", "Vivaldi"),
    ("arc", "Arc"),
    ("zen", "Zen Browser"),
    ("floorp", "Floorp"),
    ("waterfox", "Waterfox"),
    ("librewolf", "LibreWolf"),
    ("thorium", "Thorium"),
    ("helium", "Helium"),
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

pub const DEFAULT_BLOCKED_BROWSER_SITES: &[&str] = &[
    "facebook.com",
    "fb.com",
    "instagram.com",
    "tiktok.com",
    "x.com",
    "twitter.com",
    "reddit.com",
    "twitch.tv",
    "kick.com",
    "netflix.com",
    "disneyplus.com",
    "primevideo.com",
    "hulu.com",
    "max.com",
    "vimeo.com",
    "dailymotion.com",
    "bilibili.com",
    "youtube.com",
];

pub struct BrowserMediaGuard;

impl BrowserMediaGuard {
    pub fn is_gecko_hex_aumid(aumid: &str) -> bool {
        let trimmed = aumid.trim();
        trimmed.len() == 16 && trimmed.bytes().all(|b| b.is_ascii_hexdigit())
    }

    pub fn classify_source(aumid: &str) -> (MediaSourceCategory, String) {
        let trimmed = aumid.trim();
        if trimmed.is_empty() {
            return (MediaSourceCategory::Other, "Unknown App".to_string());
        }
        if Self::is_gecko_hex_aumid(trimmed) {
            return (MediaSourceCategory::Browser, "Firefox / Zen".to_string());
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
        Self::evaluate_with_site(
            aumid,
            title,
            artist,
            album,
            browser_tracking_enabled,
            allowed_apps,
            None,
            &[] as &[&str],
            &[] as &[&str],
        )
    }

    #[allow(clippy::too_many_arguments)]
    pub fn evaluate_with_site<S: AsRef<str>, A: AsRef<str>, B: AsRef<str>>(
        aumid: &str,
        title: &str,
        artist: &str,
        album: &str,
        browser_tracking_enabled: bool,
        allowed_apps: &[S],
        site_domain: Option<&str>,
        allowed_browser_sites: &[A],
        blocked_browser_sites: &[B],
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
                let normalized_site = site_domain
                    .map(|s| s.trim().to_ascii_lowercase())
                    .filter(|s| !s.is_empty());

                let Some(site) = normalized_site else {
                    return GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_site_unidentified",
                        suggest_allowlist: false,
                    };
                };

                if !browser_tracking_enabled && !allowed_browser_sites.is_empty() {
                    return GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_tracking_disabled",
                        suggest_allowlist: false,
                    };
                }

                let is_site_allowed = browser_tracking_enabled
                    && allowed_browser_sites
                        .iter()
                        .any(|s| s.as_ref().trim().eq_ignore_ascii_case(&site));
                if is_site_allowed {
                    if site == "youtube.com"
                        && !Self::passes_strict_browser_music_filter(title, artist, album)
                    {
                        return GuardDecision {
                            allowed: false,
                            category,
                            friendly_name,
                            reason: "browser_strict_filter_rejected",
                            suggest_allowlist: false,
                        };
                    }
                    return GuardDecision {
                        allowed: true,
                        category,
                        friendly_name,
                        reason: "browser_site_allowed",
                        suggest_allowlist: false,
                    };
                }

                let is_site_blocked = blocked_browser_sites
                    .iter()
                    .any(|s| s.as_ref().trim().eq_ignore_ascii_case(&site));
                if is_site_blocked {
                    return GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_site_blocked",
                        suggest_allowlist: false,
                    };
                }

                if DEFAULT_BLOCKED_BROWSER_SITES
                    .iter()
                    .any(|&d| d.eq_ignore_ascii_case(&site))
                {
                    return GuardDecision {
                        allowed: false,
                        category,
                        friendly_name,
                        reason: "browser_site_non_music_default",
                        suggest_allowlist: false,
                    };
                }

                GuardDecision {
                    allowed: false,
                    category,
                    friendly_name,
                    reason: "browser_site_approval_required",
                    suggest_allowlist: true,
                }
            }
            MediaSourceCategory::Other => {
                if is_explicitly_allowed {
                    GuardDecision {
                        allowed: true,
                        category,
                        friendly_name,
                        reason: "explicitly_allowed",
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
    fn browser_is_fail_closed_per_website() {
        // Unidentified browser site -> blocked silently, even if album is present
        let d_unidentified = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "A Night at the Opera",
            true,
            &["chrome.exe"],
            None,
            &[] as &[&str],
            &[] as &[&str],
        );
        assert!(!d_unidentified.allowed);
        assert_eq!(d_unidentified.reason, "browser_site_unidentified");
        assert!(!d_unidentified.suggest_allowlist);

        // Default-blocked non-music site (Facebook / YouTube) -> blocked silently
        let d_fb = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Funny Reel",
            "Creator",
            "",
            true,
            &[] as &[&str],
            Some("facebook.com"),
            &[] as &[&str],
            &[] as &[&str],
        );
        assert!(!d_fb.allowed);
        assert_eq!(d_fb.reason, "browser_site_non_music_default");
        assert!(!d_fb.suggest_allowlist);

        // Known music site not yet allowed -> blocked with suggest_allowlist = true
        let d_ytm_pending = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "A Night at the Opera",
            false,
            &[] as &[&str],
            Some("music.youtube.com"),
            &[] as &[&str],
            &[] as &[&str],
        );
        assert!(!d_ytm_pending.allowed);
        assert_eq!(d_ytm_pending.reason, "browser_site_approval_required");
        assert!(d_ytm_pending.suggest_allowlist);

        // Explicitly allowed site with browser_tracking_enabled = false -> blocked
        let d_ytm_disabled = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "A Night at the Opera",
            false,
            &[] as &[&str],
            Some("music.youtube.com"),
            &["music.youtube.com"],
            &[] as &[&str],
        );
        assert!(!d_ytm_disabled.allowed);
        assert_eq!(d_ytm_disabled.reason, "browser_tracking_disabled");
        assert!(!d_ytm_disabled.suggest_allowlist);

        // Explicitly allowed site with browser_tracking_enabled = true -> allowed
        let d_ytm_allowed = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "A Night at the Opera",
            true,
            &[] as &[&str],
            Some("music.youtube.com"),
            &["music.youtube.com"],
            &[] as &[&str],
        );
        assert!(d_ytm_allowed.allowed);
        assert_eq!(d_ytm_allowed.reason, "browser_site_allowed");

        // Explicitly blocked site -> blocked silently
        let d_sc_blocked = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Song",
            "Artist",
            "",
            true,
            &[] as &[&str],
            Some("soundcloud.com"),
            &[] as &[&str],
            &["soundcloud.com"],
        );
        assert!(!d_sc_blocked.allowed);
        assert_eq!(d_sc_blocked.reason, "browser_site_blocked");
        assert!(!d_sc_blocked.suggest_allowlist);

        // youtube.com allowed still enforces strict music filter
        let d_yt_podcast = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Joe Rogan #1999",
            "JRE",
            "",
            true,
            &[] as &[&str],
            Some("youtube.com"),
            &["youtube.com"],
            &[] as &[&str],
        );
        assert!(!d_yt_podcast.allowed);
        assert_eq!(d_yt_podcast.reason, "browser_strict_filter_rejected");

        let d_yt_music = BrowserMediaGuard::evaluate_with_site(
            "chrome.exe",
            "Bohemian Rhapsody",
            "Queen",
            "",
            true,
            &[] as &[&str],
            Some("youtube.com"),
            &["youtube.com"],
            &[] as &[&str],
        );
        assert!(d_yt_music.allowed);
    }

    #[test]
    fn other_app_requires_explicit_allowlist_even_with_full_metadata() {
        let d1 = BrowserMediaGuard::evaluate(
            "SomeRandomVideoPlayer.exe",
            "Song",
            "Artist",
            "Album",
            false,
            &[] as &[&str],
        );
        assert!(!d1.allowed);
        assert_eq!(d1.reason, "other_not_allowed");
        assert!(d1.suggest_allowlist);

        let d2 = BrowserMediaGuard::evaluate(
            "SomeRandomVideoPlayer.exe",
            "Song",
            "Artist",
            "Album",
            false,
            &["SomeRandomVideoPlayer.exe"],
        );
        assert!(d2.allowed);
        assert_eq!(d2.reason, "explicitly_allowed");
    }

    #[test]
    fn gecko_hex_aumid_classifies_as_browser() {
        assert!(BrowserMediaGuard::is_gecko_hex_aumid("E7CF176E110C211B"));
        assert!(BrowserMediaGuard::is_gecko_hex_aumid("308046B0AF4A39CB"));
        assert!(!BrowserMediaGuard::is_gecko_hex_aumid("Spotify.exe"));

        let (cat, name) = BrowserMediaGuard::classify_source("E7CF176E110C211B");
        assert_eq!(cat, MediaSourceCategory::Browser);
        assert_eq!(name, "Firefox / Zen");
    }
}
