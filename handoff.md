# Collecto — Conversation Handoff

> **Last updated:** 2026-12-13  
> **Repository:** `MiguelTheGreat/accurate-music-tracker-android` (`main`)  
> **Android App:** Room Schema `3` (`MIGRATION_1_2` + `MIGRATION_2_3`), latest album artwork/refresh fixes on `main` (`2847101`..`fd98ae8`) + LAN thumbnail sync  
> **PC App (`desktop-tauri`):** Pure Rust + Tauri v2 + React (`v5.5.0` stable-ready after challenger-audited tracking, artwork backfill, and UI bugfixes)  
> **Next Milestone:** Tag & publish Collecto PC `v5.5.0` stable release (`.github/workflows/release-desktop.yml`) — see [`implementation.md`](./implementation.md)

---

## 1. Product Identity & Release Pipeline
- **App Name:** Collecto.
- **Application ID:** `com.musictracker.app` (**do not change** — preserves in-place APK upgrades).
- **Architecture:** Local-first, **lightweight** native Android app (Kotlin + Jetpack Compose + Room v3 + DataStore + WorkManager + Glance widget), tracking listening via `NotificationListenerService` + `MediaSessionManager` with zero root, zero Accessibility Service, and zero modification of other apps.
- **Persistent Release Signing:** Configured via GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS = musictracker`, `KEY_PASSWORD`) and `versionCode = git rev-list --count HEAD`.
- **Release Workflow:** Publishing any GitHub Release (`gh release create <tag> --target main --notes-file - <<'EOF' ... EOF`) triggers `.github/workflows/release-apk.yml`, which builds and attaches `accurate-music-tracker-<tag>.apk` (~3–4 min).
  - Always use single-quoted heredoc `<<'EOF'` for release notes so Markdown backticks aren't evaluated by bash.
  - Note: `gh release upload` from the VM returns HTTP 401 against `uploads.github.com`, so always let the GitHub Actions workflow attach APKs.

---

## 2. User Workflow, Output, Testing & Push Cadence (Standing Rules)
Follow these preferences strictly in every session:

### A. Feature Delivery Cadence
1. **Plan & interview first** when the user uses `/plan` or `/grill-me`.
2. **Build features in parallel** on disjoint file sets so we don't lose time.
3. **Wire everything together** and verify compilation + targeted tests.
4. **Run the mandatory Pre-Push Performance Checker (Section 2.C-bis below)** before every push/release — **performance is key** for a lightweight always-on tracker.
5. **Publish a pre-release FIRST** (skip pre-release reviewer waves so the user can test on-device quickly).
6. **Harden after pre-release** with parallel **Challenger** agents + on-device user feedback fixes.
7. **Publish the stable release** with a detailed changelog covering all new features from the prior major/minor release.

### B. When to Test
- **Targeted unit tests only:** Always run targeted tests (`./gradlew :app:testDebugUnitTest --tests "*ClassName*" --no-daemon`). **Do not** run the full ~265-test suite unless explicitly requested — it wastes time and tokens.
- **Small UI tweaks:** Skip unit tests and compile-check with `./gradlew :app:compileDebugKotlin --no-daemon`.
- **Major UI / layout / interaction changes:** Run targeted UI tests (`HomeScreenTest`, `StatsScreenTest`, `LiquidGlassPrimitivesRegressionTest`).
- **Keep tests lean:** Do not add bloated E2E or UI test suites; keep tests focused on tracking accuracy, importers, migrations, widgets, and domain logic.

### C. When to Commit & Push
- **Commit and push to `origin/main`** after every verified milestone or fix batch.
- **Never commit** `.agents/`, `.kotlin/`, or `PROJECT.md`.

### C-bis. Mandatory Pre-Push Performance Checker (Performance Is Key)
Collecto must stay **ultra-lightweight, snappy, and 60fps** on all Android devices. Before **every** push or preview release, audit your diff against this checklist:
1. **Zero Room-Invalidation → Flow → DB-Write Loops:** Any background sync/enrichment triggered from a Room `Flow.onEach` MUST have a per-session attempted guard (`ConcurrentHashMap.newKeySet()`), skip no-op SQL `UPDATE`s (check if values actually changed before writing), and serialize/throttle network+DB writes (`Semaphore(1)`).
2. **Zero Main-Thread I/O or Heavy Work:** All SQLite, file, bitmap decoding, JSON parsing, and HTTP calls must run on `Dispatchers.IO` / `Dispatchers.Default`.
3. **Zero Unbounded Recomposition or Coroutine Storms:** Use `distinctUntilChanged()` on derived Flows, avoid launching `N` parallel network/DB coroutines on every UI emission, and keep `LazyColumn`/`LazyRow` item keys stable with zero heavy allocations inside `@Composable` bodies.
4. **Minimal Memory & Battery Footprint:** Downscale bitmaps (especially for widgets/notifications), keep all tracking and widget updates strictly event-driven (zero polling loops), and clean up coroutines/listeners promptly.

### D. Design, Animation & Branding Standards (What the User Wants to See)
- **Zero "Liquid Glass" branding:** Omit `"Liquid Glass"` terminology from all user-facing UI strings, settings, share cards, recap slides, and release notes (keep the optical/frosted-glass design system purely under the hood).
- **Unified circular action buttons:** Always use [`SheetCircleIconButton`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/app/src/main/java/com/musictracker/app/ui/components/content/SheetCircleIconButton.kt) (`34.dp` bordered circle) for every Close (`X`), Refresh, Reset, and Back icon across sheets and overlays.
- **Animation lane — Expressive yet Calm & Non-Intrusive:**
  - Crisp `0.98f` spring press-in (`Modifier.liquidBounce(pressed, shape = ...)`) clipped strictly to the card/pill `Shape` — **never** unclipped square press highlights.
  - Smooth 60fps native scrolling with **zero** jarring scroll-triggered pop-ins, staggered `LazyColumn` jitter, or progress-ring resets.
  - Intentional, silky state transitions (tab switches, screen navigation, sheet open/close, counters, live playback indicators) that always respect `Reduced Motion`.
- **Layout discipline:**
  - Uniform card height and spacing across all 4 Stats pager tabs (`RANKED_CARD_MIN_HEIGHT = 448.dp`) so `ListeningRhythmCard` never shifts vertically when swiping.
  - Fixed uniform height on horizontal carousels (`RecentAlbumCard = 242.dp`) and `Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)`.
  - Equal-width 2×2 / 3-column grids inside Settings / Studio so option buttons never clip horizontally.
  - **No Gemini image generation:** All icons and drawables remain pure vector XML / Compose Canvas.

---

## 3. Current Architecture & Shipped Features (through `v3.5.0`)
- **Database `v2` & Metadata Cache:** `tracks.genre`, `tracks.album_track_count`, `tracks.track_number`, `artist_metadata`, `MIGRATION_1_2`, and `OnlineArtworkFetcher` preferring standard studio releases over Deluxe/Expanded/Remastered editions.
- **Appearance Studio (`v3.5.0`):** Full-screen route (`appearance_studio` in `MusicTrackerNavHost`, smooth slide+fade transition, hides bottom dock) launched from Section 1 of Settings. Sticky Live Preview, 4 Vibe Presets (**Midnight Vinyl**, **Botanical Calm**, **Editorial Paper**, **Analog Dusk**), 6 curated accents + Custom Hue + **Artwork Aura** (downsampled Palette tint from active track) + Material You, WCAG linearized `onProminent` contrast, 4 Card Surface styles (`Frosted`, `Soft Matte`, `Tinted Outline`, `Pure Minimal`), 3 Corner Roundness options, 4 elegant Typography Personalities (`Soft Rounded`, `Modern Sans`, `Editorial Serif`, `Liner Notes`), 3 live **Now Tracking** styles (`Classic`, `Artwork Focus`, `Minimal Pill`), and Home Layout reordering/visibility.
- **Home Screen:** Optically centered **Discover** pill (opens `RecommendationsSheet` with online Taste Picks + 30s `MediaPlayer` previews + offline 60-day Forgotten Favorites), halo-free 3-style **Now Tracking** card, calm **Tracking Paused by System → Reconnect** banner (2s grace period), Today's Summary bento, Smart Allowlist banner, centered **Recently Listened Albums** carousel, and Recent Listening history.
- **Stats Screen:** 4-tab switcher (`Tracks` · `Artists` · `Albums` · `Genres`), **52-Week Listening Calendar Heatmap** (`ActivityCalendarSheet` with edge-to-edge `LazyRow`, `3M/6M/1Y` quick-jump, auto-selected latest active day, anti-accidental-dismiss scroll guard), 24h Listening Rhythm chart, Period-over-Period deltas, Drill-Down sheets, Trophy Cabinet, Collecto Recap, Blend Card (`COLLECTO1:`), and Share Cards.
- **Tracking Reliability (`v3.0.1` + `v3.5.0`):** Live fast-path `currentPlaybackState`/`currentMetadata` polling + dropped-callback re-registration in `MediaSessionCoordinator`, permission-gated + cooldown-guarded `requestRebind()`, `try/finally` `forceRebind()` on background `HandlerThread`, `ListenerRebindReceiver` (`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`), 30-minute `TrackingWatchdogWorker`, HyperOS Autostart shortcut, Xiaomi Music allowlist, and Samsung Sleeping Apps guidance.

---

## 4. Known Platform Quirks Already Solved (Do Not Regress)
1. **Samsung One UI `FLAG_BLUR_BEHIND`:** Ignored on `ModalBottomSheet` dialogs — solved by feeding `LocalLiquidGlassSheetBackdrop` into `LiquidGlassSheet`.
2. **Samsung Camera QR Scanner:** Requires `<data android:scheme="collecto1" />` and `<data android:scheme="COLLECTO1" />` with `ACTION_VIEW` + `DEFAULT` + `BROWSABLE` in `AndroidManifest.xml`.
3. **HWUI Translucent Shadow / Dark-Mode Halo Artifact:** Keep `.shadow()` strictly light-mode-only (`if (!colors.isDark && !isNestedGlass)`) in `LiquidGlassSurface`, and keep `NowTrackingGlassCard` a single cleanly clipped hero container.
4. **Resting Lens Distortion:** Only engage `liquidLensContent` while pressing/dragging (`glow >= 0.02f || travelDelta >= 0.015f`).
5. **ModalBottomSheet Scroll-Up Accidental Dismiss:** Attach an anti-dismiss `NestedScrollConnection` (consuming `available.y > 0f` in `onPostScroll`/`onPostFling`) to `LazyColumn` inside tall bottom sheets.
6. **LiquidGlassSheet Edge-to-Edge Carousels:** Pass `contentPadding = PaddingValues(horizontal = 0.dp, vertical = 16.dp)` to `LiquidGlassSheet` when rendering full-bleed `LazyRow` content inside a sheet.
7. **Maven Central HTTP 429 in VM:** Google Maven Central mirror configured in `settings.gradle.kts`.
8. **Album Key Normalization:** Always use `ListeningInsightsCalculator.albumKey(artist, album)`.
9. **Stale Intent on Config Change:** Guard `handleIncomingIntent(intent)` in `MainActivity.onCreate` with `if (savedInstanceState == null)`.
10. **OEM Idle Freeze / Unbind (Samsung & HyperOS):** Never trust stale `cachedState` on `hasIdenticalTokenOrder` fast-path; always poll live state and re-register dropped callbacks, and keep `MusicNotificationListenerService` rebind/fallback off the main thread.

---

## 5. Recent Progress (2026-12-08 → 2026-12-13)

### A. Collecto PC (`desktop-tauri`, `v5.5.0` Stable-Ready)
All fixes below were audited by two independent Challenger agents and verified (`cargo test`: 71/71, `npm run build`: 0 errors, `node desktop-tauri/tests-e2e/run-e2e.mjs`: 37/37):
- **Instant Detection & Tick Starvation (`lib.rs`, `session_engine.rs`):** Wall-clock 1-second tick deadline in `lib.rs` emits `tracking://state-changed`, refreshes tray tooltip, and republishes Android Live Presence whenever `on_tick()` transitions state (e.g., `DETECTING → PLAYING` after 1.5s debounce, or overrun/idle-pause).
- **Unified Live Timer (`session_engine.rs`, `ipc.rs`, `App.tsx`, `HomeScreen.tsx`, `FloatingMiniDeck.tsx`, `AmbientStageOverlay.tsx`):** Added `NowTrackingState.effective_listened_ms` (clamped to `duration_ms`), wired it into `cmd_get_tracking_snapshot()` and `publish_live_presence()`, and lifted a single shared 1s `livePositionMs` ticker into `App.tsx`.
- **Lifecycle & Multi-Session Safety (`controller.rs`, `tray.rs`, `lib.rs`):** Paused/stopped background apps can no longer hijack an actively playing session; **Resume Tracking** immediately re-attaches to any playing session; tray **Quit** and clean app exit flush active sessions to SQLite.
- **Browser Tracking & Firefox/Zen Naming (`browser_guard.rs`, `win_browser_site.rs`, `controller.rs`, `ipc.rs`):** Enforced `browser_tracking_enabled` toggle, fixed `BrowserSitePickerModal` save race, prioritized title matches over artist-only tab matches, persisted friendly site names (e.g., `"YouTube Music"`) for new browser listens, and mapped legacy Gecko hex AUMIDs (`E7CF176E110C211B`) to `"Firefox / Zen"`.
- **Phone-Synced Cover Art Backfill (`artwork.rs`, `database.rs`, `lib.rs`, `ipc.rs`):** Added background iTunes Search API artwork backfill worker (strict artist matching, 300×300 cached locally in `artwork_cache_dir`, sibling-album propagation, most-recently-played first) on PC startup and after LAN sync; fixed `AlbumSummaryDto` and `RankedStatItemDto` to pass `artwork_cache_dir`.
- **SMTC Background Performance (`win_smtc.rs`):** Removed duplicate `TryGetMediaPropertiesAsync()` calls and cached resolved thumbnails per `(session_id, title, artist, album)`.
- **Home, Archive, Stats & Inspector Fixes:** Fixed Home `"summary"` vs `"kpis"` shelf ID mismatch, wired Archive to server-side `deviceFilter` + `isLocalDevice` + `availableSources`, fixed Stats 52-week heatmap to use local-timezone `formatLocalDateIso()` and consistent `plays_delta_pct`, and wired `ContextualInspector` to Rust's `completionPct` / `frontToBackCompleted`.

### B. Collecto Android (`app/`)
- **Album Cover Art & Refresh Fixes (`2847101`, `f3527d2`, `fef48e6`, `fd98ae8`):** User shipped strict artist matching for album artwork, cover-art refresh inside **"Refresh cover & track info"** (now also shown on completed albums in `AlbumCompleteKeepsakeContent` with `String` feedback state), and overwriting the album cover cache key on `forceRefresh`.
- **LAN Sync Thumbnail Attachment (`AndroidDesktopSyncManager.kt`):** Outbound `syncPeer()` now attaches cached `<= 32 KB` JPEG thumbnails (`artworkThumbnailBase64`, deduplicated per `dedupKey`, capped at 40 per sync batch) from `ArtworkCacheManager` so phone-to-PC sync also carries cover art offline.

