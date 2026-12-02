package com.cabgon.blackhawk.data.user

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Test-only App Check bypass, restricted to a demo project and local Emulator Suite. */
@RunWith(AndroidJUnit4::class)
class AdminCallableEmulatorTest {
    private lateinit var auth: FirebaseAuth
    private lateinit var functions: FirebaseFunctions
    private lateinit var project: String
    private lateinit var callerUid: String
    private lateinit var targetUid: String
    private val host get() = BuildConfig.FIREBASE_EMULATOR_HOST

    @Before fun setUp() = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        project = FirebaseApp.getInstance().options.projectId.orEmpty()
        check(project.startsWith("demo-"))
        check(host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory {
            AppCheckProvider {
                Tasks.forResult(object : AppCheckToken() {
                    override fun getToken() = "owner"
                    override fun getExpireTimeMillis() = System.currentTimeMillis() + 3_600_000
                })
            }
        }
        auth = FirebaseAuth.getInstance()
        functions = FirebaseFunctions.getInstance("us-central1")
        auth.signOut()
        val suffix = UUID.randomUUID().toString()
        targetUid = withTimeout(30_000) { auth.createUserWithEmailAndPassword("target-$suffix@example.test", "local-fixture-password").await().user!!.uid }
        auth.signOut()
        callerUid = withTimeout(30_000) { auth.createUserWithEmailAndPassword("caller-$suffix@example.test", "local-fixture-password").await().user!!.uid }
        profile(callerUid, "admin", "approved")
        profile(targetUid, "user", "pending")
    }

    @After fun tearDown() {
        if (!::auth.isInitialized) return
        auth.signOut()
        for (uid in listOfNotNull(if (::callerUid.isInitialized) callerUid else null, if (::targetUid.isInitialized) targetUid else null)) {
            request(8080, firestorePath("users/$uid"), "DELETE", null, "owner")
            request(9099, "/identitytoolkit.googleapis.com/v1/projects/$project/accounts:delete", "POST", JSONObject().put("localId", uid), "owner")
        }
        // This collection contains only isolated emulator fixtures; delete this caller's audit records.
        if (::callerUid.isInitialized) {
            val query = JSONObject().put("structuredQuery", JSONObject()
                .put("from", org.json.JSONArray().put(JSONObject().put("collectionId", "admin_user_audit")))
                .put("where", JSONObject().put("fieldFilter", JSONObject().put("field", JSONObject().put("fieldPath", "actorUid"))
                    .put("op", "EQUAL").put("value", JSONObject().put("stringValue", callerUid)))))
            val result = request(8080, firestorePath("") + ":runQuery", "POST", query, "owner")
            if (result.first == 200) {
                val rows = org.json.JSONArray(result.second)
                for (index in 0 until rows.length()) rows.getJSONObject(index).optJSONObject("document")?.optString("name")?.let { name ->
                    request(8080, "/v1/$name", "DELETE", null, "owner")
                }
            }
        }
    }

    @Test fun sdkCallablesRequireAuthAndRejectRevokedSession() = runBlocking {
        withTimeout(60_000) {
            val current = auth.currentUser!!
            val cachedToken = current.getIdToken(false).await().token!!
            val body = mapOf("targetUid" to targetUid, "status" to "approved")
            functions.getHttpsCallable("adminSetUserStatus").call(body).await()
            // Set the emulator's token-valid-after timestamp ahead of this cached session; no production endpoint is used.
            val revoked = request(9099, "/identitytoolkit.googleapis.com/v1/projects/$project/accounts:update", "POST",
                JSONObject().put("localId", callerUid).put("validSince", (System.currentTimeMillis() / 1000 + 60).toString()), "owner")
            assertEquals(revoked.second, 200, revoked.first)
            assertEquals(cachedToken, current.getIdToken(false).await().token)
            expectUnauthenticated { functions.getHttpsCallable("adminSetUserRole").call(mapOf("targetUid" to targetUid, "role" to "moderator")).await() }
            auth.signOut()
            expectUnauthenticated { functions.getHttpsCallable("adminSetUserStatus").call(body).await() }
        }
    }

    @Test fun expiredTokenIsRejectedByCallableWireContract() = runBlocking {
        val token = withTimeout(30_000) { auth.currentUser!!.getIdToken(false).await().token!! }
        val parts = token.split('.')
        val claims = JSONObject(String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)))
            .put("exp", System.currentTimeMillis() / 1000 - 1)
        val expired = parts[0] + "." + Base64.encodeToString(claims.toString().toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) + "."
        val result = request(5001, "/$project/us-central1/adminSetUserRole", "POST", JSONObject().put("data", JSONObject()
            .put("targetUid", targetUid).put("role", "moderator")), expired, appCheck = true)
        assertEquals(result.second, 401, result.first)
    }

    private suspend fun expectUnauthenticated(action: suspend () -> Unit) {
        try { action(); fail("Unauthenticated callable unexpectedly succeeded") }
        catch (error: FirebaseFunctionsException) { assertEquals(FirebaseFunctionsException.Code.UNAUTHENTICATED, error.code) }
    }

    private fun profile(uid: String, role: String, status: String) {
        val fields = JSONObject()
        mapOf("uid" to uid, "role" to role, "status" to status).forEach { (key, value) -> fields.put(key, JSONObject().put("stringValue", value)) }
        val response = request(8080, firestorePath("users/$uid"), "PATCH", JSONObject().put("fields", fields), "owner")
        check(response.first == 200) { response.second }
    }
    private fun firestorePath(path: String) = "/v1/projects/$project/databases/(default)/documents" + if (path.isEmpty()) "" else "/$path"
    private fun request(port: Int, path: String, method: String, body: JSONObject?, bearer: String, appCheck: Boolean = false): Pair<Int, String> {
        val connection = URL("http://$host:$port$path").openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000; connection.readTimeout = 10_000
            connection.setRequestProperty("Authorization", "Bearer $bearer")
            if (appCheck) connection.setRequestProperty("X-Firebase-AppCheck", "owner")
            if (body != null) {
                connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = connection.responseCode
            code to (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally { connection.disconnect() }
    }
}
