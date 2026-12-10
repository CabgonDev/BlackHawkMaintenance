package com.cabgon.blackhawk.content.releases

import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import io.requery.android.database.sqlite.SQLiteDatabase
import android.os.ParcelFileDescriptor
import android.system.Os
import android.graphics.pdf.PdfRenderer
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import com.cabgon.blackhawk.BuildConfig

/** Includes filesystem change time and inode identity so restoring mtime cannot preserve a stale receipt. */
internal fun File.contentReleaseFingerprint(): String {
    if (!isFile) return "missing"
    val stat = Os.stat(absolutePath)
    return listOf(stat.st_dev, stat.st_ino, stat.st_size,
        stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec,
        stat.st_ctim.tv_sec, stat.st_ctim.tv_nsec).joinToString(":")
}

@JsonClass(generateAdapter = true)
internal data class LocalReleasePointer(val releaseId: String, val manifestSha256: String)

data class InstalledRelease(val version: Long, val releaseId: String, val catalog: ManualCatalogStore.ManifestCatalog, val queryIndex: File, val partsIndex: File)

data class ReleaseIdentity(val version: Long, val releaseId: String, val manifestSha256: String)
internal data class ReleaseInventory(
    val catalog: ManualCatalogStore.ManifestCatalog,
    val queryIndex: File,
    val partsIndex: File
)

/** Immutable snapshots; one atomic pointer activates the complete validated set. */
class ContentReleaseStore(private val filesDir: File) {
    private val root = File(filesDir, "content_releases")
    /** Reads the durable publication floor without requiring payload files to still be healthy. */
    fun activeIdentity(pkg: Pkg): ReleaseIdentity? = synchronized(lock) {
        val file = activeFile(pkg)
        DownloadedFileCommit.recover(file)
        if (!file.isFile) return@synchronized null
        val pointer = decode(file)
        require(RELEASE_ID.matches(pointer.releaseId)) { "Identificador de contenido inválido" }
        ContentReleasePolicy.requireSha256(pointer.manifestSha256)
        require(pointer.releaseId.endsWith("-${pointer.manifestSha256.lowercase()}")) { "Huella de puntero inconsistente" }
        ReleaseIdentity(pointer.releaseId.substringBefore('-').toLong(), pointer.releaseId, pointer.manifestSha256.lowercase())
    }
    fun active(pkg: Pkg, appVersionCode: Long = DEFAULT_APP_VERSION_CODE): InstalledRelease? = synchronized(lock) {
        val file = activeFile(pkg); DownloadedFileCommit.recover(file)
        if (!file.isFile) return@synchronized null
        resolve(pkg, decode(file), appVersionCode)
    }
    /** Verified metadata can still describe a package whose payload needs repair. */
    internal fun inventory(pkg: Pkg, identity: ReleaseIdentity): ReleaseInventory = synchronized(lock) {
        require(RELEASE_ID.matches(identity.releaseId))
        val directory = releaseDir(pkg, identity.releaseId)
        val manifest = verifiedBytes(File(directory, "release.json"), identity.manifestSha256)
        val path = "content/releases/${ContentReleasePolicy.folder(pkg)}/${identity.version}/release.json"
        val pointer = ReleasePointer(identity.version, path, manifest.size.toLong(), identity.manifestSha256)
        val descriptor = ContentReleasePolicy.parseManifest(manifest, pointer, pkg, DEFAULT_APP_VERSION_CODE)
        val catalog = ContentReleasePolicy.parseCatalog(
            verifiedBytes(File(directory, "catalog.json"), descriptor.catalog), descriptor, pkg
        )
        ReleaseInventory(catalog, File(directory, "query.db"), File(directory, "parts.db"))
    }

    fun release(pkg: Pkg, releaseId: String, appVersionCode: Long = DEFAULT_APP_VERSION_CODE): InstalledRelease? = synchronized(lock) {
        require(RELEASE_ID.matches(releaseId))
        val file = File(releaseDir(pkg, releaseId), "complete.json"); DownloadedFileCommit.recover(file)
        if (!file.isFile) return@synchronized null
        val pointer = decode(file); require(pointer.releaseId == releaseId)
        resolve(pkg, pointer, appVersionCode)
    }
    internal fun publish(pkg: Pkg, releaseId: String, hash: String) = synchronized(lock) {
        ContentReleasePolicy.requireSha256(hash)
        require(RELEASE_ID.matches(releaseId) && releaseId.endsWith("-${hash.lowercase()}"))
        val dir = releaseDir(pkg, releaseId)
        check(listOf("release.json", "catalog.json", "query.db", "parts.db").all { File(dir, it).isFile })
        val pointer = LocalReleasePointer(releaseId, hash.lowercase())
        writeAtomic(File(dir, "complete.json"), adapter.toJson(pointer))
        writeAtomic(activeFile(pkg), adapter.toJson(pointer))
        cache.keys.removeIf { it.startsWith(activeFile(pkg).absolutePath + "|") }
    }

    internal fun validateStaged(pkg: Pkg, releaseId: String, hash: String,
                                descriptor: ContentReleaseDescriptor, catalog: ManualCatalogStore.ManifestCatalog, appVersionCode: Long) {
        val dir = releaseDir(pkg, releaseId)
        val manifest = verifiedBytes(File(dir, "release.json"), hash)
        val path = "content/releases/${ContentReleasePolicy.folder(pkg)}/${descriptor.version}/release.json"
        val parsed = ContentReleasePolicy.parseManifest(manifest, ReleasePointer(descriptor.version, path, manifest.size.toLong(), hash), pkg, appVersionCode)
        require(parsed == descriptor && catalog.version == descriptor.version)
        val catalogBytes = verifiedBytes(File(dir, "catalog.json"), parsed.catalog)
        val checkedCatalog = ContentReleasePolicy.parseCatalog(catalogBytes, parsed, pkg)
        require(checkedCatalog.version == catalog.version && checkedCatalog.manuals.map { it.remotePath } == catalog.manuals.map { it.remotePath })
        require(checkedCatalog.manuals.zip(catalog.manuals).all { (a, b) -> a.pages == b.pages && a.sha256 == b.sha256 && a.storagePath == b.storagePath })
        verifyFile(File(dir, "query.db"), parsed.queryIndex)
        verifyFile(File(dir, "parts.db"), parsed.partsIndex)
        val manuals = catalog.manuals.associateBy { it.remotePath }
        validateQuery(File(dir, "query.db"), manuals)
        validateParts(File(dir, "parts.db"), pkg, manuals)
    }
    private fun resolve(pkg: Pkg, p: LocalReleasePointer, appVersionCode: Long): InstalledRelease {
        require(RELEASE_ID.matches(p.releaseId)); ContentReleasePolicy.requireSha256(p.manifestSha256)
        require(p.releaseId.endsWith("-${p.manifestSha256.lowercase()}")) { "La huella no coincide con el ID local" }
        val dir = releaseDir(pkg, p.releaseId)
        require(dir.canonicalFile.parentFile == packageDir(pkg).canonicalFile)
        val completeFile = File(dir, "complete.json")
        if (!completeFile.isFile || decode(completeFile) != p) throw IOException("El snapshot no fue completado antes de activarse")
        val manifestFile = File(dir, "release.json")
        val manifest = verifiedBytes(manifestFile, p.manifestSha256)
        val version = p.releaseId.substringBefore('-').toLong()
        val descriptor = ContentReleasePolicy.parseManifest(manifest, ReleasePointer(version,
                "content/releases/${ContentReleasePolicy.folder(pkg)}/$version/release.json", manifest.size.toLong(), p.manifestSha256), pkg, appVersionCode)
        val catalogBytes = verifiedBytes(File(dir, "catalog.json"), descriptor.catalog)
        val catalog = ContentReleasePolicy.parseCatalog(catalogBytes, descriptor, pkg)
        val query = File(dir, "query.db"); val parts = File(dir, "parts.db")
        val manuals = catalog.manuals.associateBy { it.remotePath }
        if (manuals.size != catalog.manuals.size) throw IOException("Manuales duplicados")
        val signature = buildString {
            listOf(manifestFile, File(dir, "catalog.json"), query, parts).forEach { append(it.contentReleaseFingerprint()).append('|') }
            catalog.manuals.forEach { m -> val pdf = cachedPdf(m.localRelativePath);
                if (!pdf.isFile || pdf.length() != m.bytes) throw IOException("Falta un PDF del snapshot")
                requireVerifiedPdf(pdf, m)
                append(pdf.contentReleaseFingerprint()).append('|') }
        }
        val key = "${activeFile(pkg).absolutePath}|${p.releaseId}|${p.manifestSha256}|$signature"
        cache[key]?.let { return it }
        verifyFile(query, descriptor.queryIndex); verifyFile(parts, descriptor.partsIndex)
        validateQuery(query, manuals); validateParts(parts, pkg, manuals)
        return InstalledRelease(version, p.releaseId, catalog, query, parts).also { cache[key] = it }
    }
    private fun validateQuery(file: File, manuals: Map<String, PackageManager.ManualMeta>) {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery("SELECT manual,page,text,bm25(pages_fts) FROM pages_fts WHERE pages_fts MATCH ? LIMIT 1", arrayOf("\"releasevalidation\"")).use { if (it.columnCount != 4) throw IOException("Esquema FTS inválido") }
            db.rawQuery("SELECT manual,page FROM pages_fts", null).use { c ->
                if (!c.moveToFirst()) throw IOException("Índice de consultas vacío")
                do { val m = manuals[c.getString(0)] ?: throw IOException("Referencia fuera del catálogo");
                    if (c.getInt(1) !in 1..(m.pages ?: 0)) throw IOException("Página de consulta inválida")
                } while (c.moveToNext())
            }
        } finally { db.close() }
    }
    private fun validateParts(file: File, pkg: Pkg, manuals: Map<String, PackageManager.ManualMeta>) {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val hasManuals = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='manuals'", null).use { it.moveToFirst() }
            if (pkg == Pkg.IADS && !hasManuals) throw IOException("Índice RPSTL sin tabla manuals")
            val projection = "p.id,p.manual,p.page,p.fig,p.cagec,p.pn_raw,p.pn_norm,p.nsn,p.desc" +
                if (pkg == Pkg.IADS) ",p.fig_label,p.item,m.wp,m.title,m.pages" else ""
            val join = if (pkg == Pkg.IADS) "LEFT JOIN manuals m ON m.manual=p.manual" else ""
            db.rawQuery("SELECT $projection FROM parts p $join LIMIT 1", null).use { it.columnCount }
            db.rawQuery("SELECT p.id,bm25(parts_fts) FROM parts_fts JOIN parts p ON p.id=parts_fts.rowid WHERE parts_fts MATCH ? LIMIT 1", arrayOf("\"releasevalidation\"")).use { if (it.columnCount != 2) throw IOException("FTS de partes inválido") }
            val sql = if (hasManuals) "SELECT p.manual,p.page,m.pages FROM parts p LEFT JOIN manuals m ON m.manual=p.manual" else "SELECT manual,page,NULL FROM parts"
            db.rawQuery(sql, null).use { c ->
                if (!c.moveToFirst()) {
                    if (pkg == Pkg.IADS) throw IOException("Índice RPSTL vacío")
                } else do {
                    val key = c.getString(0)
                    val path = when (key) {
                        "maintenance_repair_parts_and_special" -> "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf"
                        "avionics_repair_parts_and_special" -> "sikorsky/manuals/AVIONICS REPAIR PARTS AND SPECIAL.pdf"
                        "tm55_2835_208_23p" -> "sikorsky/manuals/tm55-2835-208-23p.pdf"
                        else -> key
                    }
                    val m = manuals[path] ?: throw IOException("Referencia RPSTL fuera del catálogo"); val page = c.getInt(1)
                    if (pkg == Pkg.IADS && c.isNull(2)) throw IOException("Repuesto sin entrada manuals")
                    if (page !in 1..(m.pages ?: 0) || (!c.isNull(2) && c.getInt(2) < page)) throw IOException("Página RPSTL inválida")
                } while (c.moveToNext())
            }
        } finally { db.close() }
    }
    private fun verifiedBytes(file: File, hash: String): ByteArray {
        if (!file.isFile) throw IOException("Falta un archivo del release")
        val bytes = file.readBytes(); if (!ContentReleasePolicy.sha256(bytes).equals(hash, true)) throw IOException("SHA-256 local inválido"); return bytes
    }
    private fun verifiedBytes(file: File, a: ReleaseArtifact): ByteArray {
        if (!file.isFile || file.length() != a.bytes) throw IOException("Tamaño de artefacto inválido"); return verifiedBytes(file, a.sha256)
    }
    private fun verifyFile(file: File, a: ReleaseArtifact) {
        if (!file.isFile || file.length() != a.bytes || !ContentReleasePolicy.sha256(file).equals(a.sha256, true)) throw IOException("Artefacto incompleto o alterado")
    }
    private fun cachedPdf(path: String): File {
        val base = File(filesDir, "manual_cache").canonicalFile; val file = File(base, path).canonicalFile
        require(file.path.startsWith(base.path + File.separator)); return file
    }
    private fun requireVerifiedPdf(file: File, manual: PackageManager.ManualMeta) {
        val hash = requireNotNull(manual.sha256).lowercase()
        val stamp = File(filesDir, "manual_cache/.verified/$hash.stamp")
        val pages = requireNotNull(manual.pages)
        val expected = "${manual.bytes}:${file.contentReleaseFingerprint()}:$pages"
        if (stamp.isFile && stamp.readText() == expected) return
        if (!ContentReleasePolicy.sha256(file).equals(hash, true)) throw IOException("SHA-256 del PDF almacenado inválido")
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try { PdfRenderer(descriptor).use { if (it.pageCount != pages) throw IOException("Páginas físicas del PDF inválidas") } }
        finally { descriptor.close() }
        stamp.parentFile?.mkdirs(); stamp.writeText(expected)
    }
    private fun decode(file: File) = adapter.fromJson(file.readText()) ?: throw IOException("Puntero local inválido")
    private fun packageDir(pkg: Pkg) = File(root, ContentReleasePolicy.folder(pkg))
    private fun activeFile(pkg: Pkg) = File(packageDir(pkg), "active.json")
    private fun releaseDir(pkg: Pkg, id: String) = File(packageDir(pkg), id)
    private fun writeAtomic(file: File, value: String) {
        file.parentFile?.mkdirs(); val part = File.createTempFile(file.name + ".", ".part", file.parentFile)
        try { part.writeText(value); DownloadedFileCommit.commit(part, file) } finally { part.delete() }
    }
    private companion object {
        val lock = Any(); val adapter = Moshi.Builder().build().adapter(LocalReleasePointer::class.java)
        val cache = ConcurrentHashMap<String, InstalledRelease>(); val RELEASE_ID = Regex("[1-9][0-9]*-[a-f0-9]{64}")
        val DEFAULT_APP_VERSION_CODE = BuildConfig.VERSION_CODE.toLong()
    }
}
