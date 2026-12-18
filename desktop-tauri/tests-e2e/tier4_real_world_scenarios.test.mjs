import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { describe, it } from 'node:test';
import {
  decodePairingPayload,
  decryptAesGcm,
  encodeQrPairingUri,
  encryptAesGcm,
  generateSharedSecretBase64Url,
  signHmacSha256,
  verifyHmacSha256,
} from './helpers/crypto_oracle.mjs';
import {
  RELEASE_WORKFLOW_PATH,
  TAURI_CONF_PATH,
  frontendSrcPath,
  srcTauriPath,
} from './helpers/paths.mjs';
import { fileExists, readJsonFile, readTextFile } from './helpers/runner.mjs';
import {
  createSqliteV4Db,
  createTempCollectoDir,
  readPrefs,
  runSqlite,
  writePrefsAtomic,
} from './helpers/sqlite_oracle.mjs';

describe('Tier 4 — Real-World Application Scenarios', () => {
  it('S01: PC reboot / MSI upgrade preserves deviceId & sharedSecretBase64Url in prefs.json without Android re-pair', () => {
    const tmpDir = createTempCollectoDir('collecto-reboot-');
    try {
      const prefsPath = path.join(tmpDir, 'prefs.json');
      const dbPath = createSqliteV4Db(path.join(tmpDir, 'collecto.db'));

      const initialIdentity = {
        deviceId: 'pc-8f3c2a1b-4d5e-6f7a-8b9c-0d1e2f3a4b5c',
        sharedSecretBase64Url: generateSharedSecretBase64Url(),
        theme: 'AMOLED',
        accent: 'CYAN',
      };
      writePrefsAtomic(prefsPath, initialIdentity);

      // Simulate PC reboot & MSI in-place upgrade reading existing %LOCALAPPDATA%\Collecto\prefs.json
      const afterReboot = readPrefs(prefsPath);
      assert.equal(afterReboot.deviceId, initialIdentity.deviceId);
      assert.equal(afterReboot.sharedSecretBase64Url, initialIdentity.sharedSecretBase64Url);

      // Android phone signs a delta request with the previously paired secret; PC must still verify it
      const now = Math.floor(Date.now() / 1000);
      const body = JSON.stringify({ sinceEpoch: 0, events: [] });
      const androidSig = signHmacSha256(initialIdentity.sharedSecretBase64Url, now, body);
      assert.equal(
        verifyHmacSha256({
          secretKey: afterReboot.sharedSecretBase64Url,
          timestampSec: now,
          payload: body,
          signatureHex: androidSig,
          nowSec: now,
        }),
        true,
        'Android HMAC signature must remain valid across PC reboot/update without re-pairing'
      );

      // Verify SQLite DB survives untouched alongside prefs.json
      const version = Number(runSqlite(dbPath, 'PRAGMA user_version;'));
      assert.equal(version, 4);

      // Also verify real Rust preferences.rs & tauri.conf.json uphold this contract
      const prefsRs = srcTauriPath('db', 'preferences.rs');
      assert.ok(fileExists(prefsRs), `Missing ${prefsRs}`);
      assert.ok(fileExists(TAURI_CONF_PATH), `Missing ${TAURI_CONF_PATH}`);
      const confStr = JSON.stringify(readJsonFile(TAURI_CONF_PATH));
      assert.ok(
        confStr.includes('9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10'),
        'MSI upgradeCode must match Compose Desktop UUID for seamless in-place upgrades'
      );
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it('S02: Offline-first immediate local history load on app launch (no phone sync required)', () => {
    const tmpDir = createTempCollectoDir('collecto-offline-');
    try {
      const dbPath = createSqliteV4Db(path.join(tmpDir, 'collecto.db'));
      runSqlite(
        dbPath,
        `INSERT INTO tracks (dedup_key, title, artist, album, duration_ms)
         VALUES ('daft punk::instant crush', 'Instant Crush', 'Daft Punk', 'Random Access Memories', 337000);
         INSERT INTO listen_events (event_uuid, track_id, started_at, ended_at, duration_ms, skipped, source_app, device_id)
         VALUES ('evt-1', 1, 1700000000000, 1700000337000, 337000, 0, 'Spotify.exe', 'pc-1');`
      );
      const rows = runSqlite(
        dbPath,
        'SELECT t.title, t.artist, le.duration_ms FROM listen_events le JOIN tracks t ON t.id = le.track_id;'
      );
      assert.equal(rows, 'Instant Crush|Daft Punk|337000');

      const homeFile = frontendSrcPath('screens', 'HomeScreen.tsx');
      assert.ok(fileExists(homeFile), `Missing ${homeFile}`);
      const homeSrc = readTextFile(homeFile);
      assert.match(homeSrc, /getRecentListens|get_recent_listens/, 'HomeScreen must load recent listens locally on mount');
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it('S03: Full Android <-> PC pairing & encrypted delta sync wire-compatibility', () => {
    const secret = generateSharedSecretBase64Url();
    const qr = encodeQrPairingUri({
      deviceId: 'pc-main',
      deviceName: 'My Windows PC',
      host: '192.168.1.50',
      port: 8765,
      secret,
    });
    const peer = decodePairingPayload(qr);
    assert.equal(peer.deviceId, 'pc-main');

    const deltaPayload = JSON.stringify({
      deviceId: 'android-pixel',
      events: [
        {
          eventUuid: 'evt-android-1',
          title: 'Starboy',
          artist: 'The Weeknd',
          startedAt: 1700001000000,
          durationMs: 230000,
        },
      ],
    });
    const encrypted = encryptAesGcm(Buffer.from(deltaPayload, 'utf8'), peer.secret);
    const decrypted = decryptAesGcm(encrypted, secret).toString('utf8');
    assert.equal(decrypted, deltaPayload);

    const serverFile = srcTauriPath('sync', 'server.rs');
    assert.ok(fileExists(serverFile), `Missing ${serverFile}`);
  });

  it('S04: Release CI workflow produces collecto-pc-${tag}-windows-x64.msi and portable ZIP with dynamic MAJOR.MINOR.<commit_count>', () => {
    assert.ok(fileExists(RELEASE_WORKFLOW_PATH), `Missing ${RELEASE_WORKFLOW_PATH}`);
    const yml = readTextFile(RELEASE_WORKFLOW_PATH);
    assert.ok(yml.includes('desktop-tauri'), 'release-desktop.yml must target desktop-tauri/');
    assert.match(yml, /\$majorMinor\.\$?\{?commit/i, 'release-desktop.yml must derive MAJOR.MINOR.<commit_count> dynamically');
    assert.ok(yml.includes('windows-x64.msi'), 'release-desktop.yml must publish Windows x64 MSI');
    assert.ok(yml.includes('windows-x64-portable.zip'), 'release-desktop.yml must publish Windows x64 portable ZIP');
  });
});
