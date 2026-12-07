use crate::sync::crypto::is_valid_shared_secret;
use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use base64::Engine;
use std::collections::HashMap;
use std::fmt;

pub const PAIRING_VERSION: i32 = 1;
pub const QR_URI_PREFIX: &str = "collecto1://sync";
pub const PASTE_CODE_PREFIX: &str = "COLLECTO-CODE1:";
pub const LEGACY_SYNC_PREFIX: &str = "COLLECTO-SYNC1:";
pub const LEGACY_URI_PREFIX: &str = "collecto-sync1://";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SyncPairingPayload {
    pub device_id: String,
    pub device_name: String,
    pub host: String,
    pub port: u16,
    pub shared_secret_base64_url: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PairingError {
    InvalidField(String),
    UnrecognizedFormat,
    UnsupportedVersion(String),
    InvalidBase64(String),
    InvalidHostPort(String),
}

impl fmt::Display for PairingError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidField(msg) => write!(f, "invalid pairing field: {msg}"),
            Self::UnrecognizedFormat => write!(f, "unrecognized Collecto sync pairing payload"),
            Self::UnsupportedVersion(v) => write!(f, "unsupported sync pairing version: {v}"),
            Self::InvalidBase64(msg) => write!(f, "invalid base64url in pasteable code: {msg}"),
            Self::InvalidHostPort(msg) => write!(f, "invalid host:port: {msg}"),
        }
    }
}

impl std::error::Error for PairingError {}

impl SyncPairingPayload {
    pub fn new(
        device_id: impl Into<String>,
        device_name: impl Into<String>,
        host: impl Into<String>,
        port: u16,
        shared_secret_base64_url: impl Into<String>,
    ) -> Result<Self, PairingError> {
        let device_id = device_id.into();
        let device_name = device_name.into();
        let host = host.into();
        let shared_secret_base64_url = shared_secret_base64_url.into();

        if device_id.trim().is_empty() {
            return Err(PairingError::InvalidField("deviceId must not be blank".into()));
        }
        if device_name.trim().is_empty() {
            return Err(PairingError::InvalidField("deviceName must not be blank".into()));
        }
        if host.trim().is_empty() {
            return Err(PairingError::InvalidField("host must not be blank".into()));
        }
        if port == 0 {
            return Err(PairingError::InvalidField("port must be in 1..=65535".into()));
        }
        if !is_valid_shared_secret(&shared_secret_base64_url) {
            return Err(PairingError::InvalidField(
                "sharedSecretBase64Url must be a valid 32-byte Base64URL key".into(),
            ));
        }

        Ok(Self {
            device_id,
            device_name,
            host,
            port,
            shared_secret_base64_url,
        })
    }

    /// Encodes as QR URI:
    /// `collecto1://sync?v=1&deviceId=...&name=...&host=...&port=...&secret=...`
    pub fn to_qr_uri(&self) -> String {
        format!(
            "{}?v={}&deviceId={}&name={}&host={}&port={}&secret={}",
            QR_URI_PREFIX,
            PAIRING_VERSION,
            java_url_encode(&self.device_id),
            java_url_encode(&self.device_name),
            java_url_encode(&self.host),
            self.port,
            java_url_encode(&self.shared_secret_base64_url),
        )
    }

    /// Encodes as copyable code: `COLLECTO-CODE1:<base64url_nopad(to_qr_uri())>`
    pub fn to_pasteable_code(&self) -> String {
        let uri = self.to_qr_uri();
        format!("{}{}", PASTE_CODE_PREFIX, URL_SAFE_NO_PAD.encode(uri.as_bytes()))
    }

    /// Returns true if `raw` begins with any of the 4 supported Collecto sync prefixes.
    pub fn is_sync_payload(raw: &str) -> bool {
        let trimmed = raw.trim();
        starts_with_ignore_ascii_case(trimmed, PASTE_CODE_PREFIX)
            || starts_with_ignore_ascii_case(trimmed, QR_URI_PREFIX)
            || starts_with_ignore_ascii_case(trimmed, LEGACY_SYNC_PREFIX)
            || starts_with_ignore_ascii_case(trimmed, LEGACY_URI_PREFIX)
    }

    /// Decodes any of the 4 supported Collecto sync payload formats:
    /// `COLLECTO-CODE1:`, `collecto1://sync`, `COLLECTO-SYNC1:`, `collecto-sync1://`.
    pub fn decode(raw: &str) -> Result<Self, PairingError> {
        let trimmed = raw.trim();
        if starts_with_ignore_ascii_case(trimmed, PASTE_CODE_PREFIX) {
            let encoded = trimmed[PASTE_CODE_PREFIX.len()..].trim();
            let stripped = encoded.trim_end_matches('=');
            let bytes = URL_SAFE_NO_PAD
                .decode(stripped)
                .or_else(|_| URL_SAFE.decode(encoded))
                .map_err(|e| PairingError::InvalidBase64(e.to_string()))?;
            let inner = String::from_utf8(bytes)
                .map_err(|e| PairingError::InvalidBase64(e.to_string()))?;
            return Self::decode_uri(inner.trim());
        }
        Self::decode_uri(trimmed)
    }

    fn decode_uri(uri: &str) -> Result<Self, PairingError> {
        let (version_from_path, query) = if starts_with_ignore_ascii_case(uri, QR_URI_PREFIX) {
            let rest = &uri[QR_URI_PREFIX.len()..];
            let q = rest
                .split_once('?')
                .map(|(_, q)| q)
                .ok_or(PairingError::UnrecognizedFormat)?;
            (None, q)
        } else if starts_with_ignore_ascii_case(uri, LEGACY_SYNC_PREFIX) {
            let rest = &uri[LEGACY_SYNC_PREFIX.len()..];
            let (head, q) = rest
                .split_once('?')
                .ok_or(PairingError::UnrecognizedFormat)?;
            let ver = parse_legacy_version(head)?;
            (Some(ver), q)
        } else if starts_with_ignore_ascii_case(uri, LEGACY_URI_PREFIX) {
            let rest = &uri[LEGACY_URI_PREFIX.len()..];
            let (head, q) = rest
                .split_once('?')
                .ok_or(PairingError::UnrecognizedFormat)?;
            let ver = parse_legacy_version(head)?;
            (Some(ver), q)
        } else {
            return Err(PairingError::UnrecognizedFormat);
        };

        let params = parse_query_params(query);

        let version = if let Some(v) = version_from_path {
            v
        } else {
            let v_str = params
                .get("v")
                .ok_or_else(|| PairingError::UnsupportedVersion("missing".into()))?;
            v_str
                .parse::<i32>()
                .map_err(|_| PairingError::UnsupportedVersion(v_str.clone()))?
        };
        if version != PAIRING_VERSION {
            return Err(PairingError::UnsupportedVersion(version.to_string()));
        }

        let device_id = params
            .get("deviceId")
            .cloned()
            .ok_or_else(|| PairingError::InvalidField("missing deviceId".into()))?;
        let device_name = params
            .get("name")
            .cloned()
            .ok_or_else(|| PairingError::InvalidField("missing name".into()))?;
        let host = params
            .get("host")
            .cloned()
            .ok_or_else(|| PairingError::InvalidField("missing host".into()))?;
        let port_str = params
            .get("port")
            .ok_or_else(|| PairingError::InvalidField("missing port".into()))?;
        let port = port_str
            .parse::<u16>()
            .map_err(|_| PairingError::InvalidField(format!("invalid port: {port_str}")))?;
        let secret = params
            .get("secret")
            .cloned()
            .ok_or_else(|| PairingError::InvalidField("missing secret".into()))?;

        Self::new(device_id, device_name, host, port, secret)
    }
}

/// Parses `host:port` or `[ipv6]:port` matching Kotlin `SyncPairingPayload.parseHostPort`.
pub fn parse_host_port(host_port: &str) -> Result<(String, u16), PairingError> {
    let trimmed = host_port.trim();
    if trimmed.is_empty() {
        return Err(PairingError::InvalidHostPort("input is blank".into()));
    }

    let (host, port_str) = if trimmed.starts_with('[') {
        let close = trimmed
            .find(']')
            .ok_or_else(|| PairingError::InvalidHostPort("missing closing ']'".into()))?;
        if close <= 1 || close + 2 > trimmed.len() || trimmed.as_bytes()[close + 1] != b':' {
            return Err(PairingError::InvalidHostPort(
                "expected [ipv6]:port format".into(),
            ));
        }
        (trimmed[1..close].trim(), trimmed[close + 2..].trim())
    } else {
        let colon = trimmed
            .rfind(':')
            .ok_or_else(|| PairingError::InvalidHostPort("missing ':'".into()))?;
        if colon == 0 || colon >= trimmed.len() - 1 {
            return Err(PairingError::InvalidHostPort(
                "expected host:port format".into(),
            ));
        }
        (trimmed[..colon].trim(), trimmed[colon + 1..].trim())
    };

    if host.is_empty() {
        return Err(PairingError::InvalidHostPort("host is blank".into()));
    }
    let port = port_str
        .parse::<u16>()
        .map_err(|_| PairingError::InvalidHostPort(format!("invalid port: {port_str}")))?;
    if port == 0 {
        return Err(PairingError::InvalidHostPort(
            "port must be in 1..=65535".into(),
        ));
    }

    Ok((host.to_string(), port))
}

fn starts_with_ignore_ascii_case(s: &str, prefix: &str) -> bool {
    s.len() >= prefix.len() && s.as_bytes()[..prefix.len()].eq_ignore_ascii_case(prefix.as_bytes())
}

fn parse_legacy_version(head: &str) -> Result<i32, PairingError> {
    let cleaned = head.trim_matches('/');
    if cleaned.len() >= 2 && (cleaned.starts_with('v') || cleaned.starts_with('V')) {
        cleaned[1..]
            .parse::<i32>()
            .map_err(|_| PairingError::UnsupportedVersion(cleaned.to_string()))
    } else {
        Err(PairingError::UnsupportedVersion(cleaned.to_string()))
    }
}

fn parse_query_params(query: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    for pair in query.split('&') {
        if pair.is_empty() {
            continue;
        }
        if let Some((k, v)) = pair.split_once('=') {
            if !k.is_empty() {
                map.insert(java_url_decode(k), java_url_decode(v));
            }
        }
    }
    map
}

/// Exact match for Java `URLEncoder.encode(value, "UTF-8")` (`application/x-www-form-urlencoded`):
/// space -> `+`, unencoded chars `A-Za-z0-9._-*`, all other UTF-8 bytes -> `%XX` uppercase hex.
pub fn java_url_encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for &b in input.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_' => {
                out.push(b as char);
            }
            b' ' => out.push('+'),
            other => {
                out.push('%');
                out.push(hex_upper(other >> 4));
                out.push(hex_upper(other & 0x0F));
            }
        }
    }
    out
}

fn hex_upper(nibble: u8) -> char {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    HEX[nibble as usize] as char
}

/// Exact match for Java `URLDecoder.decode(value, "UTF-8")`.
pub fn java_url_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b'%' if i + 2 < bytes.len() => {
                if let (Some(hi), Some(lo)) = (from_hex(bytes[i + 1]), from_hex(bytes[i + 2])) {
                    out.push((hi << 4) | lo);
                    i += 3;
                } else {
                    out.push(b'%');
                    i += 1;
                }
            }
            b => {
                out.push(b);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn from_hex(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}
