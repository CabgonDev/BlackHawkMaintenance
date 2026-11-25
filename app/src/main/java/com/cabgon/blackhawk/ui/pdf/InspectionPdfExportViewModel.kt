package com.cabgon.blackhawk.ui.pdf

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cabgon.blackhawk.data.user.UserProfile
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

internal class InspectionPdfExportViewModel : ViewModel() {
    sealed interface State {
        data object Idle : State
        data class Exporting(val percent: Int) : State
        data class Complete(val uri: Uri, val returnToList: Boolean) : State
        data object Failed : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state = _state.asStateFlow()

    fun export(returnToList: Boolean = false, generate: suspend () -> Uri?) {
        if (_state.value != State.Idle) return
        _state.value = State.Exporting(0)
        viewModelScope.launch {
            val progress = launch {
                var percent = 0
                while (percent < 98) {
                    delay(120)
                    val step = when {
                        percent < 40 -> 4
                        percent < 75 -> 3
                        percent < 90 -> 2
                        else -> 1
                    }
                    percent = (percent + step).coerceAtMost(98)
                    _state.value = State.Exporting(percent)
                }
            }
            val uri = try {
                withContext(Dispatchers.IO) { generate() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                progress.cancel()
            }
            _state.value = if (uri == null) State.Failed else State.Complete(uri, returnToList)
        }
    }

    fun consumeResult(result: State): Boolean = _state.compareAndSet(result, State.Idle)
}

internal suspend fun resolvePdfParticipantLabels(
    userIds: List<String>,
    currentProfile: UserProfile?
): Map<String, String> {
    if (userIds.isEmpty()) return emptyMap()

    val users = FirebaseFirestore.getInstance().collection("users")
    val labels = linkedMapOf<String, String>()
    for (uid in userIds) {
        val nameParts = if (currentProfile != null && currentProfile.uid == uid) {
            listOf(currentProfile.grado, currentProfile.especialidad, currentProfile.nombre)
        } else {
            try {
                val profile = users.document(uid).get().await()
                listOf(profile.getString("grado"), profile.getString("especialidad"), profile.getString("nombre"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
        }
        val label = nameParts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ")
        if (label.isNotEmpty()) labels[uid] = label
    }
    return labels
}
