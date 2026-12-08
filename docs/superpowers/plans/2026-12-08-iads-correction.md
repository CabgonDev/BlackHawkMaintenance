# IADS correction implementation plan

**Goal:** Integrate the approved 4,610 IADS PDFs with existing page search, download/cache and offline package checks; verify every physical source PDF in Storage.

**Architecture:** Retain RAGIndex, LocalRetriever, result UI, PDF viewer and ManualCache. Use one Moshi catalogue resolver with a bundled IADS baseline and eligible persisted/remote overrides. Keep old clients compatible by publishing the new catalogue at `iads/manuals/workpackages_manifest.json`, leaving legacy `manifest.json` intact.

**Spec:** Approved report at `C:\Users\t-he-\.codex\outputs\bhm-iads-review-2026-12-08\Informe-IADS.md`, followed by explicit user authorization to implement, verify Storage and upload missing PDFs.

**Constraints:** Edit directly in the real project. Backup-only directory: `C:\Users\t-he-\OneDrive\Desktop\BHM Codex`. Preserve unrelated untracked files, accounts and installed production data. No new search architecture. No secret output. Cloud writes use object-generation preconditions and backups for replacements. No global Git reset/revert/clean.

## Task 1 — Recovery and progress

- [x] Archive the real working tree before edits, verify archive listing and SHA256.
- [x] Work on branch `fix/iads-correction-20261208` in the real checkout, respecting the direct-edit preference.
- [x] Maintain visible task statuses and evidence in `app/build/audit-iads-correction`.

## Task 2 — Source and Storage integrity

**Files:** `tools/upload_iads_to_storage.py`, meaningful fixture tests, audit outputs.

- [x] Compare every source PDF to cloud object content checksums and length, with bounded concurrency.
- [x] Upload missing objects with `if_generation_match=0`; back up bytes and metadata before any conditional replacement.
- [x] Verify all 4,610 approved WPs plus physical extra `loepwp.pdf`; report it separately from the search corpus.

## Task 3 — Compatible assets

**Files:** `build_fts_index.py`, IADS generator wrappers, `tools/generate_iads_manuals_json.py`, fixture tests, IADS JSON/DB assets.

- [x] Add failing real-PDF tests for allowlist, page coordinates, canonical paths and preservation on failed rebuild.
- [x] Generate atomically using exactly source manifest `status=done`; retain one-based PDF page numbers and `pages_fts(text,page,manual)`.
- [x] Add WP/title search terms to page text. Audit text extraction coverage.
- [x] Generate deterministic catalogue version `2026120801`, package `IADS`, complete sizes and SHA256, valid titles and existing source IDs.
- [x] Replace obsolete metadata-only DB only after successful full generation; logical DB name `blackhawk_iads_fts.db`.

## Task 4 — Unified Android catalogue

**Files:** `PackageManager.kt`, `ManualCatalogStore.kt`, `ManualUpdateManager.kt`, `RAGIndex.kt`, tests; remove unused alternate loader/index/cache.

- [x] Reproduce stale catalogue, SHA null and missing persisted fallback with regression tests.
- [x] Resolve complete bundled IADS baseline, ignore older IADS catalogue, preserve eligible OTA precedence and Sikorsky fallback.
- [x] Use resolver for downloads and offline checks; save effective IADS catalogue only after all downloads succeed.
- [x] Read dedicated IADS remote catalogue; cap IADS at 4 MiB and retain Sikorsky 50,000 bytes.
- [x] Reject incompatible local search schema before declaring search ready.

## Task 5 — Navigation

**Files:** `MainActivity.kt`, `ManualsFragment.kt`, focused policy/test if needed.

- [x] Hide Manuales for IADS and guard direct navigation, saved section and restored history; keep Sikorsky visible.
- [x] Avoid loading all WPs into a hidden Manuals screen restored by Android.

## Task 6 — Verification and publication

- [x] Run Python fixture tests, catalogue/JVM tests, Android build/lint and independent diff review.
- [x] Verify generated SQLite schema, actual content queries, PDF paths/pages, count and source hashes.
- [x] Back up cloud catalogue/channel before publication. Publish unique compatible index and dedicated catalogue, verify readback, update only the IADS index field with concurrency protection.
- [x] Validate on physical ADB target `HYBIROYPDIHYKJIV` using isolated dev application and local Firebase emulators; preserve production installation.
- [x] Exercise real search, exact page opening, restored navigation and offline restart. Record which scenarios were fully exercised and any limitation.
- [x] Produce final change/evidence/recovery report; leave source reviewable on the task branch.

## Execution ledger

- Backup verified: `pre-iads-correction-20261208-112736/proyecto-antes.tar.gz`, SHA256 `12DD8D76296D88FAB0273F9D15D54ECB748C3F459983587E07367A862C6093B5`.
- Ruling: Use dedicated remote catalogue plus bundled fallback to avoid breaking older clients with the expanded manifest.
- Ruling: Upload `loepwp.pdf` as requested for physical-directory completeness, while preserving the approved 4,610-WP search allowlist.
- Ruling: Edit in place on a task branch, honoring the user's project-boundary preference instead of creating a source copy/worktree elsewhere.
- User confirmed the full offline package, with a size warning before IADS download on any network. Downloads retain the existing eager package behavior; the warning explains that every PDF is required for complete offline use.
- Storage verification complete: 4,611 physical PDFs match server size/MD5/CRC32C and SHA metadata; missing loepwp.pdf uploaded; one stale metadata SHA repaired after exact object backup.
- Regenerated catalogue: 4,610 entries, 1,594,474 bytes, complete byte sizes and SHA-256. Final DB: 30,170 searchable pages, no blank/unsearchable PDFs, 65,265,664 bytes; SHA256 8d6aa763989d705b8fc813b4a8d980278de8f409b23ec9611781f823022fcde5.
- Review fixed invalid root restoration without disturbing untagged child screens, IADS result identity and recovery of the PDF backup matching the installed catalogue after a partial update.
- Tests completed so far: 19 Python checks; 144 JVM checks; physical device 5 catalogue/result integration checks. End-to-end real corpus acceptance is running on emulator and physical dev app.

- Final: Production/dev builds and lint approved; signed production APK installed and SHA verified; only the IADS channel field activated. Spanish offline query and selected PDF verified on the physical target.
