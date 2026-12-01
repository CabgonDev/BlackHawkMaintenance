# v5.6.0 Room and Owner Isolation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver app version 5.6.0 with lossless Room migrations, explicit recovery, and strict preflight isolation between accounts.

**Architecture:** Keep `blackhawk.db` and `preflight.db` as separate active databases. Replace destructive migration fallback with explicit SQL migrations for every published schema transition, add an owner column to preflight inspections, and make local queries and Firestore synchronization require the current UID. Logout closes both Room providers and exports a recoverable snapshot before any future destructive action.

**Tech Stack:** Kotlin, Room 2.8.5, KSP schema export, Android instrumentation tests with `MigrationTestHelper`, Firebase Firestore, Gradle 9.9.2.

**Spec:** `AUDIT_VERSIONED_CHECKLIST.md` App v5.6.0 section (Room, migrations and multi-user isolation).

## Global Constraints

- All source edits target `C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance`.
- `C:\Users\t-he-\OneDrive\Desktop\BHM Codex` is backup/recovery-only.
- Never use destructive Room migration fallback; failed migration must remain recoverable.
- Existing `blackhawk.db` and `preflight.db` remain separate until actual usage is documented.
- Legacy preflight rows receive an empty owner UID during migration and remain hidden from authenticated accounts until explicitly recovered; they are never auto-claimed by a new user.
- Existing unrelated `.vscode/` changes remain untracked and untouched.

---

### Task 1: Explicit Room migration graph

**Files:**
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/db/AppDatabase.kt`
- Create/modify: `app/src/main/java/com/cabgon/blackhawk/data/db/AppDbMigrations.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/db/AppDbProvider.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/DbProvider.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightDb.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightEntities.kt`

- [ ] Add explicit migrations `1→3`, `3→4`, `4→5`, `5→6`, `6→7`, `7→8`, `8→9`, `9→10`, `10→11`, and `11→12` for `AppDatabase`; document that schema 2 was never exported and the supported bridge is `1→3`.
- [ ] Rebuild SQLite tables where a column is removed or its affinity changes, preserving rows and indexes; keep the intentional 9→10 chat table removal explicit and documented.
- [ ] Add `ownerUid` with empty default to preflight inspections in both databases, bump `PreflightDb` to v2, and bump `AppDatabase` to v12.
- [ ] Register all migrations and remove both destructive fallback calls.
- [ ] Add close/reset functions to both providers for logout lifecycle control.

### Task 2: Owner-aware local and remote preflight flow

**Files:**
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightDao.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightRepository.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/preflight/PreflightRemoteSync.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/ui/fragments/PreflightListFragment.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/user/AuthStateCleaner.kt`

- [ ] Require a nonblank current UID for every local read, write, update, delete, and dirty-row query; filter all DAO joins through the owner column.
- [ ] Stamp new and pulled rows with the authenticated UID; never auto-assign legacy empty-owner rows.
- [ ] Include owner UID in Firestore payloads, query remote rows by UID, and verify the local owner matches the requested UID before remote update or delete.
- [ ] Close both Room providers from `AuthStateCleaner` after session state is cleared, preserving pending rows for their rightful owner and sidecar files for recovery.

### Task 3: Recovery/export contract

**Files:**
- Create: `app/src/main/java/com/cabgon/blackhawk/data/db/RoomRecoveryExporter.kt`
- Modify: `app/src/main/java/com/cabgon/blackhawk/data/user/AuthStateCleaner.kt`
- Test: `app/src/test/java/com/cabgon/blackhawk/data/db/RoomRecoveryExporterTest.kt`

- [ ] Export a timestamped copy of both Room database files and preflight sidecars to app-private recovery storage before an explicitly requested reset or migration failure handling.
- [ ] Return a structured result with paths and errors; never delete source databases while exporting.
- [ ] Add a JVM test for successful export and partial-copy failure reporting.

### Task 4: Migration and isolation instrumentation tests

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Create: `app/src/androidTest/java/com/cabgon/blackhawk/data/db/RoomMigrationTest.kt`
- Create: `app/src/androidTest/java/com/cabgon/blackhawk/data/preflight/PreflightOwnerIsolationTest.kt`

- [ ] Add Room testing and AndroidX runner dependencies and configure the instrumentation runner.
- [ ] Use `MigrationTestHelper` to open each published AppDatabase schema (1, 3, 4, 5, 6, 7, 8, 9, 10, 11), migrate to v12, and verify inspection, preflight, En Ruta, and dirty/sync columns survive; verify 9→10 chat deletion is intentional.
- [ ] Migrate PreflightDb v1→v2 and verify existing rows survive with empty owner UID.
- [ ] Test two UIDs in one device: pending rows for A remain hidden from B, B sync only uploads B rows, A resumes and retries after logout/login, and remote deletion refuses a mismatched owner.

### Task 5: Version, checklist evidence, and validation

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `AUDIT_VERSIONED_CHECKLIST.md`
- Create: `docs/room-v5.6.0-recovery.md`

- [ ] Set `versionCode` to 560 and `versionName` to `5.6.0 (Hawk)`.
- [ ] Record exact files, commands, test results, schemas, recovery procedure, rollback snapshot, and the continued separate use of both Room databases in the v5.6.0 checklist.
- [ ] Run unit tests, instrumentation migration/isolation tests, `check`, `lint`, debug build, and signed release build when signing properties are available.
- [ ] Install the debug/release artifact on `HYBIROYPDIHYKJIV`, perform the physical test matrix, capture UI/log evidence, and report any blocked cloud-dependent steps.
