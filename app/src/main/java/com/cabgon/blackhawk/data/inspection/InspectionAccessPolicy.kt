package com.cabgon.blackhawk.data.inspection

import java.util.Locale

/** Deletion affordance only. Firestore remains authoritative, and edits stay shared. */
internal object InspectionAccessPolicy {
    fun canDelete(createdByUid: String?, authenticatedUid: String?, role: String?): Boolean {
        if (authenticatedUid.isNullOrBlank()) return false
        return (!createdByUid.isNullOrBlank() && createdByUid == authenticatedUid) ||
            role?.trim()?.lowercase(Locale.ROOT) in setOf("admin", "developer")
    }
}
