# Collecto PC Release — Architecture & Engineering Blueprint

## Goal & Product Positioning

Bring **Collecto** to **Windows PC (v1.0)** as a local-first, native-feeling desktop companion that tracks PC music listening with the exact same wall-clock accuracy as Android, while keeping **Android as the full-featured personal flagship** and synchronizing listening history side-by-side over local Wi-Fi (zero cloud, zero accounts).

### Deliberate Feature Boundary (PC vs. Android)

| Included in PC v1.0 | Intentionally Android-Exclusive |
|---|---|
| Core Tracking Engine (Windows GSMTC, accurate state machine, allowlist, smart suggestions) | Full Appearance Studio (Vibe Presets, Custom Hue, Artwork Aura, Card Surfaces, Typography) |
| System Tray (live tooltip, pause/resume, open/quit, minimize-to-tray, launch on Windows startup) | 52-Week Activity Calendar Heatmap |
| Always-on-top Mini-Widget / Compact floating Now Tracking bar | Collecto Recap (6-slide interactive story) |
| Home Dashboard (Now Tracking card, Today's Summary, Recent Albums carousel + detail, Recent History) | Collecto Blend (offline `COLLECTO1:` QR compatibility) |
| Core 4-Tab Stats (`Tracks` · `Artists` · `Albums` · `Genres`, `Today / 7D / 30D / All Time`, 24h Rhythm) | Share Card Studio & Album Complete Keepsake posters |
| Import / Export & Data Cleaner (Collecto JSON, Last.fm, Spotify History, raw SQLite `.db`) | Trophy Cabinet (badges) |
| Basic Theme Settings (`System / Light / Dark / AMOLED` + Accent color picker) | Local-First Discover + 30s Audio Previews |
| Local Wi-Fi (LAN) QR-Paired Sync + Live Now Tracking mirror + Overlap Deduplication | Weekly Digest notifications & Glance Home Screen Widgets |

---

## User Review Required

> [!IMPORTANT]
> **Database Schema Upgrade (`v3` → `v4`) on Android & PC:**
> To support reliable incremental LAN synchronization and cross-device overlap deduplication without duplicating listens, `listen_events` gains `event_uuid` (unique stable ID) and `origin_device_id`, plus a new `sync_peers` table. `MIGRATION_3_4` will preserve 100% of existing Android history in place and backfill deterministic UUIDs for legacy rows.

> [!IMPORTANT]
> **Windows Native Media Bridge (`collecto-win-smtc.exe`):**
> Rather than polling PowerShell (slow, high CPU) or fragile JNI/WinRT bindings, the desktop app bundles a tiny (~2 MB) Rust sidecar built with Microsoft's official `windows` crate (`Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager`). It communicates over newline-delimited JSON on `stdin`/`stdout`, isolates WinRT COM threading from the JVM, and provides a clean OS seam so Linux (`MPRIS2`) and macOS (`MediaRemote`) drop in later without changing Kotlin code.

> [!NOTE]
> **Monorepo Preservation:**
> The existing Android `:app` module, `applicationId = "com.musictracker.app"`, and all existing Android unit/Robolectric/E2E tests (`T1`–`T5`) remain intact. Shared code is extracted into `:shared:domain` and `:shared:data` with `:app` depending on them seamlessly.

---

## System Architecture

```mermaid
flowchart TB
    subgraph Monorepo["AccurateMusicTracker Monorepo"]
        direction TB
        Domain[":shared:domain\nPure Kotlin (JVM + Android)\nPlaySessionStateMachine, Normalizer,\nAdFilter, InsightsCalculator,\nTrackedMediaController, SyncEngine"]
        Data[":shared:data\nKMP / JVM + Android\nRoom v4 (SQLite Bundled), DataStore,\nImporters, Exporters, Artwork, SyncProtocol"]
        Android[":app (Android Flagship)\nJetpack Compose, MediaSessionManager,\nGlance Widgets, Recap/Blend/Discover,\nLAN Sync Client + QR Scanner"]
        Desktop[":desktop (Windows v1.0)\nCompose Multiplatform Desktop,\nSidebar Rail UI, Mini-Widget, Tray,\nLAN Sync Host + QR Generator"]
        WinSidecar["native/win-smtc (Rust)\nWinRT GSMTC Event Listener\nNDJSON stdio bridge"]
    end

    Android --> Data
    Android --> Domain
    Desktop --> Data
    Desktop --> Domain
    Data --> Domain
    Desktop <-->|"NDJSON stdio"| WinSidecar
    Desktop <-->|"Encrypted LAN HTTP/WS\n(mDNS _collecto._tcp)"| Android
```

### Cross-Device Sync & Single-Active-Listener Deduplication

```mermaid
sequenceDiagram
    participant PC as Collecto PC (LAN Host)
    participant Phone as Collecto Android (LAN Peer)

    Note over PC,Phone: One-time pairing via COLLECTO-SYNC1 QR code (shared 256-bit secret)
    PC->>Phone: mDNS advertise _collecto._tcp.local (port, deviceId)
    Phone->>PC: WS /sync/live (HMAC-authenticated handshake)
    PC-->>Phone: LivePresence(playing="Track A", device="PC", startedAt=T0)
    Note over Phone: Shows "Playing on PC" badge;<br/>marks overlapping remote-mirror events as secondary
    Phone->>PC: POST /sync/delta (sinceCursor, androidEvents[])
    PC->>PC: Overlap Deduplication Engine<br/>(same dedup_key + overlapping window ±10s → keep authoritative)
    PC-->>Phone: DeltaResponse(pcEvents[], newCursor)
    Phone->>Phone: Upsert merged events into Room v4
```

---

## Proposed Changes

### 1. Gradle & Monorepo Structure

Preserve `:app` as the Android application module while introducing shared pure-Kotlin/KMP modules and the desktop target.

#### [MODIFY] [settings.gradle.kts](settings.gradle.kts)
- Add `:shared:domain`, `:shared:data`, and `:desktop` to `include(...)`.

#### [MODIFY] [libs.versions.toml](gradle/libs.versions.toml)
- Add Compose Multiplatform (`org.jetbrains.compose`, `1.8.x`), `androidx.sqlite:sqlite-bundled` (for Room JVM/Desktop SQLite driver), Ktor (`ktor-server-cio`, `ktor-server-websockets`, `ktor-client-cio` for LAN sync), `jmdns` (mDNS LAN discovery on Desktop), and `kotlinx-datetime` (if needed).
- Add Kotlin Multiplatform (`org.jetbrains.kotlin.multiplatform`) and Kotlin JVM (`org.jetbrains.kotlin.jvm`) plugin aliases.

#### [MODIFY] [build.gradle.kts](build.gradle.kts)
- Register `kotlin-jvm`, `kotlin-multiplatform`, and `jetbrains-compose` plugins with `apply false`.

---

### 2. Shared Domain Module (`:shared:domain`)

Pure Kotlin JVM module (`zero android.*` imports). Moving files here keeps package `com.musictracker.app.domain.*` unchanged so Android imports do not break.

#### [NEW] `shared/domain/build.gradle.kts`
- Applies `kotlin-jvm` and `kotlin-serialization`, depends only on `kotlinx-coroutines-core` and `kotlinx-serialization-json`.

#### [MODIFY] Move from `:app` → `:shared:domain`
- All files under `app/src/main/java/com/musictracker/app/domain/**`:
  - `clock/TrackerClock.kt`
  - `model/*.kt` (all 19 immutable domain models)
  - `normalization/*.kt` (`MusicMetadataNormalizer`, `AdAndPlaceholderFilter`, `CanonicalMetadataNormalizer`, `MetadataNormalizer`)
  - `stats/ListeningInsightsCalculator.kt`
  - `tracking/PlaySessionEngine.kt` & `PlaySessionStateMachine.kt`
- Extract platform-agnostic [`TrackedMediaController`](app/src/main/java/com/musictracker/app/tracking/MediaSessionCoordinator.kt#L43-L56) and core `MediaSessionCoordinator` arbitration logic into `:shared:domain/tracking/`, replacing `android.util.Log` with an injected `TrackerLogger` interface.
- Keep `AndroidMediaControllerAdapter` and `MediaMetadata.toDomainSnapshot()` in `:app`.

#### [NEW] `shared/domain/src/main/kotlin/com/musictracker/app/domain/sync/OverlapDeduplicator.kt`
- Pure Kotlin deterministic merge & overlap-deduplication engine:
  - Deduplicates by exact `eventUuid` first (idempotent replay).
  - Detects cross-device simultaneous plays (e.g., Spotify Connect casting on PC while phone reports the same remote session): two events from different `originDeviceId`s with the same track `dedupKey` whose `[startedAtEpoch, endedAtEpoch]` intervals overlap (with `±10_000 ms` clock-skew tolerance) are merged, keeping the event with the longer verified `actualListenedMs` (tie-breaker: active audio-output device, then lexicographical `eventUuid`).

---

### 3. Shared Data & Sync Module (`:shared:data`)

Kotlin Multiplatform (`androidTarget()` + `jvm("desktop")`) module sharing Room v4, DataStore, Importers/Exporters, Artwork metadata fetching, and the encrypted LAN Sync protocol.

#### [NEW] `shared/data/build.gradle.kts`
- Configures `room` KMP (`androidx.room:room-runtime:2.7.1`, `androidx.sqlite:sqlite-bundled`), `datastore-preferences-core:1.1.7`, `kotlinx-serialization-json`, and Ktor CIO.

#### [MODIFY] Room Schema `v3` → `v4` (`MusicTrackerDatabase.kt`, `ListenEventEntity.kt`)
- Add `SyncPeerEntity` (`device_id` PK, `device_name`, `platform`, `shared_secret_b64`, `last_seen_host`, `last_seen_port`, `last_synced_at_epoch`, `last_remote_event_epoch`).
- Extend [`ListenEventEntity`](app/src/main/java/com/musictracker/app/data/db/ListenEventEntity.kt) with:
  ```kotlin
  @ColumnInfo(name = "event_uuid")
  val eventUuid: String, // UNIQUE INDEX

  @ColumnInfo(name = "origin_device_id")
  val originDeviceId: String,

  @ColumnInfo(name = "updated_at_epoch")
  val updatedAtEpoch: Long
  ```
- Implement `MIGRATION_3_4`:
  ```sql
  ALTER TABLE `listen_events` ADD COLUMN `event_uuid` TEXT NOT NULL DEFAULT '';
  ALTER TABLE `listen_events` ADD COLUMN `origin_device_id` TEXT NOT NULL DEFAULT 'legacy-local';
  ALTER TABLE `listen_events` ADD COLUMN `updated_at_epoch` INTEGER NOT NULL DEFAULT 0;
  UPDATE `listen_events`
    SET `event_uuid` = 'legacy-' || `id` || '-' || `started_at_epoch`,
        `updated_at_epoch` = `ended_at_epoch`
    WHERE `event_uuid` = '';
  CREATE UNIQUE INDEX IF NOT EXISTS `index_listen_events_event_uuid`
    ON `listen_events` (`event_uuid`);
  CREATE TABLE IF NOT EXISTS `sync_peers` (
    `device_id` TEXT NOT NULL PRIMARY KEY,
    `device_name` TEXT NOT NULL,
    `platform` TEXT NOT NULL,
    `shared_secret_b64` TEXT NOT NULL,
    `last_seen_host` TEXT,
    `last_seen_port` INTEGER,
    `last_synced_at_epoch` INTEGER NOT NULL DEFAULT 0,
    `last_remote_event_epoch` INTEGER NOT NULL DEFAULT 0
  );
  ```
- Export `schemas/4.json` and add `MusicTrackerDatabaseMigrationTest` coverage for `1 → 2 → 3 → 4`.

#### [MODIFY] Move & Decouple 4 Android-coupled Data Files
- `SystemTrackerClock`: `expect/actual` (`SystemClock.elapsedRealtime()` on Android; `System.nanoTime() / 1_000_000L` on JVM Desktop).
- `ArtworkCacheManager` & `ArtworkRepository`: extract `PlatformArtworkDecoder` (`Bitmap`/`WebP` on Android; `ImageIO`/Skia PNG/WebP cache in `%LOCALAPPDATA%\Collecto\cache\artwork` on Windows).
- `DefaultAllowlist`: split into `AndroidDefaultAllowlist` (existing Android packages) and `DesktopDefaultAllowlist` (Windows AUMIDs/executables: `Spotify.exe`, `AppleInc.AppleMusicWin`, `TIDAL.exe`, `Amazon Music.exe`, `Deezer.exe`, `foobar2000.exe`, `MusicBee.exe`, `vlc.exe`, `YouTube Music` PWA AUMIDs; browsers `chrome.exe`, `msedge.exe`, `firefox.exe`, `brave.exe` opt-in with music-domain/ad filtering).
- `DataExporterImpl` & `DataImporterImpl`: update `ExportListenEventDto` with optional `eventUuid` / `originDeviceId` (backwards-compatible defaults so v1–v3 exports import cleanly).

#### [NEW] `shared/data/src/commonMain/kotlin/com/musictracker/app/data/sync/`
- `SyncPairingPayload.kt`: `COLLECTO-SYNC1:` QR URI format (`deviceId`, `deviceName`, `secretB64`, `lanIp`, `port`, `fingerprint`).
- `SyncCrypto.kt`: AES-256-GCM envelope encryption + HMAC-SHA256 request authentication with replay-window timestamp validation (`±60s`).
- `LanSyncServer.kt`: Embedded Ktor CIO local-only server bound to LAN interface (`0.0.0.0`, ephemeral or configurable port) exposing:
  - `GET /sync/ping` (authenticated peer identity)
  - `POST /sync/delta` (bidirectional encrypted event delta exchange + `OverlapDeduplicator` merge)
  - `WS /sync/live` (live `NowTrackingState` presence stream so PC and Android display "Playing on PC" / "Playing on Phone" side-by-side)
- `LanSyncClient.kt`: Connects to paired peers discovered via mDNS (`_collecto._tcp.local.`), runs automatic delta sync on connect, on new finalized listen session, and periodically while on LAN.

---

### 4. Windows Native GSMTC Bridge (`native/win-smtc`)

A self-contained, crash-isolated Rust sidecar compiled to `collecto-win-smtc.exe` and packaged inside the `:desktop` app resources.

#### [NEW] `native/win-smtc/Cargo.toml`
- Dependencies: `windows` (`Media_Control`, `Foundation`, `Storage_Streams`), `serde`, `serde_json`, `base64`.

#### [NEW] `native/win-smtc/src/main.rs`
- Initializes WinRT apartment (`RoInitialize`), requests `GlobalSystemMediaTransportControlsSessionManager::RequestAsync()`.
- Subscribes to `SessionsChanged` and per-session `PlaybackInfoChanged`, `MediaPropertiesChanged`, and `TimelinePropertiesChanged`.
- Extracts `SourceAppUserModelId` (AUMID), `Title`, `Artist`, `AlbumTitle`, `AlbumArtist`, `TrackNumber`, `AlbumTrackCount`, `PlaybackStatus`, `TimelineProperties` (`Position`, `EndTime`, `LastUpdatedTime`), `PlaybackRate`, and thumbnail bytes (base64-encoded, deduplicated by content hash so art is sent once per track).
- Emits newline-delimited JSON events to `stdout`:
  ```json
  {"type":"session_update","sessionId":"Spotify.exe","aumid":"Spotify.exe","status":"PLAYING","positionMs":42100,"durationMs":214000,"playbackRate":1.0,"title":"Track Name","artist":"Artist","album":"Album","thumbnailHash":"a1b2c3"}
  ```
- Exits cleanly when parent `stdin` closes (preventing orphan processes).

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/tracking/`
- `DesktopMediaBridge.kt`: OS-agnostic interface (`DesktopMediaSource`) so Linux MPRIS2 and macOS MediaRemote plug in identically later.
- `WindowsSmtcBridge.kt`: Spawns and supervises `collecto-win-smtc.exe` (with exponential backoff restart on unexpected exit), parses NDJSON events, caches extracted thumbnails, and maintains `WindowsSmtcMediaController : TrackedMediaController` instances fed directly into the shared `MediaSessionCoordinator`.
- `BrowserMediaGuard.kt`: When a user opts in a browser (`chrome.exe`, `msedge.exe`, `firefox.exe`, `brave.exe`), applies extra non-music filtering (drops obvious non-music streams, live video placeholders, and collaborates with `AdAndPlaceholderFilter`) and surfaces unlisted desktop players in the Smart Allowlist banner.

---

### 5. Desktop Application (`:desktop`)

Compose Multiplatform Desktop (JVM 17/21) app with a calm, desktop-first layout reusing Collecto's Liquid Glass color tokens, spacing, and typography scale.

#### [NEW] `desktop/build.gradle.kts`
- Applies `kotlin-jvm`, `kotlin-compose`, `jetbrains-compose`.
- Configures `compose.desktop.application`:
  - `mainClass = "com.musictracker.desktop.MainKt"`
  - `nativeDistributions`: `TargetFormat.Msi`, `TargetFormat.Exe` (optional), plus `createDistributable` for portable `.zip`.
  - `appResourcesRootDir` pointing to `desktop/resources` (bundles `collecto-win-smtc.exe` per architecture).
  - Windows metadata: `upgradeUuid` (stable UUID for in-place `.msi` upgrades), `menuGroup = "Collecto"`, `shortcut = true`, `perUserInstall = true` (no admin UAC required).

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/di/DesktopContainer.kt`
- Wires `DesktopTrackerClock`, Room v4 at `%LOCALAPPDATA%\Collecto\music_tracker.db`, DataStore at `%LOCALAPPDATA%\Collecto\prefs.preferences_pb`, `WindowsSmtcBridge`, shared `MediaSessionCoordinator`, `LanSyncServer` + `LanSyncClient`, `JmDnsAdvertiser`, and `WindowsStartupManager` (HKCU `Software\Microsoft\Windows\CurrentVersion\Run` registry toggle).

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/ui/`
- **Main Window & Navigation (`DesktopApp.kt`):**
  - Resizable window (default `1120×760`, min `860×600`) with persistent left `NavigationRail` (`Home`, `Stats`, `Sync`, `Settings`) + compact live-status pill at the bottom of the rail.
  - Closing the window minimizes to the **System Tray** (configurable in Settings).
- **System Tray (`CollectoSystemTray.kt`):**
  - Native Windows tray icon with dynamic tooltip (`Collecto — Playing: Artist - Title` or `Collecto — Idle`).
  - Context menu: `Open Collecto`, `Toggle Mini-Widget`, `Pause / Resume Tracking`, `Sync Now with Phone`, `Quit`.
- **Always-on-Top Mini-Widget (`MiniWidgetWindow.kt`):**
  - Borderless, draggable, always-on-top compact floating bar (`320×76`, rounded translucent card) showing album art, track title/artist, live 1 Hz listening timer, source badge, and subtle sync indicator.
  - Toggleable from the main window header, tray menu, or global shortcut; remembers last screen position in DataStore.
- **Home Screen (`DesktopHomeScreen.kt`):**
  - Wide 2-column bento layout:
    - Left/Top: Large **Now Tracking** card (shows local Windows playback OR live `"Playing on Phone"` mirrored via LAN sync) + **Today's Summary** metrics card.
    - Right/Bottom: **Recently Listened Albums** horizontal carousel (clicking opens `DesktopAlbumDetailDialog`), **Smart Allowlist Banner**, and scrollable **Recent Listening History** table with source badges (`PC` / `Android`).
- **Stats Screen (`DesktopStatsScreen.kt`):**
  - Timeframe selector (`Today`, `7 Days`, `30 Days`, `All Time`), 4-tab switcher (`Tracks` · `Artists` · `Albums` · `Genres`), ranked Top cards, and **24h Listening Rhythm** bar chart (using shared `ListeningInsightsCalculator`).
- **Sync Screen / Panel (`DesktopSyncSection.kt`):**
  - Displays QR code (`COLLECTO-SYNC1:` via existing `zxing-core`) for instant Android pairing, paired devices list, live LAN connection status, `"Sync Now"` button, and last-synced timestamp.
- **Settings Screen (`DesktopSettingsScreen.kt`):**
  - **Tracking:** Windows App Allowlist (auto-populated from seen GSMTC apps + pre-seeded desktop players + opt-in browser toggles), Launch on Windows Startup toggle, Minimize-to-Tray toggle.
  - **Appearance (Basic):** Theme Mode (`System / Light / Dark / AMOLED`) + 6 curated Accent swatches (keeps full Appearance Studio exclusive to Android).
  - **Data Management:** Native file picker Export (Collecto JSON, WAL-checkpointed SQLite `.db`), Import (Collecto JSON, Last.fm CSV/JSON, Spotify Extended Streaming History JSON), and Library Data Cleaner.

---

### 6. Android Companion Sync Integration (`:app`)

Minimal, surgical additions to `:app` so Android can pair with Collecto PC and stay in sync automatically over local Wi-Fi.

#### [MODIFY] `app/build.gradle.kts` & `AppContainer.kt`
- Depend on `:shared:domain` and `:shared:data` (removing moved duplicate source files from `:app`).
- Wire `LanSyncClient`, `NsdManager` LAN discovery, and `MIGRATION_3_4` in [`AppContainer`](app/src/main/java/com/musictracker/app/di/AppContainer.kt).

#### [NEW] `app/src/main/java/com/musictracker/app/ui/screens/settings/DesktopSyncSheet.kt`
- Added under Android **Settings → Sync with PC**:
  - Scan PC QR code (reusing existing QR infrastructure / camera intent or paste pairing code).
  - View paired PC status, trigger manual sync, toggle auto-sync on Wi-Fi.
  - Surface subtle `"Playing on PC"` indicator on Android Home when PC is actively streaming live presence over LAN.

---

### 7. CI/CD & Release Pipeline

#### [NEW] `.github/workflows/release-desktop.yml`
- Triggered on `release: [published]` and `workflow_dispatch` (matching [release-apk.yml](.github/workflows/release-apk.yml)).
- Runs on `windows-latest`:
  1. Sets up Rust toolchain and builds `native/win-smtc` (`cargo build --release --target x86_64-pc-windows-msvc`), copying `collecto-win-smtc.exe` into `desktop/resources/windows-x64/`.
  2. Sets up JDK 21 (Temurin).
  3. Runs `:shared:domain:test`, `:shared:data:desktopTest`, and `:desktop:test`.
  4. Builds self-contained Windows installer (`./gradlew :desktop:packageMsi`) and portable bundle (`./gradlew :desktop:createDistributable` → zipped as `collecto-pc-vX.Y.Z-windows-x64-portable.zip`).
  5. Attaches both `collecto-pc-${TAG}-windows-x64.msi` and `collecto-pc-${TAG}-windows-x64-portable.zip` to the GitHub Release via `gh release upload`.

---

## Phased Delivery Sequence

1. **Phase 1 — Monorepo & Shared Core Extraction:** Create `:shared:domain` and `:shared:data`, migrate Room to `v4` (`MIGRATION_3_4`), verify 100% of existing Android tests pass unchanged.
2. **Phase 2 — Windows GSMTC Native Bridge:** Implement `native/win-smtc` in Rust + `WindowsSmtcBridge` in `:desktop`, verify with mocked NDJSON streams and real Windows players.
3. **Phase 3 — Desktop Compose UI, Tray & Mini-Widget:** Build `DesktopApp`, Home, 4-Tab Stats, Settings, System Tray, and Always-on-Top Mini-Widget.
4. **Phase 4 — LAN QR-Paired Sync & Overlap Deduplication:** Implement `LanSyncServer`, `LanSyncClient`, `OverlapDeduplicator`, QR pairing UI on Desktop & Android, and live `"Playing on PC/Phone"` presence.
5. **Phase 5 — Packaging & CI Release:** Configure `jpackage` `.msi` + portable `.zip` and `.github/workflows/release-desktop.yml`.

---

## Verification Plan

### Automated Tests
```bash
# 1. Pure Kotlin shared domain & overlap deduplication tests
./gradlew :shared:domain:test --no-daemon

# 2. Shared Room v4 migration (1->2->3->4), DataStore, Importer/Exporter & LAN sync crypto/protocol tests
./gradlew :shared:data:desktopTest --no-daemon

# 3. Desktop bridge parser, allowlist, ViewModel & Compose Desktop UI tests
./gradlew :desktop:test --no-daemon

# 4. Full existing Android unit, Robolectric & T1-T5 E2E regression suite
./gradlew :app:testDebugUnitTest --no-daemon

# 5. Rust Windows SMTC sidecar unit tests (protocol serialization & thumbnail hashing)
cargo test --manifest-path native/win-smtc/Cargo.toml
```

### Manual Verification (Windows 10/11 + Android Device on Same Wi-Fi)
1. **Installer & Startup:** Install `collecto-pc-*-windows-x64.msi` on a clean Windows machine without JDK installed; verify app launches, creates Start Menu shortcut, minimizes to System Tray on close, and auto-starts on reboot when enabled.
2. **Playback Accuracy:** Play tracks on Spotify Desktop, Apple Music Windows, and YouTube Music (PWA & browser opt-in). Verify 1 Hz live counter, 1.5s skip debounce, repeat-one loop detection, ad filtering, and paused-session timeout.
3. **Mini-Widget:** Toggle the always-on-top Mini-Widget, drag across monitors, verify it stays above full-screen/maximized windows and restores position on restart.
4. **LAN QR Pairing & Side-by-Side Sync:** Scan PC QR code from Android Collecto; verify historical events merge without duplicates, live `"Playing on PC"` appears on Android, and Spotify Connect simultaneous playback across PC + phone records only **one** listen event.
5. **Android Continuity:** Upgrade an existing Android v4.0 database in place to v4 schema and verify zero history loss.
