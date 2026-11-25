package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceInstallIdentityTest {
    @Test
    fun hashesNormalizedAndroidIdWithoutExposingRawValue() {
        assertEquals(
            "e3756aec68011d75e8e1d44f7c6db2213407d4bff0b6ef2c45762d97f150fb8b",
            DeviceInstallIdentity.hashForAndroidId(" 99D8838616E6AC82 ")
        )
    }

    @Test
    fun rejectsMissingOrLegacyAndroidId() {
        assertThrows(IllegalArgumentException::class.java) {
            DeviceInstallIdentity.hashForAndroidId("")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeviceInstallIdentity.hashForAndroidId("9774d56d682e549c")
        }
    }
}
