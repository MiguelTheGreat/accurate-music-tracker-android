#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    #[cfg(feature = "tauri-app")]
    {
        collecto_desktop_lib::run();
    }

    #[cfg(not(feature = "tauri-app"))]
    {
        println!(
            "Collecto desktop binary built without `tauri-app` feature. \
             Build with `--features tauri-app` to launch the Tauri v2 desktop shell."
        );
    }
}
