package com.cabgon.blackhawk.util

import android.util.Log
import com.cabgon.blackhawk.BuildConfig

/** Use fixed messages and only operational metadata such as SDK error codes. */
internal object AppLog {
    fun d(tag: String, message: String, error: Throwable? = null) {
        if (BuildConfig.DEBUG) Log.d(tag, diagnostic(message, error))
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w(tag, diagnostic(message, error))
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, diagnostic(message, error))
    }

    private fun diagnostic(message: String, error: Throwable?): String {
        if (error == null) return message
        val cause = error.cause?.javaClass?.simpleName
        val type = error.javaClass.simpleName
        return if (cause == null) "$message ($type)" else "$message ($type caused by $cause)"
    }
}
