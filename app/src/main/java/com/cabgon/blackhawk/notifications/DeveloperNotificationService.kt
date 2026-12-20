package com.cabgon.blackhawk.notifications

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.StartupActivity
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

// FID mode uses onRegistered/onUnregistered instead of the legacy onNewToken callback.
@SuppressLint("MissingFirebaseInstanceTokenRefresh")
class DeveloperNotificationService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onRegistered(installationId: String) {
        DeveloperNotificationRegistrar.registerIfNotificationRecipient(
            this,
            refreshedInstallationId = installationId,
        )
    }

    override fun onUnregistered(installationId: String) {
        DeveloperNotificationRegistrar.unregisterIfNotificationRecipient(this, installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val title = (data["title"] ?: message.notification?.title)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: getString(R.string.app_name)
        val body = (data["body"] ?: message.notification?.body)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Revisa el panel de administración."
        val requestCode = (message.messageId ?: body).hashCode()
        val intent = Intent(this, StartupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(requestCode, notification)
        } catch (error: SecurityException) {
            AppLog.w(TAG, "Notificaciones de solicitudes no permitidas por el sistema", error)
        }
    }

    companion object {
        const val CHANNEL_ID = "developer_requests"
        private const val TAG = "DeveloperNotificationService"

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Solicitudes de acceso",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }
}
