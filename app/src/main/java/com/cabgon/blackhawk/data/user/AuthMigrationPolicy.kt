package com.cabgon.blackhawk.data.user

internal object AuthMigrationPolicy {
    enum class Decision {
        NONE,
        REQUIRE_CREDENTIALS,
        MARK_COMPLETE
    }

    fun decide(
        targetVersion: Long,
        pendingVersion: Long?,
        completedVersion: Long?,
        hasAuthenticatedSession: Boolean,
        isBoundToCurrentUser: Boolean
    ): Decision {
        if (pendingVersion != null && pendingVersion > targetVersion) return Decision.NONE
        if (completedVersion != null && completedVersion >= targetVersion) return Decision.NONE
        if (isBoundToCurrentUser) return Decision.MARK_COMPLETE
        if (pendingVersion == targetVersion || hasAuthenticatedSession) {
            return Decision.REQUIRE_CREDENTIALS
        }
        return Decision.NONE
    }
}
