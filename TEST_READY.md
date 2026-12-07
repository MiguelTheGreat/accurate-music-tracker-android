# Collecto PC (`desktop-tauri/`) — E2E Test Suite Ready (`TEST_READY.md`)

**Status**: **READY** (Verified by Reviewer: APPROVE, Challenger: APPROVE, Forensic Auditor: CLEAN)

## Canonical Test Runner Commands
Run from the repository root (`/home/antigravity/MiguelTheGreat/accurate-music-tracker-android`):

- **Full E2E Suite (Tiers 1–4, 37 tests)**:
  ```bash
  node desktop-tauri/tests-e2e/run-e2e.mjs
  ```
  or:
  ```bash
  npm --prefix desktop-tauri/tests-e2e test
  ```
- **Individual Tiers**:
  ```bash
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=1   # Feature Coverage (all 18 features + cargo test + npm run build)
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=2   # Boundary & Corner Cases
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=3   # Cross-Feature Combinations
  node desktop-tauri/tests-e2e/run-e2e.mjs --tier=4   # Real-World Application Scenarios
  ```

## Coverage Summary
- **Zero external dependencies**: Uses Node v22 native `node:test`, `node:assert/strict`, `node:crypto`, `node:child_process` + system `cargo`, `npm`, `sqlite3`.
- **All 18 features in `PROJECT.md § Feature Inventory`** covered across 4 tiers (`37 tests` total):
  - **Tier 1 (`tier1_feature_coverage.test.mjs`)**: Individual verification of Features #1–#18, including `cargo test` for `desktop-tauri/src-tauri`, `npm run build` for `desktop-tauri/`, `tauri.conf.json` (`upgradeCode = 9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10`, `perUser`, `collecto-icon.ico`), and `.github/workflows/release-desktop.yml` Tauri cutover.
  - **Tier 2 (`tier2_boundary_cases.test.mjs`)**: Kotlin-compatible AES-256-GCM (12B IV, no AAD, 16B tag) & HMAC-SHA256 (±60s exact clock skew, constant-time), all 4 pairing prefixes (`collecto1://sync`, `COLLECTO-SYNC1:`, `collecto-sync1://`, `COLLECTO-CODE1:`) + `host:port` override, SQLite v4 (`user_version=4`, WAL, FK enforcement, 4 tables, 6 indices), atomic `prefs.json` persistence, session state machine thresholds, accessibility queries, and 0-peer startup.
  - **Tier 3 (`tier3_cross_feature.test.mjs`)**: All 22 Tauri IPC commands & 3 events wired between `src/api/tauri.ts` and `src-tauri/src/lib.rs`, Normalizer → Session → DB pipeline, Persistent Identity → Crypto → Sync, Local DB → IPC → Offline-First UI, and Shell → Theme/Accent preferences.
  - **Tier 4 (`tier4_real_world_scenarios.test.mjs`)**: Reboot/MSI upgrade preserving sync identity without Android re-pair, offline-first immediate local history load, Android ↔ PC pairing & delta sync, and release CI MSI + portable ZIP packaging (`1.0.<commit_count>`).

See `TEST_INFRA.md` for full architecture and 18-feature coverage matrix.
