package com.cabgon.blackhawk.ui

import android.app.Activity
import android.app.Instrumentation
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.ai.update.AppUpdateManager
import com.cabgon.blackhawk.testutil.EmulatorStorageFixture
import com.cabgon.blackhawk.ui.widgets.RecyclerContentTestActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/** Full SDK transfers, not cancellations. Matching bytes/hash must never bypass APK identity checks. */
@RunWith(AndroidJUnit4::class)
class UpdateDownloadCompletionTest {
    @Test fun completeTransferRejectsInvalidApkWithoutReplacingPreviousArtifact(): Unit = runBlocking {
        exerciseDownload(background = false)
    }

    @Test fun completeTransferSurvivesBackgroundWithCurrentNotificationState(): Unit = runBlocking {
        val expected = InstrumentationRegistry.getArguments().getString("downloadNotifications")?.let {
            when (it.lowercase()) {
                "allowed" -> true
                "denied" -> false
                else -> error("downloadNotifications must be allowed or denied")
            }
        }
        exerciseDownload(background = true, expectedNotificationsEnabled = expected)
    }

    private suspend fun exerciseDownload(background: Boolean, expectedNotificationsEnabled: Boolean? = null): Unit = coroutineScope {
        val context: Context = ApplicationProvider.getApplicationContext()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val mebibytes = (arguments.getString("downloadCompletionMiB")?.toLongOrNull() ?: 128L).coerceIn(100L, 512L)
        val bytes = mebibytes * 1024 * 1024
        val fixture = EmulatorStorageFixture()
        val version = BuildConfig.VERSION_CODE.toLong() + 1
        val updates = File(context.cacheDir, "updates").apply { mkdirs() }
        check(!UpdateDownloadState.active && updates.listFiles().orEmpty().none { it.extension == "part" })
        val previous = File(updates, "update_$version.apk")
        check(!previous.exists()) { "Use a disposable installation without an existing update_$version.apk" }
        val source = File(context.cacheDir, "complete-${fixture.id}.fixture")
        val sentinel = "previous-synthetic-artifact-${fixture.id}"
        val preferences = context.getSharedPreferences("bhm_app_update", Context.MODE_PRIVATE)
        val preferencesBefore = preferences.all.toMap()
        val report = JSONObject().put("project", fixture.project).put("api", Build.VERSION.SDK_INT)
            .put("payloadBytes", bytes).put("background", background)
        val monitor = instrumentation.addMonitor(IntentFilter(Intent.ACTION_VIEW).apply {
            addDataType("application/vnd.android.package-archive")
        }, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        var activityScenario: ActivityScenario<RecyclerContentTestActivity>? = null
        var operationFailure: Throwable? = null
        try {
            fixture.signIn()
            previous.writeText(sentinel)
            val hash = withContext(Dispatchers.IO) {
                val digest = MessageDigest.getInstance("SHA-256")
                val block = ByteArray(64 * 1024) { 0x5A.toByte() }
                source.outputStream().use { output -> repeat((bytes / block.size).toInt()) {
                    output.write(block)
                    digest.update(block)
                } }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
            val path = "ai/stable/apk/qa-complete-${fixture.id}.apk"
            withContext(Dispatchers.IO) {
                fixture.upload(path, bytes, hash, "application/vnd.android.package-archive", source::inputStream)
            }
            val spec = AppUpdateManager.ApkSpec(version, path, hash, bytes, null)
            val notificationsEnabled = requireNotNull(context.getSystemService(NotificationManager::class.java))
                .areNotificationsEnabled()
            expectedNotificationsEnabled?.let { assertEquals(it, notificationsEnabled) }
            report.put("notificationEnabled", notificationsEnabled)
            ActivityScenario.launch(RecyclerContentTestActivity::class.java).let { scenario ->
                activityScenario = scenario
                lateinit var foregroundContext: Context
                scenario.onActivity { foregroundContext = it }
                val firstBytes = CompletableDeferred<Unit>()
                val transferredAll = CompletableDeferred<Unit>()
                val finished = CompletableDeferred<UpdateDownloadEvent.Finished>()
                val percent = AtomicInteger(-1)
                val start = SystemClock.elapsedRealtime()
                val cpuBefore = Process.getElapsedCpuTime()
                val samples = JSONArray()
                val events = launch(Dispatchers.Main, start = CoroutineStart.UNDISPATCHED) {
                    UpdateDownloadEventBus.events.collect { event -> when (event) {
                        is UpdateDownloadEvent.Progress -> {
                            percent.set(event.percent)
                            if (event.percent in 1..99) firstBytes.complete(Unit)
                            if (event.percent == 100) transferredAll.complete(Unit)
                        }
                        is UpdateDownloadEvent.Finished -> finished.complete(event)
                    } }
                }
                val sampling = launch(Dispatchers.Default) {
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
                    if (background) {
                        withTimeout(30_000) { while (!firstBytes.isCompleted && !finished.isCompleted) delay(10) }
                        assertTrue("Background test must begin after real bytes and before completion; increase downloadCompletionMiB if needed", firstBytes.isCompleted && !finished.isCompleted)
                        scenario.moveToState(Lifecycle.State.CREATED)
                        report.put("backgroundAtPercent", percent.get())
                        assertEquals(Lifecycle.State.CREATED, scenario.state)
                    }
                    val result = withTimeout(300_000) { finished.await() }
                    report.put("transferElapsedMs", SystemClock.elapsedRealtime() - start)
                        .put("transferProcessCpuMs", Process.getElapsedCpuTime() - cpuBefore)
                    assertTrue("The SDK must transfer the entire payload, not fail early", transferredAll.isCompleted)
                    assertFalse("Matching bytes/hash cannot make a non-APK installable", result.success)
                    withTimeout(10_000) { while (UpdateDownloadState.active || updates.listFiles().orEmpty().any { it.extension == "part" }) delay(25) }
                    assertEquals(sentinel.toByteArray().size.toLong(), previous.length())
                    assertEquals(sentinel, previous.readText())
                    assertEquals(preferencesBefore, preferences.all)
                    // Seed a matching pending-install registry around the invalid bytes. A missing
                    // registry would return false before reaching the fallback's identity validation.
                    withContext(Dispatchers.IO) { source.copyTo(previous, overwrite = true) }
                    try {
                        assertTrue(preferences.edit().putString("last_downloaded_apk", previous.name)
                            .putLong("last_downloaded_apk_version", version)
                            .putString("last_downloaded_apk_sha256", hash)
                            .putLong("last_downloaded_apk_bytes", bytes).commit())
                        assertFalse(AppUpdateManager.hasPendingInstall(context, spec))
                        assertFalse(AppUpdateManager.promptInstallFromLastDownloaded(context, spec))
                    } finally {
                        previous.writeText(sentinel)
                        val editor = preferences.edit()
                        for (key in listOf("last_downloaded_apk", "last_downloaded_apk_version", "last_downloaded_apk_sha256", "last_downloaded_apk_bytes")) {
                            when (val value = preferencesBefore[key]) {
                                null -> editor.remove(key)
                                is String -> editor.putString(key, value)
                                is Long -> editor.putLong(key, value)
                                else -> error("Unexpected pending-install preference type")
                            }
                        }
                        assertTrue(editor.commit())
                    }
                    assertEquals(preferencesBefore, preferences.all)
                    assertEquals("Invalid APK must not launch an installer", 0, monitor.hits)
                    report.put("elapsedMs", SystemClock.elapsedRealtime() - start)
                        .put("processCpuMs", Process.getElapsedCpuTime() - cpuBefore)
                        .put("completeTransfer", true).put("identityRejected", true).put("pendingFallbackIdentityRejected", true)
                        .put("previousArtifactPreserved", true).put("installerHits", monitor.hits)
                } finally {
                    events.cancelAndJoin()
                    sampling.cancelAndJoin()
                    report.put("samples", samples)
                }
            }
        } catch (error: Throwable) {
            operationFailure = error
            throw error
        } finally {
            withContext(NonCancellable) {
                var cleanupFailure: Throwable? = null
                suspend fun clean(action: suspend () -> Unit) {
                    try {
                        action()
                    } catch (error: Throwable) {
                        val prior = cleanupFailure
                        if (prior == null) cleanupFailure = error else prior.addSuppressed(error)
                    }
                }
                val cleanupStart = SystemClock.elapsedRealtime()
                // Keep the actual transfer and validation in the requested lifecycle state.
                // Resume only for cleanup so OEM background freezing cannot stall Auth deletion.
                clean { activityScenario?.moveToState(Lifecycle.State.RESUMED) }
                clean {
                    context.stopService(Intent(context, UpdateDownloadService::class.java))
                    withTimeout(10_000) {
                        while (UpdateDownloadState.active || updates.listFiles().orEmpty().any { it.extension == "part" }) delay(25)
                    }
                }
                clean { instrumentation.removeMonitor(monitor) }
                clean { withContext(Dispatchers.IO) { fixture.close() } }
                clean {
                    source.delete()
                    if (previous.length() == sentinel.toByteArray().size.toLong() && previous.readText() == sentinel) previous.delete()
                }
                clean { activityScenario?.close() }
                report.put("cleanupElapsedMs", SystemClock.elapsedRealtime() - cleanupStart)
                    .put("cleanupComplete", cleanupFailure == null)
                clean {
                    val reports = File(context.filesDir, "qa-reports").apply { mkdirs() }
                    File(reports, "complete-download-${if (background) "background" else "foreground"}-${expectedNotificationsEnabled?.toString() ?: "current"}.json")
                        .writeText(report.toString(2))
                }
                cleanupFailure?.let { error ->
                    val original = operationFailure
                    if (original == null) throw error else original.addSuppressed(error)
                }
            }
        }
    }

}
