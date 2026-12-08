use crate::preferences::MiniPlayerMode;

pub const MINI_PILL_WIDTH: f64 = 332.0;
pub const MINI_PILL_HEIGHT: f64 = 78.0;
pub const MINI_SLEEVE_WIDTH: f64 = 344.0;
pub const MINI_SLEEVE_HEIGHT: f64 = 136.0;
pub const MINI_WINDOW_LABEL: &str = "mini-player";

pub fn mini_player_dimensions(mode: MiniPlayerMode) -> (f64, f64) {
    match mode {
        MiniPlayerMode::Pill => (MINI_PILL_WIDTH, MINI_PILL_HEIGHT),
        MiniPlayerMode::Sleeve => (MINI_SLEEVE_WIDTH, MINI_SLEEVE_HEIGHT),
    }
}

#[cfg(feature = "tauri-app")]
pub fn open_mini_player(
    app: &tauri::AppHandle,
    mode: MiniPlayerMode,
    x: i32,
    y: i32,
) -> Result<(), String> {
    use tauri::{LogicalSize, Manager, WebviewUrl, WebviewWindowBuilder};

    let (width, height) = mini_player_dimensions(mode);

    if let Some(existing) = app.get_webview_window(MINI_WINDOW_LABEL) {
        let _ = existing.set_size(LogicalSize::new(width, height));
        let _ = existing.show();
        let _ = existing.set_focus();
        return Ok(());
    }

    let mut builder = WebviewWindowBuilder::new(
        app,
        MINI_WINDOW_LABEL,
        WebviewUrl::App("index.html?window=mini-player".into()),
    )
    .title("Collecto Mini-Player")
    .inner_size(width, height)
    .decorations(false)
    .transparent(true)
    .always_on_top(true)
    .skip_taskbar(true)
    .resizable(false);

    if x >= 0 && y >= 0 {
        builder = builder.position(x as f64, y as f64);
    }

    builder
        .build()
        .map_err(|e| format!("Failed to open mini-player window: {e}"))?;

    Ok(())
}

#[cfg(feature = "tauri-app")]
pub fn close_mini_player(app: &tauri::AppHandle) {
    use tauri::Manager;
    if let Some(win) = app.get_webview_window(MINI_WINDOW_LABEL) {
        let _ = win.close();
    }
}

#[cfg(feature = "tauri-app")]
pub fn resize_mini_player(app: &tauri::AppHandle, mode: MiniPlayerMode) {
    use tauri::{LogicalSize, Manager};
    let (width, height) = mini_player_dimensions(mode);
    if let Some(win) = app.get_webview_window(MINI_WINDOW_LABEL) {
        let _ = win.set_size(LogicalSize::new(width, height));
    }
}
