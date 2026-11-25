package com.cabgon.blackhawk.data.user

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.UTFDataFormatException

internal data class BiometricCredentials(val email: String, val password: String)

class CorruptBiometricCredentialsException(cause: Throwable? = null) :
    Exception("Las credenciales biométricas guardadas no son válidas", cause)

internal object BiometricCredentialPayload {
    fun encode(credentials: BiometricCredentials): ByteArray = ByteArrayOutputStream().use { output ->
        DataOutputStream(output).use { data ->
            data.writeUTF(credentials.email)
            data.writeUTF(credentials.password)
        }
        output.toByteArray()
    }

    fun decode(payload: ByteArray): BiometricCredentials = try {
        DataInputStream(ByteArrayInputStream(payload)).use { data ->
            val credentials = BiometricCredentials(data.readUTF(), data.readUTF())
            if (data.available() != 0) throw CorruptBiometricCredentialsException()
            credentials
        }
    } catch (error: CorruptBiometricCredentialsException) {
        throw error
    } catch (error: EOFException) {
        throw CorruptBiometricCredentialsException(error)
    } catch (error: UTFDataFormatException) {
        throw CorruptBiometricCredentialsException(error)
    } catch (error: IOException) {
        throw CorruptBiometricCredentialsException(error)
    }
}
