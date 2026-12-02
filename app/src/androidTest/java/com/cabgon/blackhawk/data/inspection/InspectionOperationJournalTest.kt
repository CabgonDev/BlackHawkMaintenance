package com.cabgon.blackhawk.data.inspection

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InspectionOperationJournalTest {
    private lateinit var directory: File
    private lateinit var journal: InspectionOperationJournal

    @Before fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        directory = File(context.cacheDir, "journal-fixture-${UUID.randomUUID()}").apply { mkdirs() }
        journal = InspectionOperationJournal(directory, "inspection_40h", "fixture-owner")
    }

    @After fun tearDown() {
        directory.setWritable(true, false)
        directory.deleteRecursively()
    }

    @Test fun writesRoundTripAndRemovalIncludesAtomicSidecars() {
        val operation = record("create")
        journal.write(operation)
        assertEquals("fixture-id", journal.records().single().getString("id"))
        val base = directory.listFiles()!!.single()
        File("${base.path}.bak").writeText(operation.toString())
        File("${base.path}.new").writeText(operation.toString())
        journal.remove(operation)
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun aCorruptRecordForThisOwnerIsRetainedAndBlocksReplay() {
        journal.write(record("create"))
        val base = directory.listFiles()!!.single()
        base.writeText("{truncated")
        assertThrows(IOException::class.java) { journal.records() }
        assertTrue(base.exists())
    }

    @Test fun anotherAccountsCorruptRecordCannotBlockThisAccount() {
        val other = InspectionOperationJournal(directory, "inspection_40h", "another-owner")
        other.write(record("create", uid = "another-owner"))
        val foreignFile = directory.listFiles()!!.single().apply { writeText("{truncated") }
        journal.write(record("create"))
        assertEquals("fixture-owner", journal.records().single().getString("uid"))
        assertEquals("{truncated", foreignFile.readText())
    }

    @Test fun syntacticallyValidButIncompleteCreationCannotReserveAnotherIdentity() {
        val operation = record("create")
        journal.write(operation)
        val base = directory.listFiles()!!.single()
        operation.remove("fingerprint")
        base.writeText(operation.toString())
        assertThrows(IOException::class.java) { journal.records() }
        assertTrue(base.exists())
    }

    @Test fun anInterruptedWriteCanRecoverFromItsBackupWithoutTheBaseFile() {
        journal.write(record("create"))
        val base = directory.listFiles()!!.single()
        assertTrue(base.renameTo(File("${base.path}.bak")))
        assertEquals("fixture-id", journal.records().single().getString("id"))
        assertTrue(base.isFile)
    }

    @Test fun failedCreationJournalRemovalNeverRemovesTheDeletionTombstone() {
        journal.write(record("create"))
        journal.write(record("delete"))
        // The process owns these real files but cannot remove them while the directory is read-only.
        assertTrue(directory.setWritable(false, false))
        try {
            assertThrows(IOException::class.java) { journal.completeDeletion(record("delete")) }
            assertTrue(directory.listFiles()!!.any { it.name.endsWith("-delete.json") })
            assertTrue(directory.listFiles()!!.any { it.name.endsWith("-create.json") })
        } finally { directory.setWritable(true, false) }
        journal.completeDeletion(record("delete"))
        assertTrue(journal.records().isEmpty())
    }

    private fun record(kind: String, uid: String = "fixture-owner") = JSONObject().apply {
        put("uid", uid); put("collection", "inspection_40h"); put("id", "fixture-id"); put("kind", kind)
        if (kind == "create") {
            put("fingerprint", "a".repeat(64)); put("header", JSONObject())
            put("items", JSONArray().put(JSONObject().put("orderIndex", 0)))
        }
    }
}
