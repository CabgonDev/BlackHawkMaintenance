package com.cabgon.blackhawk.data.user

internal object DeviceRecoveryPolicy {
    fun canOfferRecovery(errorCode: String?, biometricLogin: Boolean, hasPassword: Boolean) =
        errorCode == "FAILED_PRECONDITION" && !biometricLogin && hasPassword
}
