package com.cabgon.blackhawk.content.releases

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Instrumentation
import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.data.SikorskyPartsIndex
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.content.OfflineSource
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.ManualDownloadService
import com.cabgon.blackhawk.ui.ManualDownloadWork
import com.cabgon.blackhawk.ui.ManualTransfer
import com.cabgon.blackhawk.ui.MainActivity
import com.cabgon.blackhawk.ui.RegisterActivity
import com.cabgon.blackhawk.ui.StartupActivity
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.SessionFlags
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.squareup.moshi.Moshi
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Python publisher output must install and remain searchable through the actual Android readers. */
@RunWith(AndroidJUnit4::class)
class PublishedContentReleaseTest {
    @Test fun foregroundServiceCompletesAndPublishesAfterLeavingTheApp() = verifyForegroundTransfer(cancel = false)

    @Test fun cancelButtonStopsTransferAndContinuesToMainWithoutPublishingPartialContent() =
        verifyForegroundTransfer(cancel = true)

    private fun verifyForegroundTransfer(cancel: Boolean) = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        check(FirebaseApp.getInstance().options.projectId.orEmpty().startsWith("demo-"))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkg = Pkg.SIKORSKY
        val store = ContentReleaseStore(context.filesDir)
        check(store.activeIdentity(pkg) == null) { "Use a dev app without an active Sikorsky release" }
        val auth = FirebaseAuth.getInstance()
        check(auth.currentUser == null) { "Use a signed-out dev app" }
        val user = requireNotNull(auth.signInAnonymously().await().user)
        val source = PublishedAssetSource(InstrumentationRegistry.getInstrumentation().context.assets, pkg)
        val allowPdfToFinish = CompletableDeferred<Unit>()
        val heldSource = object : ContentReleaseSource by source {
            override suspend fun download(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit) {
                if (storagePath.endsWith(".pdf")) allowPdfToFinish.await()
                source.download(storagePath, destination, onProgress)
            }
        }
        val plan = requireNotNull(ContentReleaseUpdater.prepare(context, pkg, heldSource, BuildConfig.VERSION_CODE.toLong()))
        val request = ManualTransfer(user.uid, ManualDownloadWork.Release(plan), false)
        val manager = context.getSystemService(NotificationManager::class.java)
        val identity = "${plan.version}-${plan.pointer.sha256.lowercase()}"
        val generated = listOf(File(context.filesDir, "content_releases/sikorsky/$identity"),
            File(context.filesDir, "content_releases/sikorsky/active.json")) + plan.catalog.manuals.flatMap { manual ->
            listOf(File(context.filesDir, "manual_cache/${manual.localRelativePath}"),
                File(context.filesDir, "manual_cache/.verified/${manual.sha256}.stamp"))
        }
        check(generated.none(File::exists)) { "The fixture would replace an existing file" }
        try {
            ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
                scenario.onActivity { assertSame(request, ManualDownloadService.start(it, request)) }
                withTimeout(20_000) {
                    request.state.first { it.percent != null || it.success != null }
                    val initial = request.state.value
                    assertNull(initial.success)
                    while (manager.activeNotifications.none {
                            it.notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX) == 100
                        }) delay(100)
                }
                if (cancel) {
                    cancelFromStartup(context, request)
                    assertNull(store.activeIdentity(pkg))
                    assertFalse(source.downloadedPaths.any { it.endsWith(".pdf") })
                } else {
                    scenario.onActivity { assertTrue(it.moveTaskToBack(true)) }
                    allowPdfToFinish.complete(Unit)
                    val terminal = withTimeout(20_000) { request.state.first { it.success != null } }
                    assertEquals(true, terminal.success)
                    val inventory = withContext(Dispatchers.IO) { OfflineInventory.read(context, pkg) }
                    assertTrue(inventory.releaseVerified)
                    assertEquals(1, inventory.manualAvailable)
                    assertEquals(0L, inventory.pendingBytes)
                }
            }
        } finally {
            allowPdfToFinish.complete(Unit)
            try {
                withTimeout(8_000) { user.delete().await() }
            } finally {
                auth.signOut()
                manager.activeNotifications
                    .filter { it.notification.channelId == "manual_downloads" }
                    .forEach { manager.cancel(it.id) }
                generated.forEach { it.deleteRecursively() }
            }
        }
    }

    private suspend fun cancelFromStartup(context: Context, request: ManualTransfer) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(
            MainActivity::class.java.name, Instrumentation.ActivityResult(0, null), true
        )
        val binding = DeviceBindingStore(context)
        val hadKey = binding.hasKey()
        val devicePrefs = context.getSharedPreferences("device_binding", Context.MODE_PRIVATE)
        val oldUids = devicePrefs.getStringSet("bound_uids", null)?.toSet()
        val oldPackage = Prefs.getPackage(context)
        val oldLogin = SessionFlags.loginCompleted
        val oldStartup = SessionFlags.startupCompleted
        try {
            binding.keyId()
            binding.markBound(request.uid)
            Prefs.setPackage(context, request.work.pkg.name)
            SessionFlags.loginCompleted = true
            val startup = Intent(context, StartupActivity::class.java)
                .putExtra(ManualDownloadService.EXTRA_ID, request.id)
            ActivityScenario.launch<StartupActivity>(startup).use { activity ->
                activity.onActivity {
                    val cancel = it.findViewById<View>(R.id.btnCancelManualDownload)
                    assertTrue(cancel.isShown)
                    assertTrue(cancel.performClick())
                }
                val terminal = withTimeout(20_000) { request.state.first { it.success != null } }
                assertTrue(terminal.cancelRequested)
                assertEquals(false, terminal.success)
                withTimeout(10_000) {
                    while (monitor.hits == 0) delay(100)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            if (hadKey) {
                val editor = devicePrefs.edit()
                if (oldUids == null) editor.remove("bound_uids") else editor.putStringSet("bound_uids", oldUids)
                editor.commit()
            } else binding.clearBinding()
            if (oldPackage == null) Prefs.clearPackage(context) else Prefs.setPackage(context, oldPackage)
            SessionFlags.loginCompleted = oldLogin
            SessionFlags.startupCompleted = oldStartup
        }
    }

    @Test fun pythonPublishedSikorskyReleaseInstallsAndSearchesOffline() =
        verifyPublishedPackage(Pkg.SIKORSKY, "sikorsky/manuals/New Release Manual.pdf", "SIKORSKY release fixture manual")

    @Test fun pythonPublishedIadsReleaseInstallsAndSearchesOffline() =
        verifyPublishedPackage(Pkg.IADS, "iads/manuals/R00999-1-1520-237.pdf", "IADS release fixture manual")

    private fun verifyPublishedPackage(pkg: Pkg, expectedManual: String, expectedTitle: String) {
        val application = ApplicationProvider.getApplicationContext<Context>()
        val parent = File(application.cacheDir, "published-release-${UUID.randomUUID()}").apply { mkdirs() }
        val installed = File(parent, "installed").apply { mkdirs() }
        val context = object : ContextWrapper(application) { override fun getFilesDir() = installed }
        val source = PublishedAssetSource(InstrumentationRegistry.getInstrumentation().context.assets, pkg)
        try {
            runBlocking {
                val offer = requireNotNull(ContentReleaseUpdater.offer(context, pkg, source, 5101))
                assertEquals("Inspecting the offer must not download release content", 0, source.downloadedPaths.size)
                assertTrue(offer.downloadBytes > 0L)
                val plan = requireNotNull(ContentReleaseUpdater.prepare(context, offer))
                assertTrue(plan.pendingBytes > 0L)
                val pending = OfflineInventory.read(context, pkg, plan)
                assertEquals(1, pending.manualTotal)
                assertEquals(0, pending.manualAvailable)
                assertTrue(requireNotNull(pending.pendingBytes) > 0L)
                val release = ContentReleaseUpdater.install(context, plan)
                assertEquals(21L, release.version)
                val inventory = OfflineInventory.read(context, pkg)
                assertTrue(inventory.releaseVerified)
                assertEquals(OfflineSource.DOWNLOADED, inventory.queryIndex.source)
                assertEquals(OfflineSource.DOWNLOADED, inventory.partsIndex.source)
                assertTrue("The publisher PDF must actually be transported", source.downloadedPaths.any { it.endsWith(".pdf") })
                val countAfterInstall = source.downloadedPaths.size
                val currentOffer = requireNotNull(ContentReleaseUpdater.offer(context, pkg, source, 5101))
                assertEquals(0L, currentOffer.downloadBytes)
                assertEquals("A current offer must not redownload any content", countAfterInstall, source.downloadedPaths.size)
            }

            source.online = false
            // A new store and fresh readers simulate reopening after the OTA process has ended.
            val restored = requireNotNull(ContentReleaseStore(context.filesDir).active(pkg))
            assertEquals(21L, restored.version)
            val manual = ManualCatalogStore.resolveManuals(context, pkg).single()
            assertEquals(expectedManual, manual.remotePath)
            assertEquals(expectedTitle, manual.title)
            assertEquals(2, manual.pages)
            assertTrue(File(context.filesDir, "manual_cache/${manual.localRelativePath}").isFile)
            assertEquals(expectedTitle, ManualCatalogStore.resolveManualTitles(context, pkg)[expectedManual])

            val hits = requireNotNull(RAGIndex.openFromFilesOrNull(context, PackageManager.indexAssetPath(pkg)))
                .use { it.searchEnglish("NEWVALVE") }
            assertTrue("Python-generated FTS must preserve the PDF/page contract", hits.any {
                it.manual == expectedManual && it.page == 2 && it.snippet.contains("NEWVALVE")
            })
            SikorskyPartsIndex.openFromAssets(context, pkg).use { index ->
                val part = index.search("PN-1234").single()
                assertEquals(expectedManual, part.assetPath)
                assertEquals(2, part.page)
                assertEquals("PN-1234", part.partNumber)
                assertEquals("NEWVALVE fixture assembly", part.description)
            }
            val other = if (pkg == Pkg.IADS) Pkg.SIKORSKY else Pkg.IADS
            assertNull(ContentReleaseStore(context.filesDir).active(other))
        } finally { parent.deleteRecursively() }
    }

    private class PublishedAssetSource(private val assets: AssetManager, private val pkg: Pkg) : ContentReleaseSource {
        private val root = "content-release-fixtures/${pkg.name.lowercase()}"
        private val remoteAssets: Map<String, String>
        private val publishedPointer: ReleasePointer
        val downloadedPaths = mutableListOf<String>()
        var online = true

        init {
            val pointer = assets.open("$root/pointer.json").bufferedReader().use { reader ->
                requireNotNull(Moshi.Builder().build().adapter(ReleasePointer::class.java).fromJson(reader.readText()))
            }
            publishedPointer = ContentReleasePolicy.parsePointer(mapOf(
                "version" to pointer.version,
                "storagePath" to pointer.storagePath,
                "bytes" to pointer.bytes,
                "sha256" to pointer.sha256,
                "downloadBytes" to pointer.downloadBytes,
            ), pkg)
            val paths = linkedMapOf(publishedPointer.storagePath to "$root/release.json")
            val manifest = readObject("release.json")
            listOf("catalog", "queryIndex", "partsIndex").forEach { field ->
                val artifact = manifest[field] as Map<*, *>
                val path = artifact["storagePath"] as String
                paths[path] = "$root/${path.substringAfterLast('/')}"
            }
            val catalog = readObject("catalog.json")
            (catalog["manuals"] as List<*>).forEach { entry ->
                val manual = entry as Map<*, *>
                val path = manual["storagePath"] as String
                paths[path] = "$root/pdfs/${path.substringAfterLast('/')}"
            }
            remoteAssets = paths
        }

        override suspend fun pointer(pkg: Pkg): ReleasePointer? {
            check(online) { "Network is disabled for the offline-reader proof" }
            return publishedPointer.takeIf { pkg == this.pkg }
        }

        override suspend fun download(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit) {
            if (!online) throw IOException("Network is disabled for the offline-reader proof")
            val path = remoteAssets[storagePath] ?: throw IOException("Unpublished object requested: $storagePath")
            downloadedPaths += storagePath
            assets.open(path).use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
            onProgress(destination.length(), destination.length())
        }

        private fun readObject(name: String): Map<*, *> = assets.open("$root/$name").bufferedReader().use {
            requireNotNull(Moshi.Builder().build().adapter(Map::class.java).fromJson(it.readText()))
        }
    }
}
