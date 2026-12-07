# Collecto PC (`desktop-tauri/`) — E2E Test Infrastructure (`TEST_INFRA.md`)

## 1. Test Philosophy
- **Requirement-Driven & Opaque-Box**: Every test is derived strictly from `PROJECT.md § Feature Inventory` (all 18 features) and `PROJECT.md § Interface Contracts`.
- **Zero-Dependency Native Harness**: Built on Node v22 (`node:test`, `node:assert/strict`, `node:crypto`, `node:child_process`) + system `cargo`, `npm`, and `sqlite3`. No external `npm install` is required to run the E2E suite.
- **Real-Artifact Verification**: Tests execute against the actual `desktop-tauri/` Rust crate (`cargo test`), React/TypeScript frontend (`npm run build`), SQLite v4 database schema, `prefs.json` persistent identity, Tauri v2 packaging (`tauri.conf.json`, `icons/`), and CI workflow (`.github/workflows/release-desktop.yml`).
- **4-Tier Methodology**:
  - **Tier 1 — Feature Coverage**: Individual verification of all 18 features in `PROJECT.md`.
  - **Tier 2 — Boundary & Corner Cases**: Clock skew (±60s), debounce/idle/skip/stall/overrun thresholds, 10s overlap window, empty/corrupt DB, oversized thumbnails, offline/0-peer startup.
  - **Tier 3 — Cross-Feature Combinations**: Normalizer → Session Engine → SQLite, Persistent Identity → Crypto/Pairing → Sync, Local DB → IPC → Offline-First UI, Shell → Theme/Accent IPC, All 22 IPC commands + 3 events wiring.
  - **Tier 4 — Real-World Application Scenarios**: Reboot/MSI upgrade preserving sync identity without Android re-pair, offline-first immediate local history load, Android ↔ PC delta sync & live presence, release CI MSI + portable ZIP cutover.

## 2. Directory Layout
```text
desktop-tauri/tests-e2e/
├── package.json                          # "type": "module", "scripts": { "test": "node run-e2e.mjs" }
├── run-e2e.mjs                           # Top-level runner invoking Tiers 1–4 via `node --test`
├── helpers/
│   ├── paths.mjs                         # Repo root, desktop-tauri/, src-tauri/, src/, workflow paths
│   ├── crypto_oracle.mjs                 # Kotlin-compatible AES-256-GCM, HMAC-SHA256, 4 pairing prefixes
│   ├── sqlite_oracle.mjs                 # SQLite v4 schema & prefs.json persistent identity helpers
│   └── runner.mjs                        # Safe execSync wrappers for cargo test, npm build, sqlite3
├── tier1_feature_coverage.test.mjs       # Tier 1: All 18 features individually verified
├── tier2_boundary_cases.test.mjs         # Tier 2: Boundary & corner cases
├── tier3_cross_feature.test.mjs          # Tier 3: Cross-feature combinations
└── tier4_real_world_scenarios.test.mjs   # Tier 4: Real-world end-to-end user journeys
```

## 3. Canonical Test Runner Commands
- **Full Suite (Tiers 1–4)**:
  ```bash
  node desktop-tauri/tests-e2e/run-e2e.mjs
  ```
  or:
  ```bash
  npm --prefix desktop-tauri/tests-e2e test
  ```
- **Single Tier**:
  ```bash
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=1
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=2
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=3
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=4
  ```

## 4. 18-Feature Coverage Matrix

| # | Feature (`PROJECT.md`) | Milestone | Tier 1 | Tier 2 | Tier 3 | Tier 4 |
|---|---|---|---|---|---|---|
| 1 | Metadata Normalizer & Ad Filter | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 2 | Play Session State Machine | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 3 | BrowserMediaGuard | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 4 | Listening Insights & Overlap Deduplicator | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 5 | SQLite v4 Database & `prefs.json` | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 6 | In-Process WinRT SMTC Tracking | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 7 | LAN Sync Crypto & Pairing | M2 | `tier1` | `tier2` | `tier3` | `tier4` |
| 8 | LAN Sync HTTP/WS Server, Client & mDNS | M2 | `tier1` | `tier2` | `tier3` | `tier4` |
| 9 | Liquid Glass Design System & Shell | M3 | `tier1` | `tier2` | `tier3` | `tier4` |
| 10 | Home Screen | M3 | `tier1` | `tier2` | `tier3` | `tier4` |
| 11 | Stats Screen | M3 | `tier1` | `tier2` | `tier3` | `tier4` |
| 12 | Sync Screen | M3 | `tier1` | `tier2` | `tier3` | `tier4` |
| 13 | Settings Screen | M3 | `tier1` | `tier2` | `tier3` | `tier4` |
| 14 | Tauri v2 IPC, Tray, Startup & Packaging | M4 | `tier1` | `tier2` | `tier3` | `tier4` |
| 15 | E2E Verification & CI Cutover | M5 | `tier1` | `tier2` | `tier3` | `tier4` |
| 16 | Persistent Sync Identity Across Reboots/Updates | M1 | `tier1` | `tier2` | `tier3` | `tier4` |
| 17 | Auto-Sync on Startup / After Update | M2, M4 | `tier1` | `tier2` | `tier3` | `tier4` |
| 18 | Offline-First Immediate Local History Load | M3, M4 | `tier1` | `tier2` | `tier3` | `tier4` |
