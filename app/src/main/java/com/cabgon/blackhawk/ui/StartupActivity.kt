package com.cabgon.blackhawk.ui

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.cabgon.blackhawk.CrashDiagnostics
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.ai.update.AppUpdateManager
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.content.releases.ContentReleaseStore
import com.cabgon.blackhawk.content.releases.ContentReleaseUpdater
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.network.StartupNetworkReader
import com.cabgon.blackhawk.data.network.StartupNetworkState
import com.cabgon.blackhawk.data.network.StartupNetworkStatus
import com.cabgon.blackhawk.data.user.AuthMigrationCoordinator
import com.cabgon.blackhawk.data.user.AuthStateCleaner
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.DeviceBindingVerifier
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.databinding.ActivityStartupBinding
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.notifications.DeveloperNotificationRegistrar
import com.cabgon.blackhawk.ui.widgets.BackgroundSlideshow
import com.cabgon.blackhawk.util.DownloadProgressTracker
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.Roles
import com.cabgon.blackhawk.util.SessionFlags
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

class StartupActivity : AppCompatActivity() {

    private lateinit var b: ActivityStartupBinding

    private var readyToEnter = false
    private val downloadProgress = DownloadProgressTracker()
    private var manualTransfer: ManualTransfer? = null
    private val requestDownloadNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { minimizeWithDownload() }
    private val requestDeveloperNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    private val introAnimationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        startStartupFlow(intent.getBooleanExtra(EXTRA_FORCE_UPDATE_VERIFICATION, false))
    }
    private var updateJob: Job? = null
    private var startupNetworkJob: Job? = null
    private var updateGeneration = 0
    private var downloadProblemDialog: AlertDialog? = null

    private var splashStartAtMs = 0L
    private var splashCanExit = false
    private var splashReleaseJob: Job? = null
    private var forceUpdateVerification = false
    private var startupFlowStarted = false


    private val db by lazy { FirebaseFirestore.getInstance() }

    companion object {
        const val EXTRA_FORCE_SELECT_PKG = "force_select_pkg"
        const val EXTRA_FORCE_UPDATE_VERIFICATION = "force_update_verification"
        const val MIN_SPLASH_DURATION_MS = 1500L
        const val SPLASH_CONTENT_HOLD_MS = 0L
        const val SPLASH_EXIT_ANIM_MS = 360L
        const val ACCESS_CHECK_TIMEOUT_MS = 5_500L
        const val APP_CHECK_TIMEOUT_MS = 5_500L
        const val STARTUP_NETWORK_CHECK_TIMEOUT_MS = 4_000L
        const val STARTUP_NETWORK_RETRY_DELAY_MS = 300L
        const val STARTUP_NETWORK_MAX_ATTEMPTS = 3
        const val MIN_USABLE_STARTUP_DOWNLINK_KBPS = 512
        const val AI_UPDATE_TIMEOUT_MS = 120_000L
        const val DOWNLOAD_PREFLIGHT_TIMEOUT_MS = 15_000L
        const val RELEASE_CHECK_TIMEOUT_MS = 60_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchingAfterAuthentication =
            intent.getBooleanExtra(EXTRA_FORCE_UPDATE_VERIFICATION, false)
        splashStartAtMs = SystemClock.elapsedRealtime()
        splashCanExit = launchingAfterAuthentication
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !splashCanExit }
        super.onCreate(savedInstanceState)

        if (!launchingAfterAuthentication) {
            splashScreen.setOnExitAnimationListener { splashScreenViewProvider ->
                if (!ValueAnimator.areAnimatorsEnabled()) {
                    splashScreenViewProvider.remove()
                    return@setOnExitAnimationListener
                }
                splashScreenViewProvider.view.animate()
                    .alpha(0f)
                    .scaleX(1.06f)
                    .scaleY(1.06f)
                    .setDuration(SPLASH_EXIT_ANIM_MS)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { splashScreenViewProvider.remove() }
                    .start()
            }
        }

        if (shouldShowIntroAnimation(savedInstanceState)) {
            navigateAfterSplash {
                if (!isFinishing && !isDestroyed) {
                    introAnimationLauncher.launch(
                        Intent(this, IntroAnimationActivity::class.java)
                    )
                }
            }
            return
        }

        startStartupFlow(launchingAfterAuthentication, savedInstanceState)
    }

    private fun showPreviousCrashReport() {
        val report = CrashDiagnostics.read(this) ?: return
        AlertDialog.Builder(this)
            .setTitle("Cierre inesperado detectado")
            .setMessage(report.take(12_000))
            .setPositiveButton("Compartir") { _, _ ->
                startActivity(
                    Intent.createChooser(
                        CrashDiagnostics.shareIntent(report),
                        "Compartir informe de crash",
                    ),
                )
            }
            .setNegativeButton("Cerrar", null)
            .setNeutralButton("Borrar", null)
            .setOnDismissListener { CrashDiagnostics.clear(this) }
            .show()
    }

    private fun startStartupFlow(
        launchingAfterAuthentication: Boolean,
        savedInstanceState: Bundle? = null,
    ) {
        if (startupFlowStarted) return
        startupFlowStarted = true
        forceUpdateVerification = launchingAfterAuthentication
        val currentUser = FirebaseAuth.getInstance().currentUser
        if (prepareAuthMigration(hasAuthenticatedSession = currentUser != null)) {
            // Keep the Firebase session only long enough to identify the account.
            // LoginActivity signs it out, requires the password once, and the
            // migration is completed only after claimDevice succeeds.
            Prefs.clearLastMainSection(this)
            Prefs.clearLastPdfState(this)
            navigateAfterSplash {
                startActivity(Intent(this, LoginActivity::class.java).apply {
                    putExtra(LoginActivity.EXTRA_REQUIRE_CREDENTIALS, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        if (currentUser == null || !SessionFlags.loginCompleted) {
            // These values are only for returning from the launcher while this
            // process is alive. A new process must start at Consultas after the
            // required biometric/password authentication.
            Prefs.clearLastMainSection(this)
            Prefs.clearLastPdfState(this)
            navigateAfterSplash {
                startActivity(Intent(this, LoginActivity::class.java).apply {
                    putExtra(LoginActivity.EXTRA_PROCESS_BIOMETRIC_LOCK, !SessionFlags.loginCompleted)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        // An existing installation from before device binding has no local key yet.
        // Require a normal login so the approved account can claim this installation
        // instead of treating the migration as a suspended account.
        if (!DeviceBindingStore(this).hasKey()) {
            navigateAfterSplash {
                startActivity(Intent(this, LoginActivity::class.java).apply {
                    putExtra(LoginActivity.EXTRA_REQUIRE_CREDENTIALS, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        val forceSelect = intent.getBooleanExtra(EXTRA_FORCE_SELECT_PKG, false)
        val transferId = savedInstanceState?.getString(ManualDownloadService.EXTRA_ID)
            ?: intent.getStringExtra(ManualDownloadService.EXTRA_ID)
        val selectedPackage = Prefs.getPackage(this)?.let { name ->
            PackageManager.Pkg.entries.firstOrNull { it.name == name }
        }
        val existingTransfer = if (DeviceBindingStore(this).isBoundTo(currentUser.uid)) {
            ManualDownloadService.find(currentUser.uid, selectedPackage, transferId)
        } else null
        if (SessionFlags.startupCompleted && !forceSelect && existingTransfer == null) {
            if (DeviceBindingStore(this).isBoundTo(currentUser.uid)) {
                goMainDirectNoStartup()
            } else {
                DeviceBindingVerifier.verify(
                    context = this,
                    uid = currentUser.uid,
                    allowClaim = false,
                    onSuccess = { if (!isFinishing && !isDestroyed) goMainDirectNoStartup() },
                    onFailure = { if (!isFinishing && !isDestroyed) goToLoginAfterBindingFailure() }
                )
            }
            return
        }

        b = ActivityStartupBinding.inflate(layoutInflater)
        WindowCompat.enableEdgeToEdge(window)
        applyBrandSystemBars()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(b.root)
        showPreviousCrashReport()
        b.startupScroll.applySafeAreaPadding()
        lifecycle.addObserver(BackgroundSlideshow(b.imgBgA, b.imgBgB))
        scheduleSplashRelease()

        showProgressUi("Validando acceso…")

        b.btnIads.isEnabled = false
        b.btnSikorsky.isEnabled = false
        b.btnEnter.isEnabled = false

        b.btnDownloadInBackground.setOnClickListener {
            val transfer = manualTransfer ?: return@setOnClickListener
            if (transfer.state.value.success != null || transfer.state.value.cancelRequested) return@setOnClickListener
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PERMISSION_GRANTED
            ) {
                requestDownloadNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                minimizeWithDownload()
            }
        }
        b.btnCancelManualDownload.setOnClickListener {
            val transfer = manualTransfer ?: return@setOnClickListener
            if (FirebaseAuth.getInstance().currentUser?.uid == transfer.uid) {
                transfer.requestCancellation()
            }
        }
        if (existingTransfer != null) {
            setEnterToMain()
            updateJob = lifecycleScope.launch { observeManualTransfer(existingTransfer) }
        } else {
            startStartupNetworkCheck(forceUpdateVerification, currentUser.uid)
        }

    }

    override fun onSaveInstanceState(outState: Bundle) {
        manualTransfer?.let { outState.putString(ManualDownloadService.EXTRA_ID, it.id) }
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun goMainDirectNoStartup() {
        registerDeveloperNotifications(requestPermission = false)
        navigateAfterSplash {
            val restoreLastPdf = Prefs.getLastPdfState(this) != null
            val intent = Intent(this, MainActivity::class.java).apply {
                // MainActivity is singleTask. Reuse the existing task when the user
                // taps the launcher icon while the process is still alive; clearing
                // the task here recreated MainActivity and reset the selected section.
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                if (restoreLastPdf) {
                    putExtra(MainActivity.EXTRA_RESTORE_LAST_PDF, true)
                }
            }
            startActivity(intent)
            finish()
        }
    }

    private fun goToLoginAfterBindingFailure() {
        AuthStateCleaner.clear(this, clearBiometrics = false)
        SessionFlags.loginCompleted = false
        startActivity(Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }


    private fun shouldShowIntroAnimation(savedInstanceState: Bundle?): Boolean {
        if (savedInstanceState != null) return false
        if (intent.getBooleanExtra(EXTRA_FORCE_UPDATE_VERIFICATION, false)) return false
        return intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
    }

    private fun scheduleSplashRelease() {
        if (splashCanExit) return

        splashReleaseJob?.cancel()
        splashReleaseJob = lifecycleScope.launch {
            val elapsed = SystemClock.elapsedRealtime() - splashStartAtMs
            val remaining = (MIN_SPLASH_DURATION_MS + SPLASH_CONTENT_HOLD_MS - elapsed)
                .coerceAtLeast(0L)
            if (remaining > 0L) delay(remaining.milliseconds)
            splashCanExit = true
        }
    }

    private fun navigateAfterSplash(action: () -> Unit) {
        splashReleaseJob?.cancel()
        lifecycleScope.launch {
            val elapsed = SystemClock.elapsedRealtime() - splashStartAtMs
            val remaining = (MIN_SPLASH_DURATION_MS - elapsed).coerceAtLeast(0L)
            if (remaining > 0L) delay(remaining.milliseconds)
            splashCanExit = true
            delay(70.milliseconds)
            if (!isFinishing && !isDestroyed) {
                action()
            }
        }
    }

    private fun verifyAccessThenContinue(
        uid: String,
        forceUpdateVerification: Boolean = false
    ) {
        lifecycleScope.launch {
            val doc = try {
                withTimeoutOrNull(ACCESS_CHECK_TIMEOUT_MS.milliseconds) {
                    db.collection("users").document(uid).get(Source.SERVER).await()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (isPermissionDenied(e)) {
                    goSuspended()
                    return@launch
                }
                null
            }

            if (doc == null) {
                if (UserSessionStore(this@StartupActivity).getProfile() != null) {
                    continueOfflineFlow()
                    return@launch
                }

                navigateAfterSplash {
                    startActivity(Intent(this@StartupActivity, PendingApprovalActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    })
                    finish()
                }
                return@launch
            }

            if (!doc.exists() || !UserSessionStore(this@StartupActivity).saveProfileFromDocument(doc, uid)) {
                goSuspended()
                return@launch
            }

            val status = doc.getString("status")?.trim()?.lowercase() ?: ""

            when (status) {
                "approved" -> DeviceBindingVerifier.verify(
                    context = this@StartupActivity,
                    uid = uid,
                    allowClaim = false,
                    onSuccess = { if (!isFinishing && !isDestroyed) continueApprovedFlow(forceUpdateVerification) },
                    onFailure = { if (!isFinishing && !isDestroyed) goToLoginAfterBindingFailure() }
                )
                "rejected" -> {
                    navigateAfterSplash {
                        startActivity(Intent(this@StartupActivity, RejectedActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                }
                "suspended" -> goSuspended()
                else -> {
                    navigateAfterSplash {
                        startActivity(Intent(this@StartupActivity, PendingApprovalActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                }
            }
        }
    }

    private fun continueApprovedFlow(
        forceUpdateVerification: Boolean = false
    ) {
        registerDeveloperNotifications(requestPermission = true)
        setEnterToMain()

        val forceSelect = intent.getBooleanExtra(EXTRA_FORCE_SELECT_PKG, false)
        val savedPkgName = Prefs.getPackage(this)

        if (!forceSelect && !savedPkgName.isNullOrBlank()) {
            val pkg = runCatching { PackageManager.Pkg.valueOf(savedPkgName) }.getOrNull()
            if (pkg != null) {
                autoContinueWithPkg(pkg, forceUpdateVerification)
                return
            }
        }

        showSelectionUi()
        b.btnIads.isEnabled = true
        b.btnSikorsky.isEnabled = true

        b.btnIads.setOnClickListener { startWithPkg(PackageManager.Pkg.IADS) }
        b.btnSikorsky.setOnClickListener { startWithPkg(PackageManager.Pkg.SIKORSKY) }
    }

    private fun continueOfflineFlow() {
        val session = UserSessionStore(this)
        val cachedProfile = session.getProfile()

        if (cachedProfile == null) {
            navigateAfterSplash {
                startActivity(Intent(this, PendingApprovalActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
        if (currentUid == null || cachedProfile.uid != currentUid ||
            !DeviceBindingStore(this).isBoundTo(currentUid)) {
            AuthStateCleaner.clear(this, clearBiometrics = false)
            navigateAfterSplash {
                startActivity(Intent(this@StartupActivity, LoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        val cachedStatus = cachedProfile.status.lowercase()
        if (cachedStatus != "approved") {
            goToLoginAfterBindingFailure()
            return
        }

        registerDeveloperNotifications(requestPermission = true)

        if (!session.hasFreshOfflineValidation()) {
            AuthStateCleaner.clear(this, clearBiometrics = false)

            showProgressUi("Necesitas conexión para validar acceso.")
            lifecycleScope.launch {
                delay(600.milliseconds)
                navigateAfterSplash {
                    startActivity(Intent(this@StartupActivity, LoginActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    })
                    finish()
                }
            }
            return
        }

        if (FirebaseAuth.getInstance().currentUser == null) {
            AuthStateCleaner.clear(this, clearBiometrics = false)
            navigateAfterSplash {
                startActivity(Intent(this, LoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            return
        }

        b.btnEnter.setOnClickListener {
            if (!readyToEnter) return@setOnClickListener
            goMain()
        }

        val forceSelect = intent.getBooleanExtra(EXTRA_FORCE_SELECT_PKG, false)
        val savedPkgName = Prefs.getPackage(this)

        showProgressUi("Modo offline: acceso limitado…")

        lifecycleScope.launch {
            delay(250.milliseconds)

            if (!forceSelect && !savedPkgName.isNullOrBlank()) {
                val pkg = runCatching { PackageManager.Pkg.valueOf(savedPkgName) }.getOrNull()
                if (pkg != null) {
                    showEnterUi()
                    return@launch
                }
            }

            showSelectionUi()
            b.selectionBlock.visibility = View.VISIBLE
            b.btnIads.isEnabled = true
            b.btnSikorsky.isEnabled = true

            b.btnIads.setOnClickListener { startWithPkgOffline(PackageManager.Pkg.IADS) }
            b.btnSikorsky.setOnClickListener { startWithPkgOffline(PackageManager.Pkg.SIKORSKY) }
        }
    }

    private fun goSuspended() {
        AuthStateCleaner.clear(this)

        navigateAfterSplash {
            startActivity(Intent(this, SuspendedActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        splashReleaseJob?.cancel()
        updateJob?.cancel()
        startupNetworkJob?.cancel()
        downloadProblemDialog?.dismiss()
    }

    private fun goMain(restorePdf: Boolean = true) {
        SessionFlags.startupCompleted = true
        val restoreLastPdf = restorePdf && Prefs.getLastPdfState(this) != null

        val intent = Intent(this@StartupActivity, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            if (restoreLastPdf) {
                putExtra(MainActivity.EXTRA_RESTORE_LAST_PDF, true)
            }
        }
        startActivity(intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                R.anim.fade_in,
                R.anim.fade_out
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        }

        finish()
    }

    private fun showSelectionUi() {
        readyToEnter = false
        hideManualDownloadProgress()

        b.selectionBlock.visibility = View.VISIBLE
        b.centerBlock.visibility = View.GONE

        b.pbOta.visibility = View.GONE
        b.txtOtaStatus.visibility = View.GONE
        b.txtBrandTitle.visibility = View.GONE
        b.btnEnter.visibility = View.GONE
    }

    private fun showProgressUi(msg: String) {
        readyToEnter = false
        hideManualDownloadProgress()

        b.selectionBlock.visibility = View.GONE
        b.centerBlock.visibility = View.VISIBLE

        b.pbOta.visibility = View.VISIBLE
        b.txtOtaStatus.visibility = View.VISIBLE
        b.txtOtaStatus.text = msg

        b.txtBrandTitle.visibility = View.GONE
        b.btnEnter.visibility = View.GONE
    }

    private fun showEnterUi(warning: String? = null) {
        readyToEnter = true
        hideManualDownloadProgress()

        b.selectionBlock.visibility = View.GONE
        b.centerBlock.visibility = View.VISIBLE

        b.pbOta.visibility = View.GONE
        b.txtOtaStatus.visibility = if (warning == null) View.GONE else View.VISIBLE
        if (warning != null) b.txtOtaStatus.text = warning

        b.txtBrandTitle.visibility = View.VISIBLE
        b.btnEnter.visibility = View.VISIBLE
        b.btnEnter.isEnabled = true
        b.btnEnter.text = getString(R.string.entrar)

        if (ValueAnimator.areAnimatorsEnabled()) {
            b.txtBrandTitle.alpha = 0f
            b.btnEnter.alpha = 0f
            b.txtBrandTitle.animate().alpha(1f).setDuration(220).start()
            b.btnEnter.animate().alpha(1f).setDuration(260).start()
        } else {
            b.txtBrandTitle.animate().cancel()
            b.btnEnter.animate().cancel()
            b.txtBrandTitle.alpha = 1f
            b.btnEnter.alpha = 1f
        }
    }

    private fun updateAiDownloadProgress(event: AiUpdateManager.Event.Downloading) {
        downloadProgress.updateIndex(event.progress01)
        val percent = (event.progress01.coerceIn(0f, 1f) * 100f).roundToInt()

        b.manualProgressBlock.visibility = View.VISIBLE
        b.txtManualTotalProgress.text = getString(
            R.string.startup_manual_total_progress,
            combinedDownloadPercent()
        )
        b.txtManualItemProgress.text = getString(
            R.string.startup_manual_item_progress,
            event.what,
            percent
        )
        b.progressManualTotal.setProgressCompat(combinedDownloadPercent(), true)
        b.progressManualItem.setProgressCompat(percent, true)
    }

    private fun markAiDownloadComplete() {
        downloadProgress.completeIndex()
        renderTotalDownloadProgress()
    }

    private fun combinedDownloadPercent(): Int {
        return downloadProgress.percent()
    }

    private fun renderTotalDownloadProgress() {
        if (b.manualProgressBlock.visibility != View.VISIBLE) return
        val percent = combinedDownloadPercent()
        b.txtManualTotalProgress.text = getString(R.string.startup_manual_total_progress, percent)
        b.progressManualTotal.setProgressCompat(percent, true)
    }

    private fun hideManualDownloadProgress() {
        if (!::b.isInitialized) return
        b.manualProgressBlock.visibility = View.GONE
        b.btnDownloadInBackground.visibility = View.GONE
        b.btnCancelManualDownload.visibility = View.GONE
        b.txtManualTotalProgress.visibility = View.VISIBLE
        b.progressManualTotal.visibility = View.VISIBLE
        b.progressManualTotal.progress = 0
        b.progressManualItem.visibility = View.VISIBLE
        b.progressManualItem.progress = 0
    }

    private fun autoContinueWithPkg(
        pkg: PackageManager.Pkg,
        forceUpdateVerification: Boolean = false
    ) {
        runPackageUpdates(pkg, forceUpdateVerification)
    }

    private fun startWithPkg(pkg: PackageManager.Pkg) {
        if (Prefs.getPackage(this) != pkg.name) {
            Prefs.clearLastPdfState(this)
        }
        Prefs.setPackage(this, pkg.name)
        b.btnIads.isEnabled = false
        b.btnSikorsky.isEnabled = false
        runPackageUpdates(pkg, forceUpdateVerification = true)
    }

    private fun runPackageUpdates(pkg: PackageManager.Pkg, forceUpdateVerification: Boolean) {
        downloadProblemDialog?.dismiss()
        updateJob?.cancel()
        val generation = ++updateGeneration
        showProgressUi(getString(R.string.startup_checking_updates))
        downloadProgress.reset()

        updateJob = lifecycleScope.launch {
            val hadCompletePackage = withContext(Dispatchers.IO) {
                OfflineInventory.isComplete(applicationContext, pkg)
            }
            try {
                if (!hasInternet(applicationContext)) {
                    showDownloadProblem(pkg, getString(R.string.startup_downloads_offline))
                    return@launch
                }

                // An optional content-download decision must never bypass a mandatory APK update.
                val appCheck = withTimeoutOrNull(APP_CHECK_TIMEOUT_MS.milliseconds) {
                    AppUpdateManager.check(applicationContext)
                }
                if (appCheck == null) {
                    showDownloadProblem(pkg, getString(R.string.startup_download_check_failed), allowEnter = false)
                    return@launch
                }
                if (appCheck.updateRequired) {
                    navigateAfterSplash {
                        startActivity(Intent(this@StartupActivity, UpdateRequiredActivity::class.java))
                        finish()
                    }
                    return@launch
                }

                if (!forceUpdateVerification && hadCompletePackage &&
                    isConnectionLikelySlow(applicationContext)) {
                    skipRemoteUpdatesForWeakConnection()
                    return@launch
                }

                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@launch goToLoginAfterBindingFailure()
                ManualDownloadService.find(uid, pkg)?.let {
                    observeManualTransfer(it)
                    return@launch
                }

                // A release snapshot owns one coherent manual catalog and both search indexes.
                // Never run the independent legacy updaters on top of an active snapshot.
                val releaseStore = ContentReleaseStore(applicationContext.filesDir)
                val activeRelease = withContext(Dispatchers.IO) {
                    // Payload damage must not prevent the coordinator from repairing the
                    // same immutable release. Readers continue to reject an invalid snapshot.
                    runCatching { releaseStore.active(pkg) }.getOrNull()
                }
                val releaseOffer = try {
                    withTimeout(RELEASE_CHECK_TIMEOUT_MS) {
                        ContentReleaseUpdater.offer(applicationContext, pkg)
                    }
                } catch (_: TimeoutCancellationException) {
                    if (activeRelease != null) {
                        showEnterUi("No se pudo comprobar contenido nuevo; se conserva la versión instalada.")
                    } else {
                        showDownloadProblem(pkg, getString(R.string.startup_download_timeout))
                    }
                    return@launch
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (activeRelease != null) {
                        showEnterUi("No se pudo comprobar contenido nuevo; se conserva la versión instalada.")
                    } else {
                        showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
                    }
                    return@launch
                }
                if (releaseOffer == null && activeRelease == null && withContext(Dispatchers.IO) {
                        releaseStore.activeIdentity(pkg) != null
                    }) {
                    // An installed snapshot that needs repair cannot be replaced by a mix of
                    // legacy artifacts when the coordinated release is unavailable remotely.
                    showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete), allowEnter = false)
                    return@launch
                }
                if (releaseOffer != null || activeRelease != null) {
                    var releasePlan: ContentReleaseUpdater.Plan? = null
                    if (releaseOffer != null) {
                        try {
                            // Read and validate the release metadata before showing a
                            // confirmation. The published size includes files that may
                            // already be cached on this device.
                            val prepared = withTimeoutOrNull(RELEASE_CHECK_TIMEOUT_MS.milliseconds) {
                                ContentReleaseUpdater.prepare(applicationContext, releaseOffer)
                            } ?: throw IllegalStateException("La preparación del release OTA excedió el tiempo permitido.")
                            if (prepared.pendingBytes == 0L) {
                                // Locally staged content still requires validation and atomic publication,
                                // but it must not produce a misleading download dialog.
                                if (!resumeWithSameUser(uid)) return@launch
                                val installed = ContentReleaseUpdater.install(applicationContext, prepared)
                                check(installed.version == prepared.version)
                                val completeRelease = withContext(Dispatchers.IO) {
                                    OfflineInventory.isComplete(applicationContext, pkg)
                                }
                                if (!completeRelease) {
                                    showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
                                } else {
                                    showEnterUi(getString(R.string.startup_manuals_up_to_date))
                                }
                                return@launch
                            }
                            releasePlan = prepared
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (activeRelease != null) {
                                showEnterUi("No se pudo preparar el contenido nuevo; se conserva la versión instalada.")
                            } else {
                                showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
                            }
                            return@launch
                        }
                    }
                    val pendingBytes = releasePlan?.pendingBytes ?: 0L
                    val releaseDownloadPlan = DownloadPlan(0L, 0L, pendingBytes)
                    downloadProgress.reset(pendingBytes, 0L)
                    val cellularAtConsent = isCellularConnection(applicationContext)
                    val approved = if (pkg == PackageManager.Pkg.IADS && pendingBytes > 0L) {
                        confirmIadsOfflineDownload(releaseDownloadPlan)
                    } else if (cellularAtConsent && pendingBytes > 0L) {
                        askToUseCellularData(pendingBytes)
                    } else {
                        true
                    }
                    if (!approved) {
                        showEnterUi(getString(R.string.startup_downloads_skipped))
                        return@launch
                    }
                    var cellularApproved = approved && cellularAtConsent && pendingBytes > 0L
                    if (!cellularApproved && pendingBytes > 0L && isCellularConnection(applicationContext)) {
                        cellularApproved = askToUseCellularData(pendingBytes)
                        if (!cellularApproved) {
                            showEnterUi(getString(R.string.startup_downloads_skipped))
                            return@launch
                        }
                    }
                    if (cellularApproved) releaseOffer?.approveCellularDownloads()
                    if (releasePlan != null) {
                        // The network may have changed while the metadata was verified.
                        if (!cellularApproved && isCellularConnection(applicationContext)) {
                            cellularApproved = askToUseCellularData(releasePlan.pendingBytes)
                            if (!cellularApproved) {
                                showEnterUi(getString(R.string.startup_downloads_skipped))
                                return@launch
                            }
                        }
                        if (cellularApproved) releaseOffer?.approveCellularDownloads()
                        startManualTransfer(
                            uid,
                            ManualDownloadWork.Release(releasePlan),
                            keepPreviousRelease = activeRelease != null
                        )
                        return@launch
                    }
                    val completeRelease = withContext(Dispatchers.IO) {
                        OfflineInventory.isComplete(applicationContext, pkg)
                    }
                    if (!resumeWithSameUser(uid)) return@launch
                    if (!completeRelease) {
                        showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
                        return@launch
                    }
                    showEnterUi(getString(R.string.startup_manuals_up_to_date))
                    return@launch
                }

                // The short cellular estimate can expire while hashing the IADS library.
                // Check actual work first. Never treat a timeout as permission to download.
                val indexCheck = if (pkg == PackageManager.Pkg.IADS) {
                    withTimeoutOrNull(AI_UPDATE_TIMEOUT_MS.milliseconds) {
                        AiUpdateManager.checkForPackage(applicationContext, pkg)
                    } ?: run {
                        showDownloadProblem(pkg, getString(R.string.startup_download_timeout))
                        return@launch
                    }
                } else null
                if (indexCheck?.forceBlocked == true) {
                    showDownloadProblem(pkg, getString(R.string.startup_mandatory_update_failed), allowEnter = false)
                    return@launch
                }
                val plan = if (indexCheck != null) {
                    try {
                        DownloadPlan.verifiedIads(indexCheck.pendingIndex) {
                            ManualUpdateManager.verifyForStartup(applicationContext, pkg)
                        }
                    } catch (_: TimeoutCancellationException) {
                        if (resumeWithSameUser(uid)) {
                            showDownloadProblem(pkg, getString(R.string.startup_download_timeout))
                        }
                        return@launch
                    }
                } else {
                    estimateSikorskyDownloadPlan()
                }
                if (!resumeWithSameUser(uid)) return@launch
                downloadProgress.reset(plan.indexBytes, plan.manualBytes)
                val consentOnCellular = isCellularConnection(applicationContext)
                val needsConsent = when {
                    indexCheck != null -> plan.needsIadsConsent
                    plan.totalBytes == 0L -> false
                    else -> consentOnCellular
                }
                if (needsConsent) {
                    val approved = if (indexCheck != null) confirmIadsOfflineDownload(plan)
                        else askToUseCellularData(plan.totalBytes)
                    if (!approved) {
                        showEnterUi(getString(R.string.startup_downloads_skipped))
                        return@launch
                    }
                }
                var approvedCellular = needsConsent && consentOnCellular
                if (indexCheck?.pendingIndex != null) {
                    // Wi-Fi may have disconnected while the IADS dialog was open.
                    if (!approvedCellular && isCellularConnection(applicationContext)) {
                        approvedCellular = askToUseCellularData(plan.totalBytes)
                        if (!approvedCellular) {
                            showEnterUi(getString(R.string.startup_downloads_skipped))
                            return@launch
                        }
                    }
                    if (!resumeWithSameUser(uid)) return@launch
                }

                val runAiUpdate: suspend () -> AiUpdateManager.Result = {
                    AiUpdateManager.checkAndUpdateForPackage(applicationContext, pkg) { event ->
                        runOnUiThread {
                            if (generation == updateGeneration && !isFinishing && !isDestroyed) {
                                handleAiDownloadEvent(event)
                            }
                        }
                    }
                }
                val aiResult = if (indexCheck != null && indexCheck.pendingIndex == null) {
                    indexCheck
                } else if (hadCompletePackage) {
                    withTimeoutOrNull(AI_UPDATE_TIMEOUT_MS.milliseconds) { runAiUpdate() }
                } else {
                    runAiUpdate()
                }
                if (aiResult == null) {
                    showDownloadProblem(pkg, getString(R.string.startup_download_timeout))
                    return@launch
                }
                if (aiResult.forceBlocked) {
                    showDownloadProblem(
                        pkg,
                        getString(R.string.startup_mandatory_update_failed),
                        allowEnter = false
                    )
                    return@launch
                }
                val aiFailed = aiResult.events.any { it is AiUpdateManager.Event.Error }
                if (!aiFailed) markAiDownloadComplete()

                showProgressUi(getString(R.string.startup_checking_updates))
                val action = try {
                    ManualStartup.resolve(
                        estimate = plan.manualBytes,
                        indexesFailed = aiFailed,
                        verify = {
                            // IADS already verified every PDF, including unknown-size repairs.
                            if (indexCheck != null) plan.manualBytes
                            else ManualUpdateManager.verifyForStartup(applicationContext, pkg)
                        },
                        inventoryComplete = {
                            withContext(Dispatchers.IO) { OfflineInventory.isComplete(applicationContext, pkg) }
                        }
                    )
                } catch (_: TimeoutCancellationException) {
                    if (resumeWithSameUser(uid)) {
                        showDownloadProblem(pkg, getString(R.string.startup_download_timeout))
                    }
                    return@launch
                }
                if (!resumeWithSameUser(uid)) return@launch
                val pendingBytes = when (action) {
                    ManualStartup.Ready -> {
                        showEnterUi(getString(
                            if (aiResult.updatedIndex) R.string.startup_downloads_complete
                            else R.string.startup_manuals_up_to_date
                        ))
                        return@launch
                    }
                    ManualStartup.Incomplete -> {
                        showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
                        return@launch
                    }
                    is ManualStartup.Download -> action.bytes
                }
                // Sikorsky may discover a missing PDF after a zero-byte estimate.
                if (plan.manualBytes == 0L) approvedCellular = false
                if (!approvedCellular && isCellularConnection(applicationContext)) {
                    approvedCellular = askToUseCellularData(pendingBytes)
                    if (!approvedCellular) {
                        showEnterUi(getString(R.string.startup_downloads_skipped))
                        return@launch
                    }
                }

                startManualTransfer(uid, ManualDownloadWork.Legacy(
                    pkg = pkg,
                    estimatedBytes = pendingBytes,
                    indexesFailed = aiFailed,
                    indexUpdated = aiResult.updatedIndex,
                    allowCellular = approvedCellular
                ))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
            }
        }
    }

    private fun handleAiDownloadEvent(event: AiUpdateManager.Event) {
        when (event) {
            is AiUpdateManager.Event.Downloading -> updateAiDownloadProgress(event)
            is AiUpdateManager.Event.Applied, is AiUpdateManager.Event.UpToDate -> markAiDownloadComplete()
            else -> Unit
        }
        b.txtOtaStatus.text = when (event) {
            is AiUpdateManager.Event.Checking -> getString(R.string.startup_checking_updates)
            is AiUpdateManager.Event.ChannelSelected -> getString(R.string.startup_ota_channel, event.channel)
            is AiUpdateManager.Event.Downloading -> getString(R.string.startup_downloading, event.what)
            is AiUpdateManager.Event.Verifying -> getString(R.string.startup_verifying, event.what)
            is AiUpdateManager.Event.Applied -> getString(R.string.startup_updated, event.what)
            is AiUpdateManager.Event.UpToDate -> getString(R.string.startup_up_to_date, event.what)
            is AiUpdateManager.Event.Skipped -> event.reason
            is AiUpdateManager.Event.Error -> getString(R.string.startup_update_error, event.what, event.message)
        }
    }

    private fun setEnterToMain() {
        b.btnEnter.setOnClickListener { if (readyToEnter) goMain() }
    }

    private fun minimizeWithDownload() {
        val transfer = manualTransfer ?: return
        if (transfer.state.value.success != null || transfer.state.value.cancelRequested) return
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            Toast.makeText(this, R.string.manual_background_notifications_off, Toast.LENGTH_LONG).show()
        }
        moveTaskToBack(true)
    }

    private suspend fun resumeWithSameUser(uid: String): Boolean = lifecycle.withResumed {
        val sameUser = FirebaseAuth.getInstance().currentUser?.uid == uid
        if (!sameUser) goToLoginAfterBindingFailure()
        sameUser
    }

    private suspend fun startManualTransfer(
        uid: String,
        work: ManualDownloadWork,
        keepPreviousRelease: Boolean = false
    ) {
        if (!resumeWithSameUser(uid)) return
        val transfer = ManualDownloadService.find(uid, work.pkg)
            ?: ManualDownloadService.start(applicationContext, ManualTransfer(uid, work, keepPreviousRelease))
        observeManualTransfer(transfer)
    }

    private suspend fun observeManualTransfer(transfer: ManualTransfer) {
        manualTransfer = transfer
        b.txtOtaStatus.visibility = View.VISIBLE
        val terminal = transfer.state.first { state ->
            if (state.success == null) b.renderManualTransfer(state, ::formatDataSize)
            state.success != null
        }
        val pkg = transfer.work.pkg
        val complete = terminal.success == true
        lifecycle.withResumed {
            if (FirebaseAuth.getInstance().currentUser?.uid != transfer.uid) {
                manualTransfer = null
                goToLoginAfterBindingFailure()
            } else if (terminal.cancelRequested) {
                manualTransfer = null
                goMain(restorePdf = false)
            } else if (complete) {
                showEnterUi(getString(if (terminal.updated) R.string.startup_downloads_complete
                    else R.string.startup_manuals_up_to_date))
            } else if (transfer.keepPreviousRelease) {
                showEnterUi(getString(R.string.manual_background_previous_retained))
            } else {
                showDownloadProblem(pkg, getString(R.string.startup_downloads_incomplete))
            }
        }
        manualTransfer = null
    }

    private fun showDownloadProblem(pkg: PackageManager.Pkg, message: String, allowEnter: Boolean = true) {
        if (isFinishing || isDestroyed) return
        hideManualDownloadProgress()
        b.pbOta.visibility = View.GONE
        b.txtOtaStatus.visibility = View.VISIBLE
        b.txtOtaStatus.text = message
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.startup_download_problem_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.startup_download_retry) { _, _ ->
                runPackageUpdates(pkg, forceUpdateVerification = true)
            }
        if (allowEnter) {
            builder.setNegativeButton(R.string.entrar) { _, _ ->
                showEnterUi(getString(R.string.startup_downloads_incomplete))
            }
        }
        downloadProblemDialog?.dismiss()
        downloadProblemDialog = builder.show()
    }

    private fun startWithPkgOffline(pkg: PackageManager.Pkg) {
        if (Prefs.getPackage(this) != pkg.name) {
            Prefs.clearLastPdfState(this)
        }
        Prefs.setPackage(this, pkg.name)
        b.btnIads.isEnabled = false
        b.btnSikorsky.isEnabled = false
        showProgressUi("Modo offline: listo para entrar…")
        lifecycleScope.launch {
            delay(250.milliseconds)
            showEnterUi()
        }
    }

    private suspend fun skipRemoteUpdatesForWeakConnection() {
        showProgressUi("Conexión lenta/inestable: omitiendo actualizaciones…")
        delay(250.milliseconds)
        showEnterUi()
    }

    private fun startStartupNetworkCheck(
        forceUpdateVerification: Boolean,
        uid: String
    ) {
        startupNetworkJob?.cancel()
        startupNetworkJob = lifecycleScope.launch {
            showProgressUi(getString(R.string.startup_network_checking))
            when (awaitStartupNetworkStatus(applicationContext).state) {
                StartupNetworkState.ONLINE -> {
                    verifyAccessThenContinue(uid, forceUpdateVerification)
                }
                StartupNetworkState.OFFLINE -> continueOfflineFlow()
                StartupNetworkState.UNKNOWN -> showStartupNetworkRetryUi(
                    forceUpdateVerification,
                    uid
                )
            }
        }
    }

    private fun showStartupNetworkRetryUi(
        forceUpdateVerification: Boolean,
        uid: String
    ) {
        readyToEnter = false
        hideManualDownloadProgress()

        b.selectionBlock.visibility = View.GONE
        b.centerBlock.visibility = View.VISIBLE
        b.pbOta.visibility = View.GONE
        b.txtOtaStatus.visibility = View.VISIBLE
        b.txtOtaStatus.text = getString(R.string.startup_network_unknown)
        b.txtBrandTitle.visibility = View.GONE
        b.btnEnter.visibility = View.VISIBLE
        b.btnEnter.text = getString(R.string.startup_network_retry)
        b.btnEnter.isEnabled = true
        b.btnEnter.alpha = 1f
        b.btnEnter.setOnClickListener {
            startStartupNetworkCheck(forceUpdateVerification, uid)
        }
    }

    private suspend fun awaitStartupNetworkStatus(ctx: Context): StartupNetworkStatus {
        return withTimeoutOrNull(STARTUP_NETWORK_CHECK_TIMEOUT_MS.milliseconds) {
            var latest = StartupNetworkStatus(
                state = StartupNetworkState.UNKNOWN,
                estimatedDownKbps = 0,
                isLikelySlow = false
            )
            repeat(STARTUP_NETWORK_MAX_ATTEMPTS) { attempt ->
                latest = readStartupNetworkStatus(ctx)
                if (latest.state != StartupNetworkState.UNKNOWN ||
                    attempt == STARTUP_NETWORK_MAX_ATTEMPTS - 1
                ) {
                    return@withTimeoutOrNull latest
                }
                delay(STARTUP_NETWORK_RETRY_DELAY_MS.milliseconds)
            }
            latest
        } ?: StartupNetworkStatus(
            state = StartupNetworkState.UNKNOWN,
            estimatedDownKbps = 0,
            isLikelySlow = false
        )
    }

    private fun readStartupNetworkStatus(ctx: Context): StartupNetworkStatus =
        StartupNetworkReader.read(ctx, MIN_USABLE_STARTUP_DOWNLINK_KBPS)

    private fun isConnectionLikelySlow(ctx: Context): Boolean {
        return readStartupNetworkStatus(ctx).isLikelySlow
    }

    /**
     * Returns true until the one-time device/credential migration for this release
     * completes after a successful claimDevice call.
     */
    private fun prepareAuthMigration(hasAuthenticatedSession: Boolean): Boolean {
        if (!Prefs.AUTH_MIGRATION_ENABLED) return false

        val targetVersion = Prefs.AUTH_MIGRATION_VERSION_CODE
        val pendingVersion = Prefs.getPendingAuthResetVersion(this)
        val completedVersion = Prefs.getCompletedAuthMigrationVersion(this)
        val bindingStore = DeviceBindingStore(this)
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
            ?: UserSessionStore(this).getProfile()?.uid
        val isBound = currentUid?.let(bindingStore::isBoundTo) ?: bindingStore.hasAnyBinding()
        return AuthMigrationCoordinator(
            markPending = { Prefs.setPendingAuthResetVersion(this, it) },
            markComplete = { Prefs.markAuthMigrationComplete(this, it) }
        ).requiresCredentials(targetVersion, pendingVersion, completedVersion,
            hasAuthenticatedSession, isBound)
    }

    private fun hasInternet(ctx: Context): Boolean {
        return readStartupNetworkStatus(ctx).state == StartupNetworkState.ONLINE
    }

    private fun isCellularConnection(ctx: Context): Boolean {
        return runCatching {
            val cm = ctx.getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    private suspend fun estimateSikorskyDownloadPlan(): DownloadPlan {
        val pkg = PackageManager.Pkg.SIKORSKY
        return try {
            coroutineScope {
                val index = async {
                    withTimeoutOrNull(DOWNLOAD_PREFLIGHT_TIMEOUT_MS.milliseconds) {
                        AiUpdateManager.estimatePendingDownloadBytes(applicationContext, pkg)
                    }
                }
                val manuals = async {
                    // Only estimate up front when a size is needed for consent. On Wi-Fi,
                    // Sikorsky can check the files once, after the index update.
                    if (!isCellularConnection(applicationContext)) {
                        return@async null
                    }
                    withTimeoutOrNull(DOWNLOAD_PREFLIGHT_TIMEOUT_MS.milliseconds) {
                        ManualUpdateManager.estimatePendingDownloadBytes(applicationContext, pkg)
                    }
                }
                DownloadPlan(index.await(), manuals.await())
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DownloadPlan(null, null)
        }
    }

    private suspend fun confirmIadsOfflineDownload(plan: DownloadPlan): Boolean {
        val message = plan.iadsConfirmationMessage(this, ::formatDataSize) ?: return true
        val cellular = if (isCellularConnection(applicationContext)) {
            "\n\n" + getString(R.string.startup_iads_offline_cellular)
        } else ""
        return askDownloadConfirmation(R.string.startup_iads_offline_download_title, message + cellular)
    }

    private suspend fun askToUseCellularData(bytes: Long?): Boolean =
        askDownloadConfirmation(
            R.string.startup_cellular_download_title,
            if (bytes == null) getString(R.string.startup_cellular_download_unknown)
            else getString(R.string.startup_cellular_download_message, formatDataSize(bytes))
        )

    private suspend fun askDownloadConfirmation(title: Int, message: String): Boolean =
        suspendCancellableCoroutine { cont ->
            var dialog: AlertDialog? = null
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    if (cont.isActive) cont.resume(false)
                    return@runOnUiThread
                }

                dialog = AlertDialog.Builder(this)
                    .setTitle(title)
                    .setMessage(message)
                    .setNegativeButton(R.string.startup_cellular_download_cancel) { _, _ ->
                        if (cont.isActive) cont.resume(false)
                    }
                    .setPositiveButton(R.string.startup_cellular_download_continue) { _, _ ->
                        if (cont.isActive) cont.resume(true)
                    }
                    .setOnCancelListener {
                        if (cont.isActive) cont.resume(false)
                    }
                    .create()
                    .also {
                        it.setCanceledOnTouchOutside(false)
                        it.show()
                    }
            }

            cont.invokeOnCancellation {
                runOnUiThread { dialog?.dismiss() }
            }
        }

    private fun formatDataSize(bytes: Long): String =
        android.text.format.Formatter.formatFileSize(this, bytes)

    private fun isPermissionDenied(e: Exception): Boolean {
        val fe = e as? FirebaseFirestoreException ?: return false
        return fe.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }

    private fun registerDeveloperNotifications(requestPermission: Boolean) {
        val profile = UserSessionStore(this).getProfile() ?: return
        if (profile.status != "approved" || !Roles.isAtLeast(profile.role, Roles.ADMIN)) return

        DeveloperNotificationRegistrar.registerIfNotificationRecipient(this)
        if (!requestPermission || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PERMISSION_GRANTED
        ) return

        val preferences = getSharedPreferences("developer_notifications", Context.MODE_PRIVATE)
        if (preferences.getBoolean("permission_prompted", false)) return
        preferences.edit { putBoolean("permission_prompted", true) }
        requestDeveloperNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
