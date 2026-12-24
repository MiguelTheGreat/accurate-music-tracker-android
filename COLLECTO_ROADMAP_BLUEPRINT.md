# Collecto — Future Roadmap Blueprint (Post-v6.0.0)

> **Baseline:** Collecto `v6.0.0` ("Your Friends and You") — Android (Kotlin + Jetpack Compose + Room `v4`) & Windows PC (`desktop-tauri/`, Pure Rust + Tauri v2 + React + SQLite `v4`)  
> **Strategy:** Two-Track Roadmap — bold, honest `v6.x` releases on Schema `v4` (zero database migrations), plus a parked long-term `v7.0+` vision bundled into one clean Schema `v5` migration.

---

## 1. Product Philosophy, Continuity Guarantees & Non-Goals

Collecto's identity is a **private, honest, local-first record tracker** — accurate, ultra-lightweight, and 100% owned by the listener.

### Immutable Continuity Guarantees (Every Future Release)
- **Android Upgrade Continuity:** Never change `applicationId` (`com.musictracker.app`), Room database name (`music_tracker.db`), or `MusicNotificationListenerService` component name.
- **PC Upgrade Continuity:** Never change `%LOCALAPPDATA%\Collecto\collecto.db` (or `~/.collecto/collecto.db` on non-Windows) or WiX MSI `upgradeCode` (`9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10`).
- **Schema Discipline:** All Track 1 (`v6.x`) releases stay strictly on **Schema `v4`** (zero SQLite migrations). All Track 2 (`v7.0+`) storage additions ship together in one cleanly tested **Schema `v5`** migration (`MIGRATION_4_5` on Android Room + `user_version = 5` on PC SQLite).
- **Performance Budget:** Always preserve 60fps Android scrolling, strictly event-driven tracking (zero polling loops), and `<15 MB` Rust-only tray RAM on PC.
- **Honest Tracking Rule:** Never add a feature to delete normal plays or hide artists you actually listened to. Library cleanup stays strictly non-destructive (merging duplicate/typo track entries into one canonical track so real listening time is never erased).

### Explicit Non-Goals
- No play deletion or "hide embarrassing artist" switches — Collecto stays an honest listening record.
- No required user accounts or Collecto-hosted cloud servers.
- No ads, subscriptions, paywalls, or telemetry.
- No root access, Accessibility Services, or modification of third-party music apps.
- No Play Store / Microsoft Store bureaucracy dependency — **GitHub Releases** stays the primary free distribution channel (paired with lightweight in-app update checks and Obtainium/`winget` friendliness).
- No gimmick desktop/wearable bloat (e.g., Discord Rich Presence, Wear OS companion tiles).

---

## 2. Roadmap Overview

```mermaid
flowchart LR
    V60["v6.0.0 (Shipped)\nYour Friends and You\nSchema v4 · Android + Win PC"]

    subgraph T1["Track 1: v6.x Bold & Honest Updates (Schema v4 Locked)"]
        direction LR
        V61["v6.1 Housekeeping\n• Retire :desktop & win-smtc\n• Align PC/Android versions\n• Fix README & Android 16 prep"]
        V62["v6.2 Zine, Lyrics & Safety\n• 12-Slide Collectozine\n• Synced Lyrics (Tap Now Tracking)\n• 5-Line Cards: Cassette J-Card & Ticket Stub\n• Auto-Backups, Update Check & Tailscale"]
        V63["v6.3 PC Catch-Up & Honest Tools\n• PC Lab, Keepsakes, Lyrics & Importers\n• Android Apple Music & YT Music Import\n• Safe Typo/Duplicate Merge (No Play Delete)"]
        V64["v6.4 Friends & Time Machine\n• Group Blends (3–6 Friends Offline)\n• On This Day & Year-over-Year Compare"]
        V61 --> V62 --> V63 --> V64
    end

    subgraph T2["Track 2: v7.0+ Parked Vision (Schema v5 Unified)"]
        direction TB
        V7A["Pillar A: Journal & Shelves\n• Album Notes & Half-Star Ratings\n• Custom Crates / Shelves\n• Listening Eras Timeline"]
        V7B["Pillar B: Deep Metadata\n• MusicBrainz / Discogs\n• Release Years, Labels, Decades\n• Multi-Artist & First-Heard Dates"]
        V7C["Pillar C: Everywhere & Sync\n• Linux MPRIS2 + macOS\n• Bidirectional Theme/Keepsake Sync\n• Optional Drive/WebDAV & Scrobble Bridge"]
        V7D["Pillar D: Shelves & Annual Zine\n• Shareable Shelf Cards / Offline HTML\n• End-of-Year Collectozine Editions"]
    end

    V60 --> V61
    V64 -. "Parked until next\nmajor update" .-> T2
```

---

## 3. Track 1 — `v6.x` Bold & Honest Updates (`Schema v4` Locked)

Each `v6.x` release is **independently shippable** with **zero database migrations** and **zero play deletion**.

### `v6.1` — Housekeeping, Longevity & Repo Hygiene
*Goal: Eliminate dead weight and version drift so the repository stays effortless to maintain across long quiet stretches.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Retire Legacy Compose Desktop & Sidecar** | Remove unused `:desktop` (Compose Desktop) and `native/win-smtc` now that `desktop-tauri/` is the production PC app; remove `include(":desktop")` from `settings.gradle.kts` | `settings.gradle.kts`, `desktop/`, `native/win-smtc/` |
| **Root Docs & Scratch Cleanup** | Archive or remove stale root planning/scratch files (`hello.txt`, `pc_quickfixes_5_0_1_plan.md`, `collecto_5-5_update_notes.md`, `implementation.md`) and fix remaining stale `Schema v2` / `v5.5.0` lines in `README.md` | `README.md`, repo root |
| **PC / Android Version Alignment** | Sync `desktop-tauri/src-tauri/Cargo.toml`, `tauri.conf.json`, and `package.json` from `5.5.0` to `6.x`; update `.github/workflows/release-desktop.yml` to derive `MAJOR.MINOR` dynamically from the release tag instead of hardcoding `6.0.$commitCount` | `.github/workflows/release-desktop.yml`, `Cargo.toml`, `tauri.conf.json`, `package.json` |
| **OS & OEM Longevity Prep** | Track `compileSdk` / `targetSdk` readiness for Android 16 (API 36), validate `MusicNotificationListenerService` + `TrackingWatchdogWorker` against newer OEM background rules, and address deprecated Compose/Glance APIs | `app/build.gradle.kts`, `tracking/`, `worker/` |

---

### `v6.2` — Expanded Collectozine, Synced Lyrics & Safety Net
*Goal: Give Collecto major day-to-day & recap personality (a richer 12-slide Collectozine + live synced lyrics and unique 5-line lyric share cards) alongside automated backups and smoother updates — all on Schema `v4`.*

#### A. Expanded Collectozine (12 Smart Slides Max)
The old `Archive & Streak` slide is retired and its streak/count stats fold into the **Issue Cover** and **Back Cover** so nothing repeats. Slides without real data for the selected period are skipped automatically so every slide feels earned.

| # | Slide | What It Shows | Smart-Skip / Interactive Rules |
|---|---|---|---|
| **1** | **Issue Cover** | Period title, total time listened, total plays, unique tracks & artists, and streak badge | Always shown |
| **2** | **Listening Curve & Biggest Day** *(New)* | Visual timeline strip across the days of the period, highlighting the spike on your single heaviest day, how long you listened, and the songs that carried it | Shown when period has 2+ active days |
| **3** | **Top Artist** *(Upgraded)* | **"Guess Your #1"** mini-game (pick from 3 real top artists before revealing #1) + #1 artist stats & **optional 30-second song clip** | Guess game shown when 3+ artists exist; PNG export always renders the revealed winner |
| **4** | **Top Track** *(Upgraded)* | #1 song, play count, listening time, cover art, and **optional 30-second song clip** | Shown when at least 1 track exists |
| **5** | **Stuck on Repeat** *(New)* | The song you looped the most times in a row in one sitting (count + date) | Auto-skipped if no back-to-back repeat run exists |
| **6** | **Breakout Pick** *(New)* | The brand-new artist or song you heard for the very first time in this period and immediately binged | Auto-skipped if no first-time discoveries in this window |
| **7** | **Top Album Spotlight** *(New)* | The single album you spent the most hours on (even if played out of order) | Auto-skipped if no tracks have album names |
| **8** | **Full Album Club** *(New)* | Albums played front-to-back in track order, showing album covers and completion counts | Auto-skipped if 0 completed albums in this period |
| **9** | **Day vs. Night Soundtrack** *(New)* | Your #1 morning/daytime song side-by-side with your #1 late-night / after-midnight song | Auto-skipped if listening only occurred in one half of the day |
| **10** | **Rhythm & Sound** | Peak hour, peak day of week, and top genres | Shown when rhythm/genre data exists |
| **11** | **Persona** | 18-persona reveal spread | Always shown |
| **12** | **Back Cover** | Summary poster with total time, peak rhythm, top 5 songs, top 5 artists, top album, persona, and streak | Always shown |

- **30-Second Song Clip Rules (Slides 3 & 4):** Reuses Discover's 30-second audio preview lookup, starts **muted / off by default** via a small Play button on the slide (never blasts unexpected audio), and automatically stops if music is already playing on the phone.

#### B. Synced Lyrics & Custom 5-Line Lyric Share Cards *(High-Level Design — Final Visuals in Dedicated Design Session)*
- **Tap Now Tracking → Full-Screen Synced Lyrics:** Tapping the active Now Tracking card on Home opens full-screen synced lyrics that scroll live with playback (using `MediaSessionCoordinator`'s existing `positionMs`, `playbackSpeed`, and `lastPositionUpdateTimeMs`).
- **Source & Offline Cache:** Fetches timestamped LRC lyrics from **LRCLIB** (free, open, no API key), falls back cleanly to plain unsynced text (or a calm empty state for instrumentals/unfound tracks), and caches fetched lyrics in local disk storage keyed by `dedup_key` (zero SQLite Schema `v4` migration).
- **Picking Up to 5 Lines:** Tap lyric lines directly in the lyrics screen to select up to **5 lines** in song order and open the Lyric Share Card exporter (`ShareCardExporter`: Share, Instagram Stories, Save PNG).
- **Two Signature Physical Card Concepts:**
  1. **Cassette J-Card:** Shaped like the folded paper insert inside a cassette case, with album art on one side and up to 5 lyric lines printed cleanly on the lyric panel.
  2. **Concert Ticket Stub:** Looks like a torn paper show ticket with notched edges, date/song info, a tiny barcode, and up to 5 lyric lines printed in the center.

#### C. Safety Net & Effortless Distribution
| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Scheduled Local Auto-Backups (Android)** | Opt-in weekly/daily `WorkManager` job writing rolling Collecto JSON or WAL-checkpointed SQLite snapshots into a user-chosen SAF directory (retaining the last `N` snapshots) | New `AutoBackupWorker.kt`, `DataExporterImpl.kt`, `SettingsScreen.kt` |
| **PC Auto-Backup Rotation** | Optional rolling backup of `%LOCALAPPDATA%\Collecto\collecto.db` on startup/weekly into a user-selected local folder | `desktop-tauri/src-tauri/src/db/` |
| **Lightweight In-App Update Checker** | Passive, opt-in check against the GitHub Releases API (`releases/latest`, cached 24h, zero tracking) showing a calm non-blocking Settings/Home banner linking directly to the latest APK/MSI | Android `SettingsScreen.kt`, PC `SettingsScreen.tsx` |
| **Obtainium & `winget` Friendliness** | Keep deterministic release asset names (`accurate-music-tracker-<tag>.apk`, `collecto-pc-<tag>-windows-x64.msi`), publish a copy-pasteable Obtainium config in `README.md`, and optionally emit a `winget` manifest template | `README.md`, `.github/workflows/release-*.yml` |
| **LAN / Tailscale IP Resilience** | Polish manual `host:port` peer override UX for Tailscale / WireGuard / multi-subnet Wi-Fi setups, plus clearer sync diagnostics and last-error hints in Android & PC Sync UIs | `DesktopSyncSheet.kt`, `AndroidDesktopSyncManager.kt`, `desktop-tauri/src-tauri/src/sync/` |

---

### `v6.3` — Collecto Everywhere on Desktop + Honest History Tools
*Goal: Bring Collecto PC up to feature parity with Android's best features and expand history importing — while keeping tracking **100% honest (no deleting plays)**.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **PC Listening Lab (18 Personas + 5-Axis DNA)** | Port `ListeningPersonalityEngine`, `ListeningDnaCalculator`, 14-day sparkline, and Weekly Cadence to Rust (`desktop-tauri/src-tauri/src/domain/stats.rs`) with golden parity tests against Kotlin | `domain/stats.rs`, `StatsScreen.tsx` + new `ListeningLabView` |
| **PC Keepsakes Vault** | Surface completed front-to-back albums in a desktop Keepsakes Vault (parity `findCompletedAlbumsInOrder` query in Rust + CD Jewel Case viewer & PNG export) | `db/database.rs`, new `KeepsakesVaultModal.tsx` |
| **PC Synced Lyrics & 5-Line Cards** | Click the Now Playing stage on PC to view live LRCLIB synced lyrics and export Cassette J-Card / Concert Ticket Stub lyric cards | `desktop-tauri/src-tauri/src/`, `HomeScreen.tsx` |
| **PC History Importers (Last.fm, Spotify, Apple Music, YT Music)** | Expand PC beyond Collecto JSON import so desktop-first users can import full histories locally and sync them to Android over LAN | `desktop-tauri/src-tauri/src/db/`, `SettingsScreen.tsx` |
| **Android Apple Music & YouTube Music Importers** | Parse Apple Music Privacy Data Export (`Apple Music Play Activity.csv`) and Google Takeout `watch-history.json` (filtered strictly to YouTube Music, stripping `" - Topic"`) with idempotent dedup | `DataImporterImpl.kt`, `ImportModels.kt` |
| **Safe Duplicate / Typo Track Merge (Non-Destructive)** | Merge obvious duplicate or misspelled track rows onto one canonical track (`raw_title`/`raw_artist` preserved) — **strictly no deleting real listening plays** | `ListeningRepositoryImpl.kt`, `TrackDao.kt`, `SettingsScreen.kt` |

---

### `v6.4` — Friends & Time Machine (`Schema v4` Locked)
*Goal: Deliver a bold social & history-reflection release while keeping Schema `v4` untouched.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Group Blends (3 to 6 Friends Offline)** | Combine multiple `COLLECTO1:` blend codes offline to generate a group compatibility matrix, shared favorite songs/artists, and who brings the most unique taste — zero server required | `ui/blend/`, `BlendCalculator.kt`, `BlendCardRenderer.kt` |
| **Time Machine ("On This Day" & Comparisons)** | Look back at what you played 1 year ago today, and compare any two months or years side-by-side (`2026 vs 2027`) — computed locally from existing `listen_events` | `shared/domain/.../stats/`, `ui/screens/stats/` |

---

## 4. Track 2 — `v7.0+` Parked North-Star Vision (`Schema v5` Unified)

*Status: **Parked** — a cohesive blueprint waiting for whenever you return for a major update. Nothing in Track 2 blocks Track 1.*

### Unified Schema `v5` Foundation (`MIGRATION_4_5` + Sync Protocol `v2`)
Bundle all new collector & metadata storage into one clean, thoroughly tested migration across Android Room (`music_tracker.db` v5) and PC SQLite (`collecto.db` `user_version = 5`):
- **`tracks` additive columns:** `release_year INTEGER`, `record_label TEXT`, `musicbrainz_mbid TEXT`, `featured_artists_json TEXT`.
- **`album_journal` table:** `(album_key PK, rating_half_stars INTEGER, note_markdown TEXT, first_heard_epoch INTEGER, updated_at_epoch INTEGER)`.
- **`collector_shelves` & `shelf_items` tables:** Custom user-organized crates/shelves (ordered album/track collections with optional cover accent and notes).
- **LAN Sync Protocol `v2`:** Capability negotiation via `GET /sync/ping` (`protocolVersion: 2`) to sync journal entries, shelves, and optional appearance presets while remaining backward-compatible with `v1` peers.

### Pillar A — Music Journal & Collector's Shelves ("Liner Notes & Crates")
- **Personal Album Notes & Ratings:** Attach private notes, memories, and half-star ratings directly to any album or Keepsake, backed by real listening timestamps.
- **Custom Crates / Shelves:** Group albums into personal collections (*"Late-Night Rain"*, *"2026 Favorites"*, *"10/10 Front-to-Back"*) with shelf browsing.
- **Listening Eras Timeline:** Local-only detection of evolving listening chapters over 3–6 month windows based on artist, genre, and cadence shifts (zero cloud AI calls).

### Pillar B — Deeper Music Metadata (MusicBrainz / Discogs Enrichment)
- **Local-Cached Deep Metadata:** Opt-in, rate-limited background lookup via MusicBrainz (and optional Discogs) caching release years, record labels, country of origin, and canonical release groups locally.
- **Decade & Record Label Breakdowns:** New Listening Lab insights showing which decades and record labels define your library.
- **Multi-Artist Credit Support:** Properly credit featured artists and collaborations without splitting album ownership or inflating duplicate artist rows.
- **First-Heard & Anniversary Milestones:** Record and surface the exact date you first heard an artist or album, celebrating listening anniversaries and milestone hours.

### Pillar C — Cross-Platform Desktop & Sync Evolution
- **Linux (`MPRIS2`) & macOS (`MediaRemote` / NowPlaying) Desktop Builds:** Implement OS-specific media bridges behind `desktop-tauri/src-tauri/src/tracking/` (`linux_mpris.rs`, `macos_media.rs`) and add Linux (`.AppImage`/`.deb`) + macOS (`.dmg`) CI targets on the existing Pure Rust + Tauri v2 core.
- **Bidirectional Theme, Preference & Keepsake Sync:** Optionally sync Appearance Studio presets, custom shelves, and Keepsake studio metadata alongside listening history over LAN.
- **Optional User-Owned Encrypted Cloud Snapshot (Google Drive / WebDAV):** Zero Collecto servers — encrypt a snapshot locally with a user-held passphrase (`AES-256-GCM`) and sync to the user's own Drive/WebDAV folder for effortless recovery or away-from-home sync.
- **Optional External Scrobble Bridge (Last.fm / ListenBrainz):** Opt-in outbound scrobbling or one-way ListenBrainz export for users who want Collecto as their accurate source-of-truth tracker feeding public profiles.

### Pillar D — Shareable Shelves & Annual Collectozine Editions
- **Shareable Collector Shelf Cards & Static HTML Export:** Export personal shelves or Keepsake collections as high-res print cards or self-contained offline HTML pages.
- **End-of-Year & Seasonal Collectozine Editions:** Dedicated annual retrospective spreads combining Listening Eras, First-Heard discoveries, Journal notes, Keepsake counts, and year-over-year deltas.
