package com.cabgon.blackhawk.util

import android.content.Context
import com.cabgon.blackhawk.content.ContentOtaPolicy
import java.io.File

/**
 * Cache local para PDFs grandes (manuales) descargados desde Firebase Storage.
 *
 * Guarda manuales en filesDir para lectura sin conexión y recupera el respaldo
 * si una sustitución se interrumpe.
 */
object ManualCache {

    private const val ROOT_DIR = "manual_cache"

    /**
     * Archivo local donde debe vivir el manual.
     * localRelativePath ejemplo:
     *  - "iads/manuals/uh60l_general.pdf"
     *  - "sikorsky/xyz/abc.pdf"
     */
    fun localFileFor(context: Context, manualId: String, localRelativePath: String): File {
        val base = File(context.filesDir, ROOT_DIR)
        if (!base.exists()) base.mkdirs()

        // Creamos subdirectorios según localRelativePath
        val safeRel = localRelativePath
            .replace("\\", "/")
            .trimStart('/')
        validateRelativePath(safeRel)
        val baseCanonical = base.canonicalFile
        val out = File(baseCanonical, safeRel).canonicalFile
        require(out.path.startsWith(baseCanonical.path + File.separator)) {
            "Ruta local de manual fuera del caché"
        }

        out.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }

        return out
    }

    internal fun validateRelativePath(path: String) {
        require(path.isNotBlank() && '\\' !in path && '\u0000' !in path &&
            path.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
            !path.endsWith(".bak", ignoreCase = true) && !path.endsWith(".part", ignoreCase = true)
        ) { "Ruta local de manual inválida" }
    }

    fun getLocalIfExists(context: Context, manualId: String, localRelativePath: String): File? {
        val f = localFileFor(context, manualId, localRelativePath)
        DownloadedFileCommit.recover(f)
        return f.takeIf { it.isFile && it.length() > 0 }
    }

    fun getVerifiedLocalIfExists(
        context: Context,
        manualId: String,
        localRelativePath: String,
        bytes: Long?,
        sha256: String?
    ): File? {
        val f = localFileFor(context, manualId, localRelativePath)
        val integrity = integrityFrom(bytes, sha256)
        DownloadedFileCommit.recover(f)
        return recoverVerifiedFile(f, integrity)
    }

    internal fun recoverVerifiedFile(file: File, integrity: Integrity): File? {
        if (integrity.matches(file)) return file
        val backup = File(file.path + ".bak")
        if (!integrity.matches(backup)) return null
        val part = File.createTempFile(file.name + ".", ".part", file.parentFile)
        try {
            backup.copyTo(part, overwrite = true)
            java.nio.file.Files.move(
                part.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
            return file.takeIf(integrity::matches)
        } finally {
            part.delete()
        }
    }

    @Synchronized
    fun cleanupOrphanParts(context: Context) {
        DownloadedFileCommit.cleanupOrphans(File(context.filesDir, ROOT_DIR), recursive = true, removeBackups = false)
    }

    internal data class Integrity(val bytes: Long?, val sha256: String?) {
        init {
            require(bytes == null || bytes > 0L) { "El tamaño del manual no es válido" }
            require(sha256 == null || sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
                "El SHA-256 del manual no es válido"
            }
        }

        fun matches(file: File): Boolean = ContentOtaPolicy.isVerifiedDownload(file, bytes, sha256)
    }

    internal fun integrityFrom(bytes: Long?, sha256: String?): Integrity =
        Integrity(bytes, sha256?.lowercase())

    internal suspend fun downloadVerified(
        destination: File,
        integrity: Integrity,
        download: suspend (File) -> Unit
    ) {
        ContentOtaPolicy.downloadAndCommit(destination, integrity.bytes, integrity.sha256, download) {}
    }
}
