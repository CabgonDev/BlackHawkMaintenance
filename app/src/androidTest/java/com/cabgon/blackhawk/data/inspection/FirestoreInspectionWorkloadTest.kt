package com.cabgon.blackhawk.data.inspection

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

    /** SDK/Rules concurrency contract, not two repository instances (repositories use the default app). */
    @Test fun twoApprovedUidsRaceOnTheSameItemWithoutDoubleCountingAnyInspectionType(): Unit = runBlocking {
        val options = FirebaseApp.getInstance().options
        val otherOptions = FirebaseOptions.Builder(options).setApiKey("AIzaSy" + UUID.randomUUID().toString().replace("-", "") + "0").build()
        // App Check's TokenRefreshManager requires an actual Application, while
        // context above intentionally wraps filesDir for the operation journal.
        val application: Context = ApplicationProvider.getApplicationContext()
        val otherApp = FirebaseApp.initializeApp(application, otherOptions, "inspection-editor-${UUID.randomUUID()}")
        val otherAuth = FirebaseAuth.getInstance(otherApp)
        val otherFirestore = FirebaseFirestore.getInstance(otherApp)
        var otherUid: String? = null
        try {
            val host = BuildConfig.FIREBASE_EMULATOR_HOST
            check(host in setOf("localhost", "127.0.0.1", "10.0.2.2"))
            otherAuth.useEmulator(host, 9099)
            otherFirestore.firestoreSettings = FirebaseFirestoreSettings.Builder().setHost("$host:8080").setSslEnabled(false)
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
            FirebaseAppCheck.getInstance(otherApp).installAppCheckProviderFactory {
                AppCheckProvider { Tasks.forResult(object : AppCheckToken() {
                    override fun getToken() = "owner"
                    override fun getExpireTimeMillis() = System.currentTimeMillis() + 3_600_000L
                }) }
            }
            withTimeout(120_000) {
                otherUid = otherAuth.createUserWithEmailAndPassword("editor-$suffix@example.test", "synthetic-editor-password-123").await().user!!.uid
                val editor = requireNotNull(otherUid)
                admin("users/$editor", JSONObject().put("uid", string(editor)).put("role", string("user"))
                    .put("status", string("approved")).put("grado", string("TECH")).put("nombre", string("Other editor")))
                for (type in listOf("40h", "120h", "480h")) {
                    val collection = "inspection_$type"
                    val writer = FirestoreInspectionWorkload(context, firestore, collection)
                    val id = writer.create(mapOf("fechaEpochMillis" to 10L, "doneItems" to 0, "totalItems" to 2,
                        "completed" to false, "lastModified" to 10L, "lastSavedAt" to 10L), (0..1).map { index ->
                        mapOf("orderIndex" to index, "checked" to false, "progressIncluded" to true,
                            "checkedByUid" to null, "checkedAt" to null, "lastModified" to 10L)
                    })
                    created += collection to id
                    val reference = firestore.collection(collection).document(id)
                    suspend fun race(firstChecked: Boolean, secondChecked: Boolean) = coroutineScope {
                        val readBarrier = CountDownLatch(2)
                        val firstAttempts = AtomicBoolean(true)
                        val secondAttempts = AtomicBoolean(true)
                        val callbacks = AtomicInteger(0)
                        suspend fun edit(client: FirebaseFirestore, actor: String, checked: Boolean, initial: AtomicBoolean) {
                            val header = client.collection(collection).document(id)
                            val item = header.collection("items").document("item-000000")
                            client.runTransaction { transaction ->
                                callbacks.incrementAndGet()
                                val before = transaction.get(header)
                                val old = transaction.get(item)
                                if (initial.compareAndSet(true, false)) {
                                    readBarrier.countDown()
                                    check(readBarrier.await(15, TimeUnit.SECONDS)) { "Both SDK clients must read before either commit" }
                                }
                                val done = before.getLong("doneItems")!!.toInt()
                                val next = done + (if (checked) 1 else 0) - (if (old.getBoolean("checked") == true) 1 else 0)
                                val now = System.currentTimeMillis()
                                transaction.update(item, mapOf("checked" to checked, "checkedByUid" to if (checked) actor else null,
                                    "checkedAt" to if (checked) now else null, "lastModified" to now))
                                transaction.update(header, mapOf("doneItems" to next, "completed" to false,
                                    "state" to InspectionProgressPolicy.deriveState(next, 2), "lastChangedItemId" to item.id,
                                    "lastSavedByUid" to actor, "lastSavedAt" to now, "lastModified" to now))
                                Unit
                            }.await()
                        }
                        val first = async(Dispatchers.IO) { edit(firestore, uid, firstChecked, firstAttempts) }
                        val second = async(Dispatchers.IO) { edit(otherFirestore, editor, secondChecked, secondAttempts) }
                        first.await(); second.await()
                        assertTrue("The shared item/header collision must cause a real transaction retry", callbacks.get() >= 3)
                    }
                    race(true, true)
                    assertEquals(1L, reference.get(Source.SERVER).await().getLong("doneItems"))
                    repeat(2) { race(false, true) }
                    val header = reference.get(Source.SERVER).await()
                    val rows = reference.collection("items").get(Source.SERVER).await().documents
                    val actualDone = rows.count { it.getBoolean("checked") == true }
                    assertEquals(actualDone.toLong(), header.getLong("doneItems"))
                    assertEquals(2L, header.getLong("totalItems"))
                    assertEquals(InspectionProgressPolicy.deriveState(actualDone, 2), header.getString("state"))
                    assertTrue(header.getString("lastSavedByUid") in setOf(uid, editor))
                    writer.delete(id)
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    otherUid?.let { admin("users/$it", null) }
                    otherAuth.currentUser?.delete()?.await()
                } finally {
                    otherAuth.signOut()
                    val store = context.getSharedPreferences("com.google.firebase.auth.api.Store.${otherApp.persistenceKey}", Context.MODE_PRIVATE)
                    check(!store.contains("com.google.firebase.auth.FIREBASE_USER") && store.edit().commit())
                    otherFirestore.terminate().await()
                    otherApp.delete()
                }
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
