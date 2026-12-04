package com.cabgon.blackhawk.data.inspection

import android.content.Context
import android.content.ContextWrapper
import android.os.Process
import android.util.AtomicFile
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in host-coordinated process kill. A completed create is explicitly not interruption evidence. */
@RunWith(AndroidJUnit4::class)
class InspectionProcessRecoveryTest {
    @Test fun executeExplicitProcessRecoveryPhase(): Unit = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val phase = requireNotNull(arguments.getString("inspectionPhase")) { "inspectionPhase=create|recover|cleanup is required" }
        val type = requireNotNull(arguments.getString("inspectionType")) { "inspectionType=40h|120h|480h is required" }
        val caseId = requireNotNull(arguments.getString("inspectionCase")) { "A unique inspectionCase is required" }
        require(phase in setOf("create", "recover", "cleanup"))
        require(type in setOf("40h", "120h", "480h"))
        require(caseId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        check(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val target: Context = ApplicationProvider.getApplicationContext()
        check(target.packageName == "com.cabgon.blackhawk.dev")
        val project = FirebaseApp.getInstance().options.projectId.orEmpty()
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        check(project.startsWith("demo-") && host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        val collection = "inspection_$type"
        val reports = File(target.filesDir, "qa-reports").apply { mkdirs() }
        val receipt = File(reports, "inspection-process-$caseId.json")
        val workspace = File(target.filesDir, "qa-inspection-process-$caseId")
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = workspace.apply { mkdirs() }
        }
        val auth = FirebaseAuth.getInstance()
        val firestore = FirebaseFirestore.getInstance()
        val writer by lazy { FirestoreInspectionWorkload(isolated, firestore, collection) }
        if (phase == "create") {
            check(!receipt.exists() && !workspace.exists()) { "Use a fresh case ID; retain old receipts until explicit cleanup" }
            check(auth.currentUser == null) { "Use a signed-out disposable dev installation" }
            val email = "inspection-process-${UUID.randomUUID()}@example.test"
            val state = JSONObject().put("caseId", caseId).put("type", type).put("collection", collection)
                .put("project", project).put("email", email).put("expectedItems", ITEMS)
                .put("creationProcessId", Process.myPid()).put("creationProcessStartedElapsedMs", Process.getStartElapsedRealtime())
                .put("status", "creating_auth_fixture").put("workspace", workspace.path)
            save(receipt, state)
            val user = withTimeout(30_000) { auth.createUserWithEmailAndPassword(email, PASSWORD).await().user!! }
            state.put("uid", user.uid)
            save(receipt, state)
            val fields = JSONObject().put("uid", string(user.uid)).put("role", string("user"))
                .put("status", string("approved")).put("grado", string("TECH")).put("nombre", string("Process fixture"))
            assertEquals(200, request(host, project, "users/${user.uid}", "PATCH", JSONObject().put("fields", fields)).first)
            val header = mapOf("fechaEpochMillis" to 10L, "doneItems" to 0, "totalItems" to ITEMS,
                "completed" to false, "lastModified" to 10L, "lastSavedAt" to 10L, "qaProcessCase" to caseId)
            val items = (0 until ITEMS).map { index -> mapOf("orderIndex" to index, "checked" to false,
                "progressIncluded" to true, "checkedByUid" to null, "checkedAt" to null, "lastModified" to 10L) }
            state.put("status", "ready_for_external_kill")
            save(receipt, state)
            Log.i("InspectionProcessQA", "READY case=$caseId collection=$collection uid=${user.uid}")
            withTimeout(120_000) {
                coroutineScope {
                    val creation = async(Dispatchers.IO) { writer.create(header, items) }
                    while (!creation.isCompleted) {
                        // Observe complete JSON without calling AtomicFile recovery during a live writer.
                        val record = File(workspace, "inspection-work").listFiles().orEmpty().asSequence()
                            .filter { it.name.endsWith("-create.json") }
                            .mapNotNull { file -> runCatching { JSONObject(file.readText()) }.getOrNull() }
                            .firstOrNull { it.optString("uid") == user.uid && it.optString("collection") == collection }
                        record?.optString("id")?.takeIf { it.isNotBlank() }?.let { id ->
                            if (!state.has("inspectionId")) {
                                state.put("inspectionId", id).put("journalObservedBeforeProcessDeath", true)
                                save(receipt, state)
                                Log.i("InspectionProcessQA", "JOURNAL case=$caseId id=$id")
                            }
                        }
                        delay(5)
                    }
                    state.put("inspectionId", creation.await()).put("status", "completed_without_external_interruption")
                    save(receipt, state)
                    Log.i("InspectionProcessQA", "NOT_CAPTURED case=$caseId creation completed before host kill")
                }
            }
        } else {
            check(receipt.isFile || File("${receipt.path}.bak").isFile) { "Run create phase first" }
            val state = JSONObject(AtomicFile(receipt).openRead().bufferedReader().use { it.readText() })
            check(state.getString("caseId") == caseId && state.getString("type") == type && state.getString("project") == project)
            val email = state.getString("email")
            check(email.startsWith("inspection-process-") && email.endsWith("@example.test"))
            val uid = state.optString("uid").takeIf { it.isNotBlank() }
                ?: auth.currentUser?.takeIf { it.email == email }?.uid
            check(auth.currentUser?.let { it.uid == uid && it.email == email } != false) { "A different account is active" }
            if (phase == "recover") {
                assertNotEquals("A real external process stop is required", state.getLong("creationProcessStartedElapsedMs"), Process.getStartElapsedRealtime())
                check(state.getString("status") == "ready_for_external_kill") { "Creation finished before the host captured a kill; retry a fresh case" }
                val user = withTimeout(30_000) { auth.signInWithEmailAndPassword(email, PASSWORD).await().user!! }
                assertEquals(uid, user.uid)
                val journal = InspectionOperationJournal(File(workspace, "inspection-work"), collection, user.uid)
                val records = journal.records()
                assertEquals("The killed operation must leave one durable create journal", 1, records.size)
                val id = records.single().getString("id")
                assertEquals("create", records.single().getString("kind"))
                if (state.has("inspectionId")) assertEquals(state.getString("inspectionId"), id)
                val reference = firestore.collection(collection).document(id)
                val before = reference.get(Source.SERVER).await()
                val partialItems = reference.collection("items").get(Source.SERVER).await().size()
                state.put("inspectionId", id).put("recoverProcessId", Process.myPid())
                    .put("recoverProcessStartedElapsedMs", Process.getStartElapsedRealtime()).put("partialItemsBeforeRecovery", partialItems)
                    .put("stateBeforeRecovery", before.getString("state"))
                save(receipt, state)
                assertEquals("Host must kill while header is still hidden", "creating", before.getString("state"))
                assertTrue("Host must capture committed but incomplete work, not a synthetic seed", partialItems in 1 until ITEMS)
                withTimeout(90_000) { writer.recoverPending() }
                val recovered = reference.get(Source.SERVER).await()
                val rows = reference.collection("items").get(Source.SERVER).await().documents
                assertEquals("draft", recovered.getString("state"))
                assertEquals(ITEMS, rows.size)
                assertEquals((0 until ITEMS).map { "item-${it.toString().padStart(6, '0')}" }.toSet(), rows.map { it.id }.toSet())
                assertEquals(ITEMS.toLong(), recovered.getLong("totalItems"))
                assertEquals(0L, recovered.getLong("doneItems"))
                assertTrue(journal.records().isEmpty())
                rows.forEach { assertFalse(it.getBoolean("checked") == true) }
                state.put("status", "recovered_after_real_process_interruption").put("verifiedItems", rows.size)
                save(receipt, state)
            } else {
                // Cleanup is an explicit third invocation so recovery evidence survives for host inspection.
                val id = state.optString("inspectionId").takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
                    ?: uid?.let { owner -> InspectionOperationJournal(File(workspace, "inspection-work"), collection, owner).records().firstOrNull()?.getString("id") }
                if (id != null) {
                    val header = request(host, project, "$collection/$id", "GET")
                    if (header.first == 200) {
                        assertEquals(uid, JSONObject(header.second).getJSONObject("fields").getJSONObject("createdByUid").getString("stringValue"))
                        val rows = JSONObject(request(host, project, "$collection/$id/items?pageSize=1000", "GET").second).optJSONArray("documents")
                        if (rows != null) for (index in 0 until rows.length()) {
                            val itemId = rows.getJSONObject(index).getString("name").substringAfterLast('/')
                            assertTrue(request(host, project, "$collection/$id/items/$itemId", "DELETE").first in setOf(200, 204, 404))
                        }
                        assertTrue(request(host, project, "$collection/$id", "DELETE").first in setOf(200, 204, 404))
                    } else {
                        assertEquals(header.second, 404, header.first)
                    }
                }
                uid?.let {
                    assertTrue(request(host, project, "users/$it", "DELETE").first in setOf(200, 204, 404))
                    val deleted = authDelete(host, project, it)
                    assertTrue(deleted.second, deleted.first in 200..299 || (deleted.first == 400 && deleted.second.contains("USER_NOT_FOUND")))
                }
                auth.signOut()
                val app = FirebaseApp.getInstance()
                val store = target.getSharedPreferences("com.google.firebase.auth.api.Store.${app.persistenceKey}", Context.MODE_PRIVATE)
                check(!store.contains("com.google.firebase.auth.FIREBASE_USER") && store.edit().commit())
                if (workspace.exists()) check(workspace.deleteRecursively())
                state.put("cleanedUp", true)
                save(receipt, state)
            }
        }
        Unit
    }

    private fun save(file: File, value: JSONObject) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(value.toString(2).toByteArray()); atomic.finishWrite(stream) }
        catch (failure: Throwable) { atomic.failWrite(stream); throw failure }
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)
    private fun request(host: String, project: String, path: String, method: String, body: JSONObject? = null) =
        http("http://$host:8080/v1/projects/$project/databases/(default)/documents/$path", method, body)
    private fun authDelete(host: String, project: String, uid: String) =
        http("http://$host:9099/identitytoolkit.googleapis.com/v1/projects/$project/accounts:delete", "POST", JSONObject().put("localId", uid))
    private fun http(address: String, method: String, body: JSONObject?): Pair<Int, String> {
        val connection = URL(address).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000; connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer owner")
            if (body != null) {
                connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally { connection.disconnect() }
    }

    companion object {
        private const val ITEMS = 801
        private const val PASSWORD = "synthetic-process-recovery-123"
    }
}
