package com.cabgon.blackhawk.manuals.update

import android.content.Context
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.content.releases.ContentReleaseStore
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.cabgon.blackhawk.util.ManualCache
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.File

/** Catálogo OTA por paquete, combinado con los manuales base del APK. */
object ManualCatalogStore {

    private const val TAG = "MANUAL_CATALOG"
    private const val ROOT_DIR = "manual_catalog"
    private const val IADS_BUNDLED_MANIFEST = "iads/iads_manuals_manifest.json"
    private var bundledIadsCatalog: ManifestCatalog? = null

    private val adapter = Moshi.Builder().build().adapter(ManifestJson::class.java)

    data class ManifestCatalog(val version: Long, val manuals: List<ManualMeta>)

    @JsonClass(generateAdapter = true)
    internal data class ManifestJson(
        val version: Long? = null,
        val manuals: List<ManualJson>? = null,
        val `package`: String? = null
    )

    @JsonClass(generateAdapter = true)
    internal data class ManualJson(
        val remotePath: String? = null,
        val path: String? = null,
        val title: String? = null,
        val id: String? = null,
        val localRelativePath: String? = null,
        val bytes: Long? = null,
        val sha256: String? = null,
        val storagePath: String? = null,
        val pages: Int? = null
    )

    fun resolveManuals(context: Context, pkg: Pkg): List<ManualMeta> =
        resolveCatalog(context, pkg)?.manuals ?: PackageManager.manuals(pkg)

    fun resolveManual(context: Context, pkg: Pkg, remotePath: String): ManualMeta? =
        resolveManuals(context, pkg).firstOrNull { it.remotePath == remotePath }

    fun resolveManualTitles(context: Context, pkg: Pkg): Map<String, String> =
        resolveManuals(context, pkg).associate { it.remotePath to it.title }

    internal fun manualTitleMap(catalog: ManifestCatalog?): Map<String, String> =
        catalog?.manuals.orEmpty().associate { it.remotePath to it.title }

    /** The same catalog drives startup, downloads and individual PDF retrieval. */
    internal fun resolveCatalog(
        context: Context,
        pkg: Pkg,
        incoming: ManifestCatalog? = null
    ): ManifestCatalog? {
        // A release catalog is authoritative: mixing in bundled manuals would publish an
        // unverified PDF that is not part of the same catalog/index snapshot.
        if (incoming == null) {
            ContentReleaseStore(context.filesDir).active(pkg)?.let { return it.catalog }
        }
        return mergeCatalogs(pkg, loadBundledCatalog(context, pkg), incoming ?: loadCatalog(context, pkg))
    }

    internal fun mergeCatalogs(
        pkg: Pkg,
        bundled: ManifestCatalog?,
        ota: ManifestCatalog?
    ): ManifestCatalog? {
        if (pkg != Pkg.IADS) return ota?.copy(manuals = mergeManuals(pkg, ota.manuals))

        val base = requireNotNull(bundled) { "Falta el catálogo IADS del APK" }
        require(base.version > 0L && base.manuals.isNotEmpty()) { "El catálogo IADS del APK está vacío o no tiene versión" }
        // Older chapter catalogs must not make a work-package installation appear complete.
        val currentOta = ota?.takeIf { it.version >= base.version }
        return ManifestCatalog(
            currentOta?.version ?: base.version,
            mergeManuals(pkg, currentOta?.manuals.orEmpty(), base.manuals)
        )
    }

    @Synchronized
    internal fun loadBundledCatalog(context: Context, pkg: Pkg): ManifestCatalog? {
        if (pkg != Pkg.IADS) return null
        bundledIadsCatalog?.let { return it }
        val bytes = context.assets.open(IADS_BUNDLED_MANIFEST).use { it.readBytes() }
        require(bytes.size.toLong() <= maxManifestBytes(pkg)) { "El catálogo IADS del APK excede el tamaño permitido" }
        return parseManifest(bytes, pkg).also { bundledIadsCatalog = it }
    }

    internal fun mergeManuals(
        pkg: Pkg,
        ota: List<ManualMeta>,
        embedded: List<ManualMeta> = PackageManager.manuals(pkg)
    ): List<ManualMeta> {
        val merged = (ota + embedded).distinctBy { it.remotePath.lowercase() }
        merged.groupBy { it.localRelativePath.lowercase() }.values.forEach { aliases ->
            if (aliases.size > 1) {
                val payloads = aliases.map { manual ->
                    Triple(manual.bytes, manual.sha256?.lowercase(), manual.pages)
                }
                require(payloads.all { (bytes, hash, _) -> bytes != null && hash != null } && payloads.distinct().size == 1) {
                    "Dos manuales comparten una ruta de caché con contenido distinto o sin integridad publicada"
                }
            }
        }
        return merged
    }

    @Synchronized
    fun loadCatalog(context: Context, pkg: Pkg): ManifestCatalog? =
        readCatalog(catalogFile(context, pkg), pkg)

    @Synchronized
    fun cleanupOrphanParts(context: Context, pkg: Pkg) {
        val file = catalogFile(context, pkg)
        DownloadedFileCommit.cleanupOrphans(
            requireNotNull(file.parentFile),
            namePrefix = "${file.name}."
        )
    }

    @Synchronized
    internal fun readCatalog(file: File, pkg: Pkg): ManifestCatalog? = runCatching {
        DownloadedFileCommit.recover(file)
        if (!file.isFile) return@runCatching null
        val json = decode(file.readText())
        toCatalog(json, pkg, json.version ?: -1L)
    }.onFailure { AppLog.e(TAG, "Manual catalog load failed", it) }.getOrNull()

    internal fun saveCatalog(context: Context, pkg: Pkg, catalog: ManifestCatalog) =
        saveCatalog(catalogFile(context, pkg), pkg, catalog)

    @Synchronized
    internal fun saveCatalog(file: File, pkg: Pkg, catalog: ManifestCatalog) {
        DownloadedFileCommit.recover(file)
        val current = readCatalog(file, pkg)
        require(catalog.version > 0L && catalog.version >= (current?.version ?: -1L)) {
            "La versión del catálogo de manuales es anterior a la instalada"
        }
        if (catalog == current) return

        val json = ManifestJson(
            version = catalog.version,
            `package` = pkg.name,
            manuals = catalog.manuals.map {
                ManualJson(
                    remotePath = it.remotePath,
                    title = it.title,
                    id = it.id,
                    localRelativePath = it.localRelativePath,
                    bytes = it.bytes,
                    sha256 = it.sha256,
                    storagePath = it.storagePath,
                    pages = it.pages
                )
            }
        )
        val parent = requireNotNull(file.absoluteFile.parentFile)
        parent.mkdirs()
        val part = File.createTempFile(file.name + ".", ".part", parent)
        try {
            part.writeText(adapter.toJson(json))
            DownloadedFileCommit.commit(part, file.absoluteFile)
        } finally {
            part.delete()
        }
    }

    @Synchronized
    fun clearCatalog(context: Context, pkg: Pkg) {
        val file = catalogFile(context, pkg)
        File(file.path + ".bak").delete()
        file.delete()
    }

    internal fun parseManifest(bytes: ByteArray, pkg: Pkg): ManifestCatalog {
        val json = decode(bytes.toString(Charsets.UTF_8))
        val version = requireNotNull(json.version) { "Falta la versión del manifiesto de manuales" }
        require(version > 0L) { "La versión del manifiesto de manuales no es válida" }
        requireNotNull(json.manuals) { "Falta la lista de manuales" }
        return toCatalog(json, pkg, version)
    }

    internal fun prefixFor(pkg: Pkg): String = when (pkg) {
        Pkg.IADS -> "iads/manuals/"
        Pkg.SIKORSKY -> "sikorsky/manuals/"
    }

    /** Separate IADS publication leaves the legacy 50 KB endpoint usable by old APKs. */
    internal fun remoteManifestPath(pkg: Pkg): String = prefixFor(pkg) + when (pkg) {
        Pkg.IADS -> "workpackages_manifest.json"
        Pkg.SIKORSKY -> "manifest.json"
    }

    internal fun maxManifestBytes(pkg: Pkg): Long = when (pkg) {
        Pkg.IADS -> 4L * 1024 * 1024
        Pkg.SIKORSKY -> 50_000L
    }

    internal fun packageFor(path: String): Pkg {
        require('\u0000' !in path) { "Ruta de Storage del manual inválida" }
        return requireNotNull(Pkg.entries.firstOrNull {
            ContentOtaPolicy.isValidStoragePath(path, listOf(prefixFor(it)))
        }) {
            "Ruta de Storage del manual fuera de los prefijos permitidos"
        }
    }

    private fun decode(json: String): ManifestJson =
        requireNotNull(adapter.fromJson(json)) { "El manifiesto de manuales está vacío" }

    private fun toCatalog(json: ManifestJson, pkg: Pkg, version: Long): ManifestCatalog {
        require(version > 0L) { "El catálogo de manuales no tiene una versión válida" }
        require(json.`package` == null || json.`package`.equals(pkg.name, ignoreCase = true)) {
            "El manifiesto de manuales pertenece a otro paquete"
        }
        val manuals = json.manuals.orEmpty().map { entry ->
            val remote = requireNotNull(entry.remotePath?.takeIf { it.isNotBlank() } ?: entry.path) {
                "Falta la ruta de Storage del manual"
            }
            require(packageFor(remote) == pkg) { "La ruta del manual pertenece a otro paquete" }
            val objectPath = entry.storagePath
            if (objectPath != null) {
                require(packageFor(objectPath) == pkg) { "La ruta del objeto PDF pertenece a otro paquete" }
            }
            val pages = entry.pages
            require(pages == null || pages > 0) { "El número de páginas del manual no es válido" }
            val local = entry.localRelativePath?.takeIf { it.isNotBlank() } ?: remote
            ManualCache.validateRelativePath(local)
            require(Pkg.entries.none { it != pkg && local.startsWith(prefixFor(it), ignoreCase = true) }) {
                "La ruta de caché del manual pertenece a otro paquete"
            }
            val integrity = ManualCache.integrityFrom(entry.bytes, entry.sha256)
            val title = entry.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: remote.substringAfterLast('/').substringBeforeLast('.')
            val manual = ManualMeta(
                title,
                remote,
                localRelativePath = local,
                bytes = integrity.bytes,
                sha256 = integrity.sha256,
                storagePath = objectPath,
                pages = pages
            )
            entry.id?.trim()?.takeIf { it.isNotEmpty() }?.let { manual.copy(id = it) } ?: manual
        }
        val unique = manuals.distinctBy { it.remotePath.lowercase() }
        mergeManuals(pkg, unique)
        return ManifestCatalog(version, unique)
    }

    private fun catalogFile(context: Context, pkg: Pkg): File =
        File(context.filesDir, "$ROOT_DIR/${pkg.name.lowercase()}_manifest.json")
}
