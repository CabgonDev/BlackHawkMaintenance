package com.cabgon.blackhawk.content.releases

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import java.io.IOException
import java.io.File
import java.security.MessageDigest

@JsonClass(generateAdapter = true)
data class ReleasePointer(
    val version: Long,
    val storagePath: String,
    val bytes: Long,
    val sha256: String,
    val downloadBytes: Long = bytes
)

@JsonClass(generateAdapter = true)
data class ReleaseArtifact(val storagePath: String, val bytes: Long, val sha256: String)

@JsonClass(generateAdapter = true)
data class ContentReleaseDescriptor(
    val schemaVersion: Int,
    @Json(name = "package") val packageName: String,
    val version: Long,
    val minAppVersionCode: Long,
    val catalog: ReleaseArtifact,
    val queryIndex: ReleaseArtifact,
    val partsIndex: ReleaseArtifact
)

@JsonClass(generateAdapter = true)
internal data class ReleaseCatalogJson(val version: Long, @Json(name = "package") val packageName: String, val manuals: List<ReleaseManualJson>)

@JsonClass(generateAdapter = true)
internal data class ReleaseManualJson(
    val remotePath: String,
    val title: String? = null,
    val id: String? = null,
    val localRelativePath: String? = null,
    val bytes: Long,
    val sha256: String,
    val pages: Int,
    val storagePath: String,
)

/** Pure parsing and contract validation shared by Firebase production and fixture tests. */
object ContentReleasePolicy {
    private val moshi = Moshi.Builder().build()
    private val descriptorAdapter = moshi.adapter(ContentReleaseDescriptor::class.java)


    data class ParsedRelease(val descriptor: ContentReleaseDescriptor, val pointer: ReleasePointer)

    fun parsePointer(fields: Map<*, *>, pkg: Pkg): ReleasePointer {
        fun positive(name: String): Long {
            val value = fields[name]
            val number = when (value) { is Long -> value; is Int -> value.toLong(); else -> null }
            return requireNotNull(number?.takeIf { it > 0 }) { "El campo $name del puntero no es válido" }
        }
        val pointer = ReleasePointer(positive("version"), requireNotNull(fields["storagePath"] as? String),
            positive("bytes"), requireNotNull(fields["sha256"] as? String), positive("downloadBytes"))
        require(pointer.version > 0 && pointer.bytes > 0) { "Versión o tamaño de puntero inválido" }
        require(pointer.downloadBytes >= pointer.bytes) { "El tamaño total OTA es menor al manifiesto" }
        requireSha256(pointer.sha256)
        val prefix = "content/releases/${folder(pkg)}/"
        require(isSafeStoragePath(pointer.storagePath) && pointer.storagePath.startsWith(prefix)) {
            "La ruta del manifiesto OTA pertenece a otro paquete"
        }
        require(pointer.storagePath == "$prefix${pointer.version}/release.json") {
            "La ruta del manifiesto no corresponde a su versión"
        }
        return pointer
    }

    fun parseManifest(bytes: ByteArray, pointer: ReleasePointer, pkg: Pkg, appVersionCode: Long): ContentReleaseDescriptor {
        require(bytes.isNotEmpty() && bytes.size.toLong() == pointer.bytes) { "Tamaño de manifiesto OTA inválido" }
        val actualHash = sha256(bytes)
        require(actualHash.equals(pointer.sha256, ignoreCase = true)) { "SHA-256 de manifiesto OTA inválido" }
        val descriptor = requireNotNull(descriptorAdapter.fromJson(bytes.toString(Charsets.UTF_8))) {
            "El manifiesto OTA está vacío"
        }
        require(descriptor.schemaVersion == SCHEMA_VERSION) { "Esquema de contenido OTA no compatible" }
        require(descriptor.packageName.equals(pkg.name, ignoreCase = true)) { "El manifiesto OTA pertenece a otro paquete" }
        require(descriptor.version == pointer.version && descriptor.version > 0) { "Versión OTA inconsistente" }
        require(descriptor.minAppVersionCode > 0 && descriptor.minAppVersionCode <= appVersionCode) {
            "La versión de la app no admite este contenido OTA"
        }
        validateArtifact(descriptor.catalog, pkg, pointer.version, "catalog.json")
        validateArtifact(descriptor.queryIndex, pkg, pointer.version, "query.db")
        validateArtifact(descriptor.partsIndex, pkg, pointer.version, "parts.db")
        return descriptor
    }

    fun parseCatalog(bytes: ByteArray, release: ContentReleaseDescriptor, pkg: Pkg): ManualCatalogStore.ManifestCatalog {
        require(bytes.isNotEmpty() && bytes.size.toLong() <= MAX_CATALOG_BYTES) {
            "El catálogo excede el tamaño permitido"
        }
        val parsed = ManualCatalogStore.parseManifest(bytes, pkg)
        require(parsed.version == release.version) { "Versión del catálogo distinta al release" }
        val json = moshi.adapter(ReleaseCatalogJson::class.java).fromJson(bytes.toString(Charsets.UTF_8))
            ?: throw IOException("El catálogo de contenido está vacío")
        require(json.packageName.equals(pkg.name, true)) { "El catálogo pertenece a otro paquete" }
        val entries = json.manuals
        require(entries.isNotEmpty()) { "El catálogo del release está vacío" }
        require(entries.map { it.remotePath.lowercase() }.distinct().size == entries.size) {
            "El catálogo contiene rutas de manual duplicadas"
        }
        entries.groupBy { it.localRelativePath.orEmpty().lowercase() }.values.forEach { sameObject ->
            require(sameObject.map { Triple(it.sha256.lowercase(), it.bytes, it.pages) }.distinct().size == 1) {
                "Dos PDFs diferentes comparten la misma ruta de caché"
            }
        }
        val parsedByPath = parsed.manuals.associateBy { it.remotePath }
        entries.forEach { entry ->
            require(entry.pages > 0) { "El número de páginas debe ser positivo" }
            require(entry.bytes > 0) { "El tamaño PDF debe ser positivo" }
            requireSha256(entry.sha256)
            val manualRoot = "${folder(pkg)}/manuals/objects/"
            require(isSafeStoragePath(entry.storagePath) && entry.storagePath.startsWith(manualRoot) &&
                entry.storagePath == "$manualRoot${entry.sha256.lowercase()}.pdf") {
                "El PDF debe usar una ruta inmutable por hash"
            }
            val expectedLocal = "${folder(pkg)}/objects/${entry.sha256.lowercase()}.pdf"
            require(entry.localRelativePath == expectedLocal) { "La ruta local del PDF debe usar su hash" }
        }
        return ManualCatalogStore.ManifestCatalog(parsed.version, entries.map { entry ->
            val title = entry.title?.trim()?.takeIf(String::isNotEmpty)
                ?: entry.remotePath.substringAfterLast('/').substringBeforeLast('.')
            ManualMeta(
                title = title,
                remotePath = entry.remotePath,
                id = entry.id?.takeIf(String::isNotBlank) ?: parsedByPath.getValue(entry.remotePath).id,
                localRelativePath = requireNotNull(entry.localRelativePath),
                bytes = entry.bytes,
                sha256 = entry.sha256.lowercase(),
                storagePath = entry.storagePath,
                pages = entry.pages
            )
        })
    }

    internal fun validateArtifact(artifact: ReleaseArtifact, pkg: Pkg, version: Long, name: String) {
        require(artifact.bytes > 0) { "Tamaño de artefacto OTA inválido" }
        requireSha256(artifact.sha256)
        val prefix = "content/releases/${folder(pkg)}/$version/"
        require(isSafeStoragePath(artifact.storagePath) && artifact.storagePath == "$prefix$name") {
            "Ruta de artefacto OTA inválida"
        }
    }

    fun requireSha256(hash: String) {
        require(SHA256.matches(hash)) { "SHA-256 debe contener 64 dígitos hexadecimales" }
    }

    fun isSafeStoragePath(path: String): Boolean = path.isNotBlank() && path == path.trim() &&
        path.none { it in "\\%?#:" || it.isISOControl() } &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }

    fun sha256(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) { val n = input.read(buffer); if (n <= 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun folder(pkg: Pkg): String = pkg.name.lowercase(java.util.Locale.ROOT)

    private val SHA256 = Regex("[a-fA-F0-9]{64}")
    private const val SCHEMA_VERSION = 1
    const val MAX_CATALOG_BYTES = 4L * 1024 * 1024
}
