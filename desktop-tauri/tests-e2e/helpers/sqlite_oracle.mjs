import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

export const SQLITE_V4_SCHEMA_SQL = `
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;
PRAGMA user_version = 4;

CREATE TABLE IF NOT EXISTS tracks (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  dedup_key TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  album TEXT,
  genre TEXT,
  duration_ms INTEGER NOT NULL DEFAULT 0,
  artwork_path TEXT,
  created_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS listen_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  event_uuid TEXT NOT NULL UNIQUE,
  track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
  started_at INTEGER NOT NULL,
  ended_at INTEGER NOT NULL,
  duration_ms INTEGER NOT NULL,
  skipped INTEGER NOT NULL DEFAULT 0,
  source_app TEXT,
  device_id TEXT,
  synced_at INTEGER
);

CREATE TABLE IF NOT EXISTS artist_metadata (
  artist_key TEXT PRIMARY KEY,
  display_name TEXT NOT NULL,
  genre TEXT,
  updated_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sync_peers (
  device_id TEXT PRIMARY KEY,
  device_name TEXT NOT NULL,
  host TEXT NOT NULL,
  port INTEGER NOT NULL,
  shared_secret TEXT NOT NULL,
  last_sync_cursor INTEGER NOT NULL DEFAULT 0,
  last_synced_at INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_tracks_dedup_key ON tracks(dedup_key);
CREATE INDEX IF NOT EXISTS idx_tracks_artist ON tracks(artist);
CREATE INDEX IF NOT EXISTS idx_listen_events_started_at ON listen_events(started_at);
CREATE INDEX IF NOT EXISTS idx_listen_events_track_id ON listen_events(track_id);
CREATE INDEX IF NOT EXISTS idx_listen_events_device_id ON listen_events(device_id);
CREATE INDEX IF NOT EXISTS idx_listen_events_synced_at ON listen_events(synced_at);
`;

export function runSqlite(dbPath, sql) {
  const res = spawnSync('sqlite3', [dbPath, sql], {
    encoding: 'utf8',
    maxBuffer: 10 * 1024 * 1024,
  });
  if (!res.error) {
    if (res.status !== 0) {
      throw new Error(`sqlite3 exited with ${res.status}: ${res.stderr || res.stdout}`);
    }
    return res.stdout.trim();
  }
  if (res.error.code !== 'ENOENT') {
    throw new Error(`Failed to run sqlite3: ${res.error.message}`);
  }

  const pyScript = `
import sqlite3, sys
db_path, sql = sys.argv[1], sys.argv[2]
conn = sqlite3.connect(db_path)
try:
    cur = conn.cursor()
    stripped = sql.strip()
    stmts = [s.strip() for s in stripped.split(';') if s.strip()]
    if len(stmts) > 1:
        conn.executescript(sql)
    else:
        cur.execute(sql)
        rows = cur.fetchall()
        for row in rows:
            print('|'.join('' if v is None else str(v) for v in row))
        conn.commit()
finally:
    conn.close()
`;
  for (const pyCmd of ['python', 'python3']) {
    const pyRes = spawnSync(pyCmd, ['-c', pyScript, dbPath, sql], {
      encoding: 'utf8',
      maxBuffer: 10 * 1024 * 1024,
    });
    if (!pyRes.error) {
      if (pyRes.status !== 0) {
        throw new Error(`${pyCmd} sqlite3 exited with ${pyRes.status}: ${pyRes.stderr || pyRes.stdout}`);
      }
      return pyRes.stdout.replace(/\r\n/g, '\n').trim();
    }
  }
  throw new Error(`Failed to run sqlite3: ${res.error.message} (and python/python3 fallback unavailable)`);
}

export function createTempCollectoDir(prefix = 'collecto-e2e-') {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

export function createSqliteV4Db(dbPath) {
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  runSqlite(dbPath, SQLITE_V4_SCHEMA_SQL);
  return dbPath;
}

export function inspectSqliteV4Db(dbPath) {
  const journalMode = runSqlite(dbPath, 'PRAGMA journal_mode;').toLowerCase();
  const userVersion = Number(runSqlite(dbPath, 'PRAGMA user_version;'));
  const tablesRaw = runSqlite(
    dbPath,
    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name;"
  );
  const indicesRaw = runSqlite(
    dbPath,
    "SELECT name FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_%' ORDER BY name;"
  );
  return {
    journalMode,
    userVersion,
    tables: tablesRaw ? tablesRaw.split('\n').filter(Boolean) : [],
    indices: indicesRaw ? indicesRaw.split('\n').filter(Boolean) : [],
  };
}

/**
 * Atomic prefs.json write (write temp file in same dir, then rename) simulating
 * persistent sync identity across PC reboots and MSI updates.
 */
export function writePrefsAtomic(prefsPath, prefsObj) {
  const dir = path.dirname(prefsPath);
  fs.mkdirSync(dir, { recursive: true });
  const tmpPath = `${prefsPath}.tmp.${process.pid}.${Date.now()}`;
  fs.writeFileSync(tmpPath, JSON.stringify(prefsObj, null, 2), 'utf8');
  fs.renameSync(tmpPath, prefsPath);
}

export function readPrefs(prefsPath) {
  return JSON.parse(fs.readFileSync(prefsPath, 'utf8'));
}
