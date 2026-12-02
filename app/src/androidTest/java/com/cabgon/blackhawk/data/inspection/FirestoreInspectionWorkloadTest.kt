package com.cabgon.blackhawk.data.inspection

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the production SDK writer only against the dev/staging local Firebase emulators. */
@RunWith(AndroidJUnit4::class)
class FirestoreInspectionWorkloadTest {
    private lateinit var context: Context
    private lateinit var firestore: FirebaseFirestore
    private lateinit var auth: FirebaseAuth
    private lateinit var uid: String
    private val suffix = UUID.randomUUID().toString()
    private val created = mutableListOf<Pair<String, String>>()

    @Before fun setUp() = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val app = FirebaseApp.getInstance()
        check(app.options.projectId?.startsWith("demo-") == true)
        val target: Context = ApplicationProvider.getApplicationContext()
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = File(target.cacheDir, "inspection-workload-$suffix").apply { mkdirs() }
        }
        auth = FirebaseAuth.getInstance()
        uid = withTimeout(30000) { auth.createUserWithEmailAndPassword("batch-$suffix@example.test", "test-password-1234").await().user!!.uid }
        firestore = FirebaseFirestore.getInstance()
        admin("users/$uid", JSONObject().put("uid", string(uid)).put("role", string("user"))
            .put("status", string("approved")).put("grado", string("TECH")).put("nombre", string("Fixture")))
    }

    @After fun tearDown() = runBlocking {
        if (!::firestore.isInitialized) return@runBlocking
        created.forEach { (collection, id) ->
            val refs = firestore.collection(collection).document(id).collection("items").get(Source.SERVER).await()
            refs.documents.forEach { admin("$collection/$id/items/${it.id}", null) }
            admin("$collection/$id", null)
        }
        admin("users/$uid", null)
        auth.currentUser?.delete()?.await()
        auth.signOut()
        context.filesDir.deleteRecursively()
    }

    @Test fun eachInspectionTypeCreatesAndDeletesMoreThanFiveHundredItems() = runBlocking {
        withTimeout(120000) {
            for (type in listOf("40h", "120h", "480h")) {
                val collection = "inspection_$type"
                val writer = FirestoreInspectionWorkload(context, firestore, collection)
                val header = mapOf("fechaEpochMillis" to 10L, "doneItems" to 0, "totalItems" to 801,
                    "completed" to false, "lastModified" to 10L, "lastSavedAt" to 10L)
                val items = (0..800).map { index -> mapOf("orderIndex" to index, "checked" to false,
                    "progressIncluded" to true, "checkedByUid" to null, "checkedAt" to null, "lastModified" to 10L) }
                val id = writer.create(header, items)
                created += collection to id
                val ref = firestore.collection(collection).document(id)
                assertEquals("draft", ref.get(Source.SERVER).await().getString("state"))
                val rows = ref.collection("items").get(Source.SERVER).await().documents
                assertEquals(801, rows.size)
                assertEquals(801, rows.map { it.id }.distinct().size)
                writer.delete(id)
                assertEquals("deleted", ref.get(Source.SERVER).await().getString("state"))
                assertTrue(ref.collection("items").get(Source.SERVER).await().isEmpty)

                // A retained journal from another installation must not recreate a deleted operation.
                val journal = InspectionOperationJournal(File(context.filesDir, "inspection-work"), collection, uid)
                journal.write(JSONObject().apply {
                    put("uid", uid); put("collection", collection); put("kind", "create"); put("id", id)
                    put("fingerprint", "a".repeat(64)); put("header", JSONObject(header))
                    put("items", JSONArray(items.map { JSONObject(it) }))
                })
                writer.recoverPending()
                assertEquals("deleted", ref.get(Source.SERVER).await().getString("state"))
                assertTrue(ref.collection("items").get(Source.SERVER).await().isEmpty)
                assertTrue(journal.records().isEmpty())
            }
        }
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)

    private fun admin(path: String, fields: JSONObject?) {
        val project = FirebaseApp.getInstance().options.projectId
        val connection = URL("http://${BuildConfig.FIREBASE_EMULATOR_HOST}:8080/v1/projects/$project/databases/(default)/documents/$path")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = if (fields == null) "DELETE" else "PATCH"
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.connectTimeout = 10000; connection.readTimeout = 10000
            if (fields != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(JSONObject().put("fields", fields).toString().toByteArray()) }
            }
            check(connection.responseCode in 200..299 || (fields == null && connection.responseCode == 404)) {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
        } finally { connection.disconnect() }
    }
}
