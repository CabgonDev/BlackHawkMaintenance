package com.cabgon.blackhawk.ui.gallery

internal object GalleryAuthorizationPolicy {
    data class Actor(
        val uid: String,
        val profileUid: String,
        val role: String,
        val status: String,
        val displayName: String = "",
        val email: String = ""
    )

    fun requireApproved(actor: Actor) {
        if (actor.uid.isBlank() || actor.profileUid != actor.uid || actor.status != "approved" ||
            actor.role !in setOf("user", "moderator", "admin", "developer")) {
            throw SecurityException("La sesión no tiene un perfil aprobado vigente.")
        }
    }

    fun initialStatus(actor: Actor): String {
        requireApproved(actor)
        return when (actor.role) {
            "admin", "developer" -> "approved"
            "moderator" -> "pending_admin"
            else -> "pending_moderator"
        }
    }

    fun approvedStatus(actor: Actor, currentStatus: String): String {
        requireApproved(actor)
        return when {
            currentStatus in setOf("pending_moderator", "pending_admin") &&
                actor.role in setOf("admin", "developer") -> "approved"
            currentStatus == "pending_moderator" && actor.role == "moderator" -> "pending_admin"
            else -> throw SecurityException("Tu rol no puede aprobar este contenido en este nivel.")
        }
    }

    fun requireCanReject(actor: Actor, currentStatus: String) {
        // Rejection uses the same review tier as approval, including the current server state.
        approvedStatus(actor, currentStatus)
    }

    fun requireAdmin(actor: Actor) {
        requireApproved(actor)
        if (actor.role !in setOf("admin", "developer")) {
            throw SecurityException("Solo admin o developer pueden borrar contenido.")
        }
    }
}
