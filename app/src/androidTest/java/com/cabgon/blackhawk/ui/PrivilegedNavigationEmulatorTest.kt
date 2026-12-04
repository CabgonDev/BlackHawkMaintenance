package com.cabgon.blackhawk.ui

import android.content.Context
import android.content.Intent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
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
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.ui.admin.AdminHomeFragment
import com.cabgon.blackhawk.ui.admin.users.UsersAdminFragment
import com.cabgon.blackhawk.ui.admin.users.UsersListFragment
import com.cabgon.blackhawk.ui.admin.users.UsersAdapter
import com.cabgon.blackhawk.ui.fragments.AiQueryFragment
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking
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
        scenario.onActivity { it.findViewById<RecyclerView>(R.id.recyclerUsers).scrollToPosition(targetPosition) }
        awaitMain(scenario, "Moderator row must be visible") {
            it.findViewById<RecyclerView>(R.id.recyclerUsers).findViewHolderForAdapterPosition(targetPosition) != null
        }
        scenario.onActivity {
            assertTrue(it.findViewById<RecyclerView>(R.id.recyclerUsers)
                .findViewHolderForAdapterPosition(targetPosition)!!.itemView.performClick())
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

    private fun awaitCondition(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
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
