package com.cabgon.blackhawk.data.user

import org.junit.Assert.*
import org.junit.Test

class DeviceRecoveryPolicyTest {
    @Test fun onlyExplicitPasswordLoginCanRecoverAnExistingBinding() {
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", false, true))
        assertTrue(
            DeviceRecoveryPolicy.canOfferRecovery(
                "FAILED_PRECONDITION",
                biometricLogin = false,
                hasPassword = true,
                failureReason = "different-device-already-bound"
            )
        )
        assertTrue(
            DeviceRecoveryPolicy.canOfferRecovery(
                "FAILED_PRECONDITION",
                biometricLogin = false,
                hasPassword = true,
                failureReason = "install-continuity-mismatch"
            )
        )
        assertFalse(
            DeviceRecoveryPolicy.canOfferRecovery(
                "FAILED_PRECONDITION",
                biometricLogin = false,
                hasPassword = true,
                failureReason = "claim-not-allowed"
            )
        )
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", true, true))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", false, false))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("PERMISSION_DENIED", false, true))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery(null, false, true))
    }

    @Test fun resetNeedsAnExplicitConflictAndPasswordLogin() {
        val code = "FAILED_PRECONDITION"
        val conflict = "different-device-already-bound"
        for (reason in listOf("app-check-provider", "app-check-or-auth", "profile-not-authorized", "unknown")) {
            assertFalse(DeviceRecoveryPolicy.canOfferRecovery(code, false, true, reason))
        }
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery(code, true, true, conflict))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery(code, false, false, conflict))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("UNAUTHENTICATED", false, true, conflict))
        assertEquals("folio", DeviceRecoveryPolicy.approvedResetId("approved", "folio", false, true))
        for (status in listOf(null, "pending", "rejected", "consumed")) {
            assertNull(DeviceRecoveryPolicy.approvedResetId(status, "folio", false, true))
        }
        assertNull(DeviceRecoveryPolicy.approvedResetId("approved", "folio", true, true))
        assertNull(DeviceRecoveryPolicy.approvedResetId("approved", "folio", false, false))
        assertNull(DeviceRecoveryPolicy.approvedResetId("approved", "", false, true))
    }

    @Test fun onlyServerConfirmedChangesEndThePreviousSession() {
        assertFalse(DeviceRecoveryPolicy.bindingChanged(false, "new", "old", "new", "old"))
        assertFalse(DeviceRecoveryPolicy.bindingChanged(true, "key", "key", "same", "same"))
        assertFalse(DeviceRecoveryPolicy.bindingChanged(true, "key", "key", null, "id"))
        assertFalse(DeviceRecoveryPolicy.bindingChanged(true, null, "key", null, "id"))
        assertTrue(DeviceRecoveryPolicy.bindingChanged(true, "new", "old", "same", "same"))
        assertTrue(DeviceRecoveryPolicy.bindingChanged(true, "key", "key", "new", "old"))
    }
}
