package com.cabgon.blackhawk.ui.admin.users

import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.toColorInt
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.data.user.UserSessionPolicy
import com.cabgon.blackhawk.databinding.FragmentUsersListBinding
import com.cabgon.blackhawk.util.LogoutBus
import com.cabgon.blackhawk.util.Roles
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class UsersListFragment : Fragment() {

    enum class Mode { REGISTRADOS, DEVELOPERS, ADMINISTRADORES, MODERADORES, SOLICITUDES, RESTABLECIMIENTOS }

    private var _b: FragmentUsersListBinding? = null
    private val b get() = _b!!

    private val db by lazy { FirebaseFirestore.getInstance() }
    private var reg: ListenerRegistration? = null
    private val viewDialogs = mutableSetOf<Dialog>()

    private lateinit var adapter: UsersAdapter
    private lateinit var mode: Mode

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = Mode.valueOf(requireArguments().getString(ARG_MODE)!!)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentUsersListBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = UsersAdapter(
            mode = mode,
            onUserClick = { u -> onUserClicked(u) },
            onApprove = { u -> reviewRequest(u, approve = true) },
            onReject = { u -> reviewRequest(u, approve = false) }
        )

        if (mode == Mode.RESTABLECIMIENTOS) b.txtEmpty.setText(R.string.device_reset_empty)
        b.recyclerUsers.layoutManager = LinearLayoutManager(requireContext())
        b.recyclerUsers.adapter = adapter

        listenUsers()
    }

    private fun listenUsers() {
        reg?.remove()

        var q: Query = db.collection("users")

        q = when (mode) {
            Mode.SOLICITUDES ->
                q.whereEqualTo("status", "pending")

            Mode.RESTABLECIMIENTOS ->
                q.whereEqualTo("deviceBindingReset.status", "pending")

            Mode.REGISTRADOS ->
                q.whereEqualTo("status", "approved")
                    .whereEqualTo("role", "user")

            Mode.MODERADORES ->
                q.whereEqualTo("status", "approved")
                    .whereEqualTo("role", "moderator")

            Mode.ADMINISTRADORES ->
                q.whereEqualTo("status", "approved")
                    .whereEqualTo("role", "admin")

            Mode.DEVELOPERS ->
                q.whereEqualTo("status", "approved")
                    .whereEqualTo("role", "developer")
        }

        reg = q.addSnapshotListener { snap, e ->
            val binding = _b ?: return@addSnapshotListener
            if (e != null) {
                if (!LogoutBus.isLoggingOut()) {
                    Toast.makeText(requireContext(), "Error: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
                return@addSnapshotListener
            }

            val list = snap?.documents?.mapNotNull { d ->
                val resetId = if (mode == Mode.RESTABLECIMIENTOS) {
                    if (d.getString("uid") != d.id || d.getString("status") != "approved" ||
                        d.getString("deviceBindingReset.requesterUid") != d.id ||
                        d.getBoolean("deletionPending") == true || d.getBoolean("authSyncPending") == true
                    ) return@mapNotNull null
                    d.getString("deviceBindingReset.requestId")?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                } else null
                AdminUserItem(
                    uid = d.getString("uid") ?: d.id,
                    nombre = d.getString("nombre") ?: "(sin nombre)",
                    email = d.getString("email") ?: "",
                    role = d.getString("role") ?: "user",
                    status = d.getString("status") ?: "approved",
                    deviceLastSeenAt = d.getTimestamp("deviceLastSeenAt"),
                    appLastSeenAt = d.getTimestamp("appLastSeenAt"),
                    appVersionCode = d.getLong("appVersionCode"),
                    appVersionName = d.getString("appVersionName") ?: "",
                    resetRequestId = resetId,
                    resetRequestedAt = if (resetId == null) null else d.getTimestamp("deviceBindingReset.requestedAt")
                ).takeIf { mode != Mode.RESTABLECIMIENTOS || canManageUser(it) }
            }.orEmpty()
                .sortedBy { it.nombre.lowercase() }

            adapter.submitList(list)
            binding.txtEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun reviewRequest(user: AdminUserItem, approve: Boolean) {
        if (mode == Mode.SOLICITUDES) {
            setStatus(user.uid, if (approve) "approved" else "rejected")
            return
        }
        val requestId = user.resetRequestId ?: return
        if (mode != Mode.RESTABLECIMIENTOS || !canManageUser(user)) return
        val message = if (approve) R.string.device_reset_confirm else R.string.device_reset_reject
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(if (approve) R.string.device_reset_confirm_title else R.string.device_reset_reject_title)
            .setMessage(getString(message, user.nombre, user.email, user.resetFolio))
            .setNegativeButton(R.string.cancelar, null)
            .setPositiveButton(if (approve) R.string.layout_autorizar else R.string.rechazar) { _, _ ->
                if (canManageUser(user)) {
                    performAdminOperation(
                        "adminReviewDeviceBindingReset",
                        mapOf(
                            "targetUid" to user.uid,
                            "requestId" to requestId,
                            "decision" to if (approve) "approve" else "reject"
                        ),
                        getString(if (approve) R.string.device_reset_authorized else R.string.device_reset_rejected)
                    )
                }
            }
            .create()
        showViewDialog(dialog)
    }

    private fun onUserClicked(u: AdminUserItem) {
        if (_b == null || !isAdded) return
        if (mode == Mode.SOLICITUDES || mode == Mode.RESTABLECIMIENTOS) return

        if (!canManageUser(u)) {
            Toast.makeText(requireContext(), "Sin permisos.", Toast.LENGTH_SHORT).show()
            return
        }

        showRolePickerDialog(u)
    }

    private fun canManageUser(u: AdminUserItem): Boolean {
        if (_b == null || !isAdded) return false
        val currentContext = context ?: return false
        val profile = UserSessionStore(currentContext).getProfile() ?: return false
        val authenticatedUid = FirebaseAuth.getInstance().currentUser?.uid ?: return false
        val myRole = Roles.normalize(profile.role)
        return UserSessionPolicy.isApproved(profile.uid, authenticatedUid, profile.status)
            && myRole in setOf(Roles.ADMIN, Roles.DEVELOPER)
            && u.uid.isNotBlank() && u.uid != authenticatedUid
            && (myRole == Roles.DEVELOPER || Roles.normalize(u.role) != Roles.DEVELOPER)
    }

    private fun showRolePickerDialog(u: AdminUserItem) {
        if (!canManageUser(u)) return
        val roleLabels = listOf("Usuario", "Moderador", "Administrador", "Developer")
        val roleValues = listOf("user", "moderator", "admin", "developer")

        var selectedIndex = roleValues.indexOf(u.role).coerceAtLeast(0)

        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        val bg = if (isNight) "#1E1E1E".toColorInt() else Color.WHITE
        val fg = if (isNight) Color.WHITE else Color.BLACK
        val btnAccent = if (isNight) "#90CAF9".toColorInt() else "#1565C0".toColorInt()
        val btnDanger = if (isNight) "#FF8A80".toColorInt() else "#C62828".toColorInt()

        val v = layoutInflater.inflate(R.layout.dialog_role_picker, null, false)

        val tvTitle = v.findViewById<TextView>(R.id.tvRoleTitle)
        val tvMsg = v.findViewById<TextView>(R.id.tvRoleMsg)
        val rg = v.findViewById<RadioGroup>(R.id.rgRoles)

        val btnApply = v.findViewById<TextView>(R.id.btnApply)
        val btnCancel = v.findViewById<TextView>(R.id.btnCancel)
        val btnDelete = v.findViewById<TextView>(R.id.btnDelete)
        val btnSuspend = v.findViewById<TextView>(R.id.btnSuspend)

        v.setBackgroundColor(bg)

        tvTitle.text = u.nombre
        tvTitle.setTextColor(fg)
        tvMsg.setTextColor(fg)

        btnApply.setTextColor(btnAccent)
        btnCancel.setTextColor(btnAccent)
        btnDelete.setTextColor(btnDanger)
        btnDelete.visibility = if (canManageUser(u)) View.VISIBLE else View.GONE
        btnSuspend.setTextColor(btnDanger)

        rg.removeAllViews()
        roleLabels.forEachIndexed { idx, label ->
            val rb = RadioButton(requireContext())
            rb.text = label
            rb.setTextColor(fg)
            rb.id = View.generateViewId()
            rb.isChecked = idx == selectedIndex
            rb.setPadding(6, 18, 6, 18)
            rg.addView(rb)
        }

        rg.setOnCheckedChangeListener { group, checkedId ->
            val index = (0 until group.childCount).indexOfFirst { group.getChildAt(it).id == checkedId }
            if (index >= 0) selectedIndex = index
        }

        val dialog: Dialog = AlertDialog.Builder(requireContext())
            .setView(v)
            .create()

        btnCancel.setOnClickListener { dialog.dismiss() }

        btnDelete.setOnClickListener {
            dialog.dismiss()
            if (canManageUser(u)) showDeleteConfirmDialog(u)
        }

        btnApply.setOnClickListener {
            val newRole = roleValues.getOrNull(selectedIndex) ?: return@setOnClickListener
            dialog.dismiss()
            if (canManageUser(u)) setRole(u.uid, newRole)
        }

        btnSuspend.setOnClickListener {
            dialog.dismiss()
            if (canManageUser(u)) showSuspendDialog(u)
        }

        showViewDialog(dialog)
    }

    private fun showSuspendDialog(u: AdminUserItem) {
        if (!canManageUser(u)) return
        val et = EditText(requireContext()).apply {
            hint = "Motivo de suspensión (opcional)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }

        val dlg = AlertDialog.Builder(requireContext())
            .setTitle("Suspender a ${u.nombre}")
            .setMessage("El usuario será bloqueado y expulsado si está conectado.\n\nMotivo:")
            .setView(et)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Suspender") { _, _ ->
                if (canManageUser(u)) {
                    val reason = et.text?.toString()?.trim().orEmpty()
                    performAdminOperation("adminSuspendUser", mapOf("targetUid" to u.uid, "reason" to reason), "Usuario suspendido.")
                }
            }
            .create()

        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor("#C62828".toColorInt())
        }

        showViewDialog(dlg)
    }

    private fun performAdminOperation(name: String, payload: Map<String, String>, successMessage: String) {
        if (_b == null || !isAdded) return
        val owner = viewLifecycleOwnerLiveData.value ?: return
        owner.lifecycleScope.launch {
            try {
                val firebaseApp = FirebaseApp.getInstance()
                val auth = FirebaseAuth.getInstance(firebaseApp)
                val user = auth.currentUser ?: error("Sesion invalida.")
                user.getIdToken(true).await()
                check(auth.currentUser?.uid == user.uid) { "La sesion cambio. Vuelve a intentarlo." }
                FirebaseFunctions.getInstance(firebaseApp, "us-central1")
                    .getHttpsCallable(name).call(payload).await()
                if (!LogoutBus.isLoggingOut() && _b != null) {
                    Toast.makeText(requireContext(), successMessage, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!LogoutBus.isLoggingOut() && _b != null) {
                    Toast.makeText(requireContext(), error.localizedMessage ?: "No se pudo completar la operacion.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showDeleteConfirmDialog(u: AdminUserItem) {
        if (!canManageUser(u)) return
        val dlg = AlertDialog.Builder(requireContext())
            .setTitle("Confirmar eliminación")
            .setMessage("¿Estás seguro que deseas eliminar el registro de \"${u.nombre}\"?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                if (canManageUser(u)) deleteUserDoc(u.uid)
            }
            .create()

        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor("#C62828".toColorInt())
        }

        showViewDialog(dlg)
    }

    private fun showViewDialog(dialog: Dialog) {
        if (_b == null || !isAdded) return
        viewDialogs += dialog
        dialog.setOnDismissListener { viewDialogs -= dialog }
        dialog.show()
    }

    private fun setStatus(uid: String, status: String) = performAdminOperation(
        "adminSetUserStatus", mapOf("targetUid" to uid, "status" to status), "Estado actualizado."
    )

    private fun setRole(uid: String, role: String) = performAdminOperation(
        "adminSetUserRole", mapOf("targetUid" to uid, "role" to role), "Rol actualizado."
    )

    private fun deleteUserDoc(uid: String) = performAdminOperation(
        "adminDeleteUser", mapOf("targetUid" to uid), "Cuenta eliminada."
    )

    override fun onDestroyView() {
        _b?.recyclerUsers?.adapter = null
        _b = null
        reg?.remove()
        reg = null
        val dialogs = viewDialogs.toList()
        viewDialogs.clear()
        dialogs.forEach { dialog ->
            dialog.setOnDismissListener(null)
            dialog.dismiss()
        }
        super.onDestroyView()
    }

    companion object {
        private const val ARG_MODE = "mode"
        fun newInstance(mode: Mode) = UsersListFragment().apply {
            arguments = Bundle().apply { putString(ARG_MODE, mode.name) }
        }
    }
}
