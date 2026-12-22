# Collecto (v6.1.0) — Your Friends and You

**Collecto** is a **local-first**, cross-platform music tracker for **Android** (**Kotlin**, **Jetpack Compose**, **Room**) and **Windows PC** (**Pure Rust + Tauri v2**, **React + TypeScript**, **WinRT SMTC**, **SQLite**) that accurately tracks your true music listening time across YouTube Music, Spotify, Apple Music, browsers, and local players — **without root, Accessibility Services, cloud accounts, or modifying other apps**.

> **Seamless Upgrade Continuity:** Collecto `v6.1.0` retains `applicationId = "com.musictracker.app"`, Room database `music_tracker.db` (schema version `4` with verified `MIGRATION_1_2`, `MIGRATION_2_3`, and `MIGRATION_3_4`), DataStore preferences, and the `MusicNotificationListenerService` component name on Android — and the same `%LOCALAPPDATA%\Collecto\collecto.db` + MSI `upgradeCode` on Windows — so existing installs update in place without losing history, permissions, or paired devices.

---

## What's New in Collecto 6.1.0

- **Same-Window Smooth Morph Modals (Android):** All 14 sheets and overlays now expand directly from the floating navigation bar or the tapped card/button inside the same window — with calm, zero-overshoot open and close glides, graceful content transitions, seamless swipe-down dismiss handoff, and a steady background screen.
- **Unified Fluid Motion & Controls (Android & PC):** Calibrated spring motion physics across switches (tap or drag-to-toggle), sliders, segmented controls, and the navigation bar on Android, alongside unified spring transitions and motion-accessibility support in Collecto PC.
- **Faster Stats & Navigation:** Optimized SQL aggregation with timeframe caching so switching between **Today**, **7 Days**, **30 Days**, and **All Time** feels instant, paired with lazy ViewModel state sharing, offloaded resume permission checks, and snappier tab transitions.
- **Battery-Light Tracking Health Watchdog:** Silent, event-driven disconnect detection notifies you with a one-tap **Reconnect** action if the system ever unbinds notification access — with zero background polling loops.
- **Artwork Accuracy & Settings Cache Refresh:** Guarded against stale Spotify DJ bitmaps, hardened collaboration and album-art matching, and added a **Refresh Artwork Cache** control in Settings so you can clear and re-fetch outdated covers anytime.
- **Repository Housekeeping:** Removed legacy `desktop/` and `native/win-smtc/` directories now superseded by the Pure Rust + Tauri v2 Collecto PC app.

---

## Previous Releases (v6.0.0 — Your Friends and You)

### Android — Social, Listening Lab, Collectozine & CD Jewel Case Keepsakes
- **Share Card Studio Overhaul & Focused Spotlights:** 4 tactile print/object templates (**Risograph**, **Receipt**, **Vinyl**, **Gallery**) across 5 modes (`Summary`, `Top Artist`, `Top Music`, `Album Collage 2×2/3×3`, `Listening DNA`) and 3 aspect ratios (`9:16`, `4:5`, `1:1`). Sharing directly from any Track or Artist detail sheet launches a focused Spotlight Share Card.
- **Native Kinetic `Collectozine` (7-Slide Recap):** Edge-to-edge 7-slide animated zine recap with tap-left/right navigation, swipe gestures, persona reveal spread, and frameless high-resolution PNG export.
- **Blend v2 (`COLLECTO1:`):** Enriched offline friend-compatibility cards comparing top artists, tracks, genres, peak listening rhythm, and listening archetypes — zero cloud required.
- **Listening Lab & 18-Archetype Listening Personality Engine:** Decluttered Stats screen with a dedicated full-screen **Listening Lab** housing your 5-axis **Listening DNA**, 18 scored behavioral archetypes, **14-Day Activity Sparkline**, and **Weekly Cadence**.
- **Crystal-Clear CD Jewel Case Album Keepsakes & Stats Keepsakes Vault:**
  - Completing a full album in track order unlocks a bespoke **CD Jewel Case Keepsake** — featuring a blurred album-art chromatic backdrop, tactile film grain, ribbed clear plastic spine tray, hinge knuckles, 4 molded booklet clips, Dark/Light studio tone toggle, true first-completion date, chronological catalog number (`NO. 001`), and `×N` edition count for repeat complete listens.
  - Access every completed album anytime via the new **Keepsakes** button beside **Listening Lab** on Stats — opening a 2-column vitrine vault of sculpted embossed album tiles (and a direct **View Keepsake** action inside Stats → Albums).
- **Phone Widget Pause & Resume Reliability:** Pausing playback keeps the track visible on the Home Screen widget with a `PAUSED` badge and instant Play resume button, protected by a 2-hour staleness guard and live playback-state verification on Samsung & HyperOS.
- **Album Tracklist Rescue:** Automatic single/EP promotion and safe tracklist rescue when refreshing album info, without ever pulling tracks from unrelated multi-track albums.

### Collecto PC (Windows x64) — Big Screen & SMTC Tracking Accuracy
- **Big Screen Mode (`Ambient Stage`) Glitch Fixed:** Eliminated the 1-second fullscreen resize loop during live playback.
- **Accurate Play-Time & Stuck-Track Fixes:** Replaced fabricated SMTC timeline timestamps with real WinRT `LastUpdatedTime`, added `TimelinePropertiesChanged` + recycled COM session detection, deduplicated multi-session AUMIDs, clamped stale carry-over positions on track switches, and preserved active allowed browser site continuity across background tab auto-advances.

---

## Previous Releases (v5.5.0 — Less Companion. More Stage.)

### Collecto PC — Chromatic Gatefold Redesign, Accuracy & Artwork Backfill (Windows x64)
- **Chromatic Gatefold UI & Appearance Studio:** Open editorial canvas with sticky Now Playing stage (**Gallery / Vinyl / Sleeve**), **Floating Mini-Deck**, fullscreen **Ambient Stage (`F11`)**, **Command Palette (`Ctrl+K`)**, **Contextual Inspector** drawer, **Archive** ledger, **52-Week Listening Heatmap**, **Share Card Studio**, and 3 surface skins (**Silk / Gouache / Soft Glass**) with 6 curated palettes, custom hue, and living Artwork Aura.
- **Instant Detection & Unified Live Timer:** Wall-clock 1-second tick loop promotes `Detecting → Live · Now Tracking` automatically after the 1.5s debounce without ever requiring a pause/resume, and a single shared live timer (`effective_listened_ms`) ticks smoothly across **Home**, **Floating Mini-Deck**, **Ambient Stage**, and **Android Live Presence** without snapping back.
- **Per-Website Browser Tracking & Firefox/Zen Support:** Fail-closed per-website allowlist (`BrowserSitePickerModal`) with title-first tab matching across Chrome, Edge, Brave, Firefox, and Zen Browser — honoring the master browser tracking toggle, showing friendly site names (`YouTube Music`, `Spotify`, `SoundCloud`) in live tracking & saved history, and mapping legacy Gecko hex AUMIDs (`E7CF176E110C211B`) to `Firefox / Zen`.
- **Phone-Synced Track & Album Cover Art:** Background iTunes Search API artwork backfill (strict artist matching, 300×300 local cache, sibling-album propagation, most-recently-played first) automatically fills missing covers for phone-synced tracks & imports on startup and after LAN sync.
- **Reliability & Performance:** Multi-session priority guard (paused background apps never hijack an active playing track), immediate re-attach on **Resume Tracking**, active session flush on **Tray → Quit** / exit, cached SMTC thumbnails cutting ~95% of background COM/hashing churn, server-side Archive `PC / Phone` filtering, and local-timezone heatmap alignment.

### Collecto Android — Album Artwork Accuracy & Offline LAN Thumbnails
- **Strict Album Artwork Matching & Cover Refresh:** Enforced strict artist matching when resolving album artwork, added cover art refreshing inside **"Refresh cover & track info"**, and ensured `forceRefresh` overwrites stale cached album covers.
- **Offline Phone → PC Thumbnail Sync:** Outbound LAN delta sync (`AndroidDesktopSyncManager`) now attaches cached `<= 32 KB` JPEG thumbnails (deduplicated per track and capped per batch) so newly synced phone tracks display cover art on PC even without internet access.

---

## Previous Releases (v5.0.0 — Everything Glass, Everywhere)
- **Pure Rust + Tauri v2 PC Rewrite:** Zero JVM, instant startup, ~8–12 MB `.msi` installer, <15 MB RAM in tray, and event-driven WinRT SMTC tracking.
- **Encrypted Android ↔ PC LAN Sync & Live Presence:** Zero-cloud local Wi-Fi sync (`AES-256-GCM + HMAC-SHA256`), QR pairing (`collecto1://sync`), mDNS discovery, durable sync identity, and real-time `WS /sync/live` presence.
- **Pre-Blurred Ambient Material Pipeline & 120fps Android Polish:** Cached ambient surfaces, Clear Glass hero decks, smarter Spotify Free / YouTube Music ad filtering, and adaptive OEM watchdog battery hardening.

---

## Previous Releases (v4.0.0 — Fidget and Widget)
- **Fidget — Expressive-Yet-Calm Motion & Tactile Micro-Interactions:** Motion & Feel controls (**Expressive / Subtle / Reduced**), spinnable Now Tracking artwork with quarter-turn haptics, rolling tabular counters, interactive 24h Listening Rhythm scrub tooltip, and phase-locked dock minimization.
- **Widget — OEM-Agnostic, Theme-Synced Home Screen Widgets:** Fluid `CollectoGlanceWidget` (`4×1` to `4×3+` with `Recent` ↔ `Top (7D)` toggle and Play/Pause) and `CollectoStreakWidget` mini-heatmap synced to your theme, AMOLED, and Artwork Aura.
- **Native Play/Pause & Quick-Launch:** Instant Play/Pause controls on Home & Widget plus quick-launch pills in the idle **Nothing Playing** card.

---

## Previous Releases (v3.5.0 — Now, More You.)
- **Appearance Studio:** Full-screen personalization with sticky Live Preview, 4 Vibe Presets (**Midnight Vinyl**, **Botanical Calm**, **Editorial Paper**, **Analog Dusk**), 6 curated accents + Custom Hue + **Artwork Aura** + Material You, 4 Card Surface styles, 3 Corner Roundness options, 4 Typography Personalities, 3 Now Tracking styles, and Home section reordering.
- **52-Week Listening Calendar & Local-First Discover:** Edge-to-edge 52-week heatmap with `3M / 6M / 1Y` quick-jump and day-by-day history, plus local-first Discover recommendations with 30-second audio previews and offline Forgotten Favorites (60+ days).
- **Multi-Day Idle & OEM Reliability:** Live state polling, dropped-callback recovery, self-healing listener rebind, 30-minute `TrackingWatchdogWorker`, HyperOS Autostart shortcut, and Samsung Sleeping Apps guidance.

---

## Previous Releases (v3.0.0)
- **4-Tab Stats (`Tracks` · `Artists` · `Albums` · `Genres`):** Uniform-height Top 5 ranked cards across all four tabs, clickable Stats Albums (`StatsAlbumDetailSheet` with playtime, completion %, Front-to-Back vs. Shuffled status, and Share Album Stats), Period-over-Period deltas & rank arrows, and Drill-Down Discovery Tags.
- **Recently Listened Albums & In-Order Album Keepsake:** Centered horizontal carousel on Home. Listening to an album front-to-back unlocks a 9:16 **Album Complete Keepsake** share poster; in-progress or shuffled listens show a calm **Listening Journey** preview.
- **Trophy Cabinet:** Unlocked frosted matte color-tinted badges including **Album Purist** (strict in-order full-album listen), **Genre Explorer**, **Night Owl**, and **Early Bird**.
- **Collecto Recap:** Anytime 6-slide interactive story highlighting your top music, genres, rhythm, and milestones — exportable as shareable images.
- **Collecto Blend:** Generate and scan `COLLECTO1:` QR codes / deep links to compare music taste compatibility offline with friends.
- **Backup Restore & History Importers:** Import your listening history from **Collecto JSON**, **Last.fm CSV/JSON**, or **Spotify Extended Streaming History JSON** alongside one-tap JSON and WAL-checkpointed SQLite exports.
- **AMOLED Black Theme & Opt-In Weekly Digest:** Four theme modes (**System / Light / Dark / AMOLED**) plus an opt-in Sunday 10:00 AM **Weekly Digest** notification (`WeeklyDigestWorker`).
- **Smart Allowlist Suggestions:** Detects unlisted music players actively playing and offers a one-tap Home banner to start tracking them.

---

## Core Features

### 1. Core Tracking Engine (`NotificationListenerService` + `MediaSessionManager`)
- **Zero-Hack System Integration:** Reads active system media sessions locally via `MediaSessionManager.getActiveSessions()` and `OnActiveSessionsChangedListener` with zero root and zero Accessibility Services.
- **Multi-Session Arbitration:** Attaches per-token `MediaController.Callback` listeners to active players, tracks the focused playing controller, and finalizes previous sessions cleanly on app switches or disconnects.
- **App Allowlist Manager:** Pre-seeded with popular streaming and local music players (YouTube Music, Spotify, Apple Music, TIDAL, Amazon Music, SoundCloud, Deezer, Bandcamp, Poweramp, Musicolet, Oto Music, VLC, Retro Music, Pulsar, Samsung Music, Xiaomi Music, foobar2000). Toggle any installed launchable app on/off in Settings so non-music media (YouTube videos, Reels, browser tabs) is ignored.

### 2. Accurate Play-Session State Machine
Instead of crude "50% played" scrobble heuristics, every play session tracks **true listening time**:
- **Wall-Clock Accumulation & Anti-Inflation Guards:** Uses monotonic `SystemClock.elapsedRealtime()` to accumulate exact milliseconds spent in `STATE_PLAYING`, cross-checked against player telemetry (`lastPositionUpdateTime`, `playbackSpeed`, stall detection, and projected track overrun ceilings) with a 3-minute idle pause timeout.
- **Session Debouncing (~1.5s):** Streaming players emit rapid partial metadata updates during track loading and skipping. New sessions remain pending until 1.5 seconds of continuous playback before promoting to active.
- **Single-Track Loop Detection:** Detects near-end position resets back to `~0 ms` on repeat-one, finalizing the completed play and starting a fresh session.
- **Scrubbing & Seeking Accuracy:** Wall-clock accumulation ensures replaying a favorite chorus or scrubbing backward counts the real seconds listened without false loop splits.
- **Late-Arriving Metadata Patching:** Safely patches late-arriving `DURATION`, `ALBUM`, and artwork URIs into the active session without resetting start time or accumulated duration.

### 3. Metadata Normalization, Ad Filtering & Data Cleaner
- **Noise Stripping & Artist Deduplication:** Cleans common streaming suffixes (`" - Topic"`, `"VEVO"`, `"Official"`, `"(Official Audio)"`, `"(Official Video)"`, `"[Lyrics]"`, `"(Explicit)"`, etc.) while preserving meaningful credits like `(feat. ...)`.
- **`"Artist - Title"` Unpacking & Placeholder Hygiene:** Automatically unpacks combined titles when the artist field is blank or generic (`"Unknown"`, `"YouTube Music"`, `"Recommended for you"`, etc.) while preserving hyphenated names (`"Jay-Z"`, `"Spider-Man"`).
- **Context-Aware Ad Filtering:** Drops streaming audio ads and placeholders (`"Advertisement"`, `"Audio Ad"`, `"Ad · 1 of 2"`, `"Recommended for you"`) while protecting real songs (`"Ad Astra"`, `"Loading"`, `"Up Next"`, `"Advertisement for Myself"`).
- **Standard Studio Album Resolution:** Queries Deezer/iTunes metadata to match the actual album, preferring standard studio releases over Deluxe/Expanded/Remastered editions, and caches genres, track counts, and WebP artwork locally for offline use.
- **Raw Data Preservation & Library Cleaner:** Stores original `raw_title` / `raw_artist` verbatim in SQLite, supporting transactional library cleanup and duplicate merging in Settings without data loss.

### 4. Local-First Storage & Data Ownership
- **Room (SQLite) Database (`music_tracker.db`, Schema v4):** All listening history stays strictly on your device.
- **One-Tap Export & Import (Storage Access Framework):**
  - **Export:** Pretty-printed UTF-8 JSON export or WAL-checkpointed raw `.db` SQLite backup.
  - **Import:** Restore from Collecto JSON or import history from Last.fm (CSV/JSON) and Spotify Extended Streaming History (JSON).

### 5. UI, Widget & Accessibility
- **Home / Dashboard:** Live **Now Tracking** card with a 1 Hz tabular-numeral counter, Today's Summary bento, Smart Allowlist suggestion banner, centered **Recently Listened Albums** carousel, and Recent Listening History.
- **Stats / Insights:** Filterable timeframes (**Today**, **7 Days**, **30 Days**, **All Time**), 4-tab switcher (`Tracks` · `Artists` · `Albums` · `Genres`), 24h Listening Rhythm chart, Period-over-Period deltas, Drill-Down sheets, Trophy Cabinet, Collecto Recap, Blend Card, and Share Card studio (9:16 Story & 4:5 Post with direct Instagram Stories support).
- **Jetpack Glance Home Screen Widget:** Event-driven widget showing live **Now Tracking** playback or your current **#1 Artist & weekly listening time** with zero periodic polling.
- **Accessibility Modes:** Full support for **Reduce Transparency**, **High Contrast**, and **Reduced Motion**, respecting Android system accessibility settings automatically.

---

## Architecture & Tech Stack

### Package Structure (`:app` — `com.musictracker.app`)
```text
app/src/main/java/com/musictracker/app/
├── domain/            # Pure Kotlin (zero android.* imports)
│   ├── clock/         # TrackerClock abstraction for deterministic testing
│   ├── model/         # Immutable playback, stats, insights, digest & export models
│   ├── normalization/ # MusicMetadataNormalizer & AdAndPlaceholderFilter
│   ├── stats/         # ListeningInsightsCalculator (streaks, badges, albums, peak hours)
│   └── tracking/      # PlaySessionStateMachine (wall-clock, debounce, loop, anti-inflation)
├── data/              # Local persistence, artwork cache, importers & export
│   ├── artwork/       # ArtworkCacheManager (WebP), OnlineArtworkFetcher (Deezer/iTunes), ArtworkRepository
│   ├── db/            # Room MusicTrackerDatabase (v4 + MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4), Entities, DAOs
│   ├── export/        # DataExporterImpl (JSON + WAL-checkpointed SQLite SAF export)
│   ├── importer/      # Collecto JSON, Last.fm CSV/JSON, Spotify Extended Streaming History importers
│   ├── preferences/   # Jetpack DataStore (Allowlist, Accessibility, Theme, Artwork, Digest prefs)
│   └── repository/    # ListeningRepositoryImpl (atomic upsert, stats queries, Data Cleaner)
├── tracking/          # Android MediaSession & NotificationListenerService integration
│   ├── MusicNotificationListenerService.kt  # Listener + self-healing rebind + MediaSession fallback
│   ├── ListenerRebindReceiver.kt            # BOOT_COMPLETED & MY_PACKAGE_REPLACED rebind
│   ├── MediaSessionCoordinator.kt
│   └── SystemPermissionHelper.kt            # Notification access, Battery, HyperOS/MIUI Autostart
├── worker/            # WorkManager background jobs
│   ├── TrackingWatchdogWorker.kt            # 30-min listener self-healing watchdog
│   └── WeeklyDigestWorker.kt                # Opt-in Sunday 10:00 AM listening digest
├── widget/            # Jetpack Glance Home Screen Widget (event-driven, zero polling)
├── di/                # Lightweight manual dependency injection (AppContainer)
└── ui/                # Jetpack Compose + Material 3
    ├── theme/         # System / Light / Dark / AMOLED themes, Shapes, Typography, Accessibility
    ├── components/    # Translucent optical surfaces (AGSL on API 33+), nav bar, cards, artwork
    ├── navigation/    # Interactive floating bottom nav bar & directional slide NavHost
    ├── blend/         # Offline COLLECTO1: QR/deep-link taste compatibility Blend cards
    ├── recap/         # 6-slide Collecto Recap story & image renderer
    ├── share/         # ShareCardRenderer & AlbumShareCardRenderer (9:16 & 4:5)
    └── screens/       # home/, stats/, settings/
```

### Room Database Schema (`music_tracker.db`, version 4)
- **`tracks`**: `id` (PK), `dedup_key` (UNIQUE INDEX), `normalized_title`, `normalized_artist` (INDEX), `album`, `duration_ms`, `raw_title`, `raw_artist`, `artwork_uri_or_hash`, `genre`, `album_track_count`, `track_number`
- **`listen_events`**: `id` (PK), `track_id` (FK → `tracks.id` `ON DELETE CASCADE`, INDEX), `source_package`, `started_at_epoch` (INDEX), `ended_at_epoch`, `actual_listened_ms`, `completed_ratio`, `was_skipped`
- **`artist_metadata`**: cached artist genre & portrait metadata
- **`sync_peers`**: paired local-network Collecto PC sync peers & sync cursors

### Tech Stack
| Layer | Technology |
|---|---|
| Language | Kotlin `2.1.21` (Coroutines `1.10.2` + StateFlow / Flow) |
| UI & Graphics | Jetpack Compose (BOM `2025.05.00`), Material 3, Coil, AndroidX Palette KTX `1.0.0`, AGSL `RuntimeShader` (API 33+) |
| Widget & Background | Jetpack Glance AppWidget `1.1.1`, WorkManager |
| Persistence | Room `2.7.1` (SQLite, WAL mode, Schema v4) + Jetpack DataStore `1.1.7` |
| Serialization | `kotlinx.serialization` `1.8.1` |
| Android SDK | `minSdk = 26` (Android 8.0), `compileSdk = 35`, `targetSdk = 35` |
| Testing | JUnit 4, Coroutines Test, Turbine, Robolectric `4.16.1`, Compose UI Test |

---

## Installation & Setup (Windows PC & Android 13+)

- **Windows PC (x64):** Download `collecto-pc-v6.1.0-windows-x64.msi` (or `collecto-pc-v6.1.0-windows-x64-portable.zip`) from the repository's **GitHub Releases** page and run it — existing installs upgrade in place while preserving `%LOCALAPPDATA%\Collecto\collecto.db` and paired devices.
- **Android:** Download the signed release APK (`accurate-music-tracker-v6.1.0.apk`) from the repository's **GitHub Releases** page or build locally from source (`./gradlew :app:assembleDebug`).

### Android 13+ Sideloading Notes
Because Collecto declares `BIND_NOTIFICATION_LISTENER_SERVICE` to read active system media sessions locally without root, Android 13+ applies two extra security gates to sideloaded APKs:

1. **Google Play Protect:**
   - **Recommended — Install via ADB:**
     ```bash
     adb install accurate-music-tracker-v6.1.0.apk
     ```
   - **Alternative:** Temporarily pause **Scan apps with Play Protect** in **Google Play Store → Profile → Play Protect → Settings**, install the APK, and re-enable Play Protect afterward.
2. **Allow Restricted Settings (Android 13+):**
   1. Open **Settings → Apps → Collecto**.
   2. Tap the **⋮ (three-dot menu)** in the top-right corner → **Allow restricted settings**.
   3. Return to Collecto and enable **Notification Access**.
3. **Battery Optimization & Xiaomi HyperOS / MIUI:**
   - In Collecto's **Settings** tab, tap **Exempt App** under **Battery Optimization** (set to **No restrictions**).
   - On **Xiaomi / Redmi / Poco (HyperOS / MIUI)** devices, tap **Open Autostart** under **HyperOS / MIUI Background** in Settings and enable **Background autostart**. If tracking ever shows **Disconnected** in Settings, tap **Reconnect** for a 1-tap reset.

---

## Building & Testing

### Prerequisites
- **JDK 17+** (`JAVA_HOME` configured)
- **Android SDK** with `platforms;android-35` and `build-tools;35.0.0`

### Canonical Commands
```bash
# Build debug & release APKs
./gradlew :app:assembleDebug :app:assembleRelease

# Run targeted unit tests
./gradlew :app:testDebugUnitTest --tests "*ClassName*" --no-daemon

# Run the full automated unit & Robolectric test suite
./gradlew :app:testDebugUnitTest --no-daemon

# Run Android Lint checks
./gradlew :app:lintDebug
```

---

## License

This project is licensed under the MIT License — see the [LICENSE](LICENSE) file for details.

