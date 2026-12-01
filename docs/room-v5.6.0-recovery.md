# Room v5.6.0 recovery and rollback

Version 5.6.0 keeps `blackhawk.db` and `preflight.db` as separate active Room
databases. `AppDatabase` migrates to schema 12 and `PreflightDb` to schema 2.
The exported schema history has no version 2 for `AppDatabase`; the supported
historical bridge is the explicit 1→3 migration.

Before a migration retry or an explicitly requested reset, stop all Room and
sidecar writers, close both Room providers, and call
`RoomRecoveryExporter.export(context)` from a worker thread. Never copy a live
database and its WAL as independent files. Logout invalidates the session and
closes both providers before its recovery export. The exporter creates an app-private,
timestamped directory under `filesDir/room_recovery/` and copies both SQLite
databases, their WAL/SHM/rollback-journal files, and `preflight_extras/` when present. The
source files are never deleted by the exporter. It also records each file's
size and SHA-256 in `manifest.json`. Reusing a snapshot timestamp is rejected.
A non-empty `errors` list blocks any reset and identifies the failed copy.
Call `RoomRecoveryExporter.verify(snapshotDirectory)` immediately before a
controlled restore; missing, changed, duplicate, or unlisted files invalidate
the snapshot. Old snapshots without this manifest require separate manual
verification and must not be treated as verified exports.

A source-code ZIP under BHM Codex is not a backup of the physical device's
Room data. The isolated tests below prove the recovery procedure using test
fixtures; they do not establish that a pre-upgrade device snapshot exists.

The 9→10 migration intentionally removes the retired `chat_sessions`,
`chat_messages`, and `chat_sources` tables. All inspection, preflight, En Ruta,
dirty, and synchronization fields are preserved through the migration graph.
Legacy preflight rows receive an empty `ownerUid`; they remain unavailable to
authenticated accounts until an explicit recovery policy assigns them.

Rollback procedure:

1. Stop the app, retain the recovery directory outside any uninstall or app-data
   reset, and make a separate verified copy of its current database state.
2. Verify the complete snapshot manifest. Keep all Room connections and sidecar
   writers closed throughout restore. Restore the complete database/WAL/SHM/journal set
   and matching sidecars together; never mix WAL/SHM files from the current
   installation with the snapshot.
3. To downgrade to 5.5.3, use a **pre-upgrade** snapshot with `AppDatabase` v11
   and `PreflightDb` v1. A snapshot taken after 5.6.0 has v12/v2 schemas and
   cannot be opened by 5.5.3. Installing an older APK alone is not a data rollback.
4. Reopen with the APK compatible with those schemas and verify pending rows,
   owner UID, sync ID, items, and extras before retrying an upgrade.
5. Do not delete a database or sidecar while a migration or export reports an
   error.

`RoomRecoveryExporterTest` creates both databases in an isolated `ContextWrapper`
fixture, closes them after writes, exports and verifies them, copies the verified
snapshot into a different isolated data directory, then reopens Room and checks
the schema versions, pending flags, owner UID, sync IDs, checked items, and JSON
extras. It also tests damaged/missing manifests, file-set mismatch, duplicate
timestamps, and export destination failure. These tests do not read or overwrite
the installed user's databases; there is no automatic destructive reset or
restore action in the product.
