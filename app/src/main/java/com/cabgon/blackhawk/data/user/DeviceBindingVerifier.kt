package com.cabgon.blackhawk.data.user

import android.content.Context
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.util.AppLog
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import java.util.UUID
import java.util.concurrent.CancellationException

private const val STAGE_REFRESH_APPCHECK = "refreshAppCheck"

internal data class DeviceResetReceipt(val requestId: String, val approved: Boolean)

internal class DeviceBindingFailure(
    val original: Exception,
    val operation: String,
    val stage: String,
    val diagnosticId: String
) : Exception(original.message, original) {
    val appCheckCode = if (stage == STAGE_REFRESH_APPCHECK) AppCheckDiagnostic.code(original) else null
}

object DeviceBindingVerifier {
    fun verify(
        context: Context,
        uid: String,
        allowClaim: Boolean = true,
        resetRequestId: String? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        sendDeviceProof(
            context.applicationContext, uid, allowClaim, resetRequestId, requestReset = false,
            diagnosticId = newDiagnosticId(), onFailure = onFailure
        ) { _ ->
            DeviceBindingStore(context.applicationContext).markBound(uid)
            onSuccess()
        }
    }

    internal fun requestReset(context: Context, uid: String, diagnosticId: String): Task<DeviceResetReceipt> {
        val completion = TaskCompletionSource<DeviceResetReceipt>()
        sendDeviceProof(
            context.applicationContext, uid, allowClaim = false, resetRequestId = null,
            requestReset = true, diagnosticId = diagnosticId,
            onFailure = { completion.trySetException(it) }
        ) { data ->
            val id = data["requestId"] as? String
            val status = data["status"] as? String
            if (id.isNullOrBlank() || status !in setOf("pending", "approved")) {
                completion.trySetException(IllegalStateException("Respuesta de restablecimiento incompleta."))
            } else {
                completion.trySetResult(DeviceResetReceipt(id, approved = status == "approved"))
            }
        }
        return completion.task
    }

    private fun sendDeviceProof(
        context: Context,
        uid: String,
        allowClaim: Boolean,
        resetRequestId: String?,
        requestReset: Boolean,
        diagnosticId: String,
        onFailure: (Exception) -> Unit,
        onSuccess: (Map<*, *>) -> Unit
    ) {
        val operation = if (requestReset) OPERATION_RESET else OPERATION_CLAIM
        val stage = if (requestReset) STAGE_REQUEST_RESET else STAGE_CLAIM_DEVICE
        val purpose = if (requestReset) OPERATION_RESET else DeviceChallengePolicy.CLAIM
        var failureDelivered = false

        fun fail(at: String, error: Exception) {
            if (failureDelivered) return
            failureDelivered = true
            val failure = DeviceBindingFailure(error, operation, at, diagnosticId)
            reportFailure(context, operation, at, allowClaim, diagnosticId, failure) {
                onFailure(failure)
            }
        }

        try {
            val store = DeviceBindingStore(context)
            val publicKey = store.publicKeyBase64()
            val keyId = store.keyId()
            val installIdHash = DeviceInstallIdentity.hashOrNull(context)
            val firebaseApp = FirebaseApp.getInstance()
            val auth = FirebaseAuth.getInstance(firebaseApp)
            val user = checkNotNull(auth.currentUser?.takeIf { it.uid == uid })
            val functions = FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)

            user.getIdToken(true)
                .addOnSuccessListener {
                    refreshAppCheckAndIssueChallenge(
                        firebaseApp = firebaseApp,
                        functions = functions,
                        purpose = purpose,
                        keyId = keyId,
                        installIdHash = installIdHash,
                        diagnosticId = diagnosticId,
                        onSuccess = { challenge ->
                            try {
                                check(auth.currentUser?.uid == uid)
                                val payload = mutableMapOf<String, Any>(
                                    "publicKey" to publicKey,
                                    "keyId" to keyId,
                                    "challengeId" to challenge.id,
                                    "nonce" to challenge.nonce,
                                    "signature" to store.sign(
                                        DeviceChallengePolicy.message(
                                            purpose, challenge.id, challenge.nonce, uid, keyId, installIdHash
                                        )
                                    ),
                                    "diagnosticId" to diagnosticId
                                )
                                if (installIdHash != null) payload["installIdHash"] = installIdHash
                                if (!requestReset) {
                                    payload["allowClaim"] = allowClaim
                                    if (allowClaim && resetRequestId != null) payload["resetRequestId"] = resetRequestId
                                }
                                functions.getHttpsCallable(stage).call(payload)
                                    .addOnSuccessListener { result ->
                                        val data = result.data as? Map<*, *>
                                        if (auth.currentUser?.uid != uid || data == null || data["ok"] != true ||
                                            (!requestReset && data["keyId"] != keyId)
                                        ) {
                                            fail(stage, IllegalStateException("Respuesta de dispositivo inválida."))
                                        } else {
                                            onSuccess(data)
                                        }
                                    }
                                    .addOnFailureListener { fail(stage, it) }
                            } catch (error: Exception) {
                                fail(STAGE_PREPARE, error)
                            }
                        },
                        onFailure = { fail(STAGE_ISSUE_CHALLENGE, it) },
                        onAppCheckFailure = { fail(STAGE_REFRESH_APPCHECK, it) }
                    )
                }
                .addOnFailureListener { fail(STAGE_REFRESH_AUTH, it) }
        } catch (error: Exception) {
            fail(STAGE_PREPARE, error)
        }
    }

    /**
     * Rotates the lost installation key after a clean reinstall. The server
     * requires a fresh password-authenticated session and a matching
     * install-continuity hash recorded by a previous valid installation.
     */
    fun rebind(
        context: Context,
        uid: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val diagnosticId = newDiagnosticId()
        var failureDelivered = false

        fun fail(stage: String, error: Exception) {
            if (failureDelivered) return
            failureDelivered = true
            reportFailure(
                context = context,
                operation = OPERATION_REBIND,
                stage = stage,
                allowClaim = false,
                diagnosticId = diagnosticId,
                error = error
            ) {
                onFailure(DeviceBindingFailure(error, OPERATION_REBIND, stage, diagnosticId))
            }
        }

        runCatching {
            val store = DeviceBindingStore(context)
            val publicKey = store.publicKeyBase64()
            val installIdHash = DeviceInstallIdentity.hash(context)
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device rebind" }
            val functions = FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)

            authUser.getIdToken(true)
                .addOnSuccessListener {
                    refreshAppCheckAndIssueChallenge(
                        firebaseApp = firebaseApp,
                        functions = functions,
                        purpose = DeviceChallengePolicy.REBIND,
                        keyId = store.keyId(),
                        installIdHash = installIdHash,
                        diagnosticId = diagnosticId,
                        onSuccess = { challenge ->
                            val payload = mapOf(
                                "publicKey" to publicKey,
                                "keyId" to store.keyId(),
                                "challengeId" to challenge.id,
                                "nonce" to challenge.nonce,
                                "signature" to store.sign(
                                    DeviceChallengePolicy.message(
                                        DeviceChallengePolicy.REBIND,
                                        challenge.id,
                                        challenge.nonce,
                                        uid,
                                        store.keyId(),
                                        installIdHash
                                    )
                                ),
                                "installIdHash" to installIdHash,
                                "diagnosticId" to diagnosticId
                            )
                            functions.getHttpsCallable("rebindDevice").call(payload)
                                .addOnSuccessListener {
                                    store.markBound(uid)
                                    onSuccess()
                                }
                                .addOnFailureListener { error -> fail(STAGE_REBIND_DEVICE, error) }
                        },
                        onFailure = { error -> fail(STAGE_ISSUE_CHALLENGE, error) },
                        onAppCheckFailure = { error -> fail(STAGE_REFRESH_APPCHECK, error) }
                    )
                }
                .addOnFailureListener { error -> fail(STAGE_REFRESH_AUTH, error) }
        }.onFailure { throwable ->
            fail(STAGE_PREPARE, throwable as? Exception ?: Exception(throwable))
        }
    }

    fun release(
        context: Context,
        uid: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val diagnosticId = newDiagnosticId()
        var failureDelivered = false

        fun fail(stage: String, error: Exception) {
            if (failureDelivered) return
            failureDelivered = true
            reportFailure(
                context = context,
                operation = OPERATION_RELEASE,
                stage = stage,
                allowClaim = false,
                diagnosticId = diagnosticId,
                error = error
            ) {
                onFailure(DeviceBindingFailure(error, OPERATION_RELEASE, stage, diagnosticId))
            }
        }

        runCatching {
            val store = DeviceBindingStore(context)
            val publicKey = store.publicKeyBase64()
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device release" }
            val functions = FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)

            authUser.getIdToken(true)
                .addOnSuccessListener {
                    refreshAppCheckAndIssueChallenge(
                        firebaseApp = firebaseApp,
                        functions = functions,
                        purpose = DeviceChallengePolicy.RELEASE,
                        keyId = store.keyId(),
                        installIdHash = null,
                        diagnosticId = diagnosticId,
                        onSuccess = { challenge ->
                            val payload = mapOf(
                                "publicKey" to publicKey,
                                "keyId" to store.keyId(),
                                "challengeId" to challenge.id,
                                "nonce" to challenge.nonce,
                                "signature" to store.sign(
                                    DeviceChallengePolicy.message(
                                        DeviceChallengePolicy.RELEASE,
                                        challenge.id,
                                        challenge.nonce,
                                        uid,
                                        store.keyId(),
                                        null
                                    )
                                ),
                                "diagnosticId" to diagnosticId
                            )
                            functions.getHttpsCallable("releaseDevice").call(payload)
                                .addOnSuccessListener { onSuccess() }
                                .addOnFailureListener { error -> fail(STAGE_RELEASE_DEVICE, error) }
                        },
                        onFailure = { error -> fail(STAGE_ISSUE_CHALLENGE, error) },
                        onAppCheckFailure = { error -> fail(STAGE_REFRESH_APPCHECK, error) }
                    )
                }
                .addOnFailureListener { error -> fail(STAGE_REFRESH_AUTH, error) }
        }.onFailure { throwable ->
            fail(STAGE_PREPARE, throwable as? Exception ?: Exception(throwable))
        }
    }

    internal fun errorCode(error: Exception): String? =
        (error as? DeviceBindingFailure)?.appCheckCode
            ?: (originalError(error) as? FirebaseFunctionsException)?.code?.name

    internal fun reason(error: Exception): String = failureReason(error)

    internal fun resetDetails(error: Exception): Map<*, *>? =
        (originalError(error) as? FirebaseFunctionsException)?.details as? Map<*, *>

    internal fun userFacingMessage(error: Exception, fallback: String): String {
        if (error is DeviceBindingFailure && error.appCheckCode != null) {
            val code = error.appCheckCode
            return "App Check no pudo validar esta instalación. ${AppCheckDiagnostic.advice(code)}\n\n" +
                "Detalle técnico\n$code\n\nCódigo de diagnóstico\n${error.diagnosticId}"
        }
        val safeMessage = when (failureReason(error)) {
            "install-continuity-mismatch" ->
                "La instalación anterior no tiene continuidad verificable. Solicita un restablecimiento al administrador."
            "different-device-already-bound" ->
                "La cuenta ya tiene otro dispositivo vinculado."
            "claim-not-allowed" ->
                "La sesión actual no permite registrar este dispositivo. Cierra sesión e inicia con contraseña."
            "profile-not-authorized" ->
                "La cuenta no está autorizada. Verifica que el perfil esté aprobado."
            "app-check-provider" ->
                "App Check no pudo validar esta instalación. Revisa la conexión y la hora automática. Si persiste, comparte el código con el administrador."
            "app-check-or-auth" ->
                "El servidor no pudo validar la sesión o App Check. Inicia sesión de nuevo. Si persiste, comparte el código con el administrador."
            "other-reset-pending" ->
                "Ya hay una solicitud para otra instalación. Contacta al administrador antes de enviar una nueva."
            "recent-auth-required", "password-auth-required" ->
                "Vuelve a iniciar sesión con tu contraseña para continuar."
            else -> fallback
        }
        val diagnosticId = (error as? DeviceBindingFailure)?.diagnosticId
        return if (diagnosticId.isNullOrBlank()) {
            safeMessage
        } else {
            "$safeMessage Código de diagnóstico: $diagnosticId"
        }
    }

    private fun reportFailure(
        context: Context,
        operation: String,
        stage: String,
        allowClaim: Boolean,
        diagnosticId: String,
        error: Exception,
        onReported: () -> Unit
    ) {
        try {
            val store = DeviceBindingStore(context)
            val failure = error as? DeviceBindingFailure ?: DeviceBindingFailure(error, operation, stage, diagnosticId)
            val payload = mutableMapOf<String, Any>(
                "clientDiagnosticId" to diagnosticId,
                "operation" to operation,
                "stage" to stage,
                "errorCode" to (errorCode(failure) ?: "UNKNOWN"),
                "reason" to failureReason(failure),
                "allowClaim" to allowClaim,
                "hasLocalKey" to store.hasKey(),
                "hasLocalBinding" to store.hasAnyBinding(),
                "hasInstallId" to (DeviceInstallIdentity.hashOrNull(context) != null),
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "appVersionName" to BuildConfig.VERSION_NAME
            )
            val functions = FirebaseFunctions.getInstance(FirebaseApp.getInstance(), FUNCTIONS_REGION)
            functions.getHttpsCallable("recordDeviceDiagnostic").call(payload)
                .addOnCompleteListener { report ->
                    if (report.isSuccessful) {
                        AppLog.d(TAG, "Remote device diagnostic recorded, diagnosticId=$diagnosticId")
                    } else {
                        AppLog.w(TAG, "Remote device diagnostic was not recorded, diagnosticId=$diagnosticId")
                    }
                    onReported()
                }
        } catch (_: Exception) {
            AppLog.w(TAG, "Remote device diagnostic could not be prepared, diagnosticId=$diagnosticId")
            onReported()
        }
    }

    private fun refreshAppCheckAndIssueChallenge(
        firebaseApp: FirebaseApp,
        functions: FirebaseFunctions,
        purpose: String,
        keyId: String,
        installIdHash: String?,
        diagnosticId: String,
        onSuccess: (DeviceChallenge) -> Unit,
        onFailure: (Exception) -> Unit,
        onAppCheckFailure: (Exception) -> Unit
    ) {
        val refresh = try {
            FirebaseAppCheck.getInstance(firebaseApp).getAppCheckToken(true)
        } catch (error: Exception) {
            onAppCheckFailure(error)
            return
        }
        refresh
            .addOnSuccessListener {
                AppLog.d(TAG, "Firebase App Check token refreshed, diagnosticId=$diagnosticId")
                issueChallenge(
                    functions = functions,
                    purpose = purpose,
                    keyId = keyId,
                    installIdHash = installIdHash,
                    diagnosticId = diagnosticId,
                    onSuccess = onSuccess,
                    onFailure = onFailure
                )
            }
            .addOnFailureListener(onAppCheckFailure)
            .addOnCanceledListener { onAppCheckFailure(CancellationException()) }
    }

    private fun issueChallenge(
        functions: FirebaseFunctions,
        purpose: String,
        keyId: String,
        installIdHash: String?,
        diagnosticId: String,
        onSuccess: (DeviceChallenge) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val payload = mutableMapOf<String, Any>(
            "purpose" to purpose,
            "keyId" to keyId,
            "diagnosticId" to diagnosticId
        )
        if (installIdHash != null) payload["installIdHash"] = installIdHash
        functions.getHttpsCallable("issueDeviceChallenge").call(payload)
            .addOnSuccessListener { result ->
                val data = result.data as? Map<*, *>
                val id = data?.get("challengeId") as? String
                val nonce = data?.get("nonce") as? String
                val expiresAt = (data?.get("expiresAtMillis") as? Number)?.toLong()
                if (id.isNullOrBlank() || nonce.isNullOrBlank() || expiresAt == null) {
                    onFailure(IllegalStateException("Desafío de dispositivo incompleto"))
                } else {
                    onSuccess(DeviceChallenge(id, nonce, expiresAt))
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    private fun failureReason(error: Exception): String {
        val deviceFailure = error as? DeviceBindingFailure
        if (deviceFailure?.stage == STAGE_REFRESH_APPCHECK) {
            return "app-check-provider"
        }
        if (errorCode(error) == "UNAUTHENTICATED" &&
            deviceFailure?.stage in setOf(STAGE_ISSUE_CHALLENGE, STAGE_CLAIM_DEVICE, STAGE_REQUEST_RESET, STAGE_REBIND_DEVICE)
        ) {
            return "app-check-or-auth"
        }

        val original = originalError(error)
        val functionsError = original as? FirebaseFunctionsException
        val details = resetDetails(error)
        val explicitReason = (details?.get("reason") as? String)?.trim()
        if (!explicitReason.isNullOrBlank()) return explicitReason

        val message = (functionsError?.message ?: original.message).orEmpty()
        return when {
            message.contains("continuidad", ignoreCase = true) -> "install-continuity-mismatch"
            message.contains("Instalación no autorizada", ignoreCase = true) -> "install-continuity-mismatch"
            message.contains("Dispositivo no autorizado", ignoreCase = true) -> "different-device-already-bound"
            message.contains("no tiene dispositivo vinculado", ignoreCase = true) -> "claim-not-allowed"
            message.contains("Cuenta no autorizada", ignoreCase = true) -> "profile-not-authorized"
            else -> "unknown"
        }
    }

    private fun originalError(error: Exception): Exception =
        (error as? DeviceBindingFailure)?.original ?: error

    private fun newDiagnosticId(): String =
        "DVC-" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase()

    private const val TAG = "DeviceBindingVerifier"
    private const val FUNCTIONS_REGION = "us-central1"
    private const val OPERATION_CLAIM = "claim"
    private const val OPERATION_RESET = "reset"
    private const val STAGE_REQUEST_RESET = "requestDeviceBindingReset"
    private const val OPERATION_REBIND = "rebind"
    private const val OPERATION_RELEASE = "release"
    private const val STAGE_PREPARE = "prepare"
    private const val STAGE_REFRESH_AUTH = "refreshAuth"
    private const val STAGE_ISSUE_CHALLENGE = "issueChallenge"
    private const val STAGE_CLAIM_DEVICE = "claimDevice"
    private const val STAGE_REBIND_DEVICE = "rebindDevice"
    private const val STAGE_RELEASE_DEVICE = "releaseDevice"
}
