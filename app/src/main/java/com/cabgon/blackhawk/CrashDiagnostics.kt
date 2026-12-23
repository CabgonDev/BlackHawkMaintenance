package com.cabgon.blackhawk

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Process
import java.io.PrintWriter
import java.io.StringWriter

internal object CrashDiagnostics {
    private const val FILE_NAME = "last_crash.txt"

    fun install(application: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val stack = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString()
                application.openFileOutput(FILE_NAME, Context.MODE_PRIVATE).use { output ->
                    output.write(
                        buildString {
                            appendLine("thread=${thread.name}")
                            appendLine("version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                            appendLine("environment=${BuildConfig.FIREBASE_ENVIRONMENT}")
                            appendLine("composeSurfaces=${BuildConfig.COMPOSE_SURFACES}")
                            appendLine()
                            append(stack)
                        }.toByteArray()
                    )
                }
            }
            previous?.uncaughtException(thread, throwable)
                ?: Process.killProcess(Process.myPid())
        }
    }

    fun read(context: Context): String? =
        runCatching {
            context.openFileInput(FILE_NAME).bufferedReader().use { it.readText() }
        }.getOrNull()?.takeIf(String::isNotBlank)

    fun clear(context: Context) {
        runCatching { context.deleteFile(FILE_NAME) }
    }

    fun shareIntent(report: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "BlackHawkMaintenance crash")
            putExtra(Intent.EXTRA_TEXT, report)
        }
}
