# Collecto — Future Roadmap Blueprint (Post-v6.0.0)

> **Baseline:** Collecto `v6.0.0` ("Your Friends and You") — Android (Kotlin + Jetpack Compose + Room `v4`) & Windows PC (`desktop-tauri/`, Pure Rust + Tauri v2 + React + SQLite `v4`)  
> **Strategy:** Two-Track Roadmap — low-effort, high-ROI `v6.x` evergreen drops now (strictly locked to Schema `v4`), plus a parked long-term `v7.0+` north-star vision (bundled into one clean Schema `v5` migration) ready for the next major creative wave.

---

## 1. Product Philosophy, Continuity Guarantees & Non-Goals

Collecto's identity is a **private, local-first record collector's sanctuary** — accurate, ultra-lightweight, tactile, and 100% owned by the listener.

### Immutable Continuity Guarantees (Every Future Release)
- **Android Upgrade Continuity:** Never change `applicationId` (`com.musictracker.app`), Room database name (`music_tracker.db`), or `MusicNotificationListenerService` component name.
- **PC Upgrade Continuity:** Never change `%LOCALAPPDATA%\Collecto\collecto.db` (or `~/.collecto/collecto.db` on non-Windows) or WiX MSI `upgradeCode` (`9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10`).
- **Schema Discipline:** All Track 1 (`v6.x`) releases stay strictly on **Schema `v4`** (zero SQLite migrations during the maintenance era). All Track 2 (`v7.0+`) storage additions ship together in one cleanly tested **Schema `v5`** migration (`MIGRATION_4_5` on Android Room + `user_version = 5` on PC SQLite).
- **Performance Budget:** Always preserve 60fps Android scrolling, strictly event-driven tracking (zero polling loops), and `<15 MB` Rust-only tray RAM on PC.

### Explicit Non-Goals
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

    subgraph T1["Track 1: v6.x Evergreen & High-ROI Polish (Schema v4 Locked)"]
        direction LR
        V61["v6.1 Housekeeping\n• Retire :desktop & win-smtc\n• Align PC/Android versions\n• Fix README & Android 16 prep"]
        V62["v6.2 Safety & Updates\n• Scheduled SAF Auto-Backups\n• In-App Release Update Check\n• Obtainium / winget · Tailscale IP"]
        V63["v6.3 Library Control\n• Edit / Merge / Delete Plays\n• Apple Music Importer\n• YouTube Music Takeout"]
        V64["v6.4 PC Catch-Up\n• PC Listening Lab + DNA\n• PC Keepsakes Vault\n• PC Last.fm / Spotify Import"]
        V61 --> V62 --> V63 --> V64
    end

    subgraph T2["Track 2: v7.0+ Parked Vision (Schema v5 Unified)"]
        direction TB
        V7A["Pillar A: Journal & Shelves\n• Album Notes & Ratings\n• Custom Crates / Shelves\n• Listening Eras & Time Machine"]
        V7B["Pillar B: Deep Metadata\n• MusicBrainz / Discogs\n• Release Years, Labels, Decades\n• Multi-Artist & First Heard"]
        V7C["Pillar C: Everywhere & Sync\n• Linux MPRIS2 + macOS\n• Bidirectional Theme/Keepsake Sync\n• Optional Drive/WebDAV & Scrobble Bridge"]
        V7D["Pillar D: Offline Social\n• Group Blends (3–6 Friends)\n• Shareable Shelf Cards / HTML\n• End-of-Year Collectozine"]
    end

    V60 --> V61
    V64 -. "Parked until next\nmajor creative wave" .-> T2
```

---

## 3. Track 1 — `v6.x` Evergreen & High-ROI Polish (`Schema v4` Locked)

Each `v6.x` release is intentionally **small, low-risk, and independently shippable** (and can be reordered freely if priorities change) with **zero database migrations**.

### `v6.1` — Housekeeping, Longevity & Repo Hygiene
*Goal: Eliminate dead weight and version drift so the repository stays effortless to maintain across long quiet stretches.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Retire Legacy Compose Desktop & Sidecar** | Remove unused `:desktop` (Compose Desktop) and `native/win-smtc` now that `desktop-tauri/` is the production PC app; remove `include(":desktop")` from `settings.gradle.kts` | `settings.gradle.kts`, `desktop/`, `native/win-smtc/` |
| **Root Docs & Scratch Cleanup** | Archive or remove stale root planning/scratch files (`hello.txt`, `pc_quickfixes_5_0_1_plan.md`, `collecto_5-5_update_notes.md`, `implementation.md`) and fix remaining stale `Schema v2` / `v5.5.0` lines in `README.md` | `README.md`, repo root |
| **PC / Android Version Alignment** | Sync `desktop-tauri/src-tauri/Cargo.toml`, `tauri.conf.json`, and `package.json` from `5.5.0` to `6.x`; update `.github/workflows/release-desktop.yml` to derive `MAJOR.MINOR` dynamically from the release tag instead of hardcoding `6.0.$commitCount` | `.github/workflows/release-desktop.yml`, `Cargo.toml`, `tauri.conf.json`, `package.json` |
| **OS & OEM Longevity Prep** | Track `compileSdk` / `targetSdk` readiness for Android 16 (API 36), validate `MusicNotificationListenerService` + `TrackingWatchdogWorker` against newer OEM background rules, and address deprecated Compose/Glance APIs | `app/build.gradle.kts`, `tracking/`, `worker/` |

---

### `v6.2` — Safety Net & Effortless Distribution
*Goal: Protect years of local listening history automatically and remove manual update friction for personal & friend installs.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Scheduled Local Auto-Backups (Android)** | Opt-in weekly/daily `WorkManager` job writing rolling Collecto JSON or WAL-checkpointed SQLite snapshots into a user-chosen SAF directory (retaining the last `N` snapshots so disk usage stays bounded) | New `AutoBackupWorker.kt`, `DataExporterImpl.kt`, `SettingsScreen.kt` |
| **PC Auto-Backup Rotation** | Optional rolling backup of `%LOCALAPPDATA%\Collecto\collecto.db` on startup/weekly into a user-selected local folder (pairs cleanly with Syncthing/OneDrive while staying 100% local) | `desktop-tauri/src-tauri/src/db/` |
| **Lightweight In-App Update Checker** | Passive, opt-in check against the GitHub Releases API (`releases/latest`, cached 24h, zero tracking) showing a calm, non-blocking Settings/Home banner linking directly to the latest APK/MSI | Android `SettingsScreen.kt`, PC `SettingsScreen.tsx` |
| **Obtainium & `winget` Friendliness** | Keep deterministic release asset names (`accurate-music-tracker-<tag>.apk`, `collecto-pc-<tag>-windows-x64.msi`), publish a copy-pasteable Obtainium config in `README.md`, and optionally emit a `winget` manifest template per release | `README.md`, `.github/workflows/release-*.yml` |
| **LAN / Tailscale IP Resilience** | Polish manual `host:port` peer override UX for Tailscale / WireGuard / multi-subnet Wi-Fi setups, plus clearer sync diagnostics and last-error messages in both Android & PC Sync UIs | `DesktopSyncSheet.kt`, `AndroidDesktopSyncManager.kt`, `desktop-tauri/src-tauri/src/sync/` |

---

### `v6.3` — Library Control & Expanded Importers
*Goal: Give listeners surgical ownership over their listening history while staying strictly on Schema `v4`.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **Delete Individual Listen Events** | Swipe or detail-sheet action to remove accidental/unwanted listen events with immediate stats recalculation. Store deleted `event_uuid` tombstones lightly in `DataStore` / `prefs.json` (zero SQLite schema change) so LAN sync never re-imports deleted rows | `ListenEventDao.kt`, `HomeScreen.kt`, `DrillDownSheet.kt`, PC `ArchiveScreen.tsx` |
| **Edit Track / Album Metadata** | Non-destructive edit sheet for normalized title, artist, album, and genre (`raw_title`/`raw_artist` remain preserved verbatim) to fix stubborn remaster/single mismatches permanently | `TrackDao.kt`, `StatsAlbumDetailSheet.kt`, `DrillDownSheet.kt` |
| **Merge Duplicate Tracks & Albums** | Transactional merge tool reassigning `listen_events.track_id` from duplicate rows onto the canonical track and removing orphans | `ListeningRepositoryImpl.kt`, `SettingsScreen.kt` |
| **Apple Music History Importer** | Parse Apple Music Privacy Data Export (`Apple Music Play Activity.csv`) with idempotent dedup against existing `listen_events` | `DataImporterImpl.kt`, `ImportModels.kt` |
| **YouTube Music Takeout Importer** | Parse Google Takeout `watch-history.json` filtered strictly to `YouTube Music` entries, stripping `" - Topic"` artist suffixes and ignoring non-music videos | `DataImporterImpl.kt`, `ImportModels.kt` |

---

### `v6.4` — Selective Collecto PC Catch-Up (`desktop-tauri`)
*Goal: Close the highest-impact feature gaps between Android `v6.0.0` and Collecto PC without regressing PC's `<15 MB` tray footprint.*

| Item | Concrete Scope | Key Files / Modules |
|---|---|---|
| **PC Listening Lab (18 Archetypes + 5-Axis DNA)** | Port `ListeningPersonalityEngine`, `ListeningDnaCalculator`, 14-day sparkline, and Weekly Cadence to Rust (`desktop-tauri/src-tauri/src/domain/stats.rs`) with golden parity tests against Kotlin | `domain/stats.rs`, `StatsScreen.tsx` + new `ListeningLabView` |
| **PC Keepsakes Vault** | Surface completed front-to-back albums in a desktop Keepsakes Vault (parity `findCompletedAlbumsInOrder` query in Rust + CD Jewel Case showcase card & PNG export) | `db/database.rs`, new `KeepsakesVaultModal.tsx` |
| **PC History Importers (Last.fm, Spotify, Apple Music, YT Music)** | Expand PC beyond Collecto JSON import so desktop-first users can import full histories locally and sync them to Android over LAN | `desktop-tauri/src-tauri/src/db/`, `SettingsScreen.tsx` |

---

## 4. Track 2 — `v7.0+` Parked North-Star Vision (`Schema v5` Unified)

*Status: **Parked** — a coherent blueprint waiting for whenever you return for a major creative wave. Nothing in Track 2 blocks Track 1.*

### Unified Schema `v5` Foundation (`MIGRATION_4_5` + Sync Protocol `v2`)
Bundle all new collector & metadata storage into one clean, thoroughly tested migration across Android Room (`music_tracker.db` v5) and PC SQLite (`collecto.db` `user_version = 5`):
- **`tracks` additive columns:** `release_year INTEGER`, `record_label TEXT`, `musicbrainz_mbid TEXT`, `featured_artists_json TEXT`.
- **`album_journal` table:** `(album_key PK, rating_half_stars INTEGER, note_markdown TEXT, first_heard_epoch INTEGER, updated_at_epoch INTEGER)`.
- **`collector_shelves` & `shelf_items` tables:** Custom user-curated crates/shelves (ordered album/track collections with optional cover accent and liner notes).
- **`deleted_event_tombstones` table:** `(event_uuid PK, deleted_at_epoch INTEGER)` promoting `v6.3`'s lightweight tombstone guard into SQLite for cross-device deletion sync.
- **LAN Sync Protocol `v2`:** Capability negotiation via `GET /sync/ping` (`protocolVersion: 2`) to sync journal entries, shelves, tombstones, and optional appearance presets while remaining backward-compatible with `v1` peers.

### Pillar A — Music Journal & Collector's Shelves ("Liner Notes & Crates")
- **Personal Album Notes & Ratings:** Attach private notes, memories, and half-star ratings directly to any album or Keepsake, turning Collecto into a personal music diary anchored by real listening timestamps.
- **Custom Curated Crates / Shelves:** Organize albums into physical-feeling collections (*"Late-Night Rain"*, *"2026 Favorites"*, *"10/10 Front-to-Back"*) with visual vitrine browsing.
- **Listening Eras Timeline:** Local-only detection of evolving listening chapters over 3–6 month windows based on artist, genre, and cadence shifts (zero cloud AI calls).
- **Year-over-Year Time Machine:** Compare any two years side-by-side (`2026 vs 2027`) plus calm **"On This Day"** / **"1 Year Ago"** history flashbacks.

### Pillar B — Deeper Music Metadata (MusicBrainz / Discogs Enrichment)
- **Local-Cached Deep Metadata:** Opt-in, rate-limited background enrichment via MusicBrainz (and optional Discogs) caching release years, record labels, country of origin, and canonical release groups locally.
- **Decade & Record Label Breakdowns:** New Listening Lab insights revealing which decades and record labels define your library.
- **Multi-Artist Credit Support:** Properly credit featured artists and collaborations without splitting album ownership or inflating duplicate artist rows.
- **First-Heard & Anniversary Milestones:** Record and surface the exact date you first heard an artist or album, celebrating listening anniversaries and milestone hours.

### Pillar C — Collecto Everywhere & Sync Evolution
- **Linux (`MPRIS2`) & macOS (`MediaRemote` / NowPlaying) Desktop Builds:** Implement OS-specific media bridges behind `desktop-tauri/src-tauri/src/tracking/` (`linux_mpris.rs`, `macos_media.rs`) and add Linux (`.AppImage`/`.deb`) + macOS (`.dmg`) CI targets on the existing Pure Rust + Tauri v2 core.
- **Bidirectional Theme, Preference & Keepsake Sync:** Optionally sync Appearance Studio presets, custom shelves, and Keepsake studio metadata alongside listening history over LAN.
- **Optional User-Owned Encrypted Cloud Snapshot (Google Drive / WebDAV):** Zero Collecto servers — encrypt a snapshot locally with a user-held passphrase (`AES-256-GCM`) and sync to the user's own Drive/WebDAV folder for effortless recovery or away-from-home sync.
- **Optional External Scrobble Bridge (Last.fm / ListenBrainz):** Opt-in outbound scrobbling or one-way ListenBrainz export for users who want Collecto as their accurate source-of-truth tracker feeding public profiles.

### Pillar D — Expanded Offline Social
- **Group Blends (3–6 Friends):** Combine multiple `COLLECTO1:` blend codes offline to generate a group compatibility matrix, shared anthem tracks, and taste awards.
- **Shareable Collector Shelf Cards & Static HTML Export:** Export curated shelves or Keepsake collections as high-res print cards or self-contained offline HTML pages.
- **End-of-Year & Seasonal Collectozine Editions:** Dedicated annual retrospective spreads combining Listening Eras, First-Heard discoveries, Keepsake counts, and year-over-year deltas.
