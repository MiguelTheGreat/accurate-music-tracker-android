use crate::db::database::{Database, SyncPeerRecord};
use crate::db::preferences::PreferencesStore;
use crate::sync::crypto::{
    decrypt_string, encrypt_string, sign_request, HEADER_DEVICE_ID, HEADER_SIGNATURE,
    HEADER_TIMESTAMP,
};
use crate::sync::models::{
    DeltaSyncRequest, DeltaSyncResponse, EncryptedEnvelope, LivePresenceSnapshot,
    SyncListenEventPayload, SyncPeerConfig, SyncPingResponse,
};
use futures_util::StreamExt;
use reqwest::Client;
use std::fmt;
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::sync::mpsc;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::http::HeaderValue;
use tokio_tungstenite::tungstenite::Message;

#[derive(Debug)]
pub enum SyncClientError {
    Http(String),
    HttpStatus(u16, String),
    Crypto(String),
    Json(String),
    Database(String),
    WebSocket(String),
}

impl fmt::Display for SyncClientError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Http(e) => write!(f, "HTTP error: {e}"),
            Self::HttpStatus(code, body) => write!(f, "HTTP {code}: {body}"),
            Self::Crypto(e) => write!(f, "crypto error: {e}"),
            Self::Json(e) => write!(f, "JSON error: {e}"),
            Self::Database(e) => write!(f, "database error: {e}"),
            Self::WebSocket(e) => write!(f, "WebSocket error: {e}"),
        }
    }
}

impl std::error::Error for SyncClientError {}

#[derive(Debug, Clone)]
pub struct PeerSyncOutcome {
    pub peer_device_id: String,
    pub peer_device_name: String,
    pub sent_events: usize,
    pub received_events: usize,
    pub inserted_events: usize,
    pub new_cursor_epoch: i64,
    pub error: Option<String>,
}

/// Pure-Rust LAN Sync HTTP + WebSocket client (`reqwest` + `tokio-tungstenite`),
/// wire-compatible with Kotlin `LanSyncClient.kt`.
#[derive(Clone)]
pub struct LanSyncClient {
    http: Client,
}

impl Default for LanSyncClient {
    fn default() -> Self {
        Self::new()
    }
}

impl LanSyncClient {
    pub fn new() -> Self {
        let http = Client::builder()
            .timeout(Duration::from_secs(15))
            .build()
            .expect("failed to build reqwest client");
        Self { http }
    }

    /// Formats `http://host:port` (wrapping IPv6 addresses in `[...]`).
    pub fn base_http_url(peer: &SyncPeerConfig) -> String {
        let host = format_host_for_url(peer.effective_host());
        format!("http://{}:{}", host, peer.effective_port())
    }

    /// Formats `ws://host:port` (wrapping IPv6 addresses in `[...]`).
    pub fn base_ws_url(peer: &SyncPeerConfig) -> String {
        let host = format_host_for_url(peer.effective_host());
        format!("ws://{}:{}", host, peer.effective_port())
    }

    /// Sends an authenticated `GET /sync/ping` and decrypts `SyncPingResponse`.
    pub async fn ping(
        &self,
        peer: &SyncPeerConfig,
        local_device_id: &str,
    ) -> Result<SyncPingResponse, SyncClientError> {
        let ts = now_epoch_sec();
        let sig = sign_request(
            &peer.shared_secret_base64_url,
            ts,
            "GET",
            "/sync/ping",
            &[],
        )
        .map_err(|e| SyncClientError::Crypto(e.to_string()))?;

        let url = format!("{}/sync/ping", Self::base_http_url(peer));
        let resp = self
            .http
            .get(&url)
            .header(HEADER_TIMESTAMP, ts.to_string())
            .header(HEADER_SIGNATURE, sig)
            .header(HEADER_DEVICE_ID, local_device_id)
            .send()
            .await
            .map_err(|e| SyncClientError::Http(e.to_string()))?;

        let status = resp.status();
        let body = resp
            .text()
            .await
            .map_err(|e| SyncClientError::Http(e.to_string()))?;
        if !status.is_success() {
            return Err(SyncClientError::HttpStatus(status.as_u16(), body));
        }

        let envelope: EncryptedEnvelope =
            serde_json::from_str(&body).map_err(|e| SyncClientError::Json(e.to_string()))?;
        let plaintext = decrypt_string(&envelope, &peer.shared_secret_base64_url)
            .map_err(|e| SyncClientError::Crypto(e.to_string()))?;
        serde_json::from_str(&plaintext).map_err(|e| SyncClientError::Json(e.to_string()))
    }

    /// Sends an encrypted, HMAC-signed `POST /sync/delta` and returns the decrypted `DeltaSyncResponse`.
    pub async fn sync_delta(
        &self,
        peer: &SyncPeerConfig,
        request: &DeltaSyncRequest,
    ) -> Result<DeltaSyncResponse, SyncClientError> {
        let plaintext =
            serde_json::to_string(request).map_err(|e| SyncClientError::Json(e.to_string()))?;
        let envelope = encrypt_string(&plaintext, &peer.shared_secret_base64_url)
            .map_err(|e| SyncClientError::Crypto(e.to_string()))?;
        let body_bytes =
            serde_json::to_vec(&envelope).map_err(|e| SyncClientError::Json(e.to_string()))?;

        let ts = now_epoch_sec();
        let sig = sign_request(
            &peer.shared_secret_base64_url,
            ts,
            "POST",
            "/sync/delta",
            &body_bytes,
        )
        .map_err(|e| SyncClientError::Crypto(e.to_string()))?;

        let url = format!("{}/sync/delta", Self::base_http_url(peer));
        let resp = self
            .http
            .post(&url)
            .header("Content-Type", "application/json")
            .header(HEADER_TIMESTAMP, ts.to_string())
            .header(HEADER_SIGNATURE, sig)
            .header(HEADER_DEVICE_ID, &request.sender_device_id)
            .body(body_bytes)
            .send()
            .await
            .map_err(|e| SyncClientError::Http(e.to_string()))?;

        let status = resp.status();
        let resp_body = resp
            .text()
            .await
            .map_err(|e| SyncClientError::Http(e.to_string()))?;
        if !status.is_success() {
            return Err(SyncClientError::HttpStatus(status.as_u16(), resp_body));
        }

        let resp_env: EncryptedEnvelope =
            serde_json::from_str(&resp_body).map_err(|e| SyncClientError::Json(e.to_string()))?;
        let resp_plain = decrypt_string(&resp_env, &peer.shared_secret_base64_url)
            .map_err(|e| SyncClientError::Crypto(e.to_string()))?;
        serde_json::from_str(&resp_plain).map_err(|e| SyncClientError::Json(e.to_string()))
    }

    /// Performs a full bidirectional delta sync with a single persisted `SyncPeerRecord`,
    /// merging incoming events into `Database` and advancing the peer's sync cursor.
    pub async fn sync_peer(
        &self,
        db: &Arc<Database>,
        prefs: &Arc<PreferencesStore>,
        peer: &SyncPeerRecord,
    ) -> Result<PeerSyncOutcome, SyncClientError> {
        let local_prefs = prefs.get();
        let peer_cfg = SyncPeerConfig::from(peer);

        let local_events_db = db
            .get_sync_events_since(peer.last_sync_cursor_epoch)
            .map_err(|e| SyncClientError::Database(e.to_string()))?;
        let local_events_wire: Vec<SyncListenEventPayload> = local_events_db
            .into_iter()
            .map(SyncListenEventPayload::from_db)
            .collect();
        let sent_events = local_events_wire.len();

        let req = DeltaSyncRequest {
            sender_device_id: local_prefs.device_id,
            since_cursor_epoch: peer.last_sync_cursor_epoch,
            events: local_events_wire,
        };

        let resp = self.sync_delta(&peer_cfg, &req).await?;
        let received_events = resp.events.len();

        let incoming_db: Vec<_> = resp
            .events
            .iter()
            .map(SyncListenEventPayload::to_db)
            .collect();
        let import_res = db
            .merge_synced_events(&incoming_db, None)
            .map_err(|e| SyncClientError::Database(e.to_string()))?;

        let now_ms = now_epoch_ms();
        let new_cursor = resp.new_cursor_epoch.max(peer.last_sync_cursor_epoch);
        db.update_peer_sync_cursor(&peer.device_id, new_cursor, now_ms)
            .map_err(|e| SyncClientError::Database(e.to_string()))?;

        Ok(PeerSyncOutcome {
            peer_device_id: peer.device_id.clone(),
            peer_device_name: peer.device_name.clone(),
            sent_events,
            received_events,
            inserted_events: import_res.imported_count,
            new_cursor_epoch: new_cursor,
            error: None,
        })
    }

    /// Feature #17: Automatically triggers a background delta sync with all paired peers
    /// stored in `Database` (e.g., on app startup or after update/reconnect).
    pub async fn auto_sync_all_peers(
        &self,
        db: &Arc<Database>,
        prefs: &Arc<PreferencesStore>,
    ) -> Vec<PeerSyncOutcome> {
        let Ok(peers) = db.get_sync_peers() else {
            return Vec::new();
        };
        let mut outcomes = Vec::with_capacity(peers.len());
        for peer in peers {
            if peer.device_id.starts_with("android-") {
                // Android peers act as LAN sync clients and do not run an HTTP server on :8765.
                continue;
            }
            match self.sync_peer(db, prefs, &peer).await {
                Ok(outcome) => outcomes.push(outcome),
                Err(err) => outcomes.push(PeerSyncOutcome {
                    peer_device_id: peer.device_id,
                    peer_device_name: peer.device_name,
                    sent_events: 0,
                    received_events: 0,
                    inserted_events: 0,
                    new_cursor_epoch: peer.last_sync_cursor_epoch,
                    error: Some(err.to_string()),
                }),
            }
        }
        outcomes
    }

    /// Connects to `WS /sync/live` on a peer, authenticates via HMAC headers + query fallback,
    /// and streams decrypted `LivePresenceSnapshot` frames into the returned channel.
    pub async fn subscribe_live(
        &self,
        peer: &SyncPeerConfig,
        local_device_id: &str,
    ) -> Result<mpsc::Receiver<LivePresenceSnapshot>, SyncClientError> {
        let ts = now_epoch_sec();
        let sig = sign_request(
            &peer.shared_secret_base64_url,
            ts,
            "GET",
            "/sync/live",
            &[],
        )
        .map_err(|e| SyncClientError::Crypto(e.to_string()))?;

        let url = format!("{}/sync/live?ts={}&sig={}", Self::base_ws_url(peer), ts, sig);
        let mut req = url
            .into_client_request()
            .map_err(|e| SyncClientError::WebSocket(e.to_string()))?;
        let headers = req.headers_mut();
        if let Ok(v) = HeaderValue::from_str(&ts.to_string()) {
            headers.insert(HEADER_TIMESTAMP, v);
        }
        if let Ok(v) = HeaderValue::from_str(&sig) {
            headers.insert(HEADER_SIGNATURE, v);
        }
        if let Ok(v) = HeaderValue::from_str(local_device_id) {
            headers.insert(HEADER_DEVICE_ID, v);
        }

        let (ws_stream, _) = tokio_tungstenite::connect_async(req)
            .await
            .map_err(|e| SyncClientError::WebSocket(e.to_string()))?;

        let (tx, rx) = mpsc::channel::<LivePresenceSnapshot>(32);
        let secret = peer.shared_secret_base64_url.clone();

        tokio::spawn(async move {
            let (_write, mut read) = ws_stream.split();
            while let Some(msg) = read.next().await {
                match msg {
                    Ok(Message::Text(text)) => {
                        if let Ok(env) = serde_json::from_str::<EncryptedEnvelope>(&text) {
                            if let Ok(plain) = decrypt_string(&env, &secret) {
                                if let Ok(snap) =
                                    serde_json::from_str::<LivePresenceSnapshot>(&plain)
                                {
                                    if tx.send(snap).await.is_err() {
                                        break;
                                    }
                                }
                            }
                        }
                    }
                    Ok(Message::Close(_)) | Err(_) => break,
                    Ok(_) => {}
                }
            }
        });

        Ok(rx)
    }
}

fn format_host_for_url(host: &str) -> String {
    let trimmed = host.trim();
    if trimmed.contains(':') && !trimmed.starts_with('[') {
        format!("[{trimmed}]")
    } else {
        trimmed.to_string()
    }
}

fn now_epoch_sec() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}
