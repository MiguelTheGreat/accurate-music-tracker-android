use crate::protocol::{
    derive_session_id, emit_event, now_epoch_ms, BridgeCommand, BridgeEvent, SessionDeduplicator,
    SessionSnapshot, ThumbnailCache, MAX_THUMBNAIL_BYTES,
};
use std::collections::{HashMap, HashSet};
use std::io::{self, BufRead};
use std::sync::mpsc::{self, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;
use windows::core::Result as WinResult;
use windows::Foundation::{EventRegistrationToken, TypedEventHandler};
use windows::Media::Control::{
    GlobalSystemMediaTransportControlsSession, GlobalSystemMediaTransportControlsSessionManager,
    GlobalSystemMediaTransportControlsSessionPlaybackStatus, MediaPropertiesChangedEventArgs,
    PlaybackInfoChangedEventArgs, SessionsChangedEventArgs, TimelinePropertiesChangedEventArgs,
};
use windows::Storage::Streams::{DataReader, IRandomAccessStreamReference};
use windows::Win32::System::Com::{CoInitializeEx, CoUninitialize, COINIT_MULTITHREADED};

const POLL_INTERVAL: Duration = Duration::from_secs(2);
const HEARTBEAT_EVERY_TICKS: u32 = 7;

struct ComGuard;

impl ComGuard {
    fn init_multithreaded() -> WinResult<Self> {
        unsafe {
            CoInitializeEx(None, COINIT_MULTITHREADED).ok()?;
        }
        Ok(Self)
    }
}

impl Drop for ComGuard {
    fn drop(&mut self) {
        unsafe {
            CoUninitialize();
        }
    }
}

enum WorkerMsg {
    SessionsChanged,
    SessionUpdated(String),
    TogglePlayPause(Option<String>),
}

struct TrackedSession {
    session: GlobalSystemMediaTransportControlsSession,
    aumid: String,
    playback_token: EventRegistrationToken,
    media_token: EventRegistrationToken,
    timeline_token: EventRegistrationToken,
}

impl TrackedSession {
    fn unregister(&self) {
        let _ = self.session.RemovePlaybackInfoChanged(self.playback_token);
        let _ = self.session.RemoveMediaPropertiesChanged(self.media_token);
        let _ = self.session.RemoveTimelinePropertiesChanged(self.timeline_token);
    }
}

/// Spawns a background thread that reads NDJSON commands from `stdin` and exits cleanly on EOF.
fn spawn_stdin_eof_watcher(tx: Sender<WorkerMsg>) {
    thread::spawn(move || {
        let stdin = io::stdin();
        let mut reader = stdin.lock();
        let mut line = String::new();
        loop {
            line.clear();
            match reader.read_line(&mut line) {
                Ok(0) | Err(_) => std::process::exit(0),
                Ok(_) => {
                    let trimmed = line.trim();
                    if trimmed.is_empty() {
                        continue;
                    }
                    if let Ok(cmd) = serde_json::from_str::<BridgeCommand>(trimmed) {
                        match cmd {
                            BridgeCommand::TogglePlayPause { session_id } => {
                                let _ = tx.send(WorkerMsg::TogglePlayPause(session_id));
                            }
                        }
                    }
                }
            }
        }
    });
}

fn write_event(stdout: &Arc<Mutex<io::Stdout>>, event: &BridgeEvent) {
    if let Ok(mut guard) = stdout.lock() {
        if emit_event(&mut *guard, event).is_err() {
            // Broken pipe — parent process closed stdout; exit cleanly.
            std::process::exit(0);
        }
    }
}

fn map_playback_status(status: GlobalSystemMediaTransportControlsSessionPlaybackStatus) -> &'static str {
    match status {
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing => "PLAYING",
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Paused => "PAUSED",
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Stopped => "STOPPED",
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Changing => "BUFFERING",
        _ => "NONE",
    }
}

fn read_thumbnail_bytes(thumb_ref: &IRandomAccessStreamReference) -> Option<Vec<u8>> {
    let stream = thumb_ref.OpenReadAsync().ok()?.get().ok()?;
    let size = stream.Size().ok()?;
    if size == 0 || size as usize > MAX_THUMBNAIL_BYTES {
        return None;
    }

    let input_stream = stream.GetInputStreamAt(0).ok()?;
    let reader = DataReader::CreateDataReader(&input_stream).ok()?;
    let loaded = reader.LoadAsync(size as u32).ok()?.get().ok()?;
    if loaded == 0 || loaded as usize > MAX_THUMBNAIL_BYTES {
        return None;
    }

    let mut bytes = vec![0u8; loaded as usize];
    reader.ReadBytes(&mut bytes).ok()?;
    Some(bytes)
}

fn build_snapshot(
    session_id: &str,
    aumid: &str,
    session: &GlobalSystemMediaTransportControlsSession,
    thumbnail_cache: &mut ThumbnailCache,
) -> Option<SessionSnapshot> {
    let playback_info = session.GetPlaybackInfo().ok()?;
    let playback_status = playback_info
        .PlaybackStatus()
        .map(map_playback_status)
        .unwrap_or("NONE")
        .to_string();
    let playback_speed = playback_info
        .PlaybackRate()
        .ok()
        .and_then(|r| r.Value().ok())
        .map(|v| v as f32)
        .unwrap_or(1.0);

    let (position_ms, duration_ms) = match session.GetTimelineProperties() {
        Ok(timeline) => {
            let start = timeline.StartTime().map(|t| t.Duration).unwrap_or(0);
            let end = timeline.EndTime().map(|t| t.Duration).unwrap_or(0);
            let pos = timeline.Position().map(|t| t.Duration).unwrap_or(0);
            let dur_ms = (end - start).max(0) / 10_000;
            let pos_ms = (pos - start).max(0) / 10_000;
            (pos_ms, dur_ms)
        }
        Err(_) => (0, 0),
    };

    let (title, artist, album, album_artist, raw_thumb) = match session
        .TryGetMediaPropertiesAsync()
        .ok()
        .and_then(|op| op.get().ok())
    {
        Some(props) => {
            let title = props.Title().map(|s| s.to_string_lossy()).unwrap_or_default();
            let artist = props.Artist().map(|s| s.to_string_lossy()).unwrap_or_default();
            let album = props
                .AlbumTitle()
                .map(|s| s.to_string_lossy())
                .unwrap_or_default();
            let album_artist = props
                .AlbumArtist()
                .ok()
                .map(|s| s.to_string_lossy())
                .filter(|s| !s.trim().is_empty());
            let raw_thumb = props
                .Thumbnail()
                .ok()
                .and_then(|thumb_ref| read_thumbnail_bytes(&thumb_ref));
            (title, artist, album, album_artist, raw_thumb)
        }
        None => (String::new(), String::new(), String::new(), None, None),
    };

    let (thumbnail_hash, thumbnail_base64) =
        thumbnail_cache.prepare_thumbnail(session_id, raw_thumb.as_deref());

    Some(SessionSnapshot {
        session_id: session_id.to_string(),
        aumid: aumid.to_string(),
        title,
        artist,
        album,
        album_artist,
        playback_status,
        position_ms,
        duration_ms,
        playback_speed,
        thumbnail_hash,
        thumbnail_base64,
        timestamp_ms: now_epoch_ms(),
    })
}

fn emit_session_snapshot(
    session_id: &str,
    tracked: &TrackedSession,
    thumbnail_cache: &mut ThumbnailCache,
    dedup: &mut SessionDeduplicator,
    stdout: &Arc<Mutex<io::Stdout>>,
) {
    if let Some(snapshot) = build_snapshot(session_id, &tracked.aumid, &tracked.session, thumbnail_cache) {
        if dedup.should_emit(&snapshot) {
            write_event(stdout, &BridgeEvent::SessionUpdated(snapshot));
        }
    }
}

fn sync_sessions(
    manager: &GlobalSystemMediaTransportControlsSessionManager,
    tracked_sessions: &mut HashMap<String, TrackedSession>,
    thumbnail_cache: &mut ThumbnailCache,
    dedup: &mut SessionDeduplicator,
    tx: &Sender<WorkerMsg>,
    stdout: &Arc<Mutex<io::Stdout>>,
) {
    let sessions = match manager.GetSessions() {
        Ok(s) => s,
        Err(err) => {
            write_event(
                stdout,
                &BridgeEvent::Error {
                    message: format!("Failed to enumerate GSMTC sessions: {err}"),
                    recoverable: true,
                },
            );
            return;
        }
    };

    let mut active_ids = HashSet::new();
    let count = sessions.Size().unwrap_or(0);

    for idx in 0..count {
        let Ok(session) = sessions.GetAt(idx) else {
            continue;
        };
        let aumid = session
            .SourceAppUserModelId()
            .map(|s| s.to_string_lossy())
            .unwrap_or_default();
        if aumid.is_empty() {
            continue;
        }
        let session_id = derive_session_id(&aumid);
        active_ids.insert(session_id.clone());

        if !tracked_sessions.contains_key(&session_id) {
            let tx_playback = tx.clone();
            let sid_playback = session_id.clone();
            let playback_token = match session.PlaybackInfoChanged(&TypedEventHandler::<
                GlobalSystemMediaTransportControlsSession,
                PlaybackInfoChangedEventArgs,
            >::new(move |_, _| {
                let _ = tx_playback.send(WorkerMsg::SessionUpdated(sid_playback.clone()));
                Ok(())
            })) {
                Ok(t) => t,
                Err(_) => continue,
            };

            let tx_media = tx.clone();
            let sid_media = session_id.clone();
            let media_token = match session.MediaPropertiesChanged(&TypedEventHandler::<
                GlobalSystemMediaTransportControlsSession,
                MediaPropertiesChangedEventArgs,
            >::new(move |_, _| {
                let _ = tx_media.send(WorkerMsg::SessionUpdated(sid_media.clone()));
                Ok(())
            })) {
                Ok(t) => t,
                Err(_) => {
                    let _ = session.RemovePlaybackInfoChanged(playback_token);
                    continue;
                }
            };

            let tx_timeline = tx.clone();
            let sid_timeline = session_id.clone();
            let timeline_token = match session.TimelinePropertiesChanged(&TypedEventHandler::<
                GlobalSystemMediaTransportControlsSession,
                TimelinePropertiesChangedEventArgs,
            >::new(move |_, _| {
                let _ = tx_timeline.send(WorkerMsg::SessionUpdated(sid_timeline.clone()));
                Ok(())
            })) {
                Ok(t) => t,
                Err(_) => {
                    let _ = session.RemovePlaybackInfoChanged(playback_token);
                    let _ = session.RemoveMediaPropertiesChanged(media_token);
                    continue;
                }
            };

            let tracked = TrackedSession {
                session,
                aumid,
                playback_token,
                media_token,
                timeline_token,
            };
            emit_session_snapshot(&session_id, &tracked, thumbnail_cache, dedup, stdout);
            tracked_sessions.insert(session_id, tracked);
        }
    }

    let removed_ids: Vec<String> = tracked_sessions
        .keys()
        .filter(|id| !active_ids.contains(*id))
        .cloned()
        .collect();

    for removed_id in removed_ids {
        if let Some(tracked) = tracked_sessions.remove(&removed_id) {
            tracked.unregister();
            thumbnail_cache.remove_session(&removed_id);
            dedup.remove_session(&removed_id);
            write_event(
                stdout,
                &BridgeEvent::SessionRemoved {
                    session_id: removed_id,
                    aumid: tracked.aumid,
                    timestamp_ms: now_epoch_ms(),
                },
            );
        }
    }
}

/// Runs the Windows WinRT GSMTC event loop until `stdin` closes or a fatal error occurs.
pub fn run(stdout: Arc<Mutex<io::Stdout>>) -> WinResult<()> {
    let (tx, rx) = mpsc::channel::<WorkerMsg>();
    spawn_stdin_eof_watcher(tx.clone());

    let _com_guard = ComGuard::init_multithreaded()?;
    let manager = GlobalSystemMediaTransportControlsSessionManager::RequestAsync()?.get()?;

    let tx_sessions = tx.clone();
    let sessions_token = manager.SessionsChanged(&TypedEventHandler::<
        GlobalSystemMediaTransportControlsSessionManager,
        SessionsChangedEventArgs,
    >::new(move |_, _| {
        let _ = tx_sessions.send(WorkerMsg::SessionsChanged);
        Ok(())
    }))?;

    let mut tracked_sessions: HashMap<String, TrackedSession> = HashMap::new();
    let mut thumbnail_cache = ThumbnailCache::new();
    let mut dedup = SessionDeduplicator::new();

    // Perform initial session discovery immediately.
    sync_sessions(
        &manager,
        &mut tracked_sessions,
        &mut thumbnail_cache,
        &mut dedup,
        &tx,
        &stdout,
    );

    let mut poll_ticks: u32 = 0;

    loop {
        match rx.recv_timeout(POLL_INTERVAL) {
            Ok(WorkerMsg::SessionsChanged) => {
                sync_sessions(
                    &manager,
                    &mut tracked_sessions,
                    &mut thumbnail_cache,
                    &mut dedup,
                    &tx,
                    &stdout,
                );
            }
            Ok(WorkerMsg::SessionUpdated(session_id)) => {
                if let Some(tracked) = tracked_sessions.get(&session_id) {
                    emit_session_snapshot(
                        &session_id,
                        tracked,
                        &mut thumbnail_cache,
                        &mut dedup,
                        &stdout,
                    );
                }
            }
            Ok(WorkerMsg::TogglePlayPause(target_sid)) => {
                let resolved_sid = target_sid
                    .filter(|sid| tracked_sessions.contains_key(sid))
                    .or_else(|| {
                        manager
                            .GetCurrentSession()
                            .ok()
                            .and_then(|s| s.SourceAppUserModelId().ok())
                            .map(|aumid| derive_session_id(&aumid.to_string_lossy()))
                            .filter(|sid| tracked_sessions.contains_key(sid))
                    })
                    .or_else(|| tracked_sessions.keys().next().cloned());

                if let Some(sid) = resolved_sid {
                    if let Some(tracked) = tracked_sessions.get(&sid) {
                        let _ = tracked
                            .session
                            .TryTogglePlayPauseAsync()
                            .and_then(|op| op.get());
                        emit_session_snapshot(
                            &sid,
                            tracked,
                            &mut thumbnail_cache,
                            &mut dedup,
                            &stdout,
                        );
                    }
                } else if let Ok(current) = manager.GetCurrentSession() {
                    let _ = current.TryTogglePlayPauseAsync().and_then(|op| op.get());
                }
            }
            Err(RecvTimeoutError::Timeout) => {
                // Re-sync & poll active sessions to catch Chromium/Electron apps that swap tracks
                // without firing WinRT MediaPropertiesChanged events. SessionDeduplicator ensures
                // stdout stays silent when nothing changed.
                sync_sessions(
                    &manager,
                    &mut tracked_sessions,
                    &mut thumbnail_cache,
                    &mut dedup,
                    &tx,
                    &stdout,
                );
                let session_ids: Vec<String> = tracked_sessions.keys().cloned().collect();
                for sid in session_ids {
                    if let Some(tracked) = tracked_sessions.get(&sid) {
                        emit_session_snapshot(
                            &sid,
                            tracked,
                            &mut thumbnail_cache,
                            &mut dedup,
                            &stdout,
                        );
                    }
                }
                poll_ticks = poll_ticks.wrapping_add(1);
                if poll_ticks % HEARTBEAT_EVERY_TICKS == 0 {
                    write_event(
                        &stdout,
                        &BridgeEvent::Heartbeat {
                            timestamp_ms: now_epoch_ms(),
                        },
                    );
                }
            }
            Err(RecvTimeoutError::Disconnected) => break,
        }
    }

    let _ = manager.RemoveSessionsChanged(sessions_token);
    for tracked in tracked_sessions.values() {
        tracked.unregister();
    }

    Ok(())
}
