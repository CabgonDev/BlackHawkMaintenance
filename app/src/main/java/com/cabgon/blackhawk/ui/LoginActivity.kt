package com.cabgon.blackhawk.ui

import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.text.method.KeyListener
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.AuthStateCleaner
import com.cabgon.blackhawk.data.user.BiometricCredentialStore
import com.cabgon.blackhawk.data.user.CorruptBiometricCredentialsException
import com.cabgon.blackhawk.data.user.DeviceBindingFailure
import com.cabgon.blackhawk.data.user.DeviceBindingStore
import com.cabgon.blackhawk.data.user.DeviceBindingVerifier
import com.cabgon.blackhawk.data.user.DeviceRecoveryPolicy
import com.cabgon.blackhawk.data.user.DeviceResetReceipt
import com.cabgon.blackhawk.data.user.LoginBiometricState
import com.cabgon.blackhawk.data.user.LoginDestinationPolicy
import com.cabgon.blackhawk.data.user.LoginFlowPolicy
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.ui.widgets.BackgroundSlideshow
import com.cabgon.blackhawk.ui.widgets.PasswordEditText
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.LogoutBus
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.SessionFlags
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.material.snackbar.Snackbar
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import kotlin.time.Duration.Companion.milliseconds

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore
    private lateinit var session: UserSessionStore
    private lateinit var biometricCredentials: BiometricCredentialStore
    private lateinit var biometricState: LoginBiometricState
    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var cbEnableBiometrics: CheckBox
    private lateinit var btnBiometricLogin: Button
    private lateinit var btnLogin: Button
    private lateinit var tvGoRegister: TextView
    private lateinit var tvForgetUser: TextView
    private lateinit var loginContent: View
    private lateinit var loginProgress: View
    private lateinit var tvLoginStatus: TextView
    private lateinit var tvLoginStatusDetail: TextView
    private lateinit var loginStatusSpinner: View
    private lateinit var loginStatusSuccess: View
    private var statusTransitionJob: Job? = null
    private var profileStatusStageJob: Job? = null
    private var profileStatusStageReady: CompletableDeferred<Unit>? = null
    private var statusStageStartedAt = 0L
    private var currentStatusKey: String? = null
    private var pendingEmail: String? = null
    private var pendingPassword: String? = null
    private var signedInWithBiometrics = false
    private var processBiometricLock = false
    private var biometricLockUiHidden = false
    private var requireCredentials = false
    private var emailLocked = false
    private var editableEmailKeyListener: KeyListener? = null
    private var emailLockNotice: Snackbar? = null
    private var passwordVisible = false
    private var deviceDialog: AlertDialog? = null

    companion object {
        const val STATUS_STAGE_MIN_MS = 1500L
        const val EXTRA_PROCESS_BIOMETRIC_LOCK = "process_biometric_lock"
        const val EXTRA_REQUIRE_CREDENTIALS = "require_credentials"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.enableEdgeToEdge(window)
        applyBrandSystemBars()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        biometricState = ViewModelProvider(this)[LoginBiometricState::class.java]
        processBiometricLock = biometricState.processRequiresLogin || !SessionFlags.loginCompleted ||
            intent.getBooleanExtra(EXTRA_PROCESS_BIOMETRIC_LOCK, false)
        biometricState.processRequiresLogin = processBiometricLock
        requireCredentials = intent.getBooleanExtra(EXTRA_REQUIRE_CREDENTIALS, false)
        setContentView(R.layout.activity_login)
        findViewById<View>(R.id.loginScroll).applySafeAreaPadding(includeIme = true)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()
        session = UserSessionStore(this)
        biometricCredentials = BiometricCredentialStore(this)

        if (requireCredentials &&
            biometricState.signInTask == null && biometricState.validatingUid == null &&
            biometricState.operation == null) {
            AuthStateCleaner.clear(this, clearSavedEmail = false, clearBiometrics = false)
        }

        lifecycle.addObserver(
            BackgroundSlideshow(findViewById(R.id.slideA), findViewById(R.id.slideB))
        )

        val currentUser = auth.currentUser

        etEmail = findViewById(R.id.etEmail)
        etPassword = findViewById(R.id.etPassword)
        cbEnableBiometrics = findViewById(R.id.cbEnableBiometrics)
        btnBiometricLogin = findViewById(R.id.btnBiometricLogin)
        btnLogin = findViewById(R.id.btnLogin)
        tvGoRegister = findViewById(R.id.tvGoRegister)
        tvForgetUser = findViewById(R.id.tvForgetUser)
        loginContent = findViewById(R.id.loginContent)
        loginProgress = findViewById(R.id.loginProgress)
        loginProgress.applySafeAreaPadding(includeIme = true)
        tvLoginStatus = findViewById(R.id.tvLoginStatus)
        tvLoginStatusDetail = findViewById(R.id.tvLoginStatusDetail)
        loginStatusSpinner = findViewById(R.id.loginStatusSpinner)
        loginStatusSuccess = findViewById(R.id.loginStatusSuccess)
        etEmail.setText(Prefs.getLoginEmail(this).orEmpty())
        editableEmailKeyListener = etEmail.keyListener
        updateEmailLock(etEmail.text.isNotBlank() && DeviceBindingStore(this).hasAnyBinding())
        etEmail.setOnClickListener {
            if (emailLocked && emailLockNotice?.isShownOrQueued != true) {
                emailLockNotice = Snackbar.make(
                    loginContent, R.string.correo_vinculado_aviso, Snackbar.LENGTH_LONG
                ).setTextMaxLines(4)
                    .setBackgroundTint(ContextCompat.getColor(this, R.color.login_status_surface))
                    .setTextColor(ContextCompat.getColor(this, R.color.login_status_text))
                    .also { it.show() }
            }
        }
        configurePasswordToggle()

        val biometricAvailable = BiometricManager.from(this)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        if (biometricAvailable) cbEnableBiometrics.visibility = View.VISIBLE
        val hasBiometricCredentials = biometricCredentials.hasCredentials()
        if (hasBiometricCredentials) cbEnableBiometrics.isChecked = true
        if (requireCredentials && hasBiometricCredentials) {
            // Reconfirm the biometric enrollment after the one-time password login.
            // The old encrypted credential remains available if the user cancels.
            biometricState.credentialsNeedRefresh = true
        }
        if (biometricAvailable && hasBiometricCredentials) {
            btnBiometricLogin.visibility = View.VISIBLE
        }
        if (requireCredentials) {
            // The migration must be completed with the account password. Existing
            // biometric material remains stored and can be used after this one-time step.
            btnBiometricLogin.visibility = View.GONE
        }

        // Do not draw the form in the first frame while the process-lock prompt opens.
        val promptOnStart = LoginFlowPolicy.shouldPromptBiometrics(
            processBiometricLock, requireCredentials, biometricAvailable, hasBiometricCredentials,
            autoPromptSuppressed = SessionFlags.suppressBiometricAutoPromptAfterLogout
        )
        if (promptOnStart || biometricState.operation == LoginBiometricState.Operation.LOGIN) {
            loginContent.visibility = View.INVISIBLE
            biometricLockUiHidden = true
        }

        btnBiometricLogin.setOnClickListener { authenticateBiometricLogin() }

        btnLogin.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString()

            if (email.isEmpty() || password.isEmpty()) {
                Toast.makeText(this, "Ingresa correo y contraseña", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            signIn(email, password)
        }

        tvGoRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        tvForgetUser.setOnClickListener { forgetSavedUser() }

        val pendingOperation = biometricState.operation
        if (pendingOperation != null) {
            when (pendingOperation) {
                LoginBiometricState.Operation.LOGIN -> authenticateBiometricLogin(startPrompt = false)
                LoginBiometricState.Operation.ENROLL -> {
                    val email = biometricState.email
                    val password = biometricState.password
                    if (email != null && password != null) {
                        authenticateForCredentialSave(email, password, startPrompt = false)
                    } else {
                        biometricState.clearPrompt()
                        revealLoginContentAfterBiometric()
                    }
                }
                LoginBiometricState.Operation.RELEASE -> authenticateBiometricForDeviceRelease(startPrompt = false)
            }
            return
        }

        biometricState.deviceNotice?.let {
            showDeviceNotice(it)
            return
        }
        if (biometricState.releaseInProgress || biometricState.resetTask != null) {
            setLoginLoading(true)
            return
        }

        val signInTask = biometricState.signInTask
        val validatingUid = biometricState.validatingUid
        if (signInTask != null || validatingUid != null) {
            signedInWithBiometrics = biometricState.signedInWithBiometrics
            pendingEmail = biometricState.email
            pendingPassword = biometricState.password
            setLoginLoading(true)
            if (signInTask != null) observeSignIn(signInTask)
            else if (validatingUid != null) {
                if (biometricState.offlineBiometricProof && !hasValidatedInternet()) {
                    if (canUnlockOffline(biometricState.email.orEmpty())) showWelcomeAndContinue()
                    else failClosedToLogin("Conectate a una red para validar tu acceso.")
                } else {
                    verifyUserStatusAndRoute(validatingUid)
                }
            }
            return
        }

        if (currentUser != null && !processBiometricLock && !requireCredentials) {
            verifyUserStatusAndRoute(currentUser.uid)
            return
        }

        if (promptOnStart) {
            btnBiometricLogin.post { authenticateBiometricLogin() }
        }
    }

    override fun onStart() {
        super.onStart()
        biometricState.releaseSignInTask?.let(::observeReleaseSignIn)
        biometricState.releaseTask?.let(::observeDeviceRelease)
        biometricState.resetTask?.let(::observeDeviceReset)
    }

    private fun goSuspended() {
        setLoginLoading(false)
        AuthStateCleaner.clear(this)
        startActivity(Intent(this, SuspendedActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private fun verifyUserStatusAndRoute(uid: String) {
        setLoginLoading(true)

        profileStatusStageJob?.cancel()
        val profileStageReady = CompletableDeferred<Unit>()
        profileStatusStageReady = profileStageReady
        val elapsed = if (statusStageStartedAt == 0L) {
            STATUS_STAGE_MIN_MS
        } else {
            SystemClock.elapsedRealtime() - statusStageStartedAt
        }
        val remaining = (STATUS_STAGE_MIN_MS - elapsed).coerceAtLeast(0L)
        profileStatusStageJob = lifecycleScope.launch {
            delay(remaining.milliseconds)
            if (!isActive) return@launch
            showLoginStatus(
                title = getString(R.string.iniciando_sesion),
                detail = getString(R.string.verificando_perfil),
                loading = true
            )
            profileStageReady.complete(Unit)
        }

        // Profile lookup starts while the status stages continue animating.
        loadUserStatusAndRoute(uid)
    }

    private fun loadUserStatusAndRoute(uid: String) {
        db.collection("users").document(uid)
            .get(Source.SERVER)
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                if (!doc.exists()) {
                    failClosedToLogin("Perfil no encontrado.")
                    return@addOnSuccessListener
                }

                if (!session.saveProfileFromDocument(doc, uid)) {
                    failClosedToLogin("Perfil inválido o incompleto.")
                    return@addOnSuccessListener
                }

                // ✅ IMPORTANTE:
                // NO limpiamos LogoutBus al abrir LoginActivity.
                // Si el usuario viene de un logout, puede llegar un PERMISSION_DENIED tardío
                // del listener de MainActivity (porque ya hicimos signOut) y disparar el kick
                // hacia SuspendedActivity.
                // La bandera se limpia hasta que YA verificamos al usuario y vamos a rutear.
                LogoutBus.endLogout()

                val status = doc.getString("status")?.trim()?.lowercase() ?: ""

                when (status) {
                    "approved" -> {
                        DeviceBindingVerifier.verify(
                            context = this,
                            uid = uid,
                            resetRequestId = DeviceRecoveryPolicy.approvedResetId(
                                doc.getString("deviceBindingReset.status"),
                                doc.getString("deviceBindingReset.requestId"),
                                signedInWithBiometrics,
                                !pendingPassword.isNullOrBlank()
                            ),
                            onSuccess = {
                                // claimDevice is the commit point for the migration. If it
                                // fails, the pending marker stays in place and the next
                                // launch will require credentials again.
                                Prefs.markAuthMigrationComplete(
                                    this,
                                    Prefs.AUTH_MIGRATION_VERSION_CODE
                                )
                                if (!isFinishing && !isDestroyed) showWelcomeAndContinue()
                            },
                            onFailure = {
                                if (!isFinishing && !isDestroyed) handleDeviceBindingFailure(uid, it)
                            }
                        )
                    }
                    "rejected" -> {
                        setLoginLoading(false)
                        startActivity(Intent(this, RejectedActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                    "suspended" -> {
                        goSuspended()
                    }
                    else -> { // pending
                        setLoginLoading(false)
                        startActivity(Intent(this, PendingApprovalActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                }
            }
            .addOnFailureListener {
                failClosedToLogin("No se pudo validar el perfil. Intenta de nuevo.")
            }
    }

    private fun handleDeviceBindingFailure(uid: String, error: Exception) {
        val sameAccount = auth.currentUser?.uid == uid
        val details = DeviceBindingVerifier.resetDetails(error)
        val folio = details?.get("resetFolio") as? String
        val resetStatus = details?.get("resetStatus") as? String
        if (resetStatus == "pending" && !folio.isNullOrBlank()) {
            finishDeviceAttempt(getString(R.string.device_reset_pending, folio))
            return
        }
        if (resetStatus == "approved") {
            finishDeviceAttempt(getString(R.string.device_reset_retry))
            return
        }
        val message = when (resetStatus) {
            "expired" -> getString(R.string.device_reset_expired)
            "rejected" -> getString(R.string.device_reset_was_rejected)
            else -> DeviceBindingVerifier.userFacingMessage(error, getString(R.string.device_validation_failed))
        }
        val reason = DeviceBindingVerifier.reason(error)
        val canRecover = DeviceRecoveryPolicy.canOfferRecovery(
            DeviceBindingVerifier.errorCode(error), signedInWithBiometrics,
            !pendingPassword.isNullOrBlank(), reason
        )
        if (!sameAccount || !canRecover || error !is DeviceBindingFailure) {
            val needsPassword = signedInWithBiometrics &&
                DeviceRecoveryPolicy.canOfferRecovery(
                    errorCode = DeviceBindingVerifier.errorCode(error),
                    biometricLogin = false,
                    hasPassword = true,
                    failureReason = reason
                )
            finishDeviceAttempt(
                if (needsPassword) "$message\n\n${getString(R.string.device_reset_use_password)}" else message
            )
            return
        }

        val canReinstall = reason == "different-device-already-bound" && error.operation == "claim"
        val explanation = if (canReinstall) R.string.recuperar_dispositivo_mensaje else R.string.device_reset_explanation
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.recuperar_dispositivo_titulo)
            .setMessage("$message\n\n${getString(explanation)}")
            .setNegativeButton(R.string.cancelar) { _, _ -> failClosedToLogin() }
            .setOnCancelListener { failClosedToLogin() }
            .setPositiveButton(R.string.device_reset_action) { _, _ ->
                if (auth.currentUser?.uid != uid) {
                    failClosedToLogin(getString(R.string.device_reset_failed))
                } else if (biometricState.resetTask == null) {
                    val task = DeviceBindingVerifier.requestReset(applicationContext, uid, error.diagnosticId)
                    biometricState.resetTask = task
                    observeDeviceReset(task)
                }
            }
        if (canReinstall) {
            dialog.setNeutralButton(R.string.recuperar_dispositivo_action) { _, _ ->
                recoverSameDevice(uid)
            }
        }
        deviceDialog = dialog.show()
    }

    private fun recoverSameDevice(uid: String) {
        setLoginLoading(true)
        DeviceBindingVerifier.rebind(
            context = applicationContext,
            uid = uid,
            onSuccess = {
                if (!isFinishing && !isDestroyed && auth.currentUser?.uid == uid) {
                    Prefs.markAuthMigrationComplete(this, Prefs.AUTH_MIGRATION_VERSION_CODE)
                    showWelcomeAndContinue()
                }
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) handleDeviceBindingFailure(uid, it)
            }
        )
    }

    private fun observeDeviceReset(task: Task<DeviceResetReceipt>) {
        setLoginLoading(true)
        tvLoginStatus.text = getString(R.string.enviando_solicitud)
        tvLoginStatusDetail.text = getString(R.string.device_validation_title)
        task.addOnCompleteListener(this) { result ->
            if (isFinishing || isDestroyed || biometricState.resetTask !== task) return@addOnCompleteListener
            biometricState.resetTask = null
            val message = if (result.isSuccessful) {
                val receipt = result.result
                val label = if (receipt.approved) R.string.device_reset_approved else R.string.device_reset_pending
                getString(label, receipt.requestId.take(8).uppercase())
            } else {
                val fallback = getString(R.string.device_reset_failed)
                result.exception?.let { DeviceBindingVerifier.userFacingMessage(it, fallback) } ?: fallback
            }
            // A receipt never grants access, even if the admin approved a simultaneous retry.
            finishDeviceAttempt(message)
        }
    }

    private fun finishDeviceAttempt(message: String) {
        failClosedToLogin()
        biometricState.deviceNotice = message
        showDeviceNotice(message)
    }

    private fun showDeviceNotice(message: String) {
        revealLoginContentAfterBiometric()
        deviceDialog = AlertDialog.Builder(this)
            .setTitle(R.string.device_validation_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { biometricState.deviceNotice = null }
            .show()
    }

    private fun failClosedToLogin(message: String? = null) {
        if (isFinishing || isDestroyed) return
        AuthStateCleaner.clear(this, clearBiometrics = false)
        pendingEmail = null
        pendingPassword = null
        signedInWithBiometrics = false
        biometricState.clearLoginAttempt()
        etPassword.text.clear()
        revealLoginContentAfterBiometric()
        setLoginLoading(false)
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showWelcomeAndContinue() {
        val profileStageReady = profileStatusStageReady
        lifecycleScope.launch {
            profileStageReady?.await()
            if (!isActive) return@launch

            runAfterLoginStatusMinimum {
                showLoginStatus(
                    title = getString(R.string.bienvenido),
                    detail = getString(R.string.acceso_autorizado),
                    loading = false
                )
                statusTransitionJob = lifecycleScope.launch {
                    delay(STATUS_STAGE_MIN_MS.milliseconds)
                    if (isActive) continueAfterApprovedLogin()
                }
            }
        }
    }

    private fun continueAfterApprovedLogin() {
        SessionFlags.loginCompleted = true
        SessionFlags.suppressBiometricAutoPromptAfterLogout = false
        val email = pendingEmail
        val password = pendingPassword
        pendingEmail = null
        pendingPassword = null
        biometricState.clearLoginAttempt()
        etPassword.text.clear()
        if (email != null) {
            Prefs.setLoginEmail(this, email)
            updateEmailLock(DeviceBindingStore(this).hasAnyBinding())
        }

        if (email == null || password == null) {
            goToStartup()
            return
        }

        if (signedInWithBiometrics) {
            signedInWithBiometrics = false
            SessionFlags.biometricUnlockCompleted = true
            goToStartup(forceUpdateVerification = true)
            return
        }

        if (LoginFlowPolicy.shouldOfferBiometricEnrollment(
                cbEnableBiometrics.isChecked, email, password,
                biometricCredentials.hasCredentials(), biometricState.credentialsNeedRefresh
            )) {
            authenticateForCredentialSave(email, password)
        } else {
            if (!cbEnableBiometrics.isChecked) biometricCredentials.clear()
            goToStartup()
        }
    }

    private fun authenticateForCredentialSave(email: String, password: String, startPrompt: Boolean = true) {
        hideLoginStatus(animate = false)
        val cipher = if (!startPrompt) null else try {
            try {
                biometricCredentials.prepareEncryption()
            } catch (error: Exception) {
                if (!invalidateBiometricsIfUnusable(error)) throw error
                biometricCredentials.prepareEncryption()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "No se pudo preparar el acceso biométrico.", Toast.LENGTH_LONG).show()
            goToStartup()
            return
        }
        biometricState.operation = LoginBiometricState.Operation.ENROLL
        biometricState.email = email
        biometricState.password = password

        val prompt = createBiometricPrompt(onSuccess = {
            try {
                biometricCredentials.save(it, email, password)
                biometricState.credentialsNeedRefresh = false
                SessionFlags.biometricUnlockCompleted = true
                Toast.makeText(this, "Acceso con huella habilitado.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                AppLog.e("LoginActivity", "No se pudo guardar la credencial biométrica", e)
                SessionFlags.biometricUnlockCompleted = true
                Toast.makeText(this, "No se pudo guardar el acceso biométrico.", Toast.LENGTH_LONG).show()
            }
            goToStartup()
        }, onError = {
            SessionFlags.biometricUnlockCompleted = true
            Toast.makeText(this, "No se habilitó la huella. Puedes continuar con tu sesión.", Toast.LENGTH_SHORT).show()
            goToStartup()
        })
        if (!startPrompt) return
        try {
            prompt.authenticate(
                biometricPromptInfo(getString(R.string.biometria_habilitar_titulo)),
                BiometricPrompt.CryptoObject(checkNotNull(cipher))
            )
        } catch (_: Exception) {
            biometricState.clearPrompt()
            SessionFlags.biometricUnlockCompleted = true
            Toast.makeText(this, "No se pudo iniciar la autenticación biométrica.", Toast.LENGTH_LONG).show()
            goToStartup()
        }
    }

    private fun authenticateBiometricLogin(startPrompt: Boolean = true) {
        if (startPrompt && biometricState.operation != null) return
        val cipher = if (!startPrompt) null else try {
            biometricCredentials.prepareDecryption()
        } catch (error: Exception) {
            revealLoginContentAfterBiometric()
            setLoginLoading(false)
            invalidateBiometricsIfUnusable(error)
            Toast.makeText(this, "Vuelve a iniciar sesión con tu contraseña para habilitar la huella.", Toast.LENGTH_LONG).show()
            return
        }
        biometricState.operation = LoginBiometricState.Operation.LOGIN

        val prompt = createBiometricPrompt(onSuccess = { unlockedCipher: Cipher ->
            val credentials = try {
                biometricCredentials.decrypt(unlockedCipher)
            } catch (error: Exception) {
                revealLoginContentAfterBiometric()
                setLoginLoading(false)
                invalidateBiometricsIfUnusable(error)
                Toast.makeText(this, "No se pudieron recuperar las credenciales. Usa tu contraseña.", Toast.LENGTH_LONG).show()
                return@createBiometricPrompt
            }
            etEmail.setText(credentials.first)
            etPassword.text.clear()
            signedInWithBiometrics = true
            if (!hasValidatedInternet()) {
                val currentUser = auth.currentUser
                if (currentUser == null || !canUnlockOffline(credentials.first)) {
                    signedInWithBiometrics = false
                    revealLoginContentAfterBiometric()
                    setLoginLoading(false)
                    Toast.makeText(this, "Conectate a una red para validar tu acceso.", Toast.LENGTH_LONG).show()
                    return@createBiometricPrompt
                }
                // A valid Keystore unlock is the local proof; never refresh the 24h window offline.
                pendingEmail = credentials.first
                pendingPassword = credentials.second
                biometricState.email = credentials.first
                biometricState.password = credentials.second
                biometricState.validatingUid = currentUser.uid
                biometricState.signedInWithBiometrics = true
                biometricState.offlineBiometricProof = true
                setLoginLoading(true)
                showWelcomeAndContinue()
            } else {
                signIn(credentials.first, credentials.second)
            }
        }, onError = {
            revealLoginContentAfterBiometric()
            setLoginLoading(false)
        })
        if (!startPrompt) return
        try {
            prompt.authenticate(
                biometricPromptInfo(getString(R.string.biometria_login_titulo)),
                BiometricPrompt.CryptoObject(checkNotNull(cipher))
            )
        } catch (_: Exception) {
            biometricState.clearPrompt()
            revealLoginContentAfterBiometric()
            setLoginLoading(false)
            Toast.makeText(this, "No se pudo iniciar la autenticación biométrica.", Toast.LENGTH_LONG).show()
        }
    }

    private fun revealLoginContentAfterBiometric() {
        if (!biometricLockUiHidden || !::loginContent.isInitialized) return
        loginContent.visibility = View.VISIBLE
        loginContent.alpha = 1f
        biometricLockUiHidden = false
    }

    private fun hasValidatedInternet(): Boolean = try {
        val cm = getSystemService(ConnectivityManager::class.java)
            ?: throw IllegalStateException("Connectivity service unavailable")
        val network = cm.activeNetwork
        val caps = network?.let(cm::getNetworkCapabilities)
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (_: Exception) {
        // If detection fails, require the online validators rather than trusting a cache.
        true
    }

    private fun canUnlockOffline(email: String): Boolean {
        val currentUser = auth.currentUser ?: return false
        val profile = session.getProfile() ?: return false
        return currentUser.email.equals(email, ignoreCase = true) &&
            profile.uid == currentUser.uid && profile.status == "approved" &&
            DeviceBindingStore(this).isBoundTo(currentUser.uid) &&
            session.hasFreshOfflineValidation()
    }

    private fun invalidateBiometricsIfUnusable(error: Exception): Boolean {
        val permanent = generateSequence<Throwable>(error) { it.cause }.any {
            it is KeyPermanentlyInvalidatedException || it is UnrecoverableKeyException ||
                it is AEADBadTagException || it is CorruptBiometricCredentialsException
        }
        if (!permanent) return false
        biometricCredentials.clear()
        cbEnableBiometrics.isChecked = false
        btnBiometricLogin.visibility = View.GONE
        return true
    }

    private fun createBiometricPrompt(
        onSuccess: (Cipher) -> Unit,
        onError: () -> Unit = {}
    ): BiometricPrompt =
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (isFinishing || isDestroyed) return
                biometricState.clearPrompt()
                val cipher = result.cryptoObject?.cipher
                if (cipher == null) {
                    onError()
                    Toast.makeText(this@LoginActivity, "No se pudo completar la autenticación.", Toast.LENGTH_SHORT).show()
                    return
                }
                onSuccess(cipher)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (isFinishing || isDestroyed) return
                biometricState.clearPrompt()
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                    Toast.makeText(this@LoginActivity, "Autenticación biométrica cancelada o no disponible.", Toast.LENGTH_SHORT).show()
                }
                onError()
            }
        })

    private fun biometricPromptInfo(description: String): BiometricPrompt.PromptInfo =
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("BlackHawk Maintenance")
            .setSubtitle(description)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText(getString(R.string.biometria_prompt_cancelar))
            .build()

    private fun signIn(email: String, password: String) {
        setLoginLoading(true)
        biometricState.email = email
        biometricState.password = password
        biometricState.signedInWithBiometrics = signedInWithBiometrics
        val task = auth.signInWithEmailAndPassword(email, password)
        biometricState.signInTask = task
        observeSignIn(task)
    }

    private fun observeSignIn(signInTask: Task<AuthResult>) {
        signInTask.addOnCompleteListener { task ->
                if (isFinishing || isDestroyed) return@addOnCompleteListener
                biometricState.signInTask = null
                if (!task.isSuccessful) {
                    val exception = task.exception
                    if (signedInWithBiometrics && exception is FirebaseAuthException &&
                        exception.errorCode in setOf(
                            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS"
                        )) {
                        biometricState.credentialsNeedRefresh = true
                    }
                    pendingEmail = null
                    pendingPassword = null
                    etPassword.text.clear()
                    revealLoginContentAfterBiometric()
                    setLoginLoading(false)
                    signedInWithBiometrics = false
                    biometricState.clearLoginAttempt()
                    if (exception is FirebaseAuthException && exception.errorCode == "ERROR_USER_DISABLED") {
                        goSuspended()
                        return@addOnCompleteListener
                    }
                    Toast.makeText(this, "Acceso denegado. Usa tu contraseña.", Toast.LENGTH_SHORT).show()
                    return@addOnCompleteListener
                }
                pendingEmail = biometricState.email
                pendingPassword = biometricState.password
                val uid = auth.currentUser?.uid
                if (uid == null) {
                    failClosedToLogin("No se pudo confirmar la sesión.")
                } else {
                    biometricState.validatingUid = uid
                    verifyUserStatusAndRoute(uid)
                }
            }
    }

    private fun forgetSavedUser() {
        AlertDialog.Builder(this)
            .setTitle("Olvidar usuario")
            .setMessage("Se eliminarán los datos locales y se desvinculará este dispositivo de la cuenta.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Olvidar") { _, _ ->
                beginForgetSavedUser()
            }
            .show()
    }

    private fun beginForgetSavedUser() {
        val currentUid = auth.currentUser?.uid
        if (currentUid != null && SessionFlags.loginCompleted) {
            releaseDeviceAndClearLocally(currentUid)
            return
        }

        val email = etEmail.text.toString().trim()
        val password = etPassword.text.toString()
        if (password.isBlank() && biometricCredentials.hasCredentials()) {
            authenticateBiometricForDeviceRelease()
            return
        }
        if (email.isBlank() || password.isBlank()) {
            Toast.makeText(this, getString(R.string.necesita_autenticarse_para_desvincular), Toast.LENGTH_LONG).show()
            return
        }

        signInForDeviceRelease(email, password)
    }

    private fun authenticateBiometricForDeviceRelease(startPrompt: Boolean = true) {
        if (startPrompt && biometricState.operation != null) return
        val cipher = if (!startPrompt) null else runCatching { biometricCredentials.prepareDecryption() }.getOrElse {
            Toast.makeText(this, getString(R.string.necesita_autenticarse_para_desvincular), Toast.LENGTH_LONG).show()
            return
        }
        biometricState.operation = LoginBiometricState.Operation.RELEASE

        val prompt = createBiometricPrompt(onSuccess = { unlockedCipher ->
            val credentials = runCatching { biometricCredentials.decrypt(unlockedCipher) }.getOrElse {
                Toast.makeText(this, "No se pudieron recuperar las credenciales.", Toast.LENGTH_LONG).show()
                return@createBiometricPrompt
            }
            signInForDeviceRelease(credentials.first, credentials.second)
        }, onError = {})

        if (!startPrompt) return
        runCatching {
            prompt.authenticate(
                biometricPromptInfo(getString(R.string.biometria_login_titulo)),
                BiometricPrompt.CryptoObject(checkNotNull(cipher))
            )
        }.onFailure {
            biometricState.clearPrompt()
            Toast.makeText(this, "No se pudo iniciar la autenticación biométrica.", Toast.LENGTH_LONG).show()
        }
    }

    private fun signInForDeviceRelease(email: String, password: String) {
        val task = auth.signInWithEmailAndPassword(email, password)
        biometricState.releaseSignInTask = task
        observeReleaseSignIn(task)
    }

    private fun observeReleaseSignIn(task: Task<AuthResult>) {
        setLoginLoading(true)
        task.addOnCompleteListener(this) { result ->
            if (isFinishing || isDestroyed) return@addOnCompleteListener
            if (biometricState.releaseSignInTask !== task) return@addOnCompleteListener
            biometricState.releaseSignInTask = null
            etPassword.text.clear()
            val uid = if (result.isSuccessful) result.result.user?.uid else null
            if (uid != null) releaseDeviceAndClearLocally(uid)
            else forgetReleaseFailed("No se pudo confirmar la cuenta.")
        }
    }

    private fun releaseDeviceAndClearLocally(uid: String) {
        biometricState.releaseTask?.let {
            observeDeviceRelease(it)
            return
        }
        val completion = TaskCompletionSource<Unit>()
        biometricState.releaseTask = completion.task
        observeDeviceRelease(completion.task)

        // Finish local cleanup without retaining the Activity; the task survives rotation.
        val appContext = applicationContext
        DeviceBindingVerifier.release(
            context = appContext,
            uid = uid,
            onSuccess = {
                runCatching {
                    DeviceBindingStore(appContext).clearBinding()
                    AuthStateCleaner.clear(appContext, clearSavedEmail = true)
                }.onSuccess {
                    completion.trySetResult(Unit)
                }.onFailure {
                    completion.trySetException(it as? Exception ?: Exception(it))
                }
            },
            onFailure = { completion.trySetException(it) }
        )
    }

    private fun observeDeviceRelease(task: Task<Unit>) {
        setLoginLoading(true)
        tvLoginStatus.text = getString(R.string.desvinculando_dispositivo)
        tvLoginStatusDetail.text = getString(R.string.desvinculando_dispositivo)
        task.addOnCompleteListener(this) { result ->
            if (isFinishing || isDestroyed) return@addOnCompleteListener
            if (biometricState.releaseTask !== task) return@addOnCompleteListener
            biometricState.releaseTask = null
            if (result.isSuccessful) {
                SessionFlags.suppressBiometricAutoPromptAfterLogout = false
                revealLoginContentAfterBiometric()
                etEmail.text.clear()
                etPassword.text.clear()
                cbEnableBiometrics.isChecked = false
                btnBiometricLogin.visibility = View.GONE
                updateEmailLock(false)
                setLoginLoading(false)
                Toast.makeText(this, getString(R.string.dispositivo_desvinculado), Toast.LENGTH_SHORT).show()
            } else {
                forgetReleaseFailed()
            }
        }
    }

    private fun forgetReleaseFailed(message: String = getString(R.string.no_se_pudo_desvincular_dispositivo)) {
        biometricState.releaseSignInTask = null
        biometricState.releaseTask = null
        AuthStateCleaner.clear(this, clearBiometrics = false)
        biometricState.clearLoginAttempt()
        pendingEmail = null
        pendingPassword = null
        etPassword.text.clear()
        revealLoginContentAfterBiometric()
        setLoginLoading(false)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        deviceDialog?.setOnDismissListener(null)
        deviceDialog?.dismiss()
        deviceDialog = null
        super.onDestroy()
        emailLockNotice?.dismiss()
        statusTransitionJob?.cancel()
        profileStatusStageJob?.cancel()
        profileStatusStageReady?.cancel()
        pendingEmail = null
        pendingPassword = null
        if (::etPassword.isInitialized) etPassword.text.clear()
    }

    private fun goToStartup(
        forceUpdateVerification: Boolean = processBiometricLock
    ) {
        val destination = LoginDestinationPolicy.destination(
            forceVerification = forceUpdateVerification,
            hasSelectedPackage = !forceUpdateVerification && !Prefs.getPackage(this).isNullOrBlank()
        )
        when (destination) {
            LoginDestinationPolicy.Destination.VERIFY_UPDATE -> {
                // La huella se valida desde LoginActivity, pero la comprobación OTA
                // y el estado del perfil pertenecen a StartupActivity. Reiniciamos solo este flag de sesión
                // para que StartupActivity no salte directamente a MainActivity.
                hideLoginStatus(animate = false)
                SessionFlags.startupCompleted = false
                startActivity(Intent(this, StartupActivity::class.java).apply {
                    putExtra(StartupActivity.EXTRA_FORCE_UPDATE_VERIFICATION, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
            }
            LoginDestinationPolicy.Destination.MAIN -> {
                // LoginActivity ya terminó la autenticación y la validación del perfil.
                // El paquete también está seleccionado, así que no repetimos StartupActivity
                // (Firestore + OTA + espera del botón Entrar) después de la animación final.
                hideLoginStatus(animate = false)
                SessionFlags.startupCompleted = true
                startActivity(Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
            }
            LoginDestinationPolicy.Destination.PACKAGE_SELECTION -> {
                // Primer acceso o instalación sin paquete configurado: todavía se necesita
                // StartupActivity para que el usuario seleccione IADS/SIKORSKY.
                setLoginLoading(false)
                startActivity(Intent(this, StartupActivity::class.java))
            }
        }
        finish()
    }

    private fun setLoginLoading(loading: Boolean) {
        if (loading) {
            statusTransitionJob?.cancel()
            showLoginStatus(
                title = getString(R.string.iniciando_sesion),
                detail = getString(R.string.validando_credenciales),
                loading = true
            )
        } else {
            hideLoginStatus()
        }
        if (::loginProgress.isInitialized) {
            loginProgress.isClickable = loading
        }
        if (::btnLogin.isInitialized) btnLogin.isEnabled = !loading
        if (::btnBiometricLogin.isInitialized) btnBiometricLogin.isEnabled = !loading
        if (::cbEnableBiometrics.isInitialized) cbEnableBiometrics.isEnabled = !loading
        if (::etEmail.isInitialized) etEmail.isEnabled = !loading
        if (::etPassword.isInitialized) etPassword.isEnabled = !loading
        if (::tvGoRegister.isInitialized) tvGoRegister.isEnabled = !loading
        if (::tvForgetUser.isInitialized) tvForgetUser.isEnabled = !loading
    }

    private fun updateEmailLock(locked: Boolean) {
        emailLocked = locked
        etEmail.keyListener = if (locked) null else editableEmailKeyListener
        etEmail.isFocusable = !locked
        etEmail.isFocusableInTouchMode = !locked
        etEmail.isCursorVisible = !locked
        etEmail.isLongClickable = !locked
        etEmail.showSoftInputOnFocus = !locked
        etEmail.importantForAutofill = if (locked) View.IMPORTANT_FOR_AUTOFILL_NO else View.IMPORTANT_FOR_AUTOFILL_AUTO
        etEmail.alpha = if (locked) 0.82f else 1f
        if (!locked) emailLockNotice?.dismiss()
    }

    private fun configurePasswordToggle() {
        updatePasswordToggleIcon()
        val passwordField = etPassword as PasswordEditText
        passwordField.setOnTouchListener { _, event ->
            if (event.action != MotionEvent.ACTION_UP ||
                event.x < passwordField.width - passwordField.compoundPaddingEnd
            ) {
                return@setOnTouchListener false
            }

            passwordField.performClick()
            passwordVisible = !passwordVisible
            val selection = passwordField.selectionStart.coerceAtLeast(0)
            passwordField.inputType = if (passwordVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            val textLength = passwordField.text?.length ?: 0
            passwordField.setSelection(selection.coerceAtMost(textLength))
            updatePasswordToggleIcon()
            true
        }
    }

    private fun updatePasswordToggleIcon() {
        val icon = AppCompatResources.getDrawable(this, R.drawable.ic_visibility_24)
            ?.mutate()
            ?: return
        DrawableCompat.setTint(icon, Color.WHITE)
        etPassword.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null)
        etPassword.contentDescription = getString(R.string.mostrar_ocultar_contrasena)
    }

    private fun showLoginStatus(title: String, detail: String, loading: Boolean) {
        if (!::loginProgress.isInitialized) return

        val statusKey = "$title|$detail"
        if (currentStatusKey != statusKey) {
            currentStatusKey = statusKey
            statusStageStartedAt = SystemClock.elapsedRealtime()
        }
        tvLoginStatus.text = title
        tvLoginStatusDetail.text = detail
        loginStatusSpinner.visibility = if (loading) View.VISIBLE else View.GONE
        loginStatusSuccess.visibility = if (loading) View.GONE else View.VISIBLE

        if (loginProgress.visibility != View.VISIBLE) {
            loginProgress.alpha = 0f
            loginProgress.scaleX = 0.96f
            loginProgress.scaleY = 0.96f
            loginProgress.visibility = View.VISIBLE
            loginProgress.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
    }

    private fun hideLoginStatus(animate: Boolean = true) {
        if (!::loginProgress.isInitialized) return
        statusTransitionJob?.cancel()
        profileStatusStageJob?.cancel()
        profileStatusStageJob = null
        profileStatusStageReady?.cancel()
        profileStatusStageReady = null
        currentStatusKey = null
        statusStageStartedAt = 0L
        loginProgress.animate().cancel()

        if (animate && loginProgress.isVisible) {
            loginProgress.animate()
                .alpha(0f)
                .setDuration(140L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction {
                    loginProgress.visibility = View.GONE
                    loginProgress.alpha = 1f
                }
                .start()
        } else {
            loginProgress.visibility = View.GONE
            loginProgress.alpha = 1f
        }
    }

    private fun runAfterLoginStatusMinimum(action: () -> Unit) {
        statusTransitionJob?.cancel()
        val elapsed = if (statusStageStartedAt == 0L) {
            STATUS_STAGE_MIN_MS
        } else {
            SystemClock.elapsedRealtime() - statusStageStartedAt
        }
        val remaining = (STATUS_STAGE_MIN_MS - elapsed).coerceAtLeast(0L)
        statusTransitionJob = lifecycleScope.launch {
            delay(remaining.milliseconds)
            if (isActive) action()
        }
    }
}
