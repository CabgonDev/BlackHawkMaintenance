package com.cabgon.blackhawk.data.db

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.data.preflight.PreflightDb
import com.cabgon.blackhawk.data.preflight.PreflightMigrations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies that every exported AppDatabase schema can reach the current schema
 * without destructive fallback and without losing representative rows.
 *
 * Schema 2 was never exported by the application. The supported historical
 * bridge is therefore 1 -> 3, followed by each exported version through 12.
 */
@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val appHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList()
    )

    @get:Rule
    val preflightHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PreflightDb::class.java,
        emptyList()
    )

    @After
    fun cleanUp() {
        context.deleteDatabase(APP_DATABASE)
        context.deleteDatabase(PREFLIGHT_DATABASE)
    }

    @Test
    fun everyPublishedAppSchemaPreservesRowsThroughVersion12() {
        val publishedVersions = listOf(1, 3, 4, 5, 6, 7, 8, 9, 10, 11)

        publishedVersions.forEach { startVersion ->
            val database = appHelper.createDatabase(databaseName(startVersion), startVersion)
            seedAppSchema(database, startVersion)
            database.close()

            val migrated = appHelper.runMigrationsAndValidate(
                databaseName(startVersion),
                12,
                true,
                *AppDbMigrations.ALL
            )

            assertAppRowsSurvived(migrated, startVersion)
            assertEquals(12, migrated.version)
            migrated.close()
            context.deleteDatabase(databaseName(startVersion))
        }
    }

    @Test
    fun chatTablesAreRemovedOnlyByTheDocumentedNineToTenMigration() {
        val database = appHelper.createDatabase(APP_DATABASE, 9)
        database.execSQL(
            "INSERT INTO chat_sessions (id, title, packageId, createdAt, updatedAt) " +
                "VALUES (1, 'session', 'manual', 10, 11)"
        )
        database.execSQL(
            "INSERT INTO chat_messages (id, sessionId, role, content, createdAt) " +
                "VALUES (1, 1, 'user', 'message', 12)"
        )
        database.execSQL(
            "INSERT INTO chat_sources (id, messageId, manual, page, snippet) " +
                "VALUES (1, 1, 'manual.pdf', 1, 'snippet')"
        )
        database.close()

        val migrated = appHelper.runMigrationsAndValidate(
            APP_DATABASE,
            12,
            true,
            *AppDbMigrations.ALL
        )

        assertFalse(hasTable(migrated, "chat_sessions"))
        assertFalse(hasTable(migrated, "chat_messages"))
        assertFalse(hasTable(migrated, "chat_sources"))
        migrated.close()
    }

    @Test
    fun preflightSchemaOneMigratesToTwoWithoutDroppingRows() {
        val database = preflightHelper.createDatabase(PREFLIGHT_DATABASE, 1)
        database.execSQL(
            "INSERT INTO preflight_inspection " +
                "(id, fechaEpochMillis, matricula, nombre, completed, syncId, lastModified, dirty, originDeviceId) " +
                "VALUES (1, 100, 'XA-001', 'Legacy', 0, 'sync-1', 101, 1, 'device-1')"
        )
        database.execSQL(
            "INSERT INTO preflight_item (id, inspectionId, title, orderIndex, checked) " +
                "VALUES (1, 1, 'Item', 0, 0)"
        )
        database.close()

        val migrated = preflightHelper.runMigrationsAndValidate(
            PREFLIGHT_DATABASE,
            2,
            true,
            PreflightMigrations.MIGRATION_1_2
        )

        val inspection = migrated.query(
            "SELECT ownerUid, matricula, dirty FROM preflight_inspection WHERE id = 1"
        )
        assertTrue(inspection.moveToFirst())
        assertEquals("", inspection.getString(0))
        assertEquals("XA-001", inspection.getString(1))
        assertEquals(1, inspection.getInt(2))
        inspection.close()

        val item = migrated.query("SELECT title FROM preflight_item WHERE inspectionId = 1")
        assertTrue(item.moveToFirst())
        assertEquals("Item", item.getString(0))
        item.close()
        migrated.close()
    }

    private fun seedAppSchema(database: SupportSQLiteDatabase, version: Int) {
        database.execSQL(
            "INSERT INTO preflight_inspection " +
                "(id, fechaEpochMillis, matricula, nombre, completed, syncId, lastModified, dirty, originDeviceId) " +
                "VALUES (1, 100, 'XA-001', 'Preflight', 0, 'preflight-sync', 101, 1, 'device-1')"
        )
        database.execSQL(
            "INSERT INTO preflight_item (id, inspectionId, title, orderIndex, checked) " +
                "VALUES (1, 1, 'Preflight item', 0, 0)"
        )

        seedInspectionTable(database, "inspection_40h", 1, version)
        seedInspectionItemTable(database, "inspection_40h_item", 1, version)

        if (version >= 3) {
            database.execSQL(
                "INSERT INTO en_ruta_status " +
                    "(id, matAeronave, lastEditDate, lastEditTimestamp, lastEditorUserId, categoria, ubicacion, " +
                    "tipoOps, horasVuelo, horasTotales, horasDisponibles, proxInspeccion, motor1Lcf1, motor1Lcf2, " +
                    "motor1Index, motor1Horas, motor2Lcf1, motor2Lcf2, motor2Index, motor2Horas, apuHoras, " +
                    "apuEventos, reportes, isDirty, lastSyncTimestamp) " +
                    "VALUES (1, 'XA-001', '2026-01-01', 104, 'uid-a', 'cat', 'hangar', 'ops', 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 'report', 1, 105)"
            )
            database.execSQL(
                "INSERT INTO en_ruta_recarga " +
                    "(id, enRutaId, folio, recargaLitros, ubicacion, createdAt, isDirty) " +
                    "VALUES (1, 1, 7, 20, 'hangar', 106, 1)"
            )
        }

        if (version >= 4 && version <= 9) {
            database.execSQL(
                "INSERT INTO chat_sessions (id, title, packageId, createdAt, updatedAt) " +
                    "VALUES (1, 'session', 'manual', 10, 11)"
            )
            database.execSQL(
                "INSERT INTO chat_messages (id, sessionId, role, content, createdAt) " +
                    "VALUES (1, 1, 'user', 'message', 12)"
            )
            database.execSQL(
                "INSERT INTO chat_sources (id, messageId, manual, page, snippet) " +
                    "VALUES (1, 1, 'manual.pdf', 1, 'snippet')"
            )
        }

        if (version >= 6) {
            seedInspectionTable(database, "inspection_120h", 120, version)
            seedInspectionItemTable(database, "inspection_120h_item", 120, version)
            seedInspectionTable(database, "inspection_480h", 480, version)
            seedInspectionItemTable(database, "inspection_480h_item", 480, version)
        }
    }

    private fun seedInspectionTable(database: SupportSQLiteDatabase, table: String, id: Int, version: Int) {
        val stateColumns = if (version >= 7) ", state, lastSavedAt, closedAt, closedByUid, closedByFirstLastName" else ""
        val stateValues = if (version >= 7) ", 'draft', 104, NULL, NULL, NULL" else ""
        database.execSQL(
            "INSERT INTO $table " +
                "(id, fechaEpochMillis, matAeronave, hsTotales, supervisorGrade, supervisorSpecialty, " +
                "supervisorFullName, supervisorMatricula, completed$stateColumns, syncId, lastModified, dirty) " +
                "VALUES ($id, 100, 'XA-001', 1.5, 'G', 'S', 'Supervisor', 'SUP-1', 0$stateValues, '$id-sync', 102, 1)"
        )
    }

    private fun seedInspectionItemTable(database: SupportSQLiteDatabase, table: String, id: Int, version: Int) {
        val parent = table.removeSuffix("_item")
        val progressColumn = if (version == 7) ", progressIncluded" else ""
        val progressValue = if (version == 7) ", 1" else ""
        database.execSQL(
            "INSERT INTO $table " +
                "(id, inspectionId, code, shortText, longText, orderIndex, checked, checkedByUid, " +
                "checkedByFirstLastName, checkedAt$progressColumn, lastModified, dirty) " +
                "VALUES ($id, $id, '$id-1', 'Short', 'Long', 0, 0, 'uid-a', 'A User', 103$progressValue, 1, 1)"
        )
        // Keep the local variable above as a reminder that the FK parent is the
        // matching inspection table; Room validates the relation on migration.
        check(parent.isNotBlank())
    }

    private fun assertAppRowsSurvived(database: SupportSQLiteDatabase, startVersion: Int) {
        val preflight = database.query(
            "SELECT matricula, dirty, ownerUid FROM preflight_inspection WHERE id = 1"
        )
        assertTrue(preflight.moveToFirst())
        assertEquals("XA-001", preflight.getString(0))
        assertEquals(1, preflight.getInt(1))
        assertEquals("", preflight.getString(2))
        preflight.close()

        val item = database.query("SELECT title FROM preflight_item WHERE inspectionId = 1")
        assertTrue(item.moveToFirst())
        assertEquals("Preflight item", item.getString(0))
        item.close()

        val inspection40 = database.query(
            "SELECT matAeronave, syncId, dirty FROM inspection_40h WHERE id = 1"
        )
        assertTrue(inspection40.moveToFirst())
        assertEquals("XA-001", inspection40.getString(0))
        assertEquals("1-sync", inspection40.getString(1))
        assertEquals(1, inspection40.getInt(2))
        inspection40.close()

        database.query("SELECT id FROM inspection_40h_item WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
        }

        if (startVersion >= 3) {
            val enRuta = database.query("SELECT matAeronave, isDirty FROM en_ruta_status WHERE id = 1")
            assertTrue(enRuta.moveToFirst())
            assertEquals("XA-001", enRuta.getString(0))
            assertEquals(1, enRuta.getInt(1))
            enRuta.close()

            val recarga = database.query("SELECT folio FROM en_ruta_recarga WHERE id = 1")
            assertTrue(recarga.moveToFirst())
            assertEquals(7, recarga.getInt(0))
            recarga.close()
        }

        if (startVersion >= 6) {
            assertTrue(hasRow(database, "inspection_120h", 120))
            assertTrue(hasRow(database, "inspection_120h_item", 120))
            assertTrue(hasRow(database, "inspection_480h", 480))
            assertTrue(hasRow(database, "inspection_480h_item", 480))
        }
    }

    private fun databaseName(version: Int): String = "migration-v$version.db"

    private fun hasRow(database: SupportSQLiteDatabase, table: String, id: Int): Boolean {
        database.query("SELECT id FROM $table WHERE id = $id").use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun hasTable(database: SupportSQLiteDatabase, table: String): Boolean {
        database.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table)
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    companion object {
        private const val APP_DATABASE = "room-migration-app.db"
        private const val PREFLIGHT_DATABASE = "room-migration-preflight.db"
    }
}
