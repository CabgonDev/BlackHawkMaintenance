package com.cabgon.blackhawk.data.db

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Copies the local Room state to app-private recovery storage before a
 * migration retry or an explicitly requested database reset.
 *
 * Callers must first stop database/sidecar writers and close both Room
 * providers. A live SQLite database and its WAL cannot be safely copied in
 * separate filesystem operations. This class never opens Room, so it also
 * works after an open/migration failure. Source files remain untouched.
 */
object RoomRecoveryExporter {

    data class Result(
        val directory: File?,
        val copiedFiles: List<File>,
        val errors: List<String>
    ) {
        val isSuccess: Boolean get() = directory != null && errors.isEmpty()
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
            // Never merge two exports or reuse a partially copied snapshot.
            if (!destination.mkdirs()) {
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
            // Preserve every SQLite journal file, including a rollback journal
            // left behind by an interrupted open/migration.
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                copyIfPresent(
                    source = File(appContext.getDatabasePath(databaseName).path + suffix),
                    target = File(destination, databaseName + suffix),
                    copied = copied,
                    errors = errors
                )
            }
        }

        try {
            copyDirectory(
                source = File(appContext.filesDir, "preflight_extras"),
                target = File(destination, "preflight_extras"),
                copied = copied,
                errors = errors
            )
            if (errors.isEmpty()) {
                val files = JSONArray()
                copied.forEach { file ->
                    files.put(JSONObject().apply {
                        put("path", file.relativeTo(destination).invariantSeparatorsPath)
                        put("bytes", file.length())
                        put("sha256", sha256(file))
                    })
                }
                File(destination, MANIFEST).writeText(JSONObject().apply {
                    put("formatVersion", 1)
                    put("createdAt", timestamp)
                    put("files", files)
                }.toString())
                errors += verify(destination)
            }
        } catch (error: Exception) {
            errors += "Unable to complete snapshot: ${error.message}"
        }

        return Result(destination, copied, errors)
    }

    /** Validate the complete file set before any controlled restore. */
    fun verify(snapshot: File): List<String> = try {
        val manifest = JSONObject(File(snapshot, MANIFEST).readText())
        require(manifest.getInt("formatVersion") == 1) { "Unsupported recovery format" }
        val entries = manifest.getJSONArray("files")
        val expected = mutableSetOf<String>()
        val errors = mutableListOf<String>()
        repeat(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            val path = entry.getString("path")
            require(isRecoveryPath(path)) { "Invalid recovery path: $path" }
            require(expected.add(path)) { "Duplicate recovery path: $path" }
            val file = File(snapshot, path)
            if (!file.isFile || file.length() != entry.getLong("bytes") || sha256(file) != entry.getString("sha256")) {
                errors += "Snapshot integrity failed: $path"
            }
        }
        val actual = snapshot.walkTopDown().onFail { file, error ->
            throw IllegalStateException("Unable to read $file", error)
        }.filter { it.isFile && it.relativeTo(snapshot).invariantSeparatorsPath != MANIFEST }
            .map { it.relativeTo(snapshot).invariantSeparatorsPath }.toSet()
        if (actual != expected) errors += "Snapshot file list does not match its manifest"
        errors
    } catch (error: Exception) {
        listOf("Invalid recovery snapshot: ${error.message}")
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
        source.walkTopDown().onFail { file, error ->
            throw IllegalStateException("Unable to read $file", error)
        }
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
            val before = sha256(source)
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = false)
            require(before == sha256(target) && before == sha256(source)) {
                "Source changed while copying; stop writers and retry"
            }
            copied += target
        } catch (error: Exception) {
            errors += "Unable to copy $source: ${error.message}"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun isRecoveryPath(path: String): Boolean =
        path in DATABASE_FILES ||
            (path.startsWith("preflight_extras/") && path.split('/').none { it == "." || it == ".." || it.isBlank() } && '\\' !in path)

    private const val MANIFEST = "manifest.json"
    private val DATABASE_FILES = listOf("blackhawk.db", "preflight.db").flatMap { name ->
        listOf(name, "$name-wal", "$name-shm", "$name-journal")
    }.toSet()
}
