package com.cabgon.blackhawk.ui.admin.enruta

import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.databinding.FragmentAdminEnrutaBinding
import com.cabgon.blackhawk.ui.enruta.EnRutaDetailFragment
import com.cabgon.blackhawk.util.Roles
import com.cabgon.blackhawk.util.navigateClean
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import java.util.Date


class AdminEnRutaFragment : Fragment() {

    private var _b: FragmentAdminEnrutaBinding? = null
    private val b get() = _b!!

    private lateinit var repo: AdminEnRutaRepository
    private lateinit var adapter: AdminEnRutaAdapter

    private var role: String = Roles.USER
    private var canCreateDelete: Boolean = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val binding = FragmentAdminEnrutaBinding.inflate(inflater, container, false)
        binding.txtHeaderDescription.isVisible =
            binding.root.resources.getBoolean(R.bool.admin_enruta_header_description_visible)
        _b = binding
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val currentProfile = UserSessionStore(requireContext()).getProfile()
        role = Roles.normalize(currentProfile?.role)
        canCreateDelete = Roles.isAtLeast(role, Roles.MODERATOR)

        b.txtRole.text = getString(R.string.admin_role, role)
        b.btnCreate.isVisible = canCreateDelete

        repo = AdminEnRutaRepository()
        adapter = AdminEnRutaAdapter(
            canDelete = canCreateDelete,
            onOpen = { mat ->
                navigateClean(EnRutaDetailFragment.newInstance(mat), addToBackStack = true, backStackName = "enruta_detail_$mat")
            },
            onDelete = { item ->
                confirmDelete(item.matAeronave)
            }
        )

        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        b.btnCreate.setOnClickListener { showCreateDialog() }

        b.progress.isVisible = true
        b.txtStatus.text = getString(R.string.ui_loading)

        repo.observe { list ->
            val binding = _b ?: return@observe
            binding.progress.isVisible = false
            binding.txtStatus.text = getString(R.string.admin_en_ruta_count, list.size)
            adapter.submit(list)
        }
    }

    private fun showCreateDialog() {
        if (!canCreateDelete) {
            Toast.makeText(requireContext(), "No tienes permisos para crear.", Toast.LENGTH_SHORT).show()
            return
        }

        val input = EditText(requireContext()).apply {
            hint = "Matrícula (docId), ej: 1101"
        }

        AlertDialog.Builder(requireContext())
            .setTitle("Crear En Ruta")
            .setMessage("Se creará el documento en Firestore en_ruta/{mat} con valores por defecto.\nAparecerá en la lista En Ruta al sincronizar.")
            .setView(input)
            .setPositiveButton("Crear") { _, _ ->
                val mat = input.text.toString().trim()
                if (mat.isBlank()) {
                    Toast.makeText(requireContext(), "Matrícula requerida.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val profile = UserSessionStore(requireContext()).getProfile()
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: profile?.uid ?: "unknown"
                val now = System.currentTimeMillis()
                val lastEditDate = DateFormat.format("dd/MM/yyyy HH:mm", Date(now)).toString()

                viewLifecycleOwnerLiveData.value?.lifecycleScope?.launch {
                    b.progress.isVisible = true
                    val ok = repo.createDefault(
                        mat = mat,
                        actorUid = uid,
                        actorGrade = profile?.grado.orEmpty(),
                        actorName = profile?.nombre.orEmpty(),
                        now = now,
                        lastEditDate = lastEditDate
                    )
                    b.progress.isVisible = false
                    if (ok) Toast.makeText(requireContext(), "Creado: $mat", Toast.LENGTH_LONG).show()
                    else Toast.makeText(requireContext(), "No se pudo crear (revisa rules).", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDelete(mat: String) {
        if (!canCreateDelete) return

        AlertDialog.Builder(requireContext())
            .setTitle("Borrar En Ruta")
            .setMessage("Esto borrará el documento en_ruta/$mat y su subcolección recargas.\n¿Continuar?")
            .setPositiveButton("Borrar") { _, _ ->
                viewLifecycleOwnerLiveData.value?.lifecycleScope?.launch {
                    b.progress.isVisible = true
                    val ok = repo.delete(mat)
                    b.progress.isVisible = false
                    if (ok) Toast.makeText(requireContext(), "Borrado: $mat", Toast.LENGTH_LONG).show()
                    else Toast.makeText(requireContext(), "No se pudo borrar (revisa rules).", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        repo.close()
        _b = null
    }
}
