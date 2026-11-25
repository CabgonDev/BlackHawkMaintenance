package com.cabgon.blackhawk.data.user

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import com.google.firebase.firestore.DocumentSnapshot
import java.util.Locale

class UserSessionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("user_session", Context.MODE_PRIVATE)

    fun isLoggedIn(): Boolean = prefs.contains(KEY_UID)

    fun markOnlineValidatedNow() {
        prefs.edit {
            putLong(KEY_LAST_ONLINE_VALIDATION_ELAPSED_MS, SystemClock.elapsedRealtime())
            putInt(KEY_LAST_ONLINE_VALIDATION_BOOT_COUNT, currentBootCount())
        }
    }

    fun hasFreshOfflineValidation(): Boolean = LoginFlowPolicy.hasFreshOfflineValidation(
        lastValidatedElapsed = prefs.getLong(KEY_LAST_ONLINE_VALIDATION_ELAPSED_MS, 0L),
        nowElapsed = SystemClock.elapsedRealtime(),
        validationBootCount = prefs.getInt(KEY_LAST_ONLINE_VALIDATION_BOOT_COUNT, -1),
        currentBootCount = currentBootCount()
    )

    fun saveProfile(profile: UserProfile) {
        prefs.edit {
            putString(KEY_UID, profile.uid)
            putString(KEY_EMAIL, profile.email)
            putString(KEY_GRADO, profile.grado)
            putString(KEY_NOMBRE, profile.nombre)
            putString(KEY_MATRICULA, profile.matricula)
            putString(KEY_ESPECIALIDAD, profile.especialidad)
            putString(KEY_ROLE, profile.role)
            putString(KEY_STATUS, profile.status)
        }
    }

    fun getProfile(): UserProfile? {
        val uid = prefs.getString(KEY_UID, null) ?: return null
        val email = prefs.getString(KEY_EMAIL, null) ?: return null
        val grado = prefs.getString(KEY_GRADO, null) ?: return null
        val nombre = prefs.getString(KEY_NOMBRE, null) ?: return null
        val matricula = prefs.getString(KEY_MATRICULA, null) ?: return null
        val especialidad = prefs.getString(KEY_ESPECIALIDAD, null) ?: return null

        val role = prefs.getString(KEY_ROLE, "user") ?: "user"
        val status = prefs.getString(KEY_STATUS, null) ?: return null

        return UserProfile(
            uid = uid,
            email = email,
            grado = grado,
            nombre = nombre,
            matricula = matricula,
            especialidad = especialidad,
            role = role,
            status = status
        )
    }

    fun saveProfileFromDocument(doc: DocumentSnapshot, expectedUid: String): Boolean {
        val uid = doc.getString("uid")?.trim() ?: return false
        if (!doc.exists()) return false
        if (doc.id != expectedUid || uid != expectedUid) return false

        val status = doc.getString("status")?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (status !in VALID_STATUSES) return false

        val email = doc.getString("email") ?: ""
        val grado = doc.getString("grado") ?: ""
        val nombre = doc.getString("nombre") ?: ""
        val matricula = doc.getString("matricula") ?: ""
        val especialidad = doc.getString("especialidad") ?: ""

        val role = doc.getString("role") ?: "user"
        val profile = UserProfile(
            uid = uid,
            email = email,
            grado = grado,
            nombre = nombre,
            matricula = matricula,
            especialidad = especialidad,
            role = role,
            status = status
        )

        saveProfile(profile)
        markOnlineValidatedNow()
        return true
    }

    fun clear() {
        prefs.edit { clear() }
    }

    companion object {
        private const val KEY_UID = "uid"
        private const val KEY_EMAIL = "email"
        private const val KEY_GRADO = "grado"
        private const val KEY_NOMBRE = "nombre"
        private const val KEY_MATRICULA = "matricula"
        private const val KEY_ESPECIALIDAD = "especialidad"
        private const val KEY_ROLE = "role"
        private const val KEY_STATUS = "status"
        private const val KEY_LAST_ONLINE_VALIDATION_ELAPSED_MS = "last_online_validation_elapsed_ms"
        private const val KEY_LAST_ONLINE_VALIDATION_BOOT_COUNT = "last_online_validation_boot_count"
        private val VALID_STATUSES = setOf("pending", "approved", "rejected", "suspended")
    }

    private fun currentBootCount(): Int = runCatching {
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
}
