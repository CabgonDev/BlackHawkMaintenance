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
            val challenge = claimChallenge(uid, publicKey, installIdHash)
            val payload = mutableMapOf<String, Any>(
                "publicKey" to publicKey,
                "keyId" to store.keyId(),
                "signature" to store.sign(challenge),
                "allowClaim" to allowClaim
            )
            if (installIdHash != null) payload["installIdHash"] = installIdHash
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device verification" }

            AppLog.d(TAG, "Preparing device verification")
            AppLog.d(TAG, "claimDevice refreshing Firebase Auth token")
            authUser.getIdToken(true)
                .addOnSuccessListener {
                    AppLog.d(TAG, "Firebase Auth token refreshed")
                    AppLog.d(TAG, "claimDevice request started")
                    FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)
                        .getHttpsCallable("claimDevice")
                        .call(payload)
                        .addOnSuccessListener {
                            store.markBound(uid)
                            AppLog.d(TAG, "claimDevice request succeeded")
                            onSuccess()
                        }
                        .addOnFailureListener { error ->
                            val functionsError = error as? FirebaseFunctionsException
                            val code = functionsError?.code?.name ?: "UNKNOWN"
                            AppLog.e(TAG, "claimDevice request failed, code=$code", error)
                            onFailure(error)
                        }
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
            val challenge = rebindChallenge(uid, publicKey, installIdHash)
            val payload = mapOf(
                "publicKey" to publicKey,
                "keyId" to store.keyId(),
                "signature" to store.sign(challenge),
                "installIdHash" to installIdHash
            )
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device rebind" }

            authUser.getIdToken(true)
                .addOnSuccessListener {
                    FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)
                        .getHttpsCallable("rebindDevice")
                        .call(payload)
                        .addOnSuccessListener {
                            store.markBound(uid)
                            onSuccess()
                        }
                        .addOnFailureListener(onFailure)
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
            val challenge = "blackhawk-device-release-v1:$uid:$publicKey"
            val payload = mapOf(
                "publicKey" to publicKey,
                "keyId" to store.keyId(),
                "signature" to store.sign(challenge)
            )
            val firebaseApp = FirebaseApp.getInstance()
            val authUser = FirebaseAuth.getInstance(firebaseApp).currentUser
                ?: throw IllegalStateException("Firebase Auth currentUser is null")
            check(authUser.uid == uid) { "Firebase Auth user changed before device release" }

            authUser.getIdToken(true)
                .addOnSuccessListener {
                    FirebaseFunctions.getInstance(firebaseApp, FUNCTIONS_REGION)
                        .getHttpsCallable("releaseDevice")
                        .call(payload)
                        .addOnSuccessListener { onSuccess() }
                        .addOnFailureListener { onFailure(it) }
                }
                .addOnFailureListener { onFailure(it) }
        }.onFailure { throwable ->
            onFailure(throwable as? Exception ?: Exception(throwable))
        }
    }

    private const val TAG = "DeviceBindingVerifier"
    private const val FUNCTIONS_REGION = "us-central1"

    private fun claimChallenge(uid: String, publicKey: String, installIdHash: String?): String =
        installIdHash?.let { "blackhawk-device-v2:$uid:$publicKey:$it" }
            ?: "blackhawk-device-v1:$uid:$publicKey"

    private fun rebindChallenge(uid: String, publicKey: String, installIdHash: String): String =
        "blackhawk-device-rebind-v1:$uid:$publicKey:$installIdHash"
}
