package com.cabgon.blackhawk.data.user

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

/**
 * Versioned pseudonymous continuity signal for the Android user/profile.
 *
 * The raw ANDROID_ID stays on the device. Its versioned hash is sent to the
 * backend so a reinstall can recover the binding on the same Android user
 * after the Keystore key has been removed. Treat the hash as an identifier
 * and protect it with the same access and retention controls as the binding.
 */
object DeviceInstallIdentity {
    private const val PREFIX = "blackhawk-install-v1:"
    private const val INVALID_ANDROID_ID = "9774d56d682e549c"

    @SuppressLint("HardwareIds")
    fun hash(context: Context): String {
        val androidId = Settings.Secure.getString(
            context.applicationContext.contentResolver,
            Settings.Secure.ANDROID_ID
        )?.trim()?.lowercase()
            ?: throw IllegalStateException("ANDROID_ID unavailable")
        require(androidId.isNotEmpty() && androidId != INVALID_ANDROID_ID) {
            "ANDROID_ID unavailable"
        }
        return hashForAndroidId(androidId)
    }

    fun hashOrNull(context: Context): String? = runCatching { hash(context) }.getOrNull()

    internal fun hashForAndroidId(androidId: String): String {
        val normalized = androidId.trim().lowercase()
        require(normalized.isNotEmpty() && normalized != INVALID_ANDROID_ID) {
            "ANDROID_ID unavailable"
        }
        return sha256Hex(PREFIX + normalized)
    }

    private fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
