package com.cabgon.blackhawk.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Process
import android.os.SystemClock
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.ui.fragments.AiQueryFragment
import com.cabgon.blackhawk.ui.fragments.AiQueryViewModel
import com.cabgon.blackhawk.ui.fragments.ManualsFragment
import com.cabgon.blackhawk.ui.fragments.ResultsAdapter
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit acceptance against localhost demo services; never signs in to production. */
@RunWith(AndroidJUnit4::class)
class RealIadsPackageEmulatorTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val auth get() = FirebaseAuth.getInstance()
    private val pkg = PackageManager.Pkg.IADS

    @Test fun completeRealCorpusSearchViewerAndRestartOffline(): Unit = runBlocking {
        check(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val project = requireNotNull(FirebaseApp.getInstance().options.projectId)
        check(project.startsWith("demo-") && context.packageName == "com.cabgon.blackhawk.dev")
        val stage = requireNotNull(InstrumentationRegistry.getArguments().getString("iadsQaStage"))
        require(stage in setOf("download", "offline", "cleanup"))
        val receiptFile = File(context.filesDir, "qa-iads-correction-receipt.json")
        val receipt = if (receiptFile.isFile) JSONObject(receiptFile.readText()) else JSONObject()

        if (stage == "cleanup") {
            val user = requireNotNull(auth.currentUser)
            check(user.uid == receipt.getString("uid") && user.email == receipt.getString("email"))
            user.delete().await()
            auth.signOut()
            receipt.put("authCleanedUp", true)
            receiptFile.writeText(receipt.toString(2))
            return@runBlocking
        }
        if (stage == "download") {
            if (!receipt.has("uid")) {
                check(auth.currentUser == null) { "Use a signed-out disposable dev installation" }
                val email = "iads-correction-${System.currentTimeMillis()}@example.test"
                val user = auth.createUserWithEmailAndPassword(email, "local-iads-fixture-password").await().user!!
                receipt.put("uid", user.uid).put("email", email)
                    .put("downloadProcessStart", Process.getStartElapsedRealtime())
                receiptFile.writeText(receipt.toString(2))
            }
            assertEquals(receipt.getString("uid"), auth.currentUser?.uid)
            val binding = DeviceBindingStore(context)
            binding.keyId()
            binding.markBound(receipt.getString("uid"))
            val profile = JSONObject().put("fields", JSONObject().apply {
                mapOf("uid" to receipt.getString("uid"), "email" to receipt.getString("email"),
                    "status" to "approved", "role" to "user", "grado" to "TECH", "nombre" to "IADS QA",
                    "matricula" to "TEST", "especialidad" to "QA").forEach { (key, value) ->
                    put(key, JSONObject().put("stringValue", value))
                }
            })
            val host = BuildConfig.FIREBASE_EMULATOR_HOST
            check(host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
            val connection = URL("http://$host:8080/v1/projects/$project/databases/(default)/documents/users/${receipt.getString("uid")}")
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "PATCH"
                connection.setRequestProperty("Authorization", "Bearer owner")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write(profile.toString().toByteArray()) }
                assertEquals(200, connection.responseCode)
            } finally { connection.disconnect() }
            UserSessionStore(context).saveProfile(UserProfile(receipt.getString("uid"), receipt.getString("email"),
                "TECH", "IADS QA", "TEST", "QA", "user", "approved"))
            val index = withTimeout(180_000) { AiUpdateManager.checkAndUpdateForPackage(context, pkg) }
            assertFalse(index.forceBlocked)
            assertFalse(index.events.any { it is AiUpdateManager.Event.Error })
            var applied = 0
            val result = withTimeout(1_800_000) {
                ManualUpdateManager.checkAndUpdateForPackage(context, pkg) { event ->
                    if (event is ManualUpdateManager.Event.Applied || event is ManualUpdateManager.Event.UpToDate) {
                        applied++
                        if (applied % 100 == 0) {
                            receipt.put("checkedPdfCount", applied)
                            receiptFile.writeText(receipt.toString(2))
                            android.util.Log.i("IadsAcceptance", "Verified $applied PDFs")
                        }
                    }
                }
            }
            assertFalse(result.hasErrors)
            assertEquals(4610, result.checkedCount)
            receipt.put("packageDownloaded", true).put("completedOnlineProcessStart", Process.getStartElapsedRealtime())
            receiptFile.writeText(receipt.toString(2))
        } else {
            assertTrue(receipt.getBoolean("packageDownloaded"))
            assertNotEquals(receipt.getLong("completedOnlineProcessStart"), Process.getStartElapsedRealtime())
            assertEquals(receipt.getString("uid"), auth.currentUser?.uid)
            val connectivity = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
            assertFalse(connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
        }

        val manuals = ManualCatalogStore.resolveManuals(context, pkg)
        assertEquals(4610, manuals.size)
        assertEquals(2026120801L, requireNotNull(ManualCatalogStore.loadCatalog(context, pkg)).version)
        assertTrue(manuals.all { ManualCache.getLocalIfExists(context, it.id, it.localRelativePath) != null })
        requireNotNull(RAGIndex.openFromFilesOrNull(context, PackageManager.indexAssetPath(pkg))).use { index ->
            assertTrue(index.searchEnglish("hydraulic").isNotEmpty())
        }
        SessionFlags.loginCompleted = true
        SessionFlags.startupCompleted = true
        LogoutBus.endLogout()
        Prefs.setPackage(context, pkg.name)
        Prefs.setLastMainSection(context, "Manuals")
        context.getSharedPreferences("ia_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("ai_query_experimental_warning_seen", true).commit()

        val pdfMonitor = instrumentation.addMonitor(PdfViewerActivity::class.java.name, null, false)
        var viewer: PdfViewerActivity? = null
        try {
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                scenario.onActivity { activity ->
                    val nav = activity.findViewById<NavigationView>(R.id.navView)
                    assertFalse(nav.menu.findItem(R.id.nav_manuals).isVisible)
                    assertFalse(nav.menu.performIdentifierAction(R.id.nav_manuals, 0))
                    assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is AiQueryFragment)
                }
                scenario.recreate()
                lateinit var model: AiQueryViewModel
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer)
                    assertTrue(fragment is AiQueryFragment)
                    model = ViewModelProvider(requireNotNull(fragment))[AiQueryViewModel::class.java]
                }
                await("Search index ready") { model.state.value == AiQueryViewModel.UiState.Ready }
                scenario.onActivity {
                    model.queryDraft = if (stage == "offline") "sistema hidráulico" else "hydraulic"
                    model.search()
                }
                await("Real ViewModel returns references", 120_000) { model.state.value is AiQueryViewModel.UiState.Results }
                val hits = (model.state.value as AiQueryViewModel.UiState.Results).hits
                assertTrue(hits.isNotEmpty())
                await("Results render") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val list = activity.findViewById<RecyclerView>(R.id.rvCitations)
                        ready = (list.adapter?.itemCount ?: 0) > 1 && list.findViewHolderForAdapterPosition(1) != null
                    }
                    ready
                }
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<RecyclerView>(R.id.rvCitations)
                        .findViewHolderForAdapterPosition(1)!!.itemView.performClick())
                }
                await("Expanded result row") {
                    var ready = false
                    scenario.onActivity { activity ->
                        ready = activity.findViewById<RecyclerView>(R.id.rvCitations).findViewHolderForAdapterPosition(2) is ResultsAdapter.HitVH
                    }
                    ready
                }
                scenario.onActivity { activity ->
                    val row = activity.findViewById<RecyclerView>(R.id.rvCitations).findViewHolderForAdapterPosition(2) as ResultsAdapter.HitVH
                    assertTrue(row.b.btnOpen.performClick())
                }
                viewer = instrumentation.waitForMonitorWithTimeout(pdfMonitor, 30_000) as? PdfViewerActivity
                assertNotNull(viewer)
                val openedPath = requireNotNull(viewer).intent.getStringExtra(PdfViewerActivity.EXTRA_ASSET_PATH)
                val requestedPage = requireNotNull(viewer).intent.getIntExtra(PdfViewerActivity.EXTRA_PAGE, -1)
                assertTrue(hits.any { it.manual == openedPath && it.page == requestedPage })
                await("Actual PDF loaded", 90_000) {
                    var loaded = false
                    instrumentation.runOnMainSync {
                        loaded = viewer?.findViewById<Toolbar>(R.id.toolbar)?.subtitle?.toString()?.contains(" / ") == true
                    }
                    loaded
                }
                receipt.put("${stage}SearchResults", hits.size).put("${stage}ViewerOpened", true)
                receipt.put("${stage}OpenedPath", openedPath).put("${stage}RequestedPage", requestedPage)
                receipt.put("${stage}NavigationVerified", true)
                receiptFile.writeText(receipt.toString(2))
            }
            if (stage == "download") {
                Prefs.setPackage(context, PackageManager.Pkg.SIKORSKY.name)
                Prefs.setLastMainSection(context, "Manuals")
                ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                    scenario.onActivity { activity ->
                        assertTrue(activity.findViewById<NavigationView>(R.id.navView).menu.findItem(R.id.nav_manuals).isVisible)
                        assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is ManualsFragment)
                    }
                    scenario.recreate()
                    scenario.onActivity { activity ->
                        assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is ManualsFragment)
                    }
                }
                Prefs.setPackage(context, pkg.name)
            }
            receipt.put("${stage}Verified", true).put("qaSessionSeeded", true)
            receiptFile.writeText(receipt.toString(2))
            for (name in listOf("bh_prefs", "user_session", "device_binding", "ia_prefs"))
                context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit()
        } finally {
            instrumentation.runOnMainSync { viewer?.finish() }
            instrumentation.removeMonitor(pdfMonitor)
        }
    }

    private fun await(label: String, timeout: Long = 30_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (!predicate()) {
            check(SystemClock.elapsedRealtime() < deadline) { label }
            SystemClock.sleep(100)
        }
    }
}
