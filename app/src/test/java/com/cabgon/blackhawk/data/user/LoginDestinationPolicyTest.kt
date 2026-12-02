package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginDestinationPolicyTest {
    @Test fun forcedVerificationAlwaysReturnsToStartupRegardlessOfSelectedPackage() {
        assertEquals(LoginDestinationPolicy.Destination.VERIFY_UPDATE, LoginDestinationPolicy.destination(true, true))
        assertEquals(LoginDestinationPolicy.Destination.VERIFY_UPDATE, LoginDestinationPolicy.destination(true, false))
    }

    @Test fun authenticatedUserWithASelectedPackageContinuesToMain() {
        assertEquals(LoginDestinationPolicy.Destination.MAIN, LoginDestinationPolicy.destination(false, true))
    }

    @Test fun firstAccessWithoutAPackageReturnsToPackageSelection() {
        assertEquals(LoginDestinationPolicy.Destination.PACKAGE_SELECTION, LoginDestinationPolicy.destination(false, false))
    }
}
