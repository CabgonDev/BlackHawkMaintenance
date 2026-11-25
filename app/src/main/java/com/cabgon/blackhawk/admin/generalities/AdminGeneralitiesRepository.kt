package com.cabgon.blackhawk.admin.generalities

import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AdminGeneralitiesRepository {

    private val db = FirebaseFirestore.getInstance()
    private var reg: ListenerRegistration? = null

    private val draftCol = db.collection("content_admin")
        .document("generalities_draft")
        .collection("sections")

    fun close() {
        reg?.remove()
        reg = null
    }

    fun observeDraft(onUpdate: (List<AdminGeneralitySectionDoc>) -> Unit) {
        reg?.remove()
        reg = draftCol.addSnapshotListener { snap, err ->
            if (err != null) {
                AppLog.w(TAG, "Generalidades draft listener failed", err)
                onUpdate(emptyList())
                return@addSnapshotListener
            }
            val list = snap?.documents?.mapNotNull { AdminGeneralitySectionDoc.fromSnapshot(it) } ?: emptyList()
            onUpdate(
                list.sortedWith(
                    compareBy<AdminGeneralitySectionDoc>({ it.isDeleted }, { it.order }, { it.title.lowercase() })
                )
            )
        }
    }

    suspend fun fetchDraftOnce(): List<AdminGeneralitySectionDoc> = withContext(Dispatchers.IO) {
        runCatching {
            val snap = draftCol.get().await()
            snap.documents.mapNotNull { AdminGeneralitySectionDoc.fromSnapshot(it) }
                .sortedWith(compareBy({ it.isDeleted }, { it.order }, { it.title.lowercase() }))
        }.getOrElse {
            AppLog.w(TAG, "Generalidades draft read failed", it)
            emptyList()
        }
    }

    suspend fun createSection(doc: AdminGeneralitySectionDoc): Boolean = withContext(Dispatchers.IO) {
        val payload = doc.copy(updatedAt = System.currentTimeMillis(), isDeleted = false).toMap()
        AppLog.d(TAG, "Creating Generalidades section")

        runCatching {
            val ref = draftCol.add(payload).await()
            AppLog.d(TAG, "Generalidades section created")
            true
        }.getOrElse {
            AppLog.w(TAG, "Generalidades section creation failed", it)
            false
        }
    }

    suspend fun updateSection(doc: AdminGeneralitySectionDoc): Boolean = withContext(Dispatchers.IO) {
        if (doc.id.isBlank()) {
            AppLog.w(TAG, "updateSection FAILED: blank id")
            return@withContext false
        }
        val payload = doc.copy(updatedAt = System.currentTimeMillis()).toMap()
        AppLog.d(TAG, "Updating Generalidades section")

        runCatching {
            draftCol.document(doc.id).set(payload).await()
            AppLog.d(TAG, "Generalidades section updated")
            true
        }.getOrElse {
            AppLog.w(TAG, "Generalidades section update failed", it)
            false
        }
    }

    suspend fun setDeleted(id: String, isDeleted: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (id.isBlank()) {
            AppLog.w(TAG, "setDeleted FAILED: blank id")
            return@withContext false
        }

        val payload = mapOf(
            "isDeleted" to isDeleted,
            "updatedAt" to System.currentTimeMillis()
        )

        AppLog.d(TAG, "Updating Generalidades deletion status")

        runCatching {
            draftCol.document(id).update(payload).await()
            AppLog.d(TAG, "Generalidades deletion status updated")
            true
        }.getOrElse {
            AppLog.w(TAG, "Generalidades deletion status update failed", it)
            false
        }
    }


    companion object {
        private const val TAG = "AdminGenDraft"
    }
}
