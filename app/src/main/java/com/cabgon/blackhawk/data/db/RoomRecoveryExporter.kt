package com.cabgon.blackhawk.data.db

import android.content.Context
import java.io.File

/**
 * Copies the local Room state to app-private recovery storage before a
 * migration retry or an explicitly requested database reset.
 *
 * The exporter is intentionally independent from Room opening: callers can
 * invoke it after catching a migration/open failure, while the original
 * database files remain untouched.
 */
object RoomRecoveryExporter {

    data class Result(
        val directory: File?,
        val copiedFiles: List<File>,
        val errors: List<String>
    ) {
        val isSuccess: Boolean get() = errors.isEmpty()
    }

    fun export(
        context: Context,
        timestamp: Long = System.currentTimeMillis()
    ): Result {
        val appContext = context.applicationContext
        val recoveryRoot = File(appContext.filesDir, "room_recovery")
        val destination = File(recoveryRoot, "snapshot-$timestamp")
        val copied = mutableListOf<File>()
        val errors = mutableListOf<String>()

        try {
            if (!destination.mkdirs() && !destination.isDirectory) {
                return Result(null, emptyList(), listOf("Unable to create $destination"))
            }
        } catch (error: Exception) {
            return Result(null, emptyList(), listOf("Unable to create $destination: ${error.message}"))
        }

        listOf("blackhawk.db", "preflight.db").forEach { databaseName ->
            copyIfPresent(
                source = appContext.getDatabasePath(databaseName),
                target = File(destination, databaseName),
                copied = copied,
                errors = errors
            )
            // SQLite may have a WAL or SHM file containing the newest state.
            listOf("-wal", "-shm").forEach { suffix ->
                copyIfPresent(
                    source = File(appContext.getDatabasePath(databaseName).path + suffix),
                    target = File(destination, databaseName + suffix),
                    copied = copied,
                    errors = errors
                )
            }
        }

        copyDirectory(
            source = File(appContext.filesDir, "preflight_extras"),
            target = File(destination, "preflight_extras"),
            copied = copied,
            errors = errors
        )

        return Result(destination, copied, errors)
    }

    private fun copyDirectory(
        source: File,
        target: File,
        copied: MutableList<File>,
        errors: MutableList<String>
    ) {
        if (!source.exists()) return
        if (!source.isDirectory) {
            errors += "$source is not a directory"
            return
        }
        source.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val relative = file.relativeTo(source)
                copyIfPresent(file, File(target, relative.path), copied, errors)
            }
    }

    private fun copyIfPresent(
        source: File,
        target: File,
        copied: MutableList<File>,
        errors: MutableList<String>
    ) {
        if (!source.exists()) return
        try {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = false)
            copied += target
        } catch (error: Exception) {
            errors += "Unable to copy $source: ${error.message}"
        }
    }
}
