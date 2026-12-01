package com.cabgon.blackhawk

import android.app.Application
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // AndroidX PDF starts PdfDocumentServiceImpl in a separate process.
        // FirebaseApp is initialized by FirebaseInitProvider only for the
        // application's main process, so App Check must not be installed
        // from the PDF service process.
        if (Application.getProcessName() != packageName) return
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(
                "6LexcDIuAAAAAGGwaGbPJAuvG09X-Ry7mTg0Gpun"
            )
        )
    }
}
