package com.cabgon.blackhawk.ui.fragments

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.databinding.FragmentManualsBinding
import com.cabgon.blackhawk.databinding.ItemManualBinding
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.util.Prefs
import com.cabgon.blackhawk.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ManualsFragment : Fragment() {

    private var _b: FragmentManualsBinding? = null
    private val b get() = _b!!

    private lateinit var manualsAdapter: ManualsAdapter
    private var manuals: List<PackageManager.ManualMeta> = emptyList()
    private var visibleManuals: List<PackageManager.ManualMeta> = emptyList()
    private var catalogJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentManualsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        manualsAdapter = ManualsAdapter()

        b.rvManuals.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = manualsAdapter
            setHasFixedSize(true)
        }

        b.edtManualFilter.doAfterTextChanged { editable ->
            applyFilter(editable?.toString().orEmpty())
        }
        reloadManuals()
    }

    override fun onResume() {
        super.onResume()
        if (::manualsAdapter.isInitialized) {
            reloadManuals()
        }
    }

    private fun reloadManuals() {
        if (_b == null) return
        catalogJob?.cancel()
        val pkgEnum = currentPackage()
        val viewBinding = b
        val fragmentContext = requireContext()
        catalogJob = viewLifecycleOwner.lifecycleScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { ManualCatalogStore.resolveManuals(fragmentContext, pkgEnum) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w("Manuals", "The installed manual catalog is unavailable", error)
                emptyList()
            }
            if (_b !== viewBinding || currentPackage() != pkgEnum) return@launch
            manuals = loaded
            applyFilter(viewBinding.edtManualFilter.text?.toString().orEmpty())
        }
    }

    private fun applyFilter(query: String) {
        if (_b == null || !::manualsAdapter.isInitialized) return
        visibleManuals = ManualsFilter.filter(manuals, query)
        manualsAdapter.notifyDataSetChanged()
        renderHeader(currentPackage())
        renderEmptyState()
    }

    private fun renderHeader(pkgEnum: PackageManager.Pkg) {
        val (title, badge, subtitle) = when (pkgEnum) {
            PackageManager.Pkg.IADS -> Triple(
                "Manuales técnicos",
                "IADS",
                "Documentación tecnica, procedimientos y referencias del aeronave."
            )
            PackageManager.Pkg.SIKORSKY -> Triple(
                "Manuales",
                "Sikorsky",
                "Documentación tecnica, procedimientos y referencias del aeronave."
            )
        }

        b.txtManualsTitle.text = title
        b.txtManualsPackage.text = badge
        b.txtManualsSubtitle.text = subtitle
        val query = b.edtManualFilter.text?.toString().orEmpty()
        b.txtManualsCount.text = if (query.isBlank()) {
            resources.getQuantityString(
                com.cabgon.blackhawk.R.plurals.manuals_count,
                visibleManuals.size,
                visibleManuals.size
            )
        } else {
            resources.getQuantityString(
                com.cabgon.blackhawk.R.plurals.manuals_filtered_count,
                manuals.size,
                visibleManuals.size,
                manuals.size
            )
        }
    }

    private fun renderEmptyState() {
        val isEmpty = visibleManuals.isEmpty()
        b.cardManualsEmpty.isVisible = isEmpty
        b.rvManuals.isVisible = !isEmpty
        if (isEmpty) {
            val noMatches = manuals.isNotEmpty()
            b.txtManualsEmptyTitle.setText(
                if (noMatches) com.cabgon.blackhawk.R.string.manuals_filter_no_matches
                else com.cabgon.blackhawk.R.string.layout_no_hay_manuales_disponibles
            )
            b.txtManualsEmptyBody.setText(
                if (noMatches) com.cabgon.blackhawk.R.string.manuals_filter_no_matches_body
                else com.cabgon.blackhawk.R.string.layout_manuals_revisa_el_paquete_seleccionado_o_sincroniza_el
            )
        }
    }

    private fun currentPackage(): PackageManager.Pkg {
        val saved = Prefs.getPackage(requireContext())
        return try {
            if (saved.isNullOrBlank()) PackageManager.Pkg.SIKORSKY
            else PackageManager.Pkg.valueOf(saved)
        } catch (_: IllegalArgumentException) {
            PackageManager.Pkg.SIKORSKY
        }
    }

    private inner class ManualsAdapter : RecyclerView.Adapter<ManualVH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ManualVH {
            val inflater = LayoutInflater.from(parent.context)
            val binding = ItemManualBinding.inflate(inflater, parent, false)
            return ManualVH(binding)
        }

        override fun onBindViewHolder(holder: ManualVH, position: Int) {
            val meta = visibleManuals[position]
            val ctx = holder.b.root.context

            val manualKey = meta.id
            val customTitle = Prefs.getManualCustomTitle(ctx, manualKey)
            val titleToShow = customTitle?.takeIf { it.isNotBlank() } ?: meta.title
            val lastPage1 = Prefs.getManualLastPage1(ctx, meta.remotePath)

            holder.b.txtTitle.text = titleToShow
            holder.b.txtMeta.text = ctx.getString(com.cabgon.blackhawk.R.string.manuals_last_page_fmt, lastPage1)
            holder.b.txtAction.text = ctx.getString(com.cabgon.blackhawk.R.string.manuals_open_cta)
            holder.b.txtType.text = ctx.getString(com.cabgon.blackhawk.R.string.manuals_pdf_badge)

            holder.b.root.setOnClickListener {
                val intent = Intent(ctx, PdfViewerActivity::class.java).apply {
                    putExtra(PdfViewerActivity.EXTRA_ASSET_PATH, meta.remotePath)
                    putExtra(PdfViewerActivity.EXTRA_PAGE, lastPage1)
                }
                ctx.startActivity(intent)
            }
        }

        override fun getItemCount(): Int = visibleManuals.size
    }

    class ManualVH(val b: ItemManualBinding) : RecyclerView.ViewHolder(b.root)

    override fun onDestroyView() {
        catalogJob?.cancel()
        catalogJob = null
        super.onDestroyView()
        manuals = emptyList()
        visibleManuals = emptyList()
        _b = null
    }
}
