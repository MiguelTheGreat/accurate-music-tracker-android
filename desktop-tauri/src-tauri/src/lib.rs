pub mod db;
pub mod domain;
pub mod ipc;
pub mod startup;
pub mod sync;
pub mod tracking;
pub mod tray;

pub const EVENT_TRACKING_STATE_CHANGED: &str = "tracking://state-changed";
pub const EVENT_SYNC_STATUS_CHANGED: &str = "sync://status-changed";
pub const EVENT_LIBRARY_UPDATED: &str = "library://updated";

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

    let core = Arc::new(
        AppCore::open_default().expect("Failed to initialize Collecto database and preferences"),
    );

    // Sync Windows Registry auto-start entry with persisted preference.
    let initial_prefs = core.prefs.get();
    let _ = startup::set_start_on_boot(initial_prefs.start_on_windows_boot);

    let core_setup = Arc::clone(&core);
    let core_exit = Arc::clone(&core);

    let app = tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .manage(Arc::clone(&core))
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
            let _bridge_thread =
                crate::tracking::win_smtc::spawn_media_bridge(event_tx, cmd_rx, artwork_dir);

            let core_tracker = Arc::clone(&core_setup);
            let handle_tracker = handle.clone();
            std::thread::spawn(move || loop {
                match event_rx.recv_timeout(Duration::from_secs(1)) {
                    Ok(MediaBridgeEvent::SessionUpdated(snap)) => {
                        let completed = core_tracker
                            .tracking
                            .lock()
                            .unwrap()
                            .on_session_updated(snap);
                        refresh_tray_tooltip(&handle_tracker, &core_tracker);
                        emit_tracking_state(&handle_tracker, &core_tracker);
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
                    Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {
                        let completed = core_tracker.tracking.lock().unwrap().on_tick();
                        if !completed.is_empty() {
                            emit_library_updated(&handle_tracker);
                        }
                    }
                    Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => break,
                }
            });

            // 4. Feature #17: Start LAN sync server + mDNS + background auto-sync on startup
            let core_sync = Arc::clone(&core_setup);
            let handle_sync = handle.clone();
            tauri::async_runtime::spawn(async move {
                let result = core_sync.start_sync_server_and_auto_sync(true).await;
                emit_sync_status(&handle_sync, &core_sync).await;
                if result.pulled_events > 0 {
                    emit_library_updated(&handle_sync);
                }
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
            }
        }
    });
}
