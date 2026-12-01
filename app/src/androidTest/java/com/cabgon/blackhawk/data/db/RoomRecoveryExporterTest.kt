package com.cabgon.blackhawk.data.db

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.data.preflight.PreflightDb
import com.cabgon.blackhawk.data.preflight.PreflightInspection
import com.cabgon.blackhawk.data.preflight.PreflightItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Recovery uses private fixtures; no production database or session is touched. */
@RunWith(AndroidJUnit4::class)
class RoomRecoveryExporterTest {
    private lateinit var root: File
    private lateinit var source: Context

    @Before
    fun setUp() {
        val target: Context = ApplicationProvider.getApplicationContext()
        root = File(target.cacheDir, "recovery-validation-${UUID.randomUUID()}").apply { mkdirs() }
        source = RecoveryContext(target, File(root, "source"))
    }

    @After
    fun tearDown() {
        check(root.name.startsWith("recovery-validation-"))
        root.deleteRecursively()
    }

    @Test
    fun closedDatabasesAndExtrasRoundTripWithOwnerAndPendingState() = runBlocking {
        seedDatabases()
        val result = RoomRecoveryExporter.export(source, 100)
        assertTrue(result.errors.joinToString(), result.isSuccess)
        assertTrue(RoomRecoveryExporter.verify(result.directory!!).isEmpty())
        val copiedPaths = result.copiedFiles.map { it.relativeTo(result.directory).invariantSeparatorsPath }
        assertTrue(copiedPaths.containsAll(listOf("blackhawk.db", "preflight.db", "preflight_extras/inspection_1.json")))
        assertTrue(source.getDatabasePath("blackhawk.db").exists())
        assertTrue(source.getDatabasePath("preflight.db").exists())

        // Simulate a controlled restore into a separate, closed data directory.
        // This does not overwrite the installed app's real Room files.
        val restored = RecoveryContext(source, File(root, "restored"))
        restoreVerifiedFixture(result, restored)
        val appDb = Room.databaseBuilder(restored, AppDatabase::class.java, "blackhawk.db").build()
        val preflightDb = Room.databaseBuilder(restored, PreflightDb::class.java, "preflight.db").build()
        try {
            assertEquals(12, appDb.openHelper.writableDatabase.version)
            assertEquals(2, preflightDb.openHelper.writableDatabase.version)
            val central = appDb.preflightDao().getInspection(1, "owner-a")!!
            val preflight = preflightDb.dao().getInspection(1, "owner-a")!!
            assertEquals("central-sync", central.inspection.syncId)
            assertEquals("preflight-sync", preflight.inspection.syncId)
            assertTrue(central.inspection.dirty)
            assertTrue(preflight.inspection.dirty)
            assertTrue(preflight.items.single().checked)
            assertEquals(null, preflightDb.dao().getInspection(1, "owner-b"))
            assertEquals("{\"hora24\":\"10:30\"}", File(restored.filesDir, "preflight_extras/inspection_1.json").readText())
        } finally {
            preflightDb.close()
            appDb.close()
        }
    }

    @Test
    fun damagedOrIncompleteSnapshotIsRejectedBeforeRestore() = runBlocking {
        seedDatabases()
        val result = RoomRecoveryExporter.export(source, 101)
        assertTrue(result.isSuccess)
        val originalBytes = source.getDatabasePath("preflight.db").readBytes()
        File(result.directory, "preflight.db").appendBytes(byteArrayOf(1, 2, 3))

        assertFalse(RoomRecoveryExporter.verify(result.directory!!).isEmpty())
        assertTrue(originalBytes.contentEquals(source.getDatabasePath("preflight.db").readBytes()))
        val restored = RecoveryContext(source, File(root, "rejected"))
        assertFalse(restoreVerifiedFixture(result, restored))
        assertFalse(restored.getDatabasePath("preflight.db").exists())
    }

    @Test
    fun duplicateDestinationAndUnwritableRecoveryRootPreserveSource() = runBlocking {
        seedDatabases()
        val result = RoomRecoveryExporter.export(source, 102)
        assertTrue(result.isSuccess)
        val duplicate = RoomRecoveryExporter.export(source, 102)
        assertFalse(duplicate.isSuccess)
        assertTrue(RoomRecoveryExporter.verify(result.directory!!).isEmpty())

        val blocked = RecoveryContext(source, File(root, "blocked"))
        File(blocked.filesDir, "room_recovery").writeText("cannot be a directory")
        val blockedSource = blocked.getDatabasePath("preflight.db").apply {
            parentFile!!.mkdirs()
            writeText("source remains intact")
        }
        val failure = RoomRecoveryExporter.export(blocked, 103)
        assertFalse(failure.isSuccess)
        assertTrue(failure.errors.isNotEmpty())
        assertEquals("source remains intact", blockedSource.readText())
    }

    @Test
    fun missingManifestOrUnlistedFileIsNotAValidSnapshot() = runBlocking {
        seedDatabases()
        val result = RoomRecoveryExporter.export(source, 104)
        assertTrue(result.isSuccess)
        File(result.directory, "unexpected.db").writeText("unlisted")
        assertFalse(RoomRecoveryExporter.verify(result.directory!!).isEmpty())
        File(result.directory, "manifest.json").delete()
        assertFalse(RoomRecoveryExporter.verify(result.directory).isEmpty())
    }

    @Test
    fun interruptedOpenJournalFilesAreRetainedWithoutOpeningTheDatabase() {
        // Simulates files retained after a failed SQLite open. Export must not
        // try to open/recover them, since the original state is the evidence.
        listOf("preflight.db", "preflight.db-wal", "preflight.db-shm", "preflight.db-journal").forEach { name ->
            source.getDatabasePath(name).writeText("recovery evidence for $name")
        }
        val result = RoomRecoveryExporter.export(source, 105)
        assertTrue(result.errors.joinToString(), result.isSuccess)
        assertTrue(RoomRecoveryExporter.verify(result.directory!!).isEmpty())
        result.copiedFiles.forEach { file ->
            assertTrue(file.readBytes().contentEquals(source.getDatabasePath(file.name).readBytes()))
        }
        assertEquals(4, result.copiedFiles.size)
    }

    private suspend fun seedDatabases() {
        val appDb = Room.databaseBuilder(source, AppDatabase::class.java, "blackhawk.db").build()
        val preflightDb = Room.databaseBuilder(source, PreflightDb::class.java, "preflight.db").build()
        try {
            appDb.preflightDao().insertInspection(inspection("central-sync"))
            val id = preflightDb.dao().insertInspection(inspection("preflight-sync"))
            preflightDb.dao().insertItems(listOf(PreflightItem(inspectionId = id, title = "Pending item", orderIndex = 0, checked = true)))
        } finally {
            // Closing checkpoints the WAL and freezes the source file set.
            preflightDb.close()
            appDb.close()
        }
        File(source.filesDir, "preflight_extras").mkdirs()
        File(source.filesDir, "preflight_extras/inspection_1.json").writeText("{\"hora24\":\"10:30\"}")
    }

    private fun inspection(syncId: String) = PreflightInspection(
        fechaEpochMillis = 123,
        matricula = "TEST-RECOVERY",
        nombre = "Test fixture",
        syncId = syncId,
        lastModified = 456,
        dirty = true,
        ownerUid = "owner-a"
    )

    private fun restoreVerifiedFixture(result: RoomRecoveryExporter.Result, target: Context): Boolean {
        val snapshot = result.directory ?: return false
        if (RoomRecoveryExporter.verify(snapshot).isNotEmpty()) return false
        result.copiedFiles.forEach { file ->
            val relative = file.relativeTo(snapshot).invariantSeparatorsPath
            val destination = if (relative.startsWith("preflight_extras/")) {
                File(target.filesDir, relative)
            } else {
                target.getDatabasePath(relative)
            }
            destination.parentFile!!.mkdirs()
            file.copyTo(destination, overwrite = false)
        }
        return true
    }

    private class RecoveryContext(base: Context, private val fixtureRoot: File) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(fixtureRoot, "files").apply { mkdirs() }
        override fun getDatabasePath(name: String): File = File(fixtureRoot, "databases/$name").apply { parentFile!!.mkdirs() }
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
            errorHandler: DatabaseErrorHandler?
        ): SQLiteDatabase = SQLiteDatabase.openDatabase(
            getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler
        )
        override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
    }
}
