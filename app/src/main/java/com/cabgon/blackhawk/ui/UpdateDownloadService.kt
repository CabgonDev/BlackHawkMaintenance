package com.cabgon.blackhawk.ui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.update.AppUpdateManager
import com.cabgon.blackhawk.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class UpdateDownloadService : Service() {

    companion object {
        private const val TAG = "UpdateDownloadService"

        private const val CHANNEL_ID = "bhm_update_channel"
        private const val NOTIF_ID_ONGOING = 1001
        private const val NOTIF_ID_COMPLETE = 1002

        const val ACTION_CANCEL = "com.cabgon.blackhawk.UPDATE_CANCEL"
        private const val EXTRA_VERSION_CODE = "versionCode"
        private const val EXTRA_STORAGE_PATH = "storagePath"
        private const val EXTRA_SHA256 = "sha256"
        private const val EXTRA_BYTES = "bytes"
        private const val EXTRA_RELEASE_NOTES = "releaseNotes"

        fun start(
            context: Context,
            apk: AppUpdateManager.ApkSpec
        ) {
            AppLog.d(TAG, "Starting APK download service")

            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_VERSION_CODE, apk.versionCode)
                putExtra(EXTRA_STORAGE_PATH, apk.storagePath)
                putExtra(EXTRA_SHA256, apk.sha256)
                apk.bytes?.let { putExtra(EXTRA_BYTES, it) }
                putExtra(EXTRA_RELEASE_NOTES, apk.releaseNotes)
            }
            try {
                context.startForegroundService(intent)
            } catch (error: RuntimeException) {
                AppLog.w(TAG, "Unable to start the update download service", error)
                UpdateDownloadEventBus.emit(UpdateDownloadEvent.Finished(success = false, percent = -1))
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var currentJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            AppLog.w(TAG, "Missing download intent")
            currentJob?.cancel()
            finishDownload(success = false)
            return START_NOT_STICKY
        }

        if (intent.action == ACTION_CANCEL) {
            val job = currentJob
            if (job != null) {
                job.cancel()
            } else {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (currentJob != null) return START_NOT_STICKY

        val apk = try {
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0 // ServiceCompat uses the untyped overload on API 28.
            }
            ServiceCompat.startForeground(
                this,
                NOTIF_ID_ONGOING,
                buildOngoingNotification(),
                serviceType
            )
            readApkSpec(intent)
        } catch (error: RuntimeException) {
            AppLog.w(TAG, "Unable to prepare the update download", error)
            null
        }

        if (apk == null) {
            AppLog.w(TAG, "Missing or invalid APK metadata")
            finishDownload(success = false)
            return START_NOT_STICKY
        }

        UpdateDownloadState.percent = -1
        UpdateDownloadState.active = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val operation = coroutineContext[Job]
            var success = false
            try {
                success = AppUpdateManager.downloadAndPromptInstall(applicationContext, apk) { done, total ->
                    val expected = total.takeIf { it > 0L } ?: apk.bytes
                    val percent = expected?.takeIf { it > 0L }
                        ?.let { ((done.toDouble() / it) * 100).toInt().coerceIn(0, 100) }
                        ?: -1
                    scope.launch {
                        if (currentJob == operation && operation?.isActive == true) {
                            UpdateDownloadState.percent = percent
                            UpdateDownloadEventBus.emit(UpdateDownloadEvent.Progress(percent))
                        }
                    }
                }
                ensureActive()
            } catch (cancelled: CancellationException) {
                success = false
                throw cancelled
            } catch (error: Exception) {
                AppLog.w(TAG, "Update download failed", error)
            } finally {
                if (currentJob == operation) finishDownload(success)
            }
        }
        currentJob = job
        job.start()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.w(TAG, "Foreground service timeout")
        val job = currentJob
        currentJob = null
        job?.cancel()
        finishDownload(success = false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        currentJob = null
        scope.cancel()
        UpdateDownloadState.active = false
        UpdateDownloadState.percent = -1
        super.onDestroy()
    }

    private fun readApkSpec(intent: Intent): AppUpdateManager.ApkSpec? {
        val versionCode = intent.getLongExtra(EXTRA_VERSION_CODE, -1L)
        val storagePath = intent.getStringExtra(EXTRA_STORAGE_PATH).orEmpty()
        val sha256 = intent.getStringExtra(EXTRA_SHA256)
        val bytes = intent.getLongExtra(EXTRA_BYTES, -1L)
        if (versionCode <= 0L || bytes <= 0L || !storagePath.startsWith("ai/stable/apk/") ||
            storagePath.contains("..") || storagePath.contains('\\') ||
            sha256?.matches(Regex("[0-9a-fA-F]{64}")) != true
        ) return null

        return AppUpdateManager.ApkSpec(
            versionCode = versionCode,
            storagePath = storagePath,
            sha256 = sha256,
            bytes = bytes,
            releaseNotes = intent.getStringExtra(EXTRA_RELEASE_NOTES)
        )
    }

    private fun finishDownload(success: Boolean) {
        currentJob = null
        UpdateDownloadState.active = false
        UpdateDownloadState.percent = -1
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        UpdateDownloadEventBus.emit(
            UpdateDownloadEvent.Finished(success = success, percent = if (success) 100 else -1)
        )
        if (success && !UpdateDownloadVisibility.isUpdateActivityVisible) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return

            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.areNotificationsEnabled()) {
                manager.notify(NOTIF_ID_COMPLETE, buildCompletionNotification())
            }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Actualización de BlackHawk Maintenance",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(ch)
        AppLog.d(TAG, "createChannel(): channel created")
    }

    /**
     * Notificación mínima para el foreground service mientras descarga.
     * Sin progreso, sin botón cancelar, solo para cumplir con Android.
     */
    private fun buildOngoingNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("BlackHawk Maintenance")
            .setContentText("Descargando actualización...")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSubText("v${BuildConfig.VERSION_NAME}")
            .build()
    }

    /**
     * Notificación final de "descarga completada".
     * Al tocarla, abre la app (Main/Launcher).
     */
    private fun buildCompletionNotification(): Notification {
        // Intent para abrir la app (actividad launcher)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, UpdateRequiredActivity::class.java)

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (PendingIntent.FLAG_IMMUTABLE)

        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            flags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Actualización descargada")
            .setContentText("Presiona para abrir BlackHawk Maintenance.")
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }
}
