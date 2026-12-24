# Collecto — Conversation Handoff

> **Last updated:** 2026-12-24  
> **Repository:** `MiguelTheGreat/accurate-music-tracker-android` (`main` at `ec49ed8`, **Collecto `v6.1.0-pre.9` published**)  
> **Android App:** `v6.1.0` (`versionName = "6.1.0"`), Room Schema `4` (LOCKED — zero DB migrations), signed APK attached via `.github/workflows/release-apk.yml`  
> **PC App (`desktop-tauri`):** Pure Rust + Tauri v2 + React (`v6.1.0`, dynamic `MAJOR.MINOR.<commit_count>` MSI + portable ZIP attached via `.github/workflows/release-desktop.yml`)  
> **Current Status:** `v6.1.0-pre.9` published (`https://github.com/MiguelTheGreat/accurate-music-tracker-android/releases/tag/v6.1.0-pre.9`) with 5-challenger hardening fixes landed; awaiting final on-device feedback, `liquid-glass-design` skill sync, and cutting **`v6.1.0` stable**.

---

## 1. Product Identity & Release Pipeline
- **App Name:** Collecto.
- **Application ID:** `com.musictracker.app` (**do not change** — preserves in-place APK upgrades).
- **Architecture:** Local-first, **lightweight** native Android app (Kotlin + Jetpack Compose + Room v4 + DataStore + WorkManager + Glance widget), tracking listening via `NotificationListenerService` + `MediaSessionManager` with zero root, zero Accessibility Service, and zero modification of other apps.
- **SDK Targets:** Keep `compileSdk = 35` / `targetSdk = 35`.
- **Persistent Release Signing:** Configured via GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS = musictracker`, `KEY_PASSWORD`) and `versionCode = git rev-list --count HEAD`.
- **Release Workflow:** Publishing any GitHub Release (`gh release create <tag> --target main --notes-file - <<'EOF' ... EOF`) triggers `.github/workflows/release-apk.yml` and `.github/workflows/release-desktop.yml`.
  - Always use single-quoted heredoc `<<'EOF'` for release notes so Markdown backticks aren't evaluated by bash.
  - Note: `gh release upload` from the VM returns HTTP 401 against `uploads.github.com`, so always let GitHub Actions attach APKs/MSIs.

---

## 2. User Workflow, Communication, Testing & Push Cadence (Standing Rules)
Follow these preferences strictly in every session:

### A. Feature Delivery & Communication
1. **Plan & interview first** when the user uses `/plan` or `/grill-me`.
2. **Use easy, plain descriptive words** when asking questions or describing animation feel (avoid heavy graphics/Compose jargon like `RenderEffect`, `CompositingStrategy`, `CubicBezierEasing` when interviewing the user).
3. **Publish pre-releases fast** so the user can feel changes on-device (`v6.1.0-pre.N`), then harden after pre-release with **Challenger** + **Pre-Push Performance Checker** before cutting stable.

### B. When to Test
- **Targeted unit tests only:** Always run targeted tests (`./gradlew :app:testDebugUnitTest --tests "*ClassName*" --no-daemon`). **Do not** run the full ~265-test suite unless explicitly requested.
- **Standard `v6.1.0` UI regression sweep:**
  ```bash
  ./gradlew :app:testDebugUnitTest \
    --tests "*LiquidWaterModalRegressionTest*" \
    --tests "*LiquidGlassPrimitivesRegressionTest*" \
    --tests "*HomeScreenTest*" \
    --tests "*StatsScreenTest*" \
    --no-daemon
  ```
- **Small UI tweaks:** Compile-check with `./gradlew :app:compileDebugKotlin --no-daemon`.

### C. When to Commit & Push
- **Commit and push to `origin/main`** after every verified milestone or fix batch.
- **Never commit** `.agents/`, `.kotlin/`, or `PROJECT.md`.

### C-bis. Mandatory Pre-Push Performance Checker (Performance Is Key)
Before **every** push or release, verify:
1. **Zero Room-Invalidation → Flow → DB-Write Loops:** Per-session attempted guard (`ConcurrentHashMap.newKeySet()`), skip no-op SQL `UPDATE`s, serialize writes (`Semaphore(1)`).
2. **Zero Main-Thread I/O or Heavy Work:** All SQLite, file, bitmap decoding, JSON parsing, and HTTP calls on `Dispatchers.IO` / `Dispatchers.Default`.
3. **Zero Unbounded Recomposition, Per-Frame Layout Passes, or Blur Rebuilds:** Never read `Animatable.value` in `@Composable` bodies or `layout {}` blocks; keep `LazyColumn`/`LazyRow` keys stable; never allocate/re-run full-screen `RenderEffect` blurs or AGSL shaders per animation frame.
4. **Minimal Memory & Battery Footprint:** Event-driven tracking/widgets only (zero polling loops).

### D. Design, Animation & Branding Standards
- **Zero `"Liquid Glass"` / `"Prism Glass"` branding** in all user-facing UI strings, settings, share cards, Collectozine, `README.md`, or GitHub release notes (keep the optical frosted-glass system purely under the hood).
- **Unlisted Easter Eggs (STRICT):** NEVER mention any Easter eggs (tactile gestures, Liner Notes pressing sheet, secret artist/habit trophies, or the secret `Test Pressing` theme) in patch notes, GitHub Releases, or `README.md`.
- **Unified circular action buttons:** Always use [`SheetCircleIconButton`](app/src/main/java/com/musictracker/app/ui/components/content/SheetCircleIconButton.kt) (`34.dp` bordered circle) for Close (`X`), Refresh, Reset, and Back icons.
- **Layout discipline:** Preserve `RecentAlbumCard` height (`242.dp`) and `RANKED_CARD_MIN_HEIGHT` (`448.dp`). No Gemini image generation for app icons/drawables.

---

## 3. Collecto `v6.1.0` Implementation Summary (`87e82ef` → `12e027c`)

### A. Track 1 `v6.1` Blueprint Housekeeping (`87e82ef` — DONE)
- Deleted legacy `desktop/`, `native/win-smtc/`, `hello.txt`, `pc_quickfixes_5_0_1_plan.md`, `collecto_5-5_update_notes.md`, `implementation.md`.
- Removed `include(":desktop")` from `settings.gradle.kts`.
- Aligned versions to `6.1.0` in `app/build.gradle.kts`, `desktop-tauri/package.json`, `desktop-tauri/src-tauri/Cargo.toml`, `desktop-tauri/src-tauri/tauri.conf.json`.
- Updated `.github/workflows/release-desktop.yml` to derive `MAJOR.MINOR` dynamically from `$tag` (`$majorMinor.$commitCount`), and updated `desktop-tauri/tests-e2e/tier4_real_world_scenarios.test.mjs` (`S04`).

### B. Unified Motion Physics, Controls & Collecto PC (`87e82ef` — DONE)
- **Android:**
  - `app/src/main/java/com/musictracker/app/ui/theme/CollectoMotion.kt`: unified spring taxonomy (`dropletSpring`, `fluidContainerSpring`, `sheetBloomSpring`, `tabMomentumSpring`, `snapDetentSpring`), `calculateDropletDeformation`, `rubberBandOffset`.
  - `app/src/main/java/com/musictracker/app/ui/theme/LiquidGlassTokens.kt`: added `DropletLens` optics token.
  - `app/src/main/java/com/musictracker/app/ui/components/glass/LiquidMorphContainer.kt`: analytic `LiquidMeniscusBridge`.
  - Upgraded `GlassModifiers.kt`, `LiquidGlassSwitch.kt` (tap + drag-to-toggle), `LiquidGlassSlider.kt` (velocity teardrop), `LiquidGlassSegmentedControl.kt`, `LiquidGlassNavBar.kt`.
- **Collecto PC (`desktop-tauri/`):**
  - Created `src/components/motion/FluidMotionEngine.ts`, updated `MotionPrimitives.tsx` & `NavigationRail.tsx` (`v6.1` + spring indicator). `npm run build` passed.

### C. Stats → Home Performance Fixes (`9a84198` — DONE)
- Switched `HomeViewModel.kt`, `StatsViewModel.kt`, `SettingsViewModel.kt` from `SharingStarted.WhileSubscribed(5_000L)` to `SharingStarted.Lazily`.
- Offloaded `HomeRoute` `ON_RESUME` permission check & listener sync to `Dispatchers.IO` (`HomeScreen.kt`).
- Removed `animateContentSize` wrapper around `NowTrackingGlassCard` inside `LazyColumn` (`HomeScreen.kt`).
- Tightened `MusicTrackerNavHost.kt` tab slides to snappy `220ms` `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`.
- Removed parent-screen shrinking (`SheetDepthController`) completely — main screen stays 100% stationary at `1.0x` behind a calm dark scrim.

### D. Same-Window Fluid Morph Modal Engine (`8f479c1` → `12e027c` — Core of `v6.1.0`)
- **`LiquidGlassBackdropHost.kt`:**
  - `LiquidOverlayPortalState` (`LocalLiquidOverlayPortal`) hosts all active `LiquidWaterModal` layers directly inside the same Android window as the app (top sibling above `overlay()`).
  - Tracks `navBarBoundsInRoot`, `navbarMorphProgress`, multi-key `cardMorphStateByKey` (`LiquidSourceHandoffState(progress, isClosing)` for stacked modals), and plain counter `activeMorphAnimationCount` (`isAnimatingMorph`).
  - When `overlayPortal.isAnimatingMorph && backdropState.hasRecordedContent`, `LiquidGlassBackdropHost` skips `backdropState.graphicsLayer.record {}` and calls `drawContent()` directly — keeping live source-button fades at 120fps while never invalidating the modal's cached pre-blurred backdrop.
- **`LiquidWaterModal.kt` (`v6.1.0-pre.7` state):**
  - **One unified GPU glass pipeline from Frame 0 through rest:** Records `frozenBackdropLayer` **once** with `CompositingStrategy.Offscreen` + `preBlurEffect` (11dp blur + saturation), draws clipped `frozenBackdropLayer` + `shellFillColor` + delicate top-edge vertical sheen (`0.06` dark / `0.22` light) + crisp 315° Fresnel bevel border. **Zero shader swap at rest** (eliminated the laggy pause/hitch when reaching full size).
  - **Calm, zero-overshoot silk glide curves:**
    - Open: `450ms` `CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)` (`380ms` in `SUBTLE`), subtle `0.03 * sin(p * PI)` width-lead strictly clamped to `0..1` (**zero** overshoot wobble or settle phase).
    - Close: `360ms` `CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)` (`300ms` in `SUBTLE`).
  - **1-frame warm-up (`withFrameNanos {}`):** Runs before `morphProgress.animateTo(1f, openSpec)` so Frame 0 finishes composing, measuring, and caching the blurred backdrop before motion starts.
  - **Zero per-frame `Layout` passes:** `layout(hostW, hostH)` places `shellPlaceable` at `(0, 0)` and `contentPlaceable` at `(newTargetRect.left, newTargetRect.top)` with zero animated state reads; all per-frame fade/scale/offset runs strictly in `Modifier.graphicsLayer {}` + `drawBehind {}` + `drawWithContent {}`.
  - **Content reveal & calm melt:**
    - Open: `smoothstep(0.28f, 0.90f, p)` with `0.97→1.0` scale & `5dp→0dp` settle, anchored calmly at `targetRect`.
    - Close: instant early dissolve `smoothstep(0.74f, 0.98f, p)` so the return glide is pure glass, shell melts out over `0.30..0.00` (`0.18..0.00` for Navbar), and `Modifier.liquidSourceHandoff` melts source buttons/cards calmly back in across `0.34..0.02` at steady `1.0f` scale (zero bounce) + delicate `CLOCK_TICK` haptic at `p <= 0.05f`.
  - **All 14 modals migrated:**
    - **Navbar-origin (`NAVBAR`):** `ShareActionSheet` (`StatsScreen.kt`), global `ShareCardSheet`, `BlendSheet`, `RecommendationsSheet`, `DesktopSyncSheet`, `ImportFormatSheet` (`SettingsScreen.kt`), `LinerNotesSheet`, plus Widget → `ActivityCalendarSheet` (`origin = null` in `StatsScreen.kt`).
    - **Card/Button-origin (`SOURCE_CARD` + `liquidSourceHandoff`):**
      - `"All Badges →"` button (`InsightsCards.kt`) → `TrophyCabinetSheet` (`TROPHY_CABINET_SOURCE_KEY = "stats_trophy_cabinet"`).
      - `"Keepsakes"` button (`StatsScreen.kt`) → `KeepsakesVaultSheet` (`KEEPSAKES_BUTTON_SOURCE_KEY = "stats_keepsakes_button"`, `LazyVerticalGrid` `heightIn(min = 180.dp, max = 520.dp)`), kept mounted underneath when tapping a Keepsake plaque (`"${artist}::${album}"`) → `AlbumShareSheet`.
      - `RecentAlbumsSection.kt` cards (`"${artist}::${album}"`, snap fling, GPU scroll-focus depth, recessed beveled artwork, `touchPointIllumination` + `POP` haptic, `"${albums.size} recent"`) → `AlbumShareSheet`.
      - Listening Lab `ActivitySparklineCard` (`DeepAnalyticsCards.kt`, `LAB_CALENDAR_SOURCE_KEY = "lab_activity_sparkline"`) → `ActivityCalendarSheet`.
      - Listening Lab `ListeningDnaCard` Share button (`ListeningDnaCard.kt`, `LAB_SHARE_DNA_SOURCE_KEY = "lab_share_dna"`) → `ShareCardSheet`.
      - `ShareCardSheet` Options pill → Card Options sub-sheet.
      - *(Note: User explicitly chose to keep Stats Top Tracks/Artists/Albums rows morphing from the Navbar.)*
- **`LiquidGlassNavBar.kt`:** Smooth `0.00..0.16` capsule cross-blend + `0.00..0.32` continuous icon/lens dissolve driven by `navbarMorphProgressProvider` in `graphicsLayer {}` (zero return delay).
- **Regression tests:** `app/src/test/java/com/musictracker/app/ui/LiquidWaterModalRegressionTest.kt` (9 tests covering Keepsakes non-empty grid & stacked plaque modal, Navbar progress, Recent Albums, Trophy Cabinet button-sized origin, stacked multi-key handoff, Listening Lab Calendar origin, Widget Calendar dock fallback, and calm `1.0f` close melt).

---

## 4. Hard-Won Lessons — DO NOT REPEAT
1. **DO NOT use `Dialog` / `ModalBottomSheet` for `LiquidWaterModal`** — separate Android windows cause Surface-attach blink, dim flicker, and coordinate drift.
2. **DO NOT shrink the parent screen behind sheets** — user explicitly disliked it; main screen stays stationary at `1.0x`.
3. **DO NOT swap `RenderEffect` (`null` → AGSL shader) at the end of an animation** — causes a visible laggy hitch/shift right when the sheet reaches full size.
4. **DO NOT add overshoot wobble / bounce settle at the end of opening or on returning buttons** — user wants a calm, unhurried, zero-overshoot glide that locks cleanly into place.
5. **DO NOT skip placing `contentPlaceable` when `alpha <= 0.01f`** — prevents `LazyVerticalGrid` in `KeepsakesVaultSheet` from subcomposing (blank sheet bug).
6. **DO NOT read `Animatable.value` inside `@Composable` bodies or `layout {}` blocks**, and **NEVER read plain `FloatArray` in `graphicsLayer {}` / `drawBehind {}` without reading snapshot state** (caused invisible glass in `pre.3`).

---

## 5. Known Platform Quirks Already Solved (Do Not Regress)
1. **Samsung One UI `FLAG_BLUR_BEHIND`:** Ignored on dialogs — solved by same-window `LiquidGlassBackdropHost` / `LocalLiquidGlassSheetBackdrop`.
2. **Samsung Camera QR Scanner:** Requires `<data android:scheme="collecto1" />` and `<data android:scheme="COLLECTO1" />` with `ACTION_VIEW` + `DEFAULT` + `BROWSABLE` in `AndroidManifest.xml`.
3. **HWUI Translucent Shadow / Dark-Mode Halo:** Keep `.shadow()` strictly light-mode-only (`if (!colors.isDark && !isNestedGlass)`) in `LiquidGlassSurface`.
4. **Resting Lens Distortion:** Only engage `liquidLensContent` while pressing/dragging (`glow >= 0.02f || travelDelta >= 0.015f`).
5. **Maven Central HTTP 429 in VM:** Google Maven Central mirror configured in `settings.gradle.kts`.
6. **Album Key Normalization:** Always use `ListeningInsightsCalculator.albumKey(artist, album)`.
7. **Stale Intent on Config Change:** Guard `handleIncomingIntent(intent)` in `MainActivity.onCreate` with `if (savedInstanceState == null)`.
8. **OEM Idle Freeze / Unbind (Samsung & HyperOS):** Poll live state, re-register dropped callbacks, and keep `MusicNotificationListenerService` rebind/fallback off the main thread.

---

## 6. Post-`pre.7` Additions (`0eee64a` → `ec49ed8`, `v6.1.0-pre.8` & `pre.9` — DONE)
- **Instant Stats Timeframe Switching (`0eee64a`, `ec49ed8`):** Pre-aggregated `ListenEventDao.kt` SQL queries (Schema `v4` locked), split all-time vs. timeframe insights (`ListeningInsightsCalculator.kt` / `ListeningDnaCalculator.kt`), hoisted all-time streams + in-memory 4-timeframe cache with gentle `200ms` warm-up in `StatsViewModel.kt`, and fixed anchor-rollover collector leak.
- **Battery-Light NotificationListener Hardening & Disconnect Alerts (`0eee64a`, `ec49ed8`):** `TrackingHealthPreferencesStore`, `TrackingHealthNotifier`, `TrackingReconnectReceiver`, hardened `TrackingWatchdogWorker` (`<1ms` fast-path when connected, `setRequiresBatteryNotLow(true)`, Samsung + Xiaomi OEM tier, silent auto-reconnect + 6s verify, 12h cooldown, auto-clear on reconnect, tap → Notification Access + `"Reconnect"` button), Settings **Disconnect Alerts** switch, and one-time Android 13+ Home prompt.
- **Spotify & Spotify DJ Artwork Fixes (`4f8d596`, `ec49ed8`):** Filtered `"DJ"` / `"DJ X"` voice clips, added hardware bitmap software-copy guard + 9×9 visual fingerprinting to reject stale DJ orb / previous-album bitmaps while allowing late real-cover upgrades, upgraded `OnlineArtworkFetcher` for Unicode diacritics & Spotify comma-separated collabs, added `spotify:image:` CDN translation & `resolveAlbumArtwork`, and added **Settings → Artwork & Photos → Refresh Artwork Cache**.
- **Apple-Calibrated Smooth Closing Morph & 5-Challenger Hardening (`298a791`, `ec49ed8`):** Calibrated `LiquidWaterModal.kt` close glide (`430ms` / `370ms`, `CubicBezierEasing(0.28f, 0f, 0.20f, 1f)`), smooth closing text dissolve (`0.56..0.96`), seamless swipe-down release handoff, scrim tap-through & double-Back press fixes, cleaned 2 compiler warnings, cleaned Collecto PC branding/version alignment (`AppearanceStudioPanel.tsx`, `ShareCardModal.tsx`, `NavigationRail.tsx`), and updated `README.md` for `v6.1.0` (keeping `"Your Friends and You"` untouched).

## 7. Next Steps to Ship `v6.1.0` Stable
1. **Get on-device feedback on `v6.1.0-pre.9`** (`https://github.com/MiguelTheGreat/accurate-music-tracker-android/releases/tag/v6.1.0-pre.9`) — morph close feel, instant timeframe switching, disconnect alerts, and Spotify DJ artwork + Refresh Artwork Cache.
2. **Verify/update the `liquid-glass-design` skill** (`lookup_skill` → `update_skill`) so it encodes our exact Collecto `v6.1.0` same-window `LiquidWaterModal` standard.
3. **Cut & Publish `v6.1.0` Stable Release** on GitHub (`gh release create v6.1.0 --target main --title "Collecto v6.1.0" --notes-file - <<'EOF' ... EOF`) — strictly zero `"Liquid Glass"` / `"Prism Glass"` branding, zero mention of unlisted Easter eggs, keep `"Your Friends and You"` untouched — and verify both `release-apk.yml` and `release-desktop.yml` succeed.

---

## 8. Future Roadmap Reference (Post-`v6.1.0`)
See [`COLLECTO_ROADMAP_BLUEPRINT.md`](COLLECTO_ROADMAP_BLUEPRINT.md) for the full **Two-Track Roadmap**:
- **Track 1 (`v6.1`–`v6.4`, Schema `v4` Locked — Zero DB Migrations, 100% Honest Tracking / No Play Deletion):**
  - `v6.1` Housekeeping & Fluid Motion Engine (in preview — roadmap untouched).
  - `v6.2` **Expanded Collectozine, Synced Lyrics & Safety Net:** 12-smart-slide Collectozine (Cover, Listening Curve & Biggest Day, Top Artist with "Guess Your #1" + opt-in 30s clip, Top Track + opt-in 30s clip, Stuck on Repeat, Breakout Pick, Top Album Spotlight, Full Album Club, Day vs. Night Soundtrack, Rhythm & Sound, Persona, Back Cover), tap-Now-Tracking full-screen synced lyrics (LRCLIB + disk cache, zero DB migration) with 5-line custom share cards (**Cassette J-Card** & **Concert Ticket Stub**, final visuals in a dedicated design session), plus scheduled SAF auto-backups, GitHub update checker, Obtainium/`winget`, and Tailscale/LAN resilience.
  - `v6.3` **Collecto Everywhere on Desktop + Honest History Tools:** PC Listening Lab + DNA, Keepsakes Vault, Synced Lyrics + 5-line cards, and Last.fm/Spotify/Apple/YT importers on PC; Apple Music & YouTube Music Takeout importers + non-destructive duplicate/typo track merge on Android (strictly zero play deletion).
  - `v6.4` **Friends & Time Machine:** Offline Group Blends (3–6 friends via `COLLECTO1:` codes) + Time Machine ("On This Day" & Year-over-Year / Month-over-Month comparisons) on Schema `v4`.
- **Track 2 (`v7.0+`, Parked Vision — Unified Schema `v5`):** Music Journal & Ratings, Custom Crates/Shelves, Listening Eras, MusicBrainz/Discogs Deep Metadata, Linux MPRIS2 + macOS, Sync Protocol `v2`, optional user-owned encrypted Drive/WebDAV snapshot & Last.fm/ListenBrainz bridge, shareable Collector Shelf cards/HTML, and End-of-Year Collectozine Editions.

