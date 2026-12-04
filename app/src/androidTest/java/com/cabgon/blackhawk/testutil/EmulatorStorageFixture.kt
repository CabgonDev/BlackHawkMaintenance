package com.cabgon.blackhawk.testutil

import android.content.Context
import com.cabgon.blackhawk.BuildConfig
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** Admin setup is HTTP only; every download under test still uses the production Storage SDK path. */
internal class EmulatorStorageFixture {
    val id: String = UUID.randomUUID().toString()
    val project = requireNotNull(FirebaseApp.getInstance().options.projectId)
    private val host = BuildConfig.FIREBASE_EMULATOR_HOST
    private val bucket = requireNotNull(FirebaseApp.getInstance().options.storageBucket)
    private val auth = FirebaseAuth.getInstance()
    private val objects = mutableSetOf<String>()
    private val fixtureEmail = "storage-$id@example.test"
    private var signInAttempted = false
    private var creationTask: Task<AuthResult>? = null
    private var uid: String? = null
    private val documentBase get() = "http://$host:8080/v1/projects/$project/databases/(default)/documents"
    private val objectBase get() = "http://$host:9199/v0/b/$bucket/o"

    init {
        check(BuildConfig.FIREBASE_ENVIRONMENT in setOf("dev", "staging"))
        check(project.startsWith("demo-"))
        check(host in setOf("10.0.2.2", "127.0.0.1", "localhost"))
        check(bucket.startsWith("$project."))
    }

    suspend fun signIn() {
        check(auth.currentUser == null) { "Use a signed-out disposable dev/staging installation" }
        signInAttempted = true
        val task = auth.createUserWithEmailAndPassword(fixtureEmail, "synthetic-password-123")
        creationTask = task
        uid = withTimeout(30_000) {
            task.await().user!!.uid
        }
        val fields = JSONObject().put("uid", string(requireNotNull(uid)))
            .put("role", string("user")).put("status", string("approved"))
        val response = request("$documentBase/users/$uid", "PATCH", JSONObject().put("fields", fields))
        check(response.first in 200..299) { response.second }
    }

    fun upload(path: String, bytes: Long, sha256: String, contentType: String, source: () -> InputStream) {
        check(path.startsWith("ai/stable/apk/qa-") || path.startsWith("sikorsky/manuals/qa-"))
        val boundary = "bhm-emulator-$id"
        val metadata = JSONObject().put("name", path).put("contentType", contentType)
            .put("metadata", JSONObject().put("sha256", sha256))
        val prefix = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n--$boundary\r\nContent-Type: $contentType\r\n\r\n".toByteArray()
        val suffix = "\r\n--$boundary--\r\n".toByteArray()
        val connection = URL("$objectBase?name=${encode(path)}").openConnection() as HttpURLConnection
        objects += path // Also clean up a request whose response is lost after the server commits it.
        try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.setRequestProperty("X-Goog-Upload-Protocol", "multipart")
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            connection.connectTimeout = 10_000
            connection.readTimeout = 180_000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(prefix.size.toLong() + bytes + suffix.size)
            connection.outputStream.use { output ->
                output.write(prefix)
                source().use { input -> check(input.copyTo(output, 64 * 1024) == bytes) }
                output.write(suffix)
            }
            check(connection.responseCode in 200..299) { readResponse(connection) }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun close(): Unit = withContext(NonCancellable) {
        var firstFailure: Throwable? = null
        suspend fun attempt(action: suspend () -> Unit) {
            try {
                withTimeout(10_000) { action() }
            } catch (error: Throwable) {
                val prior = firstFailure
                if (prior == null) firstFailure = error else if (prior !== error) prior.addSuppressed(error)
            }
        }
        // await() cancellation does not cancel Firebase Auth's account creation.
        // Give an outstanding local request a bounded chance to settle before cleanup.
        attempt { creationTask?.takeUnless { it.isComplete }?.await() }
        val completedUser = creationTask?.takeIf { it.isSuccessful }?.result?.user
            ?.takeIf { it.email == fixtureEmail }
        val currentFixture = auth.currentUser?.takeIf { it.email == fixtureEmail }
        val fixtureUid = uid ?: completedUser?.uid ?: currentFixture?.uid
        attempt {
            if (fixtureUid != null && auth.currentUser?.let { it.uid == fixtureUid && it.email == fixtureEmail } == true) {
                requireNotNull(auth.currentUser).delete().await()
            }
        }
        // A failed/timed-out SDK Auth deletion must not retain uploaded fixture blobs.
        for (path in objects) attempt {
            val response = withContext(Dispatchers.IO) { request("$objectBase/${encode(path)}", "DELETE") }
            check(response.first in setOf(200, 204, 404)) { response.second }
        }
        if (fixtureUid != null) {
            attempt {
                val response = withContext(Dispatchers.IO) { request("$documentBase/users/$fixtureUid", "DELETE") }
                check(response.first in setOf(200, 204, 404)) { response.second }
            }
            attempt {
                val response = withContext(Dispatchers.IO) {
                    request("http://$host:9099/identitytoolkit.googleapis.com/v1/projects/$project/accounts:delete",
                        "POST", JSONObject().put("localId", fixtureUid))
                }
                check(response.first in 200..299 ||
                    (response.first == 400 && response.second.contains("USER_NOT_FOUND"))) { response.second }
            }
        }
        if (signInAttempted) {
            attempt {
                check(auth.currentUser?.let { it.email == fixtureEmail } != false) {
                    "A different account is active; refusing to sign it out"
                }
                auth.signOut()
                check(auth.currentUser == null) { "Fixture auth must be signed out before returning" }
            }
            attempt {
                check(auth.currentUser == null) { "A different account is active; refusing to modify its auth cache" }
                // Firebase Auth 25.0.0 zzcb removes FIREBASE_USER using apply() in
                // Store.<app.persistenceKey>. A no-op commit on that same store waits
                // for its outstanding applies before instrumentation kills the process.
                // This is isolated test cleanup; it does not modify production auth code.
                val app = FirebaseApp.getInstance()
                val store = app.applicationContext.getSharedPreferences(
                    "com.google.firebase.auth.api.Store.${app.persistenceKey}", Context.MODE_PRIVATE)
                check(!store.contains("com.google.firebase.auth.FIREBASE_USER")) {
                    "Firebase Auth cache still contains the fixture user"
                }
                check(withContext(Dispatchers.IO) { store.edit().commit() }) { "Unable to flush signed-out fixture auth state" }
            }
        }
        firstFailure?.let { throw it }
        Unit
    }

    private fun string(value: String) = JSONObject().put("stringValue", value)
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun readResponse(connection: HttpURLConnection): String =
        (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()

    private fun request(url: String, method: String, body: JSONObject? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            return connection.responseCode to readResponse(connection)
        } finally {
            connection.disconnect()
        }
    }
}
