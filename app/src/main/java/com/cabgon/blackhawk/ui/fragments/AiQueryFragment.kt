package com.cabgon.blackhawk.ui.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.databinding.FragmentAiQueryBinding
import com.cabgon.blackhawk.databinding.ItemAiQueryHeaderBinding
import com.cabgon.blackhawk.ui.fragments.AiQueryViewModel.UiState
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.ui.pdf.PdfOpenLoadingPolicy
import com.cabgon.blackhawk.ui.pdf.PdfOpenOrigin
import com.cabgon.blackhawk.util.NetworkGuard
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class AiQueryFragment : Fragment() {

    private var binding: FragmentAiQueryBinding? = null
    private val model: AiQueryViewModel by viewModels()
    private var experimentalDialog: AlertDialog? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = FragmentAiQueryBinding.inflate(inflater, container, false).also {
        binding = it
    }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        NetworkGuard.internetAllowedForPartsOnly = false
        showExperimentalPopupOnce()

        val headerAdapter = QueryHeaderAdapter()
        val resultsAdapter = ResultsAdapter(
            initialExpandedManuals = model.expandedManuals,
            onExpandedManualsChanged = { model.expandedManuals = it },
            onOpenManual = ::openManual
        )
        binding?.rvCitations?.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = ConcatAdapter(headerAdapter, resultsAdapter)
            itemAnimator = null
        }

        fun render(state: UiState) {
            headerAdapter.render(state)
            val results = state as? UiState.Results
            resultsAdapter.submitList(resultsAdapter.mapHits(
                results?.hits.orEmpty(),
                manualTitles = results?.manualTitles.orEmpty()
            ))
        }

        render(model.state.value)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { render(it) }
            }
        }
    }

    private inner class QueryHeaderAdapter : RecyclerView.Adapter<QueryHeaderHolder>() {
        private var holder: QueryHeaderHolder? = null
        private var state = model.state.value

        override fun getItemCount(): Int = 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QueryHeaderHolder {
            val header = ItemAiQueryHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            header.tvPackageValue.text = model.pkg.name
            header.edtQuery.doAfterTextChanged { model.queryDraft = it?.toString().orEmpty() }
            header.btnAsk.setOnClickListener { submitQuery(header) }
            header.edtQuery.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    submitQuery(header)
                    true
                } else {
                    false
                }
            }
            return QueryHeaderHolder(header)
        }

        override fun onBindViewHolder(holder: QueryHeaderHolder, position: Int) {
            this.holder = holder
            val header = holder.binding
            if (header.edtQuery.text?.toString() != model.queryDraft) {
                header.edtQuery.setText(model.queryDraft)
                header.edtQuery.setSelection(model.queryDraft.length)
            }
            renderHeader(header, state)
        }

        override fun onViewRecycled(holder: QueryHeaderHolder) {
            if (this.holder === holder) this.holder = null
            super.onViewRecycled(holder)
        }

        fun render(state: UiState) {
            this.state = state
            holder?.let { renderHeader(it.binding, state) }
        }
    }

    private class QueryHeaderHolder(val binding: ItemAiQueryHeaderBinding) :
        RecyclerView.ViewHolder(binding.root)

    private fun renderHeader(header: ItemAiQueryHeaderBinding, state: UiState) = with(header) {
        val loading = state == UiState.Searching || state == UiState.CheckingIndex
        val enabled = state.canSearch()
        btnAsk.isEnabled = enabled
        edtQuery.isEnabled = enabled
        progressSearch.isVisible = loading
        if (state == UiState.Searching) btnAsk.text = getString(R.string.ui_query_search_in_progress)
        else btnAsk.setText(R.string.buscar_en_manuales)

        tvResultCount.text = when (state) {
            UiState.CheckingIndex -> getString(R.string.ui_query_checking_index)
            UiState.Searching -> getString(R.string.ui_query_searching_references)
            is UiState.Results -> if (state.hits.isEmpty()) getString(R.string.ui_query_zero_results)
                else resources.getQuantityString(R.plurals.ui_query_references_found, state.hits.size, state.hits.size)
            else -> getString(R.string.resultados)
        }
        val message = when (state) {
            UiState.IndexUnavailable -> getString(R.string.ui_query_index_unavailable, model.pkg.name)
            UiState.Ready -> getString(R.string.listo_para_consultar_manuales)
            UiState.SearchFailed -> getString(R.string.ui_query_search_failed)
            is UiState.Results -> if (state.hits.isEmpty()) getString(R.string.ui_query_no_clear_results) else null
            else -> null
        }
        emptyState.isVisible = message != null
        tvEmptyTitle.text = message
    }

    private fun submitQuery(header: ItemAiQueryHeaderBinding) {
        if (model.queryDraft.isBlank() || !model.state.value.canSearch()) return
        val keyboard = header.root.context.getSystemService(InputMethodManager::class.java)
        keyboard?.hideSoftInputFromWindow(header.edtQuery.windowToken, 0)
        header.edtQuery.clearFocus()
        model.search()
    }

    private fun showExperimentalPopupOnce() {
        val prefs = requireContext().getSharedPreferences("ia_prefs", Context.MODE_PRIVATE)
        val warningSeen = "ai_query_experimental_warning_seen"
        if (prefs.getBoolean(warningSeen, false)) return

        experimentalDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.ui_query_experimental_title)
            .setMessage(R.string.ui_query_experimental_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                    prefs.edit { putBoolean(warningSeen, true) }
            }
            .show()
    }

    private fun openManual(hit: RAGIndex.Hit) {
        val page = hit.page.coerceAtLeast(1)
        val matchedTerms = Regex("""\[([^\]]+)]""")
            .findAll(hit.snippet)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .flatMap { term -> sequenceOf(term) + term.split(Regex("\\s+")).asSequence() }
            .distinct()
            .take(12)
            .toList()
        val intent = Intent(requireContext(), PdfViewerActivity::class.java).apply {
            putExtra(PdfViewerActivity.EXTRA_ASSET_PATH, hit.manual)
            putExtra(PdfViewerActivity.EXTRA_PAGE, page)
            putExtra(
                PdfViewerActivity.EXTRA_SHOW_PART_SEARCH_LOADING,
                PdfOpenLoadingPolicy.shouldShowLoading(PdfOpenOrigin.AI_QUERY)
            )
            putStringArrayListExtra(PdfViewerActivity.EXTRA_HIGHLIGHT_QUERIES, ArrayList(matchedTerms))
        }
        startActivity(intent)
    }

    override fun onDestroyView() {
        experimentalDialog?.dismiss()
        experimentalDialog = null
        binding?.rvCitations?.adapter = null
        binding = null
        super.onDestroyView()
    }
}
