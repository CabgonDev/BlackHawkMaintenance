package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertEquals
import org.junit.Test

class BiometricCredentialPayloadTest {
    @Test
    fun roundTripsEmailAndPasswordExactly() {
        val expected = BiometricCredentials("pilot@example.invalid", "sensitive-value")

        assertEquals(expected, BiometricCredentialPayload.decode(BiometricCredentialPayload.encode(expected)))
    }

    @Test(expected = CorruptBiometricCredentialsException::class)
    fun rejectsTruncatedCredentialPayload() {
        BiometricCredentialPayload.decode(byteArrayOf(0, 12, 65))
    }
}
