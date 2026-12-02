package com.cabgon.blackhawk.data.user

import org.junit.Assert.*
import org.junit.Test

class DeviceRecoveryPolicyTest {
    @Test fun onlyExplicitPasswordLoginCanRecoverAnExistingBinding() {
        assertTrue(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", false, true))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", true, true))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("FAILED_PRECONDITION", false, false))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery("PERMISSION_DENIED", false, true))
        assertFalse(DeviceRecoveryPolicy.canOfferRecovery(null, false, true))
    }
}
