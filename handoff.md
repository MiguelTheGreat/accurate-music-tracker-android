# Collecto — Conversation Handoff

> **Last updated:** 2026-12-16  
> **Repository:** `MiguelTheGreat/accurate-music-tracker-android` (`main`, **Collecto `v6.0.0` stable — "Your Friends and You"**)  
> **Android App:** `v6.0.0` ("Your Friends and You"), Room Schema `4` (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`), signed APK attached via `.github/workflows/release-apk.yml`  
> **PC App (`desktop-tauri`):** Pure Rust + Tauri v2 + React (`v6.0.0` MSI `6.0.<commit_count>` + portable ZIP attached via `.github/workflows/release-desktop.yml`)  
> **Status:** `v6.0.0` stable shipped across Android & Windows PC after Wave 1 (`v6.0.0-pre.5`) + Wave 2 verification (targeted Android & PC Rust test sweeps, Challenger + Pre-Push Performance audit, `README.md` update).

---

## 1. Product Identity & Release Pipeline
- **App Name:** Collecto.
- **Application ID:** `com.musictracker.app` (**do not change** — preserves in-place APK upgrades).
- **Architecture:** Local-first, **lightweight** native Android app (Kotlin + Jetpack Compose + Room v4 + DataStore + WorkManager + Glance widget), tracking listening via `NotificationListenerService` + `MediaSessionManager` with zero root, zero Accessibility Service, and zero modification of other apps.
- **Persistent Release Signing:** Configured via GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS = musictracker`, `KEY_PASSWORD`) and `versionCode = git rev-list --count HEAD`.
- **Release Workflow:** Publishing any GitHub Release (`gh release create <tag> --target main --notes-file - <<'EOF' ... EOF`) triggers `.github/workflows/release-apk.yml`, which builds and attaches `accurate-music-tracker-<tag>.apk` (~3–4 min).
  - To replace an existing pre-release APK without cutting a new tag: force-move the tag (`git tag -f <tag> && git push origin -f refs/tags/<tag>`) and trigger `gh workflow run release-apk.yml -f tag=<tag>`.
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
- **Zero "Liquid Glass" branding:** Omit `"Liquid Glass"` / `"Prism Glass"` terminology from all user-facing UI strings, settings, share cards, Collectozine, and release notes (keep the optical/frosted-glass design system purely under the hood).
- **Unlisted Easter Eggs (STRICT):** NEVER mention any Easter eggs (tactile gestures, Liner Notes pressing sheet, secret artist/habit trophies, or the secret `Test Pressing` theme) in patch notes, GitHub Releases, or `README.md`.
- **v6.0.0 Tagline:** *"Your Friends and You"*.
- **Unified circular action buttons:** Always use [`SheetCircleIconButton`](app/src/main/java/com/musictracker/app/ui/components/content/SheetCircleIconButton.kt) (`34.dp` bordered circle) for every Close (`X`), Refresh, Reset, and Back icon across sheets and overlays.
- **Animation lane — Expressive yet Calm & Non-Intrusive:**
  - Crisp `0.98f` spring press-in (`Modifier.liquidBounce(pressed, shape = ...)`) clipped strictly to the card/pill `Shape` — **never** unclipped square press highlights.
  - Smooth 60fps native scrolling with **zero** jarring scroll-triggered pop-ins, staggered `LazyColumn` jitter, or progress-ring resets.
  - Intentional, silky state transitions (tab switches, screen navigation, sheet open/close, counters, live playback indicators) that always respect `Reduced Motion`.
- **Layout discipline:**
  - Uniform card height and spacing across all 4 Stats pager tabs (`RANKED_CARD_MIN_HEIGHT = 448.dp`) so cards never shift vertically when swiping.
  - Fixed uniform height on horizontal carousels (`RecentAlbumCard = 242.dp`) and `Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)`.
  - Equal-width 2×2 / 3-column grids inside Settings / Studio so option buttons never clip horizontally.
  - **No Gemini image generation:** All icons and drawables remain pure vector XML / Compose Canvas.
  - **Typography in Collectozine:** Default app Sans-Serif (elegant, zero monospace).

---

## 3. Core Architecture & Baseline Features (through `v5.5.0`)
- **Database `v4` & Metadata Cache:** `tracks.genre`, `tracks.album_track_count`, `tracks.track_number`, `tracks.album_artist`, `artist_metadata`, verified `MIGRATION_1_2` / `MIGRATION_2_3` / `MIGRATION_3_4`, and `OnlineArtworkFetcher` preferring standard studio releases over Deluxe/Expanded/Remastered editions.
- **Appearance Studio:** Full-screen route (`appearance_studio`) with Sticky Live Preview, 4 Vibe Presets, 6 accents + Custom Hue + Artwork Aura + Material You, WCAG `onProminent`, 4 Card Surface styles, 3 Corner Roundness options, 4 Typography Personalities, 3 Now Tracking styles, and Home Layout ordering.
- **Tracking Reliability:** Live fast-path `currentPlaybackState`/`currentMetadata` polling + dropped-callback re-registration in `MediaSessionCoordinator`, permission-gated + cooldown-guarded `requestRebind()`, `try/finally` `forceRebind()` on background `HandlerThread`, `ListenerRebindReceiver`, 30-minute `TrackingWatchdogWorker`, HyperOS/Samsung OEM hardening.
- **LAN Sync & Collecto PC (`v5.5.0`):** Pure Rust + Tauri v2 PC app, encrypted Android ↔ PC LAN sync (`AES-256-GCM + HMAC-SHA256`), QR pairing (`collecto1://sync`), mDNS discovery, `WS /sync/live`, and offline `<= 32 KB` JPEG thumbnail sync (`AndroidDesktopSyncManager`).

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

## 5. Shipped in Collecto `v6.0.0-pre.1` → `v6.0.0-pre.4` (`8d05af5`..`8ca5748`)

### A. Phone Widget Pause Fix (`8d05af5`)
- **Files:** `MediaSessionCoordinator.kt`, `CollectoWidgetState.kt`, `CollectoGlanceWidget.kt`, `ic_widget_play.xml`, `CollectoWidgetStateTest.kt`.
- **Behavior:** Pausing playback keeps the track in `CollectoWidgetState.NowTracking(isPlaying = false)` with a `PAUSED` badge and a Play resume icon button (`togglePlayPause()` can now resume a paused attached controller) until the player's media session actually closes or transitions out of `PAUSED`/`BUFFERING`/`CONNECTING`.

### B. 18-Archetype Listening Personality Engine, DNA & Unlisted Secrets (`dbdea8b`, `df365a2`, `154b6ad`)
- **Files:** `ListeningPersonalityEngine.kt`, `ListeningDnaCalculator.kt`, `SecretTrophyEvaluator.kt`, `ListeningInsights.kt`, `SocialAndSecretsPreferencesStore.kt`, `TrophyCabinetSheet.kt`, `CollectoTimeSurprise.kt`, `LinerNotesSheet.kt`, `SettingsScreen.kt`, `ListeningPersonalityAndSecretsTest.kt`.
- **Behavior:** Replaces the old `Crate Digger`-dominated cascade with 18 scored archetypes across rhythm, loyalty, exploration, album depth, skip restraint, and genre spread. Adds Listening DNA (5 axes) + Deep Analytics (14-Day Activity Sparkline, Weekly Cadence).
- **Unlisted Easter Eggs (DO NOT document in patch notes/README):**
  - Artist/habit secret trophies in `SecretTrophyEvaluator.kt` (incl. BCNR, Geese, Cameron Winter, GY!BE, plus habit badges).
  - Tactile gestures: 7 spins / Liner Notes Pressing Sheet (`LinerNotesSheet.kt`), `CollectoTimeSurprise.kt`, Settings version tap secrets, and the unlockable 5th Share Card theme (`Test Pressing`).

### C. Share Card Studio Overhaul, Focused Spotlight & Blend v2 (`f6b0bf1`, `332f4b8`, `8b3ce32`, `a0c34a7`)
- **Files:** `ShareCardModels.kt`, `ShareCardRenderer.kt`, `ShareCardSheet.kt`, `templates/ShareCardCanvasUtils.kt`, `RisographCardRenderer.kt`, `ReceiptCardRenderer.kt`, `VinylCardRenderer.kt`, `GalleryCardRenderer.kt`, `TestPressingCardRenderer.kt`, `BlendModels.kt`, `BlendCalculator.kt`, `BlendCardRenderer.kt`, `BlendSheet.kt`.
- **Behavior:**
  - 4 (+1 secret `Test Pressing`) non-neon print/object templates across 5 modes (`Summary`, `Top Artist`, `Top Music`, `Album Collage 2×2/3×3`, `Listening DNA`) and 3 aspect ratios (`9:16`, `4:5`, `1:1`).
  - Decluttered Share Studio: primary sheet shows preview + template strip + **Options** pill opening a separate Card Options sub-sheet (mode, aspect ratio, collage grid, privacy/handle toggles).
  - `TOP_ALBUMS_LIMIT = 9` in `StatsViewModel.kt` so 3×3 Collage fills all 9 slots.
  - Polished Receipt template: time played (`TIME`) instead of rank, artist on muted smaller second line under song title, `TOTAL LISTENED` summary, and `VERIFIED` moved cleanly to footer.
  - **Focused Artist & Track Spotlight (`a0c34a7`):** Clicking Share inside a Track or Artist detail sheet launches a focused Spotlight Share Studio (locks to that artist/track, hides irrelevant global mode chips, still allows template/aspect/options customization) rendered in `Risograph`, `Receipt`, `Vinyl`, and `Gallery`.
  - **Blend v2:** Backward-compatible `COLLECTO1:` codes with enriched persona/genre/rhythm breakdown and updated `BlendCardRenderer`.

### D. Native Live Kinetic Edge-to-Edge `Collectozine` (`fa9f57b`, `332f4b8`, `8b3ce32`)
- **Files:** `RecapModels.kt`, `RecapCalculator.kt`, `RecapScreen.kt`, `RecapSlideRenderer.kt`, `RecapCalculatorTest.kt`.
- **Behavior:** 7-slide edge-to-edge Risograph Zine Recap with tap-left/right navigation + swipe gestures, lively animated transitions between slides, elegant default Sans-Serif typography (zero monospace), and redesigned Back Cover (Total Time Listened + Peak Rhythm directly below, Top 5 Songs & Top 5 Artists, Top Album & Persona side-by-side).

### E. Decluttered Stats Screen + Full-Screen `Listening Lab` (`332f4b8`, `8b3ce32`, `a0c34a7`)
- **Files:** `StatsScreen.kt`, `ListeningLabScreen.kt`, `ListeningDnaCard.kt`, `DeepAnalyticsCards.kt`, `MusicTrackerNavHost.kt`.
- **Behavior:**
  - Main Stats screen keeps core stats (timeframe switcher, listening summary, top tracks/artists/albums/genres, trophies) plus an optical glass `"Listening Lab"` capsule button (no arrow) before Trophies.
  - Collision-free navigation transition between Stats and `ListeningLabScreen`, with `ScrollEdgeContainer` top/bottom gradients.
  - Canvas-optimized `ListeningDnaCard` & `ActivitySparklineCard` + deferred `socialPrefs` collection for snappy 60fps transitions.
  - Restored haptics (`POP` on 14-Day Activity, `TICK` on Weekly Cadence), rounded press clipping on 14-Day Activity (no `Calendar →`), and Weekly Cadence hidden on `Today`.

### F. Album Keepsake Single/EP Track Rescue (`8ca5748` — Hot-patched into `v6.0.0-pre.4`)
- **Files:** `TrackDao.kt`, `ArtworkRepository.kt`.
- **Context:** User finished *The New Sound* by Geordie Greep in sequential order (all 11 tracks in Listening History), but the album sheet showed `10/11 Tracks Heard` and `Track info updated (10/10 matched)` because 1 track had stayed on a stale single/EP album name (due to `artist::title` dedup).
- **Fix shipped:**
  - `TrackDao.patchPlaybackMetadata` now also promotes existing albums ending in `- single`, `(single)`, `- ep`, or `(ep)` to the full album on playback.
  - Added `TrackDao.findByArtistLike` and optional `album: String?` on `TrackDao.applyAlbumSyncMetadata`.
  - `ArtworkRepository.syncAlbumTracklist` now rescues unmatched tracks from the same artist when `matchedTrackNumbers.size < tracklist.trackCount`, re-associating them with the canonical album so tapping **Refresh track info** repairs existing history retroactively.

---

## 6. Pending Verification, Possible Bugs & Open Issues (Must Clear Before `v6.0.0` Stable)

### 1. [HIGH] Verify *The New Sound* Keepsake Rescue On-Device + Tighten Over-Rescue Guardrail (`ArtworkRepository.kt`)
- **On-device check needed:** User needs to install the rebuilt `v6.0.0-pre.4` APK (CI run `49118465443`), open *The New Sound*, and tap **Refresh track info** to confirm it jumps from `10/11` to `11/11` and unlocks the Keepsake.
- **Bug risk — Over-rescue on `forceRefresh`:** In `ArtworkRepository.kt` (around line 342):
  ```kotlin
  val canRescue = forceRefresh || isSingleOrBlankAlbum(candidate)
  ```
  When `forceRefresh == true`, this can pull a track from a **different real multi-track studio/live album** by the same artist if it shares a title or 4+ character prefix (e.g., a live version, acoustic version, or anthology track with `albumTrackCount > 1`), corrupting that other album's tracklist!
  - **Recommended fix:** Only allow rescue if `isSingleOrBlankAlbum(candidate)` OR `candidate.albumTrackCount == null || candidate.albumTrackCount <= 1` OR `candidate.album` is a deluxe/edition variant of `cleanAlbum` (e.g. starts with `cleanAlbum` case-insensitively) — never steal a track from an unrelated multi-track album (`albumTrackCount >= 2`).
- **Fallback diagnostic if *The New Sound* is STILL stuck on-device:**
  1. Check if `11/11 matched` succeeded, yet Keepsake still didn't unlock → then one of the 11 plays in `listen_events` had `was_skipped = 1` (which `findCompletedAlbumsInOrder` excludes) or exceeded the 48h window.
  2. Check if it STILL says `10/10 matched` → then the 11th track's `normalized_artist` didn't match `LIKE '%geordie greep%'` (e.g., featuring artist listed without primary artist, or punctuation/spacing mismatch) OR its title didn't match iTunes/Deezer tracklist entry (e.g. `Motorbike (feat. Seth Evans)` vs `Motorbike`).
- **Missing regression tests:** The two unit tests planned in `album_keepsake_fix_plan.md` were NOT added to `AlbumKeepsakeSyncAndFinalizationTest.kt` yet (only the existing tests were run). Add tests covering:
  1. `syncAlbumTracklist` rescuing a `"Holy, Holy - Single"` track into `"The New Sound"` and unlocking `findCompletedAlbumsInOrder`.
  2. `syncAlbumTracklist(forceRefresh = true)` NOT stealing a track from an unrelated multi-track album.
  3. `TrackDao.patchPlaybackMetadata` promoting `"- Single"` / `"- EP"` to full album on playback.

### 2. [HIGH] `TestPressingCardRenderer` Does Not Support Focused Artist / Track Spotlight
- **File:** `app/src/main/java/com/musictracker/app/ui/share/templates/TestPressingCardRenderer.kt` (lines 72–99).
- **Bug:** Commit `a0c34a7` updated `Risograph`, `Receipt`, `Vinyl`, and `Gallery` to render `data.featuredArtist` and `data.featuredTrack` when opened from a Track or Artist detail sheet, **but missed `TestPressingCardRenderer`**.
- **Impact:** If a user unlocks the secret Test Pressing theme and switches to it while sharing a specific Track or Artist, it ignores `featuredTrack`/`featuredArtist` and renders global summary/top-tracks instead.
- **Fix:** Update `TestPressingCardRenderer.draw()` to render focused spotlight cards when `data.featuredTrack != null` or `data.featuredArtist != null` (matching the other 4 renderers' spotlight info).

### 3. [MEDIUM] Phone Widget Pause State — OEM Stale Session & Resume Edge Cases (`MediaSessionCoordinator.kt`)
- **Files:** `MediaSessionCoordinator.kt` (`currentWidgetNowTrackingLocked`, `togglePlayPause`), `CollectoGlanceWidget.kt`.
- **Verify on-device:**
  - Pausing keeps the widget showing the paused track + `PAUSED` badge + Play icon (no revert to weekly stats).
  - Tapping the Play button on the widget actually resumes playback on Spotify / YouTube Music / Apple Music (even after `PlaySessionEngine` clears `nowTracking` following pause idle timeout).
  - Swiping away the player / stopping playback cleanly returns the widget to the stat view.
- **Watch out for:** Some players (especially Spotify / YT Music on Samsung & HyperOS) leave a dead `PAUSED` `MediaController` registered in `MediaSessionManager` for hours after the user stops listening. If the widget stays stuck on a stale paused track indefinitely, add a pause-staleness timeout (e.g. revert to stats if paused > X hours, or verify `controller.playbackState` live rather than trusting `cachedState`).

### 4. [MEDIUM] Collectozine Export PNG vs Live View Parity (`RecapSlideRenderer.kt`)
- **File:** `app/src/main/java/com/musictracker/app/ui/recap/RecapSlideRenderer.kt` (line 73).
- **Observation:** Live `RecapScreen.kt` is now edge-to-edge frameless and kinetic, whereas exported PNGs in `RecapSlideRenderer.kt` still draw an inner rectangular border (`RectF(64f, 198f, WIDTH_PX - 64f, HEIGHT_PX - 178f)`). Verify on-device whether shared Collectozine images look clean or should match the frameless live layout; also verify slide-to-slide animations and tap-left/right zones don't swallow share/close button taps.

### 5. [MEDIUM] Coordinator & Domain Test Sweep (Deferred by User Request)
- User explicitly asked earlier: *"for the coordinator tests. do it after you finish adding features."*
- Before cutting `v6.0.0` stable, run the targeted test sweep:
  ```bash
  ./gradlew :app:testDebugUnitTest \
    --tests "*MediaSessionCoordinatorTest*" \
    --tests "*CollectoWidgetStateTest*" \
    --tests "*ListeningPersonalityAndSecretsTest*" \
    --tests "*AlbumKeepsakeSyncAndFinalizationTest*" \
    --tests "*ListeningInsightsCalculatorTest*" \
    --tests "*ShareCardRendererTest*" \
    --tests "*RecapCalculatorTest*" \
    --tests "*StatsScreenTest*" \
    --no-daemon
  ```

### 6. [LOW] Minor Cleanup & Pre-Stable Release Tasks
- **Compiler warning:** `ActivityCalendarSheet.kt:547` (`Condition is always 'true'` on `if (hasDayActivity && dayTotal != null)` — simplify or clean up).
- **Challenger + Pre-Push Performance Audit:** Run parallel Challenger review agents across `89d0dd2..HEAD` (per Standing Rule 2.A.6 & Section 2.C-bis) before tagging `v6.0.0` stable.
- **`README.md` Update:** Currently still on `v5.5.0`. Update for **Collecto `v6.0.0` — Your Friends and You** (STRICTLY zero mention of Easter eggs and zero `"Liquid Glass"` branding).
- **PC vs Android Release Coordination:** Commit `08525df` (PC stale browser SMTC thumbnails & iTunes artist matching) is on `main` since `v5.5.0`. Note that publishing a `v6.0.0` tag triggers both `release-apk.yml` and `release-desktop.yml` if both listen to `release: published` — double-check `.github/workflows/release-desktop.yml` before publishing `v6.0.0` so PC version numbers (`Cargo.toml` / `tauri.conf.json`) aren't mismatched or unexpectedly built!

---

## 7. Quick Reference — Key Files for `v6.0.0`
- **Personality / DNA / Secrets (Domain):** `shared/domain/src/main/kotlin/com/musictracker/app/domain/stats/` (`ListeningPersonalityEngine.kt`, `ListeningDnaCalculator.kt`, `SecretTrophyEvaluator.kt`, `ListeningInsightsCalculator.kt`)
- **Stats & Listening Lab:** `app/src/main/java/com/musictracker/app/ui/screens/stats/` (`StatsScreen.kt`, `ListeningLabScreen.kt`, `ListeningDnaCard.kt`, `DeepAnalyticsCards.kt`, `TrophyCabinetSheet.kt`, `ActivityCalendarSheet.kt`)
- **Share Studio & Templates:** `app/src/main/java/com/musictracker/app/ui/share/` (`ShareCardSheet.kt`, `ShareCardRenderer.kt`, `ShareCardModels.kt`, `templates/*.kt`)
- **Collectozine (Recap):** `app/src/main/java/com/musictracker/app/ui/recap/` (`RecapScreen.kt`, `RecapSlideRenderer.kt`, `RecapCalculator.kt`, `RecapModels.kt`)
- **Blend v2:** `app/src/main/java/com/musictracker/app/ui/blend/` (`BlendSheet.kt`, `BlendCardRenderer.kt`, `BlendCalculator.kt`, `BlendModels.kt`)
- **Widget Pause Fix:** `MediaSessionCoordinator.kt`, `CollectoWidgetState.kt`, `CollectoGlanceWidget.kt`
- **Album Keepsake Rescue:** `TrackDao.kt`, `ArtworkRepository.kt`, `AlbumShareSheet.kt`

---

## 8. Future Roadmap Reference (Post-`v6.0.0`)
See [`COLLECTO_ROADMAP_BLUEPRINT.md`](COLLECTO_ROADMAP_BLUEPRINT.md) for the full approved **Two-Track Roadmap**:
- **Track 1 (`v6.1`–`v6.4`, Schema `v4` Locked — Zero DB Migrations):** Low-effort, independently shippable evergreen drops covering **Housekeeping & Repo Hygiene** (`v6.1`: retire legacy `:desktop` & `native/win-smtc`, align PC/Android versions, clean stale root docs/`README.md`, Android 16 readiness), **Safety & Updates** (`v6.2`: scheduled local/SAF auto-backups, GitHub Releases update checker, Obtainium/`winget`, Tailscale/LAN resilience), **Library Control & Importers** (`v6.3`: edit/merge/delete plays with lightweight preference tombstones, Apple Music & YouTube Music Takeout importers), and **Selective PC Catch-Up** (`v6.4`: PC Listening Lab + DNA, Keepsakes Vault, Last.fm/Spotify/Apple/YT importers).
- **Track 2 (`v7.0+`, Parked Vision — Unified Schema `v5`):** Parked north-star blueprint for the next major wave (`MIGRATION_4_5` + Sync Protocol `v2`): **Music Journal & Collector's Shelves**, **MusicBrainz/Discogs Deep Metadata**, **Collecto Everywhere & Sync Evolution** (Linux MPRIS2 + macOS, bidirectional theme/keepsake sync, optional user-owned encrypted Drive/WebDAV snapshot & Last.fm/ListenBrainz bridge), and **Expanded Offline Social** (Group Blends, shareable shelves, End-of-Year Collectozine).

