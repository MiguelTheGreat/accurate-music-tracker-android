use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use base64::Engine;
use rand::RngCore;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::RwLock;
use uuid::Uuid;

#[derive(Debug, Clone)]
pub struct DesktopPaths {
    pub app_data_dir: PathBuf,
    pub database_path: PathBuf,
    pub prefs_path: PathBuf,
    pub artwork_cache_dir: PathBuf,
}

impl DesktopPaths {
    pub fn default_paths() -> Self {
        let app_data_dir = Self::resolve_app_data_dir();
        Self::from_base_dir(app_data_dir)
    }

    pub fn from_base_dir(app_data_dir: PathBuf) -> Self {
        let database_path = app_data_dir.join("collecto.db");
        let prefs_path = app_data_dir.join("prefs.json");
        let artwork_cache_dir = app_data_dir.join("artwork");
        Self {
            app_data_dir,
            database_path,
            prefs_path,
            artwork_cache_dir,
        }
    }

    pub fn ensure_dirs(&self) -> std::io::Result<()> {
        fs::create_dir_all(&self.app_data_dir)?;
        fs::create_dir_all(&self.artwork_cache_dir)?;
        Ok(())
    }

    #[cfg(windows)]
    fn resolve_app_data_dir() -> PathBuf {
        if let Ok(local_app_data) = std::env::var("LOCALAPPDATA") {
            let trimmed = local_app_data.trim();
            if !trimmed.is_empty() {
                return PathBuf::from(trimmed).join("Collecto");
            }
        }
        let home = std::env::var("USERPROFILE")
            .or_else(|_| std::env::var("HOME"))
            .unwrap_or_else(|_| ".".to_string());
        PathBuf::from(home)
            .join("AppData")
            .join("Local")
            .join("Collecto")
    }

    #[cfg(not(windows))]
    fn resolve_app_data_dir() -> PathBuf {
        let home = std::env::var("HOME").unwrap_or_else(|_| ".".to_string());
        PathBuf::from(home).join(".collecto")
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum DesktopThemeMode {
    #[default]
    System,
    Light,
    Dark,
    Amoled,
}

fn default_device_id() -> String {
    format!("pc-{}", Uuid::new_v4())
}

fn default_device_name() -> String {
    if let Ok(host) = std::env::var("COMPUTERNAME").or_else(|_| std::env::var("HOSTNAME")) {
        let trimmed = host.trim();
        if !trimmed.is_empty() && !trimmed.eq_ignore_ascii_case("localhost") {
            return trimmed.to_string();
        }
    }
    "Windows PC".to_string()
}

pub fn generate_shared_secret_base64_url() -> String {
    let mut bytes = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut bytes);
    URL_SAFE_NO_PAD.encode(bytes)
}

pub fn is_valid_shared_secret(secret: &str) -> bool {
    let trimmed = secret.trim();
    if trimmed.is_empty() {
        return false;
    }
    let decoded = URL_SAFE_NO_PAD
        .decode(trimmed)
        .or_else(|_| URL_SAFE.decode(trimmed));
    matches!(decoded, Ok(b) if b.len() == 32)
}

fn default_accent_hex() -> i64 {
    0xFF0A84FF
}

fn default_minimize_to_tray() -> bool {
    true
}

fn default_mini_widget_pos() -> i32 {
    120
}

fn default_sync_port() -> u16 {
    8765
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct DesktopPreferences {
    pub device_id: String,
    pub device_name: String,
    pub shared_secret_base64_url: String,
    pub theme_mode: DesktopThemeMode,
    pub accent_hex: i64,
    pub allowed_apps: BTreeSet<String>,
    pub browser_tracking_enabled: bool,
    pub start_on_windows_boot: bool,
    pub minimize_to_tray: bool,
    pub mini_widget_enabled: bool,
    pub mini_widget_x: i32,
    pub mini_widget_y: i32,
    pub sync_port: u16,
}

impl Default for DesktopPreferences {
    fn default() -> Self {
        Self {
            device_id: default_device_id(),
            device_name: default_device_name(),
            shared_secret_base64_url: generate_shared_secret_base64_url(),
            theme_mode: DesktopThemeMode::System,
            accent_hex: default_accent_hex(),
            allowed_apps: BTreeSet::new(),
            browser_tracking_enabled: false,
            start_on_windows_boot: false,
            minimize_to_tray: default_minimize_to_tray(),
            mini_widget_enabled: false,
            mini_widget_x: default_mini_widget_pos(),
            mini_widget_y: default_mini_widget_pos(),
            sync_port: default_sync_port(),
        }
    }
}

pub struct PreferencesStore {
    prefs_path: PathBuf,
    current: RwLock<DesktopPreferences>,
}

impl PreferencesStore {
    pub fn load_or_create(prefs_path: PathBuf) -> std::io::Result<Self> {
        if let Some(parent) = prefs_path.parent() {
            fs::create_dir_all(parent)?;
        }

        let (prefs, needs_persist) = if prefs_path.exists() {
            match fs::read_to_string(&prefs_path) {
                Ok(content) if !content.trim().is_empty() => {
                    match serde_json::from_str::<DesktopPreferences>(&content) {
                        Ok(mut parsed) => {
                            let mut changed = false;
                            if parsed.device_id.trim().is_empty() {
                                parsed.device_id = default_device_id();
                                changed = true;
                            }
                            if !is_valid_shared_secret(&parsed.shared_secret_base64_url) {
                                parsed.shared_secret_base64_url =
                                    generate_shared_secret_base64_url();
                                changed = true;
                            }
                            (parsed, changed)
                        }
                        Err(_) => (DesktopPreferences::default(), true),
                    }
                }
                _ => (DesktopPreferences::default(), true),
            }
        } else {
            (DesktopPreferences::default(), true)
        };

        if needs_persist {
            Self::write_atomic(&prefs_path, &prefs)?;
        }

        Ok(Self {
            prefs_path,
            current: RwLock::new(prefs),
        })
    }

    pub fn get(&self) -> DesktopPreferences {
        self.current.read().unwrap().clone()
    }

    pub fn update<F>(&self, mutate: F) -> std::io::Result<DesktopPreferences>
    where
        F: FnOnce(&mut DesktopPreferences),
    {
        let mut guard = self.current.write().unwrap();
        let prev_device_id = guard.device_id.clone();
        let prev_secret = guard.shared_secret_base64_url.clone();
        mutate(&mut guard);
        // Never allow accidental blanking of sync identity
        if guard.device_id.trim().is_empty() {
            guard.device_id = prev_device_id;
        }
        if !is_valid_shared_secret(&guard.shared_secret_base64_url) {
            guard.shared_secret_base64_url = prev_secret;
        }
        Self::write_atomic(&self.prefs_path, &guard)?;
        Ok(guard.clone())
    }

    pub fn save(&self, mut next: DesktopPreferences) -> std::io::Result<DesktopPreferences> {
        let mut guard = self.current.write().unwrap();
        if next.device_id.trim().is_empty() {
            next.device_id = guard.device_id.clone();
        }
        if !is_valid_shared_secret(&next.shared_secret_base64_url) {
            next.shared_secret_base64_url = guard.shared_secret_base64_url.clone();
        }
        Self::write_atomic(&self.prefs_path, &next)?;
        *guard = next.clone();
        Ok(next)
    }

    fn write_atomic(path: &Path, prefs: &DesktopPreferences) -> std::io::Result<()> {
        let json = serde_json::to_string_pretty(prefs)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
        let tmp_path = path.with_extension("json.tmp");
        fs::write(&tmp_path, json.as_bytes())?;
        if fs::rename(&tmp_path, path).is_err() {
            fs::write(path, json.as_bytes())?;
            let _ = fs::remove_file(&tmp_path);
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::TempDir;

    #[test]
    fn creates_and_preserves_sync_identity_across_reloads() {
        let dir = TempDir::new().unwrap();
        let prefs_path = dir.path().join("prefs.json");

        let store1 = PreferencesStore::load_or_create(prefs_path.clone()).unwrap();
        let p1 = store1.get();
        assert!(p1.device_id.starts_with("pc-"));
        assert!(is_valid_shared_secret(&p1.shared_secret_base64_url));
        assert_eq!(p1.sync_port, 8765);

        // Reload simulates PC reboot / app update
        let store2 = PreferencesStore::load_or_create(prefs_path).unwrap();
        let p2 = store2.get();
        assert_eq!(p1.device_id, p2.device_id);
        assert_eq!(p1.shared_secret_base64_url, p2.shared_secret_base64_url);
    }

    #[test]
    fn loads_existing_compose_desktop_prefs_verbatim() {
        let dir = TempDir::new().unwrap();
        let prefs_path = dir.path().join("prefs.json");
        let secret = generate_shared_secret_base64_url();
        let compose_json = format!(
            r#"{{
  "deviceId": "pc-existing-compose-123",
  "deviceName": "MyGamingPC",
  "sharedSecretBase64Url": "{secret}",
  "themeMode": "AMOLED",
  "accentHex": 4278879487,
  "allowedApps": ["chrome.exe"],
  "browserTrackingEnabled": true,
  "syncPort": 8765,
  "unknownLegacyField": "ignored"
}}"#
        );
        fs::write(&prefs_path, compose_json).unwrap();

        let store = PreferencesStore::load_or_create(prefs_path).unwrap();
        let p = store.get();
        assert_eq!(p.device_id, "pc-existing-compose-123");
        assert_eq!(p.device_name, "MyGamingPC");
        assert_eq!(p.shared_secret_base64_url, secret);
        assert_eq!(p.theme_mode, DesktopThemeMode::Amoled);
        assert!(p.allowed_apps.contains("chrome.exe"));
        assert!(p.browser_tracking_enabled);
    }
}
