use crate::tracking::{MediaBridgeEvent, MediaCommand};
use std::path::PathBuf;
use std::sync::mpsc::{Receiver, Sender};

#[cfg(not(windows))]
pub fn spawn_smtc_bridge(
    _artwork_cache_dir: PathBuf,
    event_tx: Sender<MediaBridgeEvent>,
    _cmd_rx: Receiver<MediaCommand>,
) -> std::io::Result<()> {
    let _ = event_tx.send(MediaBridgeEvent::BridgeStatus(
        "WinRT SMTC unavailable on non-Windows".to_string(),
    ));
    Ok(())
}

#[cfg(windows)]
pub fn spawn_smtc_bridge(
    artwork_cache_dir: PathBuf,
    event_tx: Sender<MediaBridgeEvent>,
    cmd_rx: Receiver<MediaCommand>,
) -> std::io::Result<()> {
    std::thread::Builder::new()
        .name("collecto-win-smtc".to_string())
        .spawn(move || {
            if let Err(err) = run_smtc_loop(artwork_cache_dir, &event_tx, cmd_rx) {
                let _ = event_tx.send(MediaBridgeEvent::BridgeStatus(format!(
                    "SMTC error: {err}"
                )));
            }
        })?;
    Ok(())
}

#[cfg(windows)]
fn run_smtc_loop(
    artwork_cache_dir: PathBuf,
    event_tx: &Sender<MediaBridgeEvent>,
    cmd_rx: Receiver<MediaCommand>,
) -> Result<(), String> {
    use crate::domain::browser_guard::{BrowserMediaGuard, MediaSourceCategory};
    use crate::domain::session_engine::PlaybackStatus;
    use crate::tracking::win_browser_site::{self, ResolvedBrowserSite};
    use crate::tracking::{
        derive_session_id, short_sha256_hex, SessionDeduplicator, SessionSnapshot,
        MAX_THUMBNAIL_BYTES,
    };
    use std::collections::{HashMap, HashSet};
    use std::fs;
    use std::sync::mpsc;
    use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
    use windows::Foundation::{EventRegistrationToken, TypedEventHandler};
    use windows::Media::Control::{
        GlobalSystemMediaTransportControlsSession,
        GlobalSystemMediaTransportControlsSessionManager,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus,
    };
    use windows::Media::MediaPlaybackType;
    use windows::Storage::Streams::{Buffer, InputStreamOptions};
    use windows::Win32::System::Com::{CoInitializeEx, CoUninitialize, COINIT_MULTITHREADED};

    struct ComGuard;
    impl Drop for ComGuard {
        fn drop(&mut self) {
            unsafe {
                CoUninitialize();
            }
        }
    }

    unsafe {
        let hr = CoInitializeEx(None, COINIT_MULTITHREADED);
        if hr.is_err() {
            return Err(format!("CoInitializeEx failed: {hr:?}"));
        }
    }
    let _com = ComGuard;

    let manager = GlobalSystemMediaTransportControlsSessionManager::RequestAsync()
        .map_err(|e| e.to_string())?
        .get()
        .map_err(|e| e.to_string())?;

    let (wake_tx, wake_rx) = mpsc::channel::<()>();

    // Forward incoming MediaCommands into an internal queue while immediately waking the loop.
    let (inner_cmd_tx, inner_cmd_rx) = mpsc::channel::<MediaCommand>();
    let wake_tx_cmd = wake_tx.clone();
    let _ = std::thread::Builder::new()
        .name("collecto-smtc-cmd".to_string())
        .spawn(move || {
            while let Ok(cmd) = cmd_rx.recv() {
                let is_shutdown = matches!(cmd, MediaCommand::Shutdown);
                let _ = inner_cmd_tx.send(cmd);
                let _ = wake_tx_cmd.send(());
                if is_shutdown {
                    break;
                }
            }
        });

    // Subscribe to manager-level SessionsChanged for instant detection of new/closed players.
    let wake_tx_mgr = wake_tx.clone();
    let _sessions_changed_token: Option<EventRegistrationToken> = manager
        .SessionsChanged(&TypedEventHandler::new(move |_sender, _args| {
            let _ = wake_tx_mgr.send(());
            Ok(())
        }))
        .ok();

    let _ = event_tx.send(MediaBridgeEvent::BridgeStatus("Connected".to_string()));

    let mut dedup = SessionDeduplicator::new();
    let mut known_sessions: HashMap<String, String> = HashMap::new(); // session_id -> aumid
    let mut session_tokens: HashMap<
        String,
        (
            GlobalSystemMediaTransportControlsSession,
            Option<EventRegistrationToken>,
            Option<EventRegistrationToken>,
            Option<EventRegistrationToken>,
        ),
    > = HashMap::new();
    let mut saved_hashes: HashSet<String> = HashSet::new();
    let mut site_cache: HashMap<(String, String, String), (Option<ResolvedBrowserSite>, Instant)> =
        HashMap::new();
    let mut thumb_cache: HashMap<String, (String, String, String, Option<String>, Option<String>)> =
        HashMap::new();
    // Tracks the last thumbnail hash seen for a different track on each session_id so
    // stale browser SMTC thumbnails (e.g. previous YouTube video art lingering after
    // switching to YouTube Music) are rejected until the browser updates the thumbnail.
    let mut last_seen_thumb_by_session: HashMap<String, (String, String, String, String)> =
        HashMap::new();

    let map_status = |s: GlobalSystemMediaTransportControlsSessionPlaybackStatus| match s {
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing => PlaybackStatus::Playing,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Paused => PlaybackStatus::Paused,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Stopped => PlaybackStatus::Stopped,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus::Changing => {
            PlaybackStatus::Buffering
        }
        _ => PlaybackStatus::None,
    };

    let read_thumbnail =
        |props: &windows::Media::Control::GlobalSystemMediaTransportControlsSessionMediaProperties|
         -> Option<Vec<u8>> {
            let thumb_ref = props.Thumbnail().ok()?;
            let stream = thumb_ref.OpenReadAsync().ok()?.get().ok()?;
            let size = stream.Size().ok()? as usize;
            if size == 0 || size > MAX_THUMBNAIL_BYTES {
                return None;
            }
            let buf = Buffer::Create(size as u32).ok()?;
            stream
                .ReadAsync(&buf, size as u32, InputStreamOptions::None)
                .ok()?
                .get()
                .ok()?;
            let reader = windows::Storage::Streams::DataReader::FromBuffer(&buf).ok()?;
            let mut bytes = vec![0u8; size];
            reader.ReadBytes(&mut bytes).ok()?;
            Some(bytes)
        };

    loop {
        // Drain pending media commands
        while let Ok(cmd) = inner_cmd_rx.try_recv() {
            match cmd {
                MediaCommand::Shutdown => return Ok(()),
                MediaCommand::TogglePlayPause(ref target)
                | MediaCommand::SkipNext(ref target)
                | MediaCommand::SkipPrevious(ref target) => {
                    if let Ok(sessions) = manager.GetSessions() {
                        let count = sessions.Size().unwrap_or(0);
                        let mut chosen = manager.GetCurrentSession().ok();
                        if let Some(target_id) = target.as_ref() {
                            for i in 0..count {
                                if let Ok(s) = sessions.GetAt(i) {
                                    let aumid = s
                                        .SourceAppUserModelId()
                                        .map(|h| h.to_string())
                                        .unwrap_or_default();
                                    if derive_session_id(&aumid) == *target_id
                                        || aumid.eq_ignore_ascii_case(target_id)
                                    {
                                        chosen = Some(s);
                                        break;
                                    }
                                }
                            }
                        }
                        if let Some(session) = chosen {
                            match cmd {
                                MediaCommand::TogglePlayPause(_) => {
                                    let _ = session.TryTogglePlayPauseAsync();
                                }
                                MediaCommand::SkipNext(_) => {
                                    let _ = session.TrySkipNextAsync();
                                }
                                MediaCommand::SkipPrevious(_) => {
                                    let _ = session.TrySkipPreviousAsync();
                                }
                                MediaCommand::Shutdown => return Ok(()),
                            }
                        }
                    }
                }
            }
        }

        // Poll active sessions, deduplicating multiple sessions sharing the same session_id
        // within a single poll pass (prefer Playing, then non-empty title).
        let mut seen_ids = HashSet::new();
        if let Ok(sessions) = manager.GetSessions() {
            let count = sessions.Size().unwrap_or(0);
            let mut best_by_id: HashMap<
                String,
                (
                    GlobalSystemMediaTransportControlsSession,
                    String,
                    windows::Media::Control::GlobalSystemMediaTransportControlsSessionMediaProperties,
                    PlaybackStatus,
                    f32,
                    String,
                ),
            > = HashMap::new();

            for i in 0..count {
                let Ok(session) = sessions.GetAt(i) else {
                    continue;
                };
                let aumid = session
                    .SourceAppUserModelId()
                    .map(|h| h.to_string())
                    .unwrap_or_default();
                if aumid.trim().is_empty() {
                    continue;
                }
                let session_id = derive_session_id(&aumid);
                seen_ids.insert(session_id.clone());
                known_sessions.insert(session_id.clone(), aumid.clone());

                let (status, speed) = session
                    .GetPlaybackInfo()
                    .map(|info| {
                        let st = info
                            .PlaybackStatus()
                            .map(map_status)
                            .unwrap_or(PlaybackStatus::None);
                        let sp = info
                            .PlaybackRate()
                            .and_then(|r| r.Value())
                            .map(|v| v as f32)
                            .unwrap_or(1.0);
                        (st, sp)
                    })
                    .unwrap_or((PlaybackStatus::None, 1.0));

                let Ok(props) = session
                    .TryGetMediaPropertiesAsync()
                    .and_then(|op| op.get())
                else {
                    continue;
                };
                let title = props.Title().map(|h| h.to_string()).unwrap_or_default();

                let rank = |st: PlaybackStatus, t: &str| -> (u8, u8) {
                    let playing_score = if st == PlaybackStatus::Playing { 1 } else { 0 };
                    let title_score = if !t.trim().is_empty() { 1 } else { 0 };
                    (playing_score, title_score)
                };

                let should_replace = match best_by_id.get(&session_id) {
                    None => true,
                    Some((_, _, _, existing_status, _, existing_title)) => {
                        rank(status, &title) > rank(*existing_status, existing_title)
                    }
                };
                if should_replace {
                    best_by_id.insert(session_id, (session, aumid, props, status, speed, title));
                }
            }

            for (session_id, (session, aumid, props, status, speed, title)) in best_by_id {
                // Subscribe to per-session events, re-subscribing if WinRT recycled the COM session instance.
                let needs_subscribe = match session_tokens.get(&session_id) {
                    None => true,
                    Some((stored_sess, _, _, _)) => stored_sess != &session,
                };
                if needs_subscribe {
                    if let Some((old_sess, mp_tok, pi_tok, tl_tok)) =
                        session_tokens.remove(&session_id)
                    {
                        if let Some(tok) = mp_tok {
                            let _ = old_sess.RemoveMediaPropertiesChanged(tok);
                        }
                        if let Some(tok) = pi_tok {
                            let _ = old_sess.RemovePlaybackInfoChanged(tok);
                        }
                        if let Some(tok) = tl_tok {
                            let _ = old_sess.RemoveTimelinePropertiesChanged(tok);
                        }
                    }
                    let wake_mp = wake_tx.clone();
                    let mp_token = session
                        .MediaPropertiesChanged(&TypedEventHandler::new(move |_s, _a| {
                            let _ = wake_mp.send(());
                            Ok(())
                        }))
                        .ok();
                    let wake_pi = wake_tx.clone();
                    let pi_token = session
                        .PlaybackInfoChanged(&TypedEventHandler::new(move |_s, _a| {
                            let _ = wake_pi.send(());
                            Ok(())
                        }))
                        .ok();
                    let wake_tl = wake_tx.clone();
                    let tl_token = session
                        .TimelinePropertiesChanged(&TypedEventHandler::new(move |_s, _a| {
                            let _ = wake_tl.send(());
                            Ok(())
                        }))
                        .ok();
                    session_tokens.insert(
                        session_id.clone(),
                        (session.clone(), mp_token, pi_token, tl_token),
                    );
                }

                let artist = props.Artist().map(|h| h.to_string()).unwrap_or_default();
                let album = props
                    .AlbumTitle()
                    .map(|h| h.to_string())
                    .unwrap_or_default();
                let album_artist = props
                    .AlbumArtist()
                    .map(|h| h.to_string())
                    .ok()
                    .filter(|s| !s.trim().is_empty());
                let track_number = props.TrackNumber().ok().filter(|&n| n > 0);
                let album_track_count = props.AlbumTrackCount().ok().filter(|&n| n > 0);
                let playback_type = props
                    .PlaybackType()
                    .ok()
                    .and_then(|opt| opt.Value().ok())
                    .and_then(|pt| match pt {
                        MediaPlaybackType::Music => Some("Music".to_string()),
                        MediaPlaybackType::Video => Some("Video".to_string()),
                        MediaPlaybackType::Image => Some("Image".to_string()),
                        _ => None,
                    });

                let (browser_site_domain, browser_site_name) =
                    if BrowserMediaGuard::classify_source(&aumid).0 == MediaSourceCategory::Browser {
                        let cache_key = (aumid.clone(), title.clone(), artist.clone());
                        if site_cache.len() > 128 {
                            site_cache.clear();
                        }
                        let should_lookup = match site_cache.get(&cache_key) {
                            Some((Some(_), _)) => false,
                            Some((None, ts)) => ts.elapsed() >= Duration::from_millis(500),
                            None => true,
                        };
                        let resolved = if should_lookup {
                            let res = win_browser_site::resolve_browser_site(&aumid, &title, &artist);
                            site_cache.insert(cache_key, (res.clone(), Instant::now()));
                            res
                        } else {
                            site_cache.get(&cache_key).and_then(|(r, _)| r.clone())
                        };
                        match resolved {
                            Some(site) => (Some(site.domain), Some(site.display_name)),
                            None => (None, None),
                        }
                    } else {
                        (None, None)
                    };

                let now_ms = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .map(|d| d.as_millis() as i64)
                    .unwrap_or(0);

                // WinRT DateTime is 100ns ticks since 1601-01-01 UTC.
                const WINRT_TO_UNIX_EPOCH_TICKS: i64 = 116_444_736_000_000_000;
                let (pos_ms, dur_ms, last_pos_update_ms) = session
                    .GetTimelineProperties()
                    .map(|tl| {
                        let pos = tl.Position().map(|d| d.Duration / 10_000).unwrap_or(0);
                        let end = tl.EndTime().map(|d| d.Duration / 10_000).unwrap_or(0);
                        let upd = tl
                            .LastUpdatedTime()
                            .ok()
                            .map(|dt| {
                                if dt.UniversalTime <= WINRT_TO_UNIX_EPOCH_TICKS {
                                    0
                                } else {
                                    ((dt.UniversalTime - WINRT_TO_UNIX_EPOCH_TICKS) / 10_000)
                                        .clamp(0, now_ms)
                                }
                            })
                            .unwrap_or(0);
                        (pos.max(0), end.max(0), upd)
                    })
                    .unwrap_or((0, 0, 0));

                let cached_thumb = thumb_cache.get(&session_id).and_then(
                    |(ct, ca, calb, chash, cpath)| {
                        if ct == &title && ca == &artist && calb == &album && chash.is_some() {
                            Some((chash.clone(), cpath.clone()))
                        } else {
                            None
                        }
                    },
                );
                let (thumbnail_hash, artwork_path) = if let Some(cached) = cached_thumb {
                    cached
                } else if let Some(bytes) = read_thumbnail(&props) {
                    let hash = short_sha256_hex(&bytes);
                    let is_stale_from_prev_track = last_seen_thumb_by_session
                        .get(&session_id)
                        .map(|(pt, pa, palb, phash)| {
                            let track_changed = pt != &title || pa != &artist;
                            let same_non_empty_album = !album.trim().is_empty()
                                && !palb.trim().is_empty()
                                && album.trim().eq_ignore_ascii_case(palb.trim());
                            track_changed && !same_non_empty_album && phash == &hash
                        })
                        .unwrap_or(false);

                    if is_stale_from_prev_track {
                        // Browser SMTC updated title/artist before thumbnail finished loading;
                        // leave artwork None and re-check on the next 250ms poll.
                        (None, None)
                    } else {
                        let path = artwork_cache_dir.join(format!("{hash}.img"));
                        if !saved_hashes.contains(&hash) {
                            let _ = fs::create_dir_all(&artwork_cache_dir);
                            if fs::write(&path, &bytes).is_ok() {
                                saved_hashes.insert(hash.clone());
                            }
                        }
                        let path_str = path.to_string_lossy().into_owned();
                        thumb_cache.insert(
                            session_id.clone(),
                            (
                                title.clone(),
                                artist.clone(),
                                album.clone(),
                                Some(hash.clone()),
                                Some(path_str.clone()),
                            ),
                        );
                        last_seen_thumb_by_session.insert(
                            session_id.clone(),
                            (title.clone(), artist.clone(), album.clone(), hash.clone()),
                        );
                        (Some(hash), Some(path_str))
                    }
                } else {
                    (None, None)
                };

                let snap = SessionSnapshot {
                    session_id: session_id.clone(),
                    aumid,
                    title,
                    artist,
                    album,
                    album_artist,
                    track_number,
                    album_track_count,
                    playback_status: status,
                    position_ms: pos_ms,
                    duration_ms: dur_ms,
                    playback_speed: speed,
                    thumbnail_hash,
                    artwork_path,
                    last_position_update_ms: last_pos_update_ms,
                    playback_type,
                    browser_site_domain,
                    browser_site_name,
                };

                if dedup.should_emit(&snap) {
                    let _ = event_tx.send(MediaBridgeEvent::SessionUpdated(snap));
                }
            }
        }

        // Emit removals for disappeared sessions and clean up event tokens
        let removed: Vec<(String, String)> = known_sessions
            .iter()
            .filter(|(id, _)| !seen_ids.contains(*id))
            .map(|(id, aumid)| (id.clone(), aumid.clone()))
            .collect();
        for (id, aumid) in removed {
            known_sessions.remove(&id);
            thumb_cache.remove(&id);
            last_seen_thumb_by_session.remove(&id);
            if let Some((sess, mp_tok, pi_tok, tl_tok)) = session_tokens.remove(&id) {
                if let Some(tok) = mp_tok {
                    let _ = sess.RemoveMediaPropertiesChanged(tok);
                }
                if let Some(tok) = pi_tok {
                    let _ = sess.RemovePlaybackInfoChanged(tok);
                }
                if let Some(tok) = tl_tok {
                    let _ = sess.RemoveTimelinePropertiesChanged(tok);
                }
            }
            dedup.remove_session(&id);
            let _ = event_tx.send(MediaBridgeEvent::SessionRemoved {
                session_id: id,
                aumid,
            });
        }

        // Wait for WinRT event, MediaCommand, or 250ms fallback tick, then coalesce any burst.
        let _ = wake_rx.recv_timeout(Duration::from_millis(250));
        while wake_rx.try_recv().is_ok() {}
    }
}
