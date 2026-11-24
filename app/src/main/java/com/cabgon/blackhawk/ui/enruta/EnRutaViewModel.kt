package com.cabgon.blackhawk.ui.enruta

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cabgon.blackhawk.data.enruta.EnRutaRepository
import com.cabgon.blackhawk.data.local.enruta.EnRutaRecargaEntity
import com.cabgon.blackhawk.data.local.enruta.EnRutaStatusEntity
import com.cabgon.blackhawk.data.local.enruta.EnRutaWithRecargas
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EnRutaViewModel(
    private val repository: EnRutaRepository,
    private val currentEditorProvider: () -> EditorIdentity?
) : ViewModel() {

    // ---------- MODELOS DE UI ----------

    data class EnRutaListItemUi(
        val matAeronave: String,
        val categoria: String,
        val ubicacion: String,
        val proxInspeccionLabel: String,
        val horasDisponiblesLabel: String,
        val horasTotalesLabel: String,
        val lastEditDate: String,
        val tecnicoLabel: String
    )

    data class EditorIdentity(
        val uid: String,
        val grade: String,
        val name: String
    )

    data class RecargaUi(
        val localId: Long?,
        val folio: String,
        val litros: String,
        val ubicacion: String
    )

    data class EnRutaDetailUiState(
        val isLoading: Boolean = true,
        val isSaving: Boolean = false,
        val errorMessage: String? = null,
        val saveSuccess: Boolean? = null,

        val matAeronave: String = "",
        val lastEditDate: String = "",
        val lastEditorUserId: String? = null,
        val lastEditorGrade: String? = null,
        val lastEditorName: String? = null,
        val tecnicoLabel: String = "—",

        val categoria: String = "A",
        val ubicacion: String = "",
        val tipoOps: String = "",

        val horasVuelo: String = "",
        val horasTotales: String = "",
        val horasDisponibles: String = "",
        val proxInspeccion: String = "40",

        val motor1Lcf1: String = "",
        val motor1Lcf2: String = "",
        val motor1Index: String = "",
        val motor1Horas: String = "",

        val motor2Lcf1: String = "",
        val motor2Lcf2: String = "",
        val motor2Index: String = "",
        val motor2Horas: String = "",

        val apuHoras: String = "",
        val apuEventos: String = "",

        val reportes: String = "",

        val recargas: List<RecargaUi> = emptyList()
    )

    // ---------- FECHA/HORA ----------
    private val dateFormatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    private fun nowString(): String = dateFormatter.format(Date())

    private fun primerApellido(nombreCompleto: String): String {
        val parts = nombreCompleto.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> ""
            parts.size == 1 -> parts[0]
            else -> parts[parts.size - 2] // penúltimo token
        }
    }

    private fun buildTecnicoLabel(
        uid: String?,
        grade: String?,
        name: String?
    ): String {
        val editorName = name.orEmpty().trim()
        val editorGrade = grade.orEmpty().trim()
        val label = listOf(editorGrade, primerApellido(editorName))
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return label.ifBlank {
            uid?.takeIf { it.isNotBlank() }?.let { "UID $it" } ?: "—"
        }
    }

    // ---------- PULL TO REFRESH ----------
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun refreshEnRuta() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                repository.refreshFromFirestoreOnce()
            } catch (e: Exception) {
                _detailState.update { it.copy(errorMessage = "Error al refrescar En Ruta: ${e.message}") }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    // ---------- LISTA "EN RUTA" ----------
    val enRutaListUi: StateFlow<List<EnRutaListItemUi>> =
        repository.observeEnRutaList().map { list ->
            list.map { entity ->
                val tecnicoLabel = buildTecnicoLabel(
                    entity.lastEditorUserId,
                    entity.lastEditorGrade,
                    entity.lastEditorName
                )

                val lastEdit = if (entity.lastEditTimestamp > 0L)
                    dateFormatter.format(Date(entity.lastEditTimestamp))
                else entity.lastEditDate

                EnRutaListItemUi(
                    matAeronave = entity.matAeronave,
                    categoria = entity.categoria,
                    ubicacion = entity.ubicacion.ifBlank { "Sin ubicación" },
                    proxInspeccionLabel = "${entity.proxInspeccion} hrs",
                    horasDisponiblesLabel = "${entity.horasDisponibles} hrs disp.",
                    horasTotalesLabel = "${entity.horasTotales} hrs tot.",
                    lastEditDate = lastEdit,
                    tecnicoLabel = tecnicoLabel
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- DETALLE "EN RUTA" ----------
    private val _detailState = MutableStateFlow(EnRutaDetailUiState())

    val detailState: StateFlow<EnRutaDetailUiState> = _detailState.asStateFlow()

    private var detailObserverJob: Job? = null

    init {
        repository.startRealtimeStatusListener(viewModelScope)
        // ✅ Limpieza / reconciliación inicial al entrar al módulo
        refreshEnRuta()
    }

    override fun onCleared() {
        repository.stopRealtimeStatusListener()
        super.onCleared()
    }

    fun cargarDetalle(matAeronave: String) {
        detailObserverJob?.cancel()

        detailObserverJob = repository
            .observeEnRutaWithRecargasByMat(matAeronave)
            .onStart {
                _detailState.update { it.copy(isLoading = true, errorMessage = null, saveSuccess = null) }
            }
            .onEach { data ->
                if (data != null) {
                    applyDetailFromEntity(data)
                }
            }
            .catch { e ->
                _detailState.update {
                    it.copy(isLoading = false, errorMessage = "Error observando detalle: ${e.message}")
                }
            }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            val existing = repository.getEnRutaWithRecargasByMat(matAeronave)
            if (existing != null) return@launch

            val editor = currentEditorProvider() ?: EditorIdentity("DESCONOCIDO", "", "")
            val uid = editor.uid
            val now = System.currentTimeMillis()

            val newStatus = EnRutaStatusEntity(
                id = 0L,
                matAeronave = matAeronave,
                lastEditDate = nowString(),
                lastEditTimestamp = now,
                lastEditorUserId = uid,
                lastEditorGrade = editor.grade,
                lastEditorName = editor.name,

                categoria = "A",
                ubicacion = "",
                tipoOps = "",

                horasVuelo = 0.0,
                horasTotales = 0.0,
                horasDisponibles = 0.0,
                proxInspeccion = 40,

                motor1Lcf1 = 0,
                motor1Lcf2 = 0,
                motor1Index = 0,
                motor1Horas = 0,

                motor2Lcf1 = 0,
                motor2Lcf2 = 0,
                motor2Index = 0,
                motor2Horas = 0,

                apuHoras = 0,
                apuEventos = 0,

                reportes = "",
                isDirty = true,
                lastSyncTimestamp = null
            )

            try {
                repository.saveLocalAndSync(newStatus, emptyList())
            } catch (e: Exception) {
                _detailState.update {
                    it.copy(isLoading = false, errorMessage = "Error al crear registro En Ruta: ${e.message}")
                }
            }
        }
    }

    private fun applyDetailFromEntity(data: EnRutaWithRecargas) {
        val status = data.status

        val recargasUi = data.recargas.map { rec ->
            RecargaUi(
                localId = rec.id,
                folio = rec.folio,
                litros = rec.recargaLitros.toString(),
                ubicacion = rec.ubicacion
            )
        }

        val lastEdit = if (status.lastEditTimestamp > 0L)
            dateFormatter.format(Date(status.lastEditTimestamp))
        else status.lastEditDate

        _detailState.update {
            it.copy(
                isLoading = false,
                errorMessage = null,
                // saveSuccess NO se toca aquí para no romper el flujo del Fragment

                matAeronave = status.matAeronave,
                lastEditDate = lastEdit,
                lastEditorUserId = status.lastEditorUserId,
                lastEditorGrade = status.lastEditorGrade,
                lastEditorName = status.lastEditorName,
                tecnicoLabel = buildTecnicoLabel(
                    status.lastEditorUserId,
                    status.lastEditorGrade,
                    status.lastEditorName
                ),

                categoria = status.categoria,
                ubicacion = status.ubicacion,
                tipoOps = status.tipoOps,

                horasVuelo = status.horasVuelo.takeIf { v -> v != 0.0 }?.toString() ?: "",
                horasTotales = status.horasTotales.takeIf { v -> v != 0.0 }?.toString() ?: "",
                horasDisponibles = status.horasDisponibles.takeIf { v -> v != 0.0 }?.toString() ?: "",
                proxInspeccion = status.proxInspeccion.toString(),

                motor1Lcf1 = status.motor1Lcf1.takeIf { v -> v != 0 }?.toString() ?: "",
                motor1Lcf2 = status.motor1Lcf2.takeIf { v -> v != 0 }?.toString() ?: "",
                motor1Index = status.motor1Index.takeIf { v -> v != 0 }?.toString() ?: "",
                motor1Horas = status.motor1Horas.takeIf { v -> v != 0 }?.toString() ?: "",

                motor2Lcf1 = status.motor2Lcf1.takeIf { v -> v != 0 }?.toString() ?: "",
                motor2Lcf2 = status.motor2Lcf2.takeIf { v -> v != 0 }?.toString() ?: "",
                motor2Index = status.motor2Index.takeIf { v -> v != 0 }?.toString() ?: "",
                motor2Horas = status.motor2Horas.takeIf { v -> v != 0 }?.toString() ?: "",

                apuHoras = status.apuHoras.takeIf { v -> v != 0 }?.toString() ?: "",
                apuEventos = status.apuEventos.takeIf { v -> v != 0 }?.toString() ?: "",

                reportes = status.reportes,
                recargas = recargasUi
            )
        }
    }

    // ---------- EVENTOS DE UI ----------
    fun onCategoriaChange(value: String) = _detailState.update { it.copy(categoria = value) }
    fun onUbicacionChange(value: String) = _detailState.update { it.copy(ubicacion = value) }
    fun onTipoOpsChange(value: String) = _detailState.update { it.copy(tipoOps = value) }

    fun onHorasVueloChange(value: String) = _detailState.update { it.copy(horasVuelo = value) }
    fun onHorasTotalesChange(value: String) = _detailState.update { it.copy(horasTotales = value) }
    fun onHorasDisponiblesChange(value: String) = _detailState.update { it.copy(horasDisponibles = value) }
    fun onProxInspeccionChange(value: String) = _detailState.update { it.copy(proxInspeccion = value) }

    fun onMotor1Lcf1Change(v: String) = _detailState.update { it.copy(motor1Lcf1 = v) }
    fun onMotor1Lcf2Change(v: String) = _detailState.update { it.copy(motor1Lcf2 = v) }
    fun onMotor1IndexChange(v: String) = _detailState.update { it.copy(motor1Index = v) }
    fun onMotor1HorasChange(v: String) = _detailState.update { it.copy(motor1Horas = v) }

    fun onMotor2Lcf1Change(v: String) = _detailState.update { it.copy(motor2Lcf1 = v) }
    fun onMotor2Lcf2Change(v: String) = _detailState.update { it.copy(motor2Lcf2 = v) }
    fun onMotor2IndexChange(v: String) = _detailState.update { it.copy(motor2Index = v) }
    fun onMotor2HorasChange(v: String) = _detailState.update { it.copy(motor2Horas = v) }

    fun onApuHorasChange(v: String) = _detailState.update { it.copy(apuHoras = v) }
    fun onApuEventosChange(v: String) = _detailState.update { it.copy(apuEventos = v) }

    fun onReportesChange(v: String) = _detailState.update { it.copy(reportes = v) }

    // ---------- RECARGAS ----------
    fun agregarRecarga() {
        _detailState.update { state ->
            state.copy(recargas = state.recargas + RecargaUi(localId = null, folio = "", litros = "", ubicacion = ""))
        }
    }

    fun agregarRecarga(folio: String, litros: Int, ubicacion: String) {
        _detailState.update { state ->
            state.copy(
                recargas = state.recargas + RecargaUi(
                    localId = null,
                    folio = folio,
                    litros = litros.toString(),
                    ubicacion = ubicacion
                )
            )
        }
    }

    fun onRecargaFolioChange(index: Int, value: String) {
        _detailState.update { state ->
            val list = state.recargas.toMutableList()
            if (index in list.indices) list[index] = list[index].copy(folio = value)
            state.copy(recargas = list)
        }
    }

    fun onRecargaLitrosChange(index: Int, value: String) {
        _detailState.update { state ->
            val list = state.recargas.toMutableList()
            if (index in list.indices) list[index] = list[index].copy(litros = value)
            state.copy(recargas = list)
        }
    }

    fun onRecargaUbicacionChange(index: Int, value: String) {
        _detailState.update { state ->
            val list = state.recargas.toMutableList()
            if (index in list.indices) list[index] = list[index].copy(ubicacion = value)
            state.copy(recargas = list)
        }
    }

    fun eliminarRecarga(index: Int) {
        _detailState.update { state ->
            val list = state.recargas.toMutableList()
            if (index in list.indices) list.removeAt(index)
            state.copy(recargas = list)
        }
    }

    // ---------- GUARDAR ----------
    fun guardarCambios() {
        val state = _detailState.value
        if (state.matAeronave.isBlank()) return

        viewModelScope.launch {
            _detailState.update { it.copy(isSaving = true, errorMessage = null, saveSuccess = null) }

            // ✅ los sacamos del try para poder usarlos en catch también
            val editor = currentEditorProvider() ?: EditorIdentity("DESCONOCIDO", "", "")
            val uid = editor.uid
            val now = System.currentTimeMillis()

            try {
                fun parseDoubleOrZero(s: String): Double = s.replace(",", ".").toDoubleOrNull() ?: 0.0
                fun parseIntOrZero(s: String): Int = s.toIntOrNull() ?: 0

                val status = EnRutaStatusEntity(
                    id = 0L,
                    matAeronave = state.matAeronave,
                    lastEditDate = nowString(),
                    lastEditTimestamp = now,
                    lastEditorUserId = uid,
                    lastEditorGrade = editor.grade,
                    lastEditorName = editor.name,

                    categoria = state.categoria,
                    ubicacion = state.ubicacion,
                    tipoOps = state.tipoOps,

                    horasVuelo = parseDoubleOrZero(state.horasVuelo),
                    horasTotales = parseDoubleOrZero(state.horasTotales),
                    horasDisponibles = parseDoubleOrZero(state.horasDisponibles),
                    proxInspeccion = parseIntOrZero(state.proxInspeccion),

                    motor1Lcf1 = parseIntOrZero(state.motor1Lcf1),
                    motor1Lcf2 = parseIntOrZero(state.motor1Lcf2),
                    motor1Index = parseIntOrZero(state.motor1Index),
                    motor1Horas = parseIntOrZero(state.motor1Horas),

                    motor2Lcf1 = parseIntOrZero(state.motor2Lcf1),
                    motor2Lcf2 = parseIntOrZero(state.motor2Lcf2),
                    motor2Index = parseIntOrZero(state.motor2Index),
                    motor2Horas = parseIntOrZero(state.motor2Horas),

                    apuHoras = parseIntOrZero(state.apuHoras),
                    apuEventos = parseIntOrZero(state.apuEventos),

                    reportes = state.reportes,
                    isDirty = true,
                    lastSyncTimestamp = null
                )

                val recargasEntities = state.recargas.map { r ->
                    EnRutaRecargaEntity(
                        id = 0L,
                        enRutaId = 0L,
                        folio = r.folio.trim(),
                        recargaLitros = parseIntOrZero(r.litros),
                        ubicacion = r.ubicacion,
                        createdAt = now,
                        isDirty = true
                    )
                }

                repository.saveLocalAndSync(status, recargasEntities)

                _detailState.update {
                    it.copy(
                        isSaving = false,
                        saveSuccess = true,
                        lastEditDate = nowString(),
                        lastEditorUserId = uid,
                        lastEditorGrade = editor.grade,
                        lastEditorName = editor.name,
                        tecnicoLabel = buildTecnicoLabel(uid, editor.grade, editor.name)
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Error desconocido"

                // ✅ FIX: si el error es remoto (permisos/red/firestore), el local ya quedó (Room)
                // y queremos que se dispare igual checksuccess + compartir.
                val isLikelyRemote =
                    msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
                            msg.contains("permission", ignoreCase = true) ||
                            msg.contains("firestore", ignoreCase = true) ||
                            msg.contains("network", ignoreCase = true) ||
                            msg.contains("unavailable", ignoreCase = true)

                _detailState.update {
                    it.copy(
                        isSaving = false,
                        saveSuccess = if (isLikelyRemote) true else false,
                        errorMessage = if (isLikelyRemote)
                            "Guardado local ✅ (sin sincronizar): $msg"
                        else
                            "Error al guardar cambios: $msg",
                        // opcional pero útil: actualizamos estos 2 si fue guardado local
                        lastEditDate = if (isLikelyRemote) nowString() else it.lastEditDate,
                        lastEditorUserId = if (isLikelyRemote) uid else it.lastEditorUserId,
                        lastEditorGrade = if (isLikelyRemote) editor.grade else it.lastEditorGrade,
                        lastEditorName = if (isLikelyRemote) editor.name else it.lastEditorName,
                        tecnicoLabel = if (isLikelyRemote) {
                            buildTecnicoLabel(uid, editor.grade, editor.name)
                        } else it.tecnicoLabel
                    )
                }
            }
        }
    }

    fun agregarARuta(matAeronave: String) {
        cargarDetalle(matAeronave)
    }

    fun quitarDeRuta(matAeronave: String) {
        viewModelScope.launch {
            try {
                repository.removeFromRuta(matAeronave)
                // ayuda a limpiar “fantasmas” si algo no llegó por listener
                refreshEnRuta()
            } catch (e: Exception) {
                _detailState.update { it.copy(errorMessage = "Error al quitar de En Ruta: ${e.message}") }
            }
        }
    }
}
