package com.cabgon.blackhawk.data.network

import org.junit.Assert.*
import org.junit.Test

class StartupNetworkPolicyTest {
    @Test fun noActiveNetworkIsOffline() {
        assertEquals(StartupNetworkStatus(StartupNetworkState.OFFLINE, 0, false),
            StartupNetworkPolicy.read(512) { StartupNetworkSnapshot.NoActiveNetwork })
    }

    @Test fun missingCapabilitiesRemainUnknownForRetry() {
        assertEquals(StartupNetworkStatus(StartupNetworkState.UNKNOWN, 0, false),
            StartupNetworkPolicy.read(512) { StartupNetworkSnapshot.CapabilitiesUnavailable })
    }

    @Test fun unvalidatedInternetRemainsUnknownEvenWhenBandwidthLooksUsable() {
        val status = read(internet = true, validated = false, down = 10000)
        assertEquals(StartupNetworkState.UNKNOWN, status.state)
        assertEquals(10000, status.estimatedDownKbps)
        assertFalse(status.isLikelySlow)
    }

    @Test fun validationWithoutInternetCapabilityStillCountsAsOffline() {
        val status = read(internet = false, validated = true, down = 100)
        assertEquals(StartupNetworkState.OFFLINE, status.state)
        assertEquals(100, status.estimatedDownKbps)
        assertFalse(status.isLikelySlow)
    }

    @Test fun onlyPositiveValidatedBandwidthBelowThePassedThresholdIsSlow() {
        for (down in listOf(1, 511)) {
            val status = read(internet = true, validated = true, down = down)
            assertEquals(StartupNetworkState.ONLINE, status.state)
            assertTrue(status.isLikelySlow)
        }
        for (down in listOf(-1, 0, 512, 513)) {
            assertFalse(read(internet = true, validated = true, down = down).isLikelySlow)
        }
        assertFalse(StartupNetworkPolicy.read(128) {
            StartupNetworkSnapshot.Capabilities(true, true, 128)
        }.isLikelySlow)
    }

    @Test fun capabilityReadErrorsRemainUnknownInsteadOfBecomingOffline() {
        assertEquals(StartupNetworkStatus(StartupNetworkState.UNKNOWN, 0, false),
            StartupNetworkPolicy.read(512) { throw SecurityException("fixture denial") })
    }

    private fun read(internet: Boolean, validated: Boolean, down: Int) = StartupNetworkPolicy.read(512) {
        StartupNetworkSnapshot.Capabilities(internet, validated, down)
    }
}
