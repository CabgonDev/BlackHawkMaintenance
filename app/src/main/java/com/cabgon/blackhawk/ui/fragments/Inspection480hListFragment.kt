package com.cabgon.blackhawk.ui.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.inspection480h.Inspection480hChecklistStore
import com.cabgon.blackhawk.data.inspection480h.Inspection480hRepository
import com.cabgon.blackhawk.databinding.FragmentInspection480hListBinding
import com.cabgon.blackhawk.ui.adapters.Inspection480hListAdapter
import com.cabgon.blackhawk.ui.inspection480h.Inspection480hChecklistFragment
import com.cabgon.blackhawk.util.NetworkGate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class Inspection480hListFragment : Fragment() {

    private var _b: FragmentInspection480hListBinding? = null
    private var offlineExitQueued = false
    private val b get() = _b!!

    private lateinit var repo: Inspection480hRepository
    private lateinit var adapter: Inspection480hListAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentInspection480hListBinding.inflate(inflater, container, false)
        repo = Inspection480hRepository(requireContext())
        return b.root
    }

    override fun onResume() {
        super.onResume()
        ensureOnlineListAccess()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        offlineExitQueued = false

        if (!ensureOnlineListAccess()) return
        if (!hasChecklistContent()) {
            parentFragmentManager.clearFragmentResult(CreateInspection480hDialogFragment.REQUEST_KEY)
            showChecklistUnavailable()
            return
        }

        parentFragmentManager.setFragmentResultListener(
            CreateInspection480hDialogFragment.REQUEST_KEY,
            viewLifecycleOwner
        ) { _, result ->
            if (!hasChecklistContent()) return@setFragmentResultListener
            val createdAt = result.getLong(CreateInspection480hDialogFragment.RESULT_CREATED_AT)
            val matAeronave = result.getString(CreateInspection480hDialogFragment.RESULT_MAT_AERONAVE).orEmpty()
            val hsTotales = result.getFloat(CreateInspection480hDialogFragment.RESULT_HS_TOTALES)
            val supervisorGrade = result.getString(CreateInspection480hDialogFragment.RESULT_SUPERVISOR_GRADE).orEmpty()
            val supervisorSpecialty = result.getString(CreateInspection480hDialogFragment.RESULT_SUPERVISOR_SPECIALTY).orEmpty()
            val supervisorFullName = result.getString(CreateInspection480hDialogFragment.RESULT_SUPERVISOR_FULL_NAME).orEmpty()
            val supervisorMatricula = result.getString(CreateInspection480hDialogFragment.RESULT_SUPERVISOR_MATRICULA).orEmpty()

            viewLifecycleOwner.lifecycleScope.launch {
                val id = runCatching {
                    repo.createInspection480h(
                        fechaEpochMillis = createdAt,
                        matAeronave = matAeronave,
                        hsTotales = hsTotales,
                        supervisorGrade = supervisorGrade,
                        supervisorSpecialty = supervisorSpecialty,
                        supervisorFullName = supervisorFullName,
                        supervisorMatricula = supervisorMatricula
                    )
                }.getOrElse {
                    Toast.makeText(requireContext(), it.message ?: "No se pudo crear la inspeccion.", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                parentFragmentManager.beginTransaction()
                    .replace(
                        (requireView().parent as ViewGroup).id,
                        Inspection480hChecklistFragment.newInstance(id)
                    )
                    .addToBackStack(null)
                    .commit()
            }
        }

        adapter = Inspection480hListAdapter(
            onClick = { id ->
                if (!NetworkGate.hasValidatedConnection(requireContext())) {
                    Toast.makeText(requireContext(), "Sin conexión. No se puede abrir el checklist.", Toast.LENGTH_SHORT).show()
                } else {
                    parentFragmentManager.beginTransaction()
                        .replace(
                            (requireView().parent as ViewGroup).id,
                            Inspection480hChecklistFragment.newInstance(id)
                        )
                        .addToBackStack(null)
                        .commit()
                }
            },
            onDelete = { id ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Eliminar inspección 480H")
                    .setMessage("¿Seguro que deseas eliminar esta inspección? Esta acción no se puede deshacer.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Eliminar") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            if (!NetworkGate.hasValidatedConnection(requireContext())) {
                                Toast.makeText(requireContext(), "Sin conexión. No se puede eliminar en este momento.", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            runCatching { repo.deleteInspection(id) }
                                .onFailure {
                                    Toast.makeText(requireContext(), it.message ?: "No se pudo eliminar la inspección.", Toast.LENGTH_SHORT).show()
                                }
                        }
                    }
                    .show()
            }
        )

        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        // Observar inspecciones con items para calcular % (igual que Preflight)
        viewLifecycleOwner.lifecycleScope.launch {
            repo.observeWithItems().collectLatest { rows ->
                adapter.submit(rows)

                val completed = rows.count { row ->
                    row.header.state == "closed"
                }
                val inProgress = rows.count { row ->
                    row.header.state != "closed"
                }

                b.tvMetricTotal.text = getString(R.string.ui_count, rows.size)
                b.tvMetricOpen.text = getString(R.string.ui_count, inProgress)
                b.tvMetricDone.text = getString(R.string.ui_count, completed)
                b.cardEmpty.isVisible = rows.isEmpty()
                b.recycler.isVisible = rows.isNotEmpty()
            }
        }

        // FAB → crea inspección 480H y navega directo al checklist
        b.fab.setOnClickListener {
            if (!NetworkGate.hasValidatedConnection(requireContext())) {
                Toast.makeText(requireContext(), "Sin conexión. No se puede crear una inspección nueva.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            CreateInspection480hDialogFragment.newInstance().show(parentFragmentManager, "create_inspection_480h")
        }
    }

    private fun ensureOnlineListAccess(): Boolean {
        if (offlineExitQueued) return false
        if (!NetworkGate.hasValidatedConnection(requireContext())) {
            val manager = parentFragmentManager
            if (!manager.isStateSaved) {
                offlineExitQueued = true
                Toast.makeText(requireContext(), "Necesitas conexión a internet para acceder a inspecciones.", Toast.LENGTH_SHORT).show()
                manager.popBackStack()
            }
            return false
        }
        return true
    }

    private fun hasChecklistContent(): Boolean = runCatching {
        val checklist = Inspection480hChecklistStore.loadChecklist(requireContext())
        Inspection480hChecklistStore.flattenItems(checklist).isNotEmpty()
    }.getOrDefault(false)

    private fun showChecklistUnavailable() {
        b.tvMetricTotal.text = "0"
        b.tvMetricOpen.text = "0"
        b.tvMetricDone.text = "0"
        b.recycler.isVisible = false
        b.cardEmpty.isVisible = true
        b.tvEmptyTitle.setText(R.string.inspection_480h_content_pending_title)
        b.tvEmptyBody.setText(R.string.inspection_480h_content_pending_body)
        b.fab.isVisible = false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
