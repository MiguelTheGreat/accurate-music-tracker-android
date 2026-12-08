//! System tray tooltip/menu state logic (portable) and Tauri v2 tray integration
//! (`#[cfg(feature = "tauri-app")]`).

pub const TRAY_ID: &str = "collecto-tray";
pub const MENU_OPEN_ID: &str = "tray_open";
pub const MENU_TOGGLE_MINI_ID: &str = "tray_toggle_mini";
pub const MENU_TOGGLE_PAUSE_ID: &str = "tray_toggle_pause";
pub const MENU_SYNC_NOW_ID: &str = "tray_sync_now";
pub const MENU_QUIT_ID: &str = "tray_quit";

/// Formats the dynamic system tray tooltip based on current tracking state.
pub fn format_tray_tooltip(
    is_paused_by_user: bool,
    title: Option<&str>,
    artist: Option<&str>,
) -> String {
    if is_paused_by_user {
        return "Collecto — Paused".to_string();
    }
    match (
        title.map(str::trim).filter(|s| !s.is_empty()),
        artist.map(str::trim).filter(|s| !s.is_empty()),
    ) {
        (Some(t), Some(a)) => format!("Collecto — {t} • {a}"),
        (Some(t), None) => format!("Collecto — {t}"),
        _ => "Collecto — Listening for music".to_string(),
    }
}

/// Returns the tray context menu label for pausing/resuming tracking.
pub fn pause_toggle_label(is_paused_by_user: bool) -> &'static str {
    if is_paused_by_user {
        "Resume Tracking"
    } else {
        "Pause Tracking"
    }
}

/// Tauri v2 system tray setup, window restore/recreate, and minimize-to-tray handling.
#[cfg(feature = "tauri-app")]
pub mod tauri_tray {
    use super::*;
    use crate::ipc::{
        emit_library_updated, emit_prefs_updated, emit_sync_status, emit_tracking_state, AppCore,
    };
    use crate::mini_window;
    use std::sync::Arc;
    use tauri::menu::{Menu, MenuItem, PredefinedMenuItem};
    use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
    use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindowBuilder};

    /// Shows the existing `main` window or recreates it if it was closed to tray
    /// (allowing WebView2 RAM to be reclaimed while minimized to tray).
    pub fn open_or_recreate_main_window(app: &AppHandle) -> Result<(), String> {
        if let Some(window) = app.get_webview_window("main") {
            let _ = window.unminimize();
            let _ = window.show();
            let _ = window.set_focus();
            return Ok(());
        }

        let mut builder = WebviewWindowBuilder::new(app, "main", WebviewUrl::default())
            .title("Collecto — Music Tracker")
            .inner_size(1120.0, 760.0)
            .min_inner_size(860.0, 600.0)
            .decorations(false)
            .transparent(false)
            .resizable(true)
            .visible(true);

        if let Some(icon) = app.default_window_icon().cloned() {
            builder = builder.icon(icon).map_err(|e| e.to_string())?;
        }

        let window = builder.build().map_err(|e| e.to_string())?;
        let _ = window.set_focus();
        Ok(())
    }

    /// Updates the tray tooltip from the latest `AppCore` tracking snapshot.
    pub fn refresh_tray_tooltip(app: &AppHandle, core: &AppCore) {
        let snap = core.cmd_get_tracking_snapshot();
        let tooltip = format_tray_tooltip(
            snap.is_paused_by_user,
            snap.title.as_deref(),
            snap.artist.as_deref(),
        );
        if let Some(tray) = app.tray_by_id(TRAY_ID) {
            let _ = tray.set_tooltip(Some(&tooltip));
        }
    }

    /// Initializes the Tauri v2 system tray icon and context menu.
    pub fn setup_tray(app: &AppHandle, core: Arc<AppCore>) -> Result<(), String> {
        let snap = core.cmd_get_tracking_snapshot();
        let open_item = MenuItem::with_id(app, MENU_OPEN_ID, "Open Collecto", true, None::<&str>)
            .map_err(|e| e.to_string())?;
        let mini_item = MenuItem::with_id(
            app,
            MENU_TOGGLE_MINI_ID,
            "Toggle Mini-Player",
            true,
            None::<&str>,
        )
        .map_err(|e| e.to_string())?;
        let pause_item = MenuItem::with_id(
            app,
            MENU_TOGGLE_PAUSE_ID,
            pause_toggle_label(snap.is_paused_by_user),
            true,
            None::<&str>,
        )
        .map_err(|e| e.to_string())?;
        let sync_item = MenuItem::with_id(app, MENU_SYNC_NOW_ID, "Sync Now", true, None::<&str>)
            .map_err(|e| e.to_string())?;
        let sep = PredefinedMenuItem::separator(app).map_err(|e| e.to_string())?;
        let quit_item = MenuItem::with_id(app, MENU_QUIT_ID, "Quit", true, None::<&str>)
            .map_err(|e| e.to_string())?;

        let menu = Menu::with_items(
            app,
            &[
                &open_item,
                &mini_item,
                &pause_item,
                &sync_item,
                &sep,
                &quit_item,
            ],
        )
        .map_err(|e| e.to_string())?;

        let pause_item_clone = pause_item.clone();
        let core_menu = Arc::clone(&core);

        let mut builder = TrayIconBuilder::with_id(TRAY_ID)
            .menu(&menu)
            .tooltip(format_tray_tooltip(
                snap.is_paused_by_user,
                snap.title.as_deref(),
                snap.artist.as_deref(),
            ))
            .show_menu_on_left_click(false)
            .on_menu_event(move |app, event| match event.id.as_ref() {
                MENU_OPEN_ID => {
                    let _ = open_or_recreate_main_window(app);
                }
                MENU_TOGGLE_MINI_ID => {
                    let is_open = app
                        .get_webview_window(mini_window::MINI_WINDOW_LABEL)
                        .is_some();
                    let next_enabled = !is_open;
                    let updated = core_menu.prefs.update(|p| {
                        p.mini_widget_enabled = next_enabled;
                    });
                    if next_enabled {
                        let prefs = updated.unwrap_or_else(|_| core_menu.prefs.get());
                        let _ = mini_window::open_mini_player(
                            app,
                            prefs.mini_player_mode,
                            prefs.mini_widget_x,
                            prefs.mini_widget_y,
                        );
                    } else {
                        mini_window::close_mini_player(app);
                    }
                    emit_prefs_updated(app, &core_menu);
                }
                MENU_TOGGLE_PAUSE_ID => {
                    let currently_paused = core_menu.cmd_get_tracking_snapshot().is_paused_by_user;
                    let next_paused = !currently_paused;
                    core_menu.cmd_set_tracking_paused(next_paused);
                    let _ = pause_item_clone.set_text(pause_toggle_label(next_paused));
                    refresh_tray_tooltip(app, &core_menu);
                    emit_tracking_state(app, &core_menu);
                }
                MENU_SYNC_NOW_ID => {
                    let app_handle = app.clone();
                    let core_sync = Arc::clone(&core_menu);
                    tauri::async_runtime::spawn(async move {
                        let res = core_sync.cmd_sync_now().await;
                        emit_sync_status(&app_handle, &core_sync).await;
                        if res.pulled_events > 0 {
                            emit_library_updated(&app_handle);
                        }
                    });
                }
                MENU_QUIT_ID => {
                    core_menu.shutdown_media_bridge();
                    app.exit(0);
                }
                _ => {}
            })
            .on_tray_icon_event(|tray, event| {
                if let TrayIconEvent::Click {
                    button: MouseButton::Left,
                    button_state: MouseButtonState::Up,
                    ..
                } = event
                {
                    let _ = open_or_recreate_main_window(tray.app_handle());
                }
            });

        if let Some(icon) = app.default_window_icon().cloned() {
            builder = builder.icon(icon);
        }

        builder.build(app).map_err(|e| e.to_string())?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn format_tray_tooltip_handles_paused_playing_and_idle() {
        assert_eq!(
            format_tray_tooltip(true, Some("Song"), Some("Artist")),
            "Collecto — Paused"
        );
        assert_eq!(
            format_tray_tooltip(false, Some("Digital Love"), Some("Daft Punk")),
            "Collecto — Digital Love • Daft Punk"
        );
        assert_eq!(
            format_tray_tooltip(false, Some("Untitled"), None),
            "Collecto — Untitled"
        );
        assert_eq!(
            format_tray_tooltip(false, None, None),
            "Collecto — Listening for music"
        );
    }

    #[test]
    fn pause_toggle_label_flips_cleanly() {
        assert_eq!(pause_toggle_label(false), "Pause Tracking");
        assert_eq!(pause_toggle_label(true), "Resume Tracking");
    }
}
