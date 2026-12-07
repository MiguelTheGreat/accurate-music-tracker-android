use crate::sync::models::EncryptedEnvelope;
use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use base64::Engine;
use hmac::{Hmac, Mac};
use rand::RngCore;
use sha2::{Digest, Sha256};
use std::fmt;
use std::time::{SystemTime, UNIX_EPOCH};
use subtle::ConstantTimeEq;

type HmacSha256 = Hmac<Sha256>;

pub const HEADER_TIMESTAMP: &str = "X-Collecto-Timestamp";
pub const HEADER_SIGNATURE: &str = "X-Collecto-Signature";
pub const HEADER_DEVICE_ID: &str = "X-Collecto-Device-Id";

pub const SECRET_BYTE_LENGTH: usize = 32;
pub const GCM_IV_LENGTH_BYTES: usize = 12;
pub const DEFAULT_MAX_CLOCK_SKEW_SEC: i64 = 60;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum SyncCryptoError {
    InvalidSecret(String),
    InvalidIvLength(usize),
    Base64Decode(String),
    EncryptionFailed,
    DecryptionFailed,
    InvalidUtf8(String),
}

impl fmt::Display for SyncCryptoError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidSecret(msg) => write!(f, "invalid shared secret: {msg}"),
            Self::InvalidIvLength(len) => {
                write!(
                    f,
                    "invalid GCM IV length: expected {GCM_IV_LENGTH_BYTES} bytes, got {len}"
                )
            }
            Self::Base64Decode(msg) => write!(f, "base64url decode failed: {msg}"),
            Self::EncryptionFailed => write!(f, "AES-256-GCM encryption failed"),
            Self::DecryptionFailed => write!(f, "AES-256-GCM decryption/authentication failed"),
            Self::InvalidUtf8(msg) => write!(f, "decrypted payload is not valid UTF-8: {msg}"),
        }
    }
}

impl std::error::Error for SyncCryptoError {}

/// Generates a fresh 32-byte raw shared secret encoded as Base64URL without padding.
pub fn generate_shared_secret() -> String {
    let mut bytes = [0u8; SECRET_BYTE_LENGTH];
    rand::thread_rng().fill_bytes(&mut bytes);
    URL_SAFE_NO_PAD.encode(bytes)
}

/// Validates that `secret` is a Base64URL-encoded 32-byte key (rejecting `+`, `/`, whitespace).
pub fn is_valid_shared_secret(secret: &str) -> bool {
    decode_shared_secret(secret).is_ok()
}

/// Decodes a Base64URL-encoded 32-byte raw shared secret.
pub fn decode_shared_secret(secret: &str) -> Result<[u8; SECRET_BYTE_LENGTH], SyncCryptoError> {
    let trimmed = secret.trim();
    if trimmed.is_empty() {
        return Err(SyncCryptoError::InvalidSecret("secret is blank".into()));
    }
    if trimmed.contains('+') || trimmed.contains('/') || trimmed.chars().any(char::is_whitespace) {
        return Err(SyncCryptoError::InvalidSecret(
            "secret contains non-Base64URL characters".into(),
        ));
    }
    let decoded = decode_base64url_flexible(trimmed)?;
    if decoded.len() != SECRET_BYTE_LENGTH {
        return Err(SyncCryptoError::InvalidSecret(format!(
            "expected {SECRET_BYTE_LENGTH} bytes, got {}",
            decoded.len()
        )));
    }
    let mut out = [0u8; SECRET_BYTE_LENGTH];
    out.copy_from_slice(&decoded);
    Ok(out)
}

fn decode_base64url_flexible(input: &str) -> Result<Vec<u8>, SyncCryptoError> {
    let stripped = input.trim().trim_end_matches('=');
    URL_SAFE_NO_PAD
        .decode(stripped)
        .or_else(|_| URL_SAFE.decode(input.trim()))
        .map_err(|e| SyncCryptoError::Base64Decode(e.to_string()))
}

/// Encrypts a UTF-8 string using AES-256-GCM (12-byte random IV, no AAD, 16-byte appended tag).
pub fn encrypt_string(
    plaintext: &str,
    secret_base64_url: &str,
) -> Result<EncryptedEnvelope, SyncCryptoError> {
    let key = decode_shared_secret(secret_base64_url)?;
    encrypt_bytes(plaintext.as_bytes(), &key)
}

/// Encrypts raw bytes using AES-256-GCM (12-byte random IV, no AAD, 16-byte appended tag).
pub fn encrypt_bytes(
    plaintext: &[u8],
    key: &[u8; SECRET_BYTE_LENGTH],
) -> Result<EncryptedEnvelope, SyncCryptoError> {
    let cipher = Aes256Gcm::new_from_slice(key).map_err(|_| SyncCryptoError::EncryptionFailed)?;
    let mut iv = [0u8; GCM_IV_LENGTH_BYTES];
    rand::thread_rng().fill_bytes(&mut iv);
    let nonce = Nonce::from_slice(&iv);
    let ciphertext = cipher
        .encrypt(nonce, plaintext)
        .map_err(|_| SyncCryptoError::EncryptionFailed)?;

    Ok(EncryptedEnvelope {
        iv: URL_SAFE_NO_PAD.encode(iv),
        ciphertext: URL_SAFE_NO_PAD.encode(ciphertext),
    })
}

/// Decrypts an `EncryptedEnvelope` back to a UTF-8 string.
pub fn decrypt_string(
    envelope: &EncryptedEnvelope,
    secret_base64_url: &str,
) -> Result<String, SyncCryptoError> {
    let key = decode_shared_secret(secret_base64_url)?;
    let bytes = decrypt_bytes(envelope, &key)?;
    String::from_utf8(bytes).map_err(|e| SyncCryptoError::InvalidUtf8(e.to_string()))
}

/// Decrypts an `EncryptedEnvelope` back to raw bytes.
pub fn decrypt_bytes(
    envelope: &EncryptedEnvelope,
    key: &[u8; SECRET_BYTE_LENGTH],
) -> Result<Vec<u8>, SyncCryptoError> {
    let iv = decode_base64url_flexible(&envelope.iv)?;
    if iv.len() != GCM_IV_LENGTH_BYTES {
        return Err(SyncCryptoError::InvalidIvLength(iv.len()));
    }
    let ciphertext = decode_base64url_flexible(&envelope.ciphertext)?;
    let cipher = Aes256Gcm::new_from_slice(key).map_err(|_| SyncCryptoError::DecryptionFailed)?;
    let nonce = Nonce::from_slice(&iv);
    cipher
        .decrypt(nonce, ciphertext.as_ref())
        .map_err(|_| SyncCryptoError::DecryptionFailed)
}

/// Computes lowercase hex SHA-256 digest of `bytes`.
pub fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    hex::encode(digest)
}

/// Signs an HTTP/WebSocket request using HMAC-SHA256 over:
/// `{timestampEpochSec}\n{METHOD_UPPERCASE}\n{path}\n{lowercase_hex_sha256(bodyBytes)}`
pub fn sign_request(
    secret_base64_url: &str,
    timestamp_epoch_sec: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
) -> Result<String, SyncCryptoError> {
    let key = decode_shared_secret(secret_base64_url)?;
    Ok(sign_request_bytes(
        &key,
        timestamp_epoch_sec,
        method,
        path,
        body_bytes,
    ))
}

/// Signs an HTTP/WebSocket request with a raw 32-byte key.
pub fn sign_request_bytes(
    key: &[u8; SECRET_BYTE_LENGTH],
    timestamp_epoch_sec: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
) -> String {
    let canonical = format!(
        "{}\n{}\n{}\n{}",
        timestamp_epoch_sec,
        method.to_ascii_uppercase(),
        path,
        sha256_hex(body_bytes)
    );
    let mut mac =
        <HmacSha256 as Mac>::new_from_slice(key).expect("HMAC-SHA256 accepts any key size");
    mac.update(canonical.as_bytes());
    let tag = mac.finalize().into_bytes();
    URL_SAFE_NO_PAD.encode(tag)
}

/// Verifies an HMAC-SHA256 signature against the current system clock with ±60s skew.
pub fn verify_request(
    secret_base64_url: &str,
    timestamp_epoch_sec: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
    provided_signature: &str,
) -> bool {
    let now_sec = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    verify_request_at(
        secret_base64_url,
        timestamp_epoch_sec,
        method,
        path,
        body_bytes,
        provided_signature,
        now_sec,
        DEFAULT_MAX_CLOCK_SKEW_SEC,
    )
}

/// Verifies an HMAC-SHA256 signature at a specific `now_epoch_sec` and `max_clock_skew_sec`
/// using constant-time comparison (`subtle::ConstantTimeEq`).
#[allow(clippy::too_many_arguments)]
pub fn verify_request_at(
    secret_base64_url: &str,
    timestamp_epoch_sec: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
    provided_signature: &str,
    now_epoch_sec: i64,
    max_clock_skew_sec: i64,
) -> bool {
    if provided_signature.trim().is_empty() {
        return false;
    }
    if max_clock_skew_sec < 0
        || now_epoch_sec.abs_diff(timestamp_epoch_sec) > max_clock_skew_sec as u64
    {
        return false;
    }
    let Ok(expected) = sign_request(
        secret_base64_url,
        timestamp_epoch_sec,
        method,
        path,
        body_bytes,
    ) else {
        return false;
    };
    let expected_bytes = expected.as_bytes();
    let provided_bytes = provided_signature.as_bytes();
    if expected_bytes.len() != provided_bytes.len() {
        return false;
    }
    bool::from(expected_bytes.ct_eq(provided_bytes))
}
