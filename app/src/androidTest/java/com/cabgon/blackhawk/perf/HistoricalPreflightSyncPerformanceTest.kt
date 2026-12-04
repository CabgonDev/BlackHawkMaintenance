package com.cabgon.blackhawk.perf

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.data.preflight.PreflightDb
import com.cabgon.blackhawk.data.preflight.PreflightInspection
import com.cabgon.blackhawk.data.preflight.PreflightItem
import com.cabgon.blackhawk.data.preflight.PreflightRemoteSync
import com.cabgon.blackhawk.perf.baseline562.PreflightRemoteSync as LegacySync
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Disk Room + SDK Firestore benchmark. All accounts/documents are restricted to demo loopback emulators. */
@RunWith(AndroidJUnit4::class)
class HistoricalPreflightSyncPerformanceTest {
    @Test fun comparesHistoricalAndCurrentUploadAndPullWithFreshEquivalentDatasets(): Unit = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        check(host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        val target: Context = ApplicationProvider.getApplicationContext()
        val options = FirebaseApp.getInstance().options
        val project = options.projectId.orEmpty()
        check(project.startsWith("demo-"))
        val provenance = JSONObject(InstrumentationRegistry.getInstrumentation().context.assets
            .open("perfbaseline/equivalence562/provenance.json").bufferedReader().use { it.readText() })
        val report = PerformanceMeasurements.report("preflight_sync", provenance).apply {
            put("project", project)
            put("host", host)
            put("inspectionCount", INSPECTIONS)
            put("itemsPerInspection", ITEMS)
            put("sdkCache", "Fresh named FirebaseApp, unique synthetic emulator API key and Firestore MemoryCache per sample")
            put("room", "Fresh on-disk Room v2 database per sample; identical seed data outside measurement")
            put("scope", "562 and current sync implementations compiled with identical current SDK dependencies and Room schema. " +
                "Upload includes serial writes/ACKs/Room cleanup and sidecar read; pull includes query/Room inserts/sidecar write. " +
                "Auth creation, fixture seeding, verification and cleanup are outside the timed region. No production endpoint is used.")
        }
        val samples = report.getJSONArray("samples")
        try {
            withTimeout(300_000) {
                repeat(4) { iteration ->
                    val order = if (iteration % 2 == 0) listOf("562", "5100") else listOf("5100", "562")
                    for (implementation in order) {
                        for (flow in listOf("upload", "pull")) {
                            val suffix = UUID.randomUUID().toString()
                            // Auth 25 keys its global emulator-reconfiguration callbacks by API key.
                            // Reusing one key after deleting a named app revisits the deleted app on
                            // the next useEmulator call. A unique synthetic key isolates each sample
                            // without retaining old Auth/FirebaseApp instances and biasing heap data.
                            // Auth Emulator ignores this key when selecting its demo project.
                            val fixtureOptions = FirebaseOptions.Builder(options)
                                .setApiKey("AIzaSy" + suffix.replace("-", "") + "0").build()
                            check(fixtureOptions.apiKey != options.apiKey)
                            val app = FirebaseApp.initializeApp(target, fixtureOptions, "perf-sync-$suffix")
                            val auth = FirebaseAuth.getInstance(app)
                            auth.useEmulator(host, 9099)
                            FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory {
                                AppCheckProvider { Tasks.forResult(object : AppCheckToken() {
                                    override fun getToken() = "owner"
                                    override fun getExpireTimeMillis() = System.currentTimeMillis() + 3_600_000L
                                }) }
                            }
                            val firestore = FirebaseFirestore.getInstance(app)
                            firestore.firestoreSettings = FirebaseFirestoreSettings.Builder()
                                .setHost("$host:8080").setSslEnabled(false)
                                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
                            val databaseName = "perf-sync-$suffix.db"
                            val database = Room.databaseBuilder(target, PreflightDb::class.java, databaseName).build()
                            val workspace = File(target.cacheDir, "perf-sync-$suffix").apply { check(mkdirs()) }
                            val isolatedContext = object : ContextWrapper(target) {
                                override fun getFilesDir() = workspace
                                override fun getApplicationContext(): Context = this
                            }
                            var uid: String? = null
                            val remoteIds = mutableListOf<String>()
                            try {
                                uid = auth.createUserWithEmailAndPassword("perf-$suffix@example.test", "local-perf-fixture-123").await().user!!.uid
                                val owner = requireNotNull(uid)
                                admin(host, project, "users/$owner", JSONObject().put("uid", string(owner)).put("role", string("user"))
                                    .put("status", string("approved")).put("grado", string("TECH")).put("nombre", string("Performance fixture")))
                                for (index in 0 until INSPECTIONS) {
                                    val remoteId = "$owner-perf-${index.toString().padStart(3, '0')}"
                                    remoteIds += remoteId
                                    if (flow == "upload") {
                                        val localId = database.dao().insertInspection(PreflightInspection(
                                            fechaEpochMillis = 100L + index, matricula = "QA-PERF-$index", nombre = "Fixture",
                                            syncId = remoteId, lastModified = 1000L + index, dirty = true, ownerUid = owner))
                                        database.dao().insertItems((0 until ITEMS).map { item -> PreflightItem(
                                            inspectionId = localId, title = "Synthetic step $item", orderIndex = item, checked = item % 3 == 0) })
                                        File(workspace, "preflight_extras").apply { mkdirs() }
                                        File(workspace, "preflight_extras/inspection_$localId.json").writeText(extras().toString())
                                    } else admin(host, project, "preflight_inspections/$remoteId", remoteFields(owner, index))
                                }
                                val current = PreflightRemoteSync(isolatedContext, firestore, database.dao()) { owner }
                                val legacy = LegacySync(isolatedContext, firestore, database.dao())
                                val sample = PerformanceMeasurements.measure("$implementation-$flow", iteration) {
                                    runBlocking {
                                        withTimeout(30_000) {
                                            if (implementation == "562") {
                                                if (flow == "upload") legacy.syncDirtyInspections(owner) else legacy.pullFromRemote(owner)
                                            } else {
                                                if (flow == "upload") current.syncDirtyInspections(owner) else current.pullFromRemote(owner)
                                            }
                                        }
                                    }
                                }
                                sample.put("inspections", INSPECTIONS).put("items", INSPECTIONS * ITEMS)
                                val local = database.dao().observeInspections(owner).first()
                                assertEquals(INSPECTIONS, local.size)
                                assertEquals(INSPECTIONS, local.map { it.inspection.syncId }.distinct().size)
                                local.forEach { row ->
                                    assertFalse(row.inspection.dirty)
                                    assertEquals(owner, row.inspection.ownerUid)
                                    assertEquals(ITEMS, row.items.size)
                                    row.items.forEach { item -> assertEquals(item.orderIndex % 3 == 0, item.checked) }
                                    val sidecar = JSONObject(File(workspace, "preflight_extras/inspection_${row.inspection.id}.json").readText())
                                    assertEquals("12:00", sidecar.getString("hora24"))
                                    assertEquals("100", sidecar.getString("hsTotales"))
                                }
                                val remote = firestore.collection("preflight_inspections").whereEqualTo("userId", owner).get(Source.SERVER).await()
                                assertEquals(INSPECTIONS, remote.size())
                                remote.documents.forEach { doc ->
                                    assertEquals(owner, doc.getString("ownerUid"))
                                    assertEquals(ITEMS, (doc.get("items") as List<*>).size)
                                }
                                sample.put("verifiedRemoteDocuments", remote.size())
                                sample.put("verifiedLocalDocuments", local.size)
                                samples.put(sample)
                            } finally {
                                remoteIds.forEach { admin(host, project, "preflight_inspections/$it", null) }
                                uid?.let { admin(host, project, "users/$it", null) }
                                auth.currentUser?.delete()?.await()
                                auth.signOut()
                                firestore.terminate().await()
                                app.delete()
                                database.close()
                                target.deleteDatabase(databaseName)
                                check(workspace.deleteRecursively())
                            }
                        }
                    }
                }
            }
            assertEquals(16, samples.length())
            report.put("completed", true)
        } finally { PerformanceMeasurements.save(target, "perf-equivalence-sync.json", report) }
        Unit
    }

    private fun extras() = JSONObject().put("hora24", "12:00").put("tecnicoGrado", "TECH")
        .put("tecnicoEspecialidad", "QA").put("hsTotales", "100").put("hsDisponibles", "40").put("tecnicoMatricula", "TEST")

    private fun remoteFields(owner: String, index: Int): JSONObject = JSONObject().apply {
        put("userId", string(owner)); put("ownerUid", string(owner)); put("fechaEpochMillis", integer(100L + index))
        put("matricula", string("QA-PERF-$index")); put("nombre", string("Fixture")); put("completed", JSONObject().put("booleanValue", false))
        put("lastModified", integer(1000L + index))
        val extra = extras()
        extra.keys().forEach { key -> put(key, string(extra.getString(key))) }
        put("items", JSONObject().put("arrayValue", JSONObject().put("values", JSONArray((0 until ITEMS).map { item ->
            JSONObject().put("mapValue", JSONObject().put("fields", JSONObject()
                .put("title", string("Synthetic step $item")).put("orderIndex", integer(item.toLong()))
                .put("checked", JSONObject().put("booleanValue", item % 3 == 0))))
        }))))
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)
    private fun integer(value: Long) = JSONObject().put("integerValue", value.toString())

    private fun admin(host: String, project: String, path: String, fields: JSONObject?) {
        check(project.startsWith("demo-") && host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        val connection = URL("http://$host:8080/v1/projects/$project/databases/(default)/documents/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = if (fields == null) "DELETE" else "PATCH"
            connection.connectTimeout = 10_000; connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer owner")
            if (fields != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(JSONObject().put("fields", fields).toString().toByteArray()) }
            }
            val code = connection.responseCode
            assertTrue("Fixture admin HTTP $code", code in 200..299 || (fields == null && code == 404))
        } finally { connection.disconnect() }
    }

    companion object {
        private const val INSPECTIONS = 12
        private const val ITEMS = 96
    }
}
