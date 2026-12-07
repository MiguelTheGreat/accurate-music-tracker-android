use crate::db::database::{Database, SyncPeerRecord};
use crate::db::preferences::PreferencesStore;
use crate::sync::crypto::{
    decrypt_string, encrypt_string, verify_request, HEADER_SIGNATURE, HEADER_TIMESTAMP,
};
use crate::sync::mdns::{detect_local_ipv4, MdnsAdvertiser};
use crate::sync::models::{
    DeltaSyncRequest, DeltaSyncResponse, EncryptedEnvelope, LivePresenceSnapshot,
    SyncListenEventPayload, SyncPingResponse, PROTOCOL_VERSION,
};
use axum::body::Bytes;
use axum::extract::connect_info::ConnectInfo;
use axum::extract::ws::{CloseFrame, Message, WebSocket, WebSocketUpgrade};
use axum::extract::{Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::{get, post};
use axum::{Json, Router};
use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::net::TcpListener;
use tokio::sync::{broadcast, oneshot, RwLock};
use tokio::task::JoinHandle;

pub type SyncEventCallback = Arc<dyn Fn() + Send + Sync>;

#[derive(Clone)]
struct ServerState {
    db: Arc<Database>,
    prefs: Arc<PreferencesStore>,
    live_tx: broadcast::Sender<LivePresenceSnapshot>,
    latest_presence: Arc<RwLock<Option<LivePresenceSnapshot>>>,
    on_sync_event: Arc<std::sync::RwLock<Option<SyncEventCallback>>>,
}

/// Canonical mDNS service type advertised by `LanSyncServer` (`_collecto._tcp.local.`).
pub const MDNS_SERVICE_TYPE: &str = "_collecto._tcp.local.";

/// Pure-Rust LAN Sync HTTP + WebSocket server (`axum` + `tokio`), wire-compatible with
/// Kotlin `LanSyncServer.kt` (`GET /sync/ping`, `POST /sync/delta`, `WS /sync/live`).
pub struct LanSyncServer {
    bound_addr: SocketAddr,
    local_ip: String,
    live_tx: broadcast::Sender<LivePresenceSnapshot>,
    latest_presence: Arc<RwLock<Option<LivePresenceSnapshot>>>,
    on_sync_event: Arc<std::sync::RwLock<Option<SyncEventCallback>>>,
    shutdown_tx: Option<oneshot::Sender<()>>,
    join_handle: Option<JoinHandle<()>>,
    mdns: Option<MdnsAdvertiser>,
}

impl LanSyncServer {
    /// Starts the LAN sync server on `bind_host:port` (pass `port = 0` for an ephemeral port).
    pub async fn start(
        db: Arc<Database>,
        prefs: Arc<PreferencesStore>,
        bind_host: &str,
        port: u16,
        enable_mdns: bool,
    ) -> std::io::Result<Self> {
        let listener = TcpListener::bind((bind_host, port)).await?;
        let bound_addr = listener.local_addr()?;
        let local_ip = if bind_host == "127.0.0.1" || bind_host == "::1" {
            bind_host.to_string()
        } else {
            detect_local_ipv4()
        };

        let (live_tx, _) = broadcast::channel::<LivePresenceSnapshot>(64);
        let latest_presence = Arc::new(RwLock::new(None));
        let on_sync_event = Arc::new(std::sync::RwLock::new(None));

        let state = ServerState {
            db,
            prefs: Arc::clone(&prefs),
            live_tx: live_tx.clone(),
            latest_presence: Arc::clone(&latest_presence),
            on_sync_event: Arc::clone(&on_sync_event),
        };

        let app = Router::new()
            .route("/sync/ping", get(handle_ping))
            .route("/sync/delta", post(handle_delta))
            .route("/sync/live", get(handle_live_ws))
            .with_state(state);

        let (shutdown_tx, shutdown_rx) = oneshot::channel::<()>();
        let join_handle = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                app.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .with_graceful_shutdown(async move {
                let _ = shutdown_rx.await;
            })
            .await;
        });

        let mdns = if enable_mdns {
            let p = prefs.get();
            Some(MdnsAdvertiser::start(
                &p.device_id,
                &p.device_name,
                &local_ip,
                bound_addr.port(),
            ))
        } else {
            None
        };

        Ok(Self {
            bound_addr,
            local_ip,
            live_tx,
            latest_presence,
            on_sync_event,
            shutdown_tx: Some(shutdown_tx),
            join_handle: Some(join_handle),
            mdns,
        })
    }

    /// Registers an optional callback invoked whenever an incoming `POST /sync/delta` succeeds.
    pub fn set_on_sync_event(&self, callback: SyncEventCallback) {
        if let Ok(mut guard) = self.on_sync_event.write() {
            *guard = Some(callback);
        }
    }

    pub fn bound_port(&self) -> u16 {
        self.bound_addr.port()
    }

    pub fn bound_addr(&self) -> SocketAddr {
        self.bound_addr
    }

    pub fn local_ip(&self) -> &str {
        &self.local_ip
    }

    /// Publishes a live playback presence snapshot to all connected `WS /sync/live` clients.
    pub async fn publish_live_presence(&self, snapshot: LivePresenceSnapshot) {
        *self.latest_presence.write().await = Some(snapshot.clone());
        let _ = self.live_tx.send(snapshot);
    }

    /// Gracefully stops the server and unregisters mDNS.
    pub async fn shutdown(mut self) {
        if let Some(mut mdns) = self.mdns.take() {
            mdns.stop();
        }
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
        if let Some(handle) = self.join_handle.take() {
            let _ = handle.await;
        }
    }
}

impl Drop for LanSyncServer {
    fn drop(&mut self) {
        if let Some(mut mdns) = self.mdns.take() {
            mdns.stop();
        }
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// Verifies HMAC-SHA256 using `X-Collecto-Timestamp`/`X-Collecto-Signature` headers,
/// falling back to `ts`/`sig` query parameters (matching Kotlin `LanSyncServer.kt`).
fn verify_auth(
    headers: &HeaderMap,
    query: &HashMap<String, String>,
    secret: &str,
    method: &str,
    path: &str,
    body_bytes: &[u8],
) -> bool {
    let ts_str = headers
        .get(HEADER_TIMESTAMP)
        .and_then(|v| v.to_str().ok())
        .map(str::to_string)
        .or_else(|| query.get("ts").cloned());

    let sig_str = headers
        .get(HEADER_SIGNATURE)
        .and_then(|v| v.to_str().ok())
        .map(str::to_string)
        .or_else(|| query.get("sig").cloned());

    let (Some(ts_raw), Some(sig)) = (ts_str, sig_str) else {
        return false;
    };
    let Ok(ts) = ts_raw.trim().parse::<i64>() else {
        return false;
    };

    verify_request(secret, ts, method, path, body_bytes, &sig)
}

async fn handle_ping(
    State(state): State<ServerState>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> Response {
    let prefs = state.prefs.get();
    if !verify_auth(
        &headers,
        &query,
        &prefs.shared_secret_base64_url,
        "GET",
        "/sync/ping",
        &[],
    ) {
        return (StatusCode::UNAUTHORIZED, "Invalid or expired signature").into_response();
    }

    let ping = SyncPingResponse {
        device_id: prefs.device_id,
        device_name: prefs.device_name,
        protocol_version: PROTOCOL_VERSION,
        server_time_epoch_ms: now_epoch_ms(),
    };
    let Ok(plaintext) = serde_json::to_string(&ping) else {
        return StatusCode::INTERNAL_SERVER_ERROR.into_response();
    };
    match encrypt_string(&plaintext, &prefs.shared_secret_base64_url) {
        Ok(envelope) => (StatusCode::OK, Json(envelope)).into_response(),
        Err(_) => StatusCode::INTERNAL_SERVER_ERROR.into_response(),
    }
}

async fn handle_delta(
    State(state): State<ServerState>,
    ConnectInfo(remote_addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
    body: Bytes,
) -> Response {
    let prefs = state.prefs.get();
    if !verify_auth(
        &headers,
        &query,
        &prefs.shared_secret_base64_url,
        "POST",
        "/sync/delta",
        &body,
    ) {
        return (StatusCode::UNAUTHORIZED, "Invalid or expired signature").into_response();
    }

    let Ok(envelope) = serde_json::from_slice::<EncryptedEnvelope>(&body) else {
        return (
            StatusCode::BAD_REQUEST,
            "Unable to decrypt or parse delta payload",
        )
            .into_response();
    };
    let Ok(plaintext) = decrypt_string(&envelope, &prefs.shared_secret_base64_url) else {
        return (
            StatusCode::BAD_REQUEST,
            "Unable to decrypt or parse delta payload",
        )
            .into_response();
    };
    let Ok(req) = serde_json::from_str::<DeltaSyncRequest>(&plaintext) else {
        return (
            StatusCode::BAD_REQUEST,
            "Unable to decrypt or parse delta payload",
        )
            .into_response();
    };

    // 1. Fetch local events updated since peer's cursor (before merging incoming so we don't echo them back)
    let outgoing_db = match state.db.get_sync_events_since(req.since_cursor_epoch) {
        Ok(events) => events,
        Err(err) => {
            return (
                StatusCode::INTERNAL_SERVER_ERROR,
                format!("Database query failed: {err}"),
            )
                .into_response();
        }
    };

    // 2. Merge incoming peer events into local SQLite DB (with OverlapDeduplicator)
    let incoming_db: Vec<_> = req.events.iter().map(SyncListenEventPayload::to_db).collect();
    if let Err(err) = state.db.merge_synced_events(&incoming_db, None) {
        return (
            StatusCode::INTERNAL_SERVER_ERROR,
            format!("Database merge failed: {err}"),
        )
            .into_response();
    }

    // 3. Automatically register/update the authenticated incoming peer in sync_peers
    let sender_id = req.sender_device_id.trim();
    if !sender_id.is_empty() && sender_id != prefs.device_id {
        let existing = state
            .db
            .get_sync_peers()
            .ok()
            .and_then(|peers| peers.into_iter().find(|p| p.device_id == sender_id));
        let now_ms = now_epoch_ms();
        let peer_record = SyncPeerRecord {
            device_id: sender_id.to_string(),
            device_name: existing
                .as_ref()
                .map(|p| p.device_name.clone())
                .filter(|n| !n.trim().is_empty())
                .unwrap_or_else(|| "Android Device".to_string()),
            host: remote_addr.ip().to_string(),
            port: existing.as_ref().map(|p| p.port).unwrap_or(8765),
            shared_secret: prefs.shared_secret_base64_url.clone(),
            last_sync_cursor_epoch: existing
                .as_ref()
                .map(|p| p.last_sync_cursor_epoch)
                .unwrap_or(0),
            last_synced_at_epoch: now_ms,
            manual_host_override: None,
            manual_port_override: None,
        };
        let _ = state.db.upsert_sync_peer(&peer_record);
    }

    let mut new_cursor = req.since_cursor_epoch;
    let outgoing_wire: Vec<SyncListenEventPayload> = outgoing_db
        .into_iter()
        .map(|ev| {
            if ev.updated_at_epoch > new_cursor {
                new_cursor = ev.updated_at_epoch;
            }
            SyncListenEventPayload::from_db(ev)
        })
        .collect();

    let resp = DeltaSyncResponse {
        server_device_id: prefs.device_id,
        new_cursor_epoch: new_cursor,
        events: outgoing_wire,
        dropped_duplicate_uuids: Vec::new(),
    };

    let Ok(resp_json) = serde_json::to_string(&resp) else {
        return StatusCode::INTERNAL_SERVER_ERROR.into_response();
    };
    match encrypt_string(&resp_json, &prefs.shared_secret_base64_url) {
        Ok(resp_env) => {
            if let Ok(guard) = state.on_sync_event.read() {
                if let Some(cb) = guard.as_ref() {
                    cb();
                }
            }
            (StatusCode::OK, Json(resp_env)).into_response()
        }
        Err(_) => StatusCode::INTERNAL_SERVER_ERROR.into_response(),
    }
}

async fn handle_live_ws(
    ws: WebSocketUpgrade,
    State(state): State<ServerState>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> Response {
    let prefs = state.prefs.get();
    let authorized = verify_auth(
        &headers,
        &query,
        &prefs.shared_secret_base64_url,
        "GET",
        "/sync/live",
        &[],
    );
    let secret = prefs.shared_secret_base64_url;

    ws.on_upgrade(move |socket| handle_live_socket(socket, state, secret, authorized))
}

async fn handle_live_socket(
    mut socket: WebSocket,
    state: ServerState,
    secret: String,
    authorized: bool,
) {
    if !authorized {
        let _ = socket
            .send(Message::Close(Some(CloseFrame {
                code: 1008,
                reason: "Unauthorized".into(),
            })))
            .await;
        return;
    }

    let mut rx = state.live_tx.subscribe();

    // Send latest cached presence immediately if available
    if let Some(latest) = state.latest_presence.read().await.clone() {
        if send_encrypted_presence(&mut socket, &latest, &secret)
            .await
            .is_err()
        {
            return;
        }
    }

    loop {
        tokio::select! {
            recv = rx.recv() => {
                match recv {
                    Ok(snapshot) => {
                        if send_encrypted_presence(&mut socket, &snapshot, &secret).await.is_err() {
                            break;
                        }
                    }
                    Err(broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(broadcast::error::RecvError::Closed) => break,
                }
            }
            incoming = socket.recv() => {
                match incoming {
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Ok(Message::Ping(payload))) => {
                        if socket.send(Message::Pong(payload)).await.is_err() {
                            break;
                        }
                    }
                    Some(Ok(_)) => {}
                    Some(Err(_)) => break,
                }
            }
        }
    }
}

async fn send_encrypted_presence(
    socket: &mut WebSocket,
    snapshot: &LivePresenceSnapshot,
    secret: &str,
) -> Result<(), ()> {
    let plaintext = serde_json::to_string(snapshot).map_err(|_| ())?;
    let envelope = encrypt_string(&plaintext, secret).map_err(|_| ())?;
    let frame_json = serde_json::to_string(&envelope).map_err(|_| ())?;
    socket
        .send(Message::Text(frame_json))
        .await
        .map_err(|_| ())
}
