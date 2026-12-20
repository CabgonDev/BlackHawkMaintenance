package com.cabgon.blackhawk.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.IBinder
import android.text.format.Formatter
import androidx.annotation.MainThread
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.content.releases.ContentReleaseUpdater
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadProgressTracker
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal sealed interface ManualDownloadWork {
    val pkg: Pkg

    data class Release(val plan: ContentReleaseUpdater.Plan) : ManualDownloadWork {
        override val pkg: Pkg get() = plan.pkg
    }

    data class Legacy(
        override val pkg: Pkg,
        val estimatedBytes: Long?,
        val indexesFailed: Boolean,
        val indexUpdated: Boolean,
        val allowCellular: Boolean
    ) : ManualDownloadWork
}

internal data class ManualDownloadState(
    val title: String? = null,
    val percent: Int? = null,
    val itemPercent: Int? = null,
    val transferred: Long? = null,
    val total: Long? = null,
    val success: Boolean? = null,
    val updated: Boolean = false,
    val cancelRequested: Boolean = false
) {
    val downloading: Boolean
        get() = success == null && !cancelRequested &&
            (percent != null || itemPercent != null || transferred != null)
}

internal class ManualTransfer(
    val uid: String,
    val work: ManualDownloadWork,
    val keepPreviousRelease: Boolean
) {
    val id: String = UUID.randomUUID().toString()
    private val mutableState = MutableStateFlow(ManualDownloadState())
    val state: StateFlow<ManualDownloadState> = mutableState.asStateFlow()

    @Synchronized
    fun report(state: ManualDownloadState) {
        if (mutableState.value.success == null && !mutableState.value.cancelRequested) {
            mutableState.value = state
        }
    }

    @Synchronized
    fun requestCancellation() {
        val state = mutableState.value
        if (state.success == null && !state.cancelRequested) {
            mutableState.value = state.copy(cancelRequested = true)
        }
    }

    @Synchronized
    fun finish(success: Boolean, updated: Boolean = false) {
        if (mutableState.value.success == null) {
            mutableState.value = mutableState.value.copy(
                success = success,
                percent = if (success) 100 else mutableState.value.percent,
                updated = updated
            )
        }
    }
}

/** Owns the transfer for as long as Android allows the foreground service to run. */
class ManualDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var transfer: ManualTransfer? = null
    private var worker: Job? = null
    private var notificationJob: Job? = null
    private var authListener: FirebaseAuth.AuthStateListener? = null
    private val manager by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (transfer != null) return START_NOT_STICKY
        val request = current?.takeIf { it.id == intent?.getStringExtra(EXTRA_ID) }
        if (request == null || request.state.value.success != null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        transfer = request
        try {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, getString(R.string.manual_background_channel), NotificationManager.IMPORTANCE_LOW
            ))
            manager.cancel(FINISHED_ID)
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0 // ServiceCompat uses the untyped overload on API 28.
            }
            ServiceCompat.startForeground(this, RUNNING_ID, notification(request), serviceType)
        } catch (error: RuntimeException) {
            AppLog.w(TAG, "Unable to start manual download service", error)
            request.finish(false)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val auth = FirebaseAuth.getInstance()
        authListener = FirebaseAuth.AuthStateListener {
            if (it.currentUser?.uid != request.uid) stopTransfer(showResult = false)
        }.also(auth::addAuthStateListener)
        if (auth.currentUser?.uid != request.uid) {
            stopTransfer(showResult = false)
            return START_NOT_STICKY
        }
        notificationJob = scope.launch {
            request.state.collect { state ->
                if (state.success == null) manager.notify(RUNNING_ID, notification(request))
                delay(900L)
            }
        }
        val operation = scope.launch {
            try {
                if (request.state.value.cancelRequested) throw CancellationException()
                val updated = download(request)
                val complete = withContext(Dispatchers.IO) {
                    OfflineInventory.isComplete(applicationContext, request.work.pkg)
                }
                request.finish(complete, updated)
            } catch (cancelled: CancellationException) {
                request.finish(false)
                throw cancelled
            } catch (error: Exception) {
                AppLog.w(TAG, "Manual download failed", error)
                request.finish(false)
            } finally {
                stopTransfer(showResult = !request.state.value.cancelRequested &&
                    FirebaseAuth.getInstance().currentUser?.uid == request.uid)
            }
        }
        worker = operation
        scope.launch {
            val state = request.state.first { it.cancelRequested || it.success != null }
            if (state.cancelRequested && state.success == null) operation.cancel()
        }
        return START_NOT_STICKY
    }

    private suspend fun download(request: ManualTransfer): Boolean {
        return when (val work = request.work) {
            is ManualDownloadWork.Release -> {
                val installed = ContentReleaseUpdater.install(applicationContext, work.plan) { title, done, total ->
                    request.report(ManualDownloadState(title, percent(done, total), transferred = done, total = total))
                }
                check(installed.version == work.plan.version)
                work.plan.pendingBytes > 0
            }
            is ManualDownloadWork.Legacy -> {
                val tracker = DownloadProgressTracker().apply {
                    reset(0L, work.estimatedBytes)
                    completeIndex()
                }
                val result = withApprovedNetwork(work.allowCellular) {
                    ManualUpdateManager.checkAndUpdateForPackage(applicationContext, work.pkg) { event ->
                        if (event is ManualUpdateManager.Event.Downloading) {
                            synchronized(tracker) {
                                tracker.updateManual(event.itemIndex, event.itemCount, event.progress01, event.bytesTransferred)
                                request.report(ManualDownloadState(
                                    event.what, tracker.percent(), (event.progress01 * 100).toInt().coerceIn(0, 100)
                                ))
                            }
                        }
                    }
                }
                check(!result.hasErrors && !result.forceBlocked && !work.indexesFailed)
                work.indexUpdated || result.downloadedCount > 0
            }
        }
    }

    private suspend fun <T> withApprovedNetwork(allowCellular: Boolean, block: suspend () -> T): T {
        if (allowCellular) return block()
        val connectivity = getSystemService(ConnectivityManager::class.java)
        fun isCellular(caps: NetworkCapabilities?): Boolean =
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        check(!isCellular(connectivity.getNetworkCapabilities(connectivity.activeNetwork)))
        val job = requireNotNull(currentCoroutineContext()[Job])
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (isCellular(capabilities)) job.cancel(CancellationException("Mobile data was not approved"))
            }
        }
        connectivity.registerDefaultNetworkCallback(listener)
        try {
            return block()
        } finally {
            connectivity.unregisterNetworkCallback(listener)
        }
    }

    private fun percent(done: Long, total: Long): Int? =
        total.takeIf { it > 0 }?.let { (done.toDouble() / it * 100).toInt().coerceIn(0, 99) }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopTransfer(showResult = true)
    }

    private fun stopTransfer(showResult: Boolean) {
        val request = transfer ?: return
        transfer = null
        val running = worker
        worker = null
        request.finish(false)
        running?.cancel()
        notificationJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        try {
            if (showResult) manager.notify(FINISHED_ID, notification(request))
        } finally {
            stopSelf()
        }
    }

    override fun onDestroy() {
        authListener?.let { FirebaseAuth.getInstance().removeAuthStateListener(it) }
        transfer?.finish(false)
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(request: ManualTransfer): Notification {
        val state = request.state.value
        val intent = Intent(this, StartupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ID, request.id)
        }
        val open = PendingIntent.getActivity(this, RUNNING_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val detail = when {
            state.cancelRequested -> getString(R.string.manual_background_cancelling)
            state.success == true -> getString(
                if (state.updated) R.string.startup_downloads_complete else R.string.startup_manuals_up_to_date
            )
            state.success == false -> getString(R.string.manual_background_interrupted)
            !state.downloading -> getString(R.string.startup_checking_updates)
            else -> state.title ?: getString(R.string.manual_background_preparing)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.manual_background_notification, request.work.pkg.name))
            .setContentText(detail)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(state.success == null)
            .setAutoCancel(state.success != null)
            .apply {
                if (state.success == null) {
                    setProgress(100, state.percent ?: 0, state.percent == null)
                    state.percent?.let { setSubText(getString(R.string.manual_background_percent, it)) }
                    if (state.transferred != null && state.total != null && state.total > 0) {
                        setStyle(NotificationCompat.BigTextStyle().bigText(getString(
                            R.string.manual_background_bytes, detail,
                            Formatter.formatFileSize(this@ManualDownloadService, state.transferred),
                            Formatter.formatFileSize(this@ManualDownloadService, state.total)
                        )))
                    }
                }
            }.build()
    }

    internal companion object {
        const val EXTRA_ID = "manual_download_id"
        private const val CHANNEL = "manual_downloads"
        private const val RUNNING_ID = 8201
        private const val FINISHED_ID = 8202
        private const val TAG = "ManualDownloadService"
        private var current: ManualTransfer? = null

        @MainThread
        fun find(uid: String, pkg: Pkg?, id: String? = null): ManualTransfer? =
            current?.takeIf { it.uid == uid && (pkg == null || it.work.pkg == pkg) &&
                if (id != null) it.id == id else it.state.value.success == null }

        @MainThread
        fun start(context: Context, request: ManualTransfer): ManualTransfer {
            val previous = current
            if (previous != null && previous.state.value.success == null) {
                if (previous.uid == request.uid && previous.work.pkg == request.work.pkg) return previous
                return request.also { it.finish(false) }
            }
            current = request
            try {
                ContextCompat.startForegroundService(context, Intent(context, ManualDownloadService::class.java)
                    .putExtra(EXTRA_ID, request.id))
            } catch (error: RuntimeException) {
                AppLog.w(TAG, "Unable to enqueue manual download", error)
                request.finish(false)
            }
            return request
        }
    }
}
