pub mod controller;
pub mod win_browser_site;
pub mod win_smtc;

use crate::domain::session_engine::PlaybackStatus;
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;

pub use controller::{
    DetectedDesktopSession, SuggestedDesktopApp, TrackingController, TrackingSnapshot,
};

pub const MAX_THUMBNAIL_BYTES: usize = 2 * 1024 * 1024;
pub const POSITION_TOLERANCE_MS: i64 = 250;

pub fn short_sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    digest[..8].iter().map(|b| format!("{b:02x}")).collect()
}

pub fn derive_session_id(aumid: &str) -> String {
    format!(
        "smtc_{}",
        short_sha256_hex(aumid.trim().to_ascii_lowercase().as_bytes())
    )
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SessionSnapshot {
    pub session_id: String,
    pub aumid: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: Option<String>,
    pub track_number: Option<i32>,
    pub album_track_count: Option<i32>,
    pub playback_status: PlaybackStatus,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub playback_speed: f32,
    pub thumbnail_hash: Option<String>,
    pub artwork_path: Option<String>,
    pub last_position_update_ms: i64,
    #[serde(default)]
    pub playback_type: Option<String>,
    #[serde(default)]
    pub browser_site_domain: Option<String>,
    #[serde(default)]
    pub browser_site_name: Option<String>,
}

#[derive(Debug, Clone)]
pub enum MediaBridgeEvent {
    SessionUpdated(SessionSnapshot),
    SessionRemoved { session_id: String, aumid: String },
    BridgeStatus(String),
}

#[derive(Debug, Clone)]
pub enum MediaCommand {
    TogglePlayPause(Option<String>),
    SkipNext(Option<String>),
    SkipPrevious(Option<String>),
    Shutdown,
}

#[derive(Default)]
pub struct ThumbnailCache {
    hashes_by_session: HashMap<String, String>,
}

impl ThumbnailCache {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn prepare_thumbnail(
        &mut self,
        session_id: &str,
        raw_bytes: Option<&[u8]>,
    ) -> (Option<String>, Option<String>) {
        let Some(bytes) = raw_bytes else {
            self.hashes_by_session.remove(session_id);
            return (None, None);
        };
        if bytes.is_empty() || bytes.len() > MAX_THUMBNAIL_BYTES {
            return (None, None);
        }
        let hash = short_sha256_hex(bytes);
        if self
            .hashes_by_session
            .get(session_id)
            .map(|h| h == &hash)
            .unwrap_or(false)
        {
            return (Some(hash), None);
        }
        self.hashes_by_session
            .insert(session_id.to_string(), hash.clone());
        (Some(hash), Some(BASE64_STANDARD.encode(bytes)))
    }

    pub fn remove_session(&mut self, session_id: &str) {
        self.hashes_by_session.remove(session_id);
    }
}

#[derive(Default)]
pub struct SessionDeduplicator {
    last_by_session: HashMap<String, SessionSnapshot>,
}

impl SessionDeduplicator {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn should_emit(&mut self, snapshot: &SessionSnapshot) -> bool {
        if let Some(prev) = self.last_by_session.get(&snapshot.session_id) {
            let same = prev.aumid == snapshot.aumid
                && prev.title == snapshot.title
                && prev.artist == snapshot.artist
                && prev.album == snapshot.album
                && prev.album_artist == snapshot.album_artist
                && prev.playback_status == snapshot.playback_status
                && prev.duration_ms == snapshot.duration_ms
                && prev.thumbnail_hash == snapshot.thumbnail_hash
                && prev.browser_site_domain == snapshot.browser_site_domain
                && (prev.playback_speed - snapshot.playback_speed).abs() < f32::EPSILON
                && (prev.position_ms - snapshot.position_ms).abs() <= POSITION_TOLERANCE_MS;
            if same {
                return false;
            }
        }
        self.last_by_session
            .insert(snapshot.session_id.clone(), snapshot.clone());
        true
    }

    pub fn remove_session(&mut self, session_id: &str) -> bool {
        self.last_by_session.remove(session_id).is_some()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_snap(pos_ms: i64) -> SessionSnapshot {
        SessionSnapshot {
            session_id: derive_session_id("Spotify.exe"),
            aumid: "Spotify.exe".into(),
            title: "Song".into(),
            artist: "Artist".into(),
            album: "Album".into(),
            album_artist: None,
            track_number: None,
            album_track_count: None,
            playback_status: PlaybackStatus::Playing,
            position_ms: pos_ms,
            duration_ms: 180_000,
            playback_speed: 1.0,
            thumbnail_hash: Some("abcdef0123456789".into()),
            artwork_path: None,
            last_position_update_ms: 1000,
            playback_type: None,
            browser_site_domain: None,
            browser_site_name: None,
        }
    }

    #[test]
    fn session_deduplicator_respects_250ms_tolerance() {
        let mut dedup = SessionDeduplicator::new();
        assert!(dedup.should_emit(&sample_snap(10_000)));
        assert!(!dedup.should_emit(&sample_snap(10_200))); // within 250ms
        assert!(dedup.should_emit(&sample_snap(10_300))); // > 250ms
        assert!(dedup.remove_session(&derive_session_id("Spotify.exe")));
    }

    #[test]
    fn thumbnail_cache_dedups_and_enforces_2mib_limit() {
        let mut cache = ThumbnailCache::new();
        let data = b"fake-jpeg-bytes";
        let (h1, b1) = cache.prepare_thumbnail("s1", Some(data));
        assert!(h1.is_some());
        assert!(b1.is_some());

        // Same bytes -> returns hash, no base64
        let (h2, b2) = cache.prepare_thumbnail("s1", Some(data));
        assert_eq!(h1, h2);
        assert!(b2.is_none());

        // Oversized -> rejected
        let huge = vec![0u8; MAX_THUMBNAIL_BYTES + 1];
        let (h3, b3) = cache.prepare_thumbnail("s1", Some(&huge));
        assert!(h3.is_none());
        assert!(b3.is_none());
    }
}
