use crate::domain::normalizer::{AdAndPlaceholderFilter, MusicMetadataNormalizer};
use crate::domain::session_engine::CompletedListenSession;
use crate::domain::stats::{
    OverlapDeduplicator, SyncableListenEvent, DEFAULT_OVERLAP_WINDOW_MS,
};
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use base64::Engine;
use chrono::{DateTime, Local, TimeZone, Timelike};
use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};
use uuid::Uuid;

const MAX_SYNC_THUMBNAIL_BYTES: usize = 32_768;
const MAX_SYNC_THUMBNAIL_B64_CHARS: usize = 48_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum StatsTimeframe {
    Today,
    SevenDays,
    ThirtyDays,
    AllTime,
}

impl StatsTimeframe {
    pub fn start_epoch_ms(self, now_epoch_ms: i64) -> i64 {
        if self == Self::AllTime {
            return 0;
        }
        let Some(dt) = DateTime::from_timestamp_millis(now_epoch_ms) else {
            return 0;
        };
        let local = dt.with_timezone(&Local);
        let today = local.date_naive();
        let target_date = match self {
            Self::Today => today,
            Self::SevenDays => today - chrono::Duration::days(6),
            Self::ThirtyDays => today - chrono::Duration::days(29),
            Self::AllTime => return 0,
        };
        let naive_midnight = target_date.and_hms_opt(0, 0, 0).unwrap();
        Local
            .from_local_datetime(&naive_midnight)
            .earliest()
            .map(|d| d.timestamp_millis())
            .unwrap_or(0)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListeningSummary {
    pub total_listened_ms: i64,
    pub play_count: i64,
    pub skipped_count: i64,
    pub skip_rate: f64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RecentListenItem {
    pub event_id: i64,
    pub event_uuid: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub artwork_uri: Option<String>,
    pub source_package: String,
    pub started_at_epoch: i64,
    pub actual_listened_ms: i64,
    pub completed_ratio: f32,
    pub was_skipped: bool,
    #[serde(default)]
    pub origin_device_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AlbumSummary {
    pub album: String,
    pub artist: String,
    pub artwork_uri: Option<String>,
    pub play_count: i64,
    pub total_listened_ms: i64,
    pub last_played_epoch: i64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TrackMissingArtwork {
    pub track_id: i64,
    pub dedup_key: String,
    pub normalized_title: String,
    pub normalized_artist: String,
    pub album: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RankedItem {
    pub title: String,
    pub subtitle: String,
    pub artwork_uri: Option<String>,
    pub play_count: i64,
    pub total_listened_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncListenEventPayload {
    pub event_uuid: String,
    pub origin_device_id: String,
    pub dedup_key: String,
    pub normalized_title: String,
    pub normalized_artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub album_artist: Option<String>,
    #[serde(default)]
    pub genre: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub artwork_thumbnail_base64: Option<String>,
    #[serde(default)]
    pub source_package: String,
    pub started_at_epoch: i64,
    pub ended_at_epoch: i64,
    pub actual_listened_ms: i64,
    #[serde(default)]
    pub completed_ratio: f32,
    #[serde(default)]
    pub was_skipped: bool,
    pub updated_at_epoch: i64,
    #[serde(default)]
    pub track_number: Option<i32>,
    #[serde(default)]
    pub album_track_count: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncPeerRecord {
    pub device_id: String,
    pub device_name: String,
    pub host: String,
    pub port: u16,
    pub shared_secret: String,
    pub last_sync_cursor_epoch: i64,
    pub last_synced_at_epoch: i64,
    pub manual_host_override: Option<String>,
    pub manual_port_override: Option<u16>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportPayload {
    pub schema_version: i32,
    pub exported_at_epoch_ms: i64,
    pub events: Vec<ExportEventRecord>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportEventRecord {
    pub event_uuid: String,
    pub origin_device_id: String,
    #[serde(default)]
    pub dedup_key: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub album_artist: Option<String>,
    #[serde(default)]
    pub genre: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub artwork_uri: Option<String>,
    #[serde(default)]
    pub source_package: String,
    pub started_at_epoch: i64,
    pub ended_at_epoch: i64,
    pub actual_listened_ms: i64,
    #[serde(default)]
    pub completed_ratio: f32,
    #[serde(default)]
    pub was_skipped: bool,
    #[serde(default)]
    pub updated_at_epoch: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ImportResult {
    pub imported_count: usize,
    pub skipped_duplicates: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CleanLibraryResult {
    pub removed_invalid_events: usize,
    pub removed_ad_events: usize,
    pub removed_duplicate_events: usize,
    pub removed_orphan_tracks: usize,
}

fn default_all_filter() -> String {
    "ALL".to_string()
}

fn default_archive_limit() -> u32 {
    50
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ArchiveFilter {
    #[serde(default)]
    pub search: Option<String>,
    #[serde(default = "default_all_filter")]
    pub device_filter: String,
    #[serde(default)]
    pub local_device_id: String,
    #[serde(default)]
    pub source_app: Option<String>,
    #[serde(default = "default_all_filter")]
    pub skipped_filter: String,
    #[serde(default)]
    pub date_from_epoch: Option<i64>,
    #[serde(default)]
    pub date_to_epoch: Option<i64>,
    #[serde(default = "default_archive_limit")]
    pub limit: u32,
    #[serde(default)]
    pub offset: u32,
}

impl Default for ArchiveFilter {
    fn default() -> Self {
        Self {
            search: None,
            device_filter: "ALL".to_string(),
            local_device_id: String::new(),
            source_app: None,
            skipped_filter: "ALL".to_string(),
            date_from_epoch: None,
            date_to_epoch: None,
            limit: 50,
            offset: 0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ArchivePage {
    pub items: Vec<RecentListenItem>,
    pub total_count: i64,
    pub available_sources: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CalendarDaySummary {
    pub date_ymd: String,
    pub total_listened_ms: i64,
    pub play_count: i64,
    pub artwork_uri: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EntityKind {
    Album,
    Artist,
    Track,
    Genre,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EntityDrilldown {
    pub kind: EntityKind,
    pub name: String,
    pub subtitle: Option<String>,
    pub total_listened_ms: i64,
    pub play_count: i64,
    pub skip_rate: f64,
    pub first_played_epoch: Option<i64>,
    pub last_played_epoch: Option<i64>,
    pub artwork_uri: Option<String>,
    pub completion_pct: Option<f64>,
    pub front_to_back_completed: bool,
    pub sub_items: Vec<RankedItem>,
    pub recent_plays: Vec<RecentListenItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QuickSearchHit {
    pub kind: String,
    pub name: String,
    pub subtitle: Option<String>,
    pub artwork_uri: Option<String>,
    pub play_count: i64,
}

pub struct Database {
    db_path: PathBuf,
    artwork_cache_dir: PathBuf,
    conn: Mutex<Connection>,
}

impl Database {
    pub fn open(db_path: PathBuf, artwork_cache_dir: PathBuf) -> rusqlite::Result<Self> {
        if let Some(parent) = db_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let _ = fs::create_dir_all(&artwork_cache_dir);

        let conn = Connection::open(&db_path)?;
        conn.execute_batch(
            "
            PRAGMA journal_mode=WAL;
            PRAGMA foreign_keys=ON;
            PRAGMA busy_timeout=5000;
            PRAGMA user_version=4;

            CREATE TABLE IF NOT EXISTS tracks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                dedup_key TEXT NOT NULL UNIQUE,
                normalized_title TEXT NOT NULL,
                normalized_artist TEXT NOT NULL,
                album TEXT NOT NULL DEFAULT '',
                duration_ms INTEGER NOT NULL DEFAULT 0,
                raw_title TEXT NOT NULL,
                raw_artist TEXT NOT NULL,
                artwork_uri_or_hash TEXT,
                genre TEXT,
                album_track_count INTEGER,
                track_number INTEGER,
                album_artist TEXT
            );
            CREATE UNIQUE INDEX IF NOT EXISTS index_tracks_dedup_key ON tracks(dedup_key);
            CREATE INDEX IF NOT EXISTS index_tracks_normalized_artist ON tracks(normalized_artist);

            CREATE TABLE IF NOT EXISTS listen_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                track_id INTEGER NOT NULL,
                source_package TEXT NOT NULL,
                started_at_epoch INTEGER NOT NULL,
                ended_at_epoch INTEGER NOT NULL,
                actual_listened_ms INTEGER NOT NULL,
                completed_ratio REAL NOT NULL,
                was_skipped INTEGER NOT NULL,
                event_uuid TEXT NOT NULL UNIQUE,
                origin_device_id TEXT NOT NULL,
                updated_at_epoch INTEGER NOT NULL,
                FOREIGN KEY(track_id) REFERENCES tracks(id) ON DELETE CASCADE
            );
            CREATE INDEX IF NOT EXISTS index_listen_events_track_id ON listen_events(track_id);
            CREATE INDEX IF NOT EXISTS index_listen_events_started_at_epoch ON listen_events(started_at_epoch);
            CREATE UNIQUE INDEX IF NOT EXISTS index_listen_events_event_uuid ON listen_events(event_uuid);
            CREATE INDEX IF NOT EXISTS index_listen_events_updated_at_epoch ON listen_events(updated_at_epoch);

            CREATE TABLE IF NOT EXISTS artist_metadata (
                normalized_artist TEXT NOT NULL PRIMARY KEY,
                primary_genre TEXT,
                fetched_at_epoch_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS sync_peers (
                device_id TEXT NOT NULL PRIMARY KEY,
                device_name TEXT NOT NULL,
                host TEXT NOT NULL,
                port INTEGER NOT NULL,
                shared_secret TEXT NOT NULL,
                last_sync_cursor_epoch INTEGER NOT NULL DEFAULT 0,
                last_synced_at_epoch INTEGER NOT NULL DEFAULT 0,
                manual_host_override TEXT,
                manual_port_override INTEGER
            );

            CREATE TABLE IF NOT EXISTS local_identity (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                device_id TEXT NOT NULL,
                shared_secret TEXT NOT NULL
            );
            ",
        )?;
        let _ = conn.execute_batch("PRAGMA wal_checkpoint(PASSIVE);");

        Ok(Self {
            db_path,
            artwork_cache_dir,
            conn: Mutex::new(conn),
        })
    }

    pub fn db_path(&self) -> &Path {
        &self.db_path
    }

    pub fn artwork_cache_dir(&self) -> &Path {
        &self.artwork_cache_dir
    }

    pub fn get_local_identity(&self) -> Option<(String, String)> {
        let conn = self.conn.lock().ok()?;
        conn.query_row(
            "SELECT device_id, shared_secret FROM local_identity WHERE id = 1",
            [],
            |row| Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?)),
        )
        .optional()
        .ok()
        .flatten()
    }

    pub fn save_local_identity(&self, device_id: &str, shared_secret: &str) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO local_identity (id, device_id, shared_secret) VALUES (1, ?1, ?2)
             ON CONFLICT(id) DO UPDATE SET device_id = excluded.device_id, shared_secret = excluded.shared_secret",
            params![device_id, shared_secret],
        )?;
        Ok(())
    }

    fn now_epoch_ms() -> i64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0)
    }

    #[allow(clippy::too_many_arguments)]
    fn upsert_track_tx(
        conn: &Connection,
        dedup_key: &str,
        normalized_title: &str,
        normalized_artist: &str,
        album: &str,
        duration_ms: i64,
        raw_title: &str,
        raw_artist: &str,
        artwork_uri_or_hash: Option<&str>,
        genre: Option<&str>,
        album_track_count: Option<i32>,
        track_number: Option<i32>,
        album_artist: Option<&str>,
    ) -> rusqlite::Result<i64> {
        conn.execute(
            "INSERT INTO tracks (
                dedup_key, normalized_title, normalized_artist, album, duration_ms,
                raw_title, raw_artist, artwork_uri_or_hash, genre,
                album_track_count, track_number, album_artist
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
            ON CONFLICT(dedup_key) DO UPDATE SET
                album = CASE WHEN excluded.album != '' THEN excluded.album ELSE tracks.album END,
                duration_ms = CASE WHEN excluded.duration_ms > 0 THEN excluded.duration_ms ELSE tracks.duration_ms END,
                artwork_uri_or_hash = COALESCE(excluded.artwork_uri_or_hash, tracks.artwork_uri_or_hash),
                genre = COALESCE(excluded.genre, tracks.genre),
                album_track_count = COALESCE(excluded.album_track_count, tracks.album_track_count),
                track_number = COALESCE(excluded.track_number, tracks.track_number),
                album_artist = COALESCE(excluded.album_artist, tracks.album_artist)",
            params![
                dedup_key,
                normalized_title,
                normalized_artist,
                album,
                duration_ms,
                raw_title,
                raw_artist,
                artwork_uri_or_hash,
                genre,
                album_track_count,
                track_number,
                album_artist,
            ],
        )?;
        conn.query_row(
            "SELECT id FROM tracks WHERE dedup_key = ?1",
            params![dedup_key],
            |row| row.get(0),
        )
    }

    pub fn record_completed_session(
        &self,
        session: &CompletedListenSession,
        origin_device_id: &str,
    ) -> rusqlite::Result<String> {
        let norm = MusicMetadataNormalizer::normalize(&session.raw_title, &session.raw_artist);
        let event_uuid = Uuid::new_v4().to_string();
        let updated_at = Self::now_epoch_ms().max(session.ended_at_epoch);

        let conn = self.conn.lock().unwrap();
        let track_id = Self::upsert_track_tx(
            &conn,
            &norm.dedup_key,
            &norm.normalized_title,
            &norm.normalized_artist,
            &session.album,
            session.duration_ms,
            &session.raw_title,
            &session.raw_artist,
            session.artwork_uri.as_deref(),
            None,
            session.album_track_count,
            session.track_number,
            session.album_artist.as_deref(),
        )?;

        conn.execute(
            "INSERT INTO listen_events (
                track_id, source_package, started_at_epoch, ended_at_epoch,
                actual_listened_ms, completed_ratio, was_skipped,
                event_uuid, origin_device_id, updated_at_epoch
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
            ON CONFLICT(event_uuid) DO UPDATE SET
                ended_at_epoch = excluded.ended_at_epoch,
                actual_listened_ms = excluded.actual_listened_ms,
                completed_ratio = excluded.completed_ratio,
                was_skipped = excluded.was_skipped,
                updated_at_epoch = excluded.updated_at_epoch",
            params![
                track_id,
                session.source_package,
                session.started_at_epoch,
                session.ended_at_epoch,
                session.actual_listened_ms,
                session.completed_ratio as f64,
                if session.was_skipped { 1 } else { 0 },
                event_uuid,
                origin_device_id,
                updated_at,
            ],
        )?;
        Ok(event_uuid)
    }

    pub fn get_summary(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
    ) -> rusqlite::Result<ListeningSummary> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let (total_ms, plays, skips): (i64, i64, i64) = conn.query_row(
            "SELECT
                COALESCE(SUM(actual_listened_ms), 0),
                COUNT(*),
                COALESCE(SUM(CASE WHEN was_skipped != 0 THEN 1 ELSE 0 END), 0)
             FROM listen_events
             WHERE started_at_epoch >= ?1",
            params![start],
            |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
        )?;
        let skip_rate = if plays > 0 {
            skips as f64 / plays as f64
        } else {
            0.0
        };
        Ok(ListeningSummary {
            total_listened_ms: total_ms,
            play_count: plays,
            skipped_count: skips,
            skip_rate,
        })
    }

    pub fn get_recent_listens(&self, limit: u32) -> rusqlite::Result<Vec<RecentListenItem>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.id, e.event_uuid, t.normalized_title, t.normalized_artist, t.album,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.actual_listened_ms, e.completed_ratio, e.was_skipped, e.origin_device_id
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             ORDER BY e.started_at_epoch DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit], Self::map_recent_listen_row)?;
        rows.collect()
    }

    fn map_recent_listen_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<RecentListenItem> {
        Ok(RecentListenItem {
            event_id: row.get(0)?,
            event_uuid: row.get(1)?,
            title: row.get(2)?,
            artist: row.get(3)?,
            album: row.get(4)?,
            artwork_uri: row.get(5)?,
            source_package: row.get(6)?,
            started_at_epoch: row.get(7)?,
            actual_listened_ms: row.get(8)?,
            completed_ratio: row.get::<_, f64>(9)? as f32,
            was_skipped: row.get::<_, i64>(10)? != 0,
            origin_device_id: row.get(11)?,
        })
    }

    pub fn get_recent_albums(&self, limit: u32) -> rusqlite::Result<Vec<AlbumSummary>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT
                MAX(t.album) AS album_name,
                MAX(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)) AS artist_name,
                MAX(t.artwork_uri_or_hash) AS artwork,
                COUNT(*) AS play_count,
                COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms,
                MAX(e.started_at_epoch) AS last_played
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE TRIM(t.album) != ''
             GROUP BY LOWER(TRIM(t.album)), LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)))
             ORDER BY last_played DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit], |row| {
            Ok(AlbumSummary {
                album: row.get(0)?,
                artist: row.get(1)?,
                artwork_uri: row.get(2)?,
                play_count: row.get(3)?,
                total_listened_ms: row.get(4)?,
                last_played_epoch: row.get(5)?,
            })
        })?;
        rows.collect()
    }

    pub fn get_top_tracks(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
        limit: u32,
    ) -> rusqlite::Result<Vec<RankedItem>> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT t.normalized_title, t.normalized_artist, MAX(t.artwork_uri_or_hash),
                    COUNT(*) AS plays, COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.started_at_epoch >= ?1
             GROUP BY t.id
             ORDER BY total_ms DESC, plays DESC
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![start, limit], |row| {
            Ok(RankedItem {
                title: row.get(0)?,
                subtitle: row.get(1)?,
                artwork_uri: row.get(2)?,
                play_count: row.get(3)?,
                total_listened_ms: row.get(4)?,
            })
        })?;
        rows.collect()
    }

    pub fn get_top_artists(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
        limit: u32,
    ) -> rusqlite::Result<Vec<RankedItem>> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT MAX(t.normalized_artist), '', MAX(t.artwork_uri_or_hash),
                    COUNT(*) AS plays, COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.started_at_epoch >= ?1
             GROUP BY LOWER(TRIM(t.normalized_artist))
             ORDER BY total_ms DESC, plays DESC
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![start, limit], |row| {
            Ok(RankedItem {
                title: row.get(0)?,
                subtitle: row.get(1)?,
                artwork_uri: row.get(2)?,
                play_count: row.get(3)?,
                total_listened_ms: row.get(4)?,
            })
        })?;
        rows.collect()
    }

    pub fn get_top_albums(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
        limit: u32,
    ) -> rusqlite::Result<Vec<RankedItem>> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT MAX(t.album),
                    MAX(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)),
                    MAX(t.artwork_uri_or_hash),
                    COUNT(*) AS plays,
                    COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.started_at_epoch >= ?1 AND TRIM(t.album) != ''
             GROUP BY LOWER(TRIM(t.album)), LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)))
             ORDER BY total_ms DESC, plays DESC
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![start, limit], |row| {
            Ok(RankedItem {
                title: row.get(0)?,
                subtitle: row.get(1)?,
                artwork_uri: row.get(2)?,
                play_count: row.get(3)?,
                total_listened_ms: row.get(4)?,
            })
        })?;
        rows.collect()
    }

    pub fn get_top_genres(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
        limit: u32,
    ) -> rusqlite::Result<Vec<RankedItem>> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) AS g,
                    '',
                    NULL,
                    COUNT(*) AS plays,
                    COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             LEFT JOIN artist_metadata a ON LOWER(TRIM(a.normalized_artist)) = LOWER(TRIM(t.normalized_artist))
             WHERE e.started_at_epoch >= ?1
               AND COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) IS NOT NULL
             GROUP BY LOWER(g)
             ORDER BY total_ms DESC, plays DESC
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![start, limit], |row| {
            Ok(RankedItem {
                title: row.get(0)?,
                subtitle: row.get(1)?,
                artwork_uri: row.get(2)?,
                play_count: row.get(3)?,
                total_listened_ms: row.get(4)?,
            })
        })?;
        rows.collect()
    }

    pub fn get_hourly_rhythm(
        &self,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
    ) -> rusqlite::Result<[i64; 24]> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT started_at_epoch, actual_listened_ms
             FROM listen_events
             WHERE started_at_epoch >= ?1",
        )?;
        let mut buckets = [0i64; 24];
        let mut rows = stmt.query(params![start])?;
        while let Some(row) = rows.next()? {
            let started: i64 = row.get(0)?;
            let ms: i64 = row.get(1)?;
            if let Some(dt) = DateTime::from_timestamp_millis(started) {
                let h = dt.with_timezone(&Local).hour() as usize;
                if h < 24 {
                    buckets[h] += ms.max(0);
                }
            }
        }
        Ok(buckets)
    }

    pub fn get_sync_events_since(
        &self,
        since_epoch: i64,
    ) -> rusqlite::Result<Vec<SyncListenEventPayload>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.event_uuid, e.origin_device_id, t.dedup_key, t.normalized_title,
                    t.normalized_artist, t.album, t.album_artist, t.genre, t.duration_ms,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.ended_at_epoch, e.actual_listened_ms, e.completed_ratio,
                    e.was_skipped, e.updated_at_epoch, t.track_number, t.album_track_count
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.updated_at_epoch > ?1
             ORDER BY e.updated_at_epoch ASC",
        )?;
        let rows = stmt.query_map(params![since_epoch], |row| {
            let artwork_raw: Option<String> = row.get(9)?;
            let (artwork_url, artwork_thumbnail_base64) = match artwork_raw {
                Some(ref s) if s.starts_with("http://") || s.starts_with("https://") => {
                    (Some(s.clone()), None)
                }
                Some(ref s) if !s.trim().is_empty() => {
                    let b64 = fs::read(s)
                        .ok()
                        .filter(|b| !b.is_empty() && b.len() <= MAX_SYNC_THUMBNAIL_BYTES)
                        .map(|b| BASE64_STANDARD.encode(b));
                    (None, b64)
                }
                _ => (None, None),
            };
            Ok(SyncListenEventPayload {
                event_uuid: row.get(0)?,
                origin_device_id: row.get(1)?,
                dedup_key: row.get(2)?,
                normalized_title: row.get(3)?,
                normalized_artist: row.get(4)?,
                album: row.get(5)?,
                album_artist: row.get(6)?,
                genre: row.get(7)?,
                duration_ms: row.get(8)?,
                artwork_url,
                artwork_thumbnail_base64,
                source_package: row.get(10)?,
                started_at_epoch: row.get(11)?,
                ended_at_epoch: row.get(12)?,
                actual_listened_ms: row.get(13)?,
                completed_ratio: row.get::<_, f64>(14)? as f32,
                was_skipped: row.get::<_, i64>(15)? != 0,
                updated_at_epoch: row.get(16)?,
                track_number: row.get(17)?,
                album_track_count: row.get(18)?,
            })
        })?;
        rows.collect()
    }

    pub fn merge_synced_events(
        &self,
        incoming: &[SyncListenEventPayload],
        overlap_window_ms: Option<i64>,
    ) -> rusqlite::Result<ImportResult> {
        if incoming.is_empty() {
            return Ok(ImportResult {
                imported_count: 0,
                skipped_duplicates: 0,
            });
        }
        let window_ms = overlap_window_ms.unwrap_or(DEFAULT_OVERLAP_WINDOW_MS);
        let mut conn = self.conn.lock().unwrap();

        let dedup_keys: HashSet<&str> = incoming.iter().map(|e| e.dedup_key.as_str()).collect();
        let mut existing_syncable = Vec::new();
        {
            let mut stmt = conn.prepare(
                "SELECT e.event_uuid, t.dedup_key, e.origin_device_id,
                        e.started_at_epoch, e.ended_at_epoch, e.actual_listened_ms,
                        e.updated_at_epoch
                 FROM listen_events e
                 JOIN tracks t ON t.id = e.track_id
                 WHERE t.dedup_key = ?1",
            )?;
            for key in &dedup_keys {
                let rows = stmt.query_map(params![key], |row| {
                    Ok(SyncableListenEvent {
                        event_uuid: row.get(0)?,
                        dedup_key: row.get(1)?,
                        origin_device_id: row.get(2)?,
                        started_at_epoch: row.get(3)?,
                        ended_at_epoch: row.get(4)?,
                        actual_listened_ms: row.get(5)?,
                        updated_at_epoch: row.get(6)?,
                        is_active_output_device: false,
                    })
                })?;
                for r in rows {
                    existing_syncable.push(r?);
                }
            }
        }

        let incoming_by_uuid: HashMap<&str, &SyncListenEventPayload> = incoming
            .iter()
            .map(|e| (e.event_uuid.as_str(), e))
            .collect();

        let incoming_syncable: Vec<SyncableListenEvent> = incoming
            .iter()
            .map(|e| SyncableListenEvent {
                event_uuid: e.event_uuid.clone(),
                dedup_key: e.dedup_key.clone(),
                origin_device_id: e.origin_device_id.clone(),
                started_at_epoch: e.started_at_epoch,
                ended_at_epoch: e.ended_at_epoch,
                actual_listened_ms: e.actual_listened_ms,
                updated_at_epoch: e.updated_at_epoch,
                is_active_output_device: false,
            })
            .collect();

        let merge_res = OverlapDeduplicator::merge(&existing_syncable, &incoming_syncable, window_ms);
        let skipped_duplicates = merge_res.dropped_duplicate_uuids.len();

        let tx = conn.transaction()?;
        for dup_uuid in &merge_res.dropped_duplicate_uuids {
            tx.execute(
                "DELETE FROM listen_events WHERE event_uuid = ?1",
                params![dup_uuid],
            )?;
        }

        let mut imported_count = 0usize;
        for ev in &merge_res.added_or_updated {
            if let Some(payload) = incoming_by_uuid.get(ev.event_uuid.as_str()) {
                let artwork_uri = self.resolve_sync_artwork(payload);
                let track_id = Self::upsert_track_tx(
                    &tx,
                    &payload.dedup_key,
                    &payload.normalized_title,
                    &payload.normalized_artist,
                    &payload.album,
                    payload.duration_ms,
                    &payload.normalized_title,
                    &payload.normalized_artist,
                    artwork_uri.as_deref(),
                    payload.genre.as_deref(),
                    payload.album_track_count,
                    payload.track_number,
                    payload.album_artist.as_deref(),
                )?;
                let completed_ratio = if payload.duration_ms > 0 {
                    (payload.actual_listened_ms as f32 / payload.duration_ms as f32).clamp(0.0, 1.0)
                } else {
                    payload.completed_ratio
                };
                let was_skipped = if payload.duration_ms > 0 {
                    completed_ratio < 0.5
                } else {
                    payload.actual_listened_ms < 30_000
                };
                tx.execute(
                    "INSERT INTO listen_events (
                        track_id, source_package, started_at_epoch, ended_at_epoch,
                        actual_listened_ms, completed_ratio, was_skipped,
                        event_uuid, origin_device_id, updated_at_epoch
                    ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
                    ON CONFLICT(event_uuid) DO UPDATE SET
                        ended_at_epoch = excluded.ended_at_epoch,
                        actual_listened_ms = excluded.actual_listened_ms,
                        completed_ratio = excluded.completed_ratio,
                        was_skipped = excluded.was_skipped,
                        updated_at_epoch = excluded.updated_at_epoch",
                    params![
                        track_id,
                        payload.source_package,
                        payload.started_at_epoch,
                        payload.ended_at_epoch,
                        payload.actual_listened_ms,
                        completed_ratio as f64,
                        if was_skipped { 1 } else { 0 },
                        payload.event_uuid,
                        payload.origin_device_id,
                        payload.updated_at_epoch,
                    ],
                )?;
                imported_count += 1;
            }
        }
        tx.commit()?;

        Ok(ImportResult {
            imported_count,
            skipped_duplicates,
        })
    }

    fn resolve_sync_artwork(&self, payload: &SyncListenEventPayload) -> Option<String> {
        if let Some(ref b64) = payload.artwork_thumbnail_base64 {
            if b64.len() <= MAX_SYNC_THUMBNAIL_B64_CHARS {
                if let Ok(bytes) = BASE64_STANDARD.decode(b64) {
                    if !bytes.is_empty() && bytes.len() <= MAX_SYNC_THUMBNAIL_BYTES {
                        let hash = format!("{:x}", Sha256::digest(payload.dedup_key.as_bytes()));
                        let path = self.artwork_cache_dir.join(format!("sync_{hash}.img"));
                        if fs::write(&path, &bytes).is_ok() {
                            return Some(path.to_string_lossy().into_owned());
                        }
                    }
                }
            }
        }
        payload.artwork_url.clone()
    }

    pub fn get_tracks_missing_artwork(
        &self,
        limit: u32,
    ) -> rusqlite::Result<Vec<TrackMissingArtwork>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT t.id, t.dedup_key, t.normalized_title, t.normalized_artist, t.album
             FROM tracks t
             LEFT JOIN listen_events e ON e.track_id = t.id
             WHERE (t.artwork_uri_or_hash IS NULL OR TRIM(t.artwork_uri_or_hash) = '')
               AND TRIM(t.normalized_title) != ''
               AND TRIM(t.normalized_artist) != ''
               AND LOWER(TRIM(t.normalized_artist)) != 'unknown artist'
             GROUP BY t.id
             ORDER BY COALESCE(MAX(e.started_at_epoch), 0) DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit.clamp(1, 200) as i64], |row| {
            Ok(TrackMissingArtwork {
                track_id: row.get(0)?,
                dedup_key: row.get(1)?,
                normalized_title: row.get(2)?,
                normalized_artist: row.get(3)?,
                album: row.get(4)?,
            })
        })?;
        rows.collect()
    }

    pub fn update_track_artwork(
        &self,
        track_id: i64,
        normalized_artist: &str,
        album: &str,
        artwork_path: &str,
    ) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "UPDATE tracks SET artwork_uri_or_hash = ?1 WHERE id = ?2",
            params![artwork_path, track_id],
        )?;
        // Also populate sibling tracks on the same album that are still missing artwork.
        let clean_album = album.trim();
        let clean_artist = normalized_artist.trim();
        if !clean_album.is_empty() && !clean_artist.is_empty() {
            let _ = conn.execute(
                "UPDATE tracks
                 SET artwork_uri_or_hash = ?1
                 WHERE (artwork_uri_or_hash IS NULL OR TRIM(artwork_uri_or_hash) = '')
                   AND LOWER(TRIM(normalized_artist)) = LOWER(?2)
                   AND LOWER(TRIM(album)) = LOWER(?3)",
                params![artwork_path, clean_artist, clean_album],
            );
        }
        Ok(())
    }

    pub fn upsert_sync_peer(&self, peer: &SyncPeerRecord) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO sync_peers (
                device_id, device_name, host, port, shared_secret,
                last_sync_cursor_epoch, last_synced_at_epoch,
                manual_host_override, manual_port_override
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
            ON CONFLICT(device_id) DO UPDATE SET
                device_name = excluded.device_name,
                host = excluded.host,
                port = excluded.port,
                shared_secret = excluded.shared_secret,
                manual_host_override = COALESCE(excluded.manual_host_override, sync_peers.manual_host_override),
                manual_port_override = COALESCE(excluded.manual_port_override, sync_peers.manual_port_override)",
            params![
                peer.device_id,
                peer.device_name,
                peer.host,
                peer.port as i64,
                peer.shared_secret,
                peer.last_sync_cursor_epoch,
                peer.last_synced_at_epoch,
                peer.manual_host_override,
                peer.manual_port_override.map(|p| p as i64),
            ],
        )?;
        Ok(())
    }

    pub fn get_sync_peers(&self) -> rusqlite::Result<Vec<SyncPeerRecord>> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT device_id, device_name, host, port, shared_secret,
                    last_sync_cursor_epoch, last_synced_at_epoch,
                    manual_host_override, manual_port_override
             FROM sync_peers
             ORDER BY last_synced_at_epoch DESC, device_name ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(SyncPeerRecord {
                device_id: row.get(0)?,
                device_name: row.get(1)?,
                host: row.get(2)?,
                port: row.get::<_, i64>(3)? as u16,
                shared_secret: row.get(4)?,
                last_sync_cursor_epoch: row.get(5)?,
                last_synced_at_epoch: row.get(6)?,
                manual_host_override: row.get(7)?,
                manual_port_override: row.get::<_, Option<i64>>(8)?.map(|p| p as u16),
            })
        })?;
        rows.collect()
    }

    pub fn update_peer_sync_cursor(
        &self,
        device_id: &str,
        cursor_epoch: i64,
        synced_at_epoch: i64,
    ) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "UPDATE sync_peers
             SET last_sync_cursor_epoch = MAX(last_sync_cursor_epoch, ?2),
                 last_synced_at_epoch = ?3
             WHERE device_id = ?1",
            params![device_id, cursor_epoch, synced_at_epoch],
        )?;
        Ok(())
    }

    pub fn delete_sync_peer(&self, device_id: &str) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "DELETE FROM sync_peers WHERE device_id = ?1",
            params![device_id],
        )?;
        Ok(())
    }

    pub fn export_to_json(&self) -> rusqlite::Result<String> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.event_uuid, e.origin_device_id, t.dedup_key, t.normalized_title,
                    t.normalized_artist, t.album, t.album_artist, t.genre, t.duration_ms,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.ended_at_epoch, e.actual_listened_ms, e.completed_ratio,
                    e.was_skipped, e.updated_at_epoch
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             ORDER BY e.started_at_epoch ASC",
        )?;
        let events: Vec<ExportEventRecord> = stmt
            .query_map([], |row| {
                Ok(ExportEventRecord {
                    event_uuid: row.get(0)?,
                    origin_device_id: row.get(1)?,
                    dedup_key: row.get(2)?,
                    title: row.get(3)?,
                    artist: row.get(4)?,
                    album: row.get(5)?,
                    album_artist: row.get(6)?,
                    genre: row.get(7)?,
                    duration_ms: row.get(8)?,
                    artwork_uri: row.get(9)?,
                    source_package: row.get(10)?,
                    started_at_epoch: row.get(11)?,
                    ended_at_epoch: row.get(12)?,
                    actual_listened_ms: row.get(13)?,
                    completed_ratio: row.get::<_, f64>(14)? as f32,
                    was_skipped: row.get::<_, i64>(15)? != 0,
                    updated_at_epoch: Some(row.get(16)?),
                })
            })?
            .collect::<rusqlite::Result<Vec<_>>>()?;

        let payload = ExportPayload {
            schema_version: 4,
            exported_at_epoch_ms: Self::now_epoch_ms(),
            events,
        };
        Ok(serde_json::to_string_pretty(&payload).unwrap_or_else(|_| "{}".to_string()))
    }

    fn csv_escape(field: &str) -> String {
        if field.contains([',', '"', '\n', '\r']) {
            format!("\"{}\"", field.replace('"', "\"\""))
        } else {
            field.to_string()
        }
    }

    pub fn export_to_csv(&self) -> rusqlite::Result<String> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.event_uuid, e.origin_device_id, t.normalized_title, t.normalized_artist,
                    t.album, COALESCE(t.genre, ''), e.source_package, e.started_at_epoch,
                    e.ended_at_epoch, e.actual_listened_ms, e.completed_ratio, e.was_skipped
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             ORDER BY e.started_at_epoch ASC",
        )?;
        let mut out = String::from(
            "event_uuid,origin_device_id,title,artist,album,genre,source_package,started_at_epoch,ended_at_epoch,actual_listened_ms,completed_ratio,was_skipped\n",
        );
        let mut rows = stmt.query([])?;
        while let Some(row) = rows.next()? {
            let uuid: String = row.get(0)?;
            let origin: String = row.get(1)?;
            let title: String = row.get(2)?;
            let artist: String = row.get(3)?;
            let album: String = row.get(4)?;
            let genre: String = row.get(5)?;
            let pkg: String = row.get(6)?;
            let started: i64 = row.get(7)?;
            let ended: i64 = row.get(8)?;
            let actual: i64 = row.get(9)?;
            let ratio: f64 = row.get(10)?;
            let skipped: i64 = row.get(11)?;
            out.push_str(&format!(
                "{},{},{},{},{},{},{},{},{},{},{},{}\n",
                Self::csv_escape(&uuid),
                Self::csv_escape(&origin),
                Self::csv_escape(&title),
                Self::csv_escape(&artist),
                Self::csv_escape(&album),
                Self::csv_escape(&genre),
                Self::csv_escape(&pkg),
                started,
                ended,
                actual,
                ratio,
                skipped != 0
            ));
        }
        Ok(out)
    }

    pub fn export_sqlite(&self, dest_path: &Path) -> rusqlite::Result<()> {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute_batch("PRAGMA wal_checkpoint(TRUNCATE);");
        drop(conn);
        if let Some(parent) = dest_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        fs::copy(&self.db_path, dest_path)
            .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
        Ok(())
    }

    pub fn import_from_json(&self, json_str: &str) -> Result<ImportResult, String> {
        let payload: ExportPayload =
            serde_json::from_str(json_str).map_err(|e| format!("Invalid JSON: {e}"))?;
        let sync_events: Vec<SyncListenEventPayload> = payload
            .events
            .into_iter()
            .map(|ev| {
                let norm = MusicMetadataNormalizer::normalize(&ev.title, &ev.artist);
                let dedup_key = if ev.dedup_key.trim().is_empty() {
                    norm.dedup_key
                } else {
                    ev.dedup_key
                };
                let event_uuid = if ev.event_uuid.trim().is_empty() {
                    Uuid::new_v4().to_string()
                } else {
                    ev.event_uuid
                };
                let origin_device_id = if ev.origin_device_id.trim().is_empty() {
                    "imported".to_string()
                } else {
                    ev.origin_device_id
                };
                SyncListenEventPayload {
                    event_uuid,
                    origin_device_id,
                    dedup_key,
                    normalized_title: norm.normalized_title,
                    normalized_artist: norm.normalized_artist,
                    album: ev.album,
                    album_artist: ev.album_artist,
                    genre: ev.genre,
                    duration_ms: ev.duration_ms,
                    artwork_url: ev.artwork_uri,
                    artwork_thumbnail_base64: None,
                    source_package: ev.source_package,
                    started_at_epoch: ev.started_at_epoch,
                    ended_at_epoch: ev.ended_at_epoch,
                    actual_listened_ms: ev.actual_listened_ms,
                    completed_ratio: ev.completed_ratio,
                    was_skipped: ev.was_skipped,
                    updated_at_epoch: ev.updated_at_epoch.unwrap_or(ev.ended_at_epoch),
                    track_number: None,
                    album_track_count: None,
                }
            })
            .collect();
        self.merge_synced_events(&sync_events, None)
            .map_err(|e| format!("DB error: {e}"))
    }

    pub fn clean_invalid_or_duplicate_events(&self) -> rusqlite::Result<CleanLibraryResult> {
        let mut conn = self.conn.lock().unwrap();
        let tx = conn.transaction()?;

        let removed_invalid_events = tx.execute(
            "DELETE FROM listen_events WHERE actual_listened_ms <= 0 OR ended_at_epoch < started_at_epoch",
            [],
        )?;

        let ad_track_ids: Vec<i64> = {
            let mut stmt = tx.prepare(
                "SELECT id, normalized_title, normalized_artist, album FROM tracks",
            )?;
            let mut ids = Vec::new();
            let mut rows = stmt.query([])?;
            while let Some(row) = rows.next()? {
                let id: i64 = row.get(0)?;
                let title: String = row.get(1)?;
                let artist: String = row.get(2)?;
                let album: String = row.get(3)?;
                if AdAndPlaceholderFilter::is_ad_or_placeholder(&title, &artist, &album, false) {
                    ids.push(id);
                }
            }
            ids
        };

        let mut removed_ad_events = 0usize;
        for id in ad_track_ids {
            let count: i64 = tx
                .query_row(
                    "SELECT COUNT(*) FROM listen_events WHERE track_id = ?1",
                    params![id],
                    |r| r.get(0),
                )
                .optional()?
                .unwrap_or(0);
            removed_ad_events += count as usize;
            tx.execute("DELETE FROM tracks WHERE id = ?1", params![id])?;
        }

        let removed_duplicate_events = tx.execute(
            "DELETE FROM listen_events
             WHERE id NOT IN (
                 SELECT MIN(id)
                 FROM listen_events
                 GROUP BY track_id, started_at_epoch, actual_listened_ms
             )",
            [],
        )?;

        let removed_orphan_tracks = tx.execute(
            "DELETE FROM tracks WHERE id NOT IN (SELECT DISTINCT track_id FROM listen_events)",
            [],
        )?;

        tx.commit()?;
        Ok(CleanLibraryResult {
            removed_invalid_events,
            removed_ad_events,
            removed_duplicate_events,
            removed_orphan_tracks,
        })
    }

    pub fn query_archive(&self, filter: &ArchiveFilter) -> rusqlite::Result<ArchivePage> {
        let conn = self.conn.lock().unwrap();
        let mut conditions: Vec<String> = Vec::new();
        let mut values: Vec<rusqlite::types::Value> = Vec::new();

        if let Some(ref q) = filter.search {
            let trimmed = q.trim().to_lowercase();
            if !trimmed.is_empty() {
                let pattern = format!("%{trimmed}%");
                conditions.push(
                    "(LOWER(t.normalized_title) LIKE ? OR LOWER(t.normalized_artist) LIKE ? OR LOWER(t.album) LIKE ?)"
                        .to_string(),
                );
                values.push(rusqlite::types::Value::Text(pattern.clone()));
                values.push(rusqlite::types::Value::Text(pattern.clone()));
                values.push(rusqlite::types::Value::Text(pattern));
            }
        }

        match filter.device_filter.trim().to_uppercase().as_str() {
            "PC" if !filter.local_device_id.trim().is_empty() => {
                conditions.push("e.origin_device_id = ?".to_string());
                values.push(rusqlite::types::Value::Text(filter.local_device_id.clone()));
            }
            "PHONE" if !filter.local_device_id.trim().is_empty() => {
                conditions.push("e.origin_device_id != ?".to_string());
                values.push(rusqlite::types::Value::Text(filter.local_device_id.clone()));
            }
            _ => {}
        }

        if let Some(ref src) = filter.source_app {
            let trimmed = src.trim();
            if !trimmed.is_empty() && !trimmed.eq_ignore_ascii_case("ALL") {
                conditions.push("e.source_package = ?".to_string());
                values.push(rusqlite::types::Value::Text(trimmed.to_string()));
            }
        }

        match filter.skipped_filter.trim().to_uppercase().as_str() {
            "COMPLETED" => conditions.push("e.was_skipped = 0".to_string()),
            "SKIPPED" => conditions.push("e.was_skipped != 0".to_string()),
            _ => {}
        }

        if let Some(from) = filter.date_from_epoch {
            conditions.push("e.started_at_epoch >= ?".to_string());
            values.push(rusqlite::types::Value::Integer(from));
        }

        if let Some(to) = filter.date_to_epoch {
            conditions.push("e.started_at_epoch <= ?".to_string());
            values.push(rusqlite::types::Value::Integer(to));
        }

        let where_clause = if conditions.is_empty() {
            String::new()
        } else {
            format!("WHERE {}", conditions.join(" AND "))
        };

        let count_sql = format!(
            "SELECT COUNT(*) FROM listen_events e JOIN tracks t ON t.id = e.track_id {where_clause}"
        );
        let total_count: i64 = conn.query_row(
            &count_sql,
            rusqlite::params_from_iter(values.iter()),
            |row| row.get(0),
        )?;

        let limit = filter.limit.clamp(1, 500) as i64;
        let offset = filter.offset as i64;
        let mut page_values = values;
        page_values.push(rusqlite::types::Value::Integer(limit));
        page_values.push(rusqlite::types::Value::Integer(offset));

        let items_sql = format!(
            "SELECT e.id, e.event_uuid, t.normalized_title, t.normalized_artist, t.album,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.actual_listened_ms, e.completed_ratio, e.was_skipped, e.origin_device_id
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             {where_clause}
             ORDER BY e.started_at_epoch DESC
             LIMIT ? OFFSET ?"
        );
        let mut stmt = conn.prepare(&items_sql)?;
        let items = stmt
            .query_map(
                rusqlite::params_from_iter(page_values.iter()),
                Self::map_recent_listen_row,
            )?
            .collect::<rusqlite::Result<Vec<_>>>()?;

        let mut src_stmt = conn.prepare(
            "SELECT DISTINCT source_package
             FROM listen_events
             WHERE TRIM(source_package) != ''
             ORDER BY source_package ASC",
        )?;
        let available_sources = src_stmt
            .query_map([], |row| row.get::<_, String>(0))?
            .collect::<rusqlite::Result<Vec<_>>>()?;

        Ok(ArchivePage {
            items,
            total_count,
            available_sources,
        })
    }

    pub fn get_activity_calendar(
        &self,
        days: u32,
        now_epoch_ms: i64,
    ) -> rusqlite::Result<Vec<CalendarDaySummary>> {
        if days == 0 {
            return Ok(Vec::new());
        }
        let Some(now_dt) = DateTime::from_timestamp_millis(now_epoch_ms) else {
            return Ok(Vec::new());
        };
        let today = now_dt.with_timezone(&Local).date_naive();
        let start_date = today - chrono::Duration::days(days.saturating_sub(1) as i64);
        let start_midnight = start_date.and_hms_opt(0, 0, 0).unwrap();
        let start_epoch = Local
            .from_local_datetime(&start_midnight)
            .earliest()
            .map(|d| d.timestamp_millis())
            .unwrap_or(0);

        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.started_at_epoch, e.actual_listened_ms, t.artwork_uri_or_hash
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.started_at_epoch >= ?1 AND e.started_at_epoch <= ?2
             ORDER BY e.started_at_epoch ASC",
        )?;

        struct DayAccum {
            total_ms: i64,
            play_count: i64,
            best_artwork: Option<(i64, String)>,
        }

        let mut by_day: std::collections::BTreeMap<String, DayAccum> =
            std::collections::BTreeMap::new();
        let mut rows = stmt.query(params![start_epoch, now_epoch_ms])?;
        while let Some(row) = rows.next()? {
            let started: i64 = row.get(0)?;
            let ms: i64 = row.get::<_, i64>(1)?.max(0);
            let artwork: Option<String> = row.get(2)?;
            if let Some(dt) = DateTime::from_timestamp_millis(started) {
                let ymd = dt.with_timezone(&Local).format("%Y-%m-%d").to_string();
                let entry = by_day.entry(ymd).or_insert(DayAccum {
                    total_ms: 0,
                    play_count: 0,
                    best_artwork: None,
                });
                entry.total_ms += ms;
                entry.play_count += 1;
                if let Some(art) = artwork.filter(|s| !s.trim().is_empty()) {
                    let should_replace = match &entry.best_artwork {
                        None => true,
                        Some((best_ms, _)) => ms > *best_ms,
                    };
                    if should_replace {
                        entry.best_artwork = Some((ms, art));
                    }
                }
            }
        }

        Ok(by_day
            .into_iter()
            .map(|(date_ymd, acc)| CalendarDaySummary {
                date_ymd,
                total_listened_ms: acc.total_ms,
                play_count: acc.play_count,
                artwork_uri: acc.best_artwork.map(|(_, a)| a),
            })
            .collect())
    }

    pub fn get_day_listens(&self, date_ymd: &str) -> rusqlite::Result<Vec<RecentListenItem>> {
        let Ok(date) = chrono::NaiveDate::parse_from_str(date_ymd.trim(), "%Y-%m-%d") else {
            return Ok(Vec::new());
        };
        let Some(start_naive) = date.and_hms_opt(0, 0, 0) else {
            return Ok(Vec::new());
        };
        let next_date = date + chrono::Duration::days(1);
        let Some(end_naive) = next_date.and_hms_opt(0, 0, 0) else {
            return Ok(Vec::new());
        };
        let Some(start_epoch) = Local
            .from_local_datetime(&start_naive)
            .earliest()
            .map(|d| d.timestamp_millis())
        else {
            return Ok(Vec::new());
        };
        let Some(end_epoch) = Local
            .from_local_datetime(&end_naive)
            .earliest()
            .map(|d| d.timestamp_millis())
        else {
            return Ok(Vec::new());
        };

        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT e.id, e.event_uuid, t.normalized_title, t.normalized_artist, t.album,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.actual_listened_ms, e.completed_ratio, e.was_skipped, e.origin_device_id
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             WHERE e.started_at_epoch >= ?1 AND e.started_at_epoch < ?2
             ORDER BY e.started_at_epoch DESC",
        )?;
        let rows = stmt.query_map(params![start_epoch, end_epoch], Self::map_recent_listen_row)?;
        rows.collect()
    }

    pub fn get_entity_drilldown(
        &self,
        kind: EntityKind,
        name: &str,
        subtitle: Option<&str>,
        timeframe: StatsTimeframe,
        now_epoch_ms: i64,
    ) -> rusqlite::Result<EntityDrilldown> {
        let start = timeframe.start_epoch_ms(now_epoch_ms);
        let name_trimmed = name.trim();
        let sub_trimmed = subtitle.map(str::trim).filter(|s| !s.is_empty());

        let conn = self.conn.lock().unwrap();
        let mut values: Vec<rusqlite::types::Value> = vec![
            rusqlite::types::Value::Integer(start),
            rusqlite::types::Value::Text(name_trimmed.to_string()),
        ];

        let (join_clause, where_clause) = match kind {
            EntityKind::Album => {
                if let Some(sub) = sub_trimmed {
                    values.push(rusqlite::types::Value::Text(sub.to_string()));
                    (
                        "JOIN tracks t ON t.id = e.track_id",
                        "e.started_at_epoch >= ? AND LOWER(TRIM(t.album)) = LOWER(TRIM(?)) AND LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist))) = LOWER(TRIM(?))",
                    )
                } else {
                    (
                        "JOIN tracks t ON t.id = e.track_id",
                        "e.started_at_epoch >= ? AND LOWER(TRIM(t.album)) = LOWER(TRIM(?))",
                    )
                }
            }
            EntityKind::Artist => (
                "JOIN tracks t ON t.id = e.track_id",
                "e.started_at_epoch >= ? AND LOWER(TRIM(t.normalized_artist)) = LOWER(TRIM(?))",
            ),
            EntityKind::Track => {
                if let Some(sub) = sub_trimmed {
                    values.push(rusqlite::types::Value::Text(sub.to_string()));
                    (
                        "JOIN tracks t ON t.id = e.track_id",
                        "e.started_at_epoch >= ? AND LOWER(TRIM(t.normalized_title)) = LOWER(TRIM(?)) AND LOWER(TRIM(t.normalized_artist)) = LOWER(TRIM(?))",
                    )
                } else {
                    (
                        "JOIN tracks t ON t.id = e.track_id",
                        "e.started_at_epoch >= ? AND LOWER(TRIM(t.normalized_title)) = LOWER(TRIM(?))",
                    )
                }
            }
            EntityKind::Genre => (
                "JOIN tracks t ON t.id = e.track_id LEFT JOIN artist_metadata a ON LOWER(TRIM(a.normalized_artist)) = LOWER(TRIM(t.normalized_artist))",
                "e.started_at_epoch >= ? AND LOWER(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), ''))) = LOWER(TRIM(?))",
            ),
        };

        let agg_sql = format!(
            "SELECT
                COALESCE(SUM(e.actual_listened_ms), 0),
                COUNT(*),
                COALESCE(SUM(CASE WHEN e.was_skipped != 0 THEN 1 ELSE 0 END), 0),
                MIN(e.started_at_epoch),
                MAX(e.started_at_epoch),
                MAX(t.artwork_uri_or_hash)
             FROM listen_events e
             {join_clause}
             WHERE {where_clause}"
        );
        let (
            total_listened_ms,
            play_count,
            skipped_count,
            first_played_epoch,
            last_played_epoch,
            artwork_uri,
        ): (i64, i64, i64, Option<i64>, Option<i64>, Option<String>) = conn.query_row(
            &agg_sql,
            rusqlite::params_from_iter(values.iter()),
            |row| {
                Ok((
                    row.get(0)?,
                    row.get(1)?,
                    row.get(2)?,
                    row.get(3)?,
                    row.get(4)?,
                    row.get(5)?,
                ))
            },
        )?;

        let skip_rate = if play_count > 0 {
            skipped_count as f64 / play_count as f64
        } else {
            0.0
        };

        let (completion_pct, front_to_back_completed) = if kind == EntityKind::Album {
            let comp_sql = format!(
                "SELECT
                    MAX(t.album_track_count),
                    COUNT(DISTINCT CASE WHEN e.was_skipped = 0 THEN COALESCE(t.track_number, t.id) END)
                 FROM listen_events e
                 {join_clause}
                 WHERE {where_clause}"
            );
            let (track_count, completed_tracks): (Option<i64>, i64) = conn.query_row(
                &comp_sql,
                rusqlite::params_from_iter(values.iter()),
                |row| Ok((row.get(0)?, row.get(1)?)),
            )?;
            if let Some(total) = track_count.filter(|&c| c > 0) {
                let pct = ((completed_tracks as f64 / total as f64).clamp(0.0, 1.0)) * 100.0;
                (Some(pct), completed_tracks >= total)
            } else {
                (None, false)
            }
        } else {
            (None, false)
        };

        let sub_items = match kind {
            EntityKind::Album => {
                let sql = format!(
                    "SELECT t.normalized_title, t.normalized_artist, MAX(t.artwork_uri_or_hash),
                            COUNT(*) AS plays, COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
                     FROM listen_events e
                     {join_clause}
                     WHERE {where_clause}
                     GROUP BY t.id
                     ORDER BY COALESCE(t.track_number, 999999) ASC, total_ms DESC
                     LIMIT 50"
                );
                let mut stmt = conn.prepare(&sql)?;
                let rows = stmt.query_map(rusqlite::params_from_iter(values.iter()), |row| {
                    Ok(RankedItem {
                        title: row.get(0)?,
                        subtitle: row.get(1)?,
                        artwork_uri: row.get(2)?,
                        play_count: row.get(3)?,
                        total_listened_ms: row.get(4)?,
                    })
                })?;
                rows.collect::<rusqlite::Result<Vec<_>>>()?
            }
            EntityKind::Artist => {
                let sql = format!(
                    "SELECT t.normalized_title, t.album, MAX(t.artwork_uri_or_hash),
                            COUNT(*) AS plays, COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
                     FROM listen_events e
                     {join_clause}
                     WHERE {where_clause}
                     GROUP BY t.id
                     ORDER BY total_ms DESC, plays DESC
                     LIMIT 30"
                );
                let mut stmt = conn.prepare(&sql)?;
                let rows = stmt.query_map(rusqlite::params_from_iter(values.iter()), |row| {
                    Ok(RankedItem {
                        title: row.get(0)?,
                        subtitle: row.get(1)?,
                        artwork_uri: row.get(2)?,
                        play_count: row.get(3)?,
                        total_listened_ms: row.get(4)?,
                    })
                })?;
                rows.collect::<rusqlite::Result<Vec<_>>>()?
            }
            EntityKind::Genre => {
                let sql = format!(
                    "SELECT MAX(t.normalized_artist), '', MAX(t.artwork_uri_or_hash),
                            COUNT(*) AS plays, COALESCE(SUM(e.actual_listened_ms), 0) AS total_ms
                     FROM listen_events e
                     {join_clause}
                     WHERE {where_clause}
                     GROUP BY LOWER(TRIM(t.normalized_artist))
                     ORDER BY total_ms DESC, plays DESC
                     LIMIT 30"
                );
                let mut stmt = conn.prepare(&sql)?;
                let rows = stmt.query_map(rusqlite::params_from_iter(values.iter()), |row| {
                    Ok(RankedItem {
                        title: row.get(0)?,
                        subtitle: row.get(1)?,
                        artwork_uri: row.get(2)?,
                        play_count: row.get(3)?,
                        total_listened_ms: row.get(4)?,
                    })
                })?;
                rows.collect::<rusqlite::Result<Vec<_>>>()?
            }
            EntityKind::Track => Vec::new(),
        };

        let recent_sql = format!(
            "SELECT e.id, e.event_uuid, t.normalized_title, t.normalized_artist, t.album,
                    t.artwork_uri_or_hash, e.source_package, e.started_at_epoch,
                    e.actual_listened_ms, e.completed_ratio, e.was_skipped, e.origin_device_id
             FROM listen_events e
             {join_clause}
             WHERE {where_clause}
             ORDER BY e.started_at_epoch DESC
             LIMIT 50"
        );
        let mut recent_stmt = conn.prepare(&recent_sql)?;
        let recent_plays = recent_stmt
            .query_map(
                rusqlite::params_from_iter(values.iter()),
                Self::map_recent_listen_row,
            )?
            .collect::<rusqlite::Result<Vec<_>>>()?;

        Ok(EntityDrilldown {
            kind,
            name: name_trimmed.to_string(),
            subtitle: sub_trimmed.map(|s| s.to_string()),
            total_listened_ms,
            play_count,
            skip_rate,
            first_played_epoch,
            last_played_epoch,
            artwork_uri,
            completion_pct,
            front_to_back_completed,
            sub_items,
            recent_plays,
        })
    }

    pub fn load_insight_events(
        &self,
        since_epoch_ms: Option<i64>,
    ) -> rusqlite::Result<Vec<crate::domain::stats::InsightListenEvent>> {
        let start = since_epoch_ms.unwrap_or(0);
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT t.dedup_key, t.normalized_artist, t.album, t.album_artist,
                    COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) AS resolved_genre,
                    t.track_number, t.album_track_count,
                    e.started_at_epoch, e.actual_listened_ms, e.was_skipped
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             LEFT JOIN artist_metadata a ON LOWER(TRIM(a.normalized_artist)) = LOWER(TRIM(t.normalized_artist))
             WHERE e.started_at_epoch >= ?1
             ORDER BY e.started_at_epoch ASC",
        )?;
        let rows = stmt.query_map(params![start], |row| {
            Ok(crate::domain::stats::InsightListenEvent {
                dedup_key: row.get(0)?,
                normalized_artist: row.get(1)?,
                album: row.get(2)?,
                album_artist: row.get(3)?,
                genre: row.get(4)?,
                track_number: row.get(5)?,
                album_track_count: row.get(6)?,
                started_at_epoch: row.get(7)?,
                actual_listened_ms: row.get(8)?,
                was_skipped: row.get::<_, i64>(9)? != 0,
            })
        })?;
        rows.collect()
    }

    pub fn search_library_quick(
        &self,
        query: &str,
        limit: u32,
    ) -> rusqlite::Result<Vec<QuickSearchHit>> {
        let trimmed = query.trim().to_lowercase();
        if trimmed.is_empty() || limit == 0 {
            return Ok(Vec::new());
        }
        let pattern = format!("%{trimmed}%");
        let per_kind_limit = limit.clamp(1, 50) as i64;
        let conn = self.conn.lock().unwrap();
        let mut hits: Vec<QuickSearchHit> = Vec::new();

        // Artists
        {
            let mut stmt = conn.prepare(
                "SELECT MAX(t.normalized_artist), MAX(t.artwork_uri_or_hash), COUNT(*) AS plays
                 FROM listen_events e
                 JOIN tracks t ON t.id = e.track_id
                 WHERE LOWER(t.normalized_artist) LIKE ?1
                 GROUP BY LOWER(TRIM(t.normalized_artist))
                 ORDER BY plays DESC
                 LIMIT ?2",
            )?;
            let rows = stmt.query_map(params![pattern, per_kind_limit], |row| {
                Ok(QuickSearchHit {
                    kind: "ARTIST".to_string(),
                    name: row.get(0)?,
                    subtitle: None,
                    artwork_uri: row.get(1)?,
                    play_count: row.get(2)?,
                })
            })?;
            for r in rows {
                hits.push(r?);
            }
        }

        // Albums
        {
            let mut stmt = conn.prepare(
                "SELECT MAX(t.album),
                        MAX(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)),
                        MAX(t.artwork_uri_or_hash),
                        COUNT(*) AS plays
                 FROM listen_events e
                 JOIN tracks t ON t.id = e.track_id
                 WHERE TRIM(t.album) != '' AND LOWER(t.album) LIKE ?1
                 GROUP BY LOWER(TRIM(t.album)), LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)))
                 ORDER BY plays DESC
                 LIMIT ?2",
            )?;
            let rows = stmt.query_map(params![pattern, per_kind_limit], |row| {
                Ok(QuickSearchHit {
                    kind: "ALBUM".to_string(),
                    name: row.get(0)?,
                    subtitle: Some(row.get(1)?),
                    artwork_uri: row.get(2)?,
                    play_count: row.get(3)?,
                })
            })?;
            for r in rows {
                hits.push(r?);
            }
        }

        // Tracks
        {
            let mut stmt = conn.prepare(
                "SELECT t.normalized_title, t.normalized_artist, MAX(t.artwork_uri_or_hash), COUNT(*) AS plays
                 FROM listen_events e
                 JOIN tracks t ON t.id = e.track_id
                 WHERE LOWER(t.normalized_title) LIKE ?1 OR LOWER(t.normalized_artist) LIKE ?1
                 GROUP BY t.id
                 ORDER BY plays DESC
                 LIMIT ?2",
            )?;
            let rows = stmt.query_map(params![pattern, per_kind_limit], |row| {
                Ok(QuickSearchHit {
                    kind: "TRACK".to_string(),
                    name: row.get(0)?,
                    subtitle: Some(row.get(1)?),
                    artwork_uri: row.get(2)?,
                    play_count: row.get(3)?,
                })
            })?;
            for r in rows {
                hits.push(r?);
            }
        }

        // Genres
        {
            let mut stmt = conn.prepare(
                "SELECT COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) AS g,
                        COUNT(*) AS plays
                 FROM listen_events e
                 JOIN tracks t ON t.id = e.track_id
                 LEFT JOIN artist_metadata a ON LOWER(TRIM(a.normalized_artist)) = LOWER(TRIM(t.normalized_artist))
                 WHERE COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) IS NOT NULL
                   AND LOWER(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), ''))) LIKE ?1
                 GROUP BY LOWER(g)
                 ORDER BY plays DESC
                 LIMIT ?2",
            )?;
            let rows = stmt.query_map(params![pattern, per_kind_limit], |row| {
                Ok(QuickSearchHit {
                    kind: "GENRE".to_string(),
                    name: row.get(0)?,
                    subtitle: None,
                    artwork_uri: None,
                    play_count: row.get(1)?,
                })
            })?;
            for r in rows {
                hits.push(r?);
            }
        }

        hits.sort_by(|a, b| {
            b.play_count
                .cmp(&a.play_count)
                .then_with(|| a.name.cmp(&b.name))
        });
        hits.truncate(limit as usize);
        Ok(hits)
    }

    fn deterministic_event_uuid(prefix: &str, seed: &str) -> String {
        let digest = Sha256::digest(format!("{prefix}|{seed}").as_bytes());
        let hex = format!("{:x}", digest);
        format!(
            "{}-{}-{}-{}-{}",
            &hex[0..8],
            &hex[8..12],
            &hex[12..16],
            &hex[16..20],
            &hex[20..32]
        )
    }

    pub fn import_spotify_extended_json(&self, json_str: &str) -> Result<ImportResult, String> {
        #[derive(Deserialize)]
        struct SpotifyEntry {
            #[serde(default)]
            ts: Option<String>,
            #[serde(default)]
            ms_played: i64,
            #[serde(default)]
            master_metadata_track_name: Option<String>,
            #[serde(default)]
            master_metadata_album_artist_name: Option<String>,
            #[serde(default)]
            master_metadata_album_album_name: Option<String>,
            #[serde(default)]
            episode_name: Option<String>,
            #[serde(default)]
            skipped: Option<bool>,
        }

        let entries: Vec<SpotifyEntry> = serde_json::from_str(json_str)
            .map_err(|e| format!("Invalid Spotify Extended History JSON: {e}"))?;

        let mut sync_events: Vec<SyncListenEventPayload> = Vec::new();
        for entry in entries {
            if entry.ms_played < 1_000 {
                continue;
            }
            if entry
                .episode_name
                .as_deref()
                .map(|s| !s.trim().is_empty())
                .unwrap_or(false)
            {
                continue;
            }
            let Some(track_name) = entry
                .master_metadata_track_name
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
            else {
                continue;
            };
            let artist_name = entry
                .master_metadata_album_artist_name
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .unwrap_or("Unknown Artist");
            let album_name = entry
                .master_metadata_album_album_name
                .as_deref()
                .map(str::trim)
                .unwrap_or("");
            let Some(ts_str) = entry.ts.as_deref().map(str::trim).filter(|s| !s.is_empty()) else {
                continue;
            };
            let Ok(ended_dt) = DateTime::parse_from_rfc3339(ts_str) else {
                continue;
            };
            let ended_at_epoch = ended_dt.timestamp_millis();
            let started_at_epoch = (ended_at_epoch - entry.ms_played).max(0);
            let norm = MusicMetadataNormalizer::normalize(track_name, artist_name);
            let event_uuid = Self::deterministic_event_uuid(
                "spotify-ext",
                &format!("{ts_str}|{}|{}", entry.ms_played, norm.dedup_key),
            );
            let was_skipped = entry.skipped.unwrap_or(entry.ms_played < 30_000);
            sync_events.push(SyncListenEventPayload {
                event_uuid,
                origin_device_id: "spotify-import".to_string(),
                dedup_key: norm.dedup_key,
                normalized_title: norm.normalized_title,
                normalized_artist: norm.normalized_artist,
                album: album_name.to_string(),
                album_artist: None,
                genre: None,
                duration_ms: 0,
                artwork_url: None,
                artwork_thumbnail_base64: None,
                source_package: "Spotify Import".to_string(),
                started_at_epoch,
                ended_at_epoch,
                actual_listened_ms: entry.ms_played,
                completed_ratio: if was_skipped { 0.0 } else { 1.0 },
                was_skipped,
                updated_at_epoch: ended_at_epoch,
                track_number: None,
                album_track_count: None,
            });
        }

        self.merge_synced_events(&sync_events, None)
            .map_err(|e| format!("DB error: {e}"))
    }

    fn parse_csv_line(line: &str) -> Vec<String> {
        let mut fields = Vec::new();
        let mut current = String::new();
        let mut in_quotes = false;
        let mut chars = line.chars().peekable();
        while let Some(c) = chars.next() {
            match c {
                '"' if in_quotes => {
                    if chars.peek() == Some(&'"') {
                        chars.next();
                        current.push('"');
                    } else {
                        in_quotes = false;
                    }
                }
                '"' if !in_quotes && current.is_empty() => {
                    in_quotes = true;
                }
                ',' if !in_quotes => {
                    fields.push(std::mem::take(&mut current));
                }
                '\r' => {}
                other => current.push(other),
            }
        }
        fields.push(current);
        fields
    }

    pub fn import_lastfm_export(
        &self,
        content: &str,
        filename_hint: &str,
    ) -> Result<ImportResult, String> {
        let trimmed = content.trim();
        if trimmed.is_empty() {
            return Ok(ImportResult {
                imported_count: 0,
                skipped_duplicates: 0,
            });
        }

        let is_json = filename_hint.to_lowercase().ends_with(".json")
            || trimmed.starts_with('[')
            || trimmed.starts_with('{');

        let mut raw_scrobbles: Vec<(String, String, String, i64)> = Vec::new();

        if is_json {
            let val: serde_json::Value = serde_json::from_str(trimmed)
                .map_err(|e| format!("Invalid Last.fm JSON: {e}"))?;
            let items: Vec<&serde_json::Value> = if let Some(arr) = val.as_array() {
                arr.iter().collect()
            } else if let Some(arr) = val
                .get("recenttracks")
                .and_then(|r| r.get("track"))
                .and_then(|t| t.as_array())
            {
                arr.iter().collect()
            } else {
                return Err("Unsupported Last.fm JSON structure".to_string());
            };

            for item in items {
                let title = item
                    .get("track")
                    .and_then(|v| v.as_str())
                    .or_else(|| item.get("name").and_then(|v| v.as_str()))
                    .map(str::trim)
                    .unwrap_or("");
                let artist = item
                    .get("artist")
                    .and_then(|v| {
                        v.as_str()
                            .or_else(|| v.get("#text").and_then(|t| t.as_str()))
                            .or_else(|| v.get("name").and_then(|t| t.as_str()))
                    })
                    .map(str::trim)
                    .unwrap_or("");
                let album = item
                    .get("album")
                    .and_then(|v| {
                        v.as_str()
                            .or_else(|| v.get("#text").and_then(|t| t.as_str()))
                    })
                    .map(str::trim)
                    .unwrap_or("");
                let uts_secs = item
                    .get("uts")
                    .and_then(|v| {
                        v.as_i64()
                            .or_else(|| v.as_str().and_then(|s| s.parse::<i64>().ok()))
                    })
                    .or_else(|| {
                        item.get("date")
                            .and_then(|d| d.get("uts"))
                            .and_then(|v| {
                                v.as_i64()
                                    .or_else(|| v.as_str().and_then(|s| s.parse::<i64>().ok()))
                            })
                    });
                if !title.is_empty() && !artist.is_empty() {
                    if let Some(uts) = uts_secs.filter(|&u| u > 0) {
                        raw_scrobbles.push((
                            title.to_string(),
                            artist.to_string(),
                            album.to_string(),
                            uts * 1_000,
                        ));
                    }
                }
            }
        } else {
            // CSV format: detect header or fallback to standard Last.fm column layouts
            let mut lines = trimmed.lines().filter(|l| !l.trim().is_empty());
            let Some(first_line) = lines.next() else {
                return Ok(ImportResult {
                    imported_count: 0,
                    skipped_duplicates: 0,
                });
            };
            let first_fields = Self::parse_csv_line(first_line);
            let lower_first: Vec<String> = first_fields
                .iter()
                .map(|f| f.trim().to_lowercase())
                .collect();

            let has_header = lower_first.iter().any(|h| {
                matches!(
                    h.as_str(),
                    "uts" | "artist" | "track" | "album" | "utc_time" | "date"
                )
            });

            let (uts_idx, artist_idx, album_idx, track_idx) = if has_header {
                let find = |names: &[&str]| -> Option<usize> {
                    lower_first
                        .iter()
                        .position(|h| names.contains(&h.as_str()))
                };
                (
                    find(&["uts", "timestamp", "date_uts"]),
                    find(&["artist", "artist_name"]),
                    find(&["album", "album_name"]),
                    find(&["track", "track_name", "title", "name"]),
                )
            } else if first_fields.len() >= 7 {
                // uts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid
                (Some(0), Some(2), Some(4), Some(6))
            } else {
                // artist,album,track,uts
                (Some(3), Some(0), Some(1), Some(2))
            };

            let mut all_rows: Vec<Vec<String>> = Vec::new();
            if !has_header {
                all_rows.push(first_fields);
            }
            for line in lines {
                all_rows.push(Self::parse_csv_line(line));
            }

            for fields in all_rows {
                let Some(ti) = track_idx else { continue };
                let Some(ai) = artist_idx else { continue };
                let Some(ui) = uts_idx else { continue };
                let title = fields.get(ti).map(|s| s.trim()).unwrap_or("");
                let artist = fields.get(ai).map(|s| s.trim()).unwrap_or("");
                let album = album_idx
                    .and_then(|i| fields.get(i))
                    .map(|s| s.trim())
                    .unwrap_or("");
                let uts_raw = fields.get(ui).map(|s| s.trim()).unwrap_or("");
                if title.is_empty() || artist.is_empty() {
                    continue;
                }
                let epoch_ms = if let Ok(uts) = uts_raw.parse::<i64>() {
                    if uts > 1_000_000_000_000 {
                        uts
                    } else {
                        uts * 1_000
                    }
                } else if let Ok(dt) = DateTime::parse_from_rfc3339(uts_raw) {
                    dt.timestamp_millis()
                } else {
                    continue;
                };
                if epoch_ms > 0 {
                    raw_scrobbles.push((
                        title.to_string(),
                        artist.to_string(),
                        album.to_string(),
                        epoch_ms,
                    ));
                }
            }
        }

        const DEFAULT_SCROBBLE_MS: i64 = 180_000;
        let sync_events: Vec<SyncListenEventPayload> = raw_scrobbles
            .into_iter()
            .map(|(title, artist, album, started_at_epoch)| {
                let norm = MusicMetadataNormalizer::normalize(&title, &artist);
                let event_uuid = Self::deterministic_event_uuid(
                    "lastfm",
                    &format!("{started_at_epoch}|{}", norm.dedup_key),
                );
                let ended_at_epoch = started_at_epoch + DEFAULT_SCROBBLE_MS;
                SyncListenEventPayload {
                    event_uuid,
                    origin_device_id: "lastfm-import".to_string(),
                    dedup_key: norm.dedup_key,
                    normalized_title: norm.normalized_title,
                    normalized_artist: norm.normalized_artist,
                    album,
                    album_artist: None,
                    genre: None,
                    duration_ms: DEFAULT_SCROBBLE_MS,
                    artwork_url: None,
                    artwork_thumbnail_base64: None,
                    source_package: "Last.fm Import".to_string(),
                    started_at_epoch,
                    ended_at_epoch,
                    actual_listened_ms: DEFAULT_SCROBBLE_MS,
                    completed_ratio: 1.0,
                    was_skipped: false,
                    updated_at_epoch: ended_at_epoch,
                    track_number: None,
                    album_track_count: None,
                }
            })
            .collect();

        self.merge_synced_events(&sync_events, None)
            .map_err(|e| format!("DB error: {e}"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::TempDir;

    fn sample_session(title: &str, artist: &str, start: i64, listened_ms: i64) -> CompletedListenSession {
        CompletedListenSession {
            source_package: "Spotify.exe".into(),
            raw_title: title.into(),
            raw_artist: artist.into(),
            album: "Discovery".into(),
            duration_ms: 200_000,
            artwork_uri: None,
            started_at_epoch: start,
            ended_at_epoch: start + listened_ms,
            actual_listened_ms: listened_ms,
            completed_ratio: listened_ms as f32 / 200_000.0,
            was_skipped: listened_ms < 100_000,
            album_artist: None,
            track_number: Some(1),
            album_track_count: Some(14),
            disc_number: Some(1),
        }
    }

    #[test]
    fn schema_pragmas_and_crud_and_export_import() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        // Verify user_version == 4
        {
            let conn = db.conn.lock().unwrap();
            let uv: i64 = conn
                .query_row("PRAGMA user_version;", [], |r| r.get(0))
                .unwrap();
            assert_eq!(uv, 4);
        }

        let now = Database::now_epoch_ms();
        db.record_completed_session(&sample_session("One More Time", "Daft Punk", now - 10_000, 180_000), "pc-1")
            .unwrap();

        let summary = db.get_summary(StatsTimeframe::AllTime, now).unwrap();
        assert_eq!(summary.play_count, 1);
        assert_eq!(summary.total_listened_ms, 180_000);

        let recent = db.get_recent_listens(10).unwrap();
        assert_eq!(recent.len(), 1);
        assert_eq!(recent[0].title, "One More Time");

        let albums = db.get_recent_albums(10).unwrap();
        assert_eq!(albums.len(), 1);
        assert_eq!(albums[0].album, "Discovery");

        let json = db.export_to_json().unwrap();
        assert!(json.contains("\"schemaVersion\": 4"));
        assert!(json.contains("One More Time"));

        let csv = db.export_to_csv().unwrap();
        assert!(csv.starts_with("event_uuid,origin_device_id,title,artist,album,genre,source_package,started_at_epoch,ended_at_epoch,actual_listened_ms,completed_ratio,was_skipped\n"));
        assert!(csv.contains("One More Time"));

        // Export SQLite copy
        let backup_path = dir.path().join("backup.db");
        db.export_sqlite(&backup_path).unwrap();
        assert!(backup_path.exists());

        // Import into a second DB
        let db2 = Database::open(dir.path().join("collecto2.db"), dir.path().join("artwork2")).unwrap();
        let res = db2.import_from_json(&json).unwrap();
        assert_eq!(res.imported_count, 1);
        assert_eq!(db2.get_recent_listens(10).unwrap().len(), 1);
    }

    #[test]
    fn sync_peers_and_merge_dedup_and_clean_library() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let peer = SyncPeerRecord {
            device_id: "android-1".into(),
            device_name: "Pixel".into(),
            host: "192.168.1.50".into(),
            port: 8765,
            shared_secret: "secret".into(),
            last_sync_cursor_epoch: 0,
            last_synced_at_epoch: 0,
            manual_host_override: None,
            manual_port_override: None,
        };
        db.upsert_sync_peer(&peer).unwrap();
        assert_eq!(db.get_sync_peers().unwrap().len(), 1);
        db.update_peer_sync_cursor("android-1", 500, 600).unwrap();
        assert_eq!(db.get_sync_peers().unwrap()[0].last_sync_cursor_epoch, 500);
        db.delete_sync_peer("android-1").unwrap();
        assert!(db.get_sync_peers().unwrap().is_empty());

        // Merge cross-device overlap
        let ev1 = SyncListenEventPayload {
            event_uuid: "u-pc".into(),
            origin_device_id: "pc-1".into(),
            dedup_key: "daft punk::one more time".into(),
            normalized_title: "One More Time".into(),
            normalized_artist: "Daft Punk".into(),
            album: "Discovery".into(),
            album_artist: None,
            genre: Some("Electronic".into()),
            duration_ms: 200_000,
            artwork_url: None,
            artwork_thumbnail_base64: None,
            source_package: "Spotify.exe".into(),
            started_at_epoch: 100_000,
            ended_at_epoch: 280_000,
            actual_listened_ms: 180_000,
            completed_ratio: 0.9,
            was_skipped: false,
            updated_at_epoch: 280_000,
            track_number: None,
            album_track_count: None,
        };
        let ev2 = SyncListenEventPayload {
            event_uuid: "u-phone".into(),
            origin_device_id: "android-1".into(),
            actual_listened_ms: 150_000,
            started_at_epoch: 102_000,
            ended_at_epoch: 252_000,
            updated_at_epoch: 252_000,
            ..ev1.clone()
        };
        let res = db.merge_synced_events(&[ev1, ev2], Some(10_000)).unwrap();
        assert_eq!(res.imported_count, 1);
        assert_eq!(res.skipped_duplicates, 1);

        let clean = db.clean_invalid_or_duplicate_events().unwrap();
        assert_eq!(clean.removed_invalid_events, 0);
    }

    #[test]
    fn save_and_get_local_identity_persists_and_overwrites() {
        let dir = TempDir::new().unwrap();
        let db_path = dir.path().join("collecto.db");
        let artwork_dir = dir.path().join("artwork");

        let db = Database::open(db_path.clone(), artwork_dir.clone()).unwrap();
        assert_eq!(db.get_local_identity(), None);

        db.save_local_identity("pc-abc-123", "secret-v1").unwrap();
        assert_eq!(
            db.get_local_identity(),
            Some(("pc-abc-123".to_string(), "secret-v1".to_string()))
        );

        db.save_local_identity("pc-abc-123", "secret-v2").unwrap();
        assert_eq!(
            db.get_local_identity(),
            Some(("pc-abc-123".to_string(), "secret-v2".to_string()))
        );
        drop(db);

        // Reopen to verify durability
        let db2 = Database::open(db_path, artwork_dir).unwrap();
        assert_eq!(
            db2.get_local_identity(),
            Some(("pc-abc-123".to_string(), "secret-v2".to_string()))
        );
    }

    #[test]
    fn query_archive_filters_and_paginates() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let now = Database::now_epoch_ms();
        let mut s1 = sample_session("One More Time", "Daft Punk", now - 30_000, 180_000);
        s1.source_package = "Spotify.exe".into();
        s1.was_skipped = false;
        db.record_completed_session(&s1, "pc-1").unwrap();

        let mut s2 = sample_session("Harder Better Faster", "Daft Punk", now - 20_000, 20_000);
        s2.source_package = "AppleMusic.exe".into();
        s2.was_skipped = true;
        db.record_completed_session(&s2, "pc-1").unwrap();

        let mut s3 = sample_session("Midnight City", "M83", now - 10_000, 190_000);
        s3.album = "Hurry Up".into();
        s3.source_package = "com.spotify.music".into();
        s3.was_skipped = false;
        db.record_completed_session(&s3, "android-1").unwrap();

        // All
        let all = db
            .query_archive(&ArchiveFilter {
                local_device_id: "pc-1".into(),
                ..Default::default()
            })
            .unwrap();
        assert_eq!(all.total_count, 3);
        assert_eq!(all.items.len(), 3);
        assert_eq!(all.items[0].origin_device_id, "android-1");
        assert_eq!(all.available_sources.len(), 3);

        // Device filter PC vs PHONE
        let pc_only = db
            .query_archive(&ArchiveFilter {
                device_filter: "PC".into(),
                local_device_id: "pc-1".into(),
                ..Default::default()
            })
            .unwrap();
        assert_eq!(pc_only.total_count, 2);

        let phone_only = db
            .query_archive(&ArchiveFilter {
                device_filter: "PHONE".into(),
                local_device_id: "pc-1".into(),
                ..Default::default()
            })
            .unwrap();
        assert_eq!(phone_only.total_count, 1);
        assert_eq!(phone_only.items[0].title, "Midnight City");

        // Search + skipped filter
        let skipped = db
            .query_archive(&ArchiveFilter {
                search: Some("daft".into()),
                skipped_filter: "SKIPPED".into(),
                ..Default::default()
            })
            .unwrap();
        assert_eq!(skipped.total_count, 1);
        assert_eq!(skipped.items[0].title, "Harder Better Faster");

        // Pagination
        let page2 = db
            .query_archive(&ArchiveFilter {
                limit: 1,
                offset: 1,
                ..Default::default()
            })
            .unwrap();
        assert_eq!(page2.total_count, 3);
        assert_eq!(page2.items.len(), 1);
        assert_eq!(page2.items[0].title, "Harder Better Faster");
    }

    #[test]
    fn activity_calendar_and_day_listens() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let now = Database::now_epoch_ms();
        let mut s1 = sample_session("Track A", "Artist A", now - 60_000, 120_000);
        s1.artwork_uri = Some("https://example.com/a.jpg".into());
        db.record_completed_session(&s1, "pc-1").unwrap();

        let mut s2 = sample_session("Track B", "Artist B", now - 30_000, 180_000);
        s2.artwork_uri = Some("https://example.com/b.jpg".into());
        db.record_completed_session(&s2, "pc-1").unwrap();

        let cal = db.get_activity_calendar(7, now).unwrap();
        assert_eq!(cal.len(), 1);
        assert_eq!(cal[0].play_count, 2);
        assert_eq!(cal[0].total_listened_ms, 300_000);
        assert_eq!(cal[0].artwork_uri.as_deref(), Some("https://example.com/b.jpg"));

        let day_listens = db.get_day_listens(&cal[0].date_ymd).unwrap();
        assert_eq!(day_listens.len(), 2);
        assert_eq!(day_listens[0].title, "Track B");
    }

    #[test]
    fn entity_drilldown_and_quick_search_and_insights() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let now = Database::now_epoch_ms();
        let mut t1 = sample_session("Aerodynamic", "Daft Punk", now - 60_000, 180_000);
        t1.album = "Discovery".into();
        t1.track_number = Some(1);
        t1.album_track_count = Some(2);
        db.record_completed_session(&t1, "pc-1").unwrap();

        let mut t2 = sample_session("Digital Love", "Daft Punk", now - 30_000, 190_000);
        t2.album = "Discovery".into();
        t2.track_number = Some(2);
        t2.album_track_count = Some(2);
        db.record_completed_session(&t2, "pc-1").unwrap();

        let album_dd = db
            .get_entity_drilldown(
                EntityKind::Album,
                "Discovery",
                Some("Daft Punk"),
                StatsTimeframe::AllTime,
                now,
            )
            .unwrap();
        assert_eq!(album_dd.play_count, 2);
        assert_eq!(album_dd.total_listened_ms, 370_000);
        assert_eq!(album_dd.completion_pct, Some(100.0));
        assert!(album_dd.front_to_back_completed);
        assert_eq!(album_dd.sub_items.len(), 2);
        assert_eq!(album_dd.recent_plays.len(), 2);

        let artist_dd = db
            .get_entity_drilldown(
                EntityKind::Artist,
                "Daft Punk",
                None,
                StatsTimeframe::AllTime,
                now,
            )
            .unwrap();
        assert_eq!(artist_dd.play_count, 2);
        assert_eq!(artist_dd.sub_items.len(), 2);

        let hits = db.search_library_quick("daft", 10).unwrap();
        assert!(hits.iter().any(|h| h.kind == "ARTIST" && h.name == "Daft Punk"));
        assert!(hits.iter().any(|h| h.kind == "TRACK" && h.name == "Aerodynamic"));

        let insight_events = db.load_insight_events(None).unwrap();
        assert_eq!(insight_events.len(), 2);
    }

    #[test]
    fn import_spotify_extended_json_skips_invalid_and_is_idempotent() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let json = r#"[
            {
                "ts": "2024-05-01T12:00:00Z",
                "ms_played": 210000,
                "master_metadata_track_name": "Instant Crush",
                "master_metadata_album_artist_name": "Daft Punk",
                "master_metadata_album_album_name": "Random Access Memories",
                "episode_name": null,
                "skipped": false
            },
            {
                "ts": "2024-05-01T12:05:00Z",
                "ms_played": 500,
                "master_metadata_track_name": "Too Short",
                "master_metadata_album_artist_name": "Daft Punk"
            },
            {
                "ts": "2024-05-01T12:10:00Z",
                "ms_played": 600000,
                "master_metadata_track_name": null,
                "episode_name": "Some Podcast Episode"
            }
        ]"#;

        let res1 = db.import_spotify_extended_json(json).unwrap();
        assert_eq!(res1.imported_count, 1);

        // Re-importing the exact same file must not duplicate
        let res2 = db.import_spotify_extended_json(json).unwrap();
        assert_eq!(res2.imported_count, 0);
        assert_eq!(db.get_recent_listens(10).unwrap().len(), 1);
    }

    #[test]
    fn import_lastfm_export_csv_and_json_idempotent() {
        let dir = TempDir::new().unwrap();
        let db = Database::open(dir.path().join("collecto.db"), dir.path().join("artwork")).unwrap();

        let csv = "uts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid\n\
                   1714564800,01 May 2024 12:00,Radiohead,,OK Computer,,Paranoid Android,\n";
        let res_csv = db.import_lastfm_export(csv, "scrobbles.csv").unwrap();
        assert_eq!(res_csv.imported_count, 1);
        let res_csv_dup = db.import_lastfm_export(csv, "scrobbles.csv").unwrap();
        assert_eq!(res_csv_dup.imported_count, 0);

        let json = r##"[
            {
                "artist": { "#text": "Radiohead" },
                "name": "Karma Police",
                "album": { "#text": "OK Computer" },
                "date": { "uts": "1714565400" }
            }
        ]"##;
        let res_json = db.import_lastfm_export(json, "recenttracks.json").unwrap();
        assert_eq!(res_json.imported_count, 1);
        assert_eq!(db.get_recent_listens(10).unwrap().len(), 2);
    }
}
