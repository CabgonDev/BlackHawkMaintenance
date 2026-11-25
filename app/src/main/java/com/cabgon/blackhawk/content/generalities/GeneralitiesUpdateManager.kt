package com.cabgon.blackhawk.content.generalities

import com.cabgon.blackhawk.content.InstalledMetadata
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.content.Context
import kotlinx.coroutines.tasks.await
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.content.ota.ContentOtaRepository
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import com.google.firebase.storage.storage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object GeneralitiesUpdateManager {

    private val updateLock = Mutex()

    private const val TAG = "GenUpdate"

    // SharedPrefs (mismo archivo que Frecuencias, keys distintas)
    private const val SP_FILE = "content_ota_prefs"
    private const val KEY_GEN_VERSION = "gen_version"
    private const val KEY_GEN_LAST_UPDATE_AT = "gen_last_update_at"

    // ✅ NUEVO: para soportar rollback y detectar cambios aunque versión sea igual
    private const val KEY_GEN_SHA = "gen_sha"
    private const val KEY_GEN_PATH = "gen_path"

    // Remote Config keys (mismo pipeline)
    private const val RC_CONTENT_CHANNEL_DEFAULT = "content_channel_default"
    private const val RC_CONTENT_OTA_ENABLED = "content_ota_enabled"

    sealed class Event {
        data object Checking : Event()
        data class ChannelSelected(val channel: String) : Event()
        data class Downloading(val what: String) : Event()
        data class Verifying(val what: String) : Event()
        data class Applied(val what: String) : Event()
        data class UpToDate(val what: String) : Event()
        data class Skipped(val reason: String) : Event()
        data class Error(val what: String, val message: String) : Event()
    }

    data class Result(
        val updated: Boolean,
        val channelUsed: String,
        val events: List<Event>
    )

    suspend fun checkAndUpdate(
        context: Context,
        emit: ((Event) -> Unit)? = null
    ): Result = updateLock.withLock {
        updateLocked(context, emit)
    }

    private suspend fun updateLocked(
        context: Context,
        emit: ((Event) -> Unit)?
    ): Result = withContext(Dispatchers.IO) {

        val events = mutableListOf<Event>()
        fun push(e: Event) {
            events += e
            emit?.invoke(e)
        }

        val outFile = generalitiesFile(context)
        DownloadedFileCommit.cleanupOrphans(outFile.parentFile!!, namePrefix = "${outFile.name}.")

        push(Event.Checking)

        val rc = initRemoteConfig()
        runCatching { rc.fetchAndActivate().await() }
            .onFailure {
                if (it is CancellationException) throw it
                AppLog.w(TAG, "Remote Config fetch failed", it)
            }

        val enabled = rc.getBoolean(RC_CONTENT_OTA_ENABLED)
        val channel = rc.getString(RC_CONTENT_CHANNEL_DEFAULT).trim().ifBlank { "stable" }

        push(Event.ChannelSelected(channel))
        AppLog.d(TAG, "Loaded content options from Remote Config")

        if (!enabled) {
            push(Event.Skipped("Generalidades OTA deshabilitado por Remote Config."))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        val spec = ContentOtaRepository.loadGeneralitiesSpec(channel)
        if (spec == null) {
            push(Event.Error("Generalidades", "No se pudo leer spec en Firestore (content_ota/channels)."))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        val sp = sp(context)
        val localVer = sp.getLong(KEY_GEN_VERSION, 0L)
        val validated = ContentOtaPolicy.validate(
            spec,
            listOf(ContentOtaPolicy.GENERALITIES_PREFIX)
        )
        if (validated == null) {
            push(Event.Error("Generalidades", "Metadata OTA incompleta o ruta inválida"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }
        if (ContentOtaPolicy.isDowngrade(localVer, validated.version)) {
            push(Event.Error("Generalidades", "La versión remota es anterior a la local"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        AppLog.d(TAG, "Checked the local Generalidades version")

        val currentPath = sp.getString(KEY_GEN_PATH, null)
        if (currentPath == validated.storagePath &&
            ContentOtaPolicy.isCurrent(outFile, localVer, validated.version, validated.bytes, validated.sha256)
        ) {
            push(Event.UpToDate("Generalidades"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        push(Event.Downloading("Generalidades"))
        val installed = InstalledMetadata(sp, KEY_GEN_VERSION)
        val ok = downloadStorageObject(
            storagePath = validated.storagePath,
            outFile = outFile,
            expectedBytes = validated.bytes,
            sha256 = validated.sha256,
            push = ::push,
            what = "Generalidades",
            installed = installed
        ) {
            installed.acknowledge(KEY_GEN_VERSION, KEY_GEN_SHA, KEY_GEN_PATH, KEY_GEN_LAST_UPDATE_AT) {
                putLong(KEY_GEN_VERSION, validated.version)
                putString(KEY_GEN_SHA, validated.sha256)
                putString(KEY_GEN_PATH, validated.storagePath)
                putLong(KEY_GEN_LAST_UPDATE_AT, System.currentTimeMillis())
            }
        }

        if (ok) {

            push(Event.Applied("Generalidades"))
            AppLog.d(TAG, "Applied Generalidades update")
            Result(updated = true, channelUsed = channel, events = events)
        } else {
            push(Event.Error("Generalidades", "Descarga/verificación falló"))
            AppLog.w(TAG, "Generalidades update failed")
            Result(updated = false, channelUsed = channel, events = events)
        }
    }

    suspend fun loadLocalManifest(context: Context): GeneralitiesManifest? = withContext(Dispatchers.IO) {
        val file = generalitiesFile(context)
        if (!file.isFile || file.length() <= 50) return@withContext null
        runCatching { GeneralitiesJson.parse(file.readText()) }
            .getOrNull()?.takeIf { it.sections.isNotEmpty() }
    }

    fun localVersion(context: Context): Long =
        sp(context).getLong(KEY_GEN_VERSION, 0L)

    fun generalitiesFile(context: Context): File {
        val dir = File(context.filesDir, "generalities").apply { mkdirs() }
        val file = File(dir, "generalities.json")
        DownloadedFileCommit.recover(file, InstalledMetadata(sp(context), KEY_GEN_VERSION))
        return file
    }

    private fun initRemoteConfig() = Firebase.remoteConfig.apply {
        val settings = remoteConfigSettings { minimumFetchIntervalInSeconds = 60L }
        setConfigSettingsAsync(settings)

        val defaults: Map<String, Any> = mapOf(
            RC_CONTENT_OTA_ENABLED to true,
            RC_CONTENT_CHANNEL_DEFAULT to "stable"
        )
        setDefaultsAsync(defaults)
    }

    private fun sp(ctx: Context) =
        ctx.getSharedPreferences(SP_FILE, Context.MODE_PRIVATE)

    private suspend fun downloadStorageObject(
        storagePath: String,
        outFile: File,
        expectedBytes: Long?,
        sha256: String?,
        push: (Event) -> Unit,
        what: String,
        installed: InstalledMetadata,
        onCommitted: () -> Unit
    ): Boolean = try {
        val ref = Firebase.storage.reference.child(storagePath)
        ContentOtaPolicy.downloadAndCommit(
            outFile, expectedBytes, sha256,
            download = { part ->
                val task = ref.getFile(part)
                try {
                    task.await()
                } catch (error: CancellationException) {
                    task.addOnCompleteListener { part.delete() }
                    task.cancel()
                    throw error
                }
                push(Event.Verifying(what))
            },
            journal = installed,
            onCommitted = onCommitted
        )
        true
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        AppLog.w(TAG, "Content download from Storage failed", error)
        false
    }

}
