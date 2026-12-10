package com.cabgon.blackhawk.ui.fragments

import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import java.util.Locale

/** In-memory filter for the package's already installed catalog; manual identity/order stay intact. */
internal object ManualsFilter {
    fun filter(manuals: List<ManualMeta>, query: String): List<ManualMeta> {
        val term = query.trim().lowercase(Locale.ROOT)
        if (term.isEmpty()) return manuals
        return manuals.filter { manual ->
            manual.title.contains(term, ignoreCase = true) ||
                manual.remotePath.contains(term, ignoreCase = true)
        }
    }
}
