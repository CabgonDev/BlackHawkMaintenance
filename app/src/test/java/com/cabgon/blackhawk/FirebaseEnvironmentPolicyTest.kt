package com.cabgon.blackhawk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseEnvironmentPolicyTest {
    @Test fun emulatorBypassNeverUsesAnExternalOrigin() {
        assertTrue(FirebaseEnvironmentPolicy.isLocalEmulatorHost("127.0.0.1"))
        assertTrue(FirebaseEnvironmentPolicy.isLocalEmulatorHost("10.0.2.2"))
        assertFalse(FirebaseEnvironmentPolicy.isLocalEmulatorHost("example.com"))
        assertFalse(FirebaseEnvironmentPolicy.isLocalEmulatorHost("127.0.0.1.example.com"))
    }
    @Test fun productionRequiresReleaseAndExactProject() {
        assertTrue(FirebaseEnvironmentPolicy.isAllowed("prod", false, "blackhawk-maintenance"))
        assertFalse(FirebaseEnvironmentPolicy.isAllowed("prod", true, "blackhawk-maintenance"))
        assertFalse(FirebaseEnvironmentPolicy.isAllowed("prod", false, "demo-bhm-dev"))
    }
    @Test fun developmentCannotReachProductionOrAnotherEnvironment() {
        assertTrue(FirebaseEnvironmentPolicy.isAllowed("dev", true, "demo-bhm-dev"))
        assertTrue(FirebaseEnvironmentPolicy.isAllowed("staging", true, "demo-bhm-staging"))
        assertFalse(FirebaseEnvironmentPolicy.isAllowed("dev", true, "blackhawk-maintenance"))
        assertFalse(FirebaseEnvironmentPolicy.isAllowed("staging", true, "demo-bhm-dev"))
        assertFalse(FirebaseEnvironmentPolicy.isAllowed("unknown", true, "demo-bhm-dev"))
    }
}
