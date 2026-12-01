# Room v5.6.0 recovery and rollback

Version 5.6.0 keeps `blackhawk.db` and `preflight.db` as separate active Room
databases. `AppDatabase` migrates to schema 12 and `PreflightDb` to schema 2.
The exported schema history has no version 2 for `AppDatabase`; the supported
historical bridge is the explicit 1→3 migration.

Before a migration retry or an explicitly requested reset, call
`RoomRecoveryExporter.export(context)`. It creates an app-private,
timestamped directory under `filesDir/room_recovery/` and copies both SQLite
databases, their WAL/SHM files, and `preflight_extras/` when present. The
source files are never deleted by the exporter. A non-empty `errors` list
blocks any reset and identifies the failed copy.

The 9→10 migration intentionally removes the retired `chat_sessions`,
`chat_messages`, and `chat_sources` tables. All inspection, preflight, En Ruta,
dirty, and synchronization fields are preserved through the migration graph.
Legacy preflight rows receive an empty `ownerUid`; they remain unavailable to
authenticated accounts until an explicit recovery policy assigns them.

Rollback procedure:

1. Stop the app and retain the recovery directory.
2. Restore the database files and sidecars from the latest verified snapshot.
3. Install the previous signed APK and verify the previous Room schema before
   retrying an upgrade.
4. Do not delete a database or sidecar while a migration or export reports an
   error.
