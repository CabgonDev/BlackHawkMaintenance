package com.cabgon.blackhawk.data.user

import com.google.android.recaptcha.RecaptchaErrorCode
import com.google.android.recaptcha.RecaptchaException
import com.google.firebase.FirebaseException
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLHandshakeException

class AppCheckDiagnosticTest {
    // Firebase's public message constructors call Android TextUtils, unavailable on the JVM.
    @Suppress("DEPRECATION")
    private class TestFirebaseException(
        override val message: String,
        cause: Throwable? = null,
    ) : FirebaseException() {
        init {
            if (cause != null) initCause(cause)
        }
    }

    private fun failure(cause: Exception, stage: String = "refreshAppCheck") =
        DeviceBindingFailure(cause, "claim", stage, "DVC-1234ABCD")

    @Test fun recaptchaCodesSurviveWrappingWithoutExposingMessages() {
        for (reason in RecaptchaErrorCode.entries) {
            val sdkError = RecaptchaException(reason, "private detail")
            val error = failure(TestFirebaseException("wrapped", sdkError))
            val code = requireNotNull(DeviceBindingVerifier.errorCode(error))
            assertEquals("APPCHECK_RECAPTCHA_${reason.name}", code)
            assertTrue(code.matches(Regex("[A-Z0-9_]{1,64}")))
            val dialog = DeviceBindingVerifier.userFacingMessage(error, "fallback")
            assertTrue(dialog.contains(code))
            assertTrue(dialog.contains(error.diagnosticId))
            assertFalse(dialog.contains("private detail"))
        }
    }

    @Test fun transportErrorsUseTheSpecificNestedCause() {
        val cases = listOf(
            UnknownHostException("private hostname") to "DNS",
            ConnectException() to "CONNECTION",
            SocketTimeoutException() to "TIMEOUT",
            TimeoutException() to "TIMEOUT",
            SSLHandshakeException("private certificate") to "TLS",
            CancellationException() to "CANCELLED",
            IOException() to "IO",
        )
        for ((cause, expected) in cases) {
            assertEquals("APPCHECK_$expected", AppCheckDiagnostic.code(TestFirebaseException("wrapper", cause)))
        }
    }

    @Test fun firebaseExchangeOnlyExposesTheStatus() {
        for (status in listOf(400, 403, 429, 503)) {
            val error = failure(TestFirebaseException("Error returned from API. code: $status body: private\ndata"))
            val code = "APPCHECK_HTTP_$status"
            assertEquals(code, DeviceBindingVerifier.errorCode(error))
            val dialog = DeviceBindingVerifier.userFacingMessage(error, "fallback")
            assertTrue(dialog.contains(code))
            assertFalse(dialog.contains("private"))
        }
        val malformed = "Error returned from API. code: 4031 body: private"
        assertEquals("APPCHECK_FIREBASE", AppCheckDiagnostic.code(TestFirebaseException(malformed)))
        assertEquals("APPCHECK_PROVIDER_UNKNOWN", AppCheckDiagnostic.code(Exception(malformed)))
    }

    @Test fun knownFirebaseFailuresAndUnknownExceptionsStayDistinct() {
        assertEquals("APPCHECK_THROTTLED", AppCheckDiagnostic.code(TestFirebaseException("Too many attempts.")))
        val missing = TestFirebaseException("No AppCheckProvider installed.")
        assertEquals("APPCHECK_PROVIDER_MISSING", AppCheckDiagnostic.code(missing))
        val cycle = Exception("private")
        cycle.initCause(Exception("private", cycle))
        assertEquals("APPCHECK_PROVIDER_UNKNOWN", AppCheckDiagnostic.code(cycle))
    }

    @Test fun providerFailureCannotOfferResetEvenIfTheTextResemblesABindingConflict() {
        val error = failure(Exception("Dispositivo no autorizado"))
        val reason = DeviceBindingVerifier.reason(error)
        val code = DeviceBindingVerifier.errorCode(error)
        assertEquals("app-check-provider", reason)
        assertEquals("APPCHECK_PROVIDER_UNKNOWN", code)
        for (failureReason in listOf(reason, "different-device-already-bound")) {
            assertFalse(
                DeviceRecoveryPolicy.canOfferRecovery(
                    code, biometricLogin = false, hasPassword = true, failureReason = failureReason
                )
            )
        }
        assertFalse(DeviceBindingVerifier.userFacingMessage(error, "fallback").contains("Dispositivo no autorizado"))
    }

    @Test fun nonAppCheckStagesKeepTheirOwnHandling() {
        val error = failure(UnknownHostException("private hostname"), "refreshAuth")
        assertNull(DeviceBindingVerifier.errorCode(error))
        assertEquals("unknown", DeviceBindingVerifier.reason(error))
        val dialog = DeviceBindingVerifier.userFacingMessage(error, "fallback")
        assertTrue(dialog.contains("fallback"))
        assertFalse(dialog.contains("APPCHECK_"))
    }
}
