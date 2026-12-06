#![cfg_attr(not(windows), allow(dead_code))]

use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::io::Write;
use std::time::{SystemTime, UNIX_EPOCH};

/// Current NDJSON bridge protocol version.
pub const PROTOCOL_VERSION: u32 = 1;

/// Maximum raw thumbnail size (512 KiB) allowed to be base64-encoded over stdio.
pub const MAX_THUMBNAIL_BYTES: usize = 512 * 1024;

/// Position delta tolerance (in ms) used when deduplicating otherwise identical snapshots.
pub const POSITION_TOLERANCE_MS: i64 = 250;

/// NDJSON events emitted one JSON line per event to `stdout`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum BridgeEvent {
    Ready {
        protocol_version: u32,
        platform: String,
    },
    SessionUpdated(SessionSnapshot),
    SessionRemoved {
        session_id: String,
        aumid: String,
        timestamp_ms: i64,
    },
    Heartbeat {
        timestamp_ms: i64,
    },
    Error {
        message: String,
        recoverable: bool,
    },
}

/// NDJSON commands received one JSON line per command from `stdin`.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
pub enum BridgeCommand {
    TogglePlayPause {
        #[serde(default)]
        session_id: Option<String>,
    },
}

/// Snapshot of a single Windows GSMTC media session.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SessionSnapshot {
    pub session_id: String,
    pub aumid: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub album_artist: Option<String>,
    pub playback_status: String,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub playback_speed: f32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thumbnail_hash: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thumbnail_base64: Option<String>,
    pub timestamp_ms: i64,
}

/// Derives a stable, deterministic session ID from a Windows SourceAppUserModelId (AUMID).
pub fn derive_session_id(aumid: &str) -> String {
    let normalized = aumid.trim().to_ascii_lowercase();
    format!("smtc_{}", short_sha256_hex(normalized.as_bytes()))
}

/// Computes a short (16-character lowercase hex) SHA-256 digest of arbitrary bytes.
pub fn short_sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(16);
    for byte in &digest[..8] {
        use std::fmt::Write as _;
        let _ = write!(&mut out, "{:02x}", byte);
    }
    out
}

/// Returns the current wall-clock timestamp in Unix epoch milliseconds.
pub fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// Serializes a single `BridgeEvent` as an NDJSON line and flushes the writer.
pub fn emit_event<W: Write>(writer: &mut W, event: &BridgeEvent) -> std::io::Result<()> {
    serde_json::to_writer(&mut *writer, event)
        .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
    writer.write_all(b"\n")?;
    writer.flush()
}

/// Content-hash cache for per-session cover art thumbnails.
///
/// Ensures `thumbnail_base64` is only emitted when artwork bytes actually change for a session,
/// and enforces [`MAX_THUMBNAIL_BYTES`] so oversized images never bloat stdio.
#[derive(Debug, Default)]
pub struct ThumbnailCache {
    last_hashes: HashMap<String, String>,
}

impl ThumbnailCache {
    pub fn new() -> Self {
        Self::default()
    }

    /// Prepares `(thumbnail_hash, thumbnail_base64)` for a session.
    ///
    /// - Returns `(None, None)` when `raw_bytes` is `None`, empty, or exceeds [`MAX_THUMBNAIL_BYTES`].
    /// - Returns `(Some(hash), None)` when the hash matches the last emitted hash for `session_id`.
    /// - Returns `(Some(hash), Some(base64))` on first emit or when artwork content changes.
    pub fn prepare_thumbnail(
        &mut self,
        session_id: &str,
        raw_bytes: Option<&[u8]>,
    ) -> (Option<String>, Option<String>) {
        let Some(bytes) = raw_bytes else {
            self.last_hashes.remove(session_id);
            return (None, None);
        };

        if bytes.is_empty() || bytes.len() > MAX_THUMBNAIL_BYTES {
            return (None, None);
        }

        let hash = short_sha256_hex(bytes);
        if self
            .last_hashes
            .get(session_id)
            .is_some_and(|prev| prev == &hash)
        {
            return (Some(hash), None);
        }

        self.last_hashes.insert(session_id.to_string(), hash.clone());
        let encoded = BASE64_STANDARD.encode(bytes);
        (Some(hash), Some(encoded))
    }

    /// Clears cached thumbnail hash for a removed session.
    pub fn remove_session(&mut self, session_id: &str) {
        self.last_hashes.remove(session_id);
    }
}

/// Deduplicates consecutive identical `SessionSnapshot` emissions per session.
///
/// Ignores `timestamp_ms` and small timeline jitter within [`POSITION_TOLERANCE_MS`] when
/// metadata, playback status, speed, duration, and thumbnail hash are unchanged.
#[derive(Debug, Default)]
pub struct SessionDeduplicator {
    last_snapshots: HashMap<String, SessionSnapshot>,
}

impl SessionDeduplicator {
    pub fn new() -> Self {
        Self::default()
    }

    /// Returns `true` if `snapshot` represents a meaningful change and should be emitted.
    pub fn should_emit(&mut self, snapshot: &SessionSnapshot) -> bool {
        if let Some(prev) = self.last_snapshots.get(&snapshot.session_id) {
            let same_metadata = prev.aumid == snapshot.aumid
                && prev.title == snapshot.title
                && prev.artist == snapshot.artist
                && prev.album == snapshot.album
                && prev.album_artist == snapshot.album_artist
                && prev.playback_status == snapshot.playback_status
                && prev.duration_ms == snapshot.duration_ms
                && prev.thumbnail_hash == snapshot.thumbnail_hash
                && (prev.playback_speed - snapshot.playback_speed).abs() < f32::EPSILON;

            let position_delta = (prev.position_ms - snapshot.position_ms).abs();
            if same_metadata && position_delta <= POSITION_TOLERANCE_MS {
                return false;
            }
        }

        self.last_snapshots
            .insert(snapshot.session_id.clone(), snapshot.clone());
        true
    }

    /// Removes tracked state for a session that disappeared.
    pub fn remove_session(&mut self, session_id: &str) -> bool {
        self.last_snapshots.remove(session_id).is_some()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::Value;

    fn sample_snapshot() -> SessionSnapshot {
        SessionSnapshot {
            session_id: derive_session_id("SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify"),
            aumid: "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify".to_string(),
            title: "Midnight City".to_string(),
            artist: "M83".to_string(),
            album: "Hurry Up, We're Dreaming".to_string(),
            album_artist: Some("M83".to_string()),
            playback_status: "PLAYING".to_string(),
            position_ms: 42_000,
            duration_ms: 243_000,
            playback_speed: 1.0,
            thumbnail_hash: Some("0123456789abcdef".to_string()),
            thumbnail_base64: Some("AQID".to_string()),
            timestamp_ms: 1_700_000_000_000,
        }
    }

    #[test]
    fn ready_event_serializes_with_expected_tag_and_fields() {
        let event = BridgeEvent::Ready {
            protocol_version: PROTOCOL_VERSION,
            platform: "windows".to_string(),
        };
        let mut buf = Vec::new();
        emit_event(&mut buf, &event).unwrap();
        let line = String::from_utf8(buf).unwrap();
        assert!(line.ends_with('\n'));
        assert_eq!(line.matches('\n').count(), 1);

        let parsed: Value = serde_json::from_str(line.trim()).unwrap();
        assert_eq!(parsed["type"], "ready");
        assert_eq!(parsed["protocol_version"], 1);
        assert_eq!(parsed["platform"], "windows");
    }

    #[test]
    fn session_updated_serializes_flat_ndjson_with_exact_field_names() {
        let snap = sample_snapshot();
        let event = BridgeEvent::SessionUpdated(snap.clone());
        let json_str = serde_json::to_string(&event).unwrap();
        let parsed: Value = serde_json::from_str(&json_str).unwrap();

        assert_eq!(parsed["type"], "session_updated");
        assert_eq!(parsed["session_id"], snap.session_id);
        assert_eq!(parsed["aumid"], snap.aumid);
        assert_eq!(parsed["title"], "Midnight City");
        assert_eq!(parsed["artist"], "M83");
        assert_eq!(parsed["album"], "Hurry Up, We're Dreaming");
        assert_eq!(parsed["album_artist"], "M83");
        assert_eq!(parsed["playback_status"], "PLAYING");
        assert_eq!(parsed["position_ms"], 42_000);
        assert_eq!(parsed["duration_ms"], 243_000);
        assert_eq!(parsed["playback_speed"], 1.0);
        assert_eq!(parsed["thumbnail_hash"], "0123456789abcdef");
        assert_eq!(parsed["thumbnail_base64"], "AQID");
        assert_eq!(parsed["timestamp_ms"], 1_700_000_000_000_i64);

        // Round-trip deserialize check
        let decoded: BridgeEvent = serde_json::from_str(&json_str).unwrap();
        assert_eq!(decoded, event);
    }

    #[test]
    fn session_removed_heartbeat_and_error_serialize_correctly() {
        let removed: Value = serde_json::to_value(BridgeEvent::SessionRemoved {
            session_id: "smtc_abc".to_string(),
            aumid: "Chrome".to_string(),
            timestamp_ms: 1234,
        })
        .unwrap();
        assert_eq!(removed["type"], "session_removed");
        assert_eq!(removed["session_id"], "smtc_abc");
        assert_eq!(removed["aumid"], "Chrome");
        assert_eq!(removed["timestamp_ms"], 1234);

        let hb: Value = serde_json::to_value(BridgeEvent::Heartbeat { timestamp_ms: 5678 }).unwrap();
        assert_eq!(hb["type"], "heartbeat");
        assert_eq!(hb["timestamp_ms"], 5678);

        let err: Value = serde_json::to_value(BridgeEvent::Error {
            message: "COM failure".to_string(),
            recoverable: true,
        })
        .unwrap();
        assert_eq!(err["type"], "error");
        assert_eq!(err["message"], "COM failure");
        assert_eq!(err["recoverable"], true);
    }

    #[test]
    fn thumbnail_cache_hashes_deduplicates_and_enforces_size_cap() {
        let mut cache = ThumbnailCache::new();
        let art_v1 = b"\x89PNG\r\n\x1a\nfake-album-art-v1";
        let art_v2 = b"\x89PNG\r\n\x1a\nfake-album-art-v2";

        // First emit includes both hash and base64
        let (h1, b1) = cache.prepare_thumbnail("sess_1", Some(art_v1));
        assert!(h1.is_some());
        assert_eq!(h1.as_ref().unwrap().len(), 16);
        assert_eq!(b1, Some(BASE64_STANDARD.encode(art_v1)));

        // Second identical emit sends hash only, no base64
        let (h1_again, b1_again) = cache.prepare_thumbnail("sess_1", Some(art_v1));
        assert_eq!(h1_again, h1);
        assert_eq!(b1_again, None);

        // Changed artwork resends new hash and new base64
        let (h2, b2) = cache.prepare_thumbnail("sess_1", Some(art_v2));
        assert!(h2.is_some());
        assert_ne!(h2, h1);
        assert_eq!(b2, Some(BASE64_STANDARD.encode(art_v2)));

        // Oversized (> 512 KB) payload is safely skipped
        let oversized = vec![0xABu8; MAX_THUMBNAIL_BYTES + 1];
        let (h_big, b_big) = cache.prepare_thumbnail("sess_1", Some(&oversized));
        assert_eq!(h_big, None);
        assert_eq!(b_big, None);

        // Exact 512 KB cap is still accepted
        let exact_cap = vec![0xCDu8; MAX_THUMBNAIL_BYTES];
        let (h_cap, b_cap) = cache.prepare_thumbnail("sess_2", Some(&exact_cap));
        assert!(h_cap.is_some());
        assert!(b_cap.is_some());

        // Removing session resets cache so re-emitting sends base64 again
        cache.remove_session("sess_1");
        let (h_reset, b_reset) = cache.prepare_thumbnail("sess_1", Some(art_v2));
        assert_eq!(h_reset, h2);
        assert!(b_reset.is_some());
    }

    #[test]
    fn session_deduplicator_skips_minor_jitter_and_handles_removal() {
        let mut dedup = SessionDeduplicator::new();
        let base = sample_snapshot();

        // First emit always passes
        assert!(dedup.should_emit(&base));

        // Identical snapshot with newer timestamp & position within 250ms is skipped
        let mut jitter = base.clone();
        jitter.timestamp_ms += 500;
        jitter.position_ms += 200;
        jitter.thumbnail_base64 = None;
        assert!(!dedup.should_emit(&jitter));

        // Position jump > 250ms triggers emit
        let mut seeked = base.clone();
        seeked.timestamp_ms += 1000;
        seeked.position_ms += 300;
        assert!(dedup.should_emit(&seeked));

        // Playback status change triggers emit
        let mut paused = seeked.clone();
        paused.playback_status = "PAUSED".to_string();
        assert!(dedup.should_emit(&paused));

        // Track title change triggers emit
        let mut next_track = paused.clone();
        next_track.title = "Wait".to_string();
        assert!(dedup.should_emit(&next_track));

        // Session removal clears state so re-appearing session emits again
        assert!(dedup.remove_session(&base.session_id));
        assert!(!dedup.remove_session(&base.session_id));
        assert!(dedup.should_emit(&next_track));
    }

    #[test]
    fn derive_session_id_is_stable_and_case_insensitive() {
        let a = derive_session_id("SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify");
        let b = derive_session_id("  spotifyab.spotifymusic_zpdnekdrzrea0!spotify  ");
        assert_eq!(a, b);
        assert!(a.starts_with("smtc_"));
    }

    #[test]
    fn bridge_command_deserializes_toggle_play_pause() {
        let with_id: BridgeCommand =
            serde_json::from_str(r#"{"cmd":"toggle_play_pause","session_id":"smtc_1234abcd"}"#)
                .unwrap();
        assert_eq!(
            with_id,
            BridgeCommand::TogglePlayPause {
                session_id: Some("smtc_1234abcd".to_string())
            }
        );

        let without_id: BridgeCommand =
            serde_json::from_str(r#"{"cmd":"toggle_play_pause"}"#).unwrap();
        assert_eq!(
            without_id,
            BridgeCommand::TogglePlayPause { session_id: None }
        );
    }
}
