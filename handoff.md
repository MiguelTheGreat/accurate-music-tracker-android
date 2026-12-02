# Collecto — Conversation Handoff

> **Last updated:** 2026-12-02  
> **Repository:** `MiguelTheGreat/accurate-music-tracker-android` (`main`)  
> **Latest Stable Release:** [`v3.5.0`](https://github.com/MiguelTheGreat/accurate-music-tracker-android/releases/tag/v3.5.0)  
> **Room Schema Version:** `2` (`MIGRATION_1_2` verified, `2.json` exported)

---

## 1. Product Identity & Release Pipeline
- **App Name:** Collecto.
- **Application ID:** `com.musictracker.app` (**do not change** — preserves in-place APK upgrades).
- **Architecture:** Local-first native Android app (Kotlin + Jetpack Compose + Room v2 + DataStore + WorkManager + Glance widget), tracking listening via `NotificationListenerService` + `MediaSessionManager` with zero root, zero Accessibility Service, and zero modification of other apps.
- **Persistent Release Signing:** Configured via GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS = musictracker`, `KEY_PASSWORD`) and `versionCode = git rev-list --count HEAD`.
- **Release Workflow:** Publishing any GitHub Release (`gh release create <tag> --target main --notes-file - <<'EOF' ... EOF`) triggers `.github/workflows/release-apk.yml`, which builds and attaches `accurate-music-tracker-<tag>.apk` (~3–4 min).
  - Always use single-quoted heredoc `<<'EOF'` for release notes so Markdown backticks aren't evaluated by bash.
  - Note: `gh release upload` from the VM returns HTTP 401 against `uploads.github.com`, so always let the GitHub Actions workflow attach APKs.

---

## 2. User Workflow, Output, Testing & Push Cadence (Standing Rules)
Follow these preferences strictly in every session:

### A. Feature Delivery Cadence
1. **Build features in parallel** on disjoint file sets so we don't lose time.
2. **Wire everything together** and verify compilation + targeted tests.
3. **Publish a pre-release FIRST** (skip pre-release reviewer waves so the user can test on-device quickly).
4. **Harden after pre-release** with parallel **Challenger** agents + on-device user feedback fixes.
5. **Publish the stable release** with a detailed changelog covering all new features from the prior major/minor release.

### B. When to Test
- **Targeted unit tests only:** Always run targeted tests (`./gradlew :app:testDebugUnitTest --tests "*ClassName*" --no-daemon`). **Do not** run the full ~265-test suite unless explicitly requested — it wastes time and tokens.
- **Small UI tweaks:** Skip unit tests and compile-check with `./gradlew :app:compileDebugKotlin --no-daemon`.
- **Major UI / layout / interaction changes:** Run targeted UI tests (`HomeScreenTest`, `StatsScreenTest`, `LiquidGlassPrimitivesRegressionTest`).
- **Keep tests lean:** Do not add bloated E2E or UI test suites; keep tests focused on tracking accuracy, importers, migrations, and domain logic.

### C. When to Commit & Push
- **Commit and push to `origin/main`** after every verified milestone or fix batch.
- **Never commit** `.agents/`, `.kotlin/`, or `PROJECT.md`.

### D. Design, Animation & Branding Standards (What the User Wants to See)
- **Zero "Liquid Glass" branding:** Omit `"Liquid Glass"` terminology from all user-facing UI strings, settings, share cards, recap slides, and release notes (keep the optical/frosted-glass design system purely under the hood).
- **Animation lane — Calm & Tactile:**
  - Crisp `0.98f` spring press-in (`Modifier.liquidBounce(pressed, shape = ...)`) clipped strictly to the card/pill `Shape` — **never** unclipped square press highlights.
  - Smooth 60fps native scrolling with **zero** scroll-triggered pop-ins, staggered `LazyColumn`/`LazyRow` delays, or progress-ring resets.
  - Fluid transitions (`LiquidGlassMotion.fluidSpec`) only on intentional state changes (tab switches, sheet open/close, progress bars).
- **Layout discipline:**
  - Uniform card height and spacing across all 4 Stats pager tabs (`RANKED_CARD_MIN_HEIGHT = 448.dp`) so `ListeningRhythmCard` never shifts vertically when swiping.
  - Fixed uniform height on horizontal carousels (`RecentAlbumCard = 242.dp`) and `Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)` so 1–2 items sit centered horizontally while 3+ scroll naturally.
  - DPI-safe centered artwork (`Alignment.Center` + `fillMaxSize()`).
- **Matte tinted glass badges:** Unlocked badges use frosted, matte color-tinted vertical gradients (less glossy) with soft tinted rims.
- **No Gemini image generation:** All icons and drawables remain pure vector XML / Compose Canvas.

---

## 3. Current Architecture & Shipped Features (through `v3.0.0`)
- **Database `v2` & Metadata Cache:** `tracks.genre`, `tracks.album_track_count`, `tracks.track_number`, `artist_metadata`, `MIGRATION_1_2`, and `OnlineArtworkFetcher` querying up to 10 Deezer/iTunes hits to match the actual album and prefer standard studio releases over Deluxe/Expanded/Remastered editions (word-boundary regex `ALTERNATE_EDITION_REGEX`). `ListenEventDao` uses `MIN(NULLIF(t.album_track_count, 0))`.
- **Home Screen:** Now Tracking glass card, Today's Summary bento, Smart Allowlist suggestion banner, centered **Recently Listened Albums** carousel (clickable → earned 9:16 **Album Complete Keepsake** share poster for front-to-back listens vs. calm **Listening Journey** preview for in-progress/shuffled), and non-clickable Recent Listening tracks.
- **Stats Screen:** 4-tab switcher (`Tracks` · `Artists` · `Albums` · `Genres`) capped at Top 5 with uniform `448.dp` card height (Genres uses a clean horizontal ranked bar list matching Tracks/Artists/Albums), clickable Stats Albums (`StatsAlbumDetailSheet` showing playtime, completion %, Front-to-Back vs. Shuffled status, and Share Album Stats), 24h Listening Rhythm chart, Period-over-Period deltas & rank arrows, Drill-Down Discovery Tags, **Trophy Cabinet** (`Album Purist` strict in-order full-album badge, `Genre Explorer`, `Night Owl`, `Early Bird`), **Collecto Recap** (6-slide anytime story), **Blend Card** (`COLLECTO1:` QR/deep link), and **Top 5 Artists Share Card**.
- **Settings & Background:** `System / Light / Dark / AMOLED` theme selector, opt-in **Weekly Digest** (`WeeklyDigestWorker` Sunday 10:00 AM + `POST_NOTIFICATIONS` on Android 13+), Backup/Restore & Importers (Collecto JSON, Last.fm CSV/JSON, Spotify Extended Streaming History), and Clean & Re-normalize Library.

---

## 4. Known Platform Quirks Already Solved (Do Not Regress)
1. **Samsung One UI `FLAG_BLUR_BEHIND`:** Ignored on `ModalBottomSheet` dialogs — solved by feeding `LocalLiquidGlassSheetBackdrop` into `LiquidGlassSheet`.
2. **Samsung Camera QR Scanner:** Requires `<data android:scheme="collecto1" />` and `<data android:scheme="COLLECTO1" />` with `ACTION_VIEW` + `DEFAULT` + `BROWSABLE` in `AndroidManifest.xml`.
3. **HWUI Translucent Pill Shadow Artifact:** Keep `.shadow()` light-mode-only (`if (!colors.isDark)`) on translucent pills.
4. **Resting Lens Distortion:** Only engage `liquidLensContent` while pressing/dragging (`glow >= 0.02f || travelDelta >= 0.015f`).
5. **Maven Central HTTP 429 in VM:** Google Maven Central mirror (`https://maven-central.storage-download.googleapis.com/maven2/`) is configured in both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories` in `settings.gradle.kts`.
6. **Unclipped Press Sheen:** Always pass the matching `Shape` to `Modifier.liquidBounce(pressed, shape = ...)` and clip before `.clickable(...)`.
7. **Album Key Normalization:** Always use `ListeningInsightsCalculator.albumKey(artist, album)` (`Locale.ROOT` + diacritic/punctuation stripping).
8. **Stale Intent on Config Change:** Guard `handleIncomingIntent(intent)` in `MainActivity.onCreate` with `if (savedInstanceState == null)`.
