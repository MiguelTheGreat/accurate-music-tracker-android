# Collecto PC v5.0.1 — Quick-Fix Plan: Per-Website Browser Tracking & Guard Hardening

## Goal Description

Ship an immediate **v5.0.1 Quick-Fix release** ahead of `v5.5.0` to stop Collecto PC from tracking YouTube videos, Facebook Reels/Watch, TikTok, Instagram, Twitch, Reddit, and every random website with HTML5 media. Instead of blanket-tracking an entire browser (`chrome.exe`, `msedge.exe`, `firefox.exe`), Collecto PC will **identify the exact website** playing media and **explicitly ask the user which websites to track** (default-deny / fail-closed).

### Root Causes Identified in the Current Codebase

1. **Metadata Bypass ([`browser_guard.rs`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/domain/browser_guard.rs#L240-L247)):**
   Any browser tab with a non-empty `album` field hits `browser_with_album` and is **auto-tracked even when `browser_tracking_enabled == false`** and even if the user never approved the site.
2. **Blanket Browser-Level Allowlist ([`browser_guard.rs`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/domain/browser_guard.rs#L248-L272), [`controller.rs`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/controller.rs#L238-L244)):**
   Windows GSMTC reports every tab in Chrome/Edge/Firefox/Brave under one AUMID (`chrome.exe`). Approving Chrome approves *every* website inside Chrome — YouTube, Facebook, X/Twitter, Reddit, Netflix, etc.
3. **Unknown App Auto-Allow ([`browser_guard.rs`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/domain/browser_guard.rs#L275-L279)):**
   `MediaSourceCategory::Other` auto-tracks any unknown desktop app that happens to emit `title + artist + album` without asking the user.
4. **Ghost Playtime When Switching From Music Tab → Blocked Video Tab ([`controller.rs`](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/controller.rs#L116-L121)):**
   When a browser switches from an allowed music tab to a blocked site (e.g., Facebook video), `on_session_updated` returns early without pausing/finalizing the previous active session from that browser — leaving the previous song falsely ticking as `PLAYING`.

### Target Architecture (Fail-Closed Website Guard)

```mermaid
flowchart TD
    SMTC["WinRT GSMTC Event\n(aumid, title, artist, album, playback_type)"] --> Cat{"Browser AUMID?\n(Chrome/Edge/Firefox/Brave/Arc...)"}
    Cat -->|"Native Player / Music PWA"| NativeAllow["Allow (unless user blocked)"]
    Cat -->|"Other Unknown App"| OtherCheck{"Explicitly in allowed_apps?"}
    OtherCheck -->|"Yes"| AllowTrack["Feed PlaySessionStateMachine"]
    OtherCheck -->|"No"| PromptApp["Block & Suggest App on Home"]

    Cat -->|"Browser"| Resolve["win_browser_site.rs (on track/session change only)\n1. Fast Win32 EnumWindows + GetWindowTextW\n2. Background-Tab UI Automation (IUIAutomation TabItems + Address Bar)\n3. Normalized Site Domain (e.g. music.youtube.com vs youtube.com vs facebook.com)"]
    Resolve --> SiteDecision{"Site Policy Check"}
    SiteDecision -->|"In allowed_browser_sites"| AllowTrack
    SiteDecision -->|"In blocked_browser_sites\nOR Default Non-Music Denylist\n(facebook.com, youtube.com, tiktok.com, reddit.com...)"| BlockSilent["Block Silently + Soft-Pause Any Prior Active Session from Same Browser"]
    SiteDecision -->|"Unknown / Unapproved Site\n(e.g. music.youtube.com, soundcloud.com, bandcamp.com)"| BlockAndAsk["DO NOT TRACK\n+ Soft-Pause Prior Session\n+ Show Home Prompt:\n'Track music from <Site>?' (Always / Never / Dismiss)"]
```

---

## User Review Required

> [!IMPORTANT]
> **Fail-Closed Default Policy (Strict Opt-In Per Website):**
> - Turning on **Browser Tracking** will **no longer** track every website automatically. Instead, toggling it on opens a **"Which websites should Collecto track?"** checklist where you explicitly choose music websites (e.g., `music.youtube.com`, `open.spotify.com`, `soundcloud.com`, `bandcamp.com`, `music.apple.com`, `listen.tidal.com`, `deezer.com`, or custom domains).
> - **Regular `youtube.com` is strictly separated from `music.youtube.com`** and is **OFF by default** (can still be opted into manually with a warning badge that non-music videos may appear).
> - **Social & video platforms** (`facebook.com`, `instagram.com`, `tiktok.com`, `x.com`, `twitter.com`, `reddit.com`, `twitch.tv`, `netflix.com`, `disneyplus.com`, `primevideo.com`, `hulu.com`, `vimeo.com`, `bilibili.com`) are **silently blocked by default** so scrolling feeds never spams permission prompts — while still remaining visible & overridable under **Settings → Detected Media Sessions**.
> - If a browser site cannot be identified with confidence (e.g., minimized incognito window with stripped title), Collecto **fails closed (does not track)** rather than guessing.

> [!NOTE]
> **Zero Database Schema Changes & 100% Android v5.0.0 Compatibility:**
> All new website allowlist/blocklist fields live in `%LOCALAPPDATA%\Collecto\prefs.json` with `#[serde(default)]` backward-compatibility. Existing SQLite v4 history and Android LAN sync are completely untouched.

---

## Proposed Changes

### Component 1 — Native Windows Browser Website Resolver (`desktop-tauri/src-tauri/`)

#### [MODIFY] [Cargo.toml](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/Cargo.toml)
Add Windows Win32 UI/Window & UI Automation feature flags under `[target.'cfg(windows)'.dependencies]` for the `windows` crate (already pinned at `0.58`):
- `"Win32_Foundation"`
- `"Win32_UI_WindowsAndMessaging"` (`EnumWindows`, `GetWindowTextW`, `GetWindowThreadProcessId`, `IsWindowVisible`)
- `"Win32_System_Threading"` (`OpenProcess`, `QueryFullProcessImageNameW`)
- `"Win32_UI_Accessibility"` (`IUIAutomation`, `CUIAutomation`, `UIA_TabItemControlTypeId`, `UIA_EditControlTypeId`)
- `"Media"` (`MediaPlaybackType`)

#### [NEW] [win_browser_site.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/win_browser_site.rs)
Lightweight, event-driven browser site resolver (invoked **only** when a `Browser` SMTC session updates its track title/artist or every ~3s if unresolved — zero heavy continuous polling):
- **Portable Pure-Rust Site Parser (`parse_site_from_tab_title` & `normalize_site_domain`):**
  - Parses standard browser tab title suffixes & URLs into canonical `(site_domain, site_display_name)`:
    - `"Song - YouTube Music"` → `("music.youtube.com", "YouTube Music")`
    - `"Video - YouTube"` → `("youtube.com", "YouTube")`
    - `"(1) Watch | Facebook"` / `"... - Facebook"` → `("facebook.com", "Facebook")`
    - `"... • Spotify"` / `"Spotify – Web Player"` → `("open.spotify.com", "Spotify Web")`
    - `"... on SoundCloud"` / `"... | SoundCloud"` → `("soundcloud.com", "SoundCloud")`
    - `"... | Bandcamp"` → `("bandcamp.com", "Bandcamp")`
    - `"... - Apple Music"` → `("music.apple.com", "Apple Music Web")`
    - `"... - TIDAL"` → `("listen.tidal.com", "TIDAL Web")`
    - `"... - Deezer"` → `("deezer.com", "Deezer Web")`
    - `"... - Twitch"` → `("twitch.tv", "Twitch")`
    - `"... - Instagram"`, `"... | TikTok"`, `"... / X"`, `"... : r/..."` / `"Reddit"`, `"Netflix"`, `"Vimeo"`, `"Bilibili"`, `"Kick"`, `"Disney+"`, `"Prime Video"`
  - Extracts bare domain from full URL strings (e.g., `https://music.youtube.com/watch?v=...` → `music.youtube.com`, stripping `www.` so `www.youtube.com` → `youtube.com`, `www.facebook.com` → `facebook.com`).
- **Windows Resolution Pipeline (`#[cfg(windows)] resolve_browser_site(aumid, track_title, artist)`):**
  1. **Pass 1 — Fast Win32 Top-Level Window Scan (`< 1 ms`):** Enumerate visible windows belonging to the matching browser executable (`chrome.exe`, `msedge.exe`, `brave.exe`, `firefox.exe`, `opera.exe`, `vivaldi.exe`, `arc.exe`). Match window titles containing `track_title` (case-insensitive) and parse the site suffix.
  2. **Pass 2 — Background-Tab UI Automation Scan (`IUIAutomation`, only if Pass 1 finds no match — e.g. music playing in a background tab):** Query `UIA_TabItemControlTypeId` descendants of the browser window(s) to read background tab names (e.g., `"Song Name - YouTube Music"` or `"Video - YouTube"`), match the tab containing `track_title`, and parse its site. If the active tab matches and its title lacks a known suffix, inspect the address bar (`UIA_EditControlTypeId`) to extract the exact host domain (supporting custom sites like `nts.live`, `mixcloud.com`, `radio.garden`).
  3. **In-Memory Cache:** Cache `(aumid, title, artist) -> Option<ResolvedBrowserSite>` so repeated 250ms timeline updates incur **zero** Win32/UIA calls!

#### [MODIFY] [tracking/mod.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/mod.rs) & [win_smtc.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/win_smtc.rs)
- Extend `SessionSnapshot` with:
  - `pub playback_type: Option<String>` (`"MUSIC"` | `"VIDEO"` | `"UNKNOWN"`, read from `props.PlaybackType()`)
  - `pub browser_site_domain: Option<String>` (e.g. `"music.youtube.com"`, `"youtube.com"`, `"facebook.com"`)
  - `pub browser_site_name: Option<String>` (e.g. `"YouTube Music"`, `"YouTube"`, `"Facebook"`)
- In `win_smtc.rs`, when `BrowserMediaGuard::classify_source(&aumid).0 == MediaSourceCategory::Browser`, call `win_browser_site::resolve_browser_site(...)` (cached by `(aumid, title, artist)`).

---

### Component 2 — Fail-Closed Website Guard, Preferences & Ghost-Play Fix (`desktop-tauri/src-tauri/`)

#### [MODIFY] [preferences.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/db/preferences.rs)
Add backward-compatible (`#[serde(default)]`) browser website preferences:
- `pub allowed_browser_sites: BTreeSet<String>` (default empty — user explicitly picks sites!)
- `pub blocked_browser_sites: BTreeSet<String>` (default empty — user-dismissed/never-track sites on top of built-in social/video denylist)
- `pub browser_site_onboarding_seen: bool` (default `false` — triggers the quick "Which websites should Collecto track?" prompt the first time browser media is seen or browser tracking is enabled)
- Update `rescue_from_partial_json` and unit tests so legacy `prefs.json` upgrades cleanly and preserves sync identity.

#### [MODIFY] [browser_guard.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/domain/browser_guard.rs)
Overhaul `BrowserMediaGuard::evaluate(...)` into a **strict fail-closed website guard**:
1. **Remove the `browser_with_album` bypass** (line 240) and **remove the `other_with_full_metadata` auto-allow** (line 276) so unapproved browsers and unknown apps NEVER sneak past user consent.
2. **Add `DEFAULT_BLOCKED_BROWSER_SITES`:**
   `facebook.com`, `fb.com`, `instagram.com`, `tiktok.com`, `x.com`, `twitter.com`, `reddit.com`, `twitch.tv`, `kick.com`, `netflix.com`, `disneyplus.com`, `primevideo.com`, `hulu.com`, `max.com`, `vimeo.com`, `dailymotion.com`, `bilibili.com`, `youtube.com` (strictly distinct from `music.youtube.com`).
3. **Website-aware `Browser` decision matrix:**
   - Normalize `browser_site_domain` (strip `www.`, lowercase).
   - If `site` is explicitly in `allowed_browser_sites`:
     - Allow (still applying `AdAndPlaceholderFilter` so Spotify Free / YT Music audio ads stay blocked).
     - If `site == "youtube.com"`, also apply `passes_strict_browser_music_filter` to filter out tutorials/podcasts/gameplay even when the user opted into YouTube.
   - Else if `site` is in `blocked_browser_sites`:
     - Reject silently (`reason: "browser_site_blocked"`, `suggest_allowlist: false`).
   - Else if `site` is in `DEFAULT_BLOCKED_BROWSER_SITES` (e.g., `facebook.com`, `youtube.com`, `tiktok.com`):
     - Reject silently (`reason: "browser_site_non_music_default"`, `suggest_allowlist: false`) — zero prompt spam while scrolling Facebook or watching YouTube!
   - Else if `site` is resolved (e.g., `music.youtube.com`, `open.spotify.com`, `soundcloud.com`, `bandcamp.com`, `mixcloud.com`):
     - **Reject (fail closed)** (`reason: "browser_site_approval_required"`, **`suggest_allowlist: true`**) so Collecto asks the user: *"Track music from YouTube Music (`music.youtube.com`)?"*
   - Else (`site` is `None` / unresolved):
     - **Reject (fail closed)** (`reason: "browser_site_unidentified"`, `suggest_allowlist: false`) — never guess and track mystery browser audio!
4. Keep existing unit tests updated and add comprehensive tests proving:
   - `youtube.com` and `facebook.com` are rejected even with non-empty `album` and `browser_tracking_enabled = true`.
   - `music.youtube.com` is NOT tracked until explicitly added to `allowed_browser_sites`, and triggers `suggest_allowlist = true` with site metadata.
   - Once `music.youtube.com` is added to `allowed_browser_sites`, `music.youtube.com` tracks cleanly while `youtube.com` and `facebook.com` in the exact same `chrome.exe` stay blocked.

#### [MODIFY] [controller.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/tracking/controller.rs)
1. **Fix Ghost Playtime Bug:** In `on_session_updated`, if `!decision.allowed` AND the currently active `now_tracking` session matches `event.aumid`, immediately transition that active session to `Paused` (or finalize it) so switching from a music tab to a YouTube/Facebook video stops the music timer immediately!
2. **Site-Level Suggestions & Detected Sessions:**
   - Extend `SuggestedDesktopApp` with `site_domain: Option<String>` and `site_name: Option<String>` so the Home suggestion banner asks about the **website** (e.g. `music.youtube.com` in Chrome) instead of blanket-approving `chrome.exe`.
   - Extend `DetectedDesktopSession` with `site_domain: Option<String>`, `site_name: Option<String>`, and `decision_reason: String` so Settings shows *exactly* which website each browser session is playing and why it was allowed or blocked.
   - Add `allow_browser_site(domain)`, `block_browser_site(domain)`, and `remove_browser_site(domain)` methods on `TrackingController` (re-evaluating any matching live browser session immediately upon approval/removal!).
   - Stop `approve_suggested_app("chrome.exe")` from blanket-enabling all websites; browser approvals always operate per-website.

---

### Component 3 — IPC Commands & TypeScript API (`desktop-tauri/`)

#### [MODIFY] [ipc.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/ipc.rs), [lib.rs](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src-tauri/src/lib.rs), & [api/tauri.ts](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/api/tauri.ts)
Expose typed camelCase IPC commands:
- `allow_browser_site(domain: String)` — adds domain to `allowedBrowserSites`, removes from `blockedBrowserSites`, sets `browserTrackingEnabled = true`, re-evaluates active sessions, emits `tracking://state-changed`.
- `block_browser_site(domain: String)` — adds domain to `blockedBrowserSites`, removes from `allowedBrowserSites`, immediately stops tracking if that site was playing, emits `tracking://state-changed`.
- `remove_browser_site(domain: String)` — removes domain from both allow/block sets (returning it to prompt/default behavior).
- `set_allowed_browser_sites(sites: Vec<String>)` — bulk save from the **"Which websites should Collecto track?"** quick-pick onboarding modal & Settings checklist.
- Update `SuggestedAppDto`, `DetectedSessionDto`, and `DesktopPreferences` in both `ipc.rs` and `api/tauri.ts` with `siteDomain`, `siteName`, `allowedBrowserSites`, `blockedBrowserSites`, and `browserSiteOnboardingSeen`.

---

### Component 4 — "Which Websites Should Collecto Track?" UI (`desktop-tauri/src/`)

#### [NEW] [BrowserSitePickerModal.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/components/BrowserSitePickerModal.tsx)
Clean, focused modal triggered on first browser media detection (if `!browserSiteOnboardingSeen`) or when toggling **Browser Tracking** ON in Settings:
- Headline: **"Which websites should Collecto track?"**
- Subtitle: *"Collecto blocks YouTube, Facebook, TikTok, and social/video sites by default. Pick only the websites where you listen to music."*
- 1-click toggle cards for curated music websites:
  - `YouTube Music` (`music.youtube.com`)
  - `Spotify Web` (`open.spotify.com`)
  - `Apple Music Web` (`music.apple.com`)
  - `SoundCloud` (`soundcloud.com`)
  - `Bandcamp` (`bandcamp.com`)
  - `TIDAL Web` (`listen.tidal.com`)
  - `Deezer` (`deezer.com`)
  - `YouTube (Videos)` (`youtube.com` — unchecked by default with muted badge *"May include non-music videos"*)
- Custom website domain input (`+ Add another site`, e.g. `mixcloud.com`, `nts.live`).
- Buttons: **"Save Websites"** and **"Don't Track Browsers"**.

#### [MODIFY] [HomeScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/HomeScreen.tsx)
- Upgrade the **Smart Allowlist Banner** so when `suggestedApps[0].siteDomain` is present, it asks specifically about that **website**:
  - Title: `Track music from YouTube Music (music.youtube.com)?`
  - Subtitle: `Detected "<Track Title>" in Google Chrome`
  - Actions: **[Always Track Site]** (`allowBrowserSite`), **[Never Track]** (`blockBrowserSite`), **[Dismiss]** (`dismissSuggestedApp`).

#### [MODIFY] [SettingsScreen.tsx](file:///home/antigravity/MiguelTheGreat/accurate-music-tracker-android/desktop-tauri/src/screens/SettingsScreen.tsx)
- Upgrade **Detected Windows Media Sessions** to display the detected website badge next to browser sessions (e.g., `Google Chrome · youtube.com — Blocked (Non-music video site)` or `Google Chrome · music.youtube.com — Tracked`) with 1-click **Track Site** / **Block Site** buttons instead of blanket-allowing `chrome.exe`.
- Replace the raw binary browser toggle under **Tracking Sources** with a dedicated **Browser Websites** manager:
  - Button: **"Choose Websites to Track…"** (opens `BrowserSitePickerModal`)
  - Active **Allowed Websites** chips (with `×` remove) + **Blocked Websites** chips (with `×` unblock) + custom domain add box.
  - Helpful tip noting that installing YouTube Music / Spotify as a browser App (PWA) isolates it cleanly from normal tabs.

---

## Verification Plan

### Automated Tests
1. **Rust Unit & Integration Tests:**
   ```bash
   cd desktop-tauri/src-tauri && cargo test
   ```
   Verify new tests covering:
   - `win_browser_site::tests`: tab title parsing & URL normalization for `music.youtube.com` vs `youtube.com`, `facebook.com`, `open.spotify.com`, `soundcloud.com`, `bandcamp.com`, `music.apple.com`, `twitch.tv`, `tiktok.com`, `reddit.com`.
   - `browser_guard::tests`: fail-closed behavior when site is unknown, `youtube.com` & `facebook.com` blocked even with `album` present and `browser_tracking_enabled = true`, `music.youtube.com` prompts (`suggest_allowlist = true`) until added to `allowed_browser_sites`, then tracks cleanly.
   - `controller::tests`: switching a `chrome.exe` session from an allowed `music.youtube.com` track to a blocked `facebook.com` video immediately pauses/finalizes the music session with zero ghost playtime.
   - `preferences::tests`: backward-compatible deserialization of v5.0 `prefs.json` + preservation of `device_id` and `shared_secret_base64_url`.
2. **Frontend Build & Typecheck:**
   ```bash
   cd desktop-tauri && npm run build
   ```
3. **Full E2E Verification Suite:**
   ```bash
   node desktop-tauri/tests-e2e/run-e2e.mjs
   ```

### Manual Verification (Windows 11)
1. Open Chrome/Edge with **YouTube (`youtube.com`)**, **Facebook Reels (`facebook.com`)**, and **YouTube Music (`music.youtube.com`)** open in separate tabs.
2. Play a **Facebook video** and a **regular YouTube video** → verify Collecto stays `IDLE`, records **zero** plays, and does not spam prompts.
3. Play a song on **YouTube Music (`music.youtube.com`)** → verify Collecto does **not** track automatically yet, and displays the Home prompt: *"Track music from YouTube Music (`music.youtube.com`)?"*.
4. Click **Always Track Site** → verify the song immediately starts tracking (even when `music.youtube.com` is moved to a background tab while browsing other tabs!).
5. Pause YouTube Music and play a **YouTube video** or **Facebook video** in the same browser → verify Collecto immediately pauses/stops tracking the previous song and ignores the video.
6. Verify **Settings → Browser Websites** allows adding/removing custom music domains and blocking/unblocking sites cleanly.
