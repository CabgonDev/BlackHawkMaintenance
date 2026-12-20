package com.cabgon.blackhawk.ui.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.databinding.FragmentManualsBinding
import com.cabgon.blackhawk.databinding.ItemManualBinding
import com.cabgon.blackhawk.databinding.ItemManualFolderBinding
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.fragments.IadsManualTree.Document
import com.cabgon.blackhawk.ui.fragments.IadsManualTree.Folder
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.ui.util.dispatchListDiff
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ManualsFragment : Fragment() {

    private var _b: FragmentManualsBinding? = null
    private val b get() = _b!!

    private val manualsAdapter = ManualsAdapter()
    private lateinit var treeDecoration: ManualTreeDecoration
    private var manuals: List<PackageManager.ManualMeta> = emptyList()
    private var tree: IadsManualTree? = null
    private var rows: List<IadsManualTree.Row> = emptyList()
    private val expanded = mutableSetOf(IadsManualTree.ROOT)
    private var treeScroll: Parcelable? = null
    private var loadedPackage: PackageManager.Pkg? = null
    private var catalogJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getIntArray(EXPANDED)?.let {
            expanded.clear()
            expanded.addAll(it.toList())
        }
        treeScroll = savedInstanceState?.let {
            BundleCompat.getParcelable(it, TREE_SCROLL, Parcelable::class.java)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntArray(EXPANDED, expanded.toIntArray())
        outState.putParcelable(TREE_SCROLL, treeScroll)
    }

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

        b.rvManuals.apply {
            layoutManager = LinearLayoutManager(requireContext())
            treeDecoration = ManualTreeDecoration(context)
            addItemDecoration(treeDecoration)
            manualsAdapter.stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
            adapter = manualsAdapter
            setHasFixedSize(true)
        }

        b.edtManualFilter.setOnEditorActionListener { field, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            WindowCompat.getInsetsController(requireActivity().window, field).hide(WindowInsetsCompat.Type.ime())
            true
        }
        b.edtManualFilter.doAfterTextChanged { editable ->
            if (loadedPackage != null) {
                val query = editable?.toString().orEmpty()
                applyFilter(query)
                if (query.isNotBlank()) b.rvManuals.scrollToPosition(0)
            }
        }
        renderHeader(currentPackage())
        b.txtManualsCount.setText(R.string.ui_loading)
    }

    override fun onResume() {
        super.onResume()
        reloadManuals()
    }

    private fun reloadManuals() {
        if (_b == null) return
        catalogJob?.cancel()
        val pkgEnum = currentPackage()
        val viewBinding = b
        val fragmentContext = requireContext()
        val previousTree = tree
        val previousCatalog = manuals
        if (loadedPackage != null && loadedPackage != pkgEnum) {
            loadedPackage = null
            treeScroll = null
            b.rvManuals.isVisible = false
            b.cardManualsEmpty.isVisible = false
            renderHeader(pkgEnum)
            b.txtManualsCount.setText(R.string.ui_loading)
        }
        catalogJob = viewLifecycleOwner.lifecycleScope.launch {
            val (loaded, index) = try {
                withContext(Dispatchers.IO) {
                    val catalog = ManualCatalogStore.resolveManuals(fragmentContext, pkgEnum)
                    val navigation = when {
                        pkgEnum != PackageManager.Pkg.IADS || catalog.isEmpty() -> null
                        previousTree != null && catalog == previousCatalog -> previousTree
                        else -> loadTree(fragmentContext, catalog)
                    }
                    catalog to navigation
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w("Manuals", "The installed manual catalog is unavailable", error)
                emptyList<PackageManager.ManualMeta>() to null
            }
            if (_b !== viewBinding || currentPackage() != pkgEnum) return@launch
            manuals = loaded
            tree = index
            loadedPackage = pkgEnum
            renderHeader(pkgEnum)
            applyFilter(viewBinding.edtManualFilter.text?.toString().orEmpty())
        }
    }

    private fun loadTree(context: Context, catalog: List<PackageManager.ManualMeta>): IadsManualTree? {
        return try {
            context.assets.open(IadsManualTree.ASSET).bufferedReader().use {
                IadsManualTree.read(it, catalog, context.getString(R.string.iads_manuals_other))
            }
        } catch (error: java.io.IOException) {
            AppLog.w("Manuals", "Cannot read IADS tree, using catalog order", error)
            null
        } catch (error: IllegalArgumentException) {
            AppLog.w("Manuals", "Invalid IADS tree, using catalog order", error)
            null
        }
    }

    private fun applyFilter(query: String) {
        if (_b == null) return
        val index = tree
        val layout = b.rvManuals.layoutManager
        if (index != null && query.isNotBlank() && treeScroll == null) {
            treeScroll = layout?.onSaveInstanceState()
        }
        val oldRows = rows
        rows = when {
            index == null -> ManualsFilter.filter(manuals, query).map { Document(it) }
            query.isBlank() -> index.visible(expanded)
            else -> index.search(query)
        }
        treeDecoration.setRows(if (index != null && query.isBlank()) rows else emptyList())
        dispatchListDiff(manualsAdapter, oldRows, rows)
        if (query.isBlank() && index != null) {
            treeScroll?.let { layout?.onRestoreInstanceState(it) }
            treeScroll = null
        }
        renderCount(query)
        renderEmptyState()
    }

    private fun renderHeader(pkgEnum: PackageManager.Pkg) {
        val iads = pkgEnum == PackageManager.Pkg.IADS
        val showTree = iads && (loadedPackage == null || tree != null)
        b.txtManualsTitle.setText(if (iads) R.string.layout_manuales_tecnicos else R.string.manuales)
        b.txtManualsPackage.setText(if (iads) R.string.iads else R.string.sikorsky)
        b.edtManualFilter.setHint(
            if (showTree) R.string.iads_manuals_hint else R.string.manuals_filter_hint
        )
    }

    private fun renderCount(query: String) {
        b.txtManualsCount.text = if (query.isBlank()) {
            resources.getQuantityString(
                R.plurals.manuals_count,
                manuals.size,
                manuals.size
            )
        } else {
            resources.getQuantityString(
                R.plurals.manuals_filtered_count,
                manuals.size,
                rows.size,
                manuals.size
            )
        }
    }

    private fun renderEmptyState() {
        val isEmpty = rows.isEmpty()
        b.cardManualsEmpty.isVisible = isEmpty
        b.rvManuals.isVisible = !isEmpty
        if (isEmpty) {
            val noMatches = manuals.isNotEmpty()
            b.txtManualsEmptyTitle.setText(
                if (noMatches) R.string.manuals_filter_no_matches
                else R.string.layout_no_hay_manuales_disponibles
            )
            b.txtManualsEmptyBody.setText(
                if (noMatches) R.string.manuals_filter_no_matches_body
                else R.string.layout_manuals_revisa_el_paquete_seleccionado_o_sincroniza_el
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

    private fun toggle(position: Int) {
        val index = tree ?: return
        val folder = rows.getOrNull(position) as? Folder ?: return
        if (!expanded.add(folder.id)) expanded.remove(folder.id)
        val oldSize = rows.size
        rows = index.visible(expanded)
        treeDecoration.setRows(rows)
        val delta = rows.size - oldSize
        manualsAdapter.notifyItemChanged(position, folder.id)
        if (delta > 0) manualsAdapter.notifyItemRangeInserted(position + 1, delta)
        if (delta < 0) manualsAdapter.notifyItemRangeRemoved(position + 1, -delta)
    }

    private inner class ManualsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) =
            if (rows[position] is Folder) R.layout.item_manual_folder else R.layout.item_manual

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                R.layout.item_manual_folder -> FolderVH(ItemManualFolderBinding.inflate(inflater, parent, false))
                else -> ManualVH(ItemManualBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            if (holder is FolderVH) {
                val folder = row as Folder
                val open = folder.id in expanded
                with(holder.binding) {
                    root.isActivated = open
                    imgFolderArrow.rotation = if (open) 90f else 0f
                    txtManualTitle.text = folder.name
                    txtManualCount.text = getString(R.string.iads_manuals_folder_count, folder.count)
                    txtManualCount.contentDescription =
                        resources.getQuantityString(R.plurals.manuals_count, folder.count, folder.count)
                    root.setOnClickListener { toggle(holder.bindingAdapterPosition) }
                    ViewCompat.setStateDescription(root, getString(
                        if (open) R.string.iads_manuals_expanded else R.string.iads_manuals_collapsed
                    ))
                    ViewCompat.replaceAccessibilityAction(root, AccessibilityActionCompat.ACTION_CLICK,
                        getString(if (open) R.string.iads_manuals_collapse else R.string.iads_manuals_expand)
                    ) { view, _ -> view.performClick() }
                }
                return
            }

            val doc = row as Document
            val meta = doc.manual
            val ctx = holder.itemView.context
            val title = Prefs.getManualCustomTitle(ctx, meta.id)?.takeIf { it.isNotBlank() } ?: doc.title
            val lastPage = Prefs.getManualLastPage1(ctx, meta.remotePath)
            val page = getString(R.string.manuals_last_page_fmt, lastPage)
            with((holder as ManualVH).binding) {
                txtTitle.text = title
                val label = doc.wp?.let { getString(R.string.iads_manuals_wp, it) }
                    ?: getString(R.string.manuals_pdf_badge)
                txtMeta.text = getString(R.string.manuals_metadata, label, page)
            }

            holder.itemView.setOnClickListener {
                val intent = Intent(ctx, PdfViewerActivity::class.java).apply {
                    putExtra(PdfViewerActivity.EXTRA_ASSET_PATH, meta.remotePath)
                    putExtra(PdfViewerActivity.EXTRA_PAGE, lastPage)
                }
                ctx.startActivity(intent)
            }
        }
    }

    private class FolderVH(val binding: ItemManualFolderBinding) : RecyclerView.ViewHolder(binding.root)
    private class ManualVH(val binding: ItemManualBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onDestroyView() {
        catalogJob?.cancel()
        catalogJob = null
        b.rvManuals.adapter = null
        treeDecoration.setRows(emptyList())
        manuals = emptyList()
        loadedPackage = null
        tree = null
        rows = emptyList()
        _b = null
        super.onDestroyView()
    }

    private companion object {
        const val EXPANDED = "iads_expanded_folders"
        const val TREE_SCROLL = "iads_tree_scroll"
    }
}
