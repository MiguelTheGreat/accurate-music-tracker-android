import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import {
  FRONTEND_API_TAURI_TS,
  frontendSrcPath,
  srcTauriPath,
} from './helpers/paths.mjs';
import { fileExists, readTextFile } from './helpers/runner.mjs';

const REQUIRED_IPC_COMMANDS = [
  'get_tracking_snapshot',
  'toggle_play_pause',
  'skip_next',
  'skip_previous',
  'set_tracking_paused',
  'allow_app',
  'dismiss_suggested_app',
  'remove_allowed_app',
  'get_today_summary',
  'get_recent_albums',
  'get_recent_listens',
  'get_stats',
  'get_sync_status',
  'sync_now',
  'pair_device',
  'remove_sync_peer',
  'get_preferences',
  'update_preferences',
  'export_json',
  'export_csv',
  'export_sqlite',
  'import_json',
  'clean_library',
];

const REQUIRED_IPC_EVENTS = [
  'tracking://state-changed',
  'sync://status-changed',
  'library://updated',
];

describe('Tier 3 — Cross-Feature Combinations', () => {
  it('C01: All Tauri IPC commands & 3 events wired between src/api/tauri.ts and src-tauri/src/lib.rs', () => {
    const libFile = srcTauriPath('lib.rs');
    assert.ok(fileExists(FRONTEND_API_TAURI_TS), `Missing ${FRONTEND_API_TAURI_TS}`);
    assert.ok(fileExists(libFile), `Missing ${libFile}`);

    const tsSrc = readTextFile(FRONTEND_API_TAURI_TS);
    const rsSrc = readTextFile(libFile);

    for (const cmd of REQUIRED_IPC_COMMANDS) {
      assert.ok(tsSrc.includes(cmd), `Frontend api/tauri.ts missing IPC invoke "${cmd}"`);
      assert.ok(rsSrc.includes(cmd), `Backend src-tauri/src/lib.rs missing IPC command "${cmd}"`);
    }

    for (const evt of REQUIRED_IPC_EVENTS) {
      assert.ok(tsSrc.includes(evt), `Frontend api/tauri.ts missing event listener "${evt}"`);
      assert.ok(rsSrc.includes(evt), `Backend src-tauri/src/lib.rs missing event emitter "${evt}"`);
    }
  });

  it('C02: Normalizer + Session Engine + Database pipeline integration', () => {
    const ctrlFile = srcTauriPath('tracking', 'controller.rs');
    assert.ok(fileExists(ctrlFile), `Missing ${ctrlFile}`);
    const src = readTextFile(ctrlFile);
    assert.match(src, /normalizer|normalize/i, 'TrackingController must invoke normalizer');
    assert.match(src, /session_engine|PlaySessionStateMachine/i, 'TrackingController must drive PlaySessionStateMachine');
    assert.match(src, /database|Database/i, 'TrackingController must persist completed listens to Database');
  });

  it('C03: Persistent Identity (prefs.json) + Crypto + Sync Server/Client', () => {
    const serverFile = srcTauriPath('sync', 'server.rs');
    const clientFile = srcTauriPath('sync', 'client.rs');
    assert.ok(fileExists(serverFile), `Missing ${serverFile}`);
    assert.ok(fileExists(clientFile), `Missing ${clientFile}`);
    const combined = readTextFile(serverFile) + '\n' + readTextFile(clientFile);
    assert.match(combined, /crypto|hmac|verify|encrypt|decrypt/i, 'Sync server/client must integrate crypto module');
    assert.match(combined, /merge_synced_events|get_sync_events_since/i, 'Sync server/client must integrate DB sync methods');
  });

  it('C04: Local DB + IPC + Offline-First Home & Stats Screens', () => {
    const homeFile = frontendSrcPath('screens', 'HomeScreen.tsx');
    const statsFile = frontendSrcPath('screens', 'StatsScreen.tsx');
    assert.ok(fileExists(homeFile), `Missing ${homeFile}`);
    assert.ok(fileExists(statsFile), `Missing ${statsFile}`);
    const homeSrc = readTextFile(homeFile);
    const statsSrc = readTextFile(statsFile);
    assert.match(homeSrc, /library:\/\/updated|onLibraryUpdated/i, 'HomeScreen should refresh on library://updated');
    assert.match(statsSrc, /getStats|get_stats/i, 'StatsScreen must load directly from local DB via get_stats');
  });

  it('C05: Shell (App.tsx) + Theme/Accent Preferences IPC', () => {
    const appFile = frontendSrcPath('App.tsx');
    assert.ok(fileExists(appFile), `Missing ${appFile}`);
    const src = readTextFile(appFile);
    assert.match(src, /TitleBar/, 'App.tsx must render frameless TitleBar');
    assert.match(src, /NavigationRail/, 'App.tsx must render NavigationRail');
    assert.match(src, /getPreferences|get_preferences/i, 'App.tsx must load theme/accent preferences on startup');
  });
});
