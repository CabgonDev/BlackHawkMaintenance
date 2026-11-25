package com.cabgon.blackhawk.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceChallengePolicyTest {
    @Test
    fun acceptsOnlyChallengesWithTimeRemaining() {
        val challenge = DeviceChallenge("id-1", "nonce-value", 2_000L)

        assertTrue(DeviceChallengePolicy.isFresh(challenge, nowMillis = 1_000L))
        assertFalse(DeviceChallengePolicy.isFresh(challenge, nowMillis = 2_000L))
        assertFalse(DeviceChallengePolicy.isFresh(challenge.copy(id = ""), nowMillis = 1_000L))
    }

    @Test
    fun signedMessageBindsOperationIdentityAndInstallContinuity() {
        assertEquals(
            "blackhawk-device-v3:claim:challenge-1:nonce-1:uid-1:key-1:install-1",
            DeviceChallengePolicy.message(
                purpose = DeviceChallengePolicy.CLAIM,
                challengeId = "challenge-1",
                nonce = "nonce-1",
                uid = "uid-1",
                keyId = "key-1",
                installIdHash = "install-1"
            )
        )
    }
}
