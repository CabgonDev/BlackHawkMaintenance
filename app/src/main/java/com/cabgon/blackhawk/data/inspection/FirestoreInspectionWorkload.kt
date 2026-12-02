package com.cabgon.blackhawk.data.inspection

import android.content.Context
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Durable operation journal plus idempotent bounded writes. No operational data is erased on failure. */
internal class FirestoreInspectionWorkload(
    context: Context,
    private val firestore: FirebaseFirestore,
    private val collection: String
) {
    private val journalDirectory = File(context.applicationContext.filesDir, "inspection-work")
    private val workload = InspectionBatchWorkload(shouldRetry = { error ->
        var cause: Throwable? = error
        var firestoreError: FirebaseFirestoreException? = null
        while (cause != null) {
            if (cause is FirebaseFirestoreException) {
                firestoreError = cause
                break
            }
            cause = cause.cause
        }
        firestoreError?.code in setOf(
            FirebaseFirestoreException.Code.ABORTED, FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED, FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
            FirebaseFirestoreException.Code.INTERNAL
        )
    })

    suspend fun create(header: Map<String, Any?>, items: List<Map<String, Any?>>): String = withContext(Dispatchers.IO) {
        lock.withLock {
            val uid = requireUid()
            require(items.isNotEmpty()) { "El checklist no contiene tareas." }
            // Timestamps vary on retry; the form and ordered item definitions identify the operation.
            fun stable(fields: Map<String, Any?>) = fields.filterKeys { it != "lastModified" && it != "lastSavedAt" }.toSortedMap()
            val fingerprint = sha256(JSONObject(stable(header)).toString() + JSONArray(items.map(::stable)).toString())
            val pending = journals(uid).firstOrNull { it.optString("fingerprint") == fingerprint }
            val record = pending ?: JSONObject().apply {
                put("uid", uid); put("collection", collection); put("kind", "create")
                put("id", UUID.randomUUID().toString()); put("fingerprint", fingerprint)
                put("header", JSONObject(header)); put("items", JSONArray(items.map { JSONObject(it) }))
            }.also { journal(uid).write(it) }
            execute(record)
            record.getString("id")
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(id.matches(Regex("[a-zA-Z0-9_-]+"))) { "Identidad de inspección inválida." }
            val record = JSONObject().apply {
                put("uid", requireUid()); put("collection", collection); put("kind", "delete"); put("id", id)
            }
            journal(record.getString("uid")).write(record)
            journal(record.getString("uid")).discardCreation(id)
            execute(record)
        }
    }

    /** Called when the list is reopened, including after process death. Only the same UID may replay. */
    suspend fun recoverPending() = withContext(Dispatchers.IO) {
        lock.withLock {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@withLock
            val pending = try { journals(uid) } catch (failure: Exception) {
                AppLog.w("InspectionWorkload", "Pending recovery requires review; automatic replay stopped", failure)
                return@withLock
            }
            val deletingIds = pending.filter { it.getString("kind") == "delete" }.map { it.getString("id") }.toSet()
            try { deletingIds.forEach { journal(uid).discardCreation(it) } }
            catch (failure: Exception) {
                AppLog.w("InspectionWorkload", "Deletion tombstone retained; automatic replay stopped", failure)
                return@withLock
            }
            pending.filterNot { it.getString("kind") == "create" && it.getString("id") in deletingIds }
                .sortedBy { if (it.getString("kind") == "delete") 0 else 1 }.forEach { record ->
                try { execute(record) } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { AppLog.w("InspectionWorkload", "Pending inspection operation retained", error) }
            }
        }
    }

    private suspend fun execute(record: JSONObject) {
        val uid = record.getString("uid")
        requireUid(uid)
        val id = record.getString("id")
        val ref = firestore.collection(collection).document(id)
        if (record.getString("kind") == "create") {
            val itemArray = record.getJSONArray("items")
            val items = (0 until itemArray.length()).map { itemArray.getJSONObject(it).fields() }
            val header = record.getJSONObject("header").fields() + mapOf(
                "datasetId" to "shared-maintenance", "createdByUid" to uid, "lastSavedByUid" to uid,
                "state" to "creating", "creationOperationId" to id, "expectedItemCount" to items.size
            )
            workload.create(items, object : InspectionBatchWorkload.CreationStore<Map<String, Any?>> {
                override suspend fun prepare(): Boolean {
                    requireUid(uid)
                    return firestore.runTransaction { tx ->
                        val snapshot = tx.get(ref)
                        if (!snapshot.exists()) { tx.set(ref, header); true }
                        else {
                            check(snapshot.getString("createdByUid") == uid && snapshot.getString("creationOperationId") == id) {
                                "La identidad de la creación no coincide."
                            }
                            check(snapshot.getString("state") != "deleting") { "La inspección se está eliminando." }
                            snapshot.getString("state") == "creating"
                        }
                    }.await()
                }

                override suspend fun writeChunk(items: List<IndexedValue<Map<String, Any?>>>) {
                    requireUid(uid)
                    val batch = firestore.batch()
                    items.forEach { item ->
                        batch.set(ref.collection("items").document("item-${item.index.toString().padStart(6, '0')}"), item.value)
                    }
                    batch.commit().await()
                }

                override suspend fun publish() {
                    requireUid(uid)
                    firestore.runTransaction { tx ->
                        val snapshot = tx.get(ref)
                        check(snapshot.exists() && snapshot.getString("creationOperationId") == id)
                        if (snapshot.getString("state") == "creating") {
                            tx.update(ref, mapOf("state" to "draft", "lastModified" to System.currentTimeMillis()))
                        }
                    }.await()
                }
            })
        } else {
            var headerExists = true
            workload.delete(object : InspectionBatchWorkload.DeletionStore {
                override suspend fun prepare() {
                    requireUid(uid)
                    headerExists = firestore.runTransaction { tx ->
                        val snapshot = tx.get(ref)
                        if (!snapshot.exists() || snapshot.getString("state") == "deleted") false else {
                            tx.update(ref, mapOf("state" to "deleting", "deletionOperationId" to id, "lastSavedByUid" to uid))
                            true
                        }
                    }.await()
                }

                override suspend fun nextPage(limit: Int): List<String> {
                    requireUid(uid)
                    if (!headerExists) return emptyList()
                    return ref.collection("items").limit(limit.toLong()).get(Source.SERVER).await().documents.map { it.id }
                }

                override suspend fun deleteChunk(ids: List<String>) {
                    requireUid(uid)
                    val batch = firestore.batch()
                    ids.forEach { batch.delete(ref.collection("items").document(it)) }
                    batch.commit().await()
                }

                override suspend fun finish() {
                    requireUid(uid)
                    if (headerExists) firestore.runTransaction { tx ->
                        val snapshot = tx.get(ref)
                        if (snapshot.getString("state") == "deleted") return@runTransaction
                        check(snapshot.exists() && snapshot.getString("state") == "deleting" &&
                            snapshot.getString("deletionOperationId") == id)
                        tx.update(ref, mapOf(
                            "state" to "deleted", "deletedAt" to FieldValue.serverTimestamp(),
                            "deletedByUid" to uid, "lastSavedByUid" to uid
                        ))
                    }.await()
                }
            })
        }
        requireUid(uid)
        if (record.getString("kind") == "delete") {
            // A failed creation journal must never resurrect a deliberately deleted inspection.
            journal(uid).completeDeletion(record)
        } else {
            journal(uid).remove(record)
        }
    }

    private fun journal(uid: String) = InspectionOperationJournal(journalDirectory, collection, uid)

    private fun journals(uid: String): List<JSONObject> = journal(uid).records()

    private fun requireUid(expected: String? = null): String {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("Se requiere una sesión autenticada.")
        check(expected == null || expected == uid) { "La sesión cambió durante la operación." }
        return uid
    }

    private fun JSONObject.fields(): Map<String, Any?> = keys().asSequence().associateWith { key ->
        get(key).takeUnless { it == JSONObject.NULL }
    }

    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        // Serializes create/replay/delete within the process so an acknowledged operation cannot be reseeded.
        private val lock = Mutex()
        fun isTransient(state: String?) = state == "creating" || state == "deleting" || state == "deleted"
    }
}
