package com.cabgon.blackhawk.manuals.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.content.releases.ContentReleaseStore
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.ManualCache
import com.google.firebase.storage.FileDownloadTask
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.OnProgressListener
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageReference
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

object ManualUpdateManager {

    private const val TAG = "MANUAL_UPDATE"
    private const val PREFS_MANIFEST = "manual_manifest_prefs"
    private const val METADATA_TIMEOUT_MS = 60_000L
    private val updateLock = Mutex()

    sealed class Event {
        data object Checking : Event()
        data class Downloading(
            val what: String,
            val progress01: Float,
            val itemIndex: Int = 1,
            val itemCount: Int = 1,
            val bytesTransferred: Long = 0L,
            val totalBytes: Long = -1L
        ) : Event()
        data class UpToDate(val what: String, val itemIndex: Int = 1, val itemCount: Int = 1) : Event()
        data class Applied(val what: String, val itemIndex: Int = 1, val itemCount: Int = 1) : Event()
        data class Error(val what: String, val message: String) : Event()
        data class Info(val message: String) : Event()
    }

    data class Result(
        val forceBlocked: Boolean,
        val downloadedCount: Int,
        val checkedCount: Int,
        val hasErrors: Boolean = false
    )

    suspend fun estimatePendingDownloadBytes(context: Context, pkg: Pkg): Long? = try {
        inspect(context, pkg, commitIfCurrent = false)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    /** Zero means verified, null means a confirmed missing file with no reliable total.
     *  Verification errors propagate so they cannot authorize entry or a download. */
    internal suspend fun verifyForStartup(context: Context, pkg: Pkg): Long? =
        inspect(context, pkg, commitIfCurrent = true)

    private suspend fun inspect(context: Context, pkg: Pkg, commitIfCurrent: Boolean): Long? =
        withContext(Dispatchers.IO) {
            updateLock.withLock {
                if (ContentReleaseStore(context.filesDir).active(pkg) != null) return@withLock 0L
                check(hasInternet(context)) { "Sin conexión para verificar los manuales" }
                if (commitIfCurrent) {
                    ManualCache.cleanupOrphanParts(context)
                    ManualCatalogStore.cleanupOrphanParts(context, pkg)
                }
                val storage = FirebaseStorage.getInstance().reference
                // Bound remote requests individually. Hashing a large local library may
                // take longer than the network timeout even when every file is valid.
                val manifest = withTimeout(METADATA_TIMEOUT_MS) { loadRemoteManifest(context, pkg, storage) }
                inspectCatalog(context, pkg, manifest, commitIfCurrent) { manual ->
                    val ref = manualReference(storage, manual.storagePath ?: manual.remotePath, pkg)
                    withTimeout(METADATA_TIMEOUT_MS) { expectedIntegrity(ref, manual) }
                }
            }
        }

    internal suspend fun inspectCatalog(
        context: Context,
        pkg: Pkg,
        manifest: ManualCatalogStore.ManifestCatalog?,
        commitIfCurrent: Boolean,
        integrityFor: suspend (ManualMeta) -> ManualCache.Integrity
    ): Long? {
        val catalog = updateCatalog(context, pkg, manifest)
        var pending = 0L
        for (manual in catalog.manuals) {
            currentCoroutineContext().ensureActive()
            val integrity = integrityFor(manual)
            val local = ManualCache.getLocalIfExists(context, manual.id, manual.localRelativePath)
            if (local != null && integrity.matches(local)) continue
            val bytes = integrity.bytes ?: return null
            if (bytes > Long.MAX_VALUE - pending) return null
            pending += bytes
        }
        if (commitIfCurrent && pending == 0L && catalog.toSave != null) {
            // A metadata-only update must still publish the catalog used by the viewer.
            currentCoroutineContext().ensureActive()
            ManualCatalogStore.saveCatalog(context, pkg, catalog.toSave)
        }
        return pending
    }

    suspend fun checkAndUpdateForPackage(
        context: Context,
        pkg: Pkg,
        emit: (Event) -> Unit = {}
    ): Result = withContext(Dispatchers.IO) {
        ContentReleaseStore(context.filesDir).active(pkg)?.let { release ->
            release.catalog.manuals.forEachIndexed { index, manual ->
                emit(Event.UpToDate(manual.title, index + 1, release.catalog.manuals.size))
            }
            return@withContext Result(
                forceBlocked = false,
                downloadedCount = 0,
                checkedCount = release.catalog.manuals.size,
                hasErrors = false
            )
        }
        if (!hasInternet(context)) {
            return@withContext Result(forceBlocked = false, downloadedCount = 0, checkedCount = 0, hasErrors = true)
        }
        updateLock.withLock {
            try {
                ManualCache.cleanupOrphanParts(context)
                ManualCatalogStore.cleanupOrphanParts(context, pkg)
                val storage = FirebaseStorage.getInstance().reference
                emit(Event.Checking)
                val manifest = loadRemoteManifest(context, pkg, storage)
                val catalog = updateCatalog(context, pkg, manifest)
                val result = updateManuals(context, pkg, storage, catalog.manuals, emit)
                if (!result.hasErrors && catalog.toSave != null) {
                    currentCoroutineContext().ensureActive()
                    try {
                        ManualCatalogStore.saveCatalog(context, pkg, catalog.toSave)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        reportManifestError(error, emit)
                        return@withLock result.copy(hasErrors = true)
                    }
                }
                result
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportManifestError(error, emit)
                Result(forceBlocked = false, downloadedCount = 0, checkedCount = 0, hasErrors = true)
            }
        }
    }

    private suspend fun loadRemoteManifest(
        context: Context,
        pkg: Pkg,
        storage: StorageReference
    ): ManualCatalogStore.ManifestCatalog? {
        val ref = storage.child(ManualCatalogStore.remoteManifestPath(pkg))
        val metadata = try {
            ref.metadata.await()
        } catch (error: StorageException) {
            if (error.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) return null
            throw error
        }
        val integrity = ManualCache.integrityFrom(
            metadata.sizeBytes.takeIf { it > 0L },
            metadata.getCustomMetadata("sha256")
        )
        val limit = ManualCatalogStore.maxManifestBytes(pkg)
        val maxBytes = integrity.bytes ?: limit
        require(maxBytes <= limit) { "El manifiesto de manuales excede el tamaño permitido" }
        val bytes = ref.getBytes(maxBytes).await()
        if (bytes.isEmpty() ||
            (integrity.bytes != null && bytes.size.toLong() != integrity.bytes) ||
            (integrity.sha256 != null && sha256(bytes) != integrity.sha256)
        ) {
            throw IOException("El manifiesto de manuales no coincide con su tamaño o SHA-256")
        }
        val manifest = ManualCatalogStore.parseManifest(bytes, pkg)
        val catalogVersion = ManualCatalogStore.loadCatalog(context, pkg)?.version ?: -1L
        if (pkg == Pkg.IADS) {
            val bundledVersion = requireNotNull(ManualCatalogStore.loadBundledCatalog(context, pkg)).version
            // A newer APK remains usable while its dedicated OTA endpoint catches up.
            if (manifest.version < bundledVersion) return null
            require(manifest.version >= catalogVersion) {
                "La versión del manifiesto de manuales es anterior a la instalada"
            }
            return manifest
        }
        val legacyVersion = context.getSharedPreferences(PREFS_MANIFEST, Context.MODE_PRIVATE)
            .getLong("manifest_version_${pkg.name}", -1L)
        require(manifest.version >= maxOf(catalogVersion, legacyVersion)) {
            "La versión del manifiesto de manuales es anterior a la instalada"
        }
        return manifest
    }

    private class UpdateCatalog(
        val manuals: List<ManualMeta>,
        val toSave: ManualCatalogStore.ManifestCatalog?
    )

    private fun updateCatalog(
        context: Context,
        pkg: Pkg,
        manifest: ManualCatalogStore.ManifestCatalog?
    ): UpdateCatalog {
        val effective = ManualCatalogStore.resolveCatalog(context, pkg, manifest)
        val manuals = effective?.manuals ?: PackageManager.manuals(pkg)
        check(manuals.isNotEmpty()) { "El catálogo de manuales está vacío" }
        return UpdateCatalog(manuals, if (pkg == Pkg.IADS) effective else manifest)
    }

    internal fun manualsForUpdate(
        context: Context,
        pkg: Pkg,
        manifest: ManualCatalogStore.ManifestCatalog?
    ): List<ManualMeta> = updateCatalog(context, pkg, manifest).manuals

    private suspend fun updateManuals(
        context: Context,
        pkg: Pkg,
        storage: StorageReference,
        manuals: List<ManualMeta>,
        emit: (Event) -> Unit
    ): Result {
        var downloaded = 0
        var hasErrors = false
        for ((index, manual) in manuals.withIndex()) {
            currentCoroutineContext().ensureActive()
            val itemIndex = index + 1
            try {
                emit(Event.Checking)
                val ref = manualReference(storage, manual.storagePath ?: manual.remotePath, pkg)
                val integrity = expectedIntegrity(ref, manual)
                val local = ManualCache.getLocalIfExists(context, manual.id, manual.localRelativePath)
                if (local != null && integrity.matches(local)) {
                    emit(Event.UpToDate(manual.title, itemIndex, manuals.size))
                    continue
                }
                val destination = ManualCache.localFileFor(context, manual.id, manual.localRelativePath)
                emit(progress(manual.title, 0L, integrity.bytes ?: -1L, itemIndex, manuals.size))
                downloadManual(ref, destination, integrity) { transferred, total ->
                    emit(progress(manual.title, transferred, total, itemIndex, manuals.size))
                }
                downloaded++
                emit(Event.Applied(manual.title, itemIndex, manuals.size))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                hasErrors = true
                AppLog.e(TAG, "Manual download failed", error)
                emit(Event.Error(manual.title, error.localizedMessage ?: error.toString()))
            }
        }
        return Result(forceBlocked = false, downloadedCount = downloaded, checkedCount = manuals.size, hasErrors = hasErrors)
    }

    suspend fun ensureManualCached(
        context: Context,
        manualId: String,
        remotePath: String,
        localRelativePath: String,
        titleForUi: String? = null,
        emit: (Event) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val callerJob = currentCoroutineContext()[Job]
        val mainHandler = Handler(Looper.getMainLooper())
        fun emitOnMain(event: Event) {
            mainHandler.post { if (callerJob?.isActive != false) emit(event) }
        }

        updateLock.withLock {
            ManualCache.cleanupOrphanParts(context)
            val pkg = ManualCatalogStore.packageFor(remotePath)
            ManualCatalogStore.cleanupOrphanParts(context, pkg)
            val manual = ManualCatalogStore.resolveManual(context, pkg, remotePath)
            val resolvedId = manual?.id ?: manualId
            val resolvedPath = manual?.localRelativePath ?: localRelativePath
            val local = ManualCache.getVerifiedLocalIfExists(
                context, resolvedId, resolvedPath, manual?.bytes, manual?.sha256
            )
            if (local != null) return@withLock local
            check(hasInternet(context)) { "Sin internet y el manual no está en caché o no coincide con su integridad." }

            val storage = FirebaseStorage.getInstance().reference
            val ref = manualReference(storage, manual?.storagePath ?: remotePath, pkg)
            val destination = ManualCache.localFileFor(context, resolvedId, resolvedPath)
            val title = titleForUi ?: manualId
            emitOnMain(Event.Checking)
            val integrity = expectedIntegrity(ref, manual)
            downloadManual(ref, destination, integrity) { transferred, total ->
                emitOnMain(progress(title, transferred, total))
            }
            emitOnMain(Event.Applied(title))
            destination
        }
    }

    private fun manualReference(storage: StorageReference, path: String, pkg: Pkg): StorageReference {
        require(ManualCatalogStore.packageFor(path) == pkg) { "La ruta del manual pertenece a otro paquete" }
        return storage.child(path)
    }

    private suspend fun expectedIntegrity(ref: StorageReference, manual: ManualMeta?): ManualCache.Integrity {
        if (manual?.bytes != null && manual.sha256 != null) {
            return ManualCache.integrityFrom(manual.bytes, manual.sha256)
        }
        val metadata = ref.metadata.await()
        return ManualCache.integrityFrom(
            manual?.bytes ?: metadata.sizeBytes.takeIf { it > 0L },
            manual?.sha256 ?: metadata.getCustomMetadata("sha256")
        )
    }

    private suspend fun downloadManual(
        ref: StorageReference,
        destination: File,
        integrity: ManualCache.Integrity,
        onProgress: (Long, Long) -> Unit
    ) {
        ManualCache.downloadVerified(destination, integrity) { part ->
            ref.getFile(part).awaitWithProgress(onCanceled = { part.delete() }, onProgress = onProgress)
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun progress(
        title: String,
        transferred: Long,
        total: Long,
        index: Int = 1,
        count: Int = 1
    ): Event.Downloading {
        val fraction = if (total > 0L) (transferred.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
        return Event.Downloading(title, fraction, index, count, transferred, total)
    }

    private fun reportManifestError(error: Exception, emit: (Event) -> Unit) {
        AppLog.e(TAG, "Manual manifest update failed", error)
        emit(Event.Error("Catálogo de manuales", error.localizedMessage ?: error.toString()))
    }

    private fun hasInternet(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            true
        }
    }
}

private suspend fun FileDownloadTask.awaitWithProgress(
    onCanceled: () -> Unit,
    onProgress: (transferred: Long, total: Long) -> Unit
): FileDownloadTask.TaskSnapshot = suspendCancellableCoroutine { cont ->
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
