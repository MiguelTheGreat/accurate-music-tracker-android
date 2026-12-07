# Collecto PC v5.5.0 — Implementation Plan ("Chromatic Gatefold")

## Goal Description

Elevate **Collecto PC** (`desktop-tauri/`) from a minimal companion port into a crafted, widescreen-native desktop music sanctuary — **expressive, elegant, tastefully colorful, with zero monospace fonts and zero AI-slop dark-neon clichés** — while intentionally preserving the Android app's role as the flagship personal & social companion.

### Strategic PC vs. Android Boundary

| Platform | Role | Exclusive / Signature Strengths |
|---|---|---|
| **Collecto PC (v5.5.0)** | **Desk Listening Stage & Deep Archive Workstation** | Chromatic Gatefold widescreen split layout, 3 switchable surface skins (*Silk Wash / Gouache Matte / Soft Glass*), Floating Always-on-Top Mini-Player, Full-Screen Ambient Stage Mode (ideal for main/2nd monitor), Widescreen Archive Explorer (search/filter/delete plays), `Ctrl+K` Command Palette & hotkeys, full-width 52-Week Heatmap + Slide-in Contextual Inspector, Native File Picker + Spotify/Last.fm Importers, PNG Share Card Exporter |
| **Collecto Android (v5.0.0 — unchanged)** | **Personal Pocket Journal & Social Companion** | Trophy Cabinet (12 Milestones), Collecto Recap (6-slide stories), Collecto Blend (QR taste compatibility with friends), Local-First Discover + 30s Previews, Weekly Digest notifications, Home Screen Glance Widgets |

### High-Level Architecture

```mermaid
flowchart TB
    subgraph RustBackend["Pure Rust + Tauri v2 Backend (desktop-tauri/src-tauri/)"]
        Prefs["db/preferences.rs\nTheme, Skin, Palette, Typography,\nMotion, Stage, Mini-Player, Shelf Order"]
        DB["db/database.rs (SQLite v4 — Android Wire-Compat)\n+ deleted_event_uuids tombstone table\n+ Archive Query, 52-Week Calendar, Drill-Down\n+ Spotify Extended & Last.fm Importers"]
        Stats["domain/stats.rs (Already Implemented!)\nStreaks, SummaryDelta, RankDelta,\nDiscoveryTag, PeakHour, AlbumCompletion"]
        WinMgr["mini_window.rs & tray.rs\nMain Window + Always-on-Top Mini-Player\nGlobal Tray Toggle & Edge Persistence"]
        IPC["ipc.rs\nTyped camelCase Commands + Broadcast Events\n(tracking://, sync://, library://, prefs://)"]
    end

    subgraph Frontend["React 18 + TypeScript + Motion (desktop-tauri/src/)"]
        Palette["theme/paletteEngine.ts\nLive Album Art Color Extractor (Canvas)\n6 Curated Palettes + WCAG AA Clamping"]
        Fonts["Bundled Local Variable Fonts (.woff2)\nFraunces, Plus Jakarta Sans, Bricolage Grotesque,\nInstrument Serif, DM Sans (Zero Mono, tabular-nums)"]
        Shell["Unified Frameless Top Pill Bar\n+ Motion Spring Choreography (layoutId)\n+ Ctrl+K Command Palette + Right Inspector"]
        Screens["Home (Gatefold Stage+Shelf) · Archive\nStats (Heatmap+Deltas) · Sync · Settings (Appearance Studio)"]
        Overlays["Full-Screen Ambient Stage (F11)\nShare Card PNG Studio Modal"]
        MiniUI["Mini-Player Window (?window=mini-player)\nCompact Pill & Expanded Sleeve Modes"]
    end

    RustBackend <-->|"Tauri IPC + Broadcast Events"| Frontend
    RustBackend <-->|"AES-256-GCM + HMAC-SHA256 LAN Sync (v4 Unchanged)"| Android["Collecto Android v5.0.0"]
```

---

## User Review Required

> [!IMPORTANT]
> **100% Android v5.0.0 Compatibility & Zero Data Loss:**
> - **SQLite `user_version` remains `4`** and no synced columns in `tracks`, `listen_events`, `artist_metadata`, or `sync_peers` are altered. Existing paired Android devices continue syncing immediately with zero Android APK update required.
> - Deleting accidental plays in the PC Archive records the `event_uuid` in a local-only auxiliary table (`deleted_event_uuids`) so future Android LAN delta syncs will never resurrect locally deleted plays.
> - All new appearance & customization preferences live in `%LOCALAPPDATA%\Collecto\prefs.json` with `#[serde(default)]` and `rescue_from_partial_json` fallbacks, preserving durable `deviceId` and `sharedSecretBase64Url` across upgrades.
> - WiX MSI `upgradeCode` (`9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10`) stays unchanged, and the CI MSI version bumps monotonically from `1.0.<commit_count>` to `5.5.<commit_count>` for seamless in-place upgrades.

> [!NOTE]
> **Zero External Network Calls for Design Assets:**
> All 5 typography families are installed via `@fontsource` / `@fontsource-variable` npm packages and bundled locally by Vite as `.woff2` assets. Collecto PC remains 100% offline-first and zero-cloud.

> [!NOTE]
> **Preserving Existing E2E Contracts:**
> `desktop-tauri/tests-e2e/tier1_feature_coverage.test.mjs` asserts the existence of `liquid-glass.css` (including `#000000` AMOLED and `backdrop-filter`), `TitleBar.tsx`, `NavigationRail.tsx`, and the 4 core screens. We will retain `liquid-glass.css` (housing the `Soft Glass` skin and AMOLED tokens alongside the new `chromatic-gatefold.css`), keep `NavigationRail.tsx` exporting shared navigation types/metadata cleanly, and extend the E2E suite to cover all v5.5.0 features.

---

## Proposed Changes

### Component 1 — Rust Preferences, Tombstones, Rich Queries & Importers (`desktop-tauri/src-tauri/`)

#### [MODIFY] [preferences.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/db/preferences.rs)
Extend `DesktopPreferences` with backward-compatible (`#[serde(default)]`) v5.5.0 customization enums and fields while strictly protecting `device_id` and `shared_secret_base64_url`:
- `surface_skin: SurfaceSkin` (`SILK` [default], `GOUACHE`, `SOFT_GLASS`)
- `palette_id: String` (`"velvet-plum"` [default], `"terracotta-dusk"`, `"botanical-jade"`, `"cobalt-atelier"`, `"rosewood-ink"`, `"sunlit-ochre"`, `"custom"`)
- `artwork_aura_enabled: bool` (default `true` — dynamically tints canvas & accents from live album cover)
- `custom_hue: u16` (0–359, default `262`)
- `typography_style: TypographyStyle` (`EDITORIAL` [default], `EXPRESSIVE`, `CLASSIC`, `HUMANIST`)
- `corner_style: CornerStyle` (`SOFT` [default], `ROUNDED`, `CRISP`)
- `motion_level: MotionLevel` (`EXPRESSIVE` [default], `SUBTLE`, `REDUCED`)
- `stage_style: StageStyle` (`GALLERY` [default], `VINYL`, `SLEEVE`)
- `mini_player_mode: MiniPlayerMode` (`PILL` [default], `SLEEVE`)
- `mini_player_opacity: u8` (70–100, default `96`)
- `home_shelf_order: Vec<String>` (default `["summary", "albums", "recent"]`)
- `hidden_home_sections: BTreeSet<String>` (default empty)
- Update `rescue_from_partial_json` to safely preserve all new fields and add unit tests verifying legacy v5.0 `prefs.json` loads with clean defaults.

#### [MODIFY] [database.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/db/database.rs)
Keep SQLite schema `user_version = 4` unchanged and add:
1. **Local Delete Tombstones:** Create auxiliary table `deleted_event_uuids (event_uuid TEXT PRIMARY KEY, deleted_at_epoch INTEGER NOT NULL)` in `open()`.
   - `delete_listen_event(event_id: i64) -> Result<bool>`: fetches `event_uuid`, deletes from `listen_events`, inserts tombstone into `deleted_event_uuids`.
   - Update `merge_synced_events(...)` to skip any incoming event whose `event_uuid` exists in `deleted_event_uuids`.
2. **Archive Explorer Query:**
   - `query_archive(filter: &ArchiveFilter) -> Result<ArchivePage>`: supports `search` (case-insensitive match on title/artist/album), `device_filter` (`ALL` | `PC` | `PHONE`, derived by comparing `origin_device_id` against local `device_id`), `source_app`, `skipped_filter` (`ALL` | `COMPLETED` | `SKIPPED`), `date_from_epoch`, `date_to_epoch`, `limit`, `offset`, plus `total_count` and distinct `available_sources` for filter dropdowns.
3. **52-Week Listening Heatmap & Day History:**
   - `get_activity_calendar(days: u32, now_epoch_ms: i64) -> Result<Vec<CalendarDaySummary>>`: aggregates daily `date_ymd`, `total_listened_ms`, `play_count`, and top album artwork URI for up to 365 days.
   - `get_day_listens(date_ymd: &str) -> Result<Vec<RecentListenItem>>`: returns all plays on a selected calendar date for the Right Inspector.
4. **Entity Drill-Down Queries:**
   - `get_entity_drilldown(kind: EntityKind, name: &str, subtitle: Option<&str>, timeframe: StatsTimeframe, now_epoch_ms: i64) -> Result<EntityDrilldown>`: returns total listen ms, play count, skip rate, first/last played timestamps, artwork, sub-items (tracks inside an album/artist, albums for an artist), recent listen events, and for albums: `completion_pct`, `track_count`, and `front_to_back_completed` (using `ListeningInsightsCalculator::detect_completed_albums`).
5. **Enriched Stats Wiring:**
   - Helper `load_insight_events(since_epoch_ms: Option<i64>) -> Result<Vec<InsightListenEvent>>` feeding [`ListeningInsightsCalculator`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/domain/stats.rs#L199) for:
     - `streak` (`currentStreakDays`, `longestStreakDays`, `activeDaysCount`)
     - `summaryDelta` (current period vs immediately preceding equal-length period)
     - `rankDeltas` per category (`currentRank`, `previousRank`, `delta` — surfacing `▲2`, `▼1`, `NEW`)
     - `discoveryTags` per top artist/track (`OBSESSION`, `NEW_DISCOVERY`, `LOYALIST`)
     - `peakHour`
6. **Expanded Importers:**
   - `import_spotify_extended_json(json_str: &str) -> Result<ImportResult, String>`: parses Spotify Extended Streaming History (`ts`, `ms_played`, `master_metadata_track_name`, `master_metadata_album_artist_name`, `master_metadata_album_album_name`, `skipped`), filters short/null podcast entries, normalizes via `MusicMetadataNormalizer`, computes deterministic UUIDs to prevent duplicate re-imports.
   - `import_lastfm_export(content: &str, filename_hint: &str) -> Result<ImportResult, String>`: parses both Last.fm CSV (`artist,album,track,date/uts`) and Last.fm JSON exports with deterministic UUIDs.

---

### Component 2 — Tauri v2 Multi-Window Mini-Player, Native Dialogs & IPC (`desktop-tauri/src-tauri/`)

#### [NEW] [mini_window.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/mini_window.rs)
Manages the always-on-top floating **Mini-Player** Tauri window (`label = "mini-player"`):
- Loads `index.html?window=mini-player` in a frameless, transparent, `always_on_top(true)`, `skip_taskbar(true)`, non-resizable window (`328×76` for `PILL` mode, `340×124` for `SLEEVE` mode).
- Persists dragged window position (`miniWidgetX`, `miniWidgetY`) into `PreferencesStore` on move (debounced) and clamps coordinates inside available monitor bounds on open so it never spawns off-screen.
- Exposes `open_or_toggle_mini_player`, `resize_mini_player_mode`, and `close_mini_player`.

#### [MODIFY] [tray.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tray.rs) & [lib.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/lib.rs)
- Add `"Toggle Mini-Player"` item to the Windows system tray context menu (synced with `prefs.mini_widget_enabled`).
- Auto-launch Mini-Player on startup if `prefs.mini_widget_enabled == true`.
- Broadcast `prefs://updated` across **all** open Tauri windows (both `main` and `mini-player`) whenever preferences change so themes, skins, palettes, and motion levels stay in lockstep.
- Register all new IPC commands in `lib.rs`.

#### [MODIFY] [ipc.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/ipc.rs)
Add new camelCase DTOs & Tauri command wrappers:
- `get_enriched_stats(timeframe)` (backward-compatible extension of `StatsPayload` with optional `streak`, `summaryDelta`, `peakHour`, and per-item `rankDelta`, `discoveryTag`)
- `query_archive(filter)` & `delete_listen_event(eventId)`
- `get_activity_calendar(days)` & `get_day_listens(dateYmd)`
- `get_entity_drilldown(kind, name, subtitle, timeframe)`
- `toggle_mini_player(enabled: Option<bool>)` & `set_mini_player_mode(mode)` & `save_mini_player_position(x, y)`
- `pick_file_for_import(kind: "COLLECTO_JSON" | "SPOTIFY_EXTENDED" | "LASTFM")` (uses `tauri-plugin-dialog` native Windows file picker!)
- `import_spotify_extended(path)` & `import_lastfm(path)`
- `export_with_dialog(format: "JSON" | "CSV" | "SQLITE")` (native Windows Save dialog)
- `save_png_with_dialog(base64Png: String, defaultFilename: String)` (for Share Card PNG Exporter)
- `search_library_quick(query: String, limit: u32)` (powers instant `Ctrl+K` Command Palette search across tracks, artists, albums!)

---

### Component 3 — Chromatic Gatefold Design System, Bundled Fonts & Palette Engine (`desktop-tauri/src/`)

#### [MODIFY] [package.json](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/package.json)
Add lightweight, local-first frontend dependencies:
- `motion` (`^12.x`) — Framer Motion spring physics & `layoutId` shared-element morphing.
- Bundled local fonts (zero external CDN, zero mono):
  - `@fontsource-variable/fraunces` (Editorial Gallery display serif)
  - `@fontsource-variable/plus-jakarta-sans` (Primary silky humanist sans + `tabular-nums`)
  - `@fontsource-variable/bricolage-grotesque` (Modern Expressive display)
  - `@fontsource/instrument-serif` (Velvet Classic display)
  - `@fontsource-variable/dm-sans` (Velvet Classic body sans)

#### [NEW] [paletteEngine.ts](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/theme/paletteEngine.ts)
- **6 Curated Expressive Palettes** (each carefully hand-tuned for Light, Dark, and AMOLED `#000000` with warm/chromatic surface tints — never cold slate gray):
  1. **Velvet Plum** *(Default)* — rich plum/orchid accents, warm aubergine-tinted dark ink / soft petal cream light
  2. **Terracotta Dusk** — burnt sienna & amber gold, warm espresso dark / sunlit sandstone light
  3. **Botanical Jade** — lush emerald & sage, deep forest obsidian dark / warm linen-mint light
  4. **Cobalt Atelier** — gallery ultramarine & periwinkle, deep midnight sapphire dark / gallery alabaster light
  5. **Rosewood Ink** — crimson rose & dusty coral, velvet maroon-charcoal dark / blush parchment light
  6. **Sunlit Ochre** — warm honey marigold & apricot, roasted umber dark / warm ivory light
- **Live Album-Art Chromatic Extractor (`extractPaletteFromArtwork`)**:
  - Draws current track artwork to an offscreen `24×24` canvas, clusters vibrant + muted tones (ignoring washed-out whites/blacks), computes harmonious primary accent, secondary complementary highlight, and subtle tinted canvas/card washes.
  - Enforces **WCAG AA contrast clamping** (min 4.5:1 for text ink, capped saturation for dark backgrounds so it stays painterly and elegant — never neon).
  - Applies CSS custom properties with smooth ~650ms color crossfade (instant when switching Light/Dark theme mode).

#### [NEW] [chromatic-gatefold.css](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/styles/chromatic-gatefold.css) & [MODIFY] [liquid-glass.css](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/styles/liquid-glass.css)
- Eliminate the generic 3-blob purple/cyan mesh (`ambient-aura-canvas` replaced by an organic, gentle single-origin album-tinted chromatic wash that disappears cleanly in pure `#000000` AMOLED).
- **Zero monospace fonts anywhere** — all timers, play counts, durations, and dates use `font-variant-numeric: tabular-nums` on the active humanist body font.
- Define **3 Genuine Structural Surface Skins** via `html[data-skin="..."]`:
  - `silk` (**Silk Wash** — default): Painterly tinted tonal elevation, ultra-soft diffused color halos, hairline warm borders, subtle fine archival surface sheen.
  - `gouache` (**Gouache Matte**): Confident opaque museum-print color-blocked surfaces (distinct harmonious pigment washes per module — Summary, Rhythm, Albums, Recent — crisp and tactile in Light & Dark).
  - `soft-glass` (**Soft Glass**): Refined translucent desktop glass (`backdrop-filter: blur(22px) saturate(165%)`, directional Fresnel rim, zero glass-on-glass nesting) for users who love continuity with Android.
- Define **4 Typography Personalities** (`data-font="editorial|expressive|classic|humanist"`) and **3 Corner Styles** (`data-corners="soft|rounded|crisp"`).

---

### Component 4 — Spring Motion Primitives, Unified Top Bar & PC-Only Experiences (`desktop-tauri/src/components/`)

#### [NEW] [MotionPrimitives.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/motion/MotionPrimitives.tsx)
- Central spring presets scaled by `prefs.motionLevel` (`EXPRESSIVE`: lively spring `stiffness: 380, damping: 28`; `SUBTLE`: calm spring `stiffness: 320, damping: 34`; `REDUCED`: instant/crossfade only).
- `RollingNumber`: smooth spring-animated odometer digits for live play timer, Today listened duration, play counts, and streak badges.
- `StageArtworkCard`: subtle 3D cursor tilt parallax, smooth crossfade + ambient halo bloom on track change, plus `GALLERY`, `VINYL` (gentle rotating record peeking behind sleeve while playing), and `SLEEVE` display modes.
- `AnimatedRhythmChart`: smooth curved SVG area + interactive hover scrub vertical cursor + floating spring tooltip showing exact hour & duration + peak hour highlight.

#### [MODIFY] [TitleBar.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/TitleBar.tsx) & [NavigationRail.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/NavigationRail.tsx)
- Transform `TitleBar.tsx` into the **Unified Frameless Top Pill Bar** (`54px` height):
  - **Left:** Collecto emblem + live pulse indicator (`Live` / `Idle` / `Phone Playing`).
  - **Center:** Floating pill tab bar (`Home`, `Archive`, `Stats`, `Sync`, `Settings`) with a shared `layoutId="top-nav-pill"` spring indicator that glides organically between tabs.
  - **Right:** Compact `Ctrl+K` Search pill, **Mini-Player** toggle button, **Ambient Stage** (`F11`) button, and native-feel Minimize / Maximize / Close caption controls.
- Keep `NavigationRail.tsx` exporting `NavTab` (`"home" | "archive" | "stats" | "sync" | "settings"`) and tab metadata cleanly (maintaining E2E file contracts).

#### [NEW] [FloatingMiniDeck.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/FloatingMiniDeck.tsx)
- Anchored gently at the bottom center whenever `activeTab !== "home"` (and a track is active or recently played).
- Shares `layoutId="now-playing-stage-surface"` and `layoutId="now-playing-art"` with the Home Stage so navigating between Home and Stats/Archive morphs the player seamlessly! Includes progress hairline, live timer, Play/Pause/Prev/Next, and click-to-expand into Ambient Stage.

#### [NEW] [ContextualInspector.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/ContextualInspector.tsx)
- Animated slide-in Right Drawer (`380px` width on widescreen, backdrop-dismissible overlay on narrower windows) keeping your main screen visible while inspecting:
  - **Album Detail:** Cover art, total time, play count, completion % progress ring, **Front-to-Back** vs **Shuffled** pill, track breakdown, recent plays, and **"Share Album Card"** button.
  - **Artist / Track / Genre Detail:** Summary stats, top albums/tracks, recent play timeline, and **"Share Card"** button.
  - **Calendar Day Detail:** Total time & tracks for the clicked 52-week heatmap date + chronological plays list.

#### [NEW] [CommandPalette.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/CommandPalette.tsx)
- Triggered via `Ctrl+K` (or the Top Bar search pill); dismisses on `Esc`.
- Live fuzzy search via `search_library_quick` (Tracks, Artists, Albums -> opens directly in Right Inspector) + instant **Quick Actions**:
  - Toggle Floating Mini-Player (`Ctrl+M`)
  - Open Full-Screen Ambient Stage (`F11`)
  - Switch Surface Skin (*Silk Wash / Gouache Matte / Soft Glass*)
  - Switch Theme (*Light / Dark / AMOLED*)
  - Pause / Resume Tracking
  - Sync Now with Phone
  - Jump to any screen (`Ctrl+1`–`Ctrl+5`)

#### [NEW] [AmbientStageOverlay.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/AmbientStageOverlay.tsx)
- Full-screen gallery listening mode (`F11` or Stage button; supports Tauri native fullscreen toggle + `Esc` to exit).
- Full-bleed breathing chromatic wash pulled from the current album cover, oversized sculptural artwork (or animated Vinyl Sleeve), large editorial display typography, live progress bar + rolling timer, source/phone presence pill, and auto-hiding hover controls after 3s of mouse inactivity.

#### [NEW] [MiniPlayerApp.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/MiniPlayerApp.tsx) & [MODIFY] [main.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/main.tsx)
- In `main.tsx`, detect `new URLSearchParams(window.location.search).get("window") === "mini-player"` and mount `MiniPlayerApp` directly (lightweight, zero main-app overhead).
- Listens to `tracking://state-changed` and `prefs://updated` so artwork, timer, skin, palette, and theme stay 100% synced with the main app.
- Supports **Compact Pill** (`328×76`) and **Expanded Sleeve** (`340×124`) toggle, smooth drag handle, hover-reveal transport controls, and 1-click "Open Collecto" focus button.

#### [NEW] [ShareCardModal.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/ShareCardModal.tsx)
- High-DPI HTML5 `<canvas>` poster renderer (`1080×1350` 4:5 Post & `1600×900` 16:9 Desktop Card) styled with your active Chromatic Gatefold palette, album art, and typography — supports **Top Stats Summary Card** and **Album Spotlight Card**.
- Includes **Copy Image to Clipboard** (`navigator.clipboard.write`) and **Save PNG…** (`save_png_with_dialog`).

---

### Component 5 — Upgraded Widescreen Screens (`desktop-tauri/src/screens/`)

#### [MODIFY] [HomeScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/HomeScreen.tsx)
- Rebuild as an **Asymmetric 2-Column Widescreen Gatefold**:
  - **Left Column (~40%, sticky):** Commanding **Now Playing Stage** with `StageArtworkCard`, expressive editorial title/artist/album, living color halo, tactile transport controls, live rolling clock, source app chip, `"Playing on Phone"` live badge, and 1-click **Ambient Stage** + **Mini-Player** triggers.
  - **Right Column (~60%, scrolling):** Customizable **Listening Shelf** respecting `prefs.homeShelfOrder` & `prefs.hiddenHomeSections`:
    1. **Today's Pulse & Streak Strip:** Expressive asymmetric bento (Listened Today with `RollingNumber`, Tracks Played, Skip Rate, and active **Streak Flame Pill**).
    2. **Smart Allowlist Banner** (when unlisted player detected).
    3. **Recently Listened Albums Gallery:** Sculptural tactile album cards with hover lift & click-to-open in **ContextualInspector**.
    4. **Recent Listening Stream:** Refined rows with device/source badges & click-to-open track in **ContextualInspector**.

#### [NEW] [ArchiveScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/ArchiveScreen.tsx)
- Dedicated widescreen **Archive Explorer**:
  - Sticky filter bar: instant search input, **Device filter pills** (`All` / `This PC` / `Phone`), **Source App** filter, **Status** (`All` / `Completed` / `Skipped`), and **Date Range** (`7D` / `30D` / `90D` / `All Time`).
  - Chronological day-grouped play list with track artwork, album, duration, device origin pill, and hover actions (**Inspect** + **Delete accidental play** with confirmation & undo-safe toast).
  - Smooth pagination / "Load More" backed by `query_archive`.

#### [MODIFY] [StatsScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/StatsScreen.tsx)
- Full-width widescreen analytics studio:
  - Header with animated `layoutId` timeframe switcher (`Today` / `7D` / `30D` / `All Time`) + **Share Stats Card** button.
  - **Expressive KPI & Streak Strip:** Total Listening Time (with Period-over-Period delta badge e.g. `+18% vs prev`), Plays (with delta), Current & Longest Streak, and Peak Listening Hour.
  - **Full-Width 52-Week Listening Heatmap Calendar:** Smooth palette-tinted squares with `3M / 6M / 1Y` range toggle, hover date/duration tooltip, and **click any day → opens that day's listens in Right Inspector**.
  - **Interactive 24-Hour Listening Rhythm** (`AnimatedRhythmChart`) paired side-by-side on wide screens with **Category Rankings** (`Tracks` / `Artists` / `Albums` / `Genres`).
  - Ranked rows feature **Rank Movement Arrows** (`▲2`, `▼1`, `NEW`), **Discovery Tags** (`Obsession`, `New Discovery`, `Loyalist`), animated progress bars, and click-to-inspect in **ContextualInspector**.

#### [MODIFY] [SettingsScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/SettingsScreen.tsx) & [NEW] [AppearanceStudioPanel.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/AppearanceStudioPanel.tsx)
- Dedicated top-level **Appearance Studio** section with a **live interactive mini-preview** updating instantaneously:
  - Theme Mode (`System` / `Light` / `Dark` / `AMOLED`)
  - **Artwork-Reactive Aura** toggle (live album cover tinting)
  - **6 Curated Expressive Palettes** (rich visual duo-tone swatches) + **Custom Hue Slider**
  - **Surface Skin** selector (`Silk Wash` / `Gouache Matte` / `Soft Glass`)
  - **Typography Personality** selector (`Editorial Gallery` / `Modern Expressive` / `Velvet Classic` / `Pure Humanist`)
  - **Corner Style** (`Soft` / `Rounded` / `Crisp`) & **Motion Intensity** (`Expressive` / `Subtle` / `Reduced`)
  - **Now Playing Stage Style** (`Gallery` / `Vinyl` / `Sleeve`) & **Mini-Player** toggle, mode (`Pill` / `Sleeve`), and opacity slider
  - **Home Shelf Layout** (reorder & toggle visibility of Summary, Albums, Recent sections)
- **Native File Picker Library & Importers:**
  - Replace raw file-path text input with 1-click native Windows file pickers: **Import Collecto JSON**, **Import Spotify Extended History**, **Import Last.fm (CSV/JSON)**, plus native Save dialogs for **Export JSON / CSV / SQLite** and **Clean Library**.
- Keep Detected Windows Media Sessions, Browser opt-in, Custom Allowlist, Start on Boot, and Minimize to Tray cleanly styled.

#### [MODIFY] [SyncScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/SyncScreen.tsx)
- Restyle cleanly into the 2-column Chromatic Gatefold aesthetic (QR Pairing Card on the left, Connected Peers & Manual Pairing on the right) while preserving all existing pairing/sync logic.

---

### Component 6 — Versioning, E2E Suite & CI Packaging

#### [MODIFY] [tauri.conf.json](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/tauri.conf.json), [Cargo.toml](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/Cargo.toml), [package.json](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/package.json), [.github/workflows/release-desktop.yml](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/.github/workflows/release-desktop.yml)
- Bump display versions to `5.5.0` and update CI MSI monotonic version to `5.5.$commitCount` (keeping `upgradeCode` unchanged for seamless in-place upgrades over `v5.0.0`).
- Add `window-set-fullscreen`, `dialog:default`, and multi-window capabilities in Tauri v2 config/capabilities.

#### [MODIFY] [tier1_feature_coverage.test.mjs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/tests-e2e/tier1_feature_coverage.test.mjs) & Rust Unit Tests
- Keep all 18 existing E2E feature assertions green and add v5.5.0 coverage tests for Archive Explorer, Tombstone Delete + Sync Suppression, 52-Week Calendar, Entity Drill-Down, Enriched Stats (Streaks/Deltas/Tags), Spotify/Last.fm Importers, Chromatic Gatefold Skins/Palettes, Mini-Player, Ambient Stage, Command Palette, and Share Card Exporter.

---

## Verification Plan

### Automated Tests
1. **Rust Backend Unit & Integration Tests:**
   ```bash
   cd desktop-tauri/src-tauri && cargo test
   ```
   Verifies:
   - `preferences.rs`: v5.0 legacy `prefs.json` migration, partial JSON rescue, sync identity immutability, all new v5.5.0 appearance enums.
   - `database.rs`: `delete_listen_event` tombstone creation + `merge_synced_events` never resurrecting tombstoned UUIDs, `query_archive` filters (search, device PC vs Phone, skipped, date range), `get_activity_calendar`, `get_day_listens`, `get_entity_drilldown` (including album completion % & front-to-back check), Spotify Extended & Last.fm importers, and `get_enriched_stats` (streaks, deltas, rank movement, discovery tags).
   - `ipc.rs` & `sync/`: 100% wire-compatibility with existing Android v5.0.0 golden vectors.
2. **TypeScript Typecheck & Vite Production Bundle:**
   ```bash
   cd desktop-tauri && npm run build
   ```
   Verifies zero TypeScript errors, all bundled `@fontsource` `.woff2` assets, and clean production chunks.
3. **Full E2E Test Suite (Tiers 1–4):**
   ```bash
   node desktop-tauri/tests-e2e/run-e2e.mjs
   ```
   Verifies all existing + new v5.5.0 feature contracts, boundary cases, and cross-feature flows.

### Manual & Visual Verification
1. Launch Vite preview / Tauri app and visually inspect across **Light**, **Dark**, and **AMOLED (`#000000`)** modes in all **3 Surface Skins** (*Silk Wash*, *Gouache Matte*, *Soft Glass*) and all **4 Typography Personalities** — confirm zero monospace fonts, crisp WCAG contrast, zero generic dark-neon blobs, and smooth live album-art color extraction.
2. Test **Shared-Element Choreography:** switch between `Home`, `Archive`, `Stats`, `Sync`, `Settings` — verify smooth Top Pill glide, Stage → Bottom Mini-Deck morph, and Right Contextual Inspector slide-in/out across `Expressive`, `Subtle`, and `Reduced` motion modes.
3. Test **PC-Only Features:**
   - Press `Ctrl+K` → search a track/artist and trigger quick actions.
   - Launch **Full-Screen Ambient Stage** (`F11`) → verify breathing color wash, vinyl/gallery switch, and auto-hiding controls.
   - Toggle **Always-on-Top Mini-Player** → verify Pill/Sleeve switching, dragging, position persistence, and live skin/palette sync.
   - Use **Archive Explorer** → filter PC vs Phone, search, and delete a test play (verify it stays deleted after LAN sync).
4. Test **Stats & Importers:** click a day on the **52-Week Heatmap** and click an Album/Artist row to inspect details; export a **Share Card PNG**; test native file picker import with sample Collecto JSON / Spotify Extended JSON / Last.fm CSV.
