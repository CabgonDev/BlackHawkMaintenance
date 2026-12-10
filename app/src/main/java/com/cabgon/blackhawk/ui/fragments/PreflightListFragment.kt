package com.cabgon.blackhawk.ui.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.preflight.ChecklistStore
import com.cabgon.blackhawk.data.preflight.PreflightRemoteSync
import com.cabgon.blackhawk.data.preflight.PreflightRepository
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.databinding.FragmentPreflightListBinding
import com.cabgon.blackhawk.ui.fragments.PreflightChecklistFragment.Companion.newInstance
import com.cabgon.blackhawk.ui.preflight.PreflightAdapter
import com.cabgon.blackhawk.ui.preflight.PreflightNewDialog
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PreflightListFragment : Fragment() {

    private var _b: FragmentPreflightListBinding? = null
    private val b get() = _b!!

    private lateinit var repo: PreflightRepository
    private lateinit var adapter: PreflightAdapter
    private lateinit var remoteSync: PreflightRemoteSync

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentPreflightListBinding.inflate(inflater, container, false)
        repo = PreflightRepository(requireContext())
        remoteSync = PreflightRemoteSync(
            context = requireContext(),
            firestore = FirebaseFirestore.getInstance()
        )
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        parentFragmentManager.setFragmentResultListener(
            PreflightNewDialog.REQUEST_KEY,
            viewLifecycleOwner
        ) { _, result ->
            viewLifecycleOwner.lifecycleScope.launch {
                val checklist = ChecklistStore.loadPreflight(requireContext())
                val templateTitles = ChecklistStore.flattenTitles(checklist)

                val id = repo.createInspection(
                    fechaMillis = result.getLong(PreflightNewDialog.RESULT_FECHA_MILLIS),
                    hora24 = result.getString(PreflightNewDialog.RESULT_HORA_24).orEmpty(),
                    matAeronave = result.getString(PreflightNewDialog.RESULT_MAT_AERONAVE).orEmpty(),
                    tecnicoGrado = result.getString(PreflightNewDialog.RESULT_GRADO).orEmpty(),
                    tecnicoEspecialidad = result.getString(PreflightNewDialog.RESULT_ESP).orEmpty(),
                    tecnicoNombre = result.getString(PreflightNewDialog.RESULT_NOMBRE).orEmpty(),
                    hsTotales = result.getString(PreflightNewDialog.RESULT_HS_TOT),
                    hsDisponibles = result.getString(PreflightNewDialog.RESULT_HS_DISP),
                    tecnicoMatricula = result.getString(PreflightNewDialog.RESULT_MAT_TEC),
                    templateTitles = templateTitles
                )

                parentFragmentManager.beginTransaction()
                    .replace((requireView().parent as ViewGroup).id, newInstance(id))
                    .addToBackStack(null)
                    .commit()
            }
        }

        adapter = PreflightAdapter(
            onClick = { id ->
                parentFragmentManager.beginTransaction()
                    .replace((requireView().parent as ViewGroup).id, newInstance(id))
                    .addToBackStack(null)
                    .commit()
            },
            onDelete = { id ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Eliminar inspección")
                    .setMessage("¿Seguro que deseas eliminar esta inspección? Esta acción no se puede deshacer.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Eliminar") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            val uid = UserSessionStore(requireContext()).getProfile()?.uid.orEmpty()
                            remoteSync.deleteRemoteByLocalId(id, uid)
                            repo.delete(id)
                        }
                    }
                    .show()
            }
        )

        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            repo.observe().collectLatest { rows ->
                adapter.submit(rows)
                renderDashboard(rows)
            }
        }

        b.fab.setOnClickListener { showCreateDialog() }
        b.btnCreateFirst.setOnClickListener { showCreateDialog() }
    }

    override fun onResume() {
        super.onResume()

        val profile = UserSessionStore(requireContext()).getProfile()
        val uid = profile?.uid ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            remoteSync.pullFromRemote(uid)
            remoteSync.syncDirtyInspections(uid)
        }
    }

    private fun renderDashboard(rows: List<PreflightRepository.InspectionWithItems>) {
        val total = rows.size
        val completed = rows.count { inspection ->
            inspection.items.isNotEmpty() && inspection.items.all { it.checked }
        }
        val inProgress = rows.count { inspection ->
            val done = inspection.items.count { it.checked }
            done in 1 until inspection.items.size
        }

        b.tvTotalCount.text = getString(R.string.ui_count, total)
        b.tvCompleteCount.text = getString(R.string.ui_count, completed)
        b.tvProcessCount.text = getString(R.string.ui_count, inProgress)

        val hasItems = total > 0
        b.emptyState.isVisible = !hasItems
        b.recycler.isVisible = hasItems
    }

    private fun showCreateDialog() {
        PreflightNewDialog.newInstance()
            .show(parentFragmentManager, "new_preflight")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
