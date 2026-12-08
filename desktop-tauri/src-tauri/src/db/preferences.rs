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

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SurfaceSkin {
    #[default]
    Silk,
    Gouache,
    SoftGlass,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TypographyStyle {
    #[default]
    Editorial,
    Expressive,
    Classic,
    Humanist,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CornerStyle {
    #[default]
    Soft,
    Rounded,
    Crisp,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MotionLevel {
    #[default]
    Expressive,
    Subtle,
    Reduced,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum StageStyle {
    #[default]
    Gallery,
    Vinyl,
    Sleeve,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MiniPlayerMode {
    #[default]
    Pill,
    Sleeve,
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

fn default_palette_id() -> String {
    "velvet-plum".to_string()
}

fn default_artwork_aura_enabled() -> bool {
    true
}

fn default_mini_player_opacity() -> u8 {
    96
}

fn default_home_shelf_order() -> Vec<String> {
    vec![
        "summary".to_string(),
        "albums".to_string(),
        "recent".to_string(),
    ]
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
    #[serde(default)]
    pub surface_skin: SurfaceSkin,
    #[serde(default = "default_palette_id")]
    pub palette_id: String,
    #[serde(default = "default_artwork_aura_enabled")]
    pub artwork_aura_enabled: bool,
    #[serde(default)]
    pub custom_hue: Option<u16>,
    #[serde(default)]
    pub typography_style: TypographyStyle,
    #[serde(default)]
    pub corner_style: CornerStyle,
    #[serde(default)]
    pub motion_level: MotionLevel,
    #[serde(default)]
    pub stage_style: StageStyle,
    #[serde(default)]
    pub mini_player_mode: MiniPlayerMode,
    #[serde(default = "default_mini_player_opacity")]
    pub mini_player_opacity: u8,
    #[serde(default = "default_home_shelf_order")]
    pub home_shelf_order: Vec<String>,
    #[serde(default)]
    pub hidden_home_sections: BTreeSet<String>,
    #[serde(default)]
    pub allowed_browser_sites: BTreeSet<String>,
    #[serde(default)]
    pub blocked_browser_sites: BTreeSet<String>,
    #[serde(default)]
    pub browser_site_onboarding_seen: bool,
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
            surface_skin: SurfaceSkin::default(),
            palette_id: default_palette_id(),
            artwork_aura_enabled: default_artwork_aura_enabled(),
            custom_hue: None,
            typography_style: TypographyStyle::default(),
            corner_style: CornerStyle::default(),
            motion_level: MotionLevel::default(),
            stage_style: StageStyle::default(),
            mini_player_mode: MiniPlayerMode::default(),
            mini_player_opacity: default_mini_player_opacity(),
            home_shelf_order: default_home_shelf_order(),
            hidden_home_sections: BTreeSet::new(),
            allowed_browser_sites: BTreeSet::new(),
            blocked_browser_sites: BTreeSet::new(),
            browser_site_onboarding_seen: false,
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
                Ok(raw_content) => {
                    let content = raw_content.strip_prefix('\u{feff}').unwrap_or(&raw_content);
                    if content.trim().is_empty() {
                        (DesktopPreferences::default(), true)
                    } else {
                        match serde_json::from_str::<DesktopPreferences>(content) {
                            Ok(mut parsed) => {
                                let mut changed = raw_content.starts_with('\u{feff}');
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
                            Err(_) => (Self::rescue_from_partial_json(content), true),
                        }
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

    fn rescue_from_partial_json(content: &str) -> DesktopPreferences {
        let mut rescued = DesktopPreferences::default();
        let Ok(serde_json::Value::Object(map)) = serde_json::from_str::<serde_json::Value>(content)
        else {
            return rescued;
        };

        if let Some(id) = map.get("deviceId").and_then(|v| v.as_str()) {
            let trimmed = id.trim();
            if !trimmed.is_empty() {
                rescued.device_id = trimmed.to_string();
            }
        }
        if let Some(name) = map.get("deviceName").and_then(|v| v.as_str()) {
            let trimmed = name.trim();
            if !trimmed.is_empty() {
                rescued.device_name = trimmed.to_string();
            }
        }
        if let Some(secret) = map.get("sharedSecretBase64Url").and_then(|v| v.as_str()) {
            if is_valid_shared_secret(secret) {
                rescued.shared_secret_base64_url = secret.trim().to_string();
            }
        }
        if let Some(val) = map.get("themeMode") {
            if let Ok(mode) = serde_json::from_value::<DesktopThemeMode>(val.clone()) {
                rescued.theme_mode = mode;
            }
        }
        if let Some(accent) = map.get("accentHex").and_then(|v| v.as_i64()) {
            rescued.accent_hex = accent;
        }
        if let Some(arr) = map.get("allowedApps").and_then(|v| v.as_array()) {
            let apps: BTreeSet<String> = arr
                .iter()
                .filter_map(|v| v.as_str())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
            rescued.allowed_apps = apps;
        }
        if let Some(b) = map.get("browserTrackingEnabled").and_then(|v| v.as_bool()) {
            rescued.browser_tracking_enabled = b;
        }
        if let Some(b) = map.get("startOnWindowsBoot").and_then(|v| v.as_bool()) {
            rescued.start_on_windows_boot = b;
        }
        if let Some(b) = map.get("minimizeToTray").and_then(|v| v.as_bool()) {
            rescued.minimize_to_tray = b;
        }
        if let Some(port) = map
            .get("syncPort")
            .and_then(|v| v.as_u64())
            .and_then(|p| u16::try_from(p).ok())
            .filter(|&p| p > 0)
        {
            rescued.sync_port = port;
        }
        if let Some(val) = map.get("surfaceSkin") {
            if let Ok(skin) = serde_json::from_value::<SurfaceSkin>(val.clone()) {
                rescued.surface_skin = skin;
            }
        }
        if let Some(pid) = map.get("paletteId").and_then(|v| v.as_str()) {
            let trimmed = pid.trim();
            if !trimmed.is_empty() {
                rescued.palette_id = trimmed.to_string();
            }
        }
        if let Some(b) = map.get("artworkAuraEnabled").and_then(|v| v.as_bool()) {
            rescued.artwork_aura_enabled = b;
        }
        if let Some(hue) = map
            .get("customHue")
            .and_then(|v| v.as_u64())
            .and_then(|h| u16::try_from(h).ok())
        {
            rescued.custom_hue = Some(hue);
        }
        if let Some(val) = map.get("typographyStyle") {
            if let Ok(style) = serde_json::from_value::<TypographyStyle>(val.clone()) {
                rescued.typography_style = style;
            }
        }
        if let Some(val) = map.get("cornerStyle") {
            if let Ok(style) = serde_json::from_value::<CornerStyle>(val.clone()) {
                rescued.corner_style = style;
            }
        }
        if let Some(val) = map.get("motionLevel") {
            if let Ok(level) = serde_json::from_value::<MotionLevel>(val.clone()) {
                rescued.motion_level = level;
            }
        }
        if let Some(val) = map.get("stageStyle") {
            if let Ok(style) = serde_json::from_value::<StageStyle>(val.clone()) {
                rescued.stage_style = style;
            }
        }
        if let Some(val) = map.get("miniPlayerMode") {
            if let Ok(mode) = serde_json::from_value::<MiniPlayerMode>(val.clone()) {
                rescued.mini_player_mode = mode;
            }
        }
        if let Some(opacity) = map
            .get("miniPlayerOpacity")
            .and_then(|v| v.as_u64())
            .and_then(|o| u8::try_from(o).ok())
        {
            rescued.mini_player_opacity = opacity;
        }
        if let Some(arr) = map.get("homeShelfOrder").and_then(|v| v.as_array()) {
            let order: Vec<String> = arr
                .iter()
                .filter_map(|v| v.as_str())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
            if !order.is_empty() {
                rescued.home_shelf_order = order;
            }
        }
        if let Some(arr) = map.get("hiddenHomeSections").and_then(|v| v.as_array()) {
            rescued.hidden_home_sections = arr
                .iter()
                .filter_map(|v| v.as_str())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
        }
        if let Some(arr) = map.get("allowedBrowserSites").and_then(|v| v.as_array()) {
            rescued.allowed_browser_sites = arr
                .iter()
                .filter_map(|v| v.as_str())
                .map(|s| s.trim().to_lowercase())
                .filter(|s| !s.is_empty())
                .collect();
        }
        if let Some(arr) = map.get("blockedBrowserSites").and_then(|v| v.as_array()) {
            rescued.blocked_browser_sites = arr
                .iter()
                .filter_map(|v| v.as_str())
                .map(|s| s.trim().to_lowercase())
                .filter(|s| !s.is_empty())
                .collect();
        }
        if let Some(b) = map.get("browserSiteOnboardingSeen").and_then(|v| v.as_bool()) {
            rescued.browser_site_onboarding_seen = b;
        }

        rescued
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
        if path.exists() {
            let bak_path = path.with_extension("json.bak");
            let _ = fs::copy(path, &bak_path);
        }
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

    #[test]
    fn bom_and_malformed_non_identity_field_preserves_identity_and_writes_backup() {
        let dir = TempDir::new().unwrap();
        let prefs_path = dir.path().join("prefs.json");
        let secret = generate_shared_secret_base64_url();
        let malformed_with_bom = format!(
            "\u{feff}{{\n  \"deviceId\": \"pc-bom-rescue-42\",\n  \"deviceName\": \"StudioPC\",\n  \"sharedSecretBase64Url\": \"{secret}\",\n  \"themeMode\": \"INVALID_THEME_ENUM\",\n  \"accentHex\": 4278879487,\n  \"allowedApps\": [\"Spotify.exe\"],\n  \"browserTrackingEnabled\": true,\n  \"startOnWindowsBoot\": true,\n  \"minimizeToTray\": false,\n  \"syncPort\": 9001\n}}"
        );
        fs::write(&prefs_path, malformed_with_bom).unwrap();

        let store = PreferencesStore::load_or_create(prefs_path.clone()).unwrap();
        let p = store.get();
        assert_eq!(p.device_id, "pc-bom-rescue-42");
        assert_eq!(p.device_name, "StudioPC");
        assert_eq!(p.shared_secret_base64_url, secret);
        assert_eq!(p.theme_mode, DesktopThemeMode::System);
        assert!(p.allowed_apps.contains("Spotify.exe"));
        assert!(p.browser_tracking_enabled);
        assert!(p.start_on_windows_boot);
        assert!(!p.minimize_to_tray);
        assert_eq!(p.sync_port, 9001);
        assert!(prefs_path.with_extension("json.bak").exists());
    }

    #[test]
    fn loads_v5_0_legacy_prefs_with_v5_5_defaults() {
        let dir = TempDir::new().unwrap();
        let prefs_path = dir.path().join("prefs.json");
        let secret = generate_shared_secret_base64_url();
        let v5_0_json = format!(
            r#"{{
  "deviceId": "pc-v50-legacy-999",
  "deviceName": "Workstation",
  "sharedSecretBase64Url": "{secret}",
  "themeMode": "DARK",
  "accentHex": 4278879487,
  "allowedApps": ["Spotify.exe"],
  "browserTrackingEnabled": false,
  "startOnWindowsBoot": true,
  "minimizeToTray": true,
  "miniWidgetEnabled": false,
  "miniWidgetX": 120,
  "miniWidgetY": 120,
  "syncPort": 8765
}}"#
        );
        fs::write(&prefs_path, v5_0_json).unwrap();

        let store = PreferencesStore::load_or_create(prefs_path).unwrap();
        let p = store.get();
        assert_eq!(p.device_id, "pc-v50-legacy-999");
        assert_eq!(p.shared_secret_base64_url, secret);
        assert_eq!(p.surface_skin, SurfaceSkin::Silk);
        assert_eq!(p.palette_id, "velvet-plum");
        assert!(p.artwork_aura_enabled);
        assert_eq!(p.custom_hue, None);
        assert_eq!(p.typography_style, TypographyStyle::Editorial);
        assert_eq!(p.corner_style, CornerStyle::Soft);
        assert_eq!(p.motion_level, MotionLevel::Expressive);
        assert_eq!(p.stage_style, StageStyle::Gallery);
        assert_eq!(p.mini_player_mode, MiniPlayerMode::Pill);
        assert_eq!(p.mini_player_opacity, 96);
        assert_eq!(p.home_shelf_order, vec!["summary", "albums", "recent"]);
        assert!(p.hidden_home_sections.is_empty());
        assert!(p.allowed_browser_sites.is_empty());
        assert!(p.blocked_browser_sites.is_empty());
        assert!(!p.browser_site_onboarding_seen);
    }

    #[test]
    fn deserializes_null_custom_hue_and_mini_player_opacity_cleanly() {
        let secret = generate_shared_secret_base64_url();
        let json = format!(
            r#"{{
  "deviceId": "pc-null-hue-1",
  "deviceName": "DeskPC",
  "sharedSecretBase64Url": "{secret}",
  "customHue": null,
  "miniPlayerOpacity": 92
}}"#
        );
        let parsed: DesktopPreferences = serde_json::from_str(&json).unwrap();
        assert_eq!(parsed.custom_hue, None);
        assert_eq!(parsed.mini_player_opacity, 92);

        let with_hue_json = format!(
            r#"{{
  "deviceId": "pc-hue-2",
  "deviceName": "DeskPC",
  "sharedSecretBase64Url": "{secret}",
  "customHue": 215,
  "miniPlayerOpacity": 92
}}"#
        );
        let parsed_hue: DesktopPreferences = serde_json::from_str(&with_hue_json).unwrap();
        assert_eq!(parsed_hue.custom_hue, Some(215));
        assert_eq!(parsed_hue.mini_player_opacity, 92);
    }
}
