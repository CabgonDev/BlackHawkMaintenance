package com.cabgon.blackhawk.ui.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real Gallery repository + Auth/Firestore/Storage SDK; all privileged setup stays on local demo emulators. */
@RunWith(AndroidJUnit4::class)
class GalleryRepositoryEmulatorTest {
    private data class Actor(val email: String, var uid: String? = null, var creation: Task<AuthResult>? = null)
    private lateinit var context: Context
    private lateinit var auth: FirebaseAuth
    private lateinit var project: String
    private lateinit var bucket: String
    private lateinit var sessionBefore: Map<String, *>
    private val host get() = BuildConfig.FIREBASE_EMULATOR_HOST
    private val actors = linkedMapOf<String, Actor>()
    private val posts = mutableSetOf<String>()
    private val objects = mutableSetOf<String>()
    private val files = mutableListOf<File>()
    private val password = "synthetic-gallery-password-123"
    private val repository = GalleryRepository()
    private val firestore get() = FirebaseFirestore.getInstance()
    private val storage get() = FirebaseStorage.getInstance()

    @Before fun setUp(): Unit = runBlocking {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        context = ApplicationProvider.getApplicationContext()
        check(context.packageName == "com.cabgon.blackhawk.dev")
        val options = FirebaseApp.getInstance().options
        project = options.projectId.orEmpty()
        bucket = options.storageBucket.orEmpty()
        check(project.startsWith("demo-") && bucket.startsWith("$project."))
        check(host in setOf("localhost", "127.0.0.1", "10.0.2.2"))
        auth = FirebaseAuth.getInstance()
        check(auth.currentUser == null) { "Use a signed-out disposable dev installation" }
        sessionBefore = context.getSharedPreferences("user_session", Context.MODE_PRIVATE).all.toMap()
        for (role in listOf("user", "reader", "moderator", "admin")) {
            val actor = Actor("gallery-$role-${UUID.randomUUID()}@example.test")
            actors[role] = actor
            val task = auth.createUserWithEmailAndPassword(actor.email, password)
            actor.creation = task
            actor.uid = withTimeout(30_000) { task.await().user!!.uid }
            seedProfile(requireNotNull(actor.uid), if (role == "reader") "user" else role)
            auth.signOut()
        }
        flushSignedOutAuth()
    }

    @After fun tearDown(): Unit = runBlocking {
        if (!::auth.isInitialized || actors.isEmpty()) return@runBlocking
        withContext(NonCancellable + Dispatchers.IO) {
            var failure: Throwable? = null
            suspend fun clean(action: suspend () -> Unit) {
                try { withTimeout(15_000) { action() } }
                catch (error: Throwable) { val prior = failure; if (prior == null) failure = error else prior.addSuppressed(error) }
            }
            // Recover a committed Auth creation even if its original await was cancelled.
            for (actor in actors.values) clean {
                actor.creation?.takeUnless { it.isComplete }?.await()
                val created = actor.creation?.takeIf { it.isSuccessful }?.result?.user
                    ?.takeIf { it.email == actor.email }
                actor.uid = actor.uid ?: created?.uid ?: auth.currentUser?.takeIf { it.email == actor.email }?.uid
            }
            val fixtureUids = actors.values.mapNotNull { it.uid }.toSet()
            // Upload can fail before returning a post ID; discover only objects bearing our exact uploader UID.
            clean {
                val listed = request(9199, "/v0/b/$bucket/o?prefix=gallery/", "GET")
                assertEquals(listed.second, 200, listed.first)
                val items = JSONObject(listed.second).optJSONArray("items") ?: JSONArray()
                for (index in 0 until items.length()) {
                    val item = items.getJSONObject(index)
                    val metadata = item.optJSONObject("metadata")
                    if (metadata?.optString("ownerUid") in fixtureUids) {
                        objects += item.getString("name")
                        metadata?.optString("postId")?.takeIf { it.matches(Regex("[A-Za-z0-9]{20}")) }?.let(posts::add)
                    }
                }
            }
            for (path in objects.toList()) clean {
                val response = request(9199, objectPath(path), "DELETE")
                assertTrue(response.second, response.first in setOf(200, 204, 404))
            }
            for (post in posts) clean {
                val response = request(8080, documentPath("gallery_posts/$post"), "DELETE")
                assertTrue(response.second, response.first in setOf(200, 204, 404))
            }
            for (uid in fixtureUids) {
                clean { request(8080, documentPath("users/$uid"), "DELETE").also {
                    assertTrue(it.second, it.first in setOf(200, 204, 404))
                } }
                clean { request(9099, "/identitytoolkit.googleapis.com/v1/projects/$project/accounts:delete", "POST",
                    JSONObject().put("localId", uid)).also {
                    assertTrue(it.second, it.first in 200..299 || (it.first == 400 && it.second.contains("USER_NOT_FOUND")))
                } }
            }
            clean {
                check(auth.currentUser?.email?.let { email -> actors.values.any { it.email == email } } != false) {
                    "A different account is active; refusing to sign it out"
                }
                auth.signOut()
                flushSignedOutAuth()
            }
            files.forEach { file -> clean { assertTrue(!file.exists() || file.delete()) } }
            clean {
                val editor = context.getSharedPreferences("user_session", Context.MODE_PRIVATE).edit().clear()
                sessionBefore.forEach { (key, value) -> when (value) {
                    is String -> editor.putString(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    else -> error("Unsupported saved preference value")
                } }
                assertTrue(editor.commit())
            }
            failure?.let { throw it }
        }
    }

    @Test fun userImageAndModeratorVideoEnforceReviewTiersPrivacyAndRealMetadata(): Unit = runBlocking {
        withTimeout(120_000) {
            val user = asActor("user")
            val image = uploadImage(user)
            assertEquals(GalleryItem.STATUS_PENDING_MODERATOR, image.status)
            assertEquals(user.uid, image.uploaderUid)
            assertEquals("image/jpeg", storage.reference.child(image.storagePath).metadata.await().contentType)
            assertEquals(image.id, storage.reference.child(image.storagePath).metadata.await().getCustomMetadata("postId"))
            assertDeniedReview(image)
            asActor("reader")
            assertFirestoreDenied { firestore.collection(GalleryRepository.COLLECTION).document(image.id).get(Source.SERVER).await() }
            assertStorageDenied { storage.reference.child(image.storagePath).getBytes(1024 * 1024).await() }
            asActor("moderator")
            repository.approve(image)
            val pendingAdmin = readPost(image.id)
            assertEquals(GalleryItem.STATUS_PENDING_ADMIN, pendingAdmin.status)
            assertNull(pendingAdmin.approvedByUid)
            assertDeniedReview(pendingAdmin)
            asActor("admin")
            repository.approve(pendingAdmin)
            val approved = readPost(image.id)
            assertEquals(GalleryItem.STATUS_APPROVED, approved.status)
            assertEquals(actors.getValue("admin").uid, approved.approvedByUid)
            asActor("reader")
            assertEquals(GalleryItem.STATUS_APPROVED, readPost(image.id).status)
            assertTrue(storage.reference.child(image.storagePath).getBytes(1024 * 1024).await().isNotEmpty())

            val moderator = asActor("moderator")
            val source = asset("qa-color-bars.mp4", "ac98e05590da8188378dc641832a088c8fd96b6494efca7b8d3bcc28a76078d8")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", source)
            assertEquals("video/mp4", context.contentResolver.getType(uri))
            val prepared = GalleryMediaValidator.prepareVideoFromUri(context, uri)
            assertEquals("video/mp4", prepared.mimeType)
            assertEquals("mp4", prepared.extension)
            assertEquals(source.length(), prepared.sizeBytes)
            assertTrue(prepared.durationSec in 1..2)
            assertNotNull(prepared.thumbBytes)
            val video = upload(prepared, moderator)
            assertEquals(GalleryItem.STATUS_PENDING_ADMIN, video.status)
            assertNull(video.displayPath)
            assertDeniedReview(video)
            asActor("admin")
            repository.approve(video)
            assertEquals(GalleryItem.STATUS_APPROVED, readPost(video.id).status)
            repository.delete(readPost(video.id))
            repository.delete(readPost(image.id))
            assertObjectsAndPostGone(video)
            assertObjectsAndPostGone(image)
        }
    }

    @Test fun partialStorageDenialPreservesTombstoneAndRetryCompletesTheSameDeletion(): Unit = runBlocking {
        withTimeout(120_000) {
            val user = asActor("user")
            val image = uploadImage(user)
            asActor("moderator")
            repository.reject(image, "Synthetic moderation rejection")
            assertEquals(GalleryItem.STATUS_REJECTED, readPost(image.id).status)
            asActor("user")
            try { repository.delete(image); fail("Uploader must not delete Gallery content") }
            catch (_: SecurityException) { }
            asActor("admin")
            val thumb = requireNotNull(image.thumbPath)
            // Deliberately break only this fixture's thumbnail ownership. Storage Rules must deny it.
            patchOwner(thumb, requireNotNull(actors.getValue("reader").uid), image.id)
            try { repository.delete(image); fail("Mismatched thumbnail ownership must interrupt deletion") }
            catch (error: StorageException) { assertEquals(StorageException.ERROR_NOT_AUTHORIZED, error.errorCode) }
            val tombstone = firestore.collection(GalleryRepository.COLLECTION).document(image.id).get(Source.SERVER).await()
            assertTrue(tombstone.exists())
            assertTrue(tombstone.getBoolean("isDeleted") == true)
            assertEquals("deleting", tombstone.getString("status"))
            assertEquals(image.id, tombstone.getString("deletionOperationId"))
            assertEquals(404, request(9199, objectPath(image.storagePath), "GET").first)
            assertEquals(200, request(9199, objectPath(thumb), "GET").first)
            assertEquals(200, request(9199, objectPath(requireNotNull(image.displayPath)), "GET").first)
            assertTrue(repository.pendingDeletions().any { it.id == image.id })
            patchOwner(thumb, user.uid, image.id)
            // Retry must tolerate the already absent original and retain the exact tombstone ID.
            repository.delete(GalleryItem.fromDocument(tombstone))
            assertObjectsAndPostGone(image)
        }
    }

    private suspend fun asActor(name: String): UserProfile {
        val actor = actors.getValue(name)
        auth.signOut()
        val user = withTimeout(30_000) { auth.signInWithEmailAndPassword(actor.email, password).await().user!! }
        assertEquals(actor.uid, user.uid)
        val role = if (name == "reader") "user" else name
        return UserProfile(user.uid, actor.email, "TECH", "Gallery $name fixture", "TEST", "maintenance", role, "approved")
            .also { UserSessionStore(context).saveProfile(it) }
    }

    private suspend fun uploadImage(actor: UserProfile): GalleryItem {
        val bitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.RGB_565).apply { eraseColor(Color.MAGENTA) }
        val prepared = try { GalleryMediaValidator.prepareImageFromBitmap(bitmap) } finally { bitmap.recycle() }
        return upload(prepared, actor)
    }

    private suspend fun upload(prepared: GalleryMediaValidator.PreparedUpload, actor: UserProfile): GalleryItem {
        val result = repository.uploadPending(context, prepared, "Synthetic gallery acceptance", "Fixture UUID ${UUID.randomUUID()}", "QA", actor)
        posts += result.postId
        val item = readPost(result.postId)
        objects += listOfNotNull(item.storagePath, item.thumbPath, item.displayPath)
        assertEquals(result.status, item.status)
        return item
    }

    private suspend fun readPost(id: String): GalleryItem = GalleryItem.fromDocument(
        firestore.collection(GalleryRepository.COLLECTION).document(id).get(Source.SERVER).await())

    private suspend fun assertDeniedReview(item: GalleryItem) {
        try { repository.approve(item); fail("Current review tier must not approve this post") }
        catch (_: SecurityException) { }
    }

    private suspend fun assertFirestoreDenied(action: suspend () -> Unit) {
        try { action(); fail("Pending Gallery post must be private") }
        catch (error: FirebaseFirestoreException) { assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, error.code) }
    }

    private suspend fun assertStorageDenied(action: suspend () -> Unit) {
        try { action(); fail("Pending Gallery media must be private") }
        catch (error: StorageException) { assertEquals(StorageException.ERROR_NOT_AUTHORIZED, error.errorCode) }
    }

    private fun assertObjectsAndPostGone(item: GalleryItem) {
        assertEquals(404, request(8080, documentPath("gallery_posts/${item.id}"), "GET").first)
        for (path in listOfNotNull(item.storagePath, item.thumbPath, item.displayPath)) {
            assertEquals(path, 404, request(9199, objectPath(path), "GET").first)
        }
    }

    private fun patchOwner(path: String, ownerUid: String, postId: String) {
        check(path in objects && postId in posts && ownerUid in actors.values.mapNotNull { it.uid })
        val response = request(9199, objectPath(path), "PATCH", JSONObject().put("metadata",
            JSONObject().put("ownerUid", ownerUid).put("postId", postId)))
        assertEquals(response.second, 200, response.first)
    }

    private fun seedProfile(uid: String, role: String) {
        val fields = JSONObject()
        mapOf("uid" to uid, "role" to role, "status" to "approved", "email" to "fixture@example.test", "grado" to "TECH",
            "nombre" to "Gallery fixture", "matricula" to "TEST", "especialidad" to "maintenance")
            .forEach { (key, value) -> fields.put(key, JSONObject().put("stringValue", value)) }
        val response = request(8080, documentPath("users/$uid"), "PATCH", JSONObject().put("fields", fields))
        assertEquals(response.second, 200, response.first)
    }

    private fun asset(name: String, expectedHash: String): File {
        val file = File.createTempFile("gallery-real-", ".${name.substringAfterLast('.')}", context.cacheDir).also(files::add)
        InstrumentationRegistry.getInstrumentation().context.assets.open("gallery/$name").use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        assertEquals(expectedHash, MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) })
        return file
    }

    private fun flushSignedOutAuth() {
        check(auth.currentUser == null)
        val app = FirebaseApp.getInstance()
        val store = context.getSharedPreferences("com.google.firebase.auth.api.Store.${app.persistenceKey}", Context.MODE_PRIVATE)
        check(!store.contains("com.google.firebase.auth.FIREBASE_USER"))
        check(store.edit().commit())
    }

    private fun documentPath(path: String) = "/v1/projects/$project/databases/(default)/documents/$path"
    private fun objectPath(path: String) = "/v0/b/$bucket/o/" + URLEncoder.encode(path, "UTF-8").replace("+", "%20")
    private fun request(port: Int, path: String, method: String, body: JSONObject? = null): Pair<Int, String> {
        check(project.startsWith("demo-") && host in setOf("localhost", "127.0.0.1", "10.0.2.2"))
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
