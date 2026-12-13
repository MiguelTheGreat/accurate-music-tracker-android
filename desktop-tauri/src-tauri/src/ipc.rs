//! Portable `AppCore` state, camelCase IPC DTOs matching `desktop-tauri/src/api/tauri.ts`,
//! all 23 Tauri v2 command wrappers (`#[cfg(feature = "tauri-app")]`), event emission helpers,
//! and portable unit tests.

use crate::db::database::{
    AlbumSummary, ArchiveFilter, CleanLibraryResult, Database, EntityKind, ImportResult,
    ListeningSummary, RankedItem, RecentListenItem, StatsTimeframe, SyncPeerRecord,
};
use crate::db::preferences::{
    DesktopPaths, DesktopPreferences, MiniPlayerMode, PreferencesStore,
};
use crate::domain::browser_guard::BrowserMediaGuard;
use crate::domain::session_engine::SystemTrackerClock;
use crate::domain::stats::{
    DiscoveryTag, ListeningInsightsCalculator, ACTIVE_DAY_MIN_LISTENED_MS,
};
use crate::startup;
use crate::sync::client::LanSyncClient;
use crate::sync::mdns::detect_local_ipv4;
use crate::sync::pairing::{parse_host_port, SyncPairingPayload};
use crate::sync::server::LanSyncServer;
use crate::tracking::{MediaCommand, TrackingController};
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine;
use chrono::{DateTime, Local};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

pub const EVENT_TRACKING_STATE_CHANGED: &str = "tracking://state-changed";
pub const EVENT_SYNC_STATUS_CHANGED: &str = "sync://status-changed";
pub const EVENT_LIBRARY_UPDATED: &str = "library://updated";
pub const EVENT_PREFS_UPDATED: &str = "preferences://updated";

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

const MAX_ARTWORK_BYTES: usize = 2 * 1024 * 1024;

fn read_artwork_file_base64(path: &Path) -> Option<String> {
    if !path.is_file() {
        return None;
    }
    let bytes = fs::read(path).ok()?;
    if !bytes.is_empty() && bytes.len() <= MAX_ARTWORK_BYTES {
        Some(BASE64_STANDARD.encode(bytes))
    } else {
        None
    }
}

fn load_artwork_base64(artwork_uri: Option<&str>, artwork_cache_dir: Option<&Path>) -> Option<String> {
    let raw = artwork_uri?.trim();
    if raw.is_empty() {
        return None;
    }
    if raw.starts_with("data:") || raw.starts_with("http://") || raw.starts_with("https://") {
        return Some(raw.to_string());
    }
    if let Some(encoded) = read_artwork_file_base64(Path::new(raw)) {
        return Some(encoded);
    }

    let fallback_dir;
    let cache_dir = match artwork_cache_dir {
        Some(dir) => dir,
        None => {
            fallback_dir = DesktopPaths::default_paths().artwork_cache_dir;
            fallback_dir.as_path()
        }
    };

    if let Some(basename) = raw.rsplit(['/', '\\']).next().filter(|s| !s.is_empty()) {
        if let Some(encoded) = read_artwork_file_base64(&cache_dir.join(basename)) {
            return Some(encoded);
        }
        if !basename.contains('.') {
            if let Some(encoded) = read_artwork_file_base64(&cache_dir.join(format!("{basename}.img"))) {
                return Some(encoded);
            }
        }
    }

    None
}

// ---------------------------------------------------------------------------
// 1:1 camelCase IPC DTOs matching `desktop-tauri/src/api/tauri.ts`
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RemotePresenceDto {
    pub is_playing: bool,
    pub device_name: Option<String>,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SuggestedAppDto {
    pub app_id: String,
    pub friendly_name: String,
    pub reason: Option<String>,
    pub sample_title: Option<String>,
    pub site_domain: Option<String>,
    pub site_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DetectedSessionDto {
    pub app_id: String,
    pub friendly_name: String,
    pub is_playing: bool,
    pub is_tracked: bool,
    pub reason: String,
    pub current_title: Option<String>,
    pub current_artist: Option<String>,
    pub site_domain: Option<String>,
    pub site_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrackingSnapshotDto {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub status: String,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub source_app: Option<String>,
    pub source_app_name: Option<String>,
    pub artwork_base64: Option<String>,
    pub is_paused_by_user: bool,
    pub bridge_status: String,
    pub remote_presence: Option<RemotePresenceDto>,
    pub suggested_apps: Vec<SuggestedAppDto>,
    pub detected_sessions: Vec<DetectedSessionDto>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SummaryStatsDto {
    pub total_listen_ms: i64,
    pub total_plays: i64,
    pub skipped_count: i64,
    pub skip_rate: f64,
}

impl From<ListeningSummary> for SummaryStatsDto {
    fn from(s: ListeningSummary) -> Self {
        Self {
            total_listen_ms: s.total_listened_ms,
            total_plays: s.play_count,
            skipped_count: s.skipped_count,
            skip_rate: s.skip_rate,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListeningStreakDto {
    pub current_days: i32,
    pub longest_days: i32,
    pub active_today: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SummaryDeltaDto {
    pub listen_ms_delta_pct: f64,
    pub plays_delta_pct: f64,
    pub skip_rate_delta_pct: f64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AlbumSummaryDto {
    pub album: String,
    pub artist: String,
    pub play_count: i64,
    pub total_listen_ms: i64,
    pub artwork_base64: Option<String>,
    pub last_played_at: i64,
}

impl AlbumSummaryDto {
    pub fn from_item(a: AlbumSummary, artwork_cache_dir: Option<&Path>) -> Self {
        Self {
            album: a.album,
            artist: a.artist,
            play_count: a.play_count,
            total_listen_ms: a.total_listened_ms,
            artwork_base64: load_artwork_base64(a.artwork_uri.as_deref(), artwork_cache_dir),
            last_played_at: a.last_played_epoch,
        }
    }
}

impl From<AlbumSummary> for AlbumSummaryDto {
    fn from(a: AlbumSummary) -> Self {
        Self::from_item(a, None)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RecentListenItemDto {
    pub id: i64,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub listen_duration_ms: i64,
    pub was_skipped: bool,
    pub source_app: String,
    pub source_app_name: Option<String>,
    pub played_at: i64,
    pub artwork_base64: Option<String>,
    pub origin_device_id: Option<String>,
    pub is_local_device: bool,
}

impl RecentListenItemDto {
    pub fn from_item(
        r: RecentListenItem,
        local_device_id: &str,
        artwork_cache_dir: Option<&Path>,
    ) -> Self {
        let friendly = if r.source_package.trim().is_empty() {
            None
        } else {
            Some(BrowserMediaGuard::classify_source(&r.source_package).1)
        };
        let origin = if r.origin_device_id.trim().is_empty() {
            None
        } else {
            Some(r.origin_device_id.clone())
        };
        let is_local_device = !local_device_id.is_empty()
            && origin.as_deref() == Some(local_device_id);
        Self {
            id: r.event_id,
            title: r.title,
            artist: r.artist,
            album: r.album,
            duration_ms: r.actual_listened_ms,
            listen_duration_ms: r.actual_listened_ms,
            was_skipped: r.was_skipped,
            source_app: r.source_package,
            source_app_name: friendly,
            played_at: r.started_at_epoch,
            artwork_base64: load_artwork_base64(r.artwork_uri.as_deref(), artwork_cache_dir),
            origin_device_id: origin,
            is_local_device,
        }
    }
}

impl From<RecentListenItem> for RecentListenItemDto {
    fn from(r: RecentListenItem) -> Self {
        Self::from_item(r, "", None)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RankedStatItemDto {
    pub name: String,
    pub subtitle: Option<String>,
    pub play_count: i64,
    pub total_listen_ms: i64,
    pub artwork_base64: Option<String>,
    pub rank_delta: Option<i32>,
    pub discovery_tag: Option<String>,
}

impl RankedStatItemDto {
    pub fn from_item(item: RankedItem, artwork_cache_dir: Option<&Path>) -> Self {
        let subtitle = if item.subtitle.trim().is_empty() {
            None
        } else {
            Some(item.subtitle)
        };
        Self {
            name: item.title,
            subtitle,
            play_count: item.play_count,
            total_listen_ms: item.total_listened_ms,
            artwork_base64: load_artwork_base64(item.artwork_uri.as_deref(), artwork_cache_dir),
            rank_delta: None,
            discovery_tag: None,
        }
    }
}

impl From<RankedItem> for RankedStatItemDto {
    fn from(item: RankedItem) -> Self {
        Self::from_item(item, None)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StatsPayloadDto {
    pub summary: SummaryStatsDto,
    pub hourly_rhythm: Vec<i64>,
    pub top_tracks: Vec<RankedStatItemDto>,
    pub top_artists: Vec<RankedStatItemDto>,
    pub top_albums: Vec<RankedStatItemDto>,
    pub top_genres: Vec<RankedStatItemDto>,
    pub streak: Option<ListeningStreakDto>,
    pub summary_delta: Option<SummaryDeltaDto>,
    pub peak_hour: Option<usize>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct ArchiveQueryDto {
    pub search: Option<String>,
    pub source_app: Option<String>,
    pub skipped_only: Option<bool>,
    pub completed_only: Option<bool>,
    pub from_epoch_ms: Option<i64>,
    pub to_epoch_ms: Option<i64>,
    pub limit: Option<u32>,
    pub offset: Option<u32>,
    pub device_filter: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ArchivePageDto {
    pub items: Vec<RecentListenItemDto>,
    pub total_count: i64,
    pub has_more: bool,
    pub available_sources: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CalendarDaySummaryDto {
    pub date_iso: String,
    pub play_count: i64,
    pub total_listen_ms: i64,
    pub artwork_base64: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EntityDrilldownDto {
    pub entity_type: EntityKind,
    pub name: String,
    pub subtitle: Option<String>,
    pub artwork_base64: Option<String>,
    pub total_plays: i64,
    pub total_listen_ms: i64,
    pub skip_rate: f64,
    pub first_played_at: Option<i64>,
    pub last_played_at: Option<i64>,
    pub top_tracks: Vec<RankedStatItemDto>,
    pub recent_listens: Vec<RecentListenItemDto>,
    pub completion_pct: Option<f64>,
    pub front_to_back_completed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QuickSearchResultDto {
    pub tracks: Vec<RankedStatItemDto>,
    pub artists: Vec<RankedStatItemDto>,
    pub albums: Vec<RankedStatItemDto>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncPeerInfoDto {
    pub device_id: String,
    pub device_name: String,
    pub host: String,
    pub port: u16,
    pub last_synced_at: Option<i64>,
}

impl From<SyncPeerRecord> for SyncPeerInfoDto {
    fn from(p: SyncPeerRecord) -> Self {
        let host = p
            .manual_host_override
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or(&p.host)
            .to_string();
        let port = p.manual_port_override.unwrap_or(p.port);
        let last_synced_at = if p.last_synced_at_epoch > 0 {
            Some(p.last_synced_at_epoch)
        } else {
            None
        };
        Self {
            device_id: p.device_id,
            device_name: p.device_name,
            host,
            port,
            last_synced_at,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncStatusPayloadDto {
    pub is_running: bool,
    pub local_ip: String,
    pub bound_port: u16,
    pub qr_uri: String,
    pub pasteable_code: String,
    pub status_message: String,
    pub peers: Vec<SyncPeerInfoDto>,
    pub database_path: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncResultPayloadDto {
    pub synced_peers: usize,
    pub pushed_events: usize,
    pub pulled_events: usize,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ImportResultDto {
    pub imported_tracks: usize,
    pub imported_events: usize,
    pub skipped_duplicates: usize,
    pub message: String,
}

impl From<ImportResult> for ImportResultDto {
    fn from(r: ImportResult) -> Self {
        Self {
            imported_tracks: r.imported_count,
            imported_events: r.imported_count,
            skipped_duplicates: r.skipped_duplicates,
            message: format!(
                "Imported {} listens ({} duplicates skipped)",
                r.imported_count, r.skipped_duplicates
            ),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CleanLibraryResultDto {
    pub removed_events: usize,
    pub removed_tracks: usize,
    pub message: String,
}

impl From<CleanLibraryResult> for CleanLibraryResultDto {
    fn from(r: CleanLibraryResult) -> Self {
        let removed_events =
            r.removed_invalid_events + r.removed_ad_events + r.removed_duplicate_events;
        let removed_tracks = r.removed_orphan_tracks;
        let message = if removed_events == 0 && removed_tracks == 0 {
            "Library is already clean".to_string()
        } else {
            format!(
                "Removed {removed_events} invalid/duplicate listens and {removed_tracks} orphan tracks"
            )
        };
        Self {
            removed_events,
            removed_tracks,
            message,
        }
    }
}

// ---------------------------------------------------------------------------
// Portable `AppCore` (zero Tauri dependency — fully testable on Linux & Windows)
// ---------------------------------------------------------------------------

pub struct AppCore {
    pub paths: DesktopPaths,
    pub db: Arc<Database>,
    pub prefs: Arc<PreferencesStore>,
    pub tracking: Arc<Mutex<TrackingController>>,
    pub sync_server: Arc<tokio::sync::RwLock<Option<LanSyncServer>>>,
    pub sync_client: Arc<LanSyncClient>,
    pub remote_presence: Arc<Mutex<Option<RemotePresenceDto>>>,
    pub media_cmd_tx: Mutex<Option<std::sync::mpsc::Sender<MediaCommand>>>,
}

impl AppCore {
    /// Opens the default `%LOCALAPPDATA%\Collecto` (`~/.collecto` on non-Windows) database
    /// and preferences synchronously (Feature #18: offline-first immediate local history).
    pub fn open_default() -> Result<Self, String> {
        let paths = DesktopPaths::default_paths();
        Self::open_with_paths(paths)
    }

    pub fn open_with_paths(paths: DesktopPaths) -> Result<Self, String> {
        paths
            .ensure_dirs()
            .map_err(|e| format!("Failed to create Collecto data directories: {e}"))?;
        let db = Arc::new(
            Database::open(paths.database_path.clone(), paths.artwork_cache_dir.clone())
                .map_err(|e| format!("Failed to open Collecto SQLite database: {e}"))?,
        );
        let prefs = Arc::new(
            PreferencesStore::load_or_create(paths.prefs_path.clone())
                .map_err(|e| format!("Failed to load Collecto preferences: {e}"))?,
        );
        let tracking = Arc::new(Mutex::new(TrackingController::new(
            Arc::new(SystemTrackerClock::new()),
            Arc::clone(&db),
            Arc::clone(&prefs),
        )));
        Ok(Self {
            paths,
            db,
            prefs,
            tracking,
            sync_server: Arc::new(tokio::sync::RwLock::new(None)),
            sync_client: Arc::new(LanSyncClient::new()),
            remote_presence: Arc::new(Mutex::new(None)),
            media_cmd_tx: Mutex::new(None),
        })
    }

    pub fn set_media_command_sender(&self, tx: std::sync::mpsc::Sender<MediaCommand>) {
        if let Ok(mut guard) = self.media_cmd_tx.lock() {
            *guard = Some(tx);
        }
    }

    pub fn flush_tracking_on_shutdown(&self) -> usize {
        self.tracking
            .lock()
            .map(|mut t| t.flush_on_shutdown().len())
            .unwrap_or(0)
    }

    pub fn shutdown_media_bridge(&self) {
        if let Ok(guard) = self.media_cmd_tx.lock() {
            if let Some(tx) = guard.as_ref() {
                let _ = tx.send(MediaCommand::Shutdown);
            }
        }
    }

    fn send_media_command(&self, cmd: MediaCommand) {
        if let Ok(guard) = self.media_cmd_tx.lock() {
            if let Some(tx) = guard.as_ref() {
                let _ = tx.send(cmd);
            }
        }
    }

    // -----------------------------------------------------------------------
    // 1–8: Tracking & Media Controls
    // -----------------------------------------------------------------------

    pub fn cmd_get_tracking_snapshot(&self) -> TrackingSnapshotDto {
        let snap = self.tracking.lock().unwrap().snapshot();
        let remote_presence = self.remote_presence.lock().unwrap().clone();

        let (title, artist, album, status, position_ms, duration_ms, source_app, source_app_name, artwork_base64) =
            if snap.is_paused_by_user {
                (
                    None,
                    None,
                    None,
                    "TRACKING_PAUSED".to_string(),
                    0,
                    0,
                    None,
                    None,
                    None,
                )
            } else if let Some(nt) = snap.now_tracking {
                let status_str = if nt.is_debouncing {
                    "DETECTING"
                } else if nt.is_playing {
                    "PLAYING"
                } else {
                    "PAUSED"
                }
                .to_string();
                let friendly = snap
                    .active_site_name
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(String::from)
                    .or_else(|| {
                        if nt.source_package.trim().is_empty() {
                            None
                        } else {
                            Some(BrowserMediaGuard::classify_source(&nt.source_package).1)
                        }
                    });
                let artwork = load_artwork_base64(
                    nt.artwork_uri.as_deref(),
                    Some(self.paths.artwork_cache_dir.as_path()),
                );
                let live_pos_ms = if nt.duration_ms > 0 {
                    nt.effective_listened_ms.clamp(0, nt.duration_ms)
                } else {
                    nt.effective_listened_ms.max(0)
                };
                (
                    Some(nt.normalized_title),
                    Some(nt.normalized_artist),
                    if nt.album.trim().is_empty() {
                        None
                    } else {
                        Some(nt.album)
                    },
                    status_str,
                    live_pos_ms,
                    nt.duration_ms.max(0),
                    if nt.source_package.trim().is_empty() {
                        None
                    } else {
                        Some(nt.source_package)
                    },
                    friendly,
                    artwork,
                )
            } else {
                (
                    None,
                    None,
                    None,
                    "IDLE".to_string(),
                    0,
                    0,
                    None,
                    None,
                    None,
                )
            };

        let suggested_apps = snap
            .suggested_apps
            .into_iter()
            .map(|s| SuggestedAppDto {
                app_id: s.aumid,
                friendly_name: s.friendly_name,
                reason: Some(format!("{:?}", s.category)),
                sample_title: if s.sample_title.trim().is_empty() {
                    None
                } else {
                    Some(s.sample_title)
                },
                site_domain: s.site_domain,
                site_name: s.site_name,
            })
            .collect();

        let detected_sessions = snap
            .detected_sessions
            .into_iter()
            .map(|d| DetectedSessionDto {
                app_id: d.aumid,
                friendly_name: d.friendly_name,
                is_playing: d.is_playing,
                is_tracked: d.is_allowed,
                reason: if d.decision_reason.trim().is_empty() {
                    format!("{:?}", d.category)
                } else {
                    d.decision_reason
                },
                current_title: if d.title.trim().is_empty() {
                    None
                } else {
                    Some(d.title)
                },
                current_artist: if d.artist.trim().is_empty() {
                    None
                } else {
                    Some(d.artist)
                },
                site_domain: d.site_domain,
                site_name: d.site_name,
            })
            .collect();

        TrackingSnapshotDto {
            title,
            artist,
            album,
            status,
            position_ms,
            duration_ms,
            source_app,
            source_app_name,
            artwork_base64,
            is_paused_by_user: snap.is_paused_by_user,
            bridge_status: snap.bridge_status,
            remote_presence,
            suggested_apps,
            detected_sessions,
        }
    }

    pub fn cmd_toggle_play_pause(&self) {
        let session_id = self.tracking.lock().unwrap().snapshot().active_session_id;
        self.send_media_command(MediaCommand::TogglePlayPause(session_id));
    }

    pub fn cmd_skip_next(&self) {
        let session_id = self.tracking.lock().unwrap().snapshot().active_session_id;
        self.send_media_command(MediaCommand::SkipNext(session_id));
    }

    pub fn cmd_skip_previous(&self) {
        let session_id = self.tracking.lock().unwrap().snapshot().active_session_id;
        self.send_media_command(MediaCommand::SkipPrevious(session_id));
    }

    pub fn cmd_set_tracking_paused(&self, paused: bool) -> usize {
        self.tracking.lock().unwrap().set_paused(paused).len()
    }

    pub fn cmd_allow_app(&self, app_id: &str) {
        let _ = self.tracking.lock().unwrap().approve_suggested_app(app_id);
    }

    pub fn cmd_dismiss_suggested_app(&self, app_id: &str) {
        self.tracking.lock().unwrap().dismiss_suggested_app(app_id);
    }

    pub fn cmd_remove_allowed_app(&self, app_id: &str) {
        let _ = self.tracking.lock().unwrap().remove_allowed_app(app_id);
    }

    // -----------------------------------------------------------------------
    // 9–12: Offline-First Local History & Stats (Feature #18)
    // -----------------------------------------------------------------------

    pub fn cmd_get_today_summary(&self) -> Result<SummaryStatsDto, String> {
        let summary = self
            .db
            .get_summary(StatsTimeframe::Today, now_epoch_ms())
            .map_err(|e| format!("Failed to load today summary: {e}"))?;
        Ok(summary.into())
    }

    pub fn cmd_get_recent_albums(&self, limit: u32) -> Result<Vec<AlbumSummaryDto>, String> {
        let albums = self
            .db
            .get_recent_albums(limit.max(1))
            .map_err(|e| format!("Failed to load recent albums: {e}"))?;
        let cache_dir = Some(self.paths.artwork_cache_dir.as_path());
        Ok(albums
            .into_iter()
            .map(|a| AlbumSummaryDto::from_item(a, cache_dir))
            .collect())
    }

    pub fn cmd_get_recent_listens(&self, limit: u32) -> Result<Vec<RecentListenItemDto>, String> {
        let local_device_id = self.prefs.get().device_id;
        let listens = self
            .db
            .get_recent_listens(limit.max(1))
            .map_err(|e| format!("Failed to load recent listens: {e}"))?;
        Ok(listens
            .into_iter()
            .map(|r| {
                RecentListenItemDto::from_item(
                    r,
                    &local_device_id,
                    Some(self.paths.artwork_cache_dir.as_path()),
                )
            })
            .collect())
    }

    pub fn cmd_get_stats(&self, timeframe: StatsTimeframe) -> Result<StatsPayloadDto, String> {
        let now = now_epoch_ms();
        let summary = self
            .db
            .get_summary(timeframe, now)
            .map_err(|e| format!("Failed to load stats summary: {e}"))?;
        let hourly_rhythm = self
            .db
            .get_hourly_rhythm(timeframe, now)
            .map_err(|e| format!("Failed to load hourly rhythm: {e}"))?;
        let top_tracks_raw = self
            .db
            .get_top_tracks(timeframe, now, 30)
            .map_err(|e| format!("Failed to load top tracks: {e}"))?;
        let top_artists_raw = self
            .db
            .get_top_artists(timeframe, now, 30)
            .map_err(|e| format!("Failed to load top artists: {e}"))?;
        let top_albums_raw = self
            .db
            .get_top_albums(timeframe, now, 30)
            .map_err(|e| format!("Failed to load top albums: {e}"))?;
        let top_genres_raw = self
            .db
            .get_top_genres(timeframe, now, 20)
            .map_err(|e| format!("Failed to load top genres: {e}"))?;

        let peak_hour = hourly_rhythm
            .iter()
            .enumerate()
            .filter(|(_, &ms)| ms > 0)
            .max_by_key(|(_, &ms)| ms)
            .map(|(h, _)| h);

        let all_events = self.db.load_insight_events(None).unwrap_or_default();

        // Compute streak + active_today
        let streak_raw = ListeningInsightsCalculator::compute_streak(&all_events, now, &Local);
        let today_date = DateTime::from_timestamp_millis(now).map(|dt| dt.with_timezone(&Local).date_naive());
        let mut today_ms = 0i64;
        let mut today_non_skipped = 0i32;
        if let Some(today) = today_date {
            for ev in &all_events {
                if let Some(d) = DateTime::from_timestamp_millis(ev.started_at_epoch)
                    .map(|dt| dt.with_timezone(&Local).date_naive())
                {
                    if d == today {
                        today_ms += ev.actual_listened_ms.max(0);
                        if !ev.was_skipped {
                            today_non_skipped += 1;
                        }
                    }
                }
            }
        }
        let streak = Some(ListeningStreakDto {
            current_days: streak_raw.current_streak_days,
            longest_days: streak_raw.longest_streak_days,
            active_today: today_ms >= ACTIVE_DAY_MIN_LISTENED_MS || today_non_skipped >= 1,
        });

        // Compute summary_delta for bounded timeframes
        let window_start = timeframe.start_epoch_ms(now);
        let summary_delta = if timeframe == StatsTimeframe::AllTime {
            None
        } else {
            let window_len = (now - window_start).max(1);
            let prev_start = window_start - window_len;
            let mut prev_ms = 0i64;
            let mut prev_plays = 0i64;
            let mut prev_skipped = 0i64;
            for ev in &all_events {
                if ev.started_at_epoch >= prev_start && ev.started_at_epoch < window_start {
                    prev_ms += ev.actual_listened_ms.max(0);
                    if ev.was_skipped {
                        prev_skipped += 1;
                    } else {
                        prev_plays += 1;
                    }
                }
            }
            let listen_ms_delta_pct = if prev_ms > 0 {
                ((summary.total_listened_ms - prev_ms) as f64 / prev_ms as f64) * 100.0
            } else {
                0.0
            };
            let prev_total = prev_plays + prev_skipped;
            let plays_delta_pct = if prev_total > 0 {
                ((summary.play_count - prev_total) as f64 / prev_total as f64) * 100.0
            } else {
                0.0
            };
            let prev_skip_rate = if prev_total > 0 {
                prev_skipped as f64 / prev_total as f64
            } else {
                0.0
            };
            let skip_rate_delta_pct = (summary.skip_rate - prev_skip_rate) * 100.0;
            Some(SummaryDeltaDto {
                listen_ms_delta_pct,
                plays_delta_pct,
                skip_rate_delta_pct,
            })
        };

        // Helper for discovery tags (artist-level)
        let seven_days_ago = now - 7 * 24 * 3_600_000i64;
        let mut artist_stats: HashMap<String, (i64, i64, i64)> = HashMap::new(); // (plays_7d, total_plays, first_seen)
        for ev in &all_events {
            if ev.was_skipped {
                continue;
            }
            let key = ev.normalized_artist.to_lowercase();
            let entry = artist_stats
                .entry(key)
                .or_insert((0, 0, ev.started_at_epoch));
            if ev.started_at_epoch >= seven_days_ago {
                entry.0 += 1;
            }
            entry.1 += 1;
            if ev.started_at_epoch < entry.2 {
                entry.2 = ev.started_at_epoch;
            }
        }

        // Previous period artist rankings for rank_delta
        let prev_artist_keys: Vec<String> = if timeframe == StatsTimeframe::AllTime {
            Vec::new()
        } else {
            let window_len = (now - window_start).max(1);
            let prev_start = window_start - window_len;
            let mut prev_counts: HashMap<String, i64> = HashMap::new();
            for ev in &all_events {
                if !ev.was_skipped
                    && ev.started_at_epoch >= prev_start
                    && ev.started_at_epoch < window_start
                {
                    *prev_counts
                        .entry(ev.normalized_artist.to_lowercase())
                        .or_insert(0) += 1;
                }
            }
            let mut pairs: Vec<(String, i64)> = prev_counts.into_iter().collect();
            pairs.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
            pairs.into_iter().map(|(k, _)| k).collect()
        };

        let cur_artist_keys: Vec<String> = top_artists_raw
            .iter()
            .map(|a| a.title.to_lowercase())
            .collect();
        let artist_rank_deltas = if prev_artist_keys.is_empty() {
            Vec::new()
        } else {
            ListeningInsightsCalculator::compute_rank_deltas(&cur_artist_keys, &prev_artist_keys)
        };

        let tag_to_string = |tag: DiscoveryTag| -> String {
            match tag {
                DiscoveryTag::Obsession => "OBSESSION".to_string(),
                DiscoveryTag::NewDiscovery => "NEW_DISCOVERY".to_string(),
                DiscoveryTag::Loyalist => "LOYALIST".to_string(),
            }
        };

        let cache_dir = Some(self.paths.artwork_cache_dir.as_path());
        let top_artists: Vec<RankedStatItemDto> = top_artists_raw
            .into_iter()
            .enumerate()
            .map(|(idx, item)| {
                let key = item.title.to_lowercase();
                let mut dto = RankedStatItemDto::from_item(item, cache_dir);
                dto.rank_delta = artist_rank_deltas.get(idx).and_then(|rd| rd.delta);
                if let Some(&(plays_7d, total_plays, first_seen)) = artist_stats.get(&key) {
                    dto.discovery_tag = ListeningInsightsCalculator::compute_discovery_tag(
                        true,
                        plays_7d,
                        total_plays,
                        first_seen,
                        now,
                    )
                    .map(tag_to_string);
                }
                dto
            })
            .collect();

        let top_tracks: Vec<RankedStatItemDto> = top_tracks_raw
            .into_iter()
            .map(|item| RankedStatItemDto::from_item(item, cache_dir))
            .collect();

        Ok(StatsPayloadDto {
            summary: summary.into(),
            hourly_rhythm: hourly_rhythm.to_vec(),
            top_tracks,
            top_artists,
            top_albums: top_albums_raw
                .into_iter()
                .map(|item| RankedStatItemDto::from_item(item, cache_dir))
                .collect(),
            top_genres: top_genres_raw
                .into_iter()
                .map(|item| RankedStatItemDto::from_item(item, cache_dir))
                .collect(),
            streak,
            summary_delta,
            peak_hour,
        })
    }

    // -----------------------------------------------------------------------
    // 13–16: LAN Sync
    // -----------------------------------------------------------------------

    /// Starts the LAN sync server (`axum`) and mDNS advertiser (`_collecto._tcp.local.`),
    /// then triggers background delta sync with all paired peers (Feature #17).
    pub async fn start_sync_server_and_auto_sync(&self, enable_mdns: bool) -> SyncResultPayloadDto {
        let port = self.prefs.get().sync_port;
        match LanSyncServer::start(
            Arc::clone(&self.db),
            Arc::clone(&self.prefs),
            "0.0.0.0",
            port,
            enable_mdns,
        )
        .await
        {
            Ok(server) => {
                let mut guard = self.sync_server.write().await;
                *guard = Some(server);
            }
            Err(e) => {
                eprintln!("[Collecto] Failed to start LAN sync server on port {port}: {e}");
            }
        }
        self.cmd_sync_now().await
    }

    pub async fn cmd_get_sync_status(&self) -> Result<SyncStatusPayloadDto, String> {
        let p = self.prefs.get();
        let (is_running, local_ip, bound_port) = {
            let guard = self.sync_server.read().await;
            if let Some(server) = guard.as_ref() {
                (true, server.local_ip().to_string(), server.bound_port())
            } else {
                (false, detect_local_ipv4(), p.sync_port)
            }
        };

        let pairing = SyncPairingPayload::new(
            &p.device_id,
            &p.device_name,
            &local_ip,
            bound_port,
            &p.shared_secret_base64_url,
        )
        .map_err(|e| format!("Failed to construct pairing payload: {e}"))?;

        let peers = self
            .db
            .get_sync_peers()
            .map_err(|e| format!("Failed to load paired devices: {e}"))?
            .into_iter()
            .map(Into::into)
            .collect();

        let status_message = if is_running {
            format!("Listening on {local_ip}:{bound_port}")
        } else {
            "LAN Sync server starting...".to_string()
        };

        Ok(SyncStatusPayloadDto {
            is_running,
            local_ip,
            bound_port,
            qr_uri: pairing.to_qr_uri(),
            pasteable_code: pairing.to_pasteable_code(),
            status_message,
            peers,
            database_path: Some(self.paths.database_path.to_string_lossy().into_owned()),
        })
    }

    pub async fn cmd_sync_now(&self) -> SyncResultPayloadDto {
        let outcomes = self
            .sync_client
            .auto_sync_all_peers(&self.db, &self.prefs)
            .await;
        if outcomes.is_empty() {
            let has_android_peers = self
                .db
                .get_sync_peers()
                .map(|peers| peers.iter().any(|p| p.device_id.starts_with("android-")))
                .unwrap_or(false);
            let message = if has_android_peers {
                let (local_ip, bound_port) = {
                    let guard = self.sync_server.read().await;
                    if let Some(server) = guard.as_ref() {
                        (server.local_ip().to_string(), server.bound_port())
                    } else {
                        (detect_local_ipv4(), self.prefs.get().sync_port)
                    }
                };
                format!(
                    "Ready — tap Sync Now on your Android phone (listening on {local_ip}:{bound_port})"
                )
            } else {
                "No paired devices to sync".to_string()
            };
            return SyncResultPayloadDto {
                synced_peers: 0,
                pushed_events: 0,
                pulled_events: 0,
                message,
            };
        }

        let mut synced_peers = 0usize;
        let mut pushed_events = 0usize;
        let mut pulled_events = 0usize;
        let mut errors = Vec::new();

        for o in &outcomes {
            if let Some(err) = &o.error {
                errors.push(format!("{}: {err}", o.peer_device_id));
            } else {
                synced_peers += 1;
                pushed_events += o.sent_events;
                pulled_events += o.inserted_events;
            }
        }

        let message = if errors.is_empty() {
            format!(
                "Synced {synced_peers} device(s) — pushed {pushed_events}, pulled {pulled_events} listens"
            )
        } else if synced_peers > 0 {
            format!(
                "Synced {synced_peers}/{} device(s) ({} failed)",
                outcomes.len(),
                errors.len()
            )
        } else {
            format!("Sync failed: {}", errors.join("; "))
        };

        SyncResultPayloadDto {
            synced_peers,
            pushed_events,
            pulled_events,
            message,
        }
    }

    pub fn cmd_pair_device(
        &self,
        code: &str,
        manual_host_port: Option<&str>,
    ) -> Result<SyncPeerInfoDto, String> {
        let payload = SyncPairingPayload::decode(code)
            .map_err(|e| format!("Invalid pairing code: {e}"))?;

        let (manual_host_override, manual_port_override) = match manual_host_port
            .map(str::trim)
            .filter(|s| !s.is_empty())
        {
            Some(override_str) => {
                let (h, p) = parse_host_port(override_str)
                    .map_err(|e| format!("Invalid host:port override: {e}"))?;
                (Some(h), Some(p))
            }
            None => (None, None),
        };

        let record = SyncPeerRecord {
            device_id: payload.device_id,
            device_name: payload.device_name,
            host: payload.host,
            port: payload.port,
            shared_secret: payload.shared_secret_base64_url,
            last_sync_cursor_epoch: 0,
            last_synced_at_epoch: 0,
            manual_host_override,
            manual_port_override,
        };

        self.db
            .upsert_sync_peer(&record)
            .map_err(|e| format!("Failed to save paired device: {e}"))?;

        Ok(record.into())
    }

    pub fn cmd_remove_sync_peer(&self, device_id: &str) -> Result<(), String> {
        self.db
            .delete_sync_peer(device_id)
            .map_err(|e| format!("Failed to remove paired device: {e}"))
    }

    // -----------------------------------------------------------------------
    // 17–23: Preferences, Export, Import & Clean Library
    // -----------------------------------------------------------------------

    pub fn cmd_get_preferences(&self) -> DesktopPreferences {
        self.prefs.get()
    }

    pub fn cmd_update_preferences(&self, next: DesktopPreferences) -> Result<(), String> {
        let prev = self.prefs.get();
        let start_on_boot = next.start_on_windows_boot;
        let tracking_policy_changed = prev.browser_tracking_enabled != next.browser_tracking_enabled
            || prev.allowed_apps != next.allowed_apps
            || prev.allowed_browser_sites != next.allowed_browser_sites
            || prev.blocked_browser_sites != next.blocked_browser_sites;
        self.prefs
            .save(next)
            .map_err(|e| format!("Failed to save preferences: {e}"))?;
        if start_on_boot != prev.start_on_windows_boot {
            let _ = startup::set_start_on_boot(start_on_boot);
        }
        if tracking_policy_changed {
            let _ = self.tracking.lock().unwrap().recheck_active_sessions();
        }
        Ok(())
    }

    fn resolve_export_path(&self, path: Option<String>, default_filename: &str) -> PathBuf {
        match path.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()) {
            Some(p) => PathBuf::from(p),
            None => self.paths.app_data_dir.join(default_filename),
        }
    }

    pub fn cmd_export_json(&self, path: Option<String>) -> Result<String, String> {
        let dest = self.resolve_export_path(path, "collecto-export.json");
        let json = self
            .db
            .export_to_json()
            .map_err(|e| format!("Failed to export JSON: {e}"))?;
        fs::write(&dest, json).map_err(|e| format!("Failed to write {}: {e}", dest.display()))?;
        Ok(dest.to_string_lossy().to_string())
    }

    pub fn cmd_export_csv(&self, path: Option<String>) -> Result<String, String> {
        let dest = self.resolve_export_path(path, "collecto-export.csv");
        let csv = self
            .db
            .export_to_csv()
            .map_err(|e| format!("Failed to export CSV: {e}"))?;
        fs::write(&dest, csv).map_err(|e| format!("Failed to write {}: {e}", dest.display()))?;
        Ok(dest.to_string_lossy().to_string())
    }

    pub fn cmd_export_sqlite(&self, path: Option<String>) -> Result<String, String> {
        let dest = self.resolve_export_path(path, "collecto-backup.db");
        self.db
            .export_sqlite(&dest)
            .map_err(|e| format!("Failed to export SQLite backup: {e}"))?;
        Ok(dest.to_string_lossy().to_string())
    }

    pub fn cmd_import_json(&self, path: &str) -> Result<ImportResultDto, String> {
        let content =
            fs::read_to_string(path).map_err(|e| format!("Failed to read {path}: {e}"))?;
        let res = self.db.import_from_json(&content)?;
        Ok(res.into())
    }

    pub fn cmd_clean_library(&self) -> Result<CleanLibraryResultDto, String> {
        let res = self
            .db
            .clean_invalid_or_duplicate_events()
            .map_err(|e| format!("Failed to clean library: {e}"))?;
        Ok(res.into())
    }

    // -----------------------------------------------------------------------
    // 24–39: v5.5.0 Archive, Calendar, Drilldown, Search, Sites, Mini-Player & Importers
    // -----------------------------------------------------------------------

    pub fn cmd_query_archive(&self, query: ArchiveQueryDto) -> Result<ArchivePageDto, String> {
        let local_device_id = self.prefs.get().device_id;
        let limit = query.limit.unwrap_or(50).clamp(1, 500);
        let offset = query.offset.unwrap_or(0);
        let skipped_filter = if query.skipped_only == Some(true) {
            "SKIPPED".to_string()
        } else if query.completed_only == Some(true) {
            "COMPLETED".to_string()
        } else {
            "ALL".to_string()
        };
        let filter = ArchiveFilter {
            search: query.search,
            device_filter: query.device_filter.unwrap_or_else(|| "ALL".to_string()),
            local_device_id: local_device_id.clone(),
            source_app: query.source_app,
            skipped_filter,
            date_from_epoch: query.from_epoch_ms,
            date_to_epoch: query.to_epoch_ms,
            limit,
            offset,
        };
        let page = self
            .db
            .query_archive(&filter)
            .map_err(|e| format!("Failed to query archive: {e}"))?;
        let items: Vec<RecentListenItemDto> = page
            .items
            .into_iter()
            .map(|r| {
                RecentListenItemDto::from_item(
                    r,
                    &local_device_id,
                    Some(self.paths.artwork_cache_dir.as_path()),
                )
            })
            .collect();
        let has_more = (offset as i64 + items.len() as i64) < page.total_count;
        Ok(ArchivePageDto {
            items,
            total_count: page.total_count,
            has_more,
            available_sources: page.available_sources,
        })
    }

    pub fn cmd_get_activity_calendar(&self, days: u32) -> Result<Vec<CalendarDaySummaryDto>, String> {
        let rows = self
            .db
            .get_activity_calendar(days.clamp(1, 3660), now_epoch_ms())
            .map_err(|e| format!("Failed to load activity calendar: {e}"))?;
        Ok(rows
            .into_iter()
            .map(|c| CalendarDaySummaryDto {
                date_iso: c.date_ymd,
                play_count: c.play_count,
                total_listen_ms: c.total_listened_ms,
                artwork_base64: load_artwork_base64(
                    c.artwork_uri.as_deref(),
                    Some(self.paths.artwork_cache_dir.as_path()),
                ),
            })
            .collect())
    }

    pub fn cmd_get_day_listens(&self, date_iso: &str) -> Result<Vec<RecentListenItemDto>, String> {
        let local_device_id = self.prefs.get().device_id;
        let rows = self
            .db
            .get_day_listens(date_iso)
            .map_err(|e| format!("Failed to load day listens for {date_iso}: {e}"))?;
        Ok(rows
            .into_iter()
            .map(|r| {
                RecentListenItemDto::from_item(
                    r,
                    &local_device_id,
                    Some(self.paths.artwork_cache_dir.as_path()),
                )
            })
            .collect())
    }

    pub fn cmd_get_entity_drilldown(
        &self,
        entity_type: EntityKind,
        name: &str,
        artist: Option<&str>,
        timeframe: Option<StatsTimeframe>,
    ) -> Result<EntityDrilldownDto, String> {
        let local_device_id = self.prefs.get().device_id;
        let tf = timeframe.unwrap_or(StatsTimeframe::AllTime);
        let d = self
            .db
            .get_entity_drilldown(entity_type, name, artist, tf, now_epoch_ms())
            .map_err(|e| format!("Failed to load entity drilldown: {e}"))?;
        Ok(EntityDrilldownDto {
            entity_type: d.kind,
            name: d.name,
            subtitle: d.subtitle,
            artwork_base64: load_artwork_base64(
                d.artwork_uri.as_deref(),
                Some(self.paths.artwork_cache_dir.as_path()),
            ),
            total_plays: d.play_count,
            total_listen_ms: d.total_listened_ms,
            skip_rate: d.skip_rate,
            first_played_at: d.first_played_epoch,
            last_played_at: d.last_played_epoch,
            top_tracks: d.sub_items.into_iter().map(Into::into).collect(),
            recent_listens: d
                .recent_plays
                .into_iter()
                .map(|r| {
                    RecentListenItemDto::from_item(
                        r,
                        &local_device_id,
                        Some(self.paths.artwork_cache_dir.as_path()),
                    )
                })
                .collect(),
            completion_pct: d.completion_pct,
            front_to_back_completed: d.front_to_back_completed,
        })
    }

    pub fn cmd_search_library_quick(
        &self,
        query: &str,
        limit: u32,
    ) -> Result<QuickSearchResultDto, String> {
        let hits = self
            .db
            .search_library_quick(query, limit.clamp(1, 50))
            .map_err(|e| format!("Failed to search library: {e}"))?;
        let mut tracks = Vec::new();
        let mut artists = Vec::new();
        let mut albums = Vec::new();
        for hit in hits {
            let item = RankedStatItemDto {
                name: hit.name,
                subtitle: hit.subtitle,
                play_count: hit.play_count,
                total_listen_ms: 0,
                artwork_base64: load_artwork_base64(
                    hit.artwork_uri.as_deref(),
                    Some(self.paths.artwork_cache_dir.as_path()),
                ),
                rank_delta: None,
                discovery_tag: None,
            };
            match hit.kind.to_uppercase().as_str() {
                "TRACK" => tracks.push(item),
                "ARTIST" => artists.push(item),
                "ALBUM" => albums.push(item),
                _ => {}
            }
        }
        Ok(QuickSearchResultDto {
            tracks,
            artists,
            albums,
        })
    }

    pub fn cmd_allow_browser_site(&self, domain: &str) {
        let _ = self.tracking.lock().unwrap().allow_browser_site(domain);
    }

    pub fn cmd_block_browser_site(&self, domain: &str) {
        let _ = self.tracking.lock().unwrap().block_browser_site(domain);
    }

    pub fn cmd_remove_browser_site(&self, domain: &str) {
        let _ = self.tracking.lock().unwrap().remove_browser_site(domain);
    }

    pub fn cmd_set_allowed_browser_sites(&self, domains: Vec<String>) {
        let _ = self
            .tracking
            .lock()
            .unwrap()
            .set_allowed_browser_sites(domains);
    }

    pub fn cmd_toggle_mini_player_pref(&self, enabled: Option<bool>) -> Result<bool, String> {
        let next = enabled.unwrap_or_else(|| !self.prefs.get().mini_widget_enabled);
        self.prefs
            .update(|p| {
                p.mini_widget_enabled = next;
            })
            .map_err(|e| format!("Failed to persist mini-player state: {e}"))?;
        Ok(next)
    }

    pub fn parse_mini_player_mode(raw: &str) -> MiniPlayerMode {
        match raw.trim().to_uppercase().as_str() {
            "SLEEVE" | "DOCKED" => MiniPlayerMode::Sleeve,
            _ => MiniPlayerMode::Pill,
        }
    }

    pub fn cmd_set_mini_player_mode(&self, mode: MiniPlayerMode) -> Result<(), String> {
        self.prefs
            .update(|p| {
                p.mini_player_mode = mode;
            })
            .map_err(|e| format!("Failed to persist mini-player mode: {e}"))?;
        Ok(())
    }

    pub fn cmd_import_spotify_extended(&self, paths: &[String]) -> Result<ImportResultDto, String> {
        let mut total_imported = 0usize;
        let mut total_skipped = 0usize;
        for path in paths {
            let content =
                fs::read_to_string(path).map_err(|e| format!("Failed to read {path}: {e}"))?;
            let res = self.db.import_spotify_extended_json(&content)?;
            total_imported += res.imported_count;
            total_skipped += res.skipped_duplicates;
        }
        Ok(ImportResultDto {
            imported_tracks: total_imported,
            imported_events: total_imported,
            skipped_duplicates: total_skipped,
            message: format!(
                "Imported {total_imported} Spotify listens ({total_skipped} duplicates skipped)"
            ),
        })
    }

    pub fn cmd_import_lastfm(&self, path: &str) -> Result<ImportResultDto, String> {
        let content =
            fs::read_to_string(path).map_err(|e| format!("Failed to read {path}: {e}"))?;
        let res = self.db.import_lastfm_export(&content, path)?;
        Ok(res.into())
    }

    pub fn cmd_write_base64_png(&self, data_url: &str, dest: &Path) -> Result<String, String> {
        let trimmed = data_url.trim();
        let b64 = trimmed
            .strip_prefix("data:image/png;base64,")
            .or_else(|| trimmed.split_once(";base64,").map(|(_, rest)| rest))
            .unwrap_or(trimmed);
        let bytes = BASE64_STANDARD
            .decode(b64)
            .map_err(|e| format!("Invalid base64 PNG payload: {e}"))?;
        fs::write(dest, bytes)
            .map_err(|e| format!("Failed to write PNG {}: {e}", dest.display()))?;
        Ok(dest.to_string_lossy().to_string())
    }
}

// ---------------------------------------------------------------------------
// Tauri v2 Event Helpers & All `#[tauri::command]` Wrappers
// ---------------------------------------------------------------------------

#[cfg(feature = "tauri-app")]
pub fn emit_tracking_state(app: &tauri::AppHandle, core: &AppCore) {
    use tauri::Emitter;
    let snap = core.cmd_get_tracking_snapshot();
    let _ = app.emit(EVENT_TRACKING_STATE_CHANGED, snap);
}

#[cfg(feature = "tauri-app")]
pub async fn emit_sync_status(app: &tauri::AppHandle, core: &AppCore) {
    use tauri::Emitter;
    if let Ok(status) = core.cmd_get_sync_status().await {
        let _ = app.emit(EVENT_SYNC_STATUS_CHANGED, status);
    }
}

#[cfg(feature = "tauri-app")]
pub fn emit_library_updated(app: &tauri::AppHandle) {
    use tauri::Emitter;
    let _ = app.emit(EVENT_LIBRARY_UPDATED, ());
}

#[cfg(feature = "tauri-app")]
pub fn emit_prefs_updated(app: &tauri::AppHandle, core: &AppCore) {
    use tauri::Emitter;
    let prefs = core.cmd_get_preferences();
    let _ = app.emit(EVENT_PREFS_UPDATED, prefs);
}

#[cfg(feature = "tauri-app")]
pub mod commands {
    use super::*;
    use crate::tray::tauri_tray::refresh_tray_tooltip;
    use std::sync::Arc;
    use tauri::{AppHandle, State};

    #[tauri::command]
    pub fn get_tracking_snapshot(core: State<'_, Arc<AppCore>>) -> TrackingSnapshotDto {
        core.cmd_get_tracking_snapshot()
    }

    #[tauri::command]
    pub fn toggle_play_pause(core: State<'_, Arc<AppCore>>) {
        core.cmd_toggle_play_pause();
    }

    #[tauri::command]
    pub fn skip_next(core: State<'_, Arc<AppCore>>) {
        core.cmd_skip_next();
    }

    #[tauri::command]
    pub fn skip_previous(core: State<'_, Arc<AppCore>>) {
        core.cmd_skip_previous();
    }

    #[tauri::command]
    pub fn set_tracking_paused(app: AppHandle, core: State<'_, Arc<AppCore>>, paused: bool) {
        let completed = core.cmd_set_tracking_paused(paused);
        refresh_tray_tooltip(&app, &core);
        emit_tracking_state(&app, &core);
        if completed > 0 {
            emit_library_updated(&app);
        }
    }

    #[tauri::command]
    pub fn allow_app(app: AppHandle, core: State<'_, Arc<AppCore>>, app_id: String) {
        core.cmd_allow_app(&app_id);
        emit_tracking_state(&app, &core);
    }

    #[tauri::command]
    pub fn dismiss_suggested_app(app: AppHandle, core: State<'_, Arc<AppCore>>, app_id: String) {
        core.cmd_dismiss_suggested_app(&app_id);
        emit_tracking_state(&app, &core);
    }

    #[tauri::command]
    pub fn remove_allowed_app(app: AppHandle, core: State<'_, Arc<AppCore>>, app_id: String) {
        core.cmd_remove_allowed_app(&app_id);
        emit_tracking_state(&app, &core);
    }

    #[tauri::command]
    pub fn get_today_summary(core: State<'_, Arc<AppCore>>) -> Result<SummaryStatsDto, String> {
        core.cmd_get_today_summary()
    }

    #[tauri::command]
    pub fn get_recent_albums(
        core: State<'_, Arc<AppCore>>,
        limit: u32,
    ) -> Result<Vec<AlbumSummaryDto>, String> {
        core.cmd_get_recent_albums(limit)
    }

    #[tauri::command]
    pub fn get_recent_listens(
        core: State<'_, Arc<AppCore>>,
        limit: u32,
    ) -> Result<Vec<RecentListenItemDto>, String> {
        core.cmd_get_recent_listens(limit)
    }

    #[tauri::command]
    pub fn get_stats(
        core: State<'_, Arc<AppCore>>,
        timeframe: StatsTimeframe,
    ) -> Result<StatsPayloadDto, String> {
        core.cmd_get_stats(timeframe)
    }

    #[tauri::command]
    pub async fn get_sync_status(
        core: State<'_, Arc<AppCore>>,
    ) -> Result<SyncStatusPayloadDto, String> {
        core.cmd_get_sync_status().await
    }

    #[tauri::command]
    pub async fn sync_now(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
    ) -> Result<SyncResultPayloadDto, String> {
        let res = core.cmd_sync_now().await;
        emit_sync_status(&app, &core).await;
        if res.pulled_events > 0 {
            emit_library_updated(&app);
        }
        Ok(res)
    }

    #[tauri::command]
    pub async fn pair_device(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        code: String,
        manual_host_port: Option<String>,
    ) -> Result<SyncPeerInfoDto, String> {
        let peer = core.cmd_pair_device(&code, manual_host_port.as_deref())?;
        emit_sync_status(&app, &core).await;
        Ok(peer)
    }

    #[tauri::command]
    pub async fn remove_sync_peer(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        device_id: String,
    ) -> Result<(), String> {
        core.cmd_remove_sync_peer(&device_id)?;
        emit_sync_status(&app, &core).await;
        Ok(())
    }

    #[tauri::command]
    pub fn get_preferences(core: State<'_, Arc<AppCore>>) -> DesktopPreferences {
        core.cmd_get_preferences()
    }

    #[tauri::command]
    pub fn update_preferences(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        prefs: DesktopPreferences,
    ) -> Result<(), String> {
        core.cmd_update_preferences(prefs)?;
        emit_prefs_updated(&app, &core);
        emit_tracking_state(&app, &core);
        Ok(())
    }

    #[tauri::command]
    pub fn export_json(
        core: State<'_, Arc<AppCore>>,
        path: Option<String>,
    ) -> Result<String, String> {
        core.cmd_export_json(path)
    }

    #[tauri::command]
    pub fn export_csv(
        core: State<'_, Arc<AppCore>>,
        path: Option<String>,
    ) -> Result<String, String> {
        core.cmd_export_csv(path)
    }

    #[tauri::command]
    pub fn export_sqlite(
        core: State<'_, Arc<AppCore>>,
        path: Option<String>,
    ) -> Result<String, String> {
        core.cmd_export_sqlite(path)
    }

    #[tauri::command]
    pub fn import_json(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        path: String,
    ) -> Result<ImportResultDto, String> {
        let res = core.cmd_import_json(&path)?;
        if res.imported_events > 0 {
            emit_library_updated(&app);
        }
        Ok(res)
    }

    #[tauri::command]
    pub fn clean_library(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
    ) -> Result<CleanLibraryResultDto, String> {
        let res = core.cmd_clean_library()?;
        if res.removed_events > 0 || res.removed_tracks > 0 {
            emit_library_updated(&app);
        }
        Ok(res)
    }

    #[tauri::command]
    pub fn query_archive(
        core: State<'_, Arc<AppCore>>,
        query: ArchiveQueryDto,
    ) -> Result<ArchivePageDto, String> {
        core.cmd_query_archive(query)
    }

    #[tauri::command]
    pub fn get_activity_calendar(
        core: State<'_, Arc<AppCore>>,
        days: u32,
    ) -> Result<Vec<CalendarDaySummaryDto>, String> {
        core.cmd_get_activity_calendar(days)
    }

    #[tauri::command]
    pub fn get_day_listens(
        core: State<'_, Arc<AppCore>>,
        date_iso: String,
    ) -> Result<Vec<RecentListenItemDto>, String> {
        core.cmd_get_day_listens(&date_iso)
    }

    #[tauri::command]
    pub fn get_entity_drilldown(
        core: State<'_, Arc<AppCore>>,
        entity_type: EntityKind,
        name: String,
        artist: Option<String>,
        timeframe: Option<StatsTimeframe>,
    ) -> Result<EntityDrilldownDto, String> {
        core.cmd_get_entity_drilldown(entity_type, &name, artist.as_deref(), timeframe)
    }

    #[tauri::command]
    pub fn search_library_quick(
        core: State<'_, Arc<AppCore>>,
        query: String,
        limit: Option<u32>,
    ) -> Result<QuickSearchResultDto, String> {
        core.cmd_search_library_quick(&query, limit.unwrap_or(8))
    }

    #[tauri::command]
    pub fn allow_browser_site(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        domain: String,
    ) {
        core.cmd_allow_browser_site(&domain);
        emit_tracking_state(&app, &core);
        emit_prefs_updated(&app, &core);
    }

    #[tauri::command]
    pub fn block_browser_site(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        domain: String,
    ) {
        core.cmd_block_browser_site(&domain);
        emit_tracking_state(&app, &core);
        emit_prefs_updated(&app, &core);
    }

    #[tauri::command]
    pub fn remove_browser_site(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        domain: String,
    ) {
        core.cmd_remove_browser_site(&domain);
        emit_tracking_state(&app, &core);
        emit_prefs_updated(&app, &core);
    }

    #[tauri::command]
    pub fn set_allowed_browser_sites(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        domains: Vec<String>,
    ) {
        core.cmd_set_allowed_browser_sites(domains);
        emit_tracking_state(&app, &core);
        emit_prefs_updated(&app, &core);
    }

    #[tauri::command]
    pub fn toggle_mini_player(
        _app: AppHandle,
        _core: State<'_, Arc<AppCore>>,
        _enabled: Option<bool>,
    ) -> Result<bool, String> {
        Ok(false)
    }

    #[tauri::command]
    pub fn set_mini_player_mode(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        mode: String,
    ) -> Result<(), String> {
        let parsed = AppCore::parse_mini_player_mode(&mode);
        core.cmd_set_mini_player_mode(parsed)?;
        crate::mini_window::resize_mini_player(&app, parsed);
        emit_prefs_updated(&app, &core);
        Ok(())
    }

    #[tauri::command]
    pub fn pick_file_for_import(
        app: AppHandle,
        kind: Option<String>,
    ) -> Result<Option<String>, String> {
        use tauri_plugin_dialog::DialogExt;
        let kind_norm = kind.unwrap_or_else(|| "json".to_string()).to_lowercase();
        let mut dialog = app.dialog().file();
        dialog = match kind_norm.as_str() {
            "csv" | "lastfm" => dialog.add_filter("Export Files", &["csv", "json"]),
            "sqlite" | "db" => dialog.add_filter("SQLite Database", &["db", "sqlite", "sqlite3"]),
            _ => dialog.add_filter("JSON Files", &["json"]),
        };
        let picked = dialog.blocking_pick_file();
        Ok(picked.and_then(|fp| fp.into_path().ok()).map(|p| p.to_string_lossy().to_string()))
    }

    #[tauri::command]
    pub fn import_spotify_extended(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        paths: Vec<String>,
    ) -> Result<ImportResultDto, String> {
        let res = core.cmd_import_spotify_extended(&paths)?;
        if res.imported_events > 0 {
            emit_library_updated(&app);
        }
        Ok(res)
    }

    #[tauri::command]
    pub fn import_lastfm(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        path: String,
    ) -> Result<ImportResultDto, String> {
        let res = core.cmd_import_lastfm(&path)?;
        if res.imported_events > 0 {
            emit_library_updated(&app);
        }
        Ok(res)
    }

    #[tauri::command]
    pub fn export_with_dialog(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        format: String,
    ) -> Result<Option<String>, String> {
        use tauri_plugin_dialog::DialogExt;
        let fmt = format.trim().to_lowercase();
        let (default_name, filter_name, exts): (&str, &str, &[&str]) = match fmt.as_str() {
            "csv" => ("collecto-export.csv", "CSV Files", &["csv"]),
            "sqlite" | "db" => ("collecto-backup.db", "SQLite Database", &["db", "sqlite"]),
            _ => ("collecto-export.json", "JSON Files", &["json"]),
        };
        let Some(file_path) = app
            .dialog()
            .file()
            .set_file_name(default_name)
            .add_filter(filter_name, exts)
            .blocking_save_file()
        else {
            return Ok(None);
        };
        let dest = file_path
            .into_path()
            .map_err(|e| format!("Invalid save path: {e}"))?;
        let dest_str = dest.to_string_lossy().to_string();
        let saved = match fmt.as_str() {
            "csv" => core.cmd_export_csv(Some(dest_str))?,
            "sqlite" | "db" => core.cmd_export_sqlite(Some(dest_str))?,
            _ => core.cmd_export_json(Some(dest_str))?,
        };
        Ok(Some(saved))
    }

    #[tauri::command]
    pub fn save_png_with_dialog(
        app: AppHandle,
        core: State<'_, Arc<AppCore>>,
        data_url: String,
        default_name: Option<String>,
    ) -> Result<Option<String>, String> {
        use tauri_plugin_dialog::DialogExt;
        let filename = default_name
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("collecto-card.png");
        let Some(file_path) = app
            .dialog()
            .file()
            .set_file_name(filename)
            .add_filter("PNG Image", &["png"])
            .blocking_save_file()
        else {
            return Ok(None);
        };
        let dest = file_path
            .into_path()
            .map_err(|e| format!("Invalid save path: {e}"))?;
        let saved = core.cmd_write_base64_png(&data_url, &dest)?;
        Ok(Some(saved))
    }
}

// ---------------------------------------------------------------------------
// Portable Unit Tests for `AppCore` IPC Methods
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;
    use crate::domain::session_engine::CompletedListenSession;
    use tempfile::TempDir;

    fn make_core() -> (TempDir, AppCore) {
        let dir = TempDir::new().unwrap();
        let paths = DesktopPaths::from_base_dir(dir.path().to_path_buf());
        let core = AppCore::open_with_paths(paths).unwrap();
        (dir, core)
    }

    fn seed_listen(core: &AppCore, title: &str, artist: &str, album: &str, started_at: i64) {
        let session = CompletedListenSession {
            source_package: "Spotify.exe".to_string(),
            raw_title: title.to_string(),
            raw_artist: artist.to_string(),
            album: album.to_string(),
            duration_ms: 240_000,
            artwork_uri: None,
            started_at_epoch: started_at,
            ended_at_epoch: started_at + 200_000,
            actual_listened_ms: 200_000,
            completed_ratio: 0.83,
            was_skipped: false,
            album_artist: Some(artist.to_string()),
            track_number: Some(1),
            album_track_count: Some(10),
            disc_number: Some(1),
        };
        let origin_id = core.prefs.get().device_id;
        core.db
            .record_completed_session(&session, &origin_id)
            .unwrap();
    }

    #[test]
    fn offline_first_local_history_loads_immediately_without_sync() {
        let (_dir, core) = make_core();
        let now = now_epoch_ms();
        seed_listen(&core, "Digital Love", "Daft Punk", "Discovery", now - 60_000);

        let summary = core.cmd_get_today_summary().unwrap();
        assert_eq!(summary.total_plays, 1);
        assert_eq!(summary.total_listen_ms, 200_000);

        let albums = core.cmd_get_recent_albums(10).unwrap();
        assert_eq!(albums.len(), 1);
        assert_eq!(albums[0].album, "Discovery");
        assert_eq!(albums[0].total_listen_ms, 200_000);

        let listens = core.cmd_get_recent_listens(10).unwrap();
        assert_eq!(listens.len(), 1);
        assert_eq!(listens[0].title, "Digital Love");
        assert_eq!(listens[0].source_app_name.as_deref(), Some("Spotify"));

        let stats = core.cmd_get_stats(StatsTimeframe::Today).unwrap();
        assert_eq!(stats.summary.total_plays, 1);
        assert_eq!(stats.hourly_rhythm.len(), 24);
        assert_eq!(stats.top_tracks.len(), 1);
        assert_eq!(stats.top_tracks[0].name, "Digital Love");
    }

    #[test]
    fn preferences_allowlist_and_pause_commands_preserve_sync_identity() {
        let (_dir, core) = make_core();
        let original = core.cmd_get_preferences();
        assert!(!original.device_id.is_empty());
        assert!(!original.shared_secret_base64_url.is_empty());

        let mut updated = original.clone();
        updated.device_id = String::new();
        updated.shared_secret_base64_url = String::new();
        updated.browser_tracking_enabled = true;
        core.cmd_update_preferences(updated).unwrap();

        let reloaded = core.cmd_get_preferences();
        assert_eq!(reloaded.device_id, original.device_id);
        assert_eq!(
            reloaded.shared_secret_base64_url,
            original.shared_secret_base64_url
        );
        assert!(reloaded.browser_tracking_enabled);

        core.cmd_allow_app("CustomPlayer.exe");
        assert!(core
            .cmd_get_preferences()
            .allowed_apps
            .contains("CustomPlayer.exe"));

        core.cmd_remove_allowed_app("CustomPlayer.exe");
        assert!(!core
            .cmd_get_preferences()
            .allowed_apps
            .contains("CustomPlayer.exe"));

        core.cmd_set_tracking_paused(true);
        let snap = core.cmd_get_tracking_snapshot();
        assert!(snap.is_paused_by_user);
        assert_eq!(snap.status, "TRACKING_PAUSED");
    }

    #[tokio::test]
    async fn sync_status_and_pair_remove_peer_round_trip() {
        let (_dir, core) = make_core();
        let status = core.cmd_get_sync_status().await.unwrap();
        assert!(status.qr_uri.starts_with("collecto1://sync?"));
        assert!(status.pasteable_code.starts_with("COLLECTO-CODE1:"));
        assert!(status.peers.is_empty());

        let paired = core
            .cmd_pair_device(&status.pasteable_code, Some("192.168.1.99:9001"))
            .unwrap();
        assert_eq!(paired.host, "192.168.1.99");
        assert_eq!(paired.port, 9001);

        let status_after = core.cmd_get_sync_status().await.unwrap();
        assert_eq!(status_after.peers.len(), 1);

        core.cmd_remove_sync_peer(&paired.device_id).unwrap();
        let status_removed = core.cmd_get_sync_status().await.unwrap();
        assert!(status_removed.peers.is_empty());
    }

    #[test]
    fn export_import_and_clean_library_round_trip() {
        let (dir, core) = make_core();
        let now = now_epoch_ms();
        seed_listen(&core, "Reckoner", "Radiohead", "In Rainbows", now - 30_000);

        let json_path = core.cmd_export_json(None).unwrap();
        assert!(Path::new(&json_path).is_file());

        let csv_path = core.cmd_export_csv(None).unwrap();
        assert!(Path::new(&csv_path).is_file());

        let sqlite_path = core.cmd_export_sqlite(None).unwrap();
        assert!(Path::new(&sqlite_path).is_file());

        // Import into a fresh AppCore
        let dir2 = TempDir::new().unwrap();
        let core2 = AppCore::open_with_paths(DesktopPaths::from_base_dir(dir2.path().to_path_buf()))
            .unwrap();
        let imported = core2.cmd_import_json(&json_path).unwrap();
        assert_eq!(imported.imported_events, 1);

        let cleaned = core2.cmd_clean_library().unwrap();
        assert_eq!(cleaned.removed_events, 0);
        let _ = dir;
    }

    #[test]
    fn v5_5_archive_calendar_drilldown_search_sites_and_mini_player_ipc() {
        let (dir, core) = make_core();
        let now = now_epoch_ms();
        seed_listen(&core, "Digital Love", "Daft Punk", "Discovery", now - 60_000);
        seed_listen(&core, "Aerodynamic", "Daft Punk", "Discovery", now - 30_000);

        // Enriched stats
        let stats = core.cmd_get_stats(StatsTimeframe::SevenDays).unwrap();
        assert!(stats.streak.is_some());
        assert!(stats.streak.as_ref().unwrap().active_today);
        assert!(stats.summary_delta.is_some());
        assert!(stats.peak_hour.is_some());

        // Archive query
        let page = core
            .cmd_query_archive(ArchiveQueryDto {
                search: Some("Digital".to_string()),
                limit: Some(10),
                ..Default::default()
            })
            .unwrap();
        assert_eq!(page.total_count, 1);
        assert_eq!(page.items.len(), 1);
        assert!(page.items[0].is_local_device);
        assert!(!page.has_more);

        // Activity calendar & day listens
        let cal = core.cmd_get_activity_calendar(30).unwrap();
        assert!(!cal.is_empty());
        let day_listens = core.cmd_get_day_listens(&cal[0].date_iso).unwrap();
        assert_eq!(day_listens.len(), 2);

        // Entity drilldown
        let drill = core
            .cmd_get_entity_drilldown(EntityKind::Artist, "Daft Punk", None, None)
            .unwrap();
        assert_eq!(drill.total_plays, 2);
        assert_eq!(drill.top_tracks.len(), 2);

        // Quick search
        let search = core.cmd_search_library_quick("Daft", 8).unwrap();
        assert!(!search.artists.is_empty());

        // Browser site allow / block / remove / set
        core.cmd_allow_browser_site("music.youtube.com");
        assert!(core
            .cmd_get_preferences()
            .allowed_browser_sites
            .contains("music.youtube.com"));
        core.cmd_block_browser_site("youtube.com");
        assert!(core
            .cmd_get_preferences()
            .blocked_browser_sites
            .contains("youtube.com"));
        core.cmd_remove_browser_site("youtube.com");
        assert!(!core
            .cmd_get_preferences()
            .blocked_browser_sites
            .contains("youtube.com"));
        core.cmd_set_allowed_browser_sites(vec!["soundcloud.com".to_string()]);
        assert!(core
            .cmd_get_preferences()
            .allowed_browser_sites
            .contains("soundcloud.com"));

        // Mini-player pref & mode
        assert!(core.cmd_toggle_mini_player_pref(Some(true)).unwrap());
        assert!(!core.cmd_toggle_mini_player_pref(None).unwrap());
        core.cmd_set_mini_player_mode(AppCore::parse_mini_player_mode("SLEEVE"))
            .unwrap();
        assert_eq!(core.cmd_get_preferences().mini_player_mode, MiniPlayerMode::Sleeve);

        // PNG write helper
        let png_path = dir.path().join("card.png");
        let saved = core
            .cmd_write_base64_png("data:image/png;base64,iVBORw0KGgo=", &png_path)
            .unwrap();
        assert!(Path::new(&saved).is_file());
    }
}
