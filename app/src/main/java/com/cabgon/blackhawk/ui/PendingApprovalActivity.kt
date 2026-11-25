package com.cabgon.blackhawk.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.data.user.BiometricCredentialStore
import com.cabgon.blackhawk.util.SessionFlags
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class PendingApprovalActivity : AppCompatActivity() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private val session by lazy { UserSessionStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.enableEdgeToEdge(window)
        applyBrandSystemBars()
        setContentView(R.layout.activity_pending_approval)
        findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).applySafeAreaPadding()

        val tv = findViewById<TextView>(R.id.tvPendingMsg)
        val btnRetry = findViewById<Button>(R.id.btnRetryStatus)
        val btnLogout = findViewById<Button>(R.id.btnLogoutPending)

        val name = session.getProfile()?.nombre ?: getString(R.string.layout_usuario)
        tv.text = getString(R.string.ui_approval_pending_message, name)

        btnRetry.setOnClickListener { checkAgain() }
        btnLogout.setOnClickListener { logout() }

        // Verificación inicial
        checkAgain()
    }

    private fun checkAgain() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            goLogin()
            return
        }

        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) return@addOnSuccessListener
                if (!session.saveProfileFromDocument(doc, uid)) return@addOnSuccessListener

                when (doc.getString("status")?.trim()?.lowercase() ?: "") {
                    "approved" -> {
                        Toast.makeText(this, "Bienvenido, tu registro ha sido aprobado.", Toast.LENGTH_LONG).show()
                        startActivity(Intent(this, StartupActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                    "rejected" -> {
                        startActivity(Intent(this, RejectedActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                }
            }
    }

    private fun logout() {
        // ✅ Reset: siguiente login debe pasar por Startup normal
        SessionFlags.startupCompleted = false

        auth.signOut()
        session.clear()
        BiometricCredentialStore(this).clear()
        goLogin()
    }

    private fun goLogin() {
        startActivity(Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }
}
