package com.cabgon.blackhawk.notifications

import android.content.Context
import android.os.SystemClock
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.Roles
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging

/** Registers approved administrators and developers for server-side request alerts. */
object DeveloperNotificationRegistrar {
    private const val FUNCTIONS_REGION = "us-central1"
    private const val TAG = "DeveloperNotificationRegistrar"
    private const val RETRY_INTERVAL_MS = 60_000L

    private val lock = Any()
    private var lastAttemptKey: String? = null
    private var lastAttemptElapsedMs = 0L

    fun registerIfNotificationRecipient(
        context: Context,
        refreshedInstallationId: String? = null,
    ) {
        val (uid, _, _, _, _, _, role, status) =
            UserSessionStore(context).getProfile() ?: return
        if ((!Roles.isAtLeast(role, Roles.ADMIN)) || status != "approved") return

        val app = runCatching { FirebaseApp.getInstance() }.getOrNull() ?: return
        val auth = FirebaseAuth.getInstance(app)
        val currentUid = auth.currentUser?.uid ?: return
        if (currentUid != uid) return

        DeveloperNotificationService.ensureChannel(context)
        if (refreshedInstallationId != null) {
            registerInstallation(app, uid, refreshedInstallationId)
            return
        }

        FirebaseMessaging.getInstance().register()
            .addOnFailureListener { error ->
                AppLog.w(TAG, "No se pudo registrar la instalación para notificaciones", error)
            }
    }

    fun unregisterIfNotificationRecipient(context: Context, installationId: String) {
        val (profileUid, _, _, _, _, _, role, status) =
            UserSessionStore(context).getProfile() ?: return
        if ((!Roles.isAtLeast(role, Roles.ADMIN)) || status != "approved") return

        val app = runCatching { FirebaseApp.getInstance() }.getOrNull() ?: return
        val uid = FirebaseAuth.getInstance(app).currentUser?.uid ?: return
        if (uid != profileUid) return

        val normalizedId = installationId.trim()
        if ((normalizedId.length !in 4..256)) return
        FirebaseFunctions.getInstance(app, FUNCTIONS_REGION)
            .getHttpsCallable("unregisterDeveloperNotificationInstallation")
            .call(mapOf("fid" to normalizedId, "platform" to "android"))
            .addOnFailureListener { error ->
                AppLog.w(TAG, "No se pudo desregistrar la instalación para notificaciones", error)
            }
    }

    private fun registerInstallation(app: FirebaseApp, uid: String, installationId: String) {
        val normalizedId = installationId.trim()
        if ((normalizedId.length !in 4..256)) return

        val attemptKey = "$uid:$normalizedId"
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (lastAttemptKey == attemptKey && now - lastAttemptElapsedMs < RETRY_INTERVAL_MS) return
            lastAttemptKey = attemptKey
            lastAttemptElapsedMs = now
        }

        FirebaseFunctions.getInstance(app, FUNCTIONS_REGION)
            .getHttpsCallable("registerDeveloperNotificationInstallation")
            .call(mapOf("fid" to normalizedId, "platform" to "android"))
            .addOnSuccessListener {
                AppLog.d(TAG, "Instalación de notificaciones registrada")
            }
            .addOnFailureListener { error ->
                synchronized(lock) {
                    if (lastAttemptKey == attemptKey) lastAttemptKey = null
                }
                AppLog.w(TAG, "No se pudo registrar la instalación de notificaciones", error)
            }
    }
}
