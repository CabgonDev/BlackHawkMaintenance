package com.cabgon.blackhawk.content

import android.content.SharedPreferences
import com.cabgon.blackhawk.util.DownloadedFileCommit
import java.io.IOException

/** Records an in-flight replacement in the same preferences as its installed version. */
internal class InstalledMetadata(
    private val preferences: SharedPreferences,
    versionKey: String
) : DownloadedFileCommit.ReplacementJournal {
    private val pendingKey = "${versionKey}_replacement_pending"

    override fun hadPreviousFile(): Boolean? =
        if (preferences.contains(pendingKey)) preferences.getBoolean(pendingKey, false) else null

    override fun begin(hadPreviousFile: Boolean) {
        commit(pendingKey) { putBoolean(pendingKey, hadPreviousFile) }
    }

    override fun clear() {
        commit(pendingKey) { remove(pendingKey) }
    }

    fun acknowledge(
        vararg keys: String,
        write: SharedPreferences.Editor.() -> Unit
    ) {
        commit(pendingKey, *keys) {
            write()
            remove(pendingKey)
        }
    }

    private fun commit(vararg keys: String, write: SharedPreferences.Editor.() -> Unit) {
        val snapshot = preferences.all
        DownloadedFileCommit.commitInstalledMetadata(write = { preferences.edit().apply(write).commit() }) {
            // A failed SharedPreferences disk write has already changed the in-memory values.
            val restore = preferences.edit()
            for (key in keys) {
                when (val old = snapshot[key]) {
                    is Boolean -> restore.putBoolean(key, old)
                    is Long -> restore.putLong(key, old)
                    is String -> restore.putString(key, old)
                    null -> restore.remove(key)
                    else -> error("Tipo inesperado en los metadatos OTA")
                }
            }
            if (!restore.commit()) throw IOException("No se pudo persistir la versión anterior")
        }
    }
}
