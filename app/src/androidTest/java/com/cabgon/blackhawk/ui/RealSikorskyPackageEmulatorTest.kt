package com.cabgon.blackhawk.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.widget.Button
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.DeviceInstallIdentity
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.fragments.ManualsFragment
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.util.LogoutBus
import com.cabgon.blackhawk.util.ManualCache
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.SessionFlags
import com.google.android.material.navigation.NavigationView
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Explicit two-process content/UI acceptance plus online cleanup, excluded from normal CI discovery.
 * The host seeds the real catalog, 34 PDFs, index and demo channel before download.
 * SessionFlags are QA fixtures; offline content acceptance does not claim login/biometric acceptance.
 */
@RunWith(AndroidJUnit4::class)
class RealSikorskyPackageEmulatorTest {
    private lateinit var context: Context
    private lateinit var manifest: JSONObject
    private lateinit var receiptFile: File
    private lateinit var stage: String
    private lateinit var caseId: String
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val auth get() = FirebaseAuth.getInstance()
    private val host get() = BuildConfig.FIREBASE_EMULATOR_HOST
    private val project get() = FirebaseApp.getInstance().options.projectId.orEmpty()

    @Before fun setUp(): Unit = runBlocking {
        check(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        check(project.startsWith("demo-"))
        check(host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName == "com.cabgon.blackhawk.dev")
        val args = InstrumentationRegistry.getArguments()
        stage = requireNotNull(args.getString("realPackageStage")) { "Explicit realPackageStage=download|resumeonline|offline|cleanup is required" }
        require(stage in setOf("download", "resumeonline", "offline", "cleanup"))
        caseId = args.getString("realPackageCase") ?: "sikorsky-real-v2"
        require(caseId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val manifestName = requireNotNull(args.getString("realPackageManifest"))
        require(manifestName.matches(Regex("[A-Za-z0-9_.-]+[.]json")))
        val source = File(context.cacheDir, manifestName).canonicalFile
        check(source.parentFile == context.cacheDir.canonicalFile && source.isFile)
        manifest = JSONObject(source.readText())
        check(manifest.getBoolean("completed") && manifest.getInt("schemaVersion") == 1)
        check(manifest.getString("package") == "SIKORSKY" && manifest.getLong("catalogVersion") == 2L)
        check(objects("manual").size == 34 && manifest.getJSONArray("objects").length() == 36)
        receiptFile = File(context.filesDir, "qa-real-package-$caseId.json")
        if (stage == "download") {
            check(!receiptFile.exists() && auth.currentUser == null) { "Use a fresh disposable dev installation and case" }
            assertNull(ManualCatalogStore.loadCatalog(context, PackageManager.Pkg.SIKORSKY))
            val email = "package-${UUID.randomUUID()}@example.test"
            val account = withTimeout(30_000) {
                auth.createUserWithEmailAndPassword(email, "real-package-fixture-password")
                    .await().user!!
            }
            val binding = DeviceBindingStore(context)
            val fields = JSONObject()
            mapOf("uid" to account.uid, "role" to "user", "status" to "approved", "email" to "fixture@example.test",
                "grado" to "TECH", "nombre" to "Real package fixture", "matricula" to "TEST", "especialidad" to "QA",
                "deviceKeyId" to binding.keyId(), "devicePublicKey" to binding.publicKeyBase64(),
                "deviceInstallIdHash" to DeviceInstallIdentity.hash(context))
                .forEach { (key, value) -> fields.put(key, JSONObject().put("stringValue", value)) }
            request("users/${account.uid}", "PATCH", JSONObject().put("fields", fields))
            binding.markBound(account.uid)
            UserSessionStore(context).saveProfile(UserProfile(account.uid, "fixture@example.test", "TECH",
                "Real package fixture", "TEST", "QA", "user", "approved"))
            Prefs.clearPackage(context)
            val sentinel = File(File(context.cacheDir, "updates").apply { mkdirs() }, "qa-package-$caseId.apk")
            check(!sentinel.exists())
            sentinel.writeText("preserve-update-$caseId")
            receiptFile.writeText(JSONObject().put("uid", account.uid).put("email", email).put("downloadProcessStart", Process.getStartElapsedRealtime())
                .put("catalogVersion", 2).put("packageDownloaded", false).put("offlineVerified", false)
                .put("downloadStartedWithoutCatalog", true).put("downloadManifestSha256", sha256(source))
                .put("updates", updateFiles()).put("updatePreferences", updatePreferences()).toString(2))
        } else if (stage == "resumeonline") {
            val receipt = JSONObject(receiptFile.readText())
            verifyFixtureIdentity(receipt)
            assertFalse("Only an incomplete download/UI phase can be resumed", receipt.getBoolean("packageDownloaded"))
            assertFalse(receipt.getBoolean("offlineVerified"))
            assertFalse(receipt.optBoolean("cleanupPending") || receipt.optBoolean("authCleanedUp"))
            assertEquals(2L, receipt.getLong("catalogVersion"))
            assertTrue(receipt.getLong("downloadProcessStart") > 0L)
            assertEquals("SIKORSKY", Prefs.getPackage(context))
            verifyPackageBytes()
            verifyUpdates(receipt)
            receipt.put("resumedAfterViewerFailure", true).put("resumeManifestSha256", sha256(source))
                .put("cachedPayloadVerifiedBeforeResume", true)
            // Preserve the original download attempt and account. A resumed UI
            // check never claims a second fresh download of the cached payload.
            receiptFile.writeText(receipt.toString(2))
        } else if (stage == "offline") {
            val receipt = JSONObject(receiptFile.readText())
            assertTrue(receipt.getBoolean("packageDownloaded"))
            assertNotEquals("Stop the process between stages", receipt.getLong("downloadProcessStart"), Process.getStartElapsedRealtime())
            if (receipt.has("completedOnlineProcessStart")) {
                assertNotEquals("Stop the completed online process before offline verification",
                    receipt.getLong("completedOnlineProcessStart"), Process.getStartElapsedRealtime())
            }
            verifyFixtureIdentity(receipt)
            val cm = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
            assertFalse("Offline stage requires network disabled", cm.activeNetwork?.let(cm::getNetworkCapabilities)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            assertEquals("SIKORSKY", Prefs.getPackage(context))
        } else {
            val receipt = JSONObject(receiptFile.readText())
            check(receipt.getString("email").startsWith("package-") && receipt.getString("email").endsWith("@example.test"))
            receipt.put("cleanupPending", true)
            receiptFile.writeText(receipt.toString(2))
            val account = requireNotNull(auth.currentUser) { "Cached fixture Auth is missing; use host cleanup for the receipt UID" }
            assertEquals("Cleanup must not delete a different account", receipt.getString("uid"), account.uid)
            assertEquals(receipt.getString("email"), account.email)
        }
        // Auth identity and online validation were established in the online phase.
        // These flags grant the test session only; actual post-death credentials are tested separately.
        SessionFlags.loginCompleted = true
        SessionFlags.startupCompleted = false
        LogoutBus.endLogout()
        Prefs.clearLastMainSection(context)
        Prefs.clearLastPdfState(context)
        check(context.getSharedPreferences("ia_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("ai_query_experimental_warning_seen", true).commit())
    }

    @Test fun realPackageSelectionAndManualUiSurviveProcessRestartOffline(): Unit = runBlocking {
        val receipt = JSONObject(receiptFile.readText())
        if (stage == "cleanup") {
            val account = requireNotNull(auth.currentUser)
            assertEquals(receipt.getString("uid"), account.uid)
            assertEquals(receipt.getString("email"), account.email)
            withTimeout(30_000) { account.delete().await() }
            request("users/${receipt.getString("uid")}", "DELETE")
            auth.signOut()
            assertNull(auth.currentUser)
            flushPreferences()
            receipt.put("authCleanedUp", true).put("cleanupPending", false)
            receiptFile.writeText(receipt.toString(2))
            return@runBlocking
        }
        val mainMonitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        val pdfMonitor = instrumentation.addMonitor(PdfViewerActivity::class.java.name, null, false)
        var main: MainActivity? = null
        var viewer: PdfViewerActivity? = null
        val start = SystemClock.elapsedRealtime()
        try {
            val intent = Intent(context, StartupActivity::class.java).putExtra(StartupActivity.EXTRA_FORCE_SELECT_PKG, true)
            ActivityScenario.launch<StartupActivity>(intent).use { startup ->
                await("Actual Sikorsky selector must be enabled", 120_000) {
                    var ready = false
                    startup.onActivity { ready = it.findViewById<Button>(R.id.btnSikorsky)?.let { button -> button.isShown && button.isEnabled } == true }
                    ready
                }
                startup.onActivity { assertTrue(it.findViewById<Button>(R.id.btnSikorsky).performClick()) }
                await("Package pipeline must finish with an enabled Enter button", 600_000) {
                    var ready = false
                    startup.onActivity { ready = it.findViewById<Button>(R.id.btnEnter)?.let { button -> button.isShown && button.isEnabled && button.text.toString() == it.getString(R.string.entrar) } == true }
                    ready
                }
                assertEquals("SIKORSKY", Prefs.getPackage(context))
                startup.onActivity {
                    val complete = StartupActivity::class.java.getDeclaredMethod("hasCompleteLocalPackage", Context::class.java, PackageManager.Pkg::class.java)
                        .apply { isAccessible = true }.invoke(it, context, PackageManager.Pkg.SIKORSKY) as Boolean
                    assertTrue("Production package-completeness check must accept the whole package", complete)
                }
                verifyPackageBytes()
                verifyUpdates(receipt)
                receipt.put("packageBytesVerified", true).put("manualSha256VerifiedCount", 34)
                    .put("ragSha256Verified", true).put("productionCompletenessAccepted", true)
                    .put("updatesPreservedBeforeViewer", true)
                receiptFile.writeText(receipt.toString(2))
                startup.onActivity { assertTrue(it.findViewById<Button>(R.id.btnEnter).performClick()) }
                main = instrumentation.waitForMonitorWithTimeout(mainMonitor, 30_000) as? MainActivity
                assertNotNull("Enter must open the real MainActivity", main)
            }
            val activity = requireNotNull(main)
            instrumentation.runOnMainSync {
                val navigation = activity.findViewById<NavigationView>(R.id.navView)
                assertTrue(navigation.menu.performIdentifierAction(R.id.nav_manuals, 0))
                activity.supportFragmentManager.executePendingTransactions()
                assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is ManualsFragment)
            }
            val catalog = ManualCatalogStore.resolveManuals(context, PackageManager.Pkg.SIKORSKY)
            val chapter = catalog.indexOfFirst { it.remotePath == "sikorsky/manuals/Capitulo 1.pdf" }
            assertTrue(chapter >= 0)
            await("All 34 real manuals must be visible to the production adapter") {
                var count = -1
                instrumentation.runOnMainSync { count = activity.findViewById<RecyclerView>(R.id.rvManuals).adapter?.itemCount ?: -1 }
                count == 34
            }
            instrumentation.runOnMainSync { activity.findViewById<RecyclerView>(R.id.rvManuals).scrollToPosition(chapter) }
            await("Chapter one row must be laid out") {
                var ready = false
                instrumentation.runOnMainSync { ready = activity.findViewById<RecyclerView>(R.id.rvManuals).findViewHolderForAdapterPosition(chapter) != null }
                ready
            }
            instrumentation.runOnMainSync { assertTrue(activity.findViewById<RecyclerView>(R.id.rvManuals).findViewHolderForAdapterPosition(chapter)!!.itemView.performClick()) }
            viewer = instrumentation.waitForMonitorWithTimeout(pdfMonitor, 30_000) as? PdfViewerActivity
            assertNotNull("Real manual row must launch PdfViewerActivity", viewer)
            val chapterFile = requireNotNull(ManualCache.getLocalIfExists(context, catalog[chapter].id, catalog[chapter].localRelativePath))
            val pages = render(chapterFile)
            await("Viewer must load the actual PDF document", 60_000) {
                var loaded = false
                instrumentation.runOnMainSync { loaded = requireNotNull(viewer).findViewById<Toolbar>(R.id.toolbar).subtitle?.toString()?.endsWith(" / $pages") == true }
                loaded
            }
            verifyUpdates(receipt)
            receipt.put(if (stage == "offline") "offlineVerified" else "packageDownloaded", true)
                .put("manualCount", 34).put("catalogVersion", 2).put("chapterOnePages", pages)
                .put("${stage}ElapsedMs", SystemClock.elapsedRealtime() - start)
                .put("${stage}ProcessId", Process.myPid()).put("qaSessionSeeded", true)
            if (stage != "offline") receipt.put("completedOnlineProcessStart", Process.getStartElapsedRealtime())
            receiptFile.writeText(receipt.toString(2))
            flushPreferences()
        } finally {
            instrumentation.runOnMainSync { viewer?.finish(); main?.finish() }
            instrumentation.removeMonitor(pdfMonitor)
            instrumentation.removeMonitor(mainMonitor)
        }
    }

    private fun verifyFixtureIdentity(receipt: JSONObject) {
        val email = receipt.getString("email")
        check(email.startsWith("package-") && email.endsWith("@example.test"))
        val account = requireNotNull(auth.currentUser) { "The original QA fixture Auth must still be cached" }
        assertEquals("Never reuse a different account", receipt.getString("uid"), account.uid)
        assertEquals(email, account.email)
    }

    private fun verifyPackageBytes() {
        val catalog = requireNotNull(ManualCatalogStore.loadCatalog(context, PackageManager.Pkg.SIKORSKY))
        assertEquals(2L, catalog.version)
        val resolved = ManualCatalogStore.resolveManuals(context, PackageManager.Pkg.SIKORSKY)
        assertEquals(34, resolved.size)
        for (entry in objects("manual")) {
            val meta = resolved.single { it.remotePath == entry.getString("storagePath") }
            val file = requireNotNull(ManualCache.getLocalIfExists(context, meta.id, meta.localRelativePath))
            assertEquals(entry.getLong("bytes"), file.length())
            assertEquals(entry.getString("sha256"), sha256(file))
        }
        val index = manifest.getJSONObject("index")
        val indexFile = AiUpdateManager.cachedIndexFile(context, PackageManager.indexAssetPath(PackageManager.Pkg.SIKORSKY))
        assertEquals(index.getLong("bytes"), indexFile.length())
        assertEquals(index.getString("sha256"), sha256(indexFile))
    }

    private fun render(file: File): Int = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { pdf ->
            assertTrue(pdf.pageCount > 0)
            pdf.openPage(0).use { page ->
                val bitmap = Bitmap.createBitmap(320, (320L * page.height / page.width).toInt().coerceIn(1, 1024), Bitmap.Config.ARGB_8888)
                try { bitmap.eraseColor(Color.WHITE); page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                finally { bitmap.recycle() }
            }
            pdf.pageCount
        }
    }

    private fun objects(kind: String): List<JSONObject> = manifest.getJSONArray("objects").let { array ->
        (0 until array.length()).map(array::getJSONObject).filter { it.getString("kind") == kind }
    }

    private fun updateFiles(): JSONObject = JSONObject().apply {
        val root = File(context.cacheDir, "updates")
        if (root.isDirectory) root.walkTopDown().filter(File::isFile).forEach { put(it.relativeTo(root).invariantSeparatorsPath, sha256(it)) }
    }
    private fun updatePreferences() = JSONObject(context.getSharedPreferences("bhm_app_update", Context.MODE_PRIVATE).all)
    private fun verifyUpdates(receipt: JSONObject) {
        val expected = receipt.getJSONObject("updates")
        val current = updateFiles()
        assertEquals(expected.keys().asSequence().toSet(), current.keys().asSequence().toSet())
        expected.keys().forEach { key -> assertEquals(expected.getString(key), current.getString(key)) }
        val expectedPrefs = receipt.getJSONObject("updatePreferences")
        val currentPrefs = updatePreferences()
        assertEquals(expectedPrefs.keys().asSequence().toSet(), currentPrefs.keys().asSequence().toSet())
        expectedPrefs.keys().forEach { key -> assertEquals(expectedPrefs.get(key), currentPrefs.get(key)) }
    }

    private fun flushPreferences() {
        val app = FirebaseApp.getInstance()
        for (name in listOf("user_session", "device_binding", "bh_prefs", "ia_prefs", "ai_ota_prefs", "manual_manifest_prefs",
            "com.google.firebase.auth.api.Store.${app.persistenceKey}")) {
            check(context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit())
        }
    }
    private fun request(path: String, method: String, body: JSONObject? = null) {
        check(project.startsWith("demo-"))
        val connection = URL("http://$host:8080/v1/projects/$project/databases/(default)/documents/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000; connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            check(connection.responseCode in 200..299 || (method == "DELETE" && connection.responseCode == 404)) {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
        } finally { connection.disconnect() }
    }
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun await(message: String, timeoutMs: Long = 30_000, predicate: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < until) { if (predicate()) return; SystemClock.sleep(50) }
        fail(message)
    }
}
