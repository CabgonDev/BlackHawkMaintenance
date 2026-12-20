package com.cabgon.blackhawk.data.user

internal object DeviceRecoveryPolicy {
    private val recoverableReasons = setOf(
        "different-device-already-bound",
        "install-continuity-mismatch"
    )

    fun canOfferRecovery(
        errorCode: String?,
        biometricLogin: Boolean,
        hasPassword: Boolean,
        failureReason: String? = null
    ): Boolean =
        errorCode == "FAILED_PRECONDITION" &&
            !biometricLogin &&
            hasPassword &&
            failureReason in recoverableReasons

    fun approvedResetId(
        status: String?, requestId: String?, biometricLogin: Boolean, hasPassword: Boolean
    ): String? = requestId?.takeIf {
        status == "approved" && !biometricLogin && hasPassword && it.isNotBlank()
    }

    fun bindingChanged(
        serverConfirmed: Boolean,
        remoteKey: String?,
        localKey: String?,
        remoteInstall: String?,
        localInstall: String?
    ): Boolean {
        if (!serverConfirmed || remoteKey.isNullOrBlank()) return false
        return remoteKey != localKey || (!remoteInstall.isNullOrBlank() &&
            !localInstall.isNullOrBlank() && remoteInstall != localInstall)
    }
}
