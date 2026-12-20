package com.cabgon.blackhawk.data.user

import com.google.android.recaptcha.RecaptchaException
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

internal object AppCheckDiagnostic {
    // Firebase wraps HTTP failures in FirebaseException. Never copy the body into a report.
    private val httpError = Regex("""^Error returned from API\. code: ([45][0-9]{2}) body:""")

    fun code(error: Throwable): String {
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        for (cause in causes) {
            if (cause is RecaptchaException) {
                return "APPCHECK_RECAPTCHA_${cause.errorCode.name}".take(64)
            }
        }
        for (cause in causes) {
            when (cause) {
                is FirebaseTooManyRequestsException -> return "APPCHECK_THROTTLED"
                is FirebaseException -> {
                    val message = cause.message.orEmpty()
                    if (message == "Too many attempts.") return "APPCHECK_THROTTLED"
                    if (message == "No AppCheckProvider installed.") return "APPCHECK_PROVIDER_MISSING"
                    httpError.find(message)?.let { return "APPCHECK_HTTP_${it.groupValues[1]}" }
                }
                is UnknownHostException -> return "APPCHECK_DNS"
                is ConnectException, is NoRouteToHostException -> return "APPCHECK_CONNECTION"
                is SocketTimeoutException, is TimeoutException -> return "APPCHECK_TIMEOUT"
                is SSLException, is CertificateException, is CertPathValidatorException -> return "APPCHECK_TLS"
                is CancellationException -> return "APPCHECK_CANCELLED"
            }
        }
        return when {
            causes.any { it is FirebaseNetworkException } -> "APPCHECK_NETWORK"
            causes.any { it is IOException } -> "APPCHECK_IO"
            causes.any { it is FirebaseException } -> "APPCHECK_FIREBASE"
            else -> "APPCHECK_PROVIDER_UNKNOWN"
        }
    }

    fun advice(code: String): String = when (code) {
        "APPCHECK_DNS", "APPCHECK_CONNECTION", "APPCHECK_TIMEOUT", "APPCHECK_NETWORK",
        "APPCHECK_RECAPTCHA_NETWORK_ERROR", "APPCHECK_RECAPTCHA_NO_NETWORK_FOUND" ->
            "Prueba con otra red, por ejemplo, cambia de Wi-Fi a datos móviles."
        "APPCHECK_TLS" -> "Activa la fecha y hora automáticas y prueba con otra red."
        "APPCHECK_THROTTLED", "APPCHECK_HTTP_429" -> "Espera unos minutos antes de volver a intentarlo."
        "APPCHECK_CANCELLED" -> "La verificación se interrumpió. Vuelve a intentarlo."
        else -> "Comparte esta pantalla con el administrador."
    }
}
