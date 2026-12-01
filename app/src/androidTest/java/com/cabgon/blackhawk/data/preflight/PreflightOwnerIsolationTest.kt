package com.cabgon.blackhawk.data.preflight

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies that consecutive accounts cannot read, mutate, or sync one another's rows. */
@RunWith(AndroidJUnit4::class)
class PreflightOwnerIsolationTest {

    private lateinit var database: PreflightDb
    private lateinit var dao: PreflightDao

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PreflightDb::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.dao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun pendingRowsRemainVisibleOnlyToTheirOwnerAfterAccountSwitch() = runBlocking {
        val accountA = insertInspection("uid-a", "A-001", 1)
        val accountB = insertInspection("uid-b", "B-001", 2)

        val aRows = dao.getDirtyInspections("uid-a")
        val bRows = dao.getDirtyInspections("uid-b")

        assertEquals(listOf(accountA), aRows.map { it.inspection.id })
        assertEquals(listOf(accountB), bRows.map { it.inspection.id })
        assertTrue(dao.getDirtyInspections("uid-c").isEmpty())
        assertEquals(listOf(accountA), dao.observeInspections("uid-a").first().map { it.inspection.id })
        assertEquals(listOf(accountB), dao.observeInspections("uid-b").first().map { it.inspection.id })
    }

    @Test
    fun mismatchedOwnerCannotReadOrDeleteAnotherAccountsInspection() = runBlocking {
        val accountA = insertInspection("uid-a", "A-002", 10)

        assertEquals(null, dao.getInspection(accountA, "uid-b"))
        assertEquals(null, dao.getInspectionBySyncId("sync-10", "uid-b"))

        dao.deleteInspection(accountA, "uid-b")
        assertEquals("A-002", dao.getInspection(accountA, "uid-a")?.inspection?.matricula)

        dao.deleteInspection(accountA, "uid-a")
        assertEquals(null, dao.getInspection(accountA, "uid-a"))
    }

    private suspend fun insertInspection(ownerUid: String, matricula: String, syncNumber: Long): Long {
        val id = dao.insertInspection(
            PreflightInspection(
                fechaEpochMillis = syncNumber,
                matricula = matricula,
                nombre = ownerUid,
                syncId = "sync-$syncNumber",
                lastModified = syncNumber,
                dirty = true,
                ownerUid = ownerUid
            )
        )
        dao.insertItems(
            listOf(
                PreflightItem(
                    inspectionId = id,
                    title = "Item $ownerUid",
                    orderIndex = 0
                )
            )
        )
        return id
    }
}
