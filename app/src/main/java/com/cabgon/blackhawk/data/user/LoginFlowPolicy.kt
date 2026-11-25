package com.cabgon.blackhawk.data.user

internal object LoginFlowPolicy {
    private const val OFFLINE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    fun hasFreshOfflineValidation(
        lastValidatedElapsed: Long,
        nowElapsed: Long,
        validationBootCount: Int,
        currentBootCount: Int
    ): Boolean =
        validationBootCount >= 0 && validationBootCount == currentBootCount &&
            lastValidatedElapsed > 0L && nowElapsed >= lastValidatedElapsed &&
            nowElapsed - lastValidatedElapsed < OFFLINE_MAX_AGE_MS

    fun shouldPromptBiometrics(
        processRequiresLogin: Boolean,
        requiresPassword: Boolean,
        biometricAvailable: Boolean,
        hasSavedCredentials: Boolean,
        autoPromptSuppressed: Boolean = false
    ): Boolean = processRequiresLogin && !requiresPassword && !autoPromptSuppressed &&
        biometricAvailable && hasSavedCredentials

    // Enrollment is independent of whether this is the first login of a process.
    fun shouldOfferBiometricEnrollment(
        enabled: Boolean,
        email: String?,
        password: String?,
        hasSavedCredentials: Boolean = false,
        credentialsNeedRefresh: Boolean = false
    ): Boolean = enabled && !email.isNullOrBlank() && !password.isNullOrBlank() &&
        (!hasSavedCredentials || credentialsNeedRefresh)
}
