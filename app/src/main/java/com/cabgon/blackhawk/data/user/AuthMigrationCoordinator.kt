package com.cabgon.blackhawk.data.user

/** Applies the migration decision without owning an Activity or navigating. */
internal class AuthMigrationCoordinator(
    private val markPending: (Long) -> Unit,
    private val markComplete: (Long) -> Unit
) {
    fun requiresCredentials(
        targetVersion: Long,
        pendingVersion: Long?,
        completedVersion: Long?,
        authenticated: Boolean,
        bound: Boolean
    ): Boolean = when (AuthMigrationPolicy.decide(
        targetVersion, pendingVersion, completedVersion, authenticated, bound
    )) {
        AuthMigrationPolicy.Decision.NONE -> false
        AuthMigrationPolicy.Decision.MARK_COMPLETE -> {
            markComplete(targetVersion)
            false
        }
        AuthMigrationPolicy.Decision.REQUIRE_CREDENTIALS -> {
            if (pendingVersion != targetVersion) markPending(targetVersion)
            true
        }
    }
}
