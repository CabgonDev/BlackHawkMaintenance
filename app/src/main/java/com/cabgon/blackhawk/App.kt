package com.cabgon.blackhawk

import android.app.Application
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
        // AndroidX PDF starts PdfDocumentServiceImpl in a separate process.
        // FirebaseApp is initialized by FirebaseInitProvider only for the
        // application's main process, so App Check must not be installed
        // from the PDF service process.
        if (Application.getProcessName() != packageName) return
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
