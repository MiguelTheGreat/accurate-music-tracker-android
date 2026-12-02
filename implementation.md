# Collecto v4.0 — Next-Session Implementation Plan (Widget Experience Overhaul & Expressive-Yet-Calm Motion)

> **Start here in your new conversation:** Read [`handoff.md`](./handoff.md) first for full repo context, standing user rules (interview/plan → parallel workstreams → **mandatory Pre-Push Performance Checker** → pre-release first → parallel Challenger hardening → stable, targeted tests only, zero `"Liquid Glass"` user-facing copy, unified `SheetCircleIconButton`, never commit `.agents/`/`.kotlin/`/`PROJECT.md`).
>
> **Performance Is Key:** Collecto is an always-on lightweight music tracker. Every PR/push must pass the **Pre-Push Performance Checker** in [`handoff.md`](./handoff.md) (zero Room-invalidation/Flow feedback loops, zero main-thread I/O, serialized background enrichment, zero recomposition storms, 60fps scrolling, minimal memory/battery footprint).

---

## Kickoff Checklist
1. Check on-device feedback from **`v3.5.1`** (Album Complete Keepsake fix + Samsung & HyperOS tracking reliability).
2. Run a quick `/grill-me` alignment with the user on **Widget sizes/styles** and **Animation intensity/preferences** before coding.

---

## Pillar 1 — Widget Experience Overhaul (`v4.0`)
*Zero DB migration (stays on Room schema v3) and strictly event-driven (`CollectoWidgetUpdater`, zero periodic polling timers).*

### 1.1 Responsive Multi-Size Glance Widgets (`SizeMode.Responsive`)
Upgrade [`CollectoGlanceWidget.kt`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/app/src/main/java/com/musictracker/app/widget/CollectoGlanceWidget.kt) from a single fixed layout to **3 tailored responsive layouts** based on `LocalSize.current`:
- **Compact (`2×2` / small):** Crisp artwork hero + track/artist (or #1 artist) + live status dot, tapping opens Collecto Home.
- **Medium (`4×2` / standard):** Artwork + Now Tracking / Weekly #1 Artist + Today's listening time & play count pill + quick **Discover** or **Stats** deep-link tap target.
- **Large (`4×3` / `4×4` archive):** Now Tracking / Weekly summary header + **Top 3 Tracks or Recent 3 Listens** mini-list with artwork thumbnails + current listening streak badge.

### 1.2 Appearance-Synced Widget Styling
- Read [`AppearancePreferencesStore`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/app/src/main/java/com/musictracker/app/data/preferences/AppearancePreferencesStore.kt) and [`ThemePreferencesStore`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/app/src/main/java/com/musictracker/app/data/preferences/ThemePreferencesStore.kt) inside `CollectoGlanceWidget.loadSnapshot()` so the widget automatically reflects the user's chosen **Accent Color / Preset / Custom Hue**, **Theme Mode** (`System / Light / Dark / AMOLED`), and **Corner Roundness**!
- Trigger `CollectoWidgetUpdater.requestUpdate()` whenever appearance or theme settings change so home screen widgets stay visually in sync with the app.

### 1.3 Widget Studio / Pinning & Additional Widget Options
- **In-App Widget Preview & One-Tap Pinning:** Add a **"Home Screen Widgets"** card in Settings (or inside Appearance Studio) using `AppWidgetManager.requestPinAppWidget()` on Android 8+ so users can preview and pin Collecto widgets without digging through the launcher picker.
- **Optional Second Widget (`CollectoCalendarWidget` / `CollectoStreakWidget`):** A dedicated compact **Listening Streak & Mini-Heatmap** widget (last 7–14 days of accent-tinted activity dots + streak counter) — verify with the user during `/grill-me` whether they want 1 multi-mode widget or 2 distinct widgets.

### 1.4 Widget Deep Links & Performance Safety
- Keep all widget bitmaps downscaled (`<= 128×128 px`, `RGB_565`) to stay well under Android's `RemoteViews` 1 MB Binder limit.
- Support direct tap actions via `MainActivity` extras (e.g., open `Home`, `Stats`, or `Discover`).

---

## Pillar 2 — Expressive-Yet-Calm Motion System (`v4.0`)
*Elevate Collecto's motion from static/functional to tactile, fluid, and alive — while strictly preserving 60fps scrolling, zero jarring pop-ins, and full `Reduced Motion` compliance.*

### 2.1 Motion Language & Shared Choreography (`ui/theme/CollectoMotion.kt`)
- Centralize tuned spring & easing specs:
  - `TactileSpring` (crisp press/selection feedback)
  - `FluidSheetSpring` (silky sheet/card expansion)
  - `CalmCrossfade` (color, artwork, and state swaps)
  - `ExpressiveCounterSpec` (rolling digit transitions)
- Optional **Motion Feel** toggle in Appearance Studio (`Expressive` / `Subtle` / `System Reduced Motion`).

### 2.2 Expressive Micro-Interactions Across Core Surfaces
- **Rolling Tabular Digit Counters (`AnimatedContent`):** Smooth vertical digit roll for the **Now Tracking** live timer, **Today's Summary** stats, and **Stats** timeframe totals when switching between `Today / 7D / 30D / All Time` (zero layout jitter using `withTabularNumerals()`).
- **Live Audio Equalizer Bars (Canvas):** Subtle, calm 3-bar breathing equalizer animation inside the **Now Tracking** `Playing` pill (and `StudioLivePreviewCard`) that pauses gracefully when music pauses or `Reduced Motion` is enabled.
- **Hero Artwork Crossfade & Ambient Glow:** Smooth crossfade + subtle scale settle (`0.96f → 1.0f`) when switching tracks in `NowTrackingGlassCard`, paired with a calm animated ambient gradient transition.
- **Stats Chart & Ranked Bar Choreography:** Smooth spring height/width interpolation when switching Stats timeframes (`Today / 7D / 30D / All Time`) for `ListeningRhythmCard` 24h bars, Ranked Track/Artist/Album/Genre progress bars, and Period-over-Period delta badges.
- **Shared-Axis & Spring Transitions:** Smooth `AnimatedContent` crossfades for **Activity Calendar** selected-day transitions, **Appearance Studio** Live Preview morphing between `Classic / Artwork Focus / Minimal Pill`, and **Trophy Cabinet** badge press/shimmer feedback.

---

## Proposed Parallel Workstreams for Next Session

1. **Workstream 1 — Motion System & Micro-Interactions (`CollectoMotion.kt`, `RollingNumberText.kt`, `LiveEqualizerBars.kt`):** Build reusable, `Reduced Motion`-safe animation primitives and wire into `HomeScreen`, `StatsScreen`, `InsightsCards`, `ActivityCalendarSheet`, and `AppearanceStudioScreen`.
2. **Workstream 2 — Responsive, Appearance-Synced `CollectoGlanceWidget`:** Implement `SizeMode.Responsive` (Compact / Medium / Large), `AppearanceConfig` theme/accent sync, widget state mapper extensions, and unit tests (`CollectoWidgetStateMapperTest`).
3. **Workstream 3 — Secondary Widget (Mini-Heatmap / Streak) & In-App Pinning:** Add `requestPinAppWidget()` launcher in Settings + optional compact streak/activity widget.

---

## Targeted Verification Commands (for `v4.0`)

```bash
# Widget state & updater tests
./gradlew :app:testDebugUnitTest --tests "*CollectoWidget*" --no-daemon

# Core UI & motion regression tests
./gradlew :app:testDebugUnitTest --tests "*HomeScreenTest*" --tests "*StatsScreenTest*" --tests "*LiquidGlassPrimitivesRegressionTest*" --no-daemon

# Quick compile check
./gradlew :app:compileDebugKotlin --no-daemon
```
