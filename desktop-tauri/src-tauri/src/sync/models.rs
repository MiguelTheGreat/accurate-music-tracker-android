use crate::db::database::{SyncListenEventPayload as DbSyncListenEventPayload, SyncPeerRecord};
use serde::{Deserialize, Serialize};

pub const PROTOCOL_VERSION: i32 = 1;

fn default_protocol_version() -> i32 {
    PROTOCOL_VERSION
}

fn default_device_type() -> String {
    "PC".to_string()
}

/// Wire-compatible AES-256-GCM encrypted envelope matching Kotlin `EncryptedEnvelope`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EncryptedEnvelope {
    pub iv: String,
    pub ciphertext: String,
}

/// Wire-compatible track metadata payload matching Kotlin `SyncTrackPayload`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncTrackPayload {
    pub dedup_key: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub duration_ms: Option<i64>,
    #[serde(default)]
    pub genre: Option<String>,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub artwork_thumbnail_base64: Option<String>,
}

/// Wire-compatible listen event payload matching Kotlin `SyncListenEventPayload`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncListenEventPayload {
    pub event_uuid: String,
    pub dedup_key: String,
    pub origin_device_id: String,
    pub started_at_epoch: i64,
    pub ended_at_epoch: i64,
    pub actual_listened_ms: i64,
    pub updated_at_epoch: i64,
    #[serde(default)]
    pub is_active_output_device: bool,
    #[serde(default)]
    pub source_app: Option<String>,
    #[serde(default)]
    pub track: Option<SyncTrackPayload>,
}

impl SyncListenEventPayload {
    /// Converts a flat M1 DB event payload into the nested Kotlin wire format.
    pub fn from_db(db_event: DbSyncListenEventPayload) -> Self {
        let album = if db_event.album.trim().is_empty() {
            None
        } else {
            Some(db_event.album)
        };
        let duration_ms = if db_event.duration_ms > 0 {
            Some(db_event.duration_ms)
        } else {
            None
        };
        let source_app = if db_event.source_package.trim().is_empty() {
            None
        } else {
            Some(db_event.source_package)
        };
        Self {
            event_uuid: db_event.event_uuid,
            dedup_key: db_event.dedup_key.clone(),
            origin_device_id: db_event.origin_device_id,
            started_at_epoch: db_event.started_at_epoch,
            ended_at_epoch: db_event.ended_at_epoch,
            actual_listened_ms: db_event.actual_listened_ms,
            updated_at_epoch: db_event.updated_at_epoch,
            is_active_output_device: false,
            source_app,
            track: Some(SyncTrackPayload {
                dedup_key: db_event.dedup_key,
                title: db_event.normalized_title,
                artist: db_event.normalized_artist,
                album,
                duration_ms,
                genre: db_event.genre,
                artwork_url: db_event.artwork_url,
                artwork_thumbnail_base64: db_event.artwork_thumbnail_base64,
            }),
        }
    }

    /// Converts a nested Kotlin wire event payload into the flat M1 DB format.
    pub fn to_db(&self) -> DbSyncListenEventPayload {
        let (title, artist, album, duration_ms, genre, artwork_url, artwork_thumbnail_base64) =
            if let Some(ref t) = self.track {
                (
                    t.title.clone(),
                    t.artist.clone(),
                    t.album.clone().unwrap_or_default(),
                    t.duration_ms.unwrap_or(0),
                    t.genre.clone(),
                    t.artwork_url.clone(),
                    t.artwork_thumbnail_base64.clone(),
                )
            } else {
                (
                    self.dedup_key.clone(),
                    "Unknown Artist".to_string(),
                    String::new(),
                    0,
                    None,
                    None,
                    None,
                )
            };

        let completed_ratio = if duration_ms > 0 {
            (self.actual_listened_ms as f32 / duration_ms as f32).clamp(0.0, 1.0)
        } else {
            1.0
        };
        let was_skipped = duration_ms > 0 && completed_ratio < 0.5 && self.actual_listened_ms < 30_000;

        DbSyncListenEventPayload {
            event_uuid: self.event_uuid.clone(),
            origin_device_id: self.origin_device_id.clone(),
            dedup_key: self.dedup_key.clone(),
            normalized_title: title,
            normalized_artist: artist,
            album,
            album_artist: None,
            genre,
            duration_ms,
            artwork_url,
            artwork_thumbnail_base64,
            source_package: self.source_app.clone().unwrap_or_default(),
            started_at_epoch: self.started_at_epoch,
            ended_at_epoch: self.ended_at_epoch,
            actual_listened_ms: self.actual_listened_ms,
            completed_ratio,
            was_skipped,
            updated_at_epoch: self.updated_at_epoch,
            track_number: None,
            album_track_count: None,
        }
    }
}

/// Wire-compatible delta sync request matching Kotlin `DeltaSyncRequest`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeltaSyncRequest {
    pub sender_device_id: String,
    pub since_cursor_epoch: i64,
    pub events: Vec<SyncListenEventPayload>,
}

/// Wire-compatible delta sync response matching Kotlin `DeltaSyncResponse`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeltaSyncResponse {
    pub server_device_id: String,
    pub new_cursor_epoch: i64,
    pub events: Vec<SyncListenEventPayload>,
    #[serde(default)]
    pub dropped_duplicate_uuids: Vec<String>,
}

/// Wire-compatible live playback presence snapshot matching Kotlin `LivePresenceSnapshot`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LivePresenceSnapshot {
    pub device_id: String,
    pub device_name: String,
    #[serde(default = "default_device_type")]
    pub device_type: String,
    pub is_playing: bool,
    #[serde(default)]
    pub track_title: Option<String>,
    #[serde(default)]
    pub artist: Option<String>,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub source_app: Option<String>,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub duration_ms: i64,
    pub updated_at_epoch_ms: i64,
}

/// Wire-compatible ping response matching Kotlin `SyncPingResponse`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncPingResponse {
    pub device_id: String,
    pub device_name: String,
    #[serde(default = "default_protocol_version")]
    pub protocol_version: i32,
    pub server_time_epoch_ms: i64,
}

/// Wire-compatible peer configuration matching Kotlin `SyncPeerConfig`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncPeerConfig {
    pub device_id: String,
    pub device_name: String,
    pub host: String,
    pub port: u16,
    pub shared_secret_base64_url: String,
    #[serde(default)]
    pub manual_host_override: Option<String>,
    #[serde(default)]
    pub manual_port_override: Option<u16>,
}

impl SyncPeerConfig {
    pub fn effective_host(&self) -> &str {
        self.manual_host_override
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or(self.host.as_str())
    }

    pub fn effective_port(&self) -> u16 {
        self.manual_port_override
            .filter(|&p| p >= 1)
            .unwrap_or(self.port)
    }
}

impl From<&SyncPeerRecord> for SyncPeerConfig {
    fn from(rec: &SyncPeerRecord) -> Self {
        Self {
            device_id: rec.device_id.clone(),
            device_name: rec.device_name.clone(),
            host: rec.host.clone(),
            port: rec.port,
            shared_secret_base64_url: rec.shared_secret.clone(),
            manual_host_override: rec.manual_host_override.clone(),
            manual_port_override: rec.manual_port_override,
        }
    }
}

/// Wire-compatible mDNS discovered peer matching Kotlin `DiscoveredSyncPeer`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DiscoveredSyncPeer {
    pub device_id: String,
    pub device_name: String,
    pub host: String,
    pub port: u16,
    #[serde(default = "default_protocol_version")]
    pub protocol_version: i32,
}
