package com.cabgon.blackhawk.admin.generalities

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.databinding.FragmentAdminGeneralitiesDraftBinding
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.Roles
import com.cabgon.blackhawk.util.navigateClean
import kotlinx.coroutines.launch

class AdminGeneralitiesDraftFragment : Fragment() {

    private var _b: FragmentAdminGeneralitiesDraftBinding? = null
    private val b get() = _b!!

    private val repo = AdminGeneralitiesRepository()
    private val importService = AdminGeneralitiesImportService()
    private val publishService = AdminGeneralitiesPublishService()
    private val statusService = AdminGeneralitiesStatusService()

    private lateinit var adapter: AdminGeneralitiesDraftAdapter
    private var role: String = Roles.USER
    private var isBusy: Boolean = false

    private val canEdit: Boolean
        get() = Roles.normalize(role) == Roles.DEVELOPER

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentAdminGeneralitiesDraftBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        role = Roles.normalize(UserSessionStore(requireContext()).getProfile()?.role)
        AppLog.d(TAG, "Opened Generalidades admin draft")

        b.txtRole.text = getString(R.string.admin_role, role)
        b.txtStatus.text = getString(R.string.admin_generalities_status_loading)

        adapter = AdminGeneralitiesDraftAdapter(
            canEdit = canEdit,
            onOpen = { doc -> openEditor(doc) },
            onToggleDeleted = { doc ->
                if (!canEdit || isBusy) return@AdminGeneralitiesDraftAdapter
                viewLifecycleOwner.lifecycleScope.launch {
                    setBusy(true, "Actualizando estado…")
                    val ok = repo.setDeleted(doc.id, !doc.isDeleted)
                    setBusy(false, if (ok) "Listo." else "No se pudo actualizar.")
                    if (!ok) toast("No se pudo actualizar.")
                }
            }
        )

        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        b.btnAdd.setOnClickListener {
            if (!canEdit) return@setOnClickListener toast("Solo Developer puede editar.")
            if (isBusy) return@setOnClickListener
            openEditor(null)
        }

        b.btnImportStable.setOnClickListener {
            if (!canEdit) return@setOnClickListener toast("Solo Developer puede editar.")
            if (isBusy) return@setOnClickListener

            viewLifecycleOwner.lifecycleScope.launch {
                setBusy(true, "Importando desde STABLE…")
                val res = importService.importFromStableToDraft(requireContext().applicationContext)
                setBusy(false, res.message)
                if (!res.ok) toast(res.message)
                refreshOtaStatus()
            }
        }

        b.btnPublishStable.setOnClickListener {
            if (!canEdit) return@setOnClickListener toast("Solo Developer puede editar.")
            if (isBusy) return@setOnClickListener

            viewLifecycleOwner.lifecycleScope.launch {
                setBusy(true, "Publicando STABLE…")
                val res = publishService.publishStable(requireContext().applicationContext)
                setBusy(false, res.message)
                if (!res.ok) toast(res.message)
                refreshOtaStatus()
            }
        }

        b.btnRollback.setOnClickListener {
            if (!canEdit) return@setOnClickListener toast("Solo Developer puede editar.")
            if (isBusy) return@setOnClickListener
            navigateClean(AdminGeneralitiesRollbackFragment(), addToBackStack = true)
        }

        repo.observeDraft { list ->
            val binding = _b ?: return@observeDraft
            adapter.submitList(list)
            binding.txtCount.text = getString(
                R.string.admin_generalities_section_count, list.count { !it.isDeleted }, list.size
            )
        }

        // Cargar estado OTA del canal stable
        refreshOtaStatus()
        applyEnabledState()
    }

    private fun openEditor(doc: AdminGeneralitySectionDoc?) {
        navigateClean(AdminGeneralitiesEditSectionFragment.newInstance(doc?.id.orEmpty()), addToBackStack = true)
    }

    private fun setBusy(busy: Boolean, status: String) {
        isBusy = busy
        b.txtStatus.text = status
        applyEnabledState()
    }

    private fun applyEnabledState() {
        val enabled = canEdit && !isBusy
        val alpha = if (enabled) 1f else 0.35f

        b.btnAdd.isEnabled = enabled
        b.btnImportStable.isEnabled = enabled
        b.btnPublishStable.isEnabled = enabled
        b.btnRollback.isEnabled = enabled

        b.btnAdd.alpha = alpha
        b.btnImportStable.alpha = alpha
        b.btnPublishStable.alpha = alpha
        b.btnRollback.alpha = alpha
    }

    private fun refreshOtaStatus() {
        viewLifecycleOwner.lifecycleScope.launch {
            val status = statusService.getStableStatus()
            val binding = _b ?: return@launch
            if (status == null) {
                binding.txtStatus.text = getString(R.string.admin_generalities_ota_missing)
                return@launch
            }
            binding.txtStatus.text = getString(R.string.admin_generalities_ota_status, status.version, status.storagePath)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        repo.close()
        _b = null
    }

    companion object {
        private const val TAG = "AdminGenUI"
    }
}
