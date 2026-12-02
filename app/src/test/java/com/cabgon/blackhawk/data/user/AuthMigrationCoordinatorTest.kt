package com.cabgon.blackhawk.data.user

import org.junit.Assert.*
import org.junit.Test

class AuthMigrationCoordinatorTest {
    @Test fun interruptedLoginRetainsMarkerUntilBindingSucceeds() {
        val pending = mutableListOf<Long>()
        val completed = mutableListOf<Long>()
        val coordinator = AuthMigrationCoordinator(pending::add, completed::add)
        assertTrue(coordinator.requiresCredentials(550, null, null, true, false))
        assertEquals(listOf(550L), pending)
        assertTrue(coordinator.requiresCredentials(550, 550, null, false, false))
        assertTrue(completed.isEmpty())
        assertEquals(1, pending.size)
        assertFalse(coordinator.requiresCredentials(550, 550, null, true, true))
        assertEquals(listOf(550L), completed)
    }
    @Test fun completedMigrationDoesNotResetWithAnotherAppRelease() {
        val writes = mutableListOf<Long>()
        val coordinator = AuthMigrationCoordinator(writes::add, writes::add)
        assertFalse(coordinator.requiresCredentials(550, null, 550, true, true))
        assertTrue(writes.isEmpty())
    }
}
