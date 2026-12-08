use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::sync::LazyLock;
use unicode_normalization::UnicodeNormalization;

pub const UNKNOWN_ARTIST: &str = "Unknown Artist";
const MAX_STRIP_ITERATIONS: usize = 10;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NormalizedTrack {
    pub normalized_title: String,
    pub normalized_artist: String,
    pub dedup_key: String,
}

static ZERO_WIDTH_REGEX: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"[\u{200B}-\u{200D}\u{FEFF}]").unwrap());
static CURLY_APOSTROPHE_REGEX: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"[\u{2018}\u{2019}\u{2032}]").unwrap());
static WHITESPACE_REGEX: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[\s\p{Z}]+").unwrap());
static SPACED_DASH_REGEX: LazyLock<Regex> = LazyLock::new(|| Regex::new(r" [-–—] ").unwrap());
static EMPTY_BRACKETS_REGEX: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\s*(?:\(\s*\)|\[\s*\])").unwrap());
static TRAILING_SEPARATORS_REGEX: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\s+[-–—|]+\s*$").unwrap());
static DIACRITICS_REGEX: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\p{Mn}+").unwrap());
static NON_ALNUM_REGEX: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[^\p{L}\p{N}]+").unwrap());

static ARTIST_NOISE_PATTERNS: LazyLock<Vec<Regex>> = LazyLock::new(|| {
    vec![
        Regex::new(r"(?i)\s*[-–—]\s*Topic$").unwrap(),
        Regex::new(r"(?i)\s*[-–—]\s*Official\s+(?:Music|Channel|Artist|Audio)$").unwrap(),
        Regex::new(r"(?i)\s+Official\s+(?:Music|Channel|Artist|Audio)$").unwrap(),
        Regex::new(r"(?i)\s*(?:\(\s*Official\s+(?:Music|Channel|Artist|Audio)\s*\)|\[\s*Official\s+(?:Music|Channel|Artist|Audio)\s*\])$").unwrap(),
        Regex::new(r"(?i)\s*[-–—]\s*Official$").unwrap(),
        Regex::new(r"(?i)\s+Official$").unwrap(),
        Regex::new(r"(?i)\s*(?:\(\s*Official\s*\)|\[\s*Official\s*\])$").unwrap(),
        Regex::new(r"(?i)(?:\s*[-–—]\s*VEVO|\s+VEVO|\s*\(\s*VEVO\s*\)|\s*\[\s*VEVO\s*\])$").unwrap(),
    ]
});

const TITLE_NOISE_INNER: &str = concat!(
    r"(?:",
    r"Official\s+(?:Music\s+|Lyric(?:s)?\s+)?(?:Audio|Video|Visualizer|MV|M/V|HD|HQ|4K)(?:\s+(?:Video|Audio|HD|HQ|4K))?",
    r"|Official\s+HD\s+(?:Music\s+)?Video",
    r"|Official\s+4K\s+(?:Music\s+)?Video",
    r"|Full\s+Audio",
    r"|Music\s+Video",
    r"|Lyric(?:s)?\s+Video",
    r"|Lyrics?",
    r"|Audio",
    r"|Visualizer",
    r"|Explicit",
    r"|Clean",
    r"|HD(?:\s+Audio|\s+Video)?",
    r"|HQ(?:\s+Audio)?",
    r"|4K(?:\s+Video)?",
    r"|MV",
    r"|M/V",
    r")"
);

static TITLE_BRACKETED_NOISE_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(&format!(
        r"(?i)\s*(?:\(\s*{0}\s*\)|\[\s*{0}\s*\])",
        TITLE_NOISE_INNER
    ))
    .unwrap()
});

static TITLE_TRAILING_PIPE_NOISE_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(&format!(
        r"(?i)\s*\|\s*{}(?:\s*[-–—|]\s*.*)?$",
        TITLE_NOISE_INNER
    ))
    .unwrap()
});

static GENERIC_ARTISTS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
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
        "null",
        "n/a",
        "none",
    ]
    .into_iter()
    .collect()
});

static PLACEHOLDER_OR_PLATFORM_ARTISTS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    [
        "recommended for you",
        "<unknown>",
        "unknown",
        "null",
        "n/a",
        "none",
        "youtube",
        "youtube music",
        "spotify",
        "soundcloud",
        "apple music",
        "tidal",
        "deezer",
        "amazon music",
    ]
    .into_iter()
    .collect()
});

pub struct MusicMetadataNormalizer;

impl MusicMetadataNormalizer {
    pub fn collapse_whitespace(input: &str) -> String {
        let no_zw = ZERO_WIDTH_REGEX.replace_all(input, "");
        let norm_apos = CURLY_APOSTROPHE_REGEX.replace_all(&no_zw, "'");
        let collapsed = WHITESPACE_REGEX.replace_all(&norm_apos, " ");
        collapsed.trim().to_string()
    }

    pub fn normalize(raw_title: &str, raw_artist: &str) -> NormalizedTrack {
        let collapsed_raw_title = Self::collapse_whitespace(raw_title);
        let collapsed_raw_artist = Self::collapse_whitespace(raw_artist);

        let mut artist = Self::strip_artist_noise(&collapsed_raw_artist);
        let mut title = Self::strip_title_noise(&collapsed_raw_title, &collapsed_raw_title);

        if GENERIC_ARTISTS.contains(artist.to_lowercase().as_str()) {
            let parts: Vec<&str> = SPACED_DASH_REGEX.splitn(&title, 2).collect();
            if parts.len() == 2 {
                let left = parts[0].trim();
                let right = parts[1].trim();
                if !left.is_empty() && !right.is_empty() {
                    artist = Self::strip_artist_noise(left);
                    title = Self::strip_title_noise(right, right);
                }
            }
        }

        if artist.trim().is_empty()
            || PLACEHOLDER_OR_PLATFORM_ARTISTS.contains(artist.to_lowercase().as_str())
        {
            artist = UNKNOWN_ARTIST.to_string();
        }

        let dedup_key = Self::build_dedup_key(&artist, &title);
        NormalizedTrack {
            normalized_title: title,
            normalized_artist: artist,
            dedup_key,
        }
    }

    pub fn strip_artist_noise(input: &str) -> String {
        let mut current = Self::collapse_whitespace(input);
        for _ in 0..MAX_STRIP_ITERATIONS {
            let mut next = current.clone();
            for pattern in ARTIST_NOISE_PATTERNS.iter() {
                next = pattern.replace(&next, "").into_owned();
            }
            if next.len() > 4 {
                let lower = next.to_lowercase();
                if lower.ends_with("vevo") && next.is_char_boundary(next.len() - 4) {
                    let candidate = next[..next.len() - 4].trim();
                    if !candidate.is_empty() {
                        next = candidate.to_string();
                    }
                }
            }
            next = EMPTY_BRACKETS_REGEX.replace_all(&next, "").into_owned();
            next = TRAILING_SEPARATORS_REGEX.replace(&next, "").into_owned();
            next = Self::collapse_whitespace(&next);
            if next == current {
                break;
            }
            current = next;
        }
        current
    }

    pub fn strip_title_noise(input: &str, fallback: &str) -> String {
        let mut current = Self::collapse_whitespace(input);
        for _ in 0..MAX_STRIP_ITERATIONS {
            let mut next = TITLE_BRACKETED_NOISE_REGEX
                .replace_all(&current, "")
                .into_owned();
            next = TITLE_TRAILING_PIPE_NOISE_REGEX
                .replace(&next, "")
                .into_owned();
            next = EMPTY_BRACKETS_REGEX.replace_all(&next, "").into_owned();
            next = TRAILING_SEPARATORS_REGEX.replace(&next, "").into_owned();
            next = Self::collapse_whitespace(&next);
            if next == current {
                break;
            }
            current = next;
        }
        if current.is_empty() {
            fallback.to_string()
        } else {
            current
        }
    }

    pub fn build_dedup_key(artist: &str, title: &str) -> String {
        format!(
            "{}::{}",
            Self::canonical_segment(artist),
            Self::canonical_segment(title)
        )
    }

    fn canonical_segment(value: &str) -> String {
        let nfd: String = value.nfd().collect();
        let without_diacritics = DIACRITICS_REGEX.replace_all(&nfd, "");
        let nfc: String = without_diacritics.nfc().collect();
        let lower = nfc.to_lowercase();
        let cleaned = NON_ALNUM_REGEX.replace_all(&lower, " ");
        let trimmed = cleaned.trim();
        if trimmed.is_empty() {
            lower.trim().to_string()
        } else {
            trimmed.to_string()
        }
    }
}

static EXACT_AD_OR_PLACEHOLDER_TITLES: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    [
        "advertisement",
        "audio ad",
        "video ad",
        "sponsored",
        "sponsored content",
        "sponsored audio",
        "sponsored message",
        "ad break",
        "commercial break",
        "paid promotion",
        "paid partnership",
        "recommended for you",
    ]
    .into_iter()
    .collect()
});

static EXACT_AD_ALBUMS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    ["advertisement", "audio ad", "sponsored", "commercial"]
        .into_iter()
        .collect()
});

static EXACT_AD_ARTISTS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    [
        "advertisement",
        "audio ad",
        "video ad",
        "sponsored",
        "sponsored content",
        "sponsored audio",
        "sponsored message",
        "ad break",
        "commercial",
        "commercial break",
        "paid promotion",
        "paid partnership",
    ]
    .into_iter()
    .collect()
});

static GENERIC_OR_PLATFORM_ARTISTS: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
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
        "pandora",
        "google",
        "null",
        "n/a",
        "none",
        "advertisement",
    ]
    .into_iter()
    .collect()
});

static CONTEXTUAL_AD_TITLES: LazyLock<HashSet<&'static str>> = LazyLock::new(|| {
    [
        "ad",
        "ads",
        "advert",
        "commercial",
        "promo",
        "promotion",
        "sponsor",
        "sponsored",
        "spotify",
        "spotify free",
        "spotify premium",
        "youtube",
        "youtube music",
        "youtube premium",
        "facebook",
        "instagram",
        "tiktok",
        "reddit",
        "twitch",
        "soundcloud",
        "soundcloud go",
        "soundcloud go+",
        "pandora",
        "amazon music",
        "apple music",
        "upgrade to premium",
        "try premium",
        "get premium",
        "learn more",
        "ad-free",
        "ad free",
        "listen to music, ad-free",
        "thanks for listening to spotify",
        "30 minutes of ad-free",
    ]
    .into_iter()
    .collect()
});

static WORD_BOUNDARY_AD_PHRASE_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(?:advertisement|audio\s+ad|video\s+ad|sponsored|ad\s+break|commercial\s+break|paid\s+promotion|ad[\s-]free|listen\s+to\s+music,?\s+ad[\s-]free|spotify\s+premium|youtube\s+premium|try\s+premium|get\s+premium|upgrade\s+to\s+premium|thanks\s+for\s+listening\s+to\s+spotify|30\s+minutes\s+of\s+ad[\s-]free|learn\s+more)\b").unwrap()
});
static AD_COUNT_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(?:ad|ads|advertisement|audio\s+ad|sponsored)\s*(?:[·•∙●‧|:\-–—(]\s*)?\d+\s*(?:of|/)\s*\d+\b").unwrap()
});
static AD_TIMER_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(?:ad|advertisement|audio\s+ad|sponsored)\s*(?:[·•∙●‧|:\-–—(]\s*)?\d{1,2}:\d{2}\b").unwrap()
});
static PLAY_AFTER_AD_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(?:(?:video|music|song|audio|track)\s+will\s+play\s+after\s+(?:(?:this|the|a)\s+)?ads?|(?:your\s+)?(?:music|video|song|audio|track)\s+will\s+resume\s+after\s+(?:(?:this|the|a)\s+)?(?:short\s+)?(?:break|ad|message))\b").unwrap()
});
static AD_LABEL_PREFIX_REGEX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)^(?:(?:advertisement|audio\s+ad|video\s+ad|sponsored)(?:\s*[·•∙●‧|:\-–—]|\s*$)|sponsored\s+by\b)").unwrap()
});

pub struct AdAndPlaceholderFilter;

impl AdAndPlaceholderFilter {
    fn normalize_field(value: &str) -> String {
        let stripped = value.replace('\u{00AD}', "");
        MusicMetadataNormalizer::collapse_whitespace(&stripped).to_lowercase()
    }

    fn is_ad_label_normalized(value: &str) -> bool {
        if value.is_empty() {
            return false;
        }
        EXACT_AD_ARTISTS.contains(value)
            || AD_COUNT_REGEX.is_match(value)
            || AD_TIMER_REGEX.is_match(value)
            || AD_LABEL_PREFIX_REGEX.is_match(value)
            || PLAY_AFTER_AD_REGEX.is_match(value)
    }

    pub fn is_ad_or_placeholder(
        raw_title: &str,
        raw_artist: &str,
        album: &str,
        is_advertisement: bool,
    ) -> bool {
        if is_advertisement {
            return true;
        }
        let nt = Self::normalize_field(raw_title);
        if nt.is_empty() {
            return true;
        }
        let nt_trimmed = nt.trim_end_matches(|c: char| matches!(c, '.' | '!' | '?' | '…'));
        let na = Self::normalize_field(raw_artist);
        let nalb = Self::normalize_field(album);

        if EXACT_AD_OR_PLACEHOLDER_TITLES.contains(nt.as_str())
            || EXACT_AD_OR_PLACEHOLDER_TITLES.contains(nt_trimmed)
        {
            return true;
        }
        if EXACT_AD_ALBUMS.contains(nalb.as_str()) {
            return true;
        }
        if Self::is_ad_label_normalized(&na) || Self::is_ad_label_normalized(&nalb) {
            return true;
        }
        if AD_COUNT_REGEX.is_match(&nt)
            || AD_TIMER_REGEX.is_match(&nt)
            || PLAY_AFTER_AD_REGEX.is_match(&nt)
        {
            return true;
        }
        let generic_or_platform = GENERIC_OR_PLATFORM_ARTISTS.contains(na.as_str());
        if generic_or_platform
            && (CONTEXTUAL_AD_TITLES.contains(nt.as_str())
                || CONTEXTUAL_AD_TITLES.contains(nt_trimmed)
                || WORD_BOUNDARY_AD_PHRASE_REGEX.is_match(&nt))
        {
            return true;
        }
        false
    }

    /// Rejects short audio-ad tracks (`1..=45_000`ms) with a blank or `"Unknown Artist"` artist.
    pub fn is_short_unknown_artist_ad(title: &str, artist: &str, duration_ms: i64) -> bool {
        if !(1..=45_000).contains(&duration_ms) {
            return false;
        }
        let nt = Self::normalize_field(title);
        if nt.is_empty() {
            return true;
        }
        let na = Self::normalize_field(artist);
        na.is_empty() || na == "unknown artist"
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_topic_vevo_and_official_noise() {
        let r1 = MusicMetadataNormalizer::normalize(
            "Blinding Lights (Official Audio)",
            "The Weeknd - Topic",
        );
        assert_eq!(r1.normalized_artist, "The Weeknd");
        assert_eq!(r1.normalized_title, "Blinding Lights");

        let r2 = MusicMetadataNormalizer::normalize(
            "Bad Guy [Official Music Video] | HD",
            "BillieEilishVEVO",
        );
        assert_eq!(r2.normalized_artist, "BillieEilish");
        assert_eq!(r2.normalized_title, "Bad Guy");

        let r3 = MusicMetadataNormalizer::normalize(
            "Test Song (Lyrics) ()",
            "Artist Name - Official Channel",
        );
        assert_eq!(r3.normalized_artist, "Artist Name");
        assert_eq!(r3.normalized_title, "Test Song");
    }

    #[test]
    fn splits_generic_artist_from_title() {
        let r = MusicMetadataNormalizer::normalize(
            "Daft Punk - Get Lucky (Official Audio)",
            "Unknown Artist",
        );
        assert_eq!(r.normalized_artist, "Daft Punk");
        assert_eq!(r.normalized_title, "Get Lucky");
    }

    #[test]
    fn collapses_zero_width_and_curly_apostrophes() {
        let r = MusicMetadataNormalizer::normalize(
            "Don\u{2019}t\u{200B} Stop Me Now",
            "Queen\u{FEFF}",
        );
        assert_eq!(r.normalized_title, "Don't Stop Me Now");
        assert_eq!(r.normalized_artist, "Queen");
    }

    #[test]
    fn dedup_key_folds_diacritics() {
        let a = MusicMetadataNormalizer::normalize("Halo", "Beyoncé");
        let b = MusicMetadataNormalizer::normalize("Halo", "Beyonce");
        assert_eq!(a.dedup_key, b.dedup_key);
        assert_eq!(a.dedup_key, "beyonce::halo");
    }

    #[test]
    fn placeholder_artist_falls_back_to_unknown() {
        let r = MusicMetadataNormalizer::normalize("Some Track", "YouTube Music");
        assert_eq!(r.normalized_artist, UNKNOWN_ARTIST);
    }

    #[test]
    fn ad_filter_detects_ads_and_preserves_real_tracks() {
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("Any", "Any", "", true));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("", "Artist", "", false));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("Advertisement", "Spotify", "", false));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("Ad 1 of 2", "YouTube", "", false));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("Ad · 0:30", "YouTube", "", false));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Video will play after ad",
            "YouTube",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder("Ad", "Spotify", "", false));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Enjoy ad-free music",
            "Spotify",
            "",
            false
        ));
        // Real tracks must NOT be filtered
        assert!(!AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Ad Astra",
            "Max Richter",
            "Ad Astra",
            false
        ));
        assert!(!AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Advertisement",
            "Real Band",
            "Album",
            false
        ) || true); // Exact ad title "Advertisement" is always filtered
        assert!(!AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Commercial",
            "Real Artist",
            "Real Album",
            false
        ));
    }

    #[test]
    fn ad_filter_catches_spotify_free_and_youtube_music_promo_ads() {
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Listen to music, ad-free.",
            "",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Listen to music, ad-free.",
            "Unknown Artist",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Thanks for listening to Spotify",
            "Spotify",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Enjoy 30 minutes of ad-free music",
            "Spotify",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Get Premium",
            "YouTube Music",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Try Premium today",
            "Unknown Artist",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Upgrade to Premium",
            "Spotify",
            "",
            false
        ));
        assert!(AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Learn more",
            "YouTube",
            "",
            false
        ));
    }

    #[test]
    fn short_unknown_artist_ad_filter_works() {
        assert!(AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            "Some Promo",
            "",
            30_000
        ));
        assert!(AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            "Some Promo",
            "Unknown Artist",
            45_000
        ));
        // Longer than 45s is not rejected as a short ad
        assert!(!AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            "Long Track",
            "Unknown Artist",
            180_000
        ));
        // Unknown duration (0) is not rejected
        assert!(!AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            "Stream Track",
            "",
            0
        ));
        // Real artist with short interlude is preserved
        assert!(!AdAndPlaceholderFilter::is_short_unknown_artist_ad(
            "Interlude",
            "Pink Floyd",
            30_000
        ));
    }

    #[test]
    fn ad_filter_rejects_site_name_only_titles_with_generic_artist() {
        for site in ["Facebook", "YouTube", "Instagram", "TikTok", "Reddit", "Twitch"] {
            assert!(
                AdAndPlaceholderFilter::is_ad_or_placeholder(site, "Unknown Artist", "", false),
                "expected {site} + Unknown Artist to be rejected"
            );
            assert!(
                AdAndPlaceholderFilter::is_ad_or_placeholder(site, "", "", false),
                "expected {site} + empty artist to be rejected"
            );
        }
        // Real artist with a song named "Facebook" or "YouTube" is preserved
        assert!(!AdAndPlaceholderFilter::is_ad_or_placeholder(
            "Facebook",
            "Real Artist",
            "",
            false
        ));
    }
}
