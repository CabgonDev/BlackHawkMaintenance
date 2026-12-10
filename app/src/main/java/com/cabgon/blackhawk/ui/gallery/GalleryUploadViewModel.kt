package com.cabgon.blackhawk.ui.gallery

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.cabgon.blackhawk.data.user.UserProfile
import com.cabgon.blackhawk.util.Roles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class GalleryUploadViewModel(
    application: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(application) {

    data class State(
        val prepared: GalleryMediaValidator.PreparedUpload? = null,
        val progress: String? = null,
        val uploading: Boolean = false,
        val completed: Boolean = false,
        val message: String? = null
    ) {
        val canSelect: Boolean get() = progress == null && !completed
    }

    private val context get() = getApplication<Application>().applicationContext
    private val repository = GalleryRepository()
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    private var operation: Job? = null
    private var selectedCapture: File? = null

    fun select(uri: Uri, isVideo: Boolean) {
        prepareFromUri(uri, isVideo)
    }

    fun selectPhoto(bitmap: Bitmap) {
        prepare("Analizando imagen...") { GalleryMediaValidator.prepareImageFromBitmap(bitmap) }
    }

    fun createVideoOutput(): Uri {
        val file = File.createTempFile("gallery_video_", ".mp4", context.cacheDir)
        return try {
            val uri = videoUri(file)
            clearPendingVideo()?.delete()
            savedState[PENDING_VIDEO] = file.name
            uri
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    fun finishVideoCapture(success: Boolean, returnedUri: Uri? = null) {
        val file = clearPendingVideo()
        if (!success) {
            file?.delete()
            return
        }

        if (file != null && file.length() > 0L) {
            prepareFromUri(videoUri(file), isVideo = true, capture = file)
        } else {
            file?.delete()
            if (returnedUri != null) {
                prepareFromUri(returnedUri, isVideo = true)
            } else {
                mutableState.update { it.copy(message = "No se pudo recuperar el video grabado.") }
            }
        }
    }

    private fun videoUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun clearPendingVideo(): File? =
        savedState.remove<String>(PENDING_VIDEO)?.let { File(context.cacheDir, it) }

    private fun prepareFromUri(uri: Uri, isVideo: Boolean, capture: File? = null) {
        val message = if (isVideo) "Analizando video..." else "Analizando imagen..."
        prepare(message, capture) {
            if (isVideo) {
                val preparation = currentCoroutineContext()
                GalleryMediaValidator.prepareVideoFromUri(context, uri) { progress ->
                    mutableState.update { if (preparation.isActive) it.copy(progress = progress) else it }
                }
            } else {
                GalleryMediaValidator.prepareImageFromUri(context, uri)
            }
        }
    }

    private fun prepare(
        progress: String,
        capture: File? = null,
        load: suspend () -> GalleryMediaValidator.PreparedUpload
    ) {
        val previousState = mutableState.value
        if (!previousState.canSelect) {
            capture?.delete()
            return
        }
        mutableState.value = previousState.copy(progress = progress, message = null)
        operation = viewModelScope.launch {
            var prepared: GalleryMediaValidator.PreparedUpload? = null
            var adopted = false
            try {
                val next = withContext(Dispatchers.IO) { load().also { prepared = it } }
                previousState.prepared?.temporaryFile?.delete()
                selectedCapture?.delete()
                selectedCapture = capture?.takeIf { next.temporaryFile == null }
                if (selectedCapture == null) capture?.delete()
                adopted = true
                mutableState.value = State(prepared = next)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = previousState.copy(message = error.localizedMessage ?: "Operacion no disponible.")
            } finally {
                if (!adopted) {
                    capture?.delete()
                    prepared?.temporaryFile?.delete()
                }
            }
        }
    }

    fun upload(location: String, description: String, aircraft: String, profile: UserProfile) {
        val previousState = mutableState.value
        val prepared = previousState.prepared ?: return
        if (!previousState.canSelect) return

        mutableState.value = previousState.copy(uploading = true, progress = "Subiendo archivo...", message = null)
        operation = viewModelScope.launch {
            try {
                val result = repository.uploadPending(context, prepared, location, description, aircraft, profile)
                val message = when (result.status) {
                    GalleryItem.STATUS_APPROVED -> "Contenido publicado."
                    GalleryItem.STATUS_PENDING_ADMIN -> "Contenido enviado a aprobacion superior."
                    else -> if (Roles.isAtLeast(profile.role, Roles.MODERATOR)) {
                        "Contenido enviado a revision interna."
                    } else {
                        "Contenido enviado a aprobacion"
                    }
                }
                prepared.temporaryFile?.delete()
                selectedCapture?.delete()
                selectedCapture = null
                mutableState.value = State(completed = true, message = message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = previousState.copy(message = error.localizedMessage ?: "Operacion no disponible.")
            }
        }
    }

    fun consumeMessage() {
        mutableState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        val pending = clearPendingVideo()
        val capture = selectedCapture
        val preparedFile = mutableState.value.prepared?.temporaryFile
        val activeOperation = operation
        val cleanup = {
            pending?.delete()
            capture?.delete()
            preparedFile?.delete()
            Unit
        }
        if (activeOperation == null) cleanup() else activeOperation.invokeOnCompletion { cleanup() }
        super.onCleared()
    }

    private companion object {
        const val PENDING_VIDEO = "gallery_pending_video"
    }
}
