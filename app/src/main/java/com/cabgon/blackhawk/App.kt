package com.cabgon.blackhawk

import android.app.Application
import android.os.Process
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.appcheck.AppCheckProvider
import com.google.firebase.appcheck.AppCheckToken
import com.google.android.gms.tasks.Tasks

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(this)
        // AndroidX PDF uses an isolated service. Its process name can equal
        // packageName, but FirebaseInitProvider does not run under its isolated
        // UID. Never initialize Firebase or App Check in that sandbox.
        if (Process.isIsolated() || Application.getProcessName() != packageName) return
        val app = FirebaseApp.getInstance()
        check(FirebaseEnvironmentPolicy.isAllowed(
            BuildConfig.FIREBASE_ENVIRONMENT, BuildConfig.DEBUG, app.options.projectId
        )) { "Firebase configuration does not match the selected environment" }
        if (BuildConfig.FIREBASE_ENVIRONMENT != "prod") {
            val host = BuildConfig.FIREBASE_EMULATOR_HOST
            check(FirebaseEnvironmentPolicy.isLocalEmulatorHost(host))
            FirebaseAuth.getInstance().useEmulator(host, 9099)
            FirebaseFirestore.getInstance().useEmulator(host, 8080)
            FirebaseStorage.getInstance().useEmulator(host, 9199)
            FirebaseFunctions.getInstance("us-central1").useEmulator(host, 5001)
            // Reserved Emulator Suite token; never installed for a production project.
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory {
                AppCheckProvider {
                    Tasks.forResult(object : AppCheckToken() {
                        override fun getToken() = "owner"
                        override fun getExpireTimeMillis() = System.currentTimeMillis() + 3_600_000L
                    })
                }
            }
            return
        }
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(
                "6LexcDIuAAAAAGGwaGbPJAuvG09X-Ry7mTg0Gpun"
            )
        )
    }
}
