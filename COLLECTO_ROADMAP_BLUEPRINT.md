# Collecto Roadmap Blueprint — Phase 1: Everything Glass & Phase 2: The PC Update

## Goal & Two-Phase Strategy

This blueprint unifies two sequential, independently shippable milestones:

1. **Phase 1 — Everything Glass (`Android v4.0.0`):** Audit and elevate every screen, sheet, control, and Home Screen Widget added in and after `v3.5.0` to **strict Apple HIG Liquid Glass** — real AGSL refraction on floating chrome, sheets, media overlays (`Clear` + 35% dimming), Scroll Edge Effects, temporary-lift interactive sliders/toggles/segmented controls, and pure XML Fresnel glass drawables on both Glance widgets — while keeping dense content cards calm, legible, and free of glass-on-glass nesting.
2. **Phase 2 — The PC Update (`Android v4.1.0` + `Collecto PC v1.0.0`):** Deliver a focused, local-first **Windows PC companion** built in Kotlin + Compose Multiplatform sharing `:shared:domain` and `:shared:data` with **full Skia/SkSL Liquid Glass shader parity**, a crash-isolated Rust WinRT GSMTC media bridge, System Tray + Always-on-Top Mini-Widget, **Local Wi-Fi (LAN) QR-paired side-by-side sync** with cross-device overlap deduplication, and self-contained `.msi` + portable `.zip` releases via GitHub Actions.

```mermaid
flowchart LR
    P1["Phase 1: Everything Glass\n(Android v4.0.0)\n• LiquidGlassSlider\n• Glance Widget Fresnel Glass\n• Appearance Studio & Sheets\n• Clear Glass Now Tracking"]
    P2["Phase 2: The PC Update\n(Android v4.1.0 + PC v1.0.0)\n• :shared:domain & :shared:data\n• Skia/SkSL Liquid Glass Parity\n• Rust WinRT GSMTC Bridge\n• LAN QR Sync + Overlap Dedup\n• .msi & Portable .zip CI"]

    P1 -->|"Ships clean v4.0.0\nwith unified glass tokens"| P2
```

---

## User Review Required

> [!IMPORTANT]
> **Strict HIG Layering in Phase 1 (Zero Glass-on-Glass):**
> Per Apple's Liquid Glass philosophy, dense reading/list cards remain `StandardMaterialCard` so content stays crisp and readable. Liquid Glass is applied to all floating chrome, toolbars, sheets, media overlays (`Clear` variant with 35% dark scrim over bright art), Scroll Edge Effects, Home Screen Widgets, and interactive sliders/toggles/segmented controls (temporary-lift lens). `LocalInsideLiquidGlass` strictly prevents nested refraction.

> [!IMPORTANT]
> **Database Schema Upgrade (`v3` → `v4`) in Phase 2:**
> Phase 1 requires **zero** database schema changes. Phase 2 introduces `MIGRATION_3_4` (`event_uuid`, `origin_device_id`, `updated_at_epoch`, and `sync_peers`) to enable idempotent LAN delta sync and cross-device overlap deduplication while preserving 100% of existing Android history in place.

> [!NOTE]
> **Deliberate PC vs. Android Feature Boundary (Phase 2):**
> PC v1.0 intentionally stays focused (Tracking, System Tray, Always-on-Top Mini-Widget, Home + Recent Albums, Core 4-Tab Stats + 24h Rhythm, Basic Theme/Accent, Import/Export/Data Cleaner, LAN Sync) so Android remains the flagship personal companion (Full Appearance Studio, 52-Week Calendar, Recap, Blend, Share Studio, Trophy Cabinet, Discover + 30s Previews, Weekly Digest, Glance Widgets).

---

# Phase 1: Everything Glass (`Android v4.0.0`)

## Audit of Post-`v3.5.0` Liquid Glass Gaps

| Feature / File | Current Gap | Phase 1 Fix |
|---|---|---|
| **Glance Widgets** (`CollectoGlanceWidget.kt`, `CollectoStreakWidget.kt`, `CollectoWidgetTheme.kt`) | v4.0.0 replaced translucent glass backgrounds with near-opaque solid fills (`0xEB141822` / `0xF2FFFFFF`), leaving `widget_liquid_glass_bg.xml` & `widget_liquid_glass_pill.xml` unused | Restore explicit Light / Dark / AMOLED pure XML Fresnel Glass drawables + Glass Pill badges; keep live accent sync on icons, badges, and heatmap cells |
| **Appearance Studio** (`AppearanceStudioScreen.kt`) | Stock Material 3 `Slider` for Custom Hue; hard `HorizontalDivider` with no `ScrollEdgeContainer`; flat option boxes | Introduce `LiquidGlassSlider` (temporary-lift glass droplet thumb); wrap scrolling controls in `ScrollEdgeContainer` beneath a floating glass header; upgrade option selectors to `LiquidGlassSegmentedControl` / concentric tiles |
| **Now Tracking Styles** (`HomeScreen.kt`) | `EXPANDED_ARTWORK` and `MINIMAL_PILL` (added in v3.5) don't use `Clear` / `Regular` Liquid Glass optics | Upgrade `EXPANDED_ARTWORK` media controls/status pill to `Clear` Liquid Glass (with automatic 35% luminance dimming over bright art); style `MINIMAL_PILL` with floating `Regular` glass capsule chrome |
| **52-Week Calendar** (`ActivityCalendarSheet.kt`) | `3M / 6M / 1Y` quick-jump pills are plain `Box`es instead of `LiquidGlassSegmentedControl`; sheet header lacks concentric spacing | Replace `3M / 6M / 1Y` pills with `LiquidGlassSegmentedControl` (inside-sheet safe mode) and enforce concentric inner radii |
| **Discover & Previews** (`RecommendationsSheet.kt`) | Flat preview play/stop buttons and section tags | Upgrade audio preview play/stop controls to tactile capsule glass/tinted buttons (`LocalInsideLiquidGlass`-safe) and align header/scroll edge polish |
| **Widget Settings** (`WidgetSettingsCard.kt`) | Flat solid preview tiles that don't reflect the glass widget aesthetic | Update preview tiles to render translucent Fresnel glass border + sheen matching the actual Glance widgets |
| **All Post-3.5 Sheets** (`TrophyCabinetSheet.kt`, `StatsAlbumDetailSheet.kt`, `AlbumShareSheet.kt`) | Inconsistent concentric radii and occasional hard dividers | Audit every sheet against `outerRadius = innerRadius + padding`, Title-Style section headers, and all 3 accessibility flags (`reduceTransparency`, `highContrast`, `reduceMotion`) |

---

## Phase 1 Proposed Changes

### 1.1 New Liquid Glass Primitive — `LiquidGlassSlider`

#### [NEW] `app/src/main/java/com/musictracker/app/ui/components/glass/LiquidGlassSlider.kt`
- Implements Apple HIG's **Temporary Lift** exception for sliders (mirroring [`LiquidGlassSwitch.kt`](app/src/main/java/com/musictracker/app/ui/components/glass/LiquidGlassSwitch.kt)):
  - At rest: crisp, understated `22.dp` solid thumb over a rounded `8.dp` track (supports custom hue-spectrum gradient track for Appearance Studio).
  - On press / active drag: thumb scales up (`1.28f` × `1.14f` via `LiquidGlassMotion.bounceSpec`), transforms into a translucent refractive Liquid Glass droplet with a bright `0.8.dp` Fresnel specular rim, and emits subtle `CLOCK_TICK` haptics at major stops.
  - Respects `accessibility.reduceMotion`, `accessibility.reduceTransparency`, and `accessibility.highContrast` (switching to a solid high-contrast thumb with `1.5.dp` border).

---

### 1.2 Home Screen Widgets — Pure XML Fresnel Glass (`Light / Dark / AMOLED`)

#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_bg_light.xml`
#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_bg_dark.xml`
#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_bg_amoled.xml`
#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_pill_light.xml`
#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_pill_dark.xml`
#### [NEW] `app/src/main/res/drawable/widget_liquid_glass_pill_amoled.xml`
- Explicit theme-addressed XML `layer-list` drawables (outer directional 315° Fresnel rim → 1dp inset translucent glass body → subtle top ambient sheen) so `ThemeMode.LIGHT`, `ThemeMode.DARK`, and `ThemeMode.AMOLED` (`#B8040508` obsidian glass with crisp `#40FFFFFF` top-left rim) render accurately regardless of the launcher's system night mode.

#### [MODIFY] [CollectoWidgetTheme.kt](app/src/main/java/com/musictracker/app/widget/CollectoWidgetTheme.kt)
- Add `@DrawableRes val backgroundDrawableRes: Int` and `@DrawableRes val pillDrawableRes: Int` to `CollectoWidgetPalette`, resolved from `ThemeMode` + `systemIsDark`.
- Add `GlanceModifier.liquidGlassWidgetBackground(palette)` helper applying `ImageProvider(palette.backgroundDrawableRes)` with `appWidgetBackground()` and concentric corner radius.

#### [MODIFY] [CollectoGlanceWidget.kt](app/src/main/java/com/musictracker/app/widget/CollectoGlanceWidget.kt) & [CollectoStreakWidget.kt](app/src/main/java/com/musictracker/app/widget/CollectoStreakWidget.kt)
- Replace flat `background(ColorProvider(palette.backgroundColor))` with `liquidGlassWidgetBackground(palette)`.
- Apply `ImageProvider(palette.pillDrawableRes)` to status badges (`LIVE`, `Today · Xm`, streak badge) while keeping dynamic accent color on icons, typography highlights, and streak heatmap cells.

---

### 1.3 Appearance Studio & Widget Settings Polish

#### [MODIFY] [AppearanceStudioScreen.kt](app/src/main/java/com/musictracker/app/ui/screens/settings/AppearanceStudioScreen.kt)
- Replace stock Material `Slider` (line 314) with `LiquidGlassSlider` backed by a smooth HSV hue-spectrum track.
- Replace hard `HorizontalDivider` + static header with a `ScrollEdgeContainer` (Soft top & bottom edge effects) so scrolling customization cards softly dissolve behind the sticky header and Live Preview.
- Upgrade 3-option controls (**Corner Roundness** and **Now Tracking Style**) to `LiquidGlassSegmentedControl` with temporary-lift magnifying thumb.
- Ensure Vibe Preset cards and Live Preview use exact concentric radii (`outerRadius = innerRadius + padding`) and `StudioLivePreviewCard` previews the glass aesthetic accurately.

#### [MODIFY] [WidgetSettingsCard.kt](app/src/main/java/com/musictracker/app/ui/screens/settings/WidgetSettingsCard.kt)
- Restyle both inline widget preview tiles with subtle Fresnel rim gradients, translucent glass sheen, and glass pill badges so the Settings preview matches the live Home Screen widgets 1:1.

---

### 1.4 Home Now Tracking Styles & Post-3.5 Sheets

#### [MODIFY] [HomeScreen.kt](app/src/main/java/com/musictracker/app/ui/screens/home/HomeScreen.kt)
- **`NowTrackingStyle.EXPANDED_ARTWORK`:** Float the live status badge (`LIVE` + 1 Hz rolling timer + source pill) over full-bleed album artwork using `LiquidGlassSurface(variant = LiquidGlassVariant.Clear)` with automatic **35% dark dimming scrim** (`Color.Black.copy(alpha = 0.35f)`) when artwork luminance exceeds `0.55f`.
- **`NowTrackingStyle.MINIMAL_PILL`:** Render as a floating `Regular` Liquid Glass capsule (`CircleShape`) with hairline Fresnel rim, `LiveEqualizerBars`, and zero dark-mode HWUI `.shadow()` artifacts.

#### [MODIFY] [ActivityCalendarSheet.kt](app/src/main/java/com/musictracker/app/ui/screens/stats/ActivityCalendarSheet.kt)
- Replace the manual `3M / 6M / 1Y` pill row with `LiquidGlassSegmentedControl` (respecting `LocalInsideLiquidGlass` so it never double-refracts inside `LiquidGlassSheet`) and enforce concentric inner card radii.

#### [MODIFY] [RecommendationsSheet.kt](app/src/main/java/com/musictracker/app/ui/screens/stats/RecommendationsSheet.kt), [TrophyCabinetSheet.kt](app/src/main/java/com/musictracker/app/ui/screens/stats/TrophyCabinetSheet.kt), [StatsAlbumDetailSheet.kt](app/src/main/java/com/musictracker/app/ui/screens/stats/StatsAlbumDetailSheet.kt), [AlbumShareSheet.kt](app/src/main/java/com/musictracker/app/ui/share/AlbumShareSheet.kt)
- Audit and align concentric inner corner radii (`28.dp - padding`), Title-Style section headers, `SheetCircleIconButton` consistency, and `LiquidGlassAccessibility` fallbacks.
- Bump `versionName` to `4.0.0` once Phase 1 verification passes.

---

# Phase 2: The PC Update (`Android v4.1.0` + `Collecto PC v1.0.0`)

## System Architecture

```mermaid
flowchart TB
    subgraph Monorepo["AccurateMusicTracker Monorepo"]
        direction TB
        Domain[":shared:domain\nPure Kotlin (JVM + Android)\nPlaySessionStateMachine, Normalizer,\nAdFilter, InsightsCalculator,\nTrackedMediaController, OverlapDeduplicator"]
        Data[":shared:data\nKMP / JVM + Android\nRoom v4 (SQLite Bundled), DataStore,\nImporters, Exporters, Artwork, LAN Sync"]
        Android[":app (Android Flagship v4.1.0)\nJetpack Compose + AGSL Glass,\nMediaSessionManager, Glance Widgets,\nRecap/Blend/Discover, LAN Sync Client"]
        Desktop[":desktop (Windows v1.0.0)\nCompose Multiplatform + Skia/SkSL Glass,\nSidebar Rail, Mini-Widget, System Tray,\nLAN Sync Host + QR Generator"]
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
    Note over Phone: Shows "Playing on PC" glass pill;<br/>marks overlapping remote-mirror events as secondary
    Phone->>PC: POST /sync/delta (sinceCursor, androidEvents[])
    PC->>PC: OverlapDeduplicator<br/>(same dedup_key + overlapping window ±10s → keep authoritative)
    PC-->>Phone: DeltaResponse(pcEvents[], newCursor)
    Phone->>Phone: Upsert merged events into Room v4
```

---

## Phase 2 Proposed Changes

### 2.1 Gradle & Monorepo Extraction

#### [MODIFY] [settings.gradle.kts](settings.gradle.kts), [build.gradle.kts](build.gradle.kts), [libs.versions.toml](gradle/libs.versions.toml)
- Add `:shared:domain`, `:shared:data`, and `:desktop` modules while keeping `:app` untouched in module name and `applicationId`.
- Add Compose Multiplatform (`1.8.x`), `androidx.sqlite:sqlite-bundled`, Ktor CIO (`ktor-server-cio`, `ktor-server-websockets`, `ktor-client-cio`), and `jmdns`.

---

### 2.2 Shared Domain (`:shared:domain`) & Overlap Deduplicator

#### [NEW] `shared/domain/build.gradle.kts`
- Pure Kotlin JVM module (`zero android.*` imports).
- Move `app/src/main/java/com/musictracker/app/domain/**` + platform-agnostic [`TrackedMediaController`](app/src/main/java/com/musictracker/app/tracking/MediaSessionCoordinator.kt#L43-L56) and `MediaSessionCoordinator` core arbitration into `:shared:domain` (retaining package names so `:app` imports stay stable).

#### [NEW] `shared/domain/src/main/kotlin/com/musictracker/app/domain/sync/OverlapDeduplicator.kt`
- Idempotent merge by `eventUuid`, plus simultaneous-playback deduplication: events from different `originDeviceId`s with the same `dedupKey` whose `[startedAtEpoch, endedAtEpoch]` windows overlap within `±10_000 ms` keep the single authoritative session (longest verified `actualListenedMs`, tie-broken by active audio-output device, then `eventUuid`).

---

### 2.3 Shared Data (`:shared:data`), Room `v4` & Encrypted LAN Sync

#### [NEW] `shared/data/build.gradle.kts`
- KMP (`androidTarget()` + `jvm("desktop")`) with Room `2.7.1`, `sqlite-bundled`, DataStore `1.1.7`, `kotlinx.serialization`, and Ktor CIO.

#### [MODIFY] Room Schema `v3` → `v4` ([MusicTrackerDatabase.kt](app/src/main/java/com/musictracker/app/data/db/MusicTrackerDatabase.kt), [ListenEventEntity.kt](app/src/main/java/com/musictracker/app/data/db/ListenEventEntity.kt))
- Add `event_uuid` (UNIQUE INDEX), `origin_device_id`, `updated_at_epoch` to `listen_events`, and add `sync_peers` table via `MIGRATION_3_4` (backfilling deterministic UUIDs for legacy rows). Export `schemas/4.json`.
- Decouple the 4 Android-specific data files (`SystemTrackerClock`, `ArtworkCacheManager`, `ArtworkRepository`, `DefaultAllowlist`) via clean `expect/actual` or platform adapters.

#### [NEW] `shared/data/src/commonMain/kotlin/com/musictracker/app/data/sync/`
- `SyncPairingPayload.kt` (`COLLECTO-SYNC1:` QR URI), `SyncCrypto.kt` (AES-256-GCM + HMAC-SHA256 + `±60s` replay guard), `LanSyncServer.kt` (`GET /sync/ping`, `POST /sync/delta`, `WS /sync/live`), and `LanSyncClient.kt` (mDNS discovery + incremental delta sync + live presence).

---

### 2.4 Windows Native GSMTC Bridge (`native/win-smtc`)

#### [NEW] `native/win-smtc/Cargo.toml` & `native/win-smtc/src/main.rs`
- Lightweight (~2 MB) Rust sidecar using Microsoft's `windows` crate (`GlobalSystemMediaTransportControlsSessionManager`) subscribing to `SessionsChanged`, `PlaybackInfoChanged`, `MediaPropertiesChanged`, and `TimelinePropertiesChanged`.
- Streams NDJSON events + content-hashed base64 thumbnails over `stdout`; exits cleanly on `stdin` EOF.

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/tracking/`
- `DesktopMediaBridge.kt` (OS-agnostic seam for future Linux MPRIS2 / macOS MediaRemote), `WindowsSmtcBridge.kt` (supervises sidecar, feeds `WindowsSmtcMediaController : TrackedMediaController` into shared `MediaSessionCoordinator`), and `BrowserMediaGuard.kt` (opt-in browser filtering + Smart Allowlist suggestions).

---

### 2.5 Desktop Compose App (`:desktop`) with Full Skia/SkSL Liquid Glass Parity

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/ui/glass/`
- **`SkiaLiquidGlassRefraction.kt`:** Ports [`LIQUID_GLASS_LENS_AGSL`](app/src/main/java/com/musictracker/app/ui/components/glass/LiquidGlassRefraction.kt#L65) directly to Skia's `org.jetbrains.skia.RuntimeEffect.makeForShader(...)` (`ImageFilter.makeRuntimeShader(...)` chained with `ImageFilter.makeBlur(...)` + saturation `ColorFilter`), reusing the exact calibrated `LiquidGlassOpticsTokens` from Phase 1 (`Regular`, `Clear`, `Sheet`, `NavLens`, `ThumbLens`).
- **`DesktopLiquidGlassBackdropHost.kt`:** Captures scrollable window content so the floating **Sidebar Navigation Rail**, **floating dialogs**, **Scroll Edge Effects**, and **interactive controls** (`LiquidGlassSegmentedControl`, `LiquidGlassSwitch`, `LiquidGlassSlider`) refract real scrolling content beneath them.

#### [NEW] `desktop/src/main/kotlin/com/musictracker/desktop/ui/`
- **Main Window (`DesktopApp.kt`):** Resizable window (`1120×760`, min `860×600`), floating SkSL Liquid Glass left `NavigationRail` (`Home`, `Stats`, `Sync`, `Settings`) with minimize-to-tray on close.
- **System Tray (`CollectoSystemTray.kt`):** Live track tooltip + context menu (`Open Collecto`, `Toggle Mini-Widget`, `Pause / Resume`, `Sync Now`, `Quit`) + Windows HKCU startup registry toggle.
- **Always-on-Top Mini-Widget (`MiniWidgetWindow.kt`):** Borderless, draggable, always-on-top SkSL Liquid Glass floating bar (`320×76`) with album art, 1 Hz rolling timer, source badge, and sync indicator; persists screen position.
- **Focused Screens:** `DesktopHomeScreen` (Now Tracking + live `"Playing on Phone"` mirror, Today's Summary, Recently Listened Albums carousel + detail dialog, Smart Allowlist banner, Recent History), `DesktopStatsScreen` (4-Tab `Tracks / Artists / Albums / Genres` + `Today / 7D / 30D / All Time` + 24h Rhythm), `DesktopSyncSection` (ZXing `COLLECTO-SYNC1:` QR code + paired peers + manual sync), and `DesktopSettingsScreen` (Windows Allowlist, Startup/Tray toggles, Basic Theme `System/Light/Dark/AMOLED` + Accent swatches, Native File Dialog Import/Export & Data Cleaner).

---

### 2.6 Android Companion Sync (`:app` v4.1.0) & Desktop CI/CD

#### [MODIFY] [app/build.gradle.kts](app/build.gradle.kts) & [AppContainer.kt](app/src/main/java/com/musictracker/app/di/AppContainer.kt)
- Wire `:shared:domain`, `:shared:data`, `MIGRATION_3_4`, `NsdManager`, and `LanSyncClient`.

#### [NEW] `app/src/main/java/com/musictracker/app/ui/screens/settings/DesktopSyncSheet.kt`
- `LiquidGlassSheet` under Android **Settings → Sync with PC** to scan the PC QR code, view sync status, toggle auto-sync on Wi-Fi, and surface a subtle `"Playing on PC"` glass badge on Android Home.

#### [NEW] `.github/workflows/release-desktop.yml`
- Runs on `windows-latest` on `release: [published]` & `workflow_dispatch`: builds `native/win-smtc`, runs `:shared:domain:test`, `:shared:data:desktopTest`, `:desktop:test`, packages self-contained `collecto-pc-${TAG}-windows-x64.msi` (`packageMsi`) and `collecto-pc-${TAG}-windows-x64-portable.zip` (`createDistributable`), and attaches both to the GitHub Release.

---

## Verification Plan

### Phase 1 — Everything Glass (`Android v4.0.0`)
```bash
# Run full Android unit, Robolectric, LiquidGlassPrimitivesRegressionTest & T1-T5 E2E suite
./gradlew :app:testDebugUnitTest --no-daemon

# Build release/debug APK and run Lint
./gradlew :app:assembleDebug :app:lintDebug --no-daemon
```
**Manual Verification (Android 13+ Device):**
1. Pin both **Now Tracking** and **Streak** widgets across Light, Dark, and AMOLED modes — confirm translucent Fresnel glass rim + top sheen over wallpaper and live accent sync.
2. Open **Appearance Studio** — drag the Custom Hue `LiquidGlassSlider` to verify temporary-lift glass droplet thumb + haptics; scroll to verify `ScrollEdgeContainer` fade.
3. Switch Home **Now Tracking** to `Artwork Focus` (bright vs. dark cover art to verify 35% dimming on `Clear` glass) and `Minimal Pill` (verify zero dark-mode shadow box artifacts).
4. Open **52-Week Calendar**, **Discover**, **Trophy Cabinet**, and **Album Detail** sheets — verify concentric radii, `3M / 6M / 1Y` segmented control, and zero glass-on-glass nesting.
5. Toggle **Reduce Transparency**, **High Contrast**, and **Reduced Motion** in Settings — confirm clean accessible fallbacks everywhere.

### Phase 2 — The PC Update (`Android v4.1.0` + `Collecto PC v1.0.0`)
```bash
# 1. Pure Kotlin shared domain & overlap deduplication tests
./gradlew :shared:domain:test --no-daemon

# 2. Shared Room v4 migration (1->2->3->4), DataStore, Importer/Exporter & LAN sync tests
./gradlew :shared:data:desktopTest --no-daemon

# 3. Desktop bridge parser, SkSL shader compilation, ViewModel & Compose Desktop UI tests
./gradlew :desktop:test --no-daemon

# 4. Full Android regression suite
./gradlew :app:testDebugUnitTest --no-daemon

# 5. Rust Windows SMTC sidecar unit tests
cargo test --manifest-path native/win-smtc/Cargo.toml
```
**Manual Verification (Windows 10/11 + Android on Same Wi-Fi):**
1. Install `collecto-pc-*-windows-x64.msi` on a clean Windows machine without JDK; verify startup, tray minimization, SkSL Liquid Glass refraction on Sidebar Rail & Always-on-Top Mini-Widget.
2. Play tracks on Spotify Desktop, Apple Music Windows, and YouTube Music (PWA & opt-in browser) — verify 1 Hz timer, 1.5s debounce, loop detection, and ad filtering.
3. Scan PC QR code from Android — verify historical delta merge with zero duplicates, live `"Playing on PC"` / `"Playing on Phone"` indicators, and single-count deduplication during Spotify Connect playback.
