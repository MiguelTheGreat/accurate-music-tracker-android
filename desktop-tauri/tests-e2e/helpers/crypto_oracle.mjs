import crypto from 'node:crypto';

export const AES_KEY_BYTES = 32;
export const GCM_IV_BYTES = 12;
export const GCM_TAG_BYTES = 16;
export const HMAC_WINDOW_SECONDS = 60;

export function toBase64UrlNoPad(buffer) {
  return Buffer.from(buffer)
    .toString('base64')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/g, '');
}

export function fromBase64UrlNoPad(str) {
  if (typeof str !== 'string' || str.length === 0) {
    throw new Error('Base64URL input must be a non-empty string');
  }
  if (/[^A-Za-z0-9\-_]/.test(str)) {
    throw new Error('Invalid Base64URL characters (padding or non-URL-safe chars present)');
  }
  const padLen = (4 - (str.length % 4)) % 4;
  const b64 = str.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat(padLen);
  return Buffer.from(b64, 'base64');
}

export function generateSharedSecretBase64Url() {
  return toBase64UrlNoPad(crypto.randomBytes(AES_KEY_BYTES));
}

export function decodeSharedSecret(secretBase64Url) {
  const key = fromBase64UrlNoPad(secretBase64Url);
  if (key.length !== AES_KEY_BYTES) {
    throw new Error(`Expected ${AES_KEY_BYTES}-byte key, got ${key.length} bytes`);
  }
  return key;
}

/**
 * Kotlin-compatible AES-256-GCM encryption:
 * - 32-byte raw key
 * - 12-byte random IV (or explicit iv for deterministic tests)
 * - No AAD
 * - 16-byte auth tag appended to ciphertext
 * Returns wire payload: iv (12B) || ciphertext || tag (16B)
 */
export function encryptAesGcm(plaintext, keyBytes, ivBytes = crypto.randomBytes(GCM_IV_BYTES)) {
  const key = Buffer.isBuffer(keyBytes) ? keyBytes : decodeSharedSecret(keyBytes);
  if (key.length !== AES_KEY_BYTES) {
    throw new Error(`Invalid AES-256 key length: ${key.length}`);
  }
  if (ivBytes.length !== GCM_IV_BYTES) {
    throw new Error(`Invalid GCM IV length: ${ivBytes.length}`);
  }
  const cipher = crypto.createCipheriv('aes-256-gcm', key, ivBytes);
  const ct = Buffer.concat([cipher.update(Buffer.from(plaintext)), cipher.final()]);
  const tag = cipher.getAuthTag();
  if (tag.length !== GCM_TAG_BYTES) {
    throw new Error(`Unexpected GCM tag length: ${tag.length}`);
  }
  return Buffer.concat([ivBytes, ct, tag]);
}

export function decryptAesGcm(wireBuffer, keyBytes) {
  const key = Buffer.isBuffer(keyBytes) ? keyBytes : decodeSharedSecret(keyBytes);
  const buf = Buffer.from(wireBuffer);
  if (buf.length < GCM_IV_BYTES + GCM_TAG_BYTES) {
    throw new Error('Ciphertext too short to contain IV and GCM tag');
  }
  const iv = buf.subarray(0, GCM_IV_BYTES);
  const tag = buf.subarray(buf.length - GCM_TAG_BYTES);
  const ct = buf.subarray(GCM_IV_BYTES, buf.length - GCM_TAG_BYTES);

  const decipher = crypto.createDecipheriv('aes-256-gcm', key, iv);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(ct), decipher.final()]);
}

/**
 * HMAC-SHA256 signature over `${timestampSec}:${payload}` (hex lowercase).
 */
export function signHmacSha256(secretKey, timestampSec, payload = '') {
  const key = Buffer.isBuffer(secretKey) ? secretKey : decodeSharedSecret(secretKey);
  const hmac = crypto.createHmac('sha256', key);
  hmac.update(`${timestampSec}:${payload}`);
  return hmac.digest('hex');
}

/**
 * Constant-time HMAC verification with ±60s clock skew window.
 */
export function verifyHmacSha256({
  secretKey,
  timestampSec,
  payload = '',
  signatureHex,
  nowSec = Math.floor(Date.now() / 1000),
  maxSkewSec = HMAC_WINDOW_SECONDS,
}) {
  if (!Number.isFinite(timestampSec)) return false;
  if (Math.abs(nowSec - timestampSec) > maxSkewSec) return false;
  if (typeof signatureHex !== 'string' || !/^[0-9a-fA-F]{64}$/.test(signatureHex)) {
    return false;
  }
  const expectedHex = signHmacSha256(secretKey, timestampSec, payload);
  const expectedBuf = Buffer.from(expectedHex, 'hex');
  const actualBuf = Buffer.from(signatureHex.toLowerCase(), 'hex');
  if (expectedBuf.length !== actualBuf.length) return false;
  return crypto.timingSafeEqual(expectedBuf, actualBuf);
}

/**
 * Encode pairing URI (`collecto1://sync?...`) and copyable code (`COLLECTO-CODE1:...`).
 */
export function encodeQrPairingUri({ deviceId, deviceName, host, port, secret }) {
  const params = new URLSearchParams({
    id: deviceId,
    name: deviceName,
    host,
    port: String(port),
    secret,
  });
  return `collecto1://sync?${params.toString()}`;
}

export function encodeCopyablePairingCode({ deviceId, deviceName, host, port, secret }) {
  const json = JSON.stringify({ deviceId, deviceName, host, port, secret });
  return `COLLECTO-CODE1:${toBase64UrlNoPad(Buffer.from(json, 'utf8'))}`;
}

export function parseHostPortOverride(hostPort) {
  if (!hostPort || typeof hostPort !== 'string') return null;
  const trimmed = hostPort.trim();
  if (!trimmed) return null;
  const lastColon = trimmed.lastIndexOf(':');
  if (lastColon <= 0 || lastColon === trimmed.length - 1) {
    throw new Error(`Invalid host:port override "${hostPort}"`);
  }
  const host = trimmed.slice(0, lastColon).trim();
  const port = Number(trimmed.slice(lastColon + 1).trim());
  if (!host || !Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error(`Invalid port in host:port override "${hostPort}"`);
  }
  return { host, port };
}

/**
 * Decode all 4 Collecto pairing prefixes:
 * 1. `collecto1://sync?...`
 * 2. `COLLECTO-SYNC1:<base64url-json>`
 * 3. `collecto-sync1://<host>:<port>?id=...&name=...&secret=...`
 * 4. `COLLECTO-CODE1:<base64url-json>`
 * Supports optional `manualHostPort` (`host:port`) override.
 */
export function decodePairingPayload(rawInput, manualHostPort = null) {
  if (typeof rawInput !== 'string' || !rawInput.trim()) {
    throw new Error('Pairing payload must be a non-empty string');
  }
  const input = rawInput.trim();
  let parsed;

  if (input.startsWith('collecto1://sync')) {
    const url = new URL(input);
    parsed = {
      deviceId: url.searchParams.get('id') || url.searchParams.get('deviceId') || '',
      deviceName: url.searchParams.get('name') || url.searchParams.get('deviceName') || '',
      host: url.searchParams.get('host') || '',
      port: Number(url.searchParams.get('port') || '8765'),
      secret: url.searchParams.get('secret') || '',
    };
  } else if (input.startsWith('collecto-sync1://')) {
    const url = new URL(input);
    parsed = {
      deviceId: url.searchParams.get('id') || url.searchParams.get('deviceId') || '',
      deviceName: url.searchParams.get('name') || url.searchParams.get('deviceName') || '',
      host: url.hostname || url.searchParams.get('host') || '',
      port: Number(url.port || url.searchParams.get('port') || '8765'),
      secret: url.searchParams.get('secret') || '',
    };
  } else if (input.startsWith('COLLECTO-SYNC1:') || input.startsWith('COLLECTO-CODE1:')) {
    const prefix = input.startsWith('COLLECTO-SYNC1:') ? 'COLLECTO-SYNC1:' : 'COLLECTO-CODE1:';
    const b64 = input.slice(prefix.length).trim();
    const jsonStr = fromBase64UrlNoPad(b64).toString('utf8');
    const obj = JSON.parse(jsonStr);
    parsed = {
      deviceId: obj.deviceId || obj.id || '',
      deviceName: obj.deviceName || obj.name || '',
      host: obj.host || '',
      port: Number(obj.port || 8765),
      secret: obj.secret || obj.sharedSecret || '',
    };
  } else {
    throw new Error(`Unsupported pairing prefix in "${input.slice(0, 24)}"`);
  }

  if (manualHostPort) {
    const override = parseHostPortOverride(manualHostPort);
    parsed.host = override.host;
    parsed.port = override.port;
  }

  if (!parsed.deviceId) throw new Error('Missing deviceId in pairing payload');
  if (!parsed.secret) throw new Error('Missing secret in pairing payload');
  decodeSharedSecret(parsed.secret);
  if (!Number.isInteger(parsed.port) || parsed.port < 1 || parsed.port > 65535) {
    throw new Error(`Invalid port in pairing payload: ${parsed.port}`);
  }

  return parsed;
}
