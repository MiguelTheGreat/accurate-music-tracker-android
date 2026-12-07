# Project: Collecto PC — Pure Rust + Tauri v2 Rewrite (`desktop-tauri/`)

## Architecture
- **Pure Rust Backend (`desktop-tauri/src-tauri/`)**: Always-running native process hosting:
  - `domain/`: `MusicMetadataNormalizer`, `AdAndPlaceholderFilter`, `PlaySessionStateMachine` (1.5s debounce, 3m idle pause, soft-pause, skip ratio, loop detection), `BrowserMediaGuard`, `ListeningInsightsCalculator`, `OverlapDeduplicator`.
  - `db/`: SQLite v4 (`rusqlite` bundled) opening `%LOCALAPPDATA%\Collecto\collecto.db` on Windows (`~/.collecto/collecto.db` on non-Windows), `prefs.json`, and `artwork/` cache.
  - `tracking/`: In-process WinRT GSMTC bridge (`#[cfg(windows)]` adapted from `native/win-smtc/src/win_smtc.rs`) + portable `SessionDeduplicator`, `ThumbnailCache`, and `TrackingController`.
  - `sync/`: LAN Sync server (`axum` + `tokio`) and client (`reqwest` + `tokio-tungstenite`) implementing AES-256-GCM, HMAC-SHA256, `GET /sync/ping`, `POST /sync/delta`, `WS /sync/live`, pairing (`collecto1://sync`, `COLLECTO-SYNC1:`, `collecto-sync1://`, `COLLECTO-CODE1:`), and mDNS (`_collecto._tcp.local.`).
  - `tray.rs` & `startup.rs`: Windows System Tray (minimize-to-tray destroys/hides WebView for <15 MB Rust-only background RAM) + `HKCU\Software\Microsoft\Windows\CurrentVersion\Run` (`--minimized`).
- **React + TypeScript + Vite Frontend (`desktop-tauri/src/`)**: GPU-accelerated WebView2 UI implementing Apple HIG Liquid Glass (`liquid-glass.css`), frameless `TitleBar`, gliding `NavigationRail`, and `Home`, `Stats`, `Sync`, `Settings` screens.
- **Coexistence**: Built in `desktop-tauri/` alongside `desktop/` without breaking `desktop/`. `.github/workflows/release-desktop.yml` switches to Tauri only after 100% parity & sync wire-compatibility tests pass.

## Code Layout
```
desktop-tauri/
├── package.json
├── tsconfig.json
├── vite.config.ts
├── index.html
├── src/
│   ├── main.tsx
│   ├── App.tsx
│   ├── api/tauri.ts                 # Typed Tauri IPC commands & events
│   ├── styles/liquid-glass.css      # Apple HIG Liquid Glass tokens & themes
│   ├── components/
│   │   ├── TitleBar.tsx
│   │   ├── NavigationRail.tsx
│   │   └── BrandIcon.tsx
│   └── screens/
│       ├── HomeScreen.tsx
│       ├── StatsScreen.tsx
│       ├── SyncScreen.tsx
│       └── SettingsScreen.tsx
└── src-tauri/
    ├── Cargo.toml
    ├── tauri.conf.json
    ├── icons/                       # Copied from desktop/src/main/resources/collecto-icon.{ico,png}
    └── src/
        ├── main.rs
        ├── lib.rs
        ├── domain/
        │   ├── mod.rs
        │   ├── normalizer.rs
        │   ├── session_engine.rs
        │   ├── browser_guard.rs
        │   └── stats.rs
        ├── db/
        │   ├── mod.rs
        │   ├── database.rs
        │   └── preferences.rs
        ├── tracking/
        │   ├── mod.rs
        │   ├── win_smtc.rs
        │   └── controller.rs
        ├── sync/
        │   ├── mod.rs
        │   ├── crypto.rs
        │   ├── pairing.rs
        │   ├── models.rs
        │   ├── server.rs
        │   └── client.rs
        ├── tray.rs
        └── startup.rs
```

## Feature Inventory
Every Survey feature assigned a milestone (none unassigned).

| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Metadata Normalizer & Ad Filter | `MusicMetadataNormalizer` (noise stripping, generic artist split, NFD/NFC `dedup_key`) + `AdAndPlaceholderFilter` | M1 | Survey 1 |
| 2 | Play Session State Machine | 1.5s debounce (`1_500ms`), 3m idle pause, soft-pause (`STOPPED`/`SessionRemoved` -> `PAUSED`), skip ratio (`0.50`/30s), loop detection, stall (20s), overrun (15s) | M1 | Survey 1 |
| 3 | BrowserMediaGuard | 37 native players, 9 music PWAs, strict browser music filter (opt-in or album present), custom allowlist & smart allowlist suggestions | M1 | Survey 1 |
| 4 | Listening Insights & Overlap Deduplicator | Streaks, completed albums, 12 milestones, 24h rhythm, summary/rank deltas, discovery tags, 2-pass `OverlapDeduplicator` (10s window) | M1 | Survey 1 |
| 5 | SQLite v4 Database & `prefs.json` | `%LOCALAPPDATA%\Collecto\collecto.db` (`~/.collecto/` non-Windows), WAL/FK/busy_timeout/user_version=4, 4 tables (`tracks`, `listen_events`, `artist_metadata`, `sync_peers`), 6 indices, `prefs.json`, `artwork/`, JSON/CSV/SQLite export, JSON import, Clean Library | M1 | Survey 1, 3 |
| 6 | In-Process WinRT SMTC Tracking | `#[cfg(windows)]` GSMTC bridge (`windows 0.58`), COM MTA, 2s poll, 250ms dedup, 512 KiB SHA-256 thumbnail cache, Play/Pause/Next/Prev commands | M1 | Survey 1 |
| 7 | LAN Sync Crypto & Pairing | Raw 32B Base64URL no-pad key, AES-256-GCM (12B IV, no AAD, 16B tag), HMAC-SHA256 (±60s, constant-time), `collecto1://sync` QR, `COLLECTO-CODE1:` copyable, decode all 4 prefixes + `host:port` override | M2 | Survey 2 |
| 8 | LAN Sync HTTP/WS Server, Client & mDNS | `axum` server + client for `GET /sync/ping`, `POST /sync/delta`, `WS /sync/live` (header + `ts`/`sig` query fallback), camelCase JSON, `_collecto._tcp.local.` mDNS (port `8765`), Kotlin golden wire-compatibility tests | M2 | Survey 2 |
| 9 | Liquid Glass Design System & Shell | `liquid-glass.css` (Regular/Clear, Light/Dark/AMOLED `#000000`, 6 accents, pointer illumination, accessibility queries), frameless 42px `TitleBar` (drag, double-click max, Live/Idle pill, brand icon), 88px gliding `NavigationRail` | M3 | Survey 3 |
| 10 | Home Screen | Hero Now Tracking card (Clear glass, Play/Pause/Next/Prev, live timer, equalizer), `PlayingOnPhoneBadge`, `SmartAllowlistBanner`, Today Bento (4 tiles), horizontal album carousel (swipe/chevrons/wheel), Recent Listening | M3 | Survey 3 |
| 11 | Stats Screen | Timeframe switcher (`Today`/`7D`/`30D`/`All Time`), 24-Hour Listening Rhythm bar chart, 4 category tabs (`Tracks`/`Artists`/`Albums`/`Genres`), ranked bars | M3 | Survey 3 |
| 12 | Sync Screen | Live QR code (`collecto1://sync`), server status pill, copyable `COLLECTO-CODE1:`, Add Device Manually (`host:port` override), Paired Devices list, Sync Now | M3 | Survey 3 |
| 13 | Settings Screen | Live Detected Windows Media Sessions (1-click allowlist), browser opt-in, custom allowlist chips, Start on Boot, Minimize to Tray, 4 themes, 6 accents, JSON/CSV/SQLite export, JSON import, Clean Library | M3 | Survey 3 |
| 14 | Tauri v2 IPC, Tray, Startup & Packaging | Tauri IPC commands/events wiring, System Tray (`Open Collecto`, `Pause/Resume Tracking`, `Sync Now`, `Quit`, close-to-tray unloads WebView), `--minimized` + `HKCU\...\Run`, `tauri.conf.json` (`upgradeCode = 9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10`, `perUser`, `collecto-icon.ico`) | M4 | Survey 3 |
| 15 | E2E Verification & CI Cutover | Pass 100% E2E suite (Tiers 1–4), Tier 5 adversarial hardening, switch `.github/workflows/release-desktop.yml` to Tauri (`collecto-pc-${tag}-windows-x64.msi` + `collecto-pc-${tag}-windows-x64-portable.zip`, `1.0.<commit_count>`) | M5 | Survey 3 |
| 16 | Persistent Sync Identity Across Reboots/Updates | Durable atomic persistence of `deviceId` & `sharedSecretBase64Url` in `%LOCALAPPDATA%\Collecto\prefs.json` (matching Compose Desktop `DesktopPreferences.kt`, never in install dir, never regenerated if present) | M1 | User Follow-up |
| 17 | Auto-Sync on Startup / After Update | Automatically start LAN sync server, advertise mDNS, and trigger background delta sync with all paired peers on startup & reconnect | M2, M4 | User Follow-up |
| 18 | Offline-First Immediate Local History Load | Frontend immediately loads & renders persisted listening history, Today's Summary, Recent Albums, and Stats from local `collecto.db` on startup without waiting for phone sync | M3, M4 | User Follow-up |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Rust Core, Domain, DB & Tracking | `domain/`, `db/`, `tracking/` in `desktop-tauri/src-tauri/` + unit tests | none | DONE |
| M2 | Rust LAN Sync & Golden Wire-Compat | `sync/` (`crypto`, `pairing`, `models`, `server`, `client`, mDNS) + Kotlin golden vectors | M1 | DONE |
| M3 | Liquid Glass React/TS Frontend | `desktop-tauri/src/` (styles, components, 4 screens, typed IPC) + `npm run build` | none | DONE |
| M4 | Tauri v2 Shell, Tray, Startup & MSI Config | `main.rs`, `lib.rs`, `tray.rs`, `startup.rs`, `tauri.conf.json`, `icons/` | M1, M2, M3 | IN_PROGRESS |
| M5 | Final Milestone: E2E Tiers 1-4, Tier 5 & CI Cutover | Pass 100% E2E tests, Tier 5 hardening, update `.github/workflows/release-desktop.yml` | M4, TEST_READY.md | PLANNED |
| E2E | E2E Testing Track | Opaque-box E2E test suite (`TEST_INFRA.md`, Tiers 1–4, `TEST_READY.md`) | none | DONE |

## Interface Contracts

### Frontend (`desktop-tauri/src/api/tauri.ts`) ↔ Rust Backend (`src-tauri/src/lib.rs`)
All Tauri IPC commands use camelCase JSON payloads:
- **Tracking & Home**:
  - `get_tracking_snapshot() -> TrackingSnapshot` (current track, status, positionMs, durationMs, sourceApp, artworkBase64, isPausedByUser, bridgeStatus, remotePresence, suggestedApps, detectedSessions)
  - `toggle_play_pause() -> ()`, `skip_next() -> ()`, `skip_previous() -> ()`
  - `set_tracking_paused(paused: bool) -> ()`
  - `allow_app(appId: String) -> ()`, `dismiss_suggested_app(appId: String) -> ()`, `remove_allowed_app(appId: String) -> ()`
  - `get_today_summary() -> SummaryStats`
  - `get_recent_albums(limit: u32) -> Vec<AlbumSummary>`
  - `get_recent_listens(limit: u32) -> Vec<RecentListenItem>`
- **Stats**:
  - `get_stats(timeframe: "TODAY"|"SEVEN_DAYS"|"THIRTY_DAYS"|"ALL_TIME") -> StatsPayload` (summary, hourlyRhythm[24], topTracks, topArtists, topAlbums, topGenres)
- **Sync**:
  - `get_sync_status() -> SyncStatusPayload` (isRunning, localIp, boundPort, qrUri, pasteableCode, statusMessage, peers)
  - `sync_now() -> SyncResultPayload`
  - `pair_device(code: String, manualHostPort: Option<String>) -> SyncPeerInfo`
  - `remove_sync_peer(deviceId: String) -> ()`
- **Settings & Data**:
  - `get_preferences() -> DesktopPreferences`
  - `update_preferences(prefs: DesktopPreferences) -> ()`
  - `export_json(path: Option<String>) -> String`
  - `export_csv(path: Option<String>) -> String`
  - `export_sqlite(path: Option<String>) -> String`
  - `import_json(path: String) -> ImportResult`
  - `clean_library() -> CleanLibraryResult`
- **Events (Backend → Frontend)**:
  - `tracking://state-changed` (`TrackingSnapshot`)
  - `sync://status-changed` (`SyncStatusPayload`)
  - `library://updated` (`()`)

### Rust Core (`M1`) ↔ Rust Sync (`M2`)
- `db::database::Database`: `get_sync_events_since(since_epoch: i64)`, `merge_synced_events(events: &[SyncListenEventPayload])`, `upsert_sync_peer(...)`, `get_sync_peers()`, `update_peer_sync_cursor(...)`, `delete_sync_peer(...)`.
- `domain::stats::OverlapDeduplicator::merge(events, window_ms)`.
