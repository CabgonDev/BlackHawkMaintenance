package com.cabgon.blackhawk.data.inspection

/** Shared state derivation for 40H, 120H and 480H; closing remains an explicit user action. */
internal object InspectionProgressPolicy {
    fun deriveState(doneItems: Int, totalItems: Int): String = when {
        totalItems > 0 && doneItems >= totalItems -> "ready_to_close"
        doneItems > 0 -> "in_progress"
        else -> "draft"
    }
}
