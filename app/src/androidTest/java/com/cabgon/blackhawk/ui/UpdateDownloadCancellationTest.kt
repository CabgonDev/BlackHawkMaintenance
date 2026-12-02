package com.cabgon.blackhawk.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.ai.update.AppUpdateManager
import com.cabgon.blackhawk.ui.widgets.RecyclerContentTestActivity
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic payloads only. Even a completed download fails APK identity validation. */
@RunWith(AndroidJUnit4::class)
class UpdateDownloadCancellationTest {
    @Test fun repeatedStreamingDownloadsCancelWithoutReplacingThePreviousArtifact() = runBlocking {
        check(BuildConfig.FIREBASE_ENVIRONMENT in setOf("dev", "staging"))
        val project = requireNotNull(FirebaseApp.getInstance().options.projectId)
        check(project.startsWith("demo-"))
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        check(host in setOf("10.0.2.2", "127.0.0.1", "localhost"))
        val context: Context = ApplicationProvider.getApplicationContext()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val repeats = (arguments.getString("downloadCancelRepeats")?.toIntOrNull() ?: 5).coerceIn(1, 10)
        val delayMs = (arguments.getString("downloadCancelDelayMs")?.toLongOrNull() ?: 1500L).coerceIn(0L, 5000L)
        val version = BuildConfig.VERSION_CODE.toLong() + 1
        val bytes = 100L * 1024 * 1024
        val id = UUID.randomUUID().toString()
        val path = "ai/stable/apk/qa-cancel-$id.apk"
        val bucket = requireNotNull(FirebaseApp.getInstance().options.storageBucket)
        check(bucket.startsWith("$project."))
        val documentBase = "http://$host:8080/v1/projects/$project/databases/(default)/documents"
        val objectUrl = "http://$host:9199/v0/b/$bucket/o"
        val channelUrl = "$documentBase/ai_ota/channels"
        val updates = File(context.cacheDir, "updates").apply { mkdirs() }
        check(!UpdateDownloadState.active && updates.listFiles().orEmpty().none { it.extension == "part" })
        val previous = File(updates, "update_$version.apk")
        check(!previous.exists()) { "Use a disposable dev install with no candidate at version $version" }
        val sentinel = "previous-synthetic-artifact-$id"
        val preferencesBefore = context.getSharedPreferences("bhm_app_update", Context.MODE_PRIVATE).all.toMap()
        val report = JSONArray()
        val auth = FirebaseAuth.getInstance()
        check(auth.currentUser == null) { "The profiling fixture requires a signed-out disposable dev install" }
        var uid: String? = null
        val priorChannel = request(channelUrl, "GET")
        check(priorChannel.first in setOf(200, 404))
        var uploaded = false
        val monitor = instrumentation.addMonitor(IntentFilter(Intent.ACTION_VIEW).apply {
            addDataType("application/vnd.android.package-archive")
        }, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            previous.writeText(sentinel)
            val fixtureUid = withTimeout(30000) {
                auth.createUserWithEmailAndPassword("cancel-$id@example.test", "synthetic-password-123").await().user!!.uid
            }
            uid = fixtureUid
            checkedRequest("$documentBase/users/$fixtureUid", "PATCH", JSONObject().put("fields", JSONObject()
                .put("uid", string(fixtureUid)).put("role", string("user")).put("status", string("approved"))))
            val hash = withContext(Dispatchers.IO) { uploadSynthetic(objectUrl, path, bytes, version) }
            uploaded = true
            checkedRequest(channelUrl, "PATCH", JSONObject().put("fields", JSONObject().put("stable", map(JSONObject()
                .put("minAppVersionCode", integer(version)).put("config", map(JSONObject()
                    .put("appApkVersionCode", integer(version)).put("appApkPath", string(path))
                    .put("appApkSha256", string(hash)).put("appApkBytes", integer(bytes))))))))
            val spec = withTimeout(30000) { AppUpdateManager.check(context).apkSpec!! }
            assertEquals(version, spec.versionCode)
            assertEquals(bytes, spec.bytes)
            ActivityScenario.launch(RecyclerContentTestActivity::class.java).use { scenario ->
                lateinit var foregroundContext: Context
                scenario.onActivity { foregroundContext = it }
                repeat(repeats) { cycle ->
                    coroutineScope {
                        val firstBytes = CompletableDeferred<Unit>()
                        val finished = CompletableDeferred<UpdateDownloadEvent.Finished>()
                        val percent = AtomicInteger(-1)
                        val events = launch(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) {
                            UpdateDownloadEventBus.events.collect { event ->
                                when (event) {
                                    is UpdateDownloadEvent.Progress -> {
                                        percent.set(event.percent)
                                        if (event.percent in 1..99) firstBytes.complete(Unit)
                                    }
                                    is UpdateDownloadEvent.Finished -> finished.complete(event)
                                }
                            }
                        }
                        val start = SystemClock.elapsedRealtime()
                        val cpuBefore = Process.getElapsedCpuTime()
                        val samples = JSONArray()
                        val sampling = launch {
                            while (true) {
                                val runtime = Runtime.getRuntime()
                                samples.put(JSONObject().put("elapsedMs", SystemClock.elapsedRealtime() - start)
                                    .put("javaHeapBytes", runtime.totalMemory() - runtime.freeMemory())
                                    .put("nativeHeapBytes", Debug.getNativeHeapAllocatedSize())
                                    .put("pssKb", Debug.getPss()).put("percent", percent.get()))
                                delay(100)
                            }
                        }
                        try {
                            withContext(Dispatchers.Main) { UpdateDownloadService.start(foregroundContext, spec) }
                            withTimeout(30000) { while (!firstBytes.isCompleted && !finished.isCompleted) delay(25) }
                            assertTrue("A real download must transfer data before cancellation", firstBytes.isCompleted)
                            withTimeout(10000) {
                                while (SystemClock.elapsedRealtime() - start < delayMs && percent.get() < 80 && !finished.isCompleted) delay(25)
                            }
                            assertFalse("Payload completed before cancellation; rerun with downloadCancelDelayMs=0", finished.isCompleted)
                            assertTrue(UpdateDownloadState.active)
                            val transferred = updates.listFiles().orEmpty().filter { it.extension == "part" }.sumOf { it.length() }
                            assertTrue("Cancellation must interrupt a partial file", transferred in 1 until bytes)
                            Log.i("UpdateCancelPerf", "cycle=${cycle + 1} cancel percent=${percent.get()} partialBytes=$transferred")
                            withContext(Dispatchers.Main) { UpdateDownloadService.cancel(foregroundContext) }
                            val result = withTimeout(15000) { finished.await() }
                            assertFalse(result.success)
                            withTimeout(10000) {
                                while (UpdateDownloadState.active || updates.listFiles().orEmpty().any { it.extension == "part" }) delay(25)
                            }
                            assertEquals(-1, UpdateDownloadState.percent)
                            assertEquals(sentinel, previous.readText())
                            assertEquals(preferencesBefore, context.getSharedPreferences("bhm_app_update", Context.MODE_PRIVATE).all)
                            assertEquals(0, monitor.hits)
                            report.put(JSONObject().put("cycle", cycle + 1).put("elapsedMs", SystemClock.elapsedRealtime() - start)
                                .put("processCpuMs", Process.getElapsedCpuTime() - cpuBefore).put("partialBytes", transferred)
                                .put("samples", samples))
                            delay(250)
                        } finally {
                            events.cancelAndJoin()
                            sampling.cancelAndJoin()
                        }
                    }
                }
            }
        } finally {
            context.stopService(Intent(context, UpdateDownloadService::class.java))
            withTimeoutOrNull(10000) {
                while (UpdateDownloadState.active || updates.listFiles().orEmpty().any {
                    it.name.startsWith("update_${version}_") && it.extension == "part"
                }) delay(25)
            }
            instrumentation.removeMonitor(monitor)
            File(context.cacheDir, "update-cancel-perf.json").writeText(JSONObject()
                .put("project", project).put("payloadBytes", bytes).put("versionCode", version).put("cycles", report).toString(2))
            previous.delete()
            if (uploaded) request("$objectUrl/${encode(path)}", "DELETE")
            if (uid != null) request("$documentBase/users/$uid", "DELETE")
            if (priorChannel.first == 200) {
                checkedRequest(channelUrl, "PATCH", JSONObject().put("fields", JSONObject(priorChannel.second).getJSONObject("fields")))
            } else request(channelUrl, "DELETE")
            auth.currentUser?.delete()?.await()
            auth.signOut()
        }
    }

    private fun uploadSynthetic(base: String, path: String, bytes: Long, version: Long): String {
        val block = ByteArray(64 * 1024) { 0x5A.toByte() }
        val digest = MessageDigest.getInstance("SHA-256")
        repeat((bytes / block.size).toInt()) { digest.update(block) }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        val boundary = "bhm-cancel-fixture"
        val metadata = JSONObject().put("name", path).put("contentType", "application/vnd.android.package-archive")
            .put("metadata", JSONObject().put("sha256", hash).put("versionCode", version.toString()))
        val prefix = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n--$boundary\r\nContent-Type: application/vnd.android.package-archive\r\n\r\n".toByteArray()
        val suffix = "\r\n--$boundary--\r\n".toByteArray()
        val connection = URL("$base?name=${encode(path)}").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.setRequestProperty("X-Goog-Upload-Protocol", "multipart")
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            connection.connectTimeout = 10000; connection.readTimeout = 120000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(prefix.size + bytes + suffix.size)
            connection.outputStream.use { output ->
                output.write(prefix)
                repeat((bytes / block.size).toInt()) { output.write(block) }
                output.write(suffix)
            }
            check(connection.responseCode in 200..299) { connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty() }
            return hash
        } finally { connection.disconnect() }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun string(value: String) = JSONObject().put("stringValue", value)
    private fun integer(value: Long) = JSONObject().put("integerValue", value.toString())
    private fun map(fields: JSONObject) = JSONObject().put("mapValue", JSONObject().put("fields", fields))
    private fun checkedRequest(url: String, method: String, body: JSONObject) {
        val response = request(url, method, body)
        check(response.first in 200..299) { response.second }
    }
    private fun request(url: String, method: String, body: JSONObject? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.connectTimeout = 10000; connection.readTimeout = 10000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return status to stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally { connection.disconnect() }
    }
}
