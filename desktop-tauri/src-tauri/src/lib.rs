pub mod artwork;
pub mod db;
pub mod domain;
pub mod ipc;
pub mod mini_window;
pub mod startup;
pub mod sync;
pub mod tracking;
pub mod tray;

pub use db::preferences;

pub const EVENT_TRACKING_STATE_CHANGED: &str = "tracking://state-changed";
pub const EVENT_SYNC_STATUS_CHANGED: &str = "sync://status-changed";
pub const EVENT_LIBRARY_UPDATED: &str = "library://updated";
pub const EVENT_PREFS_UPDATED: &str = "preferences://updated";

#[cfg(feature = "tauri-app")]
pub fn run() {
    use crate::ipc::{
        commands, emit_library_updated, emit_sync_status, emit_tracking_state, AppCore,
    };
    use crate::tracking::MediaBridgeEvent;
    use crate::tray::tauri_tray::{refresh_tray_tooltip, setup_tray};
    use std::sync::Arc;
    use std::time::Duration;
    use tauri::{Manager, RunEvent};

    let prefs_existed_before_startup =
        crate::db::preferences::DesktopPaths::default_paths()
            .prefs_path
            .exists();

    let core = Arc::new(
        AppCore::open_default().expect("Failed to initialize Collecto database and preferences"),
    );

    // Sync local_identity between SQLite and prefs.json so device_id + shared_secret survive prefs.json loss.
    let initial_prefs = {
        let current = core.prefs.get();
        let has_listen_events = core
            .db
            .get_recent_listens(1)
            .map(|v| !v.is_empty())
            .unwrap_or(false);
        if let Some((db_device_id, db_secret)) = core.db.get_local_identity() {
            let identity_differs = current.device_id != db_device_id
                || current.shared_secret_base64_url != db_secret;
            if !prefs_existed_before_startup || (identity_differs && has_listen_events) {
                core.prefs
                    .update(|p| {
                        p.device_id = db_device_id.clone();
                        p.shared_secret_base64_url = db_secret.clone();
                    })
                    .unwrap_or(current)
            } else {
                let _ = core
                    .db
                    .save_local_identity(&current.device_id, &current.shared_secret_base64_url);
                current
            }
        } else {
            let _ = core
                .db
                .save_local_identity(&current.device_id, &current.shared_secret_base64_url);
            current
        }
    };

    // Sync Windows Registry auto-start entry with persisted preference.
    let _ = startup::set_start_on_boot(initial_prefs.start_on_windows_boot);

    let core_setup = Arc::clone(&core);
    let core_win = Arc::clone(&core);
    let core_exit = Arc::clone(&core);

    let app = tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .manage(Arc::clone(&core))
        .on_window_event(move |window, event| {
            if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                if window.label() == "main" && core_win.prefs.get().minimize_to_tray {
                    api.prevent_close();
                    let _ = window.hide();
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            commands::get_tracking_snapshot,
            commands::toggle_play_pause,
            commands::skip_next,
            commands::skip_previous,
            commands::set_tracking_paused,
            commands::allow_app,
            commands::dismiss_suggested_app,
            commands::remove_allowed_app,
            commands::get_today_summary,
            commands::get_recent_albums,
            commands::get_recent_listens,
            commands::get_stats,
            commands::get_sync_status,
            commands::sync_now,
            commands::pair_device,
            commands::remove_sync_peer,
            commands::get_preferences,
            commands::update_preferences,
            commands::export_json,
            commands::export_csv,
            commands::export_sqlite,
            commands::import_json,
            commands::clean_library,
            commands::query_archive,
            commands::get_activity_calendar,
            commands::get_day_listens,
            commands::get_entity_drilldown,
            commands::search_library_quick,
            commands::allow_browser_site,
            commands::block_browser_site,
            commands::remove_browser_site,
            commands::set_allowed_browser_sites,
            commands::toggle_mini_player,
            commands::set_mini_player_mode,
            commands::pick_file_for_import,
            commands::import_spotify_extended,
            commands::import_lastfm,
            commands::export_with_dialog,
            commands::save_png_with_dialog,
        ])
        .setup(move |app| {
            let handle = app.handle().clone();

            // 1. System tray
            if let Err(e) = setup_tray(&handle, Arc::clone(&core_setup)) {
                eprintln!("[Collecto] System tray initialization warning: {e}");
            }

            // 2. Respect `--minimized` startup flag (close WebView to keep RAM minimal)
            if startup::is_launched_minimized() {
                if let Some(window) = app.get_webview_window("main") {
                    let _ = window.close();
                }
            }

            // 3. Start WinRT SMTC bridge + periodic 1s ticker
            let (event_tx, event_rx) = std::sync::mpsc::channel::<MediaBridgeEvent>();
            let (cmd_tx, cmd_rx) = std::sync::mpsc::channel();
            core_setup.set_media_command_sender(cmd_tx);
            let artwork_dir = core_setup.paths.artwork_cache_dir.clone();
            let _ =
                crate::tracking::win_smtc::spawn_smtc_bridge(artwork_dir, event_tx, cmd_rx);

            let publish_live_presence = |core_ref: &Arc<AppCore>| {
                let prefs = core_ref.prefs.get();
                let snap = core_ref.tracking.lock().unwrap().snapshot();
                let now_ms = std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .map(|d| d.as_millis() as i64)
                    .unwrap_or(0);
                let presence = if snap.is_paused_by_user {
                    crate::sync::models::LivePresenceSnapshot {
                        device_id: prefs.device_id,
                        device_name: prefs.device_name,
                        device_type: "PC".to_string(),
                        is_playing: false,
                        track_title: None,
                        artist: None,
                        album: None,
                        source_app: None,
                        position_ms: 0,
                        duration_ms: 0,
                        updated_at_epoch_ms: now_ms,
                    }
                } else if let Some(nt) = snap.now_tracking {
                    let live_pos = if nt.duration_ms > 0 {
                        nt.effective_listened_ms.clamp(0, nt.duration_ms)
                    } else {
                        nt.effective_listened_ms.max(0)
                    };
                    let source_app_label = snap
                        .active_site_name
                        .as_deref()
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .map(String::from)
                        .or_else(|| {
                            if nt.source_package.trim().is_empty() {
                                None
                            } else {
                                Some(
                                    crate::domain::browser_guard::BrowserMediaGuard::classify_source(
                                        &nt.source_package,
                                    )
                                    .1,
                                )
                            }
                        });
                    crate::sync::models::LivePresenceSnapshot {
                        device_id: prefs.device_id,
                        device_name: prefs.device_name,
                        device_type: "PC".to_string(),
                        is_playing: nt.is_playing,
                        track_title: Some(nt.normalized_title),
                        artist: Some(nt.normalized_artist),
                        album: if nt.album.trim().is_empty() {
                            None
                        } else {
                            Some(nt.album)
                        },
                        source_app: source_app_label,
                        position_ms: live_pos,
                        duration_ms: nt.duration_ms.max(0),
                        updated_at_epoch_ms: now_ms,
                    }
                } else {
                    crate::sync::models::LivePresenceSnapshot {
                        device_id: prefs.device_id,
                        device_name: prefs.device_name,
                        device_type: "PC".to_string(),
                        is_playing: false,
                        track_title: None,
                        artist: None,
                        album: None,
                        source_app: None,
                        position_ms: 0,
                        duration_ms: 0,
                        updated_at_epoch_ms: now_ms,
                    }
                };
                let sync_server = Arc::clone(&core_ref.sync_server);
                tauri::async_runtime::spawn(async move {
                    if let Some(server) = sync_server.read().await.as_ref() {
                        server.publish_live_presence(presence).await;
                    }
                });
            };

            let core_tracker = Arc::clone(&core_setup);
            let handle_tracker = handle.clone();
            std::thread::spawn(move || {
                let mut next_tick = std::time::Instant::now() + Duration::from_secs(1);
                let mut playing_sync_ticks: u8 = 0;
                loop {
                    let wait = next_tick.saturating_duration_since(std::time::Instant::now());
                    match event_rx.recv_timeout(wait) {
                        Ok(MediaBridgeEvent::SessionUpdated(snap)) => {
                            let completed = core_tracker
                                .tracking
                                .lock()
                                .unwrap()
                                .on_session_updated(snap);
                            refresh_tray_tooltip(&handle_tracker, &core_tracker);
                            // Emit immediately on every update (even while is_debouncing == true)
                            emit_tracking_state(&handle_tracker, &core_tracker);
                            publish_live_presence(&core_tracker);
                            if !completed.is_empty() {
                                emit_library_updated(&handle_tracker);
                            }
                        }
                        Ok(MediaBridgeEvent::SessionRemoved { aumid, .. }) => {
                            let completed = core_tracker
                                .tracking
                                .lock()
                                .unwrap()
                                .on_session_removed(&aumid);
                            refresh_tray_tooltip(&handle_tracker, &core_tracker);
                            emit_tracking_state(&handle_tracker, &core_tracker);
                            publish_live_presence(&core_tracker);
                            if !completed.is_empty() {
                                emit_library_updated(&handle_tracker);
                            }
                        }
                        Ok(MediaBridgeEvent::BridgeStatus(status)) => {
                            core_tracker
                                .tracking
                                .lock()
                                .unwrap()
                                .set_bridge_status(status);
                            emit_tracking_state(&handle_tracker, &core_tracker);
                        }
                        Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {}
                        Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => break,
                    }

                    // Wall-clock 1s tick: immune to starvation from noisy background sessions,
                    // and emits UI + tray + Live Presence updates whenever state transitions
                    // (e.g. DETECTING -> PLAYING after 1.5s debounce, or overrun/idle-pause).
                    let now = std::time::Instant::now();
                    if now >= next_tick {
                        next_tick = now + Duration::from_secs(1);
                        let (state_changed, is_playing, completed) = {
                            let mut guard = core_tracker.tracking.lock().unwrap();
                            let before = guard.snapshot().now_tracking.map(|n| {
                                (
                                    n.is_debouncing,
                                    n.is_playing,
                                    n.normalized_title,
                                    n.normalized_artist,
                                )
                            });
                            let completed = guard.on_tick();
                            let after_nt = guard.snapshot().now_tracking;
                            let is_playing =
                                after_nt.as_ref().map(|n| n.is_playing).unwrap_or(false);
                            let after = after_nt.map(|n| {
                                (
                                    n.is_debouncing,
                                    n.is_playing,
                                    n.normalized_title,
                                    n.normalized_artist,
                                )
                            });
                            (before != after, is_playing, completed)
                        };
                        if is_playing {
                            playing_sync_ticks = playing_sync_ticks.saturating_add(1);
                        } else {
                            playing_sync_ticks = 0;
                        }
                        if state_changed || !completed.is_empty() {
                            playing_sync_ticks = 0;
                            refresh_tray_tooltip(&handle_tracker, &core_tracker);
                            emit_tracking_state(&handle_tracker, &core_tracker);
                            publish_live_presence(&core_tracker);
                        } else if is_playing && playing_sync_ticks >= 5 {
                            playing_sync_ticks = 0;
                            emit_tracking_state(&handle_tracker, &core_tracker);
                        }
                        if !completed.is_empty() {
                            emit_library_updated(&handle_tracker);
                        }
                    }
                }
            });

            // 4. Feature #17: Start LAN sync server + mDNS + background auto-sync + artwork backfill
            let core_sync = Arc::clone(&core_setup);
            let handle_sync = handle.clone();
            let artwork_worker = Arc::new(crate::artwork::ArtworkBackfillWorker::new());
            let artwork_worker_sync = Arc::clone(&artwork_worker);
            tauri::async_runtime::spawn(async move {
                let result = core_sync.start_sync_server_and_auto_sync(true).await;
                {
                    let guard = core_sync.sync_server.read().await;
                    if let Some(server) = guard.as_ref() {
                        let handle_cb = handle_sync.clone();
                        let core_cb = Arc::clone(&core_sync);
                        let worker_cb = Arc::clone(&artwork_worker_sync);
                        server.set_on_sync_event(Arc::new(move || {
                            let h = handle_cb.clone();
                            let c = Arc::clone(&core_cb);
                            let w = Arc::clone(&worker_cb);
                            tauri::async_runtime::spawn(async move {
                                emit_sync_status(&h, &c).await;
                                emit_library_updated(&h);
                                let h_art = h.clone();
                                let _ = w
                                    .backfill_missing(
                                        Arc::clone(&c.db),
                                        c.paths.artwork_cache_dir.clone(),
                                        move || emit_library_updated(&h_art),
                                    )
                                    .await;
                            });
                        }));
                    }
                }
                emit_sync_status(&handle_sync, &core_sync).await;
                if result.pulled_events > 0 {
                    emit_library_updated(&handle_sync);
                }
                // Backfill missing artwork for already-synced phone tracks & imports on startup
                let h_art = handle_sync.clone();
                let _ = artwork_worker_sync
                    .backfill_missing(
                        Arc::clone(&core_sync.db),
                        core_sync.paths.artwork_cache_dir.clone(),
                        move || emit_library_updated(&h_art),
                    )
                    .await;
            });

            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building Collecto Tauri application");

    app.run(move |_app_handle, event| {
        if let RunEvent::ExitRequested { api, code, .. } = event {
            // `code.is_none()` means the last window was closed (not an explicit `app.exit(0)` from tray Quit).
            // When `minimize_to_tray` is enabled, keep the Rust backend + tray alive with WebView unloaded.
            if code.is_none() && core_exit.prefs.get().minimize_to_tray {
                api.prevent_exit();
            } else {
                core_exit.flush_tracking_on_shutdown();
                core_exit.shutdown_media_bridge();
            }
        }
    });
}
