package com.cabgon.blackhawk.ui

import android.content.Context
import android.content.Intent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.util.Log
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.generalities.GeneralitiesFragment
import com.cabgon.blackhawk.content.generalities.GeneralitiesSectionFragment
import com.cabgon.blackhawk.content.generalities.GeneralitiesUpdateManager
import com.cabgon.blackhawk.data.DbProvider
import com.cabgon.blackhawk.data.db.AppDbProvider
import com.cabgon.blackhawk.data.local.enruta.EnRutaRecargaEntity
import com.cabgon.blackhawk.data.local.enruta.EnRutaStatusEntity
import com.cabgon.blackhawk.data.preflight.PreflightRemoteSync
import com.cabgon.blackhawk.data.preflight.PreflightRepository
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.DeviceInstallIdentity
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.ui.admin.AdminHomeFragment
import com.cabgon.blackhawk.ui.admin.users.UsersAdminFragment
import com.cabgon.blackhawk.ui.admin.users.UsersListFragment
import com.cabgon.blackhawk.ui.admin.users.UsersAdapter
import com.cabgon.blackhawk.ui.fragments.AiQueryFragment
import com.cabgon.blackhawk.ui.fragments.PreflightChecklistFragment
import com.cabgon.blackhawk.ui.fragments.PreflightListFragment
import com.cabgon.blackhawk.ui.fragments.PartNumbersFragment
import com.cabgon.blackhawk.ui.enruta.EnRutaDetailFragment
import com.cabgon.blackhawk.ui.preflight.PreflightNewDialog
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.ui.widgets.RecyclerContentLayout
import com.cabgon.blackhawk.util.LogoutBus
import com.cabgon.blackhawk.util.ManualCache
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.SessionFlags
import com.cabgon.blackhawk.util.navigateClean
import com.google.android.material.navigation.NavigationView
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.google.android.material.tabs.TabLayout
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real MainActivity navigation and callable lifecycle, only in the disposable dev/demo app. */
@RunWith(AndroidJUnit4::class)
class PrivilegedNavigationEmulatorTest {
    private lateinit var context: Context
    private lateinit var auth: FirebaseAuth
    private lateinit var project: String
    private lateinit var callerUid: String
    private val host get() = BuildConfig.FIREBASE_EMULATOR_HOST
    private val createdUids = mutableListOf<String>()
    private val preferencesBefore = mutableMapOf<String, Map<String, *>>()
    private var hadDeviceKey = false
    private var flagsBefore = emptyList<Boolean>()
    private var logoutBefore = false

    @Before fun setUp(): Unit = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName == "com.cabgon.blackhawk.dev")
        project = FirebaseApp.getInstance().options.projectId.orEmpty()
        check(project.startsWith("demo-"))
        check(host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        auth = FirebaseAuth.getInstance()
        check(auth.currentUser == null) { "Use a signed-out disposable dev installation" }
        for (name in listOf("user_session", "bh_prefs", "device_binding", "ia_prefs")) {
            preferencesBefore[name] = context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toMap()
        }
        flagsBefore = listOf(SessionFlags.loginCompleted, SessionFlags.startupCompleted,
            SessionFlags.biometricUnlockCompleted, SessionFlags.suppressBiometricAutoPromptAfterLogout)
        logoutBefore = LogoutBus.isLoggingOut()
        val binding = DeviceBindingStore(context)
        hadDeviceKey = binding.hasKey()
        callerUid = createAccount(auth, "navigation-admin")
        profile(callerUid, "admin", "approved")
        binding.keyId()
        binding.markBound(callerUid)
        UserSessionStore(context).saveProfile(UserProfile(callerUid, "navigation@example.test", "TECH",
            "Navigation fixture", "TEST", "maintenance", "admin", "approved"))
        Prefs.setPackage(context, "SIKORSKY")
        Prefs.clearLastMainSection(context)
        Prefs.clearLastPdfState(context)
        assertTrue(context.getSharedPreferences("ia_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("ai_query_experimental_warning_seen", true).commit())
        SessionFlags.loginCompleted = true
        SessionFlags.startupCompleted = true
        LogoutBus.endLogout()
    }

    @After fun tearDown() {
        if (!::auth.isInitialized || preferencesBefore.isEmpty()) return
        auth.signOut()
        flushSignedOutAuth(FirebaseApp.getInstance())
        for (uid in createdUids) {
            request(8080, firestorePath("users/$uid"), "DELETE")
            request(9099, authPath("delete"), "POST", JSONObject().put("localId", uid))
        }
        if (::callerUid.isInitialized) {
            auditNames().forEach { request(8080, "/v1/$it", "DELETE") }
        }
        if (!hadDeviceKey) DeviceBindingStore(context).clearBinding()
        preferencesBefore.forEach { (name, values) ->
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            values.forEach { (key, value) -> when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> error("Unsupported preference value")
            } }
            assertTrue(editor.commit())
        }
        SessionFlags.loginCompleted = flagsBefore[0]
        SessionFlags.startupCompleted = flagsBefore[1]
        SessionFlags.biometricUnlockCompleted = flagsBefore[2]
        SessionFlags.suppressBiometricAutoPromptAfterLogout = flagsBefore[3]
        if (logoutBefore) LogoutBus.beginLogout() else LogoutBus.endLogout()
    }

    @Test fun demotionToUserClearsAdminScreensAndBackHistoryAcrossRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openUsersAndAdminBackStack(scenario)
            profile(callerUid, "user", "approved")
            awaitMain(scenario, "Role downgrade must leave the admin screen") { activity ->
                UserSessionStore(activity).getProfile()?.role == "user" && isQueries(activity)
            }
            assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
            scenario.recreate()
            assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
            // A stale AdminHome drawer-history entry would reopen privilege here.
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitCondition("Back must finish Main instead of restoring admin history") { scenario.state == Lifecycle.State.DESTROYED }
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    @Test fun downgradeWhileStateIsSavedExitsOnResumeEvenWhenModeratorAccessRemains() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openUsersAndAdminBackStack(scenario)
            lateinit var stoppedActivity: MainActivity
            scenario.onActivity { stoppedActivity = it }
            scenario.moveToState(Lifecycle.State.CREATED)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                assertTrue("Fixture must exercise the saved-state branch", stoppedActivity.supportFragmentManager.isStateSaved)
            }
            profile(callerUid, "moderator", "approved")
            awaitCondition("Stopped activity must observe the remote role update") {
                UserSessionStore(context).getProfile()?.role == "moderator"
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            awaitMain(scenario, "Deferred privileged exit must complete on resume", ::isQueries)
            assertQueriesAndNoPrivilegedFragments(scenario, canModerate = true)
            scenario.recreate()
            assertQueriesAndNoPrivilegedFragments(scenario, canModerate = true)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            awaitCondition("Back must finish Main instead of restoring admin history") { scenario.state == Lifecycle.State.DESTROYED }
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    @Test fun callableLifecycleSynchronizesStatusAuthAndAuditForDisposableAccount(): Unit = runBlocking {
        val temporaryApp = temporaryTargetApp()
        try {
            val targetAuth = FirebaseAuth.getInstance(temporaryApp).apply { useEmulator(host, 9099) }
            val target = createAccount(targetAuth, "lifecycle-target")
            profile(target, "user", "pending")
            val functions = FirebaseFunctions.getInstance("us-central1")
            suspend fun call(name: String, fields: Map<String, String>) {
                withTimeout(60_000) { functions.getHttpsCallable(name).call(fields + ("targetUid" to target)).await() }
            }
            call("adminSetUserStatus", mapOf("status" to "rejected"))
            assertStatus(target, "rejected")
            call("adminSetUserStatus", mapOf("status" to "approved"))
            assertStatus(target, "approved")
            assertFalse(authRecord(target).optBoolean("disabled", false))
            call("adminSuspendUser", mapOf("reason" to "isolated navigation acceptance"))
            assertStatus(target, "suspended")
            assertTrue(authRecord(target).getBoolean("disabled"))
            call("adminSetUserStatus", mapOf("status" to "approved"))
            assertStatus(target, "approved")
            assertFalse(authRecord(target).optBoolean("disabled", false))
            call("adminSetUserRole", mapOf("role" to "moderator"))
            assertEquals("moderator", readProfile(target).getJSONObject("role").getString("stringValue"))
            call("adminDeleteUser", emptyMap())
            assertEquals(404, request(8080, firestorePath("users/$target"), "GET").first)
            val lookup = request(9099, authPath("lookup"), "POST", JSONObject().put("localId", JSONArray().put(target)))
            assertTrue("Deleted Auth identity must be absent", (lookup.first == 200 && JSONObject(lookup.second)
                .optJSONArray("users").let { it == null || it.length() == 0 }) ||
                (lookup.first == 400 && lookup.second.contains("USER_NOT_FOUND")))
            assertEquals("Each successful mutation must have an audit record", 6, auditNames().size)
        } finally {
            FirebaseAuth.getInstance(temporaryApp).signOut()
            flushSignedOutAuth(temporaryApp)
            temporaryApp.delete()
        }
    }

    @Test fun approvedAdminCanOpenDeleteConfirmationForAnotherModeratorWithoutDeletingIt(): Unit = runBlocking {
        val temporaryApp = temporaryTargetApp()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo = serviceInfo
        try {
            val targetAuth = FirebaseAuth.getInstance(temporaryApp).apply { useEmulator(host, 9099) }
            val target = createAccount(targetAuth, "delete-confirmation-target")
            profile(target, "moderator", "approved")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                openModeratorDeleteConfirmation(scenario, target)
                assertTrue(awaitNode("android:id/button2").performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals("Canceling confirmation must preserve the profile", "moderator",
                    readProfile(target).getJSONObject("role").getString("stringValue"))
                assertFalse("Canceling confirmation must preserve the Auth identity", authRecord(target).optBoolean("disabled", false))
                assertTrue("No destructive callable should run just from opening confirmation", auditNames().isEmpty())
            }
        } finally {
            serviceInfo.flags = previousFlags
            automation.serviceInfo = serviceInfo
            FirebaseAuth.getInstance(temporaryApp).signOut()
            flushSignedOutAuth(temporaryApp)
            temporaryApp.delete()
        }
    }

    @Test fun roleDowngradeClosesOpenDeleteConfirmationAcrossRecreationAndBack(): Unit = runBlocking {
        val temporaryApp = temporaryTargetApp()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo = serviceInfo
        try {
            val targetAuth = FirebaseAuth.getInstance(temporaryApp).apply { useEmulator(host, 9099) }
            val target = createAccount(targetAuth, "open-dialog-downgrade-target")
            profile(target, "moderator", "approved")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                openModeratorDeleteConfirmation(scenario, target)
                profile(callerUid, "user", "approved")
                awaitMain(scenario, "Role downgrade must exit Users with an open confirmation") { activity ->
                    UserSessionStore(activity).getProfile()?.role == "user" && isQueries(activity)
                }
                assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
                assertNoAdminDialog()
                scenario.recreate()
                assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                assertQueriesAndNoPrivilegedFragments(scenario, canModerate = false)
                assertNoAdminDialog()
                assertEquals("Downgrading with confirmation open must not delete the target", "moderator",
                    readProfile(target).getJSONObject("role").getString("stringValue"))
                assertFalse(authRecord(target).optBoolean("disabled", false))
                assertTrue("A dismissed confirmation must not invoke adminDeleteUser", auditNames().isEmpty())
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                awaitCondition("Back must finish Main without restoring an admin window") { scenario.state == Lifecycle.State.DESTROYED }
                assertNoAdminDialog()
            }
        } finally {
            serviceInfo.flags = previousFlags
            automation.serviceInfo = serviceInfo
            FirebaseAuth.getInstance(temporaryApp).signOut()
            flushSignedOutAuth(temporaryApp)
            temporaryApp.delete()
        }
    }

    @Test fun isolatedPdfServiceLoadsRealDocumentAndSurvivesViewerRecreation() {
        val relativePath = "sikorsky/manuals/qa-isolated-${UUID.randomUUID()}.pdf"
        val manualId = MessageDigest.getInstance("SHA-1").digest(relativePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = ManualCache.localFileFor(context, manualId, relativePath)
        check(!file.exists())
        try {
            val document = PdfDocument()
            try {
                val page = document.startPage(PdfDocument.PageInfo.Builder(320, 480, 1).create())
                page.canvas.drawText("Isolated PDF service QA fixture", 20f, 40f, Paint().apply { textSize = 14f })
                document.finishPage(page)
                file.outputStream().use(document::writeTo)
            } finally {
                document.close()
            }
            assertTrue(file.length() > 0L)
            val intent = Intent(context, PdfViewerActivity::class.java)
                .putExtra(PdfViewerActivity.EXTRA_ASSET_PATH, relativePath)
                .putExtra(PdfViewerActivity.EXTRA_PAGE, 1)
            ActivityScenario.launch<PdfViewerActivity>(intent).use { scenario ->
                fun assertDocumentLoaded() {
                    awaitCondition("AndroidX PDF isolated service must load the real one-page document") {
                        var loaded = false
                        scenario.onActivity { viewer ->
                            val documentLoaded = PdfViewerActivity::class.java.getDeclaredField("documentLoaded")
                                .apply { isAccessible = true }.getBoolean(viewer)
                            val pageCount = PdfViewerActivity::class.java.getDeclaredField("pageCount")
                                .apply { isAccessible = true }.getInt(viewer)
                            loaded = documentLoaded && pageCount == 1 &&
                                viewer.findViewById<Toolbar>(R.id.toolbar).subtitle?.toString() == "1 / 1"
                        }
                        loaded
                    }
                }
                assertDocumentLoaded()
                scenario.recreate()
                assertDocumentLoaded()
                assertEquals("Viewer must keep the legitimate fixture identity", callerUid, auth.currentUser?.uid)
            }
        } finally {
            assertTrue("Delete only the private synthetic PDF after closing its viewer", !file.exists() || file.delete())
        }
    }

    @Test fun preflightRealFormPersistsOfflineAndReconnectsWithOneIdentity(): Unit = runBlocking {
        val firestore = FirebaseFirestore.getInstance()
        val repository = PreflightRepository(context)
        val dao = DbProvider.preflight(context).dao()
        val collection = firestore.collection(PreflightRemoteSync.COLLECTION_PREFLIGHT).whereEqualTo("userId", callerUid)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val serviceInfo = automation.serviceInfo
        val previousFlags = serviceInfo.flags
        serviceInfo.flags = previousFlags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo = serviceInfo
        var inspectionId = -1L
        try {
            assertTrue(withTimeout(15_000) { collection.get(Source.SERVER).await() }.isEmpty)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                openDrawer(scenario, R.id.nav_preflight)
                awaitMain(scenario, "Real Preflight list must open") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is PreflightListFragment
                }
                withTimeout(10_000) { firestore.disableNetwork().await() }
                Log.i("BhmUiAcceptance", "offlineMode=firestore-sdk-disabled; physicalNetworkUnchanged=true")
                scenario.onActivity { assertTrue(it.findViewById<View>(R.id.fab).performClick()) }
                awaitMain(scenario, "The actual new-preflight dialog must be visible") {
                    (it.supportFragmentManager.findFragmentByTag("new_preflight") as? PreflightNewDialog)?.dialog?.isShowing == true
                }
                scenario.onActivity { activity ->
                    val dialog = (activity.supportFragmentManager.findFragmentByTag("new_preflight") as PreflightNewDialog).dialog as AlertDialog
                    dialog.findViewById<AutoCompleteTextView>(R.id.etMatAeronave)!!.setText("1091", false)
                    val hours = dialog.findViewById<EditText>(R.id.etHsTot)!!
                    hours.setText("1234.5")
                    assertTrue(hours.requestFocus())
                    activity.getSystemService(InputMethodManager::class.java).showSoftInput(hours, InputMethodManager.SHOW_IMPLICIT)
                    assertTrue(hours.hasFocus())
                    assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
                }
                awaitMain(scenario, "Creating through the form must open the real checklist") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is PreflightChecklistFragment &&
                        (it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount ?: 0) > 2
                }
                val rows = withTimeout(10_000) { repository.observe().first { it.size == 1 } }
                inspectionId = rows.single().header.id
                assertEquals("1234.5", rows.single().header.hsTotales)
                var toggledItemId = -1L
                // The real template starts with a header, warning and actionable step.
                scenario.onActivity { it.findViewById<RecyclerView>(R.id.recycler).scrollToPosition(2) }
                awaitMain(scenario, "An actionable checklist checkbox must be laid out") { activity ->
                    val recycler = activity.findViewById<RecyclerView>(R.id.recycler)
                    (0 until recycler.childCount).mapNotNull { recycler.getChildAt(it).findViewById<CheckBox>(R.id.check) }
                        .any { it.isEnabled && !it.isChecked }
                }
                scenario.onActivity { activity ->
                    val recycler = activity.findViewById<RecyclerView>(R.id.recycler)
                    val child = (0 until recycler.childCount).map(recycler::getChildAt)
                        .first { it.findViewById<CheckBox>(R.id.check)?.let { check -> check.isEnabled && !check.isChecked } == true }
                    toggledItemId = recycler.getChildViewHolder(child).itemId
                    val checkbox = child.findViewById<CheckBox>(R.id.check)
                    // CompoundButton toggles before View.performClick(); its return
                    // value is false when only OnCheckedChangeListener is installed.
                    checkbox.performClick()
                    assertTrue("The actual checkbox click must toggle its state", checkbox.isChecked)
                }
                awaitCondition("Real checkbox change must persist locally") {
                    runBlocking { repository.getItems(inspectionId).any { it.id == toggledItemId && it.checked } }
                }
                scenario.onActivity { assertTrue(it.findViewById<View>(R.id.btnGuardar).performClick()) }
                assertTrue(awaitNode("android:id/button2").performAction(AccessibilityNodeInfo.ACTION_CLICK))
                awaitMain(scenario, "Saving the draft must return to the list") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is PreflightListFragment &&
                        it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount == 1
                }
                awaitCondition("An offline upload must reserve an identity without acknowledging it") {
                    runBlocking { dao.getInspection(inspectionId, callerUid)?.inspection?.let { it.dirty && !it.syncId.isNullOrBlank() } == true }
                }
                val reservedId = requireNotNull(dao.getInspection(inspectionId, callerUid)?.inspection?.syncId)
                // Identity is reserved before the asynchronous SDK write is queued.
                awaitCondition("The reserved identity must reach the SDK pending-write cache") {
                    runBlocking {
                        withTimeout(5_000) { collection.get(Source.CACHE).await() }.documents.any {
                            it.id == reservedId && it.metadata.hasPendingWrites()
                        }
                    }
                }
                val pending = withTimeout(10_000) { collection.get(Source.CACHE).await() }
                assertEquals(listOf(reservedId), pending.documents.map { it.id })
                assertTrue("SDK-disabled network must leave the real write pending", pending.documents.single().metadata.hasPendingWrites())
                scenario.onActivity { it.findViewById<RecyclerView>(R.id.recycler).scrollToPosition(0) }
                awaitMain(scenario, "The saved draft row must be visible") {
                    it.findViewById<RecyclerView>(R.id.recycler).findViewHolderForAdapterPosition(0) != null
                }
                scenario.onActivity { assertTrue(it.findViewById<RecyclerView>(R.id.recycler).findViewHolderForAdapterPosition(0)!!.itemView.performClick()) }
                awaitMain(scenario, "Reopening must restore the real checklist") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is PreflightChecklistFragment &&
                        (it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount ?: 0) > 2
                }
                assertTrue(repository.getItems(inspectionId).single { it.id == toggledItemId }.checked)
                scenario.recreate()
                awaitMain(scenario, "Recreated offline checklist must load saved rows") {
                    (it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount ?: 0) > 2
                }
                scenario.onActivity { it.findViewById<RecyclerView>(R.id.recycler).scrollToPosition(2) }
                awaitMain(scenario, "The real checkbox must remain checked after reopening and recreation") { activity ->
                    val recycler = activity.findViewById<RecyclerView>(R.id.recycler)
                    (0 until recycler.childCount).map(recycler::getChildAt).any { child ->
                        recycler.getChildViewHolder(child).itemId == toggledItemId &&
                            child.findViewById<CheckBox>(R.id.check)?.isChecked == true
                    }
                }
                assertTrue(repository.getItems(inspectionId).single { it.id == toggledItemId }.checked)
                assertEquals(reservedId, dao.getInspection(inspectionId, callerUid)?.inspection?.syncId)
                withTimeout(10_000) { firestore.enableNetwork().await() }
                withTimeout(20_000) { firestore.waitForPendingWrites().await() }
                withTimeout(20_000) { PreflightRemoteSync(context, firestore).syncDirtyInspections(callerUid) }
                val remote = withTimeout(15_000) { collection.get(Source.SERVER).await() }
                assertEquals("Reconnect and repeated sync must create exactly one remote identity", listOf(reservedId), remote.documents.map { it.id })
                assertEquals(1, repository.observe().first().size)
                assertEquals(reservedId, dao.getInspection(inspectionId, callerUid)?.inspection?.syncId)
                assertFalse(dao.getInspection(inspectionId, callerUid)!!.inspection.dirty)
                assertTrue((remote.documents.single().get("items") as List<*>).filterIsInstance<Map<*, *>>().any { it["checked"] == true })
                Log.i("BhmUiAcceptance", "preflightForm=true; savedReopened=true; recreated=true; remoteIdentityCount=1")
            }
        } finally {
            try {
                withTimeout(10_000) { firestore.enableNetwork().await() }
                withTimeout(20_000) { firestore.waitForPendingWrites().await() }
                val rows = repository.observe().first()
                for (row in rows) {
                    dao.getInspection(row.header.id, callerUid)?.inspection?.syncId?.let {
                        request(8080, firestorePath("${PreflightRemoteSync.COLLECTION_PREFLIGHT}/$it"), "DELETE")
                    }
                    repository.delete(row.header.id)
                }
            } finally {
                serviceInfo.flags = previousFlags
                automation.serviceInfo = serviceInfo
            }
        }
    }

    @Test fun largeRecargaListRecyclesWithoutEditingAnotherRowAndModulesSurviveRecreation(): Unit = runBlocking {
        val dao = AppDbProvider.get(context).enRutaDao()
        val mat = "QA-${UUID.randomUUID()}"
        val statusId = dao.insertStatus(EnRutaStatusEntity(
            matAeronave = mat, lastEditDate = "03/12/2026", lastEditTimestamp = System.currentTimeMillis(),
            lastEditorUserId = callerUid, categoria = "A", ubicacion = "QA", tipoOps = "TEST",
            horasVuelo = 1.0, horasTotales = 100.0, horasDisponibles = 20.0, proxInspeccion = 40,
            motor1Lcf1 = 0, motor1Lcf2 = 0, motor1Index = 0, motor1Horas = 0,
            motor2Lcf1 = 0, motor2Lcf2 = 0, motor2Index = 0, motor2Horas = 0,
            apuHoras = 0, apuEventos = 0, reportes = "QA fixture", isDirty = true))
        dao.insertRecargas((0 until 200).map { EnRutaRecargaEntity(enRutaId = statusId, folio = "QA-$it",
            recargaLitros = 100 + it, ubicacion = "Fixture $it", createdAt = it.toLong(), isDirty = true) })
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.supportFragmentManager.beginTransaction().replace(R.id.fragmentContainer,
                        EnRutaDetailFragment.newInstance(mat)).commitNow()
                }
                scenario.onActivity { it.findViewById<TabLayout>(R.id.tabLayoutEnRuta).getTabAt(1)!!.select() }
                awaitMain(scenario, "All 200 real recarga rows must reach the combined production list") {
                    combinedRecycler(it)?.adapter?.itemCount == 202
                }
                fun scrollTo(position: Int) {
                    // RecyclerContentLayout has a real form header at position zero.
                    scenario.onActivity { combinedRecycler(it)!!.scrollToPosition(position + 1) }
                    awaitMain(scenario, "Recarga row $position must be laid out") {
                        combinedRecycler(it)?.findViewHolderForAdapterPosition(position + 1) != null
                    }
                }
                scrollTo(0)
                scenario.onActivity { activity ->
                    val field = combinedRecycler(activity)!!.findViewHolderForAdapterPosition(1)!!
                        .itemView.findViewById<EditText>(R.id.edtFolioItem)
                    assertEquals("QA-0", field.text.toString())
                    assertTrue(field.requestFocus())
                    activity.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                    assertTrue(field.hasFocus())
                    field.setText("QA-EDITED-0")
                }
                scrollTo(199)
                scenario.onActivity {
                    val row = combinedRecycler(it)!!.findViewHolderForAdapterPosition(200)!!.itemView
                    assertEquals("QA-199", row.findViewById<EditText>(R.id.edtFolioItem).text.toString())
                    assertEquals("299", row.findViewById<EditText>(R.id.edtLitrosItem).text.toString())
                }
                scrollTo(0)
                scenario.onActivity { activity ->
                    val field = combinedRecycler(activity)!!.findViewHolderForAdapterPosition(1)!!
                        .itemView.findViewById<EditText>(R.id.edtFolioItem)
                    assertEquals("QA-EDITED-0", field.text.toString())
                    // Restore this unsaved field before exercising recreation.
                    field.setText("QA-0")
                    activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                    field.clearFocus()
                }
                scenario.recreate()
                scenario.onActivity { it.findViewById<TabLayout>(R.id.tabLayoutEnRuta).getTabAt(1)!!.select() }
                awaitMain(scenario, "Recreated detail must retain the complete saved list") {
                    combinedRecycler(it)?.adapter?.itemCount == 202
                }
                val stored = requireNotNull(dao.getEnRutaWithRecargasByMat(mat))
                assertEquals(200, stored.recargas.size)
                assertEquals((0 until 200).map { "QA-$it" }.toSet(), stored.recargas.map { it.folio }.toSet())
                openDrawer(scenario, R.id.nav_admin_panel)
                awaitMain(scenario, "The real administrative modules must be visible") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is AdminHomeFragment &&
                        (combinedRecycler(it)?.adapter?.itemCount ?: 0) >= 5
                }
                var moduleCount = 0
                scenario.onActivity { moduleCount = combinedRecycler(it)!!.adapter!!.itemCount - 1 }
                scenario.recreate()
                awaitMain(scenario, "All allowed modules must survive recreation") {
                    combinedRecycler(it)?.adapter?.itemCount == moduleCount + 1
                }
                scenario.onActivity { combinedRecycler(it)!!.scrollToPosition(moduleCount) }
                awaitMain(scenario, "The final administrative module must be reachable") {
                    combinedRecycler(it)?.findViewHolderForAdapterPosition(moduleCount) != null
                }
                Log.i("BhmUiAcceptance", "recargaRows=200; keyboardFocus=true; recycledFirstAndLast=true; recreated=true; moduleCount=$moduleCount")
            }
        } finally {
            dao.deleteRecargasForEnRutaId(statusId)
            dao.deleteStatusByMat(mat)
        }
    }

    @Test fun startupUnknownNetworkRetryUiResumesActualOnlineValidation() {
        val binding = DeviceBindingStore(context)
        val fields = readProfile(callerUid)
        mapOf("deviceKeyId" to binding.keyId(), "devicePublicKey" to binding.publicKeyBase64(),
            "deviceInstallIdHash" to DeviceInstallIdentity.hash(context)).forEach { (key, value) ->
            fields.put(key, JSONObject().put("stringValue", value))
        }
        val saved = request(8080, firestorePath("users/$callerUid"), "PATCH", JSONObject().put("fields", fields))
        assertEquals(saved.second, 200, saved.first)
        SessionFlags.startupCompleted = false
        val intent = Intent(context, StartupActivity::class.java).putExtra(StartupActivity.EXTRA_FORCE_SELECT_PKG, true)
        ActivityScenario.launch<StartupActivity>(intent).use { scenario ->
            fun awaitSelection() {
                awaitCondition("Actual online Auth, profile and device checks must enable package selection") {
                    var ready = false
                    scenario.onActivity { ready = it.findViewById<Button>(R.id.btnSikorsky)?.let { button -> button.isShown && button.isEnabled } == true }
                    ready
                }
            }
            awaitSelection()
            scenario.onActivity { startup ->
                // Exercise the rendering contract directly; no claim that a
                // captive portal or UNKNOWN network was physically reproduced.
                StartupActivity::class.java.getDeclaredMethod("showStartupNetworkRetryUi", Boolean::class.javaPrimitiveType, String::class.java)
                    .apply { isAccessible = true }.invoke(startup, false, callerUid)
                val retry = startup.findViewById<Button>(R.id.btnEnter)
                assertTrue(retry.isShown && retry.isEnabled)
                assertEquals(startup.getString(R.string.startup_network_retry), retry.text.toString())
                assertEquals(View.GONE, startup.findViewById<View>(R.id.selectionBlock).visibility)
                assertEquals(View.GONE, startup.findViewById<View>(R.id.pbOta).visibility)
                assertEquals(View.GONE, startup.findViewById<View>(R.id.manualProgressBlock).visibility)
                assertTrue(retry.performClick())
            }
            awaitSelection()
            assertEquals(callerUid, auth.currentUser?.uid)
            assertTrue(UserSessionStore(context).hasFreshOfflineValidation())
            assertTrue(binding.isBoundTo(callerUid))
            Log.i("BhmUiAcceptance", "unknownNetworkRenderBranch=simulated; retryUi=true; realOnlineValidation=true; captivePortalPhysical=false")
        }
    }

    @Test fun partsSearchAndGeneralitiesTableUseRealScrollingUiAcrossRecreation(): Unit = runBlocking {
        val generalitiesFile = GeneralitiesUpdateManager.generalitiesFile(context)
        val previousContent = generalitiesFile.takeIf { it.exists() }?.readBytes()
        val contentPreferences = context.getSharedPreferences("content_ota_prefs", Context.MODE_PRIVATE)
        val hadVersion = contentPreferences.contains("gen_version")
        val previousVersion = contentPreferences.getLong("gen_version", 0L)
        val remoteConfig = FirebaseRemoteConfig.getInstance()
        val previousSettings = remoteConfig.info.configSettings
        val fixtureTitle = "QA virtualized table"
        val rows = JSONArray().apply { repeat(300) { put(JSONArray().put("QA-$it").put("Value $it")) } }
        val section = JSONObject().put("id", "qa-virtualized-table").put("title", fixtureTitle).put("order", 0)
            .put("blocks", JSONArray().put(JSONObject().put("type", "table").put("title", fixtureTitle)
                .put("columns", JSONArray().put("Item").put("Value")).put("rows", rows)))
        try {
            // Only the local valid dataset and local fetch timeout are fixtures;
            // no Remote Config, Firestore or Storage publication is performed.
            generalitiesFile.writeText(JSONObject().put("schema", 1).put("generatedAt", "QA")
                .put("sections", JSONArray().put(section)).toString())
            // Keep a demo channel's older content from replacing the layout fixture.
            check(contentPreferences.edit().putLong("gen_version", Long.MAX_VALUE).commit())
            withTimeout(10_000) {
                remoteConfig.setConfigSettingsAsync(FirebaseRemoteConfigSettings.Builder()
                    .setFetchTimeoutInSeconds(2).setMinimumFetchIntervalInSeconds(previousSettings.minimumFetchIntervalInSeconds)
                    .build()).await()
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                openDrawer(scenario, R.id.nav_parts)
                fun searchLocalParts() {
                    awaitMain(scenario, "The bundled parts index must enable the real search button") {
                        it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is PartNumbersFragment &&
                            it.findViewById<Button>(R.id.btnSearchPart)?.isEnabled == true
                    }
                    scenario.onActivity { activity ->
                        val field = activity.findViewById<EditText>(R.id.edtPart)
                        assertTrue(field.requestFocus())
                        activity.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                        assertTrue(field.hasFocus())
                        field.setText("70000")
                        assertTrue(activity.findViewById<Button>(R.id.btnSearchPart).performClick())
                        assertFalse("Search must clear input focus", field.hasFocus())
                    }
                    // WBParts is the unmodified production request. Only the
                    // retained local index results are asserted, after it ends.
                    awaitCondition("The actual search must display all 121 known local occurrences", 60_000) {
                        var ready = false
                        scenario.onActivity { activity ->
                            ready = activity.findViewById<Button>(R.id.btnSearchPart).isEnabled &&
                                activity.findViewById<TextView>(R.id.txtLocalTitle).text.toString() == "Local (121 coincidencias)" &&
                                combinedRecycler(activity)?.adapter?.itemCount == 2
                        }
                        ready
                    }
                    scenario.onActivity { combinedRecycler(it)!!.scrollToPosition(1) }
                    awaitMain(scenario, "The real manual group must be reachable") {
                        combinedRecycler(it)?.findViewHolderForAdapterPosition(1) != null
                    }
                    scenario.onActivity { assertTrue(combinedRecycler(it)!!.findViewHolderForAdapterPosition(1)!!.itemView.performClick()) }
                    awaitMain(scenario, "Expanding the actual manual must expose 121 result rows") {
                        combinedRecycler(it)?.adapter?.itemCount == 123
                    }
                    scenario.onActivity { combinedRecycler(it)!!.scrollToPosition(122) }
                    awaitMain(scenario, "The final real local part occurrence must be reachable") {
                        combinedRecycler(it)?.findViewHolderForAdapterPosition(122) != null
                    }
                }
                searchLocalParts()
                scenario.recreate()
                searchLocalParts()
                openDrawer(scenario, R.id.nav_generalities)
                awaitMain(scenario, "Generalities must display the valid local synthetic section") {
                    it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is GeneralitiesFragment &&
                        it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount == 1
                }
                awaitMain(scenario, "The actual Generalities section row must be visible") {
                    it.findViewById<RecyclerView>(R.id.recycler).findViewHolderForAdapterPosition(0) != null
                }
                scenario.onActivity { assertTrue(it.findViewById<RecyclerView>(R.id.recycler).findViewHolderForAdapterPosition(0)!!.itemView.performClick()) }
                fun verifyTable() {
                    awaitMain(scenario, "Generalities must render 300 synthetic rows plus their table header") {
                        it.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is GeneralitiesSectionFragment &&
                            it.findViewById<RecyclerView>(R.id.recycler)?.adapter?.itemCount == 301
                    }
                    scenario.onActivity { it.findViewById<RecyclerView>(R.id.recycler).scrollToPosition(300) }
                    awaitMain(scenario, "The last Generalities row must remain reachable with exact cell values") {
                        val row = it.findViewById<RecyclerView>(R.id.recycler).findViewHolderForAdapterPosition(300)?.itemView
                        row != null && row.findViewById<TextView>(R.id.c1)?.text?.toString() == "QA-299" &&
                            row.findViewById<TextView>(R.id.c2)?.text?.toString() == "Value 299"
                    }
                }
                verifyTable()
                scenario.recreate()
                verifyTable()
                assertEquals(callerUid, auth.currentUser?.uid)
                Log.i("BhmUiAcceptance", "partsBundledHits=121; partsSearchRepeatedAfterRecreation=true; generalitiesSyntheticRows=300; lastRowChecked=true; generalitiesRecreated=true")
            }
        } finally {
            if (previousContent == null) check(!generalitiesFile.exists() || generalitiesFile.delete())
            else generalitiesFile.writeBytes(previousContent)
            check(contentPreferences.edit().apply {
                if (hadVersion) putLong("gen_version", previousVersion) else remove("gen_version")
            }.commit())
            withTimeout(10_000) { remoteConfig.setConfigSettingsAsync(previousSettings).await() }
        }
    }

    private fun combinedRecycler(activity: MainActivity): RecyclerView? {
        fun find(view: View): RecyclerView? {
            if (view is RecyclerContentLayout) {
                return (0 until view.childCount).mapNotNull { view.getChildAt(it) as? RecyclerView }
                    .firstOrNull { it.adapter != null }
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
            return null
        }
        return activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer)?.view?.let(::find)
    }

    private fun openDrawer(scenario: ActivityScenario<MainActivity>, destination: Int) {
        scenario.onActivity { activity ->
            assertTrue(activity.findViewById<NavigationView>(R.id.navView).menu.performIdentifierAction(destination, 0))
            activity.supportFragmentManager.executePendingTransactions()
        }
    }

    private fun openModeratorDeleteConfirmation(scenario: ActivityScenario<MainActivity>, target: String) {
        openUsersModule(scenario)
        scenario.onActivity { activity ->
            activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer)!!
                .navigateClean(UsersListFragment.newInstance(UsersListFragment.Mode.MODERADORES))
            activity.supportFragmentManager.executePendingTransactions()
        }
        var targetPosition = -1
        awaitMain(scenario, "Moderator fixture must appear in the actual user list") { activity ->
            val recycler = activity.findViewById<RecyclerView>(R.id.recyclerUsers)
            val adapter = recycler?.adapter as? UsersAdapter
            targetPosition = adapter?.currentList?.indexOfFirst { it.uid == target } ?: -1
            targetPosition >= 0
        }
        awaitMain(scenario, "The exact Moderator fixture row must be visible") { activity ->
            val recycler = activity.findViewById<RecyclerView>(R.id.recyclerUsers)
            val adapter = recycler.adapter as? UsersAdapter ?: return@awaitMain false
            // Other emulator devices may create/remove moderator fixtures while this
            // ListAdapter computes a new diff. Resolve the exact UID on every retry.
            targetPosition = adapter.currentList.indexOfFirst { it.uid == target }
            if (targetPosition < 0) return@awaitMain false
            recycler.scrollToPosition(targetPosition)
            if (recycler.hasPendingAdapterUpdates()) return@awaitMain false
            val holder = recycler.findViewHolderForAdapterPosition(targetPosition) ?: return@awaitMain false
            holder.bindingAdapterPosition == targetPosition && holder.itemView.isShown &&
                adapter.currentList.getOrNull(holder.bindingAdapterPosition)?.uid == target
        }
        scenario.onActivity { activity ->
            val recycler = activity.findViewById<RecyclerView>(R.id.recyclerUsers)
            val adapter = recycler.adapter as UsersAdapter
            val currentPosition = adapter.currentList.indexOfFirst { it.uid == target }
            assertTrue("The UID selected for deletion must still be the fixture", currentPosition >= 0)
            val holder = requireNotNull(recycler.findViewHolderForAdapterPosition(currentPosition))
            assertEquals(target, adapter.currentList[holder.bindingAdapterPosition].uid)
            assertTrue(holder.itemView.performClick())
        }
        val delete = awaitNode("${context.packageName}:id/btnDelete")
        assertTrue("Authorized Delete action must be visible", delete.isVisibleToUser)
        assertTrue(delete.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertEquals("Eliminar", awaitNode("android:id/button1").text.toString())
    }

    private fun assertNoAdminDialog() {
        awaitCondition("Administrative dialogs must be dismissed with their view") {
            visibleNode("${context.packageName}:id/rootRoleDialog") == null && visibleNode("android:id/button1") == null
        }
    }

    private fun openUsersModule(scenario: ActivityScenario<MainActivity>) {
        awaitMain(scenario, "MainActivity must start in Consultas", ::isQueries)
        scenario.onActivity { activity ->
            val navigation = activity.findViewById<NavigationView>(R.id.navView)
            assertTrue(navigation.menu.findItem(R.id.nav_admin_panel).isVisible)
            assertTrue(navigation.menu.performIdentifierAction(R.id.nav_admin_panel, 0))
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is AdminHomeFragment)
        }
        awaitMain(scenario, "Admin home must install its combined scrolling list") { activity ->
            usersModuleRecycler(activity) != null
        }
        scenario.onActivity { usersModuleRecycler(it)!!.scrollToPosition(1) }
        awaitMain(scenario, "Users module must be laid out") { activity ->
            usersModuleRecycler(activity)?.findViewHolderForAdapterPosition(1) != null
        }
        scenario.onActivity { activity ->
            // Position zero is the real header; the first module is position one.
            val recycler = usersModuleRecycler(activity)!!
            assertTrue(recycler.findViewHolderForAdapterPosition(1)!!.itemView.performClick())
            activity.supportFragmentManager.executePendingTransactions()
            val users = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer)
            assertTrue("Real admin module navigation must reach UsersAdmin", users is UsersAdminFragment)
        }
    }

    private fun openUsersAndAdminBackStack(scenario: ActivityScenario<MainActivity>) {
        openUsersModule(scenario)
        scenario.onActivity { activity ->
            val users = activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer)!!
            // Production helper deliberately leaves a real admin backstack entry to be invalidated.
            users.navigateClean(UsersListFragment.newInstance(UsersListFragment.Mode.SOLICITUDES))
            activity.supportFragmentManager.executePendingTransactions()
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is UsersListFragment)
            assertTrue(activity.supportFragmentManager.backStackEntryCount > 0)
        }
    }

    private fun temporaryTargetApp(): FirebaseApp {
        val suffix = UUID.randomUUID().toString()
        val options = FirebaseApp.getInstance().options
        // Auth 25 caches emulator reconfiguration callbacks by API key, even after app deletion.
        val isolated = FirebaseOptions.Builder(options).setApiKey("AIzaSy" + suffix.replace("-", "") + "0").build()
        check(isolated.apiKey != options.apiKey)
        return FirebaseApp.initializeApp(context, isolated, "target-$suffix")
    }

    private fun flushSignedOutAuth(app: FirebaseApp) {
        check(FirebaseAuth.getInstance(app).currentUser == null)
        val store = context.getSharedPreferences("com.google.firebase.auth.api.Store.${app.persistenceKey}", Context.MODE_PRIVATE)
        check(!store.contains("com.google.firebase.auth.FIREBASE_USER"))
        check(store.edit().commit()) { "Unable to flush signed-out fixture auth state" }
    }

    private fun awaitNode(viewId: String): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = null
        awaitCondition("Expected visible UI control $viewId") {
            node = visibleNode(viewId)
            node != null
        }
        return requireNotNull(node)
    }

    private fun visibleNode(viewId: String): AccessibilityNodeInfo? =
        InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
            ?.findAccessibilityNodeInfosByViewId(viewId)?.firstOrNull { it.isVisibleToUser }

    private fun usersModuleRecycler(activity: MainActivity): RecyclerView? {
        val root = activity.findViewById<ViewGroup>(R.id.adminHomeRoot) ?: return null
        return (0 until root.childCount).mapNotNull { root.getChildAt(it) as? RecyclerView }.singleOrNull()
    }

    private fun isQueries(activity: MainActivity): Boolean =
        activity.supportFragmentManager.findFragmentById(R.id.fragmentContainer) is AiQueryFragment

    private fun assertQueriesAndNoPrivilegedFragments(scenario: ActivityScenario<MainActivity>, canModerate: Boolean) {
        awaitMain(scenario, "Consultas must remain the current root", ::isQueries)
        scenario.onActivity { activity ->
            val manager = activity.supportFragmentManager
            assertEquals(0, manager.backStackEntryCount)
            assertEquals("AiQuery", Prefs.getLastMainSection(activity))
            assertEquals(canModerate, activity.findViewById<NavigationView>(R.id.navView).menu.findItem(R.id.nav_admin_panel).isVisible)
            fun assertPublic(fragment: Fragment) {
                val name = fragment.javaClass.name
                assertFalse(name, name.startsWith("com.cabgon.blackhawk.ui.admin.") || name.startsWith("com.cabgon.blackhawk.admin."))
                fragment.childFragmentManager.fragments.forEach(::assertPublic)
            }
            manager.fragments.forEach(::assertPublic)
        }
    }

    private fun awaitMain(scenario: ActivityScenario<MainActivity>, message: String, predicate: (MainActivity) -> Boolean) {
        awaitCondition(message) {
            var result = false
            scenario.onActivity { result = predicate(it) }
            result
        }
    }

    private fun awaitCondition(message: String, timeoutMs: Long = 20_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(50)
        }
        fail(message)
    }

    private suspend fun createAccount(targetAuth: FirebaseAuth, prefix: String): String = withTimeout(30_000) {
        val uid = targetAuth.createUserWithEmailAndPassword("$prefix-${UUID.randomUUID()}@example.test", "local-fixture-password")
            .await().user!!.uid
        createdUids += uid
        uid
    }

    private fun profile(uid: String, role: String, status: String) {
        val fields = JSONObject()
        mapOf("uid" to uid, "role" to role, "status" to status, "email" to "fixture@example.test", "grado" to "TECH",
            "nombre" to "Navigation fixture", "matricula" to "TEST", "especialidad" to "maintenance")
            .forEach { (key, value) -> fields.put(key, JSONObject().put("stringValue", value)) }
        val result = request(8080, firestorePath("users/$uid"), "PATCH", JSONObject().put("fields", fields))
        assertEquals(result.second, 200, result.first)
    }

    private fun readProfile(uid: String): JSONObject {
        val result = request(8080, firestorePath("users/$uid"), "GET")
        assertEquals(result.second, 200, result.first)
        return JSONObject(result.second).getJSONObject("fields")
    }

    private fun assertStatus(uid: String, status: String) {
        val fields = readProfile(uid)
        assertEquals(status, fields.getJSONObject("status").getString("stringValue"))
        assertFalse(fields.getJSONObject("authSyncPending").getBoolean("booleanValue"))
        assertEquals(callerUid, fields.getJSONObject("reviewedBy").getString("stringValue"))
    }

    private fun authRecord(uid: String): JSONObject {
        val result = request(9099, authPath("lookup"), "POST", JSONObject().put("localId", JSONArray().put(uid)))
        assertEquals(result.second, 200, result.first)
        return JSONObject(result.second).getJSONArray("users").getJSONObject(0)
    }

    private fun auditNames(): List<String> {
        val query = JSONObject().put("structuredQuery", JSONObject()
            .put("from", JSONArray().put(JSONObject().put("collectionId", "admin_user_audit")))
            .put("where", JSONObject().put("fieldFilter", JSONObject().put("field", JSONObject().put("fieldPath", "actorUid"))
                .put("op", "EQUAL").put("value", JSONObject().put("stringValue", callerUid)))))
        val result = request(8080, firestorePath("") + ":runQuery", "POST", query)
        assertEquals(result.second, 200, result.first)
        val rows = JSONArray(result.second)
        return (0 until rows.length()).mapNotNull { rows.getJSONObject(it).optJSONObject("document")?.getString("name") }
    }

    private fun firestorePath(path: String) = "/v1/projects/$project/databases/(default)/documents" + if (path.isEmpty()) "" else "/$path"
    private fun authPath(operation: String) = "/identitytoolkit.googleapis.com/v1/projects/$project/accounts:$operation"

    private fun request(port: Int, path: String, method: String, body: JSONObject? = null): Pair<Int, String> {
        check(project.startsWith("demo-") && host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        val connection = URL("http://$host:$port$path").openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer owner")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally { connection.disconnect() }
    }
}
