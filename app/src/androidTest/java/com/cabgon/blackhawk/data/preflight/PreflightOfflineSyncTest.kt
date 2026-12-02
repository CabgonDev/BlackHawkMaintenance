package com.cabgon.blackhawk.data.preflight

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Uses only an in-memory Room DB and a network-disabled, fictitious Firebase app. */
@RunWith(AndroidJUnit4::class)
class PreflightOfflineSyncTest {
    private lateinit var database: PreflightDb
    private lateinit var dao: PreflightDao
    private lateinit var firebaseApp: FirebaseApp
    private lateinit var firestore: FirebaseFirestore
    private lateinit var sync: PreflightRemoteSync

    @Before
    fun setUp() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PreflightDb::class.java).build()
        dao = database.dao()
        firebaseApp = FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApplicationId("1:123456:android:preflight-offline-test")
                .setApiKey("fictitious-api-key")
                .setProjectId("demo-bhm-preflight-offline")
                .build(),
            "preflight-offline-${UUID.randomUUID()}"
        )
        firestore = FirebaseFirestore.getInstance(firebaseApp)
        firestore.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setHost("127.0.0.1:1")
            .setSslEnabled(false)
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            .build()
        firestore.disableNetwork().await()
        sync = PreflightRemoteSync(context, firestore, dao) { OWNER }
    }

    @After
    fun tearDown() = runBlocking {
        firestore.terminate().await()
        firebaseApp.delete()
        database.close()
    }

    @Test
    fun returningToListAndRetryingOfflineKeepsOneInspectionAndOneRemoteId() = runBlocking {
        val localId = dao.insertInspection(
            PreflightInspection(
                fechaEpochMillis = 123L,
                matricula = "QA-OFFLINE",
                nombre = "Synthetic technician",
                lastModified = 100L,
                dirty = true,
                ownerUid = OWNER
            )
        )
        dao.insertItems(listOf(PreflightItem(inspectionId = localId, title = "Synthetic step", orderIndex = 0)))
        val itemId = dao.getInspection(localId, OWNER)!!.items.single().id

        var firstRemoteId: String? = null
        repeat(3) { attempt ->
            dao.toggleOwnedItem(localId, OWNER, itemId, attempt % 2 == 0, 100L + attempt)
            val revision = dao.getInspection(localId, OWNER)!!.inspection.lastModified
            val upload = launch(Dispatchers.IO) { sync.syncDirtyInspections(OWNER) }
            val remoteIds = withTimeout(5_000) {
                var documents: List<com.google.firebase.firestore.DocumentSnapshot>
                do {
                    documents = firestore.collection(PreflightRemoteSync.COLLECTION_PREFLIGHT)
                        .get(Source.CACHE).await().documents
                    if (documents.none { it.getLong("lastModified") == revision }) delay(20)
                } while (documents.none { it.getLong("lastModified") == revision })
                documents.map { it.id }
            }
            upload.cancelAndJoin()

            // Exactly the same pull invoked when the list resumes after saving a draft.
            sync.pullFromRemote(OWNER)
            val rows = dao.observeInspections(OWNER).first()
            assertEquals("A pending Firestore cache write must not be imported as a second inspection", 1, rows.size)
            assertEquals(localId, rows.single().inspection.id)
            assertTrue(rows.single().inspection.dirty)
            assertFalse(rows.single().inspection.syncId.isNullOrBlank())
            assertEquals(1, remoteIds.size)
            val assignedId = rows.single().inspection.syncId
            if (firstRemoteId == null) firstRemoteId = assignedId
            assertEquals(firstRemoteId, assignedId)
            assertEquals(firstRemoteId, remoteIds.single())
        }
    }

    @Test
    fun delayedUploadAcknowledgementPreservesNewerItemEdit() = runBlocking {
        val id = dao.insertInspection(
            PreflightInspection(
                fechaEpochMillis = 1L,
                matricula = "QA-ACK",
                nombre = "Synthetic technician",
                lastModified = 100L,
                ownerUid = OWNER
            )
        )
        dao.insertItems(listOf(PreflightItem(inspectionId = id, title = "Step", orderIndex = 0)))
        val uploadSnapshot = dao.reserveSyncId(id, OWNER, "stable-remote-id")!!

        // Same clock millisecond still receives a strictly newer local revision.
        dao.toggleOwnedItem(id, OWNER, uploadSnapshot.items.single().id, true, 100L)
        assertEquals(0, dao.acknowledgeUpload(id, OWNER, "stable-remote-id", 100L))
        val edited = dao.getInspection(id, OWNER)!!
        assertEquals(101L, edited.inspection.lastModified)
        assertEquals("stable-remote-id", edited.inspection.syncId)
        assertTrue(edited.inspection.dirty)
        assertTrue(edited.items.single().checked)

        assertEquals(1, dao.acknowledgeUpload(id, OWNER, "stable-remote-id", 101L))
        assertFalse(dao.getInspection(id, OWNER)!!.inspection.dirty)
    }

    @Test
    fun simultaneousRetriesReserveOnlyOneIdentity() = runBlocking {
        val id = dao.insertInspection(
            PreflightInspection(
                fechaEpochMillis = 1L,
                matricula = "QA-RACE",
                nombre = "Synthetic technician",
                ownerUid = OWNER
            )
        )
        val reservedIds = (1..5).map { retry ->
            async(Dispatchers.IO) { dao.reserveSyncId(id, OWNER, "candidate-$retry")!!.inspection.syncId }
        }.awaitAll()
        assertEquals(1, reservedIds.toSet().size)
        assertEquals(reservedIds.first(), dao.getInspection(id, OWNER)!!.inspection.syncId)
        assertTrue(dao.getInspection(id, OWNER)!!.inspection.dirty)
    }

    companion object {
        private const val OWNER = "synthetic-offline-owner"
    }
}
