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
                    e.actual_listened_ms, e.completed_ratio, e.was_skipped
             FROM listen_events e
             JOIN tracks t ON t.id = e.track_id
             ORDER BY e.started_at_epoch DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit], |row| {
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
            })
        })?;
        rows.collect()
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
}
