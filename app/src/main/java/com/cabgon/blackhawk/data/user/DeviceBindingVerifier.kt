package com.cabgon.blackhawk.data.user

import android.content.Context
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException

object DeviceBindingVerifier {
    fun verify(
        context: Context,
        uid: String,
        allowClaim: Boolean = true,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        runCatching {
            val store = DeviceBindingStore(context)
            val publicKey = store.publicKeyBase64()
            val installIdHash = DeviceInstallIdentity.hashOrNull(context)
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device verification" }
            val functions = FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)

            AppLog.d(TAG, "Preparing device verification")
            AppLog.d(TAG, "claimDevice refreshing Firebase Auth token")
            authUser.getIdToken(true)
                .addOnSuccessListener {
                    AppLog.d(TAG, "Firebase Auth token refreshed")
                    issueChallenge(functions, DeviceChallengePolicy.CLAIM, store.keyId(), installIdHash,
                        onSuccess = { challenge ->
                            val payload = mutableMapOf<String, Any>(
                                "publicKey" to publicKey,
                                "keyId" to store.keyId(),
                                "challengeId" to challenge.id,
                                "nonce" to challenge.nonce,
                                "signature" to store.sign(DeviceChallengePolicy.message(
                                    DeviceChallengePolicy.CLAIM, challenge.id, challenge.nonce, uid,
                                    store.keyId(), installIdHash
                                )),
                                "allowClaim" to allowClaim
                            )
                            if (installIdHash != null) payload["installIdHash"] = installIdHash
                            functions.getHttpsCallable("claimDevice").call(payload)
                                .addOnSuccessListener {
                                    store.markBound(uid)
                                    onSuccess()
                                }
                                .addOnFailureListener { error ->
                                    val functionsError = error as? FirebaseFunctionsException
                                    val code = functionsError?.code?.name ?: "UNKNOWN"
                                    AppLog.e(TAG, "claimDevice request failed, code=$code", error)
                                    onFailure(error)
                                }
                        }, onFailure = onFailure)
                }
                .addOnFailureListener { error ->
                    AppLog.e(TAG, "Firebase Auth token refresh failed", error)
                    onFailure(error)
                }
        }.onFailure { throwable ->
            AppLog.e(TAG, "Device verification could not be prepared", throwable)
            onFailure(throwable as? Exception ?: Exception(throwable))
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
                    issueChallenge(functions, DeviceChallengePolicy.REBIND, store.keyId(), installIdHash,
                        onSuccess = { challenge ->
                            val payload = mapOf(
                                "publicKey" to publicKey,
                                "keyId" to store.keyId(),
                                "challengeId" to challenge.id,
                                "nonce" to challenge.nonce,
                                "signature" to store.sign(DeviceChallengePolicy.message(
                                    DeviceChallengePolicy.REBIND, challenge.id, challenge.nonce, uid,
                                    store.keyId(), installIdHash
                                )),
                                "installIdHash" to installIdHash
                            )
                            functions.getHttpsCallable("rebindDevice").call(payload)
                                .addOnSuccessListener {
                                    store.markBound(uid)
                                    onSuccess()
                                }
                                .addOnFailureListener(onFailure)
                        }, onFailure = onFailure)
                }
                .addOnFailureListener(onFailure)
        }.onFailure { throwable ->
            onFailure(throwable as? Exception ?: Exception(throwable))
        }
    }

    fun release(
        context: Context,
        uid: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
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
                    issueChallenge(functions, DeviceChallengePolicy.RELEASE, store.keyId(), null,
                        onSuccess = { challenge ->
                            val payload = mapOf(
                                "publicKey" to publicKey,
                                "keyId" to store.keyId(),
                                "challengeId" to challenge.id,
                                "nonce" to challenge.nonce,
                                "signature" to store.sign(DeviceChallengePolicy.message(
                                    DeviceChallengePolicy.RELEASE, challenge.id, challenge.nonce, uid,
                                    store.keyId(), null
                                ))
                            )
                            functions.getHttpsCallable("releaseDevice").call(payload)
                                .addOnSuccessListener { onSuccess() }
                                .addOnFailureListener { onFailure(it) }
                        }, onFailure = onFailure)
                }
                .addOnFailureListener { onFailure(it) }
        }.onFailure { throwable ->
            onFailure(throwable as? Exception ?: Exception(throwable))
        }
    }

    private const val TAG = "DeviceBindingVerifier"
    private const val FUNCTIONS_REGION = "us-central1"

    private fun issueChallenge(
        functions: FirebaseFunctions,
        purpose: String,
        keyId: String,
        installIdHash: String?,
        onSuccess: (DeviceChallenge) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val payload = mutableMapOf<String, Any>("purpose" to purpose, "keyId" to keyId)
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
}
