package com.cabgon.blackhawk.ai.update

import com.cabgon.blackhawk.content.InstalledMetadata
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.content.Context
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import com.google.firebase.storage.FileDownloadTask
import com.google.firebase.storage.OnProgressListener
import com.google.firebase.storage.storage
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

object AiUpdateManager {

    private val updateLock = Mutex()

    private const val TAG = "AiUpdateManager"

    // SharedPreferences
    private const val SP_FILE = "ai_ota_prefs"
    private const val KEY_IADS_VERSION = "rag_iads_version"
    private const val KEY_SIKORSKY_VERSION = "rag_sikorsky_version"
    private const val KEY_IADS_SHA256 = "rag_iads_sha256"
    private const val KEY_SIKORSKY_SHA256 = "rag_sikorsky_sha256"

    // Telemetría (timestamps)
    private const val KEY_LAST_UPDATE_AT_IADS = "last_update_at_iads"
    private const val KEY_LAST_UPDATE_AT_SIKORSKY = "last_update_at_sikorsky"

    // Remote Config keys
    private const val RC_OTA_ENABLED = "ota_enabled"
    private const val RC_OTA_FORCE = "ota_force"
    private const val RC_CHANNEL_DEFAULT = "ai_channel_default"

    internal fun installedVersion(context: Context, pkg: PackageManager.Pkg): Long =
        sp(context).getLong(
            if (pkg == PackageManager.Pkg.IADS) KEY_IADS_VERSION else KEY_SIKORSKY_VERSION, 0L
        )

    sealed class Event {
        data object Checking : Event()
        data class ChannelSelected(val channel: String) : Event()
        data class Downloading(
            val what: String,
            val progress01: Float = 0f,
            val bytesTransferred: Long = 0L,
            val totalBytes: Long = -1L
        ) : Event()
        data class Verifying(val what: String) : Event()
        data class Applied(val what: String) : Event()
        data class UpToDate(val what: String) : Event()
        data class Skipped(val reason: String) : Event()
        data class Error(val what: String, val message: String) : Event()
    }

    /** A validated index is missing or stale, even when the publisher omitted its size. */
    data class PendingIndex(val bytes: Long?)

    data class Result(
        val updatedIndex: Boolean,
        val forceBlocked: Boolean,
        val channelUsed: String,
        val events: List<Event>,
        val pendingIndex: PendingIndex? = null
    )

    /**
     * Estimates the bytes still required before starting OTA downloads.
     * This is used only to warn about cellular-data consumption.
     */
    suspend fun estimatePendingDownloadBytes(
        context: Context,
        pkg: PackageManager.Pkg
    ): Long? = withContext(Dispatchers.IO) {
        val rc = initRemoteConfig()
        try { rc.fetchAndActivate().await() } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return@withContext null }

        if (!rc.getBoolean(RC_OTA_ENABLED)) return@withContext 0L

        val channel = rc.getString(RC_CHANNEL_DEFAULT).trim().ifBlank { "stable" }
        val spec = AiOtaChannelRepository.loadChannelSpec(channel) ?: return@withContext null
        val artifact = when (pkg) {
            PackageManager.Pkg.IADS -> spec.indexes?.iads
            PackageManager.Pkg.SIKORSKY -> spec.indexes?.sikorsky
        } ?: return@withContext 0L
        val validated = artifact.metadata?.let {
            ContentOtaPolicy.validate(it, ContentOtaPolicy.AI_INDEX_PREFIXES)
        } ?: return@withContext null

        val outFile = cachedIndexFile(context, PackageManager.indexAssetPath(pkg))
        val prefs = sp(context)
        val localVersion = prefs.getLong(
            if (pkg == PackageManager.Pkg.IADS) KEY_IADS_VERSION else KEY_SIKORSKY_VERSION,
            0L
        )

        if (ContentOtaPolicy.isDowngrade(localVersion, validated.version)) return@withContext null
        val current = ContentOtaPolicy.isCurrent(
            outFile, localVersion, validated.version, validated.bytes, validated.sha256
        )

        // A pending index without a published size has an unknown download estimate.
        if (current) 0L else validated.bytes
    }

    suspend fun checkAndUpdateForPackage(
        context: Context,
        pkg: PackageManager.Pkg?,
        emit: ((Event) -> Unit)? = null
    ): Result = updateLock.withLock {
        updateLocked(context, pkg, emit, allowDownload = true)
    }

    /** Run the same validation as installation without starting a transfer before consent. */
    internal suspend fun checkForPackage(context: Context, pkg: PackageManager.Pkg): Result =
        updateLock.withLock {
            updateLocked(context, pkg, emit = null, allowDownload = false)
        }

    private suspend fun updateLocked(
        context: Context,
        pkg: PackageManager.Pkg?,
        emit: ((Event) -> Unit)?,
        allowDownload: Boolean
    ): Result = withContext(Dispatchers.IO) {

        val events = mutableListOf<Event>()
        fun push(e: Event) {
            if (e !is Event.Downloading) events += e
            emit?.invoke(e)
        }

        val localOutFile = pkg?.let { cachedIndexFile(context, PackageManager.indexAssetPath(it)) }
        localOutFile?.let { file ->
            DownloadedFileCommit.cleanupOrphans(context.filesDir, namePrefix = "${file.name}.")
        }

        push(Event.Checking)

        // 1) Remote Config (flags + canal)
        val rc = initRemoteConfig()
        try { rc.fetchAndActivate().await() } catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLog.w(TAG, "Remote Config fetch failed", e) }
        currentCoroutineContext().ensureActive()

        val otaEnabled = rc.getBoolean(RC_OTA_ENABLED)
        val force = rc.getBoolean(RC_OTA_FORCE)
        val channel = rc.getString(RC_CHANNEL_DEFAULT).trim().ifBlank { "stable" }
        push(Event.ChannelSelected(channel))
        AppLog.d(TAG, "Loaded content options from Remote Config")

        if (!otaEnabled) {
            push(Event.Skipped("OTA deshabilitado por Remote Config."))
            return@withContext Result(
                updatedIndex = false,
                forceBlocked = false,
                channelUsed = channel,
                events = events
            )
        }

        // 2) Firestore channels (source of truth)
        val spec = AiOtaChannelRepository.loadChannelSpec(channel)
        if (spec == null) {
            push(Event.Error("OTA", "No se pudo leer el canal '$channel' en Firestore (ai_ota/channels)."))
            return@withContext Result(
                updatedIndex = false,
                forceBlocked = force,
                channelUsed = channel,
                events = events
            )
        }

        AppLog.d(TAG, "Loaded cloud content channel")

        // Informativo
        spec.minAppVersionCode?.let { minVc ->
            AppLog.d(TAG, "Loaded minimum app version for content channel")
        }

        var updatedIndex = false
        var forceBlocked = false

        val sp = sp(context)

        // 3) ÍNDICE RAG usado por Consultas IA.
        if (pkg == null) {
            push(Event.Skipped("Paquete no definido; se omite actualización del índice RAG."))
        } else {
            val artifact = when (pkg) {
                PackageManager.Pkg.IADS -> spec.indexes?.iads
                PackageManager.Pkg.SIKORSKY -> spec.indexes?.sikorsky
            }

            if (artifact == null) {
                push(Event.Skipped("Índice RAG (${pkg.name}) no configurado en Firestore para canal '$channel'."))
            } else {
                val localKey = if (pkg == PackageManager.Pkg.IADS) KEY_IADS_VERSION else KEY_SIKORSKY_VERSION
                val localShaKey = if (pkg == PackageManager.Pkg.IADS) KEY_IADS_SHA256 else KEY_SIKORSKY_SHA256
                val lastKey = if (pkg == PackageManager.Pkg.IADS) KEY_LAST_UPDATE_AT_IADS else KEY_LAST_UPDATE_AT_SIKORSKY

                val localVer = sp.getLong(localKey, 0L)
                val outFile = checkNotNull(localOutFile)
                val validated = artifact.metadata?.let {
                    ContentOtaPolicy.validate(it, ContentOtaPolicy.AI_INDEX_PREFIXES)
                }
                val upToDate = validated?.let {
                    !ContentOtaPolicy.isDowngrade(localVer, it.version) &&
                        ContentOtaPolicy.isCurrent(outFile, localVer, it.version, it.bytes, it.sha256)
                } == true

                AppLog.d(TAG, "Checked the local search index version")

                if (validated == null) {
                    push(Event.Error("Índice RAG (${pkg.name})", "Metadata OTA incompleta o ruta inválida"))
                    if (force) forceBlocked = true
                } else if (ContentOtaPolicy.isDowngrade(localVer, validated.version)) {
                    push(Event.Error("Índice RAG (${pkg.name})", "La versión remota es anterior a la local"))
                    if (force) forceBlocked = true
                } else if (upToDate) {
                    AppLog.d(TAG, "Skipping current search index")
                    push(Event.UpToDate("Índice RAG (${pkg.name})"))
                } else if (!allowDownload) {
                    return@withContext Result(
                        updatedIndex = false,
                        forceBlocked = false,
                        channelUsed = channel,
                        events = events,
                        pendingIndex = PendingIndex(validated.bytes)
                    )
                } else {
                    AppLog.d(TAG, "The search index needs to be downloaded")
                    push(Event.Downloading("Índice RAG (${pkg.name})"))
                    val installed = InstalledMetadata(sp, localKey)
                    val ok = downloadStorageObject(
                        storagePath = validated.storagePath,
                        outFile = outFile,
                        expectedBytes = validated.bytes,
                        sha256 = validated.sha256,
                        push = ::push,
                        what = "Índice RAG (${pkg.name})",
                        installed = installed
                    ) {
                        installed.acknowledge(localKey, localShaKey, lastKey) {
                            putLong(localKey, validated.version)
                            putString(localShaKey, validated.sha256)
                            putLong(lastKey, System.currentTimeMillis())
                        }
                    }

                    if (ok) {

                        updatedIndex = true
                        push(Event.Applied("Índice RAG (${pkg.name})"))
                        AppLog.d(TAG, "Applied the search index")
                    } else {
                        push(Event.Error("Índice RAG (${pkg.name})", "Descarga/verificación falló"))
                        AppLog.w(TAG, "Search index update failed")
                        if (force) forceBlocked = true
                    }
                }
            }
        }

        Result(
            updatedIndex = updatedIndex,
            forceBlocked = forceBlocked,
            channelUsed = channel,
            events = events
        )
    }

    private fun initRemoteConfig(): FirebaseRemoteConfig {
        val rc = Firebase.remoteConfig
        val settings = remoteConfigSettings { minimumFetchIntervalInSeconds = 60L }
        rc.setConfigSettingsAsync(settings)

        val defaults: Map<String, Any> = mapOf(
            RC_OTA_ENABLED to true,
            RC_OTA_FORCE to false,
            RC_CHANNEL_DEFAULT to "stable"
        )
        rc.setDefaultsAsync(defaults)

        return rc
    }

    private fun sp(ctx: Context) =
        ctx.getSharedPreferences(SP_FILE, Context.MODE_PRIVATE)

    internal fun cachedIndexFile(ctx: Context, indexAssetPath: String): File {
        val fileName = indexAssetPath.substringAfterLast("/")
        val versionKey = when (fileName) {
            PackageManager.indexAssetPath(PackageManager.Pkg.IADS).substringAfterLast("/") -> KEY_IADS_VERSION
            PackageManager.indexAssetPath(PackageManager.Pkg.SIKORSKY).substringAfterLast("/") -> KEY_SIKORSKY_VERSION
            else -> null
        }
        val file = File(ctx.filesDir, fileName)
        val journal = versionKey?.let { InstalledMetadata(sp(ctx), it) }
        DownloadedFileCommit.recover(file, journal)
        return file
    }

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
                ref.getFile(part).awaitWithProgress(onCanceled = { part.delete() }) { transferred, total ->
                    val fraction = if (total > 0) (transferred.toFloat() / total).coerceIn(0f, 1f) else 0f
                    push(Event.Downloading(what, fraction, transferred, total))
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

private suspend fun FileDownloadTask.awaitWithProgress(
    onCanceled: () -> Unit = {},
    onProgress: (transferred: Long, total: Long) -> Unit
): FileDownloadTask.TaskSnapshot =
    suspendCancellableCoroutine { cont ->
        val progress = OnProgressListener<FileDownloadTask.TaskSnapshot> { snapshot ->
            if (cont.isActive) onProgress(snapshot.bytesTransferred, snapshot.totalByteCount)
        }
        addOnProgressListener(progress)
        addOnSuccessListener { snapshot ->
            removeOnProgressListener(progress)
            if (cont.isActive) cont.resume(snapshot)
        }
        addOnFailureListener { error ->
            removeOnProgressListener(progress)
            if (cont.isActive) cont.resumeWithException(error)
        }
        addOnCanceledListener {
            removeOnProgressListener(progress)
            onCanceled()
            if (cont.isActive) cont.cancel(CancellationException("Descarga cancelada"))
        }

        cont.invokeOnCancellation {
            try {
                removeOnProgressListener(progress)
            } catch (_: Exception) {
            }
            try {
                cancel()
            } catch (_: Exception) {
            }
        }
    }
