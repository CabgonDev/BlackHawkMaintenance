package com.cabgon.blackhawk.content.releases

import android.content.Context
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.util.concurrent.atomic.AtomicBoolean
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.cabgon.blackhawk.util.ManualCache
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.google.firebase.Firebase
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import com.google.firebase.storage.FileDownloadTask
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.OnProgressListener
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ContentReleaseSource {
    suspend fun pointer(pkg: Pkg): ReleasePointer?
    suspend fun download(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit)

    /**
     * Metadata is small and is needed to calculate the real pending transfer
     * before asking for consent. Implementations may allow this read on mobile
     * data while keeping artifact downloads gated by the user's approval.
     */
    suspend fun downloadMetadata(
        storagePath: String,
        destination: File,
        onProgress: (Long, Long) -> Unit
    ) = download(storagePath, destination, onProgress)
}

/** Downloads and validates one immutable release before atomically changing its local pointer. */
object ContentReleaseUpdater {
    private val installLock = Mutex()
    class Offer internal constructor(
        val pkg: Pkg, val pointer: ReleasePointer, val current: InstalledRelease?,
        internal val source: ContentReleaseSource, internal val appVersionCode: Long,
        internal val identity: ReleaseIdentity?
    ) {
        fun approveCellularDownloads() { (source as? FirebaseSource)?.approveCellularDownloads() }
        val downloadBytes: Long = if (current != null && current.version == pointer.version &&
            current.releaseId.endsWith("-${pointer.sha256.lowercase()}")) 0L else pointer.downloadBytes
    }
    class Plan internal constructor(
        val pkg: Pkg, val pointer: ReleasePointer, val release: ContentReleaseDescriptor,
        val catalog: ManualCatalogStore.ManifestCatalog, val pendingBytes: Long,
        internal val pendingFiles: Map<String, Long>,
        internal val manifestBytes: ByteArray, internal val catalogBytes: ByteArray,
        internal val source: ContentReleaseSource, internal val current: InstalledRelease?,
        internal val appVersionCode: Long, internal val identity: ReleaseIdentity?
    ) { val version: Long get() = release.version }

    suspend fun offer(context: Context, pkg: Pkg): Offer? = offer(context, pkg, FirebaseSource(context.applicationContext), appVersion(context))

    suspend fun offer(context: Context, pkg: Pkg, source: ContentReleaseSource, appVersionCode: Long = appVersion(context)): Offer? = withContext(Dispatchers.IO) {
        require(appVersionCode > 0)
        val store = ContentReleaseStore(context.filesDir)
        val identity = store.activeIdentity(pkg)
        val current = healthyActive(store, pkg, appVersionCode)
        val pointer = source.pointer(pkg) ?: return@withContext null
        require(pointer.version > 0 && pointer.bytes > 0)
        require(pointer.downloadBytes >= pointer.bytes) { "El tamaño total publicado del release es inválido" }
        if (identity != null) {
            require(pointer.version >= identity.version) { "El release remoto es anterior al instalado" }
            require(pointer.version != identity.version || identity.manifestSha256.equals(pointer.sha256, true)) {
                "No se permite reemplazar contenido con la misma versión"
            }
        }
        Offer(pkg, pointer, current, source, appVersionCode, identity)
    }

    suspend fun prepare(context: Context, pkg: Pkg): Plan? {
        val offer = offer(context, pkg) ?: return null
        return prepare(context, offer)
    }

    suspend fun prepare(context: Context, pkg: Pkg, source: ContentReleaseSource, appVersionCode: Long = appVersion(context)): Plan? {
        val offer = offer(context, pkg, source, appVersionCode) ?: return null
        return prepare(context, offer)
    }

    suspend fun prepare(context: Context, offer: Offer): Plan? = withContext(Dispatchers.IO) {
        require(offer.downloadBytes > 0L) { "El paquete ya tiene este release activo" }
        val pkg = offer.pkg; val pointer = offer.pointer; val source = offer.source; val appVersionCode = offer.appVersionCode
        val store = ContentReleaseStore(context.filesDir)
        val identity = store.activeIdentity(pkg)
        val current = healthyActive(store, pkg, appVersionCode)
        require(identity == offer.identity) { "El contenido local cambió desde que se ofreció la actualización" }
        val remoteManifest = downloadSmall(context, source, pointer.storagePath, pointer.bytes, pointer.sha256)
        val descriptor = ContentReleasePolicy.parseManifest(remoteManifest, pointer, pkg, appVersionCode)
        require(descriptor.version == pointer.version)
        val metadataAndIndexes = listOf(pointer.bytes, descriptor.catalog.bytes,
            descriptor.queryIndex.bytes, descriptor.partsIndex.bytes)
            .fold(0L) { total, count -> Math.addExact(total, count) }
        require(metadataAndIndexes <= pointer.downloadBytes) { "El manifiesto excede el tamaño autorizado del release" }
        val catalogBytes = downloadSmall(context, source, descriptor.catalog.storagePath, descriptor.catalog.bytes, descriptor.catalog.sha256)
        val catalog = ContentReleasePolicy.parseCatalog(catalogBytes, descriptor, pkg)
        val expectedObjects = linkedMapOf(pointer.storagePath to pointer.bytes,
            descriptor.catalog.storagePath to descriptor.catalog.bytes,
            descriptor.queryIndex.storagePath to descriptor.queryIndex.bytes,
            descriptor.partsIndex.storagePath to descriptor.partsIndex.bytes)
        catalog.manuals.forEach { expectedObjects[requireNotNull(it.storagePath)] = requireNotNull(it.bytes) }
        val actualBytes = expectedObjects.values.fold(0L) { total, count -> Math.addExact(total, count) }
        require(actualBytes <= pointer.downloadBytes) { "El contenido excede el tamaño autorizado del release" }
        val localRelease = releaseDirectory(context, pkg, descriptor, pointer.sha256)
        val pendingFiles = linkedMapOf<String, Long>()
        fun track(path: String, file: File, bytes: Long, hash: String) { if (!isVerifiedFile(file, bytes, hash)) pendingFiles[path] = bytes }
        track(descriptor.queryIndex.storagePath, File(localRelease, "query.db"), descriptor.queryIndex.bytes, descriptor.queryIndex.sha256)
        track(descriptor.partsIndex.storagePath, File(localRelease, "parts.db"), descriptor.partsIndex.bytes, descriptor.partsIndex.sha256)
        catalog.manuals.forEach { manual ->
            val file = safeManualFile(context, manual.localRelativePath)
            val path = requireNotNull(manual.storagePath)
            if (!isVerifiedCachedPdf(context, file, manual.sha256.orEmpty(), manual.bytes ?: -1, manual.pages ?: 0))
                pendingFiles[path] = requireNotNull(manual.bytes)
        }
        val pending = pendingFiles.values.fold(0L) { total, bytes -> Math.addExact(total, bytes) }
        Plan(pkg, pointer, descriptor, catalog, pending, pendingFiles, remoteManifest, catalogBytes, source, current, appVersionCode, identity)
    }

    suspend fun install(context: Context, plan: Plan, onProgress: (String, Long, Long) -> Unit = { _, _, _ -> }): InstalledRelease = installLock.withLock { withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val releaseStore = ContentReleaseStore(context.filesDir)
        val identity = releaseStore.activeIdentity(plan.pkg)
        val installed = healthyActive(releaseStore, plan.pkg, plan.appVersionCode)
        require(identity == plan.identity) { "El plan OTA quedó obsoleto" }
        require(identity == null || identity.version <= plan.version) { "El plan OTA quedó obsoleto" }
        require(identity == null || identity.version != plan.version || identity.manifestSha256.equals(plan.pointer.sha256, true)) { "La versión OTA ya existe con otro contenido" }
        if (plan.pendingBytes == 0L && installed != null && installed.version == plan.version) return@withContext installed
        val releaseId = "${plan.version}-${plan.pointer.sha256.lowercase()}"
        val directory = releaseDirectory(context, plan.pkg, plan.release, plan.pointer.sha256)
        val complete = File(directory, "complete.json")
        if (complete.exists()) {
            val existing = try { releaseStore.release(plan.pkg, releaseId, plan.appVersionCode) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            if (existing != null) { ContentReleaseStore(context.filesDir).publish(plan.pkg, releaseId, plan.pointer.sha256); return@withContext requireNotNull(ContentReleaseStore(context.filesDir).active(plan.pkg, plan.appVersionCode)) }
            complete.delete()
        }
        directory.mkdirs()
        DownloadedFileCommit.cleanupOrphans(directory, removeBackups = false)
        var completedBytes = 0L
        val completedFiles = mutableSetOf<String>()
        fun report(path: String, title: String, transferred: Long) {
            val weight = plan.pendingFiles[path] ?: return
            onProgress(title, (completedBytes + transferred.coerceIn(0L, weight)).coerceAtMost(plan.pendingBytes), plan.pendingBytes)
        }
        fun complete(path: String, title: String) {
            val weight = plan.pendingFiles[path] ?: return
            if (completedFiles.add(path)) {
                completedBytes = Math.addExact(completedBytes, weight)
                onProgress(title, completedBytes.coerceAtMost(plan.pendingBytes), plan.pendingBytes)
            }
        }
        writeArtifact(plan.source, plan.release.queryIndex, File(directory, "query.db"), "Índice de consultas",
            plan.release.queryIndex.storagePath in plan.pendingFiles,
            { transferred -> report(plan.release.queryIndex.storagePath, "Índice de consultas", transferred) }, ::complete)
        writeArtifact(plan.source, plan.release.partsIndex, File(directory, "parts.db"), "Índice de números de parte",
            plan.release.partsIndex.storagePath in plan.pendingFiles,
            { transferred -> report(plan.release.partsIndex.storagePath, "Índice de números de parte", transferred) }, ::complete)
        val manifestFile = File(directory, "release.json")
        writeVerifiedBytes(manifestFile, plan.manifestBytes, plan.pointer.sha256)
        writeVerifiedBytes(File(directory, "catalog.json"), plan.catalogBytes, plan.release.catalog.sha256)
        for (manual in plan.catalog.manuals) {
            currentCoroutineContext().ensureActive()
            val target = safeManualFile(context, manual.localRelativePath)
            if (isVerifiedCachedPdf(context, target, manual.sha256.orEmpty(), manual.bytes ?: -1, manual.pages ?: 0)) {
                complete(requireNotNull(manual.storagePath), manual.title)
                continue
            }
            val parent = requireNotNull(target.parentFile); parent.mkdirs()
            val part = File.createTempFile(target.name + ".", ".part", parent)
            try {
                val storagePath = requireNotNull(manual.storagePath)
                if (storagePath !in plan.pendingFiles) throw IOException("El plan cambió; vuelve a comprobar la actualización")
                plan.source.download(storagePath, part) { transferred, _ -> report(storagePath, manual.title, transferred) }
                verifyDownloaded(part, manual.bytes ?: -1, manual.sha256.orEmpty())
                validatePdf(part, manual.pages ?: 0)
                currentCoroutineContext().ensureActive()
                DownloadedFileCommit.commit(part, target)
                writePdfStamp(context, target, manual.sha256.orEmpty(), manual.bytes ?: -1, manual.pages ?: 0)
                complete(storagePath, manual.title)
            } finally { part.delete() }
        }
        // Verify downloaded artifacts and cross-references before the one release pointer is published.
        val store = ContentReleaseStore(context.filesDir)
        store.validateStaged(plan.pkg, releaseId, plan.pointer.sha256, plan.release, plan.catalog, plan.appVersionCode)
        currentCoroutineContext().ensureActive()
        store.publish(plan.pkg, releaseId, plan.pointer.sha256)
        requireNotNull(store.active(plan.pkg, plan.appVersionCode))
    } }

    private suspend fun writeArtifact(source: ContentReleaseSource, artifact: ReleaseArtifact, target: File, title: String, includedInPlan: Boolean, report: (Long) -> Unit, complete: (String, String) -> Unit) {
        if (isVerifiedFile(target, artifact.bytes, artifact.sha256)) { complete(artifact.storagePath, title); return }
        if (!includedInPlan) throw IOException("El artefacto cambió desde el preflight; vuelve a comprobar la actualización")
        target.parentFile?.mkdirs()
        val part = File.createTempFile(target.name + ".", ".part", target.parentFile)
        try {
            source.download(artifact.storagePath, part) { transferred, _ -> report(transferred) }
            verifyDownloaded(part, artifact.bytes, artifact.sha256)
            currentCoroutineContext().ensureActive()
            DownloadedFileCommit.commit(part, target)
            complete(artifact.storagePath, title)
        } finally { part.delete() }
    }

    private suspend fun downloadSmall(context: Context, source: ContentReleaseSource, path: String, bytes: Long, hash: String): ByteArray {
        require(bytes in 1..(8L * 1024 * 1024)) { "Manifiesto o catálogo excede el límite" }
        val temp = File.createTempFile("release-meta-", ".part", context.cacheDir)
        return try {
            source.downloadMetadata(path, temp) { _, _ -> }
            verifyDownloaded(temp, bytes, hash)
            temp.readBytes()
        } finally { temp.delete() }
    }

    private fun releaseDirectory(context: Context, pkg: Pkg, release: ContentReleaseDescriptor, hash: String): File =
        File(File(context.filesDir, "content_releases/${ContentReleasePolicy.folder(pkg)}"), "${release.version}-${hash.lowercase()}")

    private fun safeManualFile(context: Context, relative: String?): File {
        val base = File(context.filesDir, "manual_cache").canonicalFile
        val path = requireNotNull(relative); ManualCache.validateRelativePath(path)
        val file = File(base, path).canonicalFile; require(file.path.startsWith(base.path + File.separator)); return file
    }

    private fun isVerifiedFile(file: File, bytes: Long, hash: String): Boolean =
        file.isFile && bytes > 0 && file.length() == bytes && runCatching { ContentOtaPolicy.sha256(file).equals(hash, true) }.getOrDefault(false)

    internal fun isVerifiedCachedPdf(context: Context, file: File, sha: String, bytes: Long, pages: Int): Boolean {
        if (!file.isFile || file.length() != bytes || bytes <= 0 || pages <= 0) return false
        val stamp = File(context.filesDir, "manual_cache/.verified/${sha.lowercase()}.stamp")
        val expected = "$bytes:${file.contentReleaseFingerprint()}:$pages"
        if (stamp.isFile && stamp.readText() == expected) return true
        if (!ContentReleasePolicy.sha256(file).equals(sha, true)) return false
        validatePdf(file, pages); writePdfStamp(context, file, sha, bytes, pages); return true
    }

    private fun writePdfStamp(context: Context, file: File, sha: String, bytes: Long, pages: Int) {
        val stamp = File(context.filesDir, "manual_cache/.verified/${sha.lowercase()}.stamp")
        stamp.parentFile?.mkdirs(); stamp.writeText("$bytes:${file.contentReleaseFingerprint()}:$pages")
    }

    private fun verifyDownloaded(file: File, bytes: Long, hash: String) {
        if (!isVerifiedFile(file, bytes, hash)) throw IOException("Archivo descargado no coincide con tamaño/SHA-256")
    }

    private fun writeVerifiedBytes(file: File, bytes: ByteArray, hash: String) {
        if (!ContentReleasePolicy.sha256(bytes).equals(hash, true)) throw IOException("Manifiesto local alterado")
        file.parentFile?.mkdirs()
        val part = File.createTempFile(file.name + ".", ".part", file.parentFile)
        try { part.writeBytes(bytes); DownloadedFileCommit.commit(part, file) } finally { part.delete() }
    }

    private fun validatePdf(file: File, expectedPages: Int) {
        if (expectedPages <= 0) throw IOException("El catálogo debe declarar páginas físicas")
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            PdfRenderer(descriptor).use { if (it.pageCount != expectedPages) throw IOException("Páginas PDF no coinciden con el catálogo") }
        } finally { descriptor.close() }
    }

    private fun appVersion(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return info.longVersionCode
    }

    private fun healthyActive(store: ContentReleaseStore, pkg: Pkg, appVersionCode: Long): InstalledRelease? =
        try { store.active(pkg, appVersionCode) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }

    private class FirebaseSource(private val context: Context) : ContentReleaseSource {
        @Volatile private var cellularApproved = false
        fun approveCellularDownloads() { cellularApproved = true }
        private fun cellularUnapproved(): Boolean {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val active = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(active) ?: return false
            return !cellularApproved && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }
        override suspend fun pointer(pkg: Pkg): ReleasePointer? {
            val rc = Firebase.remoteConfig
            rc.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = 60L })
            rc.setDefaultsAsync(mapOf("ota_enabled" to true, "ai_channel_default" to "stable"))
            try { rc.fetchAndActivate().await() } catch (cancelled: CancellationException) { throw cancelled }
            if (!rc.getBoolean("ota_enabled")) return null
            val channel = rc.getString("ai_channel_default").trim().ifBlank { "stable" }
            val snapshot = FirebaseFirestore.getInstance().collection("ai_ota").document("channels").get(Source.SERVER).await()
            val channelMap = snapshot.get(channel) as? Map<*, *> ?: return null
            if (!channelMap.containsKey("contentReleases")) return null
            val releases = channelMap["contentReleases"] as? Map<*, *> ?: throw IOException("Configuración de releases inválida")
            if (!releases.containsKey(pkg.name)) return null
            val pkgMap = releases[pkg.name] as? Map<*, *> ?: throw IOException("Configuración de paquete OTA inválida")
            return ContentReleasePolicy.parsePointer(pkgMap, pkg)
        }
        override suspend fun download(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit) =
            downloadInternal(storagePath, destination, allowCellular = false, onProgress)

        override suspend fun downloadMetadata(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit) =
            downloadInternal(storagePath, destination, allowCellular = true, onProgress)

        private suspend fun downloadInternal(
            storagePath: String,
            destination: File,
            allowCellular: Boolean,
            onProgress: (Long, Long) -> Unit
        ) {
            if (!allowCellular && cellularUnapproved()) {
                throw IOException("La conexión cambió a datos móviles; acepta la descarga para continuar")
            }
            val task = FirebaseStorage.getInstance().reference.child(storagePath).getFile(destination)
            val rejectCellular = if (allowCellular) ({ false }) else (::cellularUnapproved)
            task.awaitWithProgress(context, rejectCellular, onProgress)
        }
    }

    private suspend fun FileDownloadTask.awaitWithProgress(context: Context, unapproved: () -> Boolean, onProgress: (Long, Long) -> Unit): FileDownloadTask.TaskSnapshot =
        suspendCancellableCoroutine { cont ->
            val done = AtomicBoolean()
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val registered = AtomicBoolean()
            lateinit var networkCallback: ConnectivityManager.NetworkCallback
            val listener = OnProgressListener<FileDownloadTask.TaskSnapshot> { s -> if (cont.isActive) onProgress(s.bytesTransferred, s.totalByteCount) }
            fun cleanup() {
                removeOnProgressListener(listener)
                if (registered.compareAndSet(true, false)) {
                    try {
                        manager.unregisterNetworkCallback(networkCallback)
                    } catch (_: Exception) {
                    }
                }
            }
            fun rejectCellular() {
                if (unapproved() && done.compareAndSet(false, true)) {
                    cleanup(); cancel()
                    if (cont.isActive) cont.resumeWithException(IOException("La conexión cambió a datos móviles; acepta la descarga para continuar"))
                }
            }
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = rejectCellular()
                override fun onLost(network: Network) = rejectCellular()
            }
            try {
                manager.registerDefaultNetworkCallback(networkCallback)
                registered.set(true)
                // A callback can reject the transfer before registration returns.
                if (done.get()) { cleanup(); return@suspendCancellableCoroutine }
            }
            catch (error: Exception) { if (done.compareAndSet(false, true)) { cancel(); cont.resumeWithException(error) }; return@suspendCancellableCoroutine }
            addOnProgressListener(listener)
            addOnSuccessListener { if (done.compareAndSet(false, true)) { cleanup(); if (cont.isActive) cont.resume(it) } }
            addOnFailureListener { if (done.compareAndSet(false, true)) { cleanup(); if (cont.isActive) cont.resumeWithException(it) } }
            addOnCanceledListener { if (done.compareAndSet(false, true)) { cleanup(); if (cont.isActive) cont.cancel(CancellationException("Descarga cancelada")) } }
            cont.invokeOnCancellation {
                if (done.compareAndSet(false, true)) {
                    cleanup()
                    try {
                        cancel()
                    } catch (_: Exception) {
                    }
                }
            }
            rejectCellular()
        }
}
