package com.cabgon.blackhawk

import android.app.Application
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(
                "6LexcDIuAAAAAGGwaGbPJAuvG09X-Ry7mTg0Gpun"
            )
        )
    }
}
