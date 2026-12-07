import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import path from 'node:path';
import {
  CARGO_TOML_PATH,
  FRONTEND_API_TAURI_TS,
  FRONTEND_LIQUID_GLASS_CSS,
  FRONTEND_PACKAGE_JSON,
  ICONS_DIR,
  RELEASE_WORKFLOW_PATH,
  TAURI_CONF_PATH,
  frontendSrcPath,
  srcTauriPath,
} from './helpers/paths.mjs';
import {
  fileExists,
  readJsonFile,
  readTextFile,
  runCargoTestOnce,
  runFrontendBuildOnce,
} from './helpers/runner.mjs';

function assertFileExists(filePath, label) {
  assert.ok(fileExists(filePath), `Missing ${label}: expected file at ${filePath}`);
}

describe('Tier 1 — Feature Coverage (All 18 Features in PROJECT.md)', () => {
  it('F01: Metadata Normalizer & Ad Filter (domain/normalizer.rs)', () => {
    const file = srcTauriPath('domain', 'normalizer.rs');
    assertFileExists(file, 'F01 normalizer.rs');
    const src = readTextFile(file);
    assert.match(src, /MusicMetadataNormalizer|normalize/i, 'Expected MusicMetadataNormalizer in normalizer.rs');
    assert.match(src, /AdAndPlaceholderFilter|is_ad|placeholder/i, 'Expected AdAndPlaceholderFilter in normalizer.rs');
    assert.match(src, /dedup_key/i, 'Expected dedup_key generation in normalizer.rs');
  });

  it('F02: Play Session State Machine (domain/session_engine.rs)', () => {
    const file = srcTauriPath('domain', 'session_engine.rs');
    assertFileExists(file, 'F02 session_engine.rs');
    const src = readTextFile(file);
    assert.match(src, /PlaySessionStateMachine|SessionEngine/i, 'Expected PlaySessionStateMachine in session_engine.rs');
    assert.match(src, /1_?500|DEBOUNCE/i, 'Expected 1.5s debounce logic in session_engine.rs');
    assert.match(src, /PAUSED|Paused/, 'Expected soft-pause PAUSED state in session_engine.rs');
  });

  it('F03: BrowserMediaGuard (domain/browser_guard.rs)', () => {
    const file = srcTauriPath('domain', 'browser_guard.rs');
    assertFileExists(file, 'F03 browser_guard.rs');
    const src = readTextFile(file);
    assert.match(src, /BrowserMediaGuard/i, 'Expected BrowserMediaGuard in browser_guard.rs');
    assert.match(src, /allowlist|allowed/i, 'Expected custom allowlist support in browser_guard.rs');
    assert.match(src, /suggest/i, 'Expected smart allowlist suggestion support in browser_guard.rs');
  });

  it('F04: Listening Insights & Overlap Deduplicator (domain/stats.rs)', () => {
    const file = srcTauriPath('domain', 'stats.rs');
    assertFileExists(file, 'F04 stats.rs');
    const src = readTextFile(file);
    assert.match(src, /OverlapDeduplicator/i, 'Expected OverlapDeduplicator in stats.rs');
    assert.match(src, /ListeningInsightsCalculator|streak|milestone|rhythm/i, 'Expected insights calculator in stats.rs');
  });

  it('F05: SQLite v4 Database & prefs.json (db/database.rs, db/preferences.rs)', () => {
    const dbFile = srcTauriPath('db', 'database.rs');
    const prefsFile = srcTauriPath('db', 'preferences.rs');
    assertFileExists(dbFile, 'F05 database.rs');
    assertFileExists(prefsFile, 'F05 preferences.rs');
    const dbSrc = readTextFile(dbFile);
    for (const token of ['tracks', 'listen_events', 'artist_metadata', 'sync_peers', 'WAL', 'foreign_keys']) {
      assert.match(dbSrc, new RegExp(token, 'i'), `Expected "${token}" in database.rs`);
    }
    assert.match(dbSrc, /user_version\s*=\s*4|SCHEMA_VERSION.*4/i, 'Expected SQLite user_version=4 in database.rs');
  });

  it('F06: In-Process WinRT SMTC Tracking (tracking/win_smtc.rs, tracking/controller.rs)', () => {
    const smtcFile = srcTauriPath('tracking', 'win_smtc.rs');
    const ctrlFile = srcTauriPath('tracking', 'controller.rs');
    assertFileExists(smtcFile, 'F06 win_smtc.rs');
    assertFileExists(ctrlFile, 'F06 controller.rs');
    const smtcSrc = readTextFile(smtcFile);
    assert.match(smtcSrc, /cfg\(windows\)/, 'Expected #[cfg(windows)] guard in win_smtc.rs');
  });

  it('F07: LAN Sync Crypto & Pairing (sync/crypto.rs, sync/pairing.rs)', () => {
    const cryptoFile = srcTauriPath('sync', 'crypto.rs');
    const pairingFile = srcTauriPath('sync', 'pairing.rs');
    assertFileExists(cryptoFile, 'F07 crypto.rs');
    assertFileExists(pairingFile, 'F07 pairing.rs');
    const cryptoSrc = readTextFile(cryptoFile);
    const pairingSrc = readTextFile(pairingFile);
    assert.match(cryptoSrc, /Aes256Gcm|aes_gcm/i, 'Expected AES-256-GCM in crypto.rs');
    assert.match(cryptoSrc, /Hmac|Sha256/i, 'Expected HMAC-SHA256 in crypto.rs');
    for (const prefix of ['collecto1://sync', 'COLLECTO-SYNC1:', 'collecto-sync1://', 'COLLECTO-CODE1:']) {
      assert.ok(pairingSrc.includes(prefix), `Expected pairing prefix "${prefix}" in pairing.rs`);
    }
  });

  it('F08: LAN Sync HTTP/WS Server, Client & mDNS (sync/server.rs, client.rs, models.rs)', () => {
    const serverFile = srcTauriPath('sync', 'server.rs');
    const clientFile = srcTauriPath('sync', 'client.rs');
    const modelsFile = srcTauriPath('sync', 'models.rs');
    assertFileExists(serverFile, 'F08 server.rs');
    assertFileExists(clientFile, 'F08 client.rs');
    assertFileExists(modelsFile, 'F08 models.rs');
    const serverSrc = readTextFile(serverFile);
    for (const route of ['/sync/ping', '/sync/delta', '/sync/live']) {
      assert.ok(serverSrc.includes(route), `Expected route "${route}" in server.rs`);
    }
    const combined = serverSrc + '\n' + readTextFile(clientFile);
    assert.ok(combined.includes('_collecto._tcp.local.'), 'Expected mDNS service _collecto._tcp.local.');
  });

  it('F09: Liquid Glass Design System & Shell (liquid-glass.css, TitleBar, NavigationRail, BrandIcon)', () => {
    assertFileExists(FRONTEND_LIQUID_GLASS_CSS, 'F09 liquid-glass.css');
    assertFileExists(frontendSrcPath('components', 'TitleBar.tsx'), 'F09 TitleBar.tsx');
    assertFileExists(frontendSrcPath('components', 'NavigationRail.tsx'), 'F09 NavigationRail.tsx');
    assertFileExists(frontendSrcPath('components', 'BrandIcon.tsx'), 'F09 BrandIcon.tsx');
    const css = readTextFile(FRONTEND_LIQUID_GLASS_CSS);
    assert.match(css, /#000000|#000\b/, 'Expected AMOLED #000000 theme token in liquid-glass.css');
    assert.match(css, /backdrop-filter/i, 'Expected backdrop-filter glass effect in liquid-glass.css');
  });

  it('F10: Home Screen (screens/HomeScreen.tsx)', () => {
    const file = frontendSrcPath('screens', 'HomeScreen.tsx');
    assertFileExists(file, 'F10 HomeScreen.tsx');
    const src = readTextFile(file);
    assert.match(src, /toggle_play_pause|togglePlayPause/i, 'Expected play/pause control in HomeScreen.tsx');
    assert.match(src, /get_today_summary|getTodaySummary/i, 'Expected Today summary in HomeScreen.tsx');
    assert.match(src, /get_recent_albums|getRecentAlbums/i, 'Expected recent albums carousel in HomeScreen.tsx');
    assert.match(src, /get_recent_listens|getRecentListens/i, 'Expected recent listens in HomeScreen.tsx');
  });

  it('F11: Stats Screen (screens/StatsScreen.tsx)', () => {
    const file = frontendSrcPath('screens', 'StatsScreen.tsx');
    assertFileExists(file, 'F11 StatsScreen.tsx');
    const src = readTextFile(file);
    for (const tf of ['TODAY', 'SEVEN_DAYS', 'THIRTY_DAYS', 'ALL_TIME']) {
      assert.ok(src.includes(tf), `Expected timeframe "${tf}" in StatsScreen.tsx`);
    }
    assert.match(src, /hourlyRhythm|24/, 'Expected 24-hour listening rhythm in StatsScreen.tsx');
  });

  it('F12: Sync Screen (screens/SyncScreen.tsx)', () => {
    const file = frontendSrcPath('screens', 'SyncScreen.tsx');
    assertFileExists(file, 'F12 SyncScreen.tsx');
    const src = readTextFile(file);
    assert.match(src, /qrUri|QR/i, 'Expected QR code display in SyncScreen.tsx');
    assert.match(src, /pasteableCode|COLLECTO-CODE1/i, 'Expected copyable pairing code in SyncScreen.tsx');
    assert.match(src, /pair_device|pairDevice/i, 'Expected manual pair_device in SyncScreen.tsx');
    assert.match(src, /sync_now|syncNow/i, 'Expected Sync Now action in SyncScreen.tsx');
  });

  it('F13: Settings Screen (screens/SettingsScreen.tsx)', () => {
    const file = frontendSrcPath('screens', 'SettingsScreen.tsx');
    assertFileExists(file, 'F13 SettingsScreen.tsx');
    const src = readTextFile(file);
    assert.match(src, /export_json|exportJson/i, 'Expected JSON export in SettingsScreen.tsx');
    assert.match(src, /export_csv|exportCsv/i, 'Expected CSV export in SettingsScreen.tsx');
    assert.match(src, /export_sqlite|exportSqlite/i, 'Expected SQLite export in SettingsScreen.tsx');
    assert.match(src, /import_json|importJson/i, 'Expected JSON import in SettingsScreen.tsx');
    assert.match(src, /clean_library|cleanLibrary/i, 'Expected Clean Library in SettingsScreen.tsx');
  });

  it('F14: Tauri v2 IPC, Tray, Startup & Packaging (tauri.conf.json, icons, tray.rs, startup.rs)', () => {
    assertFileExists(TAURI_CONF_PATH, 'F14 tauri.conf.json');
    assertFileExists(srcTauriPath('tray.rs'), 'F14 tray.rs');
    assertFileExists(srcTauriPath('startup.rs'), 'F14 startup.rs');
    assertFileExists(path.join(ICONS_DIR, 'collecto-icon.ico'), 'F14 collecto-icon.ico');
    assertFileExists(path.join(ICONS_DIR, 'collecto-icon.png'), 'F14 collecto-icon.png');

    const conf = readJsonFile(TAURI_CONF_PATH);
    const confStr = JSON.stringify(conf);
    assert.ok(
      confStr.includes('9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10'),
      'Expected MSI upgradeCode 9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10 in tauri.conf.json'
    );
    assert.ok(confStr.includes('perUser'), 'Expected perUser WiX installMode in tauri.conf.json');
    assert.ok(confStr.includes('collecto-icon.ico'), 'Expected collecto-icon.ico referenced in tauri.conf.json');
  });

  it('F15: CI Cutover (.github/workflows/release-desktop.yml builds Tauri)', () => {
    assertFileExists(RELEASE_WORKFLOW_PATH, 'F15 release-desktop.yml');
    const yml = readTextFile(RELEASE_WORKFLOW_PATH);
    assert.ok(yml.includes('desktop-tauri'), 'Expected release-desktop.yml to build desktop-tauri/');
    assert.ok(yml.includes('windows-x64.msi'), 'Expected MSI artifact naming in release-desktop.yml');
    assert.ok(yml.includes('windows-x64-portable.zip'), 'Expected portable ZIP artifact naming in release-desktop.yml');
  });

  it('F16: Persistent Sync Identity Across Reboots/Updates (db/preferences.rs)', () => {
    const prefsFile = srcTauriPath('db', 'preferences.rs');
    assertFileExists(prefsFile, 'F16 preferences.rs');
    const src = readTextFile(prefsFile);
    assert.match(src, /device_id|deviceId/, 'Expected deviceId persistence in preferences.rs');
    assert.match(src, /shared_secret|sharedSecretBase64Url/, 'Expected sharedSecret persistence in preferences.rs');
    assert.match(src, /rename|tmp|atomic/i, 'Expected atomic file write (temp + rename) in preferences.rs');
  });

  it('F17: Auto-Sync on Startup / After Update (lib.rs / sync)', () => {
    const libFile = srcTauriPath('lib.rs');
    assertFileExists(libFile, 'F17 lib.rs');
    const src = readTextFile(libFile);
    assert.match(src, /sync/i, 'Expected auto-sync startup wiring in lib.rs');
  });

  it('F18: Offline-First Immediate Local History Load (HomeScreen.tsx & api/tauri.ts)', () => {
    assertFileExists(FRONTEND_API_TAURI_TS, 'F18 api/tauri.ts');
    const homeFile = frontendSrcPath('screens', 'HomeScreen.tsx');
    assertFileExists(homeFile, 'F18 HomeScreen.tsx');
    const src = readTextFile(homeFile);
    assert.match(src, /useEffect/, 'Expected useEffect mount load in HomeScreen.tsx');
    assert.match(src, /getTodaySummary|get_today_summary/, 'Expected immediate local DB history load on mount');
  });

  it('Rust Crate Compilation & Unit Tests (`cargo test`)', () => {
    assertFileExists(CARGO_TOML_PATH, 'src-tauri/Cargo.toml');
    const res = runCargoTestOnce();
    assert.equal(
      res.status,
      0,
      `cargo test failed (exit ${res.status}):\n${res.stdout}\n${res.stderr}`
    );
  });

  it('Frontend TypeScript & Vite Production Build (`npm run build`)', () => {
    assertFileExists(FRONTEND_PACKAGE_JSON, 'desktop-tauri/package.json');
    const res = runFrontendBuildOnce();
    assert.equal(
      res.status,
      0,
      `npm run build failed (exit ${res.status}):\n${res.stdout}\n${res.stderr}`
    );
  });
});
