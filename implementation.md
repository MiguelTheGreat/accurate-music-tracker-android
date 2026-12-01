# Collecto — Next-Session Implementation Plan (`v3.0.1` Reliability → `v3.5.0` Power Archive & Taste Picks)

> **Start here in your new conversation:** Read [`handoff.md`](./handoff.md) first for full repo context, standing user rules (parallel feature work → pre-release first → challenger hardening → stable, targeted tests only, Calm & Tactile motion, zero `"Liquid Glass"` branding, never commit `.agents/`/`.kotlin/`/`PROJECT.md`).

---

## Kickoff Checklist
1. Check feedback from the **HyperOS tester** on the 3-step Notification Access / Battery / Background Autostart diagnostic.
2. Decide whether to ship **Track A (`v3.0.1` Tracking Reliability & Remaining Hardening)** first or bundle it into **Track B (`v3.5.0` Power Archive & Taste Picks)**.

---

## Track A: Tracking Reliability & Remaining Hardening (`v3.0.1`)
*Zero DB migration (uses v2 schema).*

### A.1 Unbound `NotificationListenerService` Recovery (HyperOS / Samsung / In-Place APK Updates)
- **`MusicNotificationListenerService.kt` & `HomeViewModel.kt`:**
  - When `isNotificationAccessGranted() == true` but `isListenerConnected == false` on app resume (`ON_RESUME`), call `NotificationListenerService.requestRebind(componentName)` to automatically recover from silent OEM battery kills or in-place APK replacements.
- **`HomeScreen.kt` & `AppContainer.kt`:**
  - Observe `AppContainer.isListenerConnected` in `HomeViewModel` and surface a calm, actionable **"Reconnect Tracking"** banner on `HomeScreen` if the listener remains unbound despite granted permission.
- **`MusicNotificationListenerService.kt` & `MediaSessionCoordinator.kt`:**
  - Retry / call `requestRebind()` on transient `SecurityException` in `onListenerConnected()`.
  - Poll `controller.currentPlaybackState` on the `reconcileSessionsLocked` fast-path when `focusedTokenId == null`.

### A.2 Remaining Challenger P2 Hardening Items
- **`ShareCardRenderer.kt`:** Vertically center `#rank`, artwork, and text around `(rect.top + barTop) / 2f` when rendering `< 5` artists/tracks in 9:16 stories.
- **`BlendCalculator.kt`:** Add pre-decode Base64 length cap (`encoded.length <= MAX_DECOMPRESSED_BYTES * 2`) before `Base64.getUrlDecoder().decode(encoded)`.
- **`RecapCalculator.kt`:** Delegate `countCompletedAlbumsInOrder` directly to `ListeningInsightsCalculator.findCompletedAlbumsInOrder(windowEvents).size`.
- **`DataImporterImpl.kt`:** Fix RFC 4180 CSV unescaped quote handling (`field.isEmpty()`), reject `rawEpoch <= 0L` in `normalizeEpochMillis`, and use `TreeSet<Long>` per track for O(log N) ±5s dedup.

---

## Track B: Phase 3 — Version 3.5 (Power Archive & Taste Picks)
*Zero DB migration (uses v2 schema).*

### 3.1 Activity Calendar Heatmap (`ActivityCalendarSheet`)
- **`ListenEventDao.kt` & `ListeningRepository.kt`:**
  - Add `observeDailyListeningTotals(sinceEpochMs)` and `getEventsForDay(dayStartMs, dayEndMs)`.
- **`ui/screens/stats/ActivityCalendarSheet.kt`:**
  - 52-week × 7-day GitHub-style Canvas heatmap tucked behind **"Calendar →"** on `ListeningRhythmCard`.
  - Tapping any day opens that day's listening summary and tracks.

### 3.2 Local-First Recommendations (`RecommendationRepository` & `RecommendationsSheet`)
- **`data/recommendations/RecommendationRepository.kt`:**
  - **Online (No API Key):** Query MusicBrainz / ListenBrainz (`api.listenbrainz.org` / `musicbrainz.org`) using top local artists/genres, filter out tracks already in Room, and pair with Deezer for cover art + 30s audio preview.
  - **Offline Fallback:** Compute **"Forgotten Favorites / Rediscover"** purely from local `listen_events` (heavily played tracks not heard in 60+ days).
- **`ui/screens/stats/RecommendationsSheet.kt`:**
  - Triggered via a compact **"Discover →"** pill in `StatsScreen` / Drill-Down Sheet.
  - Follows the **Calm & Tactile** animation lane and matte frosted styling with zero `"Liquid Glass"` branding.

---

## Targeted Verification Commands (Per Track)

```bash
# Track A (v3.0.1 Reliability & Hardening)
./gradlew :app:testDebugUnitTest --tests "*MusicNotificationListenerServiceTest*" --tests "*MediaSessionCoordinatorTest*" --tests "*BlendCalculatorTest*" --tests "*DataImporterTest*" --no-daemon

# Track B (v3.5.0 Power Archive & Taste Picks)
./gradlew :app:testDebugUnitTest --tests "*RecommendationRepositoryTest*" --tests "*ListenEventDao*" --no-daemon

# Quick UI compile check
./gradlew :app:compileDebugKotlin --no-daemon

# Targeted UI tests (after major layout/interaction changes)
./gradlew :app:testDebugUnitTest --tests "*HomeScreenTest*" --tests "*StatsScreenTest*" --tests "*LiquidGlassPrimitivesRegressionTest*" --no-daemon
```
