package com.cabgon.blackhawk.data.preflight

import android.content.Context
import com.cabgon.blackhawk.data.DbProvider
import com.cabgon.blackhawk.data.user.UserSessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.io.File

/**
 * Repository para Preflight. Expone modelos simples para la UI/PDF (Header, Item, InspectionWithItems)
 * y mapea internamente a las entidades Room (PreflightInspection, PreflightItem).
 */
class PreflightRepository(
    private val context: Context,
    private val ownerUid: String = UserSessionStore(context).getProfile()?.uid.orEmpty()
) {

    private val dao: PreflightDao = DbProvider.preflight(context).dao()

    /* ---------------------------------------------
     * Modelos públicos (UI / PDF)
     * --------------------------------------------- */
    data class Header(
        val id: Long,
        val fechaEpochMillis: Long,
        val hora24: String,
        val matAeronave: String,
        val tecnicoGrado: String,
        val tecnicoEspecialidad: String,
        val tecnicoNombre: String,
        val hsTotales: String?,
        val hsDisponibles: String?,
        val tecnicoMatricula: String?
    )

    data class Item(
        val id: Long,
        val title: String,
        val orderIndex: Int,
        val checked: Boolean = false
    )

    data class InspectionWithItems(
        val header: Header,
        val items: List<Item>
    )

    /* ---------------------------------------------
     * Observación (mapea desde las entidades Room)
     * --------------------------------------------- */
    fun observe(): Flow<List<InspectionWithItems>> {
        if (ownerUid.isBlank()) return flowOf(emptyList())
        return dao.observeInspections(ownerUid).map { rows ->
            rows.map { db ->
                val ins = db.inspection
                val ex = readExtrasJson(ins.id)
                InspectionWithItems(
                    header = Header(
                        id = ins.id,
                        fechaEpochMillis = ins.fechaEpochMillis,
                        hora24 = ex?.optString("hora24") ?: "--:--",
                        matAeronave = ins.matricula,
                        tecnicoGrado = ex?.optString("tecnicoGrado") ?: "",
                        tecnicoEspecialidad = ex?.optString("tecnicoEspecialidad") ?: "",
                        tecnicoNombre = ins.nombre,
                        hsTotales = ex?.optStringOrNull("hsTotales"),
                        hsDisponibles = ex?.optStringOrNull("hsDisponibles"),
                        tecnicoMatricula = ex?.optStringOrNull("tecnicoMatricula")
                    ),
                    items = db.items.map {
                        Item(
                            id = it.id,
                            title = it.title,
                            orderIndex = it.orderIndex,
                            checked = it.checked
                        )
                    }
                )
            }
        }
    }

    /* ---------------------------------------------
     * CRUD y utilidades
     * --------------------------------------------- */
    suspend fun delete(inspectionId: Long) {
        if (ownerUid.isBlank()) return
        if (dao.deleteInspection(inspectionId, ownerUid) > 0) {
            extrasFile(inspectionId).delete()
        }
    }

    /**
     * Marca / desmarca un ítem.
     * Mantiene la lógica de "completed" en función de si todos los ítems están checked,
     * y marca la inspección como "dirty" con lastModified actualizado.
     */
    suspend fun toggleItem(inspectionId: Long, itemId: Long, checked: Boolean) {
        if (ownerUid.isBlank()) return
        val current = dao.getInspection(inspectionId, ownerUid) ?: return
        val now = System.currentTimeMillis()

        // 1) Actualizar ítems
        val updatedItems = current.items.map { item ->
            if (item.id == itemId) item.copy(checked = checked) else item
        }
        dao.updateItems(updatedItems)

        // 2) Recalcular si todos están completos
        val allChecked = updatedItems.all { it.checked }

        // 3) Actualizar encabezado (completed + sync)
        val inspection = current.inspection
        val updatedInspection = inspection.copy(
            completed = allChecked,
            lastModified = now,
            dirty = true
        )
        dao.updateInspection(updatedInspection)
    }

    /**
     * Sincroniza el campo "completed" con el estado real de los ítems
     * y marca la inspección como sucia (dirty) si hubo cambio.
     */
    suspend fun saveInspectionCompletion(inspectionId: Long) {
        if (ownerUid.isBlank()) return
        val current = dao.getInspection(inspectionId, ownerUid) ?: return
        val allChecked = current.items.all { it.checked }
        val inspection = current.inspection

        if (inspection.completed != allChecked) {
            val now = System.currentTimeMillis()
            val updated = inspection.copy(
                completed = allChecked,
                lastModified = now,
                dirty = true
            )
            dao.updateInspection(updated)
        }
    }

    /**
     * Crea inspección:
     * - Inserta la entidad principal (PreflightInspection)
     * - Inserta los ítems del checklist como entidades (PreflightItem)
     * - Escribe extras en JSON sidecar (hora24, grado, etc.)
     *
     * Además deja listos los campos de sincronización (lastModified / dirty).
     */
    suspend fun createInspection(
        fechaMillis: Long,
        hora24: String,
        matAeronave: String,
        tecnicoGrado: String,
        tecnicoEspecialidad: String,
        tecnicoNombre: String,
        hsTotales: String?,
        hsDisponibles: String?,
        tecnicoMatricula: String?,
        templateTitles: List<String>
    ): Long {
        require(ownerUid.isNotBlank()) { "A signed-in owner UID is required to create preflight data" }
        val now = System.currentTimeMillis()

        // 1) principal
        val id = dao.insertInspection(
            PreflightInspection(
                fechaEpochMillis = fechaMillis,
                matricula = matAeronave.trim(),
                nombre = tecnicoNombre.trim(),
                completed = false,

                // 🔽 campos de sincronización
                syncId = null,
                lastModified = now,
                dirty = true,
                originDeviceId = null,
                ownerUid = ownerUid
            )
        )

        // 2) ítems (ENTIDADES, no el modelo UI)
        val entities: List<PreflightItem> = templateTitles.mapIndexed { idx, title ->
            PreflightItem(
                inspectionId = id,
                title = title,
                orderIndex = idx,
                checked = false
            )
        }
        dao.insertItems(entities)

        // 3) extras (JSON sidecar)
        writeExtrasJson(
            id = id,
            hora24 = hora24,
            tecnicoGrado = tecnicoGrado,
            tecnicoEspecialidad = tecnicoEspecialidad,
            hsTotales = hsTotales,
            hsDisponibles = hsDisponibles,
            tecnicoMatricula = tecnicoMatricula
        )

        return id
    }

    /** Encabezado listo para UI/PDF */
    suspend fun getHeader(inspectionId: Long): Header? {
        if (ownerUid.isBlank()) return null
        val db = dao.getInspection(inspectionId, ownerUid) ?: return null
        val ins = db.inspection
        val ex = readExtrasJson(inspectionId)
        return Header(
            id = inspectionId,
            fechaEpochMillis = ins.fechaEpochMillis,
            hora24 = ex?.optString("hora24") ?: "--:--",
            matAeronave = ins.matricula,
            tecnicoGrado = ex?.optString("tecnicoGrado") ?: "",
            tecnicoEspecialidad = ex?.optString("tecnicoEspecialidad") ?: "",
            tecnicoNombre = ins.nombre,
            hsTotales = ex?.optStringOrNull("hsTotales"),
            hsDisponibles = ex?.optStringOrNull("hsDisponibles"),
            tecnicoMatricula = ex?.optStringOrNull("tecnicoMatricula")
        )
    }

    /** Ítems listos para UI */
    suspend fun getItems(inspectionId: Long): List<Item> {
        if (ownerUid.isBlank()) return emptyList()
        val db = dao.getInspection(inspectionId, ownerUid) ?: return emptyList()
        return db.items.map {
            Item(
                id = it.id,
                title = it.title,
                orderIndex = it.orderIndex,
                checked = it.checked
            )
        }
    }

    /** Compatibilidad: acceso crudo a relación Room */
    suspend fun get(inspectionId: Long) =
        if (ownerUid.isBlank()) null else dao.getInspection(inspectionId, ownerUid)

    /* ---------------------------------------------
     * Utilidades específicas para sincronización
     * --------------------------------------------- */
    suspend fun getDirtyInspections(): List<InspectionWithItems> {
        if (ownerUid.isBlank()) return emptyList()
        val rows = dao.getDirtyInspections(ownerUid)
        return rows.map { db ->
            val ins = db.inspection
            val ex = readExtrasJson(ins.id)
            InspectionWithItems(
                header = Header(
                    id = ins.id,
                    fechaEpochMillis = ins.fechaEpochMillis,
                    hora24 = ex?.optString("hora24") ?: "--:--",
                    matAeronave = ins.matricula,
                    tecnicoGrado = ex?.optString("tecnicoGrado") ?: "",
                    tecnicoEspecialidad = ex?.optString("tecnicoEspecialidad") ?: "",
                    tecnicoNombre = ins.nombre,
                    hsTotales = ex?.optStringOrNull("hsTotales"),
                    hsDisponibles = ex?.optStringOrNull("hsDisponibles"),
                    tecnicoMatricula = ex?.optStringOrNull("tecnicoMatricula")
                ),
                items = db.items.map {
                    Item(
                        id = it.id,
                        title = it.title,
                        orderIndex = it.orderIndex,
                        checked = it.checked
                    )
                }
            )
        }
    }

    suspend fun markSynced(inspectionId: Long, syncId: String) {
        if (ownerUid.isBlank()) return
        val current = dao.getInspection(inspectionId, ownerUid) ?: return
        val now = System.currentTimeMillis()

        val updated = current.inspection.copy(
            syncId = syncId,
            dirty = false,
            lastModified = now
        )
        dao.updateInspection(updated)
    }

    /* ---------------------------------------------
     * Extras JSON sidecar
     * --------------------------------------------- */
    private fun extrasDir(): File =
        File(context.filesDir, "preflight_extras").apply { if (!exists()) mkdirs() }

    private fun extrasFile(id: Long): File =
        File(extrasDir(), "inspection_$id.json")

    private fun writeExtrasJson(
        id: Long,
        hora24: String,
        tecnicoGrado: String,
        tecnicoEspecialidad: String,
        hsTotales: String?,
        hsDisponibles: String?,
        tecnicoMatricula: String?
    ) {
        val obj = JSONObject().apply {
            put("hora24", hora24)
            put("tecnicoGrado", tecnicoGrado)
            put("tecnicoEspecialidad", tecnicoEspecialidad)
            put("hsTotales", hsTotales ?: JSONObject.NULL)
            put("hsDisponibles", hsDisponibles ?: JSONObject.NULL)
            put("tecnicoMatricula", tecnicoMatricula ?: JSONObject.NULL)
        }
        extrasFile(id).writeText(obj.toString())
    }

    private fun readExtrasJson(id: Long): JSONObject? {
        val f = extrasFile(id)
        if (!f.exists()) return null
        return try {
            JSONObject(f.readText())
        } catch (_: Throwable) {
            null
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null
}
