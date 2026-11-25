package com.cabgon.blackhawk.util

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Publishes a verified file by atomic rename and keeps the previous file for recovery. */
object DownloadedFileCommit {
    interface ReplacementJournal {
        /** Null means the previous replacement was acknowledged. */
        fun hadPreviousFile(): Boolean?
        fun begin(hadPreviousFile: Boolean)
        fun clear()
    }

    fun commitInstalledMetadata(write: () -> Boolean, restore: () -> Unit) {
        if (!write()) {
            val error = IOException("No se pudo guardar la versión instalada")
            try {
                restore()
            } catch (restoreError: Exception) {
                error.addSuppressed(restoreError)
            }
            throw error
        }
    }
    data class CleanupResult(
        val removedParts: Int,
        val removedBackups: Int
    )

    fun recover(finalFile: File) = recover(finalFile, null)

    @Synchronized
    fun recover(finalFile: File, journal: ReplacementJournal?) {
        val backup = File(finalFile.path + ".bak")
        when (journal?.hadPreviousFile()) {
            true -> {
                if (!backup.isFile) throw IOException("No se encontró el respaldo de la actualización pendiente")
                // Preserve the backup until the durable marker clears so recovery can itself be interrupted.
                copyAndReplace(backup, finalFile)
                journal.clear()
                return
            }
            false -> {
                Files.deleteIfExists(finalFile.toPath())
                journal.clear()
                return
            }
            null -> Unit
        }
        if (!finalFile.exists() && backup.isFile) replace(backup, finalFile)
    }

    @Synchronized
    fun commit(
        tempFile: File,
        finalFile: File,
        journal: ReplacementJournal? = null,
        onCommitted: () -> Unit = {}
    ) {
        require(tempFile.parentFile?.canonicalFile == finalFile.parentFile?.canonicalFile)
        require(tempFile.canonicalFile != finalFile.canonicalFile)
        if (!tempFile.isFile || tempFile.length() <= 0L) {
            throw IOException("La descarga terminó sin contenido")
        }
        recover(finalFile, journal)
        val backup = File(finalFile.path + ".bak")
        val hadPrevious = finalFile.exists()
        if (hadPrevious) copyAndReplace(finalFile, backup)
        journal?.begin(hadPrevious)
        var replaced = false
        try {
            replace(tempFile, finalFile)
            replaced = true
            onCommitted()
            check(journal?.hadPreviousFile() == null) { "La actualización debe confirmar su versión instalada" }
        } catch (error: Exception) {
            try {
                if (journal != null) {
                    recover(finalFile, journal)
                } else if (replaced) {
                    if (hadPrevious) replace(backup, finalFile) else Files.deleteIfExists(finalFile.toPath())
                }
            } catch (rollbackError: Exception) {
                error.addSuppressed(rollbackError)
            }
            throw error
        }
    }

    private fun copyAndReplace(source: File, destination: File) {
        val part = File.createTempFile(destination.name + ".", ".part", destination.parentFile)
        try {
            Files.copy(source.toPath(), part.toPath(), REPLACE_EXISTING)
            replace(part, destination)
        } finally {
            part.delete()
        }
    }

    private fun replace(source: File, destination: File) {
        Files.move(source.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    @Synchronized
    fun cleanupOrphans(
        directory: File,
        namePrefix: String? = null,
        recursive: Boolean = false,
        removeBackups: Boolean = true
    ): CleanupResult {
        if (!directory.isDirectory) return CleanupResult(0, 0)

        var removedParts = 0
        var removedBackups = 0
        val files = if (recursive) directory.walkTopDown().drop(1) else directory.listFiles()?.asSequence().orEmpty()
        files.forEach { file ->
            if (!file.isFile) return@forEach
            if (namePrefix != null && !file.name.startsWith(namePrefix)) return@forEach
            when {
                (file.name.endsWith(".part") || file.name.endsWith(".apk.tmp")) && file.delete() ->
                    removedParts++
                removeBackups && file.name.endsWith(".bak") -> {
                    val finalFile = File(file.path.removeSuffix(".bak"))
                    if (finalFile.isFile && finalFile.length() > 0L && file.delete()) {
                        removedBackups++
                    }
                }
            }
        }
        return CleanupResult(removedParts, removedBackups)
    }
}
