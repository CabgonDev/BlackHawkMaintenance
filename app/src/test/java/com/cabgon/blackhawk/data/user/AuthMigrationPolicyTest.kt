package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertEquals
import org.junit.Test

class AuthMigrationPolicyTest {
    @Test
    fun unboundAuthenticatedInstallRequiresCredentials() {
        assertEquals(
            AuthMigrationPolicy.Decision.REQUIRE_CREDENTIALS,
            AuthMigrationPolicy.decide(
                targetVersion = 550L,
                pendingVersion = null,
                completedVersion = 501L,
                hasAuthenticatedSession = true,
                isBoundToCurrentUser = false
            )
        )
    }

    @Test
    fun linkedDeviceCompletesMigrationWithoutSigningOut() {
        assertEquals(
            AuthMigrationPolicy.Decision.MARK_COMPLETE,
            AuthMigrationPolicy.decide(
                targetVersion = 550L,
                pendingVersion = null,
                completedVersion = 501L,
                hasAuthenticatedSession = true,
                isBoundToCurrentUser = true
            )
        )
    }

    @Test
    fun interruptedMigrationKeepsCredentialRequirementWithoutFirebaseSession() {
        assertEquals(
            AuthMigrationPolicy.Decision.REQUIRE_CREDENTIALS,
            AuthMigrationPolicy.decide(
                targetVersion = 550L,
                pendingVersion = 550L,
                completedVersion = null,
                hasAuthenticatedSession = false,
                isBoundToCurrentUser = false
            )
        )
    }

    @Test
    fun completedOrFutureMigrationDoesNotRunEarly() {
        assertEquals(
            AuthMigrationPolicy.Decision.NONE,
            AuthMigrationPolicy.decide(550L, null, 550L, true, false)
        )
        assertEquals(
            AuthMigrationPolicy.Decision.NONE,
            AuthMigrationPolicy.decide(550L, 551L, null, true, false)
        )
    }
}
