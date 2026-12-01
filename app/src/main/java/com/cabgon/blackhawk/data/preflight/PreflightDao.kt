package com.cabgon.blackhawk.data.preflight

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PreflightDao {

    // Listado/observación principal
    @Transaction
    @Query("SELECT * FROM preflight_inspection WHERE ownerUid = :ownerUid ORDER BY id DESC")
    fun observeInspections(ownerUid: String): Flow<List<InspectionWithItems>>

    // Listado de inspecciones "sucias" (dirty = 1) con sus ítems
    @Transaction
    @Query("SELECT * FROM preflight_inspection WHERE ownerUid = :ownerUid AND dirty = 1 ORDER BY id DESC")
    suspend fun getDirtyInspections(ownerUid: String): List<InspectionWithItems>

    // Una inspección puntual (con ítems) por ID local
    @Transaction
    @Query("SELECT * FROM preflight_inspection WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun getInspection(id: Long, ownerUid: String): InspectionWithItems?

    // Una inspección puntual (con ítems) por syncId (ID remoto en Firestore)
    @Transaction
    @Query("SELECT * FROM preflight_inspection WHERE syncId = :syncId AND ownerUid = :ownerUid LIMIT 1")
    suspend fun getInspectionBySyncId(syncId: String, ownerUid: String): InspectionWithItems?

    @Insert
    suspend fun insertInspection(inspection: PreflightInspection): Long

    @Insert
    suspend fun insertItems(items: List<PreflightItem>)

    @Update
    suspend fun updateInspection(inspection: PreflightInspection)

    @Update
    suspend fun updateItems(items: List<PreflightItem>)

    @Query("UPDATE preflight_inspection SET syncId = :candidate WHERE id = :id AND ownerUid = :ownerUid AND (syncId IS NULL OR syncId = '')")
    suspend fun assignSyncIdIfMissing(id: Long, ownerUid: String, candidate: String)

    /** Reserve identity before Firestore can expose a pending write in its local cache. */
    @Transaction
    suspend fun reserveSyncId(id: Long, ownerUid: String, candidate: String): InspectionWithItems? {
        assignSyncIdIfMissing(id, ownerUid, candidate)
        return getInspection(id, ownerUid)
    }

    @Query("UPDATE preflight_inspection SET dirty = 0 WHERE id = :id AND ownerUid = :ownerUid AND syncId = :syncId AND lastModified = :uploadedLastModified")
    suspend fun acknowledgeUpload(id: Long, ownerUid: String, syncId: String, uploadedLastModified: Long): Int

    @Query("UPDATE preflight_inspection SET completed = :completed, dirty = 1, lastModified = MAX(lastModified + 1, :now) WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun updateCompletion(id: Long, ownerUid: String, completed: Boolean, now: Long)

    /** Item state and its revision form one upload snapshot; preserve any reserved syncId. */
    @Transaction
    suspend fun toggleOwnedItem(id: Long, ownerUid: String, itemId: Long, checked: Boolean, now: Long) {
        val current = getInspection(id, ownerUid) ?: return
        if (current.items.none { it.id == itemId }) return
        val updatedItems = current.items.map {
            if (it.id == itemId) it.copy(checked = checked) else it
        }
        updateItems(updatedItems)
        updateCompletion(id, ownerUid, updatedItems.all { it.checked }, now)
    }

    @Transaction
    suspend fun saveOwnedCompletion(id: Long, ownerUid: String, now: Long) {
        val current = getInspection(id, ownerUid) ?: return
        val completed = current.items.all { it.checked }
        if (current.inspection.completed != completed) {
            updateCompletion(id, ownerUid, completed, now)
        }
    }

    @Query("DELETE FROM preflight_item WHERE inspectionId = :inspectionId")
    suspend fun deleteItemsForInspection(inspectionId: Long)

    @Query("DELETE FROM preflight_inspection WHERE id = :id AND ownerUid = :ownerUid")
    suspend fun deleteInspection(id: Long, ownerUid: String): Int
}
