package com.cabgon.blackhawk.data.inspection

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.json.JSONObject

/** Reads only this owner's records; unreadable owner records fail closed before another ID is reserved. */
internal class InspectionOperationJournal(
    private val directory: File,
    private val collection: String,
    private val uid: String
) {
    private val prefix = "$collection-${sha256(uid)}-"

    fun records(): List<JSONObject> {
        if (!directory.exists()) return emptyList()
        if (!directory.isDirectory) throw IOException("La carpeta de recuperación no está disponible.")
        val files = directory.listFiles() ?: throw IOException("No se pudo leer la recuperación pendiente.")
        val baseNames = files.asSequence().map { it.name }.filter { it.startsWith(prefix) }
            .map { it.removeSuffix(".bak").removeSuffix(".new") }.filter { it.endsWith(".json") }
            .distinct().sorted().toList()
        return baseNames.map { name ->
            try {
                val record = JSONObject(AtomicFile(File(directory, name)).openRead().bufferedReader().use { it.readText() })
                validate(record)
                check(file(record).name == name) { "El nombre del diario no coincide." }
                record
            } catch (failure: Exception) {
                throw IOException("La recuperación de esta cuenta requiere revisión; no se creará otra inspección.", failure)
            }
        }
    }

    fun write(record: JSONObject) {
        validate(record)
        check(directory.isDirectory || directory.mkdirs()) { "No se pudo guardar la recuperación." }
        val atomic = AtomicFile(file(record))
        val encoded = record.toString().toByteArray(Charsets.UTF_8)
        val stream = atomic.startWrite()
        try {
            stream.write(encoded)
            atomic.finishWrite(stream)
        } catch (failure: Exception) {
            atomic.failWrite(stream)
            throw failure
        }
        if (!atomic.openRead().use { it.readBytes() }.contentEquals(encoded)) {
            throw IOException("No se pudo verificar la recuperación guardada.")
        }
    }

    fun remove(record: JSONObject) {
        validate(record)
        val base = file(record)
        AtomicFile(base).delete()
        // API 28 uses .bak; newer releases also use .new. Clean both across OS upgrades.
        val sidecars = listOf(File("${base.path}.bak"), File("${base.path}.new"))
        sidecars.forEach { if (it.exists()) it.delete() }
        if ((listOf(base) + sidecars).any { it.exists() }) {
            throw IOException("No se pudo retirar el diario; se conservará la recuperación pendiente.")
        }
    }

    fun discardCreation(id: String) {
        records().filter { it.getString("kind") == "create" && it.getString("id") == id }.forEach(::remove)
    }

    /** The tombstone is always last, including when deleting a creation record silently fails. */
    fun completeDeletion(tombstone: JSONObject) {
        validate(tombstone)
        require(tombstone.getString("kind") == "delete")
        discardCreation(tombstone.getString("id"))
        remove(tombstone)
    }

    private fun validate(record: JSONObject) {
        require(record.getString("uid") == uid && record.getString("collection") == collection)
        require(record.getString("id").matches(Regex("[a-zA-Z0-9_-]+")))
        require(record.getString("kind") in setOf("create", "delete"))
        if (record.getString("kind") == "create") {
            require(record.getString("fingerprint").matches(Regex("[0-9a-f]{64}")))
            record.getJSONObject("header")
            val items = record.getJSONArray("items")
            require(items.length() > 0)
            for (index in 0 until items.length()) items.getJSONObject(index)
        }
    }

    private fun file(record: JSONObject) = File(directory, "$prefix${record.getString("id")}-${record.getString("kind")}.json")

    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
