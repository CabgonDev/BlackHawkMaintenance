package com.cabgon.blackhawk.content.frequencies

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

object FrequenciesUpdateManager {

    private val updateLock = Mutex()

    private const val TAG = "FreqUpdate"

    // SharedPrefs
    private const val SP_FILE = "content_ota_prefs"
    private const val KEY_FREQ_VERSION = "freq_version"
    private const val KEY_FREQ_LAST_UPDATE_AT = "freq_last_update_at"

    // ✅ NUEVO (rollback-safe)
    private const val KEY_FREQ_SHA = "freq_sha"
    private const val KEY_FREQ_PATH = "freq_path"

    // Remote Config keys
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

        val outFile = frequenciesFile(context)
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
            push(Event.Skipped("Frecuencias OTA deshabilitado por Remote Config."))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        val spec = ContentOtaRepository.loadFrequenciesSpec(channel)
        if (spec == null) {
            push(Event.Error("Frecuencias", "No se pudo leer spec en Firestore (content_ota/channels)."))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        val sp = sp(context)
        val localVer = sp.getLong(KEY_FREQ_VERSION, 0L)
        val validated = ContentOtaPolicy.validate(
            spec,
            listOf(ContentOtaPolicy.FREQUENCIES_PREFIX)
        )
        if (validated == null) {
            push(Event.Error("Frecuencias", "Metadata OTA incompleta o ruta inválida"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }
        if (ContentOtaPolicy.isDowngrade(localVer, validated.version)) {
            push(Event.Error("Frecuencias", "La versión remota es anterior a la local"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        AppLog.d(TAG, "Checked the local frequencies version")

        val currentPath = sp.getString(KEY_FREQ_PATH, null)
        if (currentPath == validated.storagePath &&
            ContentOtaPolicy.isCurrent(outFile, localVer, validated.version, validated.bytes, validated.sha256)
        ) {
            push(Event.UpToDate("Frecuencias"))
            return@withContext Result(updated = false, channelUsed = channel, events = events)
        }

        push(Event.Downloading("Frecuencias"))
        val installed = InstalledMetadata(sp, KEY_FREQ_VERSION)
        val ok = downloadStorageObject(
            storagePath = validated.storagePath,
            outFile = outFile,
            expectedBytes = validated.bytes,
            sha256 = validated.sha256,
            push = ::push,
            what = "Frecuencias",
            installed = installed
        ) {
            installed.acknowledge(KEY_FREQ_VERSION, KEY_FREQ_SHA, KEY_FREQ_PATH, KEY_FREQ_LAST_UPDATE_AT) {
                putLong(KEY_FREQ_VERSION, validated.version)
                putString(KEY_FREQ_SHA, validated.sha256)
                putString(KEY_FREQ_PATH, validated.storagePath)
                putLong(KEY_FREQ_LAST_UPDATE_AT, System.currentTimeMillis())
            }
        }

        if (ok) {

            push(Event.Applied("Frecuencias"))
            AppLog.d(TAG, "Applied frequencies update")
            Result(updated = true, channelUsed = channel, events = events)
        } else {
            push(Event.Error("Frecuencias", "Descarga/verificación falló"))
            AppLog.w(TAG, "Frequencies update failed")
            Result(updated = false, channelUsed = channel, events = events)
        }
    }

    fun localVersion(context: Context): Long =
        sp(context).getLong(KEY_FREQ_VERSION, 0L)

    internal data class LocalCatalog(val version: Long, val manifest: FrequenciesManifest)

    internal suspend fun loadLocalCatalog(context: Context): LocalCatalog? = updateLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val file = frequenciesFile(context)
                if (!file.isFile || file.length() < 10) return@withContext null
                LocalCatalog(localVersion(context), FrequenciesJson.parse(file.readText()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w(TAG, "Unable to read the installed frequencies catalog", error)
                null
            }
        }
    }

    fun lastUpdateAtMs(context: Context): Long =
        sp(context).getLong(KEY_FREQ_LAST_UPDATE_AT, 0L)

    fun frequenciesFile(context: Context): File {
        val dir = File(context.filesDir, "frequencies").apply { mkdirs() }
        val file = File(dir, "frequencies.json")
        DownloadedFileCommit.recover(file, InstalledMetadata(sp(context), KEY_FREQ_VERSION))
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
