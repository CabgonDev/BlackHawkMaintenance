package com.cabgon.blackhawk.data.user

import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import org.junit.Assert.*
import org.junit.Test

class AppCheckDiagnosticAndroidTest {
    @Test fun firebaseExceptionsUseSafeCodesOnAndroid() {
        val errors = listOf(
            FirebaseNetworkException("private network detail") to "APPCHECK_NETWORK",
            FirebaseTooManyRequestsException("private retry detail") to "APPCHECK_THROTTLED",
            FirebaseException("Error returned from API. code: 403 body: private detail") to "APPCHECK_HTTP_403",
        )
        for ((cause, expected) in errors) {
            val failure = DeviceBindingFailure(cause, "claim", "refreshAppCheck", "DVC-1234ABCD")
            val dialog = DeviceBindingVerifier.userFacingMessage(failure, "fallback")
            assertEquals(expected, DeviceBindingVerifier.errorCode(failure))
            assertTrue(dialog.contains(expected))
            assertTrue(dialog.contains(failure.diagnosticId))
            assertFalse(dialog.contains("private"))
        }
    }
}
