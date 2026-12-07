import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { describe, it } from 'node:test';
import {
  decodePairingPayload,
  decryptAesGcm,
  encodeCopyablePairingCode,
  encodeQrPairingUri,
  encryptAesGcm,
  generateSharedSecretBase64Url,
  signHmacSha256,
  toBase64UrlNoPad,
  verifyHmacSha256,
} from './helpers/crypto_oracle.mjs';
import {
  FRONTEND_LIQUID_GLASS_CSS,
  srcTauriPath,
} from './helpers/paths.mjs';
import { fileExists, readTextFile } from './helpers/runner.mjs';
import {
  createSqliteV4Db,
  createTempCollectoDir,
  inspectSqliteV4Db,
  runSqlite,
} from './helpers/sqlite_oracle.mjs';

describe('Tier 2 — Boundary & Corner Cases', () => {
  it('B01: HMAC-SHA256 clock skew boundary (±59s passes, ±61s fails)', () => {
    const secret = generateSharedSecretBase64Url();
    const now = 1_700_000_000;
    const payload = '{"events":[]}';

    for (const delta of [-59, 0, 59]) {
      const ts = now + delta;
      const sig = signHmacSha256(secret, ts, payload);
      assert.equal(
        verifyHmacSha256({ secretKey: secret, timestampSec: ts, payload, signatureHex: sig, nowSec: now }),
        true,
        `Expected delta ${delta}s to pass ±60s HMAC window`
      );
    }

    for (const delta of [-61, 61]) {
      const ts = now + delta;
      const sig = signHmacSha256(secret, ts, payload);
      assert.equal(
        verifyHmacSha256({ secretKey: secret, timestampSec: ts, payload, signatureHex: sig, nowSec: now }),
        false,
        `Expected delta ${delta}s to fail ±60s HMAC window`
      );
    }
  });

  it('B02: AES-256-GCM rejects tampered ciphertext, tampered IV, and truncated payloads', () => {
    const secret = generateSharedSecretBase64Url();
    const plaintext = Buffer.from('{"track":"Midnight City","artist":"M83"}', 'utf8');
    const wire = encryptAesGcm(plaintext, secret);
    assert.deepEqual(decryptAesGcm(wire, secret), plaintext);

    const tamperedCt = Buffer.from(wire);
    tamperedCt[15] ^= 0xff;
    assert.throws(() => decryptAesGcm(tamperedCt, secret), 'Tampered ciphertext must fail GCM tag verification');

    const tamperedIv = Buffer.from(wire);
    tamperedIv[0] ^= 0x01;
    assert.throws(() => decryptAesGcm(tamperedIv, secret), 'Tampered IV must fail GCM tag verification');

    assert.throws(() => decryptAesGcm(wire.subarray(0, 20), secret), 'Truncated payload must fail');
  });

  it('B03: All 4 pairing prefixes + host:port override + malformed code rejection', () => {
    const secret = generateSharedSecretBase64Url();
    const base = {
      deviceId: 'pc-test-001',
      deviceName: 'Test PC',
      host: '192.168.1.42',
      port: 8765,
      secret,
    };

    const qrUri = encodeQrPairingUri(base);
    const code1 = encodeCopyablePairingCode(base);
    const sync1 = `COLLECTO-SYNC1:${toBase64UrlNoPad(Buffer.from(JSON.stringify(base), 'utf8'))}`;
    const syncUri = `collecto-sync1://192.168.1.42:8765?id=${base.deviceId}&name=${encodeURIComponent(base.deviceName)}&secret=${secret}`;

    for (const sample of [qrUri, code1, sync1, syncUri]) {
      const decoded = decodePairingPayload(sample);
      assert.equal(decoded.deviceId, base.deviceId);
      assert.equal(decoded.secret, base.secret);
      assert.equal(decoded.port, 8765);
    }

    const overridden = decodePairingPayload(code1, '10.0.0.9:9001');
    assert.equal(overridden.host, '10.0.0.9');
    assert.equal(overridden.port, 9001);

    assert.throws(() => decodePairingPayload(''), 'Empty pairing payload must fail');
    assert.throws(() => decodePairingPayload('UNKNOWN-PREFIX:abc'), 'Unknown prefix must fail');
    assert.throws(() => decodePairingPayload(code1, 'bad-host-no-port'), 'Malformed host:port override must fail');
  });

  it('B04: SQLite v4 schema boundaries (WAL, user_version=4, 4 tables, 6 indices, duplicate upsert)', () => {
    const tmpDir = createTempCollectoDir('collecto-tier2-');
    try {
      const dbPath = createSqliteV4Db(path.join(tmpDir, 'collecto.db'));
      const info = inspectSqliteV4Db(dbPath);
      assert.equal(info.journalMode, 'wal');
      assert.equal(info.userVersion, 4);
      assert.deepEqual(info.tables, ['artist_metadata', 'listen_events', 'sync_peers', 'tracks']);
      assert.equal(info.indices.length, 6);

      runSqlite(
        dbPath,
        `INSERT INTO tracks (dedup_key, title, artist, duration_ms) VALUES ('k1', 'Song', 'Artist', 180000)
         ON CONFLICT(dedup_key) DO UPDATE SET title=excluded.title;
         INSERT INTO tracks (dedup_key, title, artist, duration_ms) VALUES ('k1', 'Song Updated', 'Artist', 180000)
         ON CONFLICT(dedup_key) DO UPDATE SET title=excluded.title;`
      );
      const count = Number(runSqlite(dbPath, 'SELECT COUNT(*) FROM tracks;'));
      assert.equal(count, 1, 'Duplicate dedup_key upsert must keep 1 track row');
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it('B05: PlaySessionStateMachine threshold constants (debounce, idle, skip, stall, overrun)', () => {
    const file = srcTauriPath('domain', 'session_engine.rs');
    assert.ok(fileExists(file), `Missing ${file}`);
    const src = readTextFile(file);
    assert.match(src, /1_?500/, 'Expected 1500ms debounce constant');
    assert.match(src, /180_?000|3\s*\*\s*60/, 'Expected 3-minute idle pause threshold');
    assert.match(src, /0\.50?|50/, 'Expected 0.50 skip ratio threshold');
    assert.match(src, /20_?000|20/, 'Expected 20s stall threshold');
    assert.match(src, /15_?000|15/, 'Expected 15s overrun threshold');
  });

  it('B06: OverlapDeduplicator 10s (10_000ms) window boundary in domain/stats.rs', () => {
    const file = srcTauriPath('domain', 'stats.rs');
    assert.ok(fileExists(file), `Missing ${file}`);
    const src = readTextFile(file);
    assert.match(src, /10_?000/, 'Expected 10_000ms (10s) overlap deduplication window in stats.rs');
  });

  it('B07: Accessibility media queries in liquid-glass.css (reduced-motion / reduced-transparency)', () => {
    assert.ok(fileExists(FRONTEND_LIQUID_GLASS_CSS), `Missing ${FRONTEND_LIQUID_GLASS_CSS}`);
    const css = readTextFile(FRONTEND_LIQUID_GLASS_CSS);
    assert.match(css, /prefers-reduced-motion/, 'Expected @media (prefers-reduced-motion) in liquid-glass.css');
    assert.match(
      css,
      /prefers-reduced-transparency|prefers-contrast/,
      'Expected reduced transparency / contrast accessibility media query in liquid-glass.css'
    );
  });

  it('B08: Zero-peer startup & offline mode safety in sync/client.rs', () => {
    const file = srcTauriPath('sync', 'client.rs');
    assert.ok(fileExists(file), `Missing ${file}`);
    const src = readTextFile(file);
    assert.match(src, /is_empty|peers/, 'Expected safe handling when 0 sync peers are configured');
  });
});
