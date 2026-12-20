package com.cabgon.blackhawk.data.user

import android.content.Context
import com.cabgon.blackhawk.data.DbProvider
import com.cabgon.blackhawk.data.db.AppDbProvider
import com.cabgon.blackhawk.data.db.RoomRecoveryExporter
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.SessionFlags
import com.google.firebase.auth.FirebaseAuth

/** Clears session state; biometric credentials may be retained for a normal logout. */
object AuthStateCleaner {
    fun clear(
        context: Context,
        clearSavedEmail: Boolean = false,
        clearBiometrics: Boolean = true
    ) {
        // Stop the session, then close Room before copying SQLite/WAL files.
        // Pending rows remain on disk,
        // filtered by ownerUid when the next account opens the databases.
        FirebaseAuth.getInstance().signOut()
        UserSessionStore(context).clear()
        AppDbProvider.close()
        DbProvider.close()
        try {
            RoomRecoveryExporter.export(context)
        } catch (_: Exception) {
        }
        if (clearBiometrics) BiometricCredentialStore(context).clear()
        SessionFlags.biometricUnlockCompleted = false
        SessionFlags.loginCompleted = false
        SessionFlags.startupCompleted = false
        if (clearSavedEmail) Prefs.clearLoginEmail(context)
    }
}
