package com.cabgon.blackhawk.data.user

internal data class DeviceChallenge(
    val id: String,
    val nonce: String,
    val expiresAtMillis: Long
)

internal object DeviceChallengePolicy {
    const val CLAIM = "claim"
    const val REBIND = "rebind"
    const val RELEASE = "release"

    fun isFresh(challenge: DeviceChallenge, nowMillis: Long): Boolean =
        challenge.id.isNotBlank() && challenge.nonce.isNotBlank() &&
            challenge.expiresAtMillis > nowMillis

    fun message(
        purpose: String,
        challengeId: String,
        nonce: String,
        uid: String,
        keyId: String,
        installIdHash: String?
    ): String =
        "blackhawk-device-v3:$purpose:$challengeId:$nonce:$uid:$keyId:${installIdHash ?: "-"}"
}
