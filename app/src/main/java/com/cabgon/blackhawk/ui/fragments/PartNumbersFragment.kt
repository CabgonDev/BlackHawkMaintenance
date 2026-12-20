package com.cabgon.blackhawk.ui.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PartInfo
import com.cabgon.blackhawk.data.PartRepo
import com.cabgon.blackhawk.data.SikorskyPartHit
import com.cabgon.blackhawk.data.SikorskyPartsIndex
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.databinding.FragmentPartNumbersBinding
import com.cabgon.blackhawk.ui.adapters.SikorskyPartHitAdapter
import com.cabgon.blackhawk.ui.adapters.addCatalogManualTitles
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_ASSET_PATH
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_HIGHLIGHT_QUERIES
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_PAGE
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_PART_DESCRIPTION
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_PART_DESCRIPTION_NSN
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity.Companion.EXTRA_PART_DESCRIPTION_NUMBER
import com.cabgon.blackhawk.util.NetworkGuard
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

class PartNumbersFragment : Fragment() {

    private var _b: FragmentPartNumbersBinding? = null
    private val b get() = _b!!

    private var partsIndex: SikorskyPartsIndex? = null
    private lateinit var localAdapter: SikorskyPartHitAdapter

    private var initJob: Job? = null
    private var searchJob: Job? = null
    private var localIndexError: String? = null
    private var manualTitles: Map<String, String> = emptyMap()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _b = FragmentPartNumbersBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val viewBinding = b
        val appContext = requireContext().applicationContext

        NetworkGuard.internetAllowedForPartsOnly = true

        localAdapter = SikorskyPartHitAdapter { hit ->
            openPdf(
                hit = hit,
                queries = listOfNotNull(
                    b.edtPart.text?.toString()?.trim(),
                    hit.partNumber,
                    hit.nsn
                )
            )
        }

        b.rvLocalOccurrences.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = localAdapter
            isNestedScrollingEnabled = false
            setHasFixedSize(false)
        }

        b.btnSearchPart.isEnabled = false
        b.layoutWBPartsCard.visibility = View.GONE
        b.layoutLocalCard.visibility = View.GONE
        b.txtLocalMeta.visibility = View.GONE
        b.txtLocalBody.visibility = View.VISIBLE
        b.txtLocalBody.text = getString(R.string.part_numbers_index_loading)
        manualTitles = emptyMap()
        b.rvLocalOccurrences.visibility = View.GONE
        b.layoutSearching.isVisible = false

        initJob?.cancel()
        initJob = viewLifecycleOwner.lifecycleScope.launch {
            // Keep ownership inside this coroutine even if cancellation happens while opening on IO.
            var opened: SikorskyPartsIndex? = null
            try {
                val resolvedTitles = withContext(Dispatchers.IO) {
                    val savedPackage = Prefs.getPackage(appContext)
                    val pkg = requireNotNull(PackageManager.Pkg.entries.firstOrNull { it.name == savedPackage }) {
                        "No hay un paquete seleccionado para consultar partes"
                    }
                    val titles = ManualCatalogStore.resolveManualTitles(appContext, pkg)
                    opened = SikorskyPartsIndex.openFromAssets(appContext, pkg)
                    titles
                }
                if (_b !== viewBinding) return@launch
                partsIndex = opened
                manualTitles = resolvedTitles
                localIndexError = null
                b.btnSearchPart.isEnabled = true
                b.txtLocalBody.text = getString(R.string.part_numbers_enter_part)
                // View destruction cancels this owner and releases the database off the main thread.
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w("PartNumbers", "The selected package parts index could not be opened", error)
                if (_b === viewBinding) {
                    localIndexError = "No se pudo abrir el índice local del paquete. Puedes consultar WBParts."
                    renderLocalError(localIndexError!!)
                    b.btnSearchPart.isEnabled = true
                }
            } finally {
                if (partsIndex === opened) partsIndex = null
                withContext(NonCancellable + Dispatchers.IO) {
                    opened?.close()
                }
            }
        }

        b.btnSearchPart.setOnClickListener {
            hideKeyboard()

            val raw = b.edtPart.text?.toString().orEmpty()
            val q = raw.trim()

            val validationMsg = validatePartQuery(q)
            if (validationMsg != null) {
                showSearching(false)
                b.layoutWBPartsCard.visibility = View.GONE
                b.layoutLocalCard.visibility = View.VISIBLE
                b.imgLocal.setImageResource(R.drawable.uh60_header)
                b.txtLocalTitle.text = getString(R.string.local)
                b.txtLocalMeta.visibility = View.GONE
                b.txtLocalBody.visibility = View.VISIBLE
                b.txtLocalBody.text = validationMsg
                b.rvLocalOccurrences.visibility = View.GONE
                localAdapter.submit(emptyList())
                return@setOnClickListener
            }

            val idx = partsIndex
            if (idx == null && localIndexError == null) {
                showSearching(false)
                b.txtLocalBody.visibility = View.VISIBLE
                b.txtLocalBody.text = getString(R.string.part_numbers_index_waiting)
                return@setOnClickListener
            }

            b.btnSearchPart.isEnabled = false
            b.btnSearchPart.text = getString(R.string.part_numbers_searching)
            showSearching(true)

            b.layoutWBPartsCard.visibility = View.GONE
            b.layoutLocalCard.visibility = View.GONE
            b.txtLocalMeta.visibility = View.GONE
            b.txtLocalBody.visibility = View.GONE
            b.txtLocalBody.text = ""
            b.rvLocalOccurrences.visibility = View.GONE
            localAdapter.submit(emptyList())

            val indexError = localIndexError
            searchJob?.cancel()
            searchJob = viewLifecycleOwner.lifecycleScope.launch {
                try {
                    supervisorScope {
                        launch {
                            if (idx == null) {
                                if (_b === viewBinding) renderLocalError(indexError ?: "El índice local no está disponible.")
                                return@launch
                            }
                            try {
                                val hits = withContext(Dispatchers.IO) { idx.search(q, limit = 500) }
                                if (_b === viewBinding) renderLocal(hits, pnQuery = q)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppLog.w("PartNumbers", "Local parts search failed", error)
                                if (_b === viewBinding) renderLocalError("No se pudo consultar el índice local. Intenta de nuevo.")
                            }
                        }
                        launch {
                            val info: PartInfo? = try {
                                withContext(Dispatchers.IO) { PartRepo.searchPartInfo(q) }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppLog.w("PartNumbers", "WBParts search failed", error)
                                null
                            }
                            if (_b === viewBinding) renderWBParts(info, fallbackQuery = q)
                        }
                    }
                } finally {
                    if (_b === viewBinding) {
                        b.btnSearchPart.isEnabled = true
                        b.btnSearchPart.text = getString(R.string.buscar)
                        showSearching(false)
                    }
                }
            }
        }

        b.layoutLocalCard.setOnClickListener(null)
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(b.edtPart.windowToken, 0)
        b.edtPart.clearFocus()
    }

    private fun validatePartQuery(q: String): String? {
        if (q.isBlank()) return "Ingresa un N/P."

        val alphaNumCount = q.count { it.isLetterOrDigit() }
        return when {
            alphaNumCount == 0 -> "Formato de N/P inválido."
            alphaNumCount in 1..2 -> "N/P muy corto. Ingresa al menos 3 caracteres."
            else -> null
        }
    }

    private fun showSearching(show: Boolean) {
        if (_b == null) return
        b.layoutSearching.isVisible = show
        b.txtSearchStatus.text = if (show) "Buscando en WBParts e índice local…" else ""
    }

    private fun renderWBParts(info: PartInfo?, fallbackQuery: String) {
        if (info == null && fallbackQuery.isBlank()) {
            b.layoutWBPartsCard.visibility = View.GONE
            return
        }

        b.layoutWBPartsCard.visibility = View.VISIBLE
        b.imgWBParts.setImageResource(R.drawable.logo_wb)
        b.txtWBPartsTitle.text = getString(R.string.wbparts)

        val pn = info?.partNumber ?: fallbackQuery
        val nsn = info?.nsn ?: "-"
        val desc = info?.description ?: "-"

        b.txtWBPartsBody.text = getString(R.string.part_numbers_remote_detail, pn, nsn, desc)

        val goUrl = PartRepo.allowedPageUrl(info?.pageUrl)?.toString()
            ?: PartRepo.searchPageUrl(fallbackQuery)

        b.txtWBPartsGo.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, goUrl.toUri()))
            } catch (_: Exception) {
            }
        }
    }

    private fun renderLocal(hits: List<SikorskyPartHit>, pnQuery: String) {
        b.layoutLocalCard.visibility = View.VISIBLE
        b.imgLocal.setImageResource(R.drawable.uh60_header)

        if (hits.isEmpty()) {
            b.txtLocalTitle.text = getString(R.string.local)
            b.txtLocalMeta.visibility = View.GONE
            b.txtLocalBody.visibility = View.VISIBLE
            b.txtLocalBody.text = getString(R.string.part_numbers_no_local_matches)
            b.rvLocalOccurrences.visibility = View.GONE
            return
        }

        val total = hits.size
        b.txtLocalTitle.text = resources.getQuantityString(R.plurals.part_numbers_local_matches, total, total)

        val first = hits.first()
        val pn = (first.partNumber ?: pnQuery).ifBlank { pnQuery }
        val nsn = (first.nsn ?: "-").ifBlank { "-" }

        val rawDesc = (first.description ?: "")
            .replace('\n', ' ')
            .trim()

        val shortDesc = rawDesc
            .split(Regex("\\s+"))
            .take(2)
            .joinToString(" ")

        val desc = if (shortDesc.isNotBlank()) shortDesc else "-"

        b.txtLocalMeta.visibility = View.VISIBLE
        b.txtLocalMeta.text = getString(R.string.part_numbers_local_detail, pn, nsn, desc)

        b.txtLocalBody.visibility = View.VISIBLE
        b.txtLocalBody.text = resources.getQuantityString(R.plurals.part_numbers_local_rows, total, total)

        b.rvLocalOccurrences.visibility = View.VISIBLE
        localAdapter.submit(addCatalogManualTitles(hits, manualTitles))
    }

    private fun renderLocalError(message: String) {
        b.layoutLocalCard.visibility = View.VISIBLE
        b.imgLocal.setImageResource(R.drawable.uh60_header)
        b.txtLocalTitle.text = getString(R.string.local)
        b.txtLocalMeta.visibility = View.GONE
        b.txtLocalBody.visibility = View.VISIBLE
        b.txtLocalBody.text = message
        b.rvLocalOccurrences.visibility = View.GONE
        localAdapter.submit(emptyList())
    }

    private fun openPdf(hit: SikorskyPartHit, queries: List<String>) {
        val validQueries = queries.map(String::trim).filter(String::isNotBlank).distinct()
        startActivity(
            Intent(requireContext(), PdfViewerActivity::class.java).apply {
                putExtra(EXTRA_ASSET_PATH, hit.assetPath)
                putExtra(EXTRA_PAGE, hit.page)
                putExtra(PdfViewerActivity.EXTRA_SHOW_PART_SEARCH_LOADING, true)
                putStringArrayListExtra(EXTRA_HIGHLIGHT_QUERIES, ArrayList(validQueries))
                hit.description?.trim()?.takeIf(String::isNotBlank)?.let {
                    putExtra(EXTRA_PART_DESCRIPTION, it)
                }
                hit.partNumber?.trim()?.takeIf(String::isNotBlank)?.let {
                    putExtra(EXTRA_PART_DESCRIPTION_NUMBER, it)
                }
                hit.nsn?.trim()?.takeIf(String::isNotBlank)?.let {
                    putExtra(EXTRA_PART_DESCRIPTION_NSN, it)
                }
            }
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        initJob?.cancel()
        initJob = null
        searchJob?.cancel()
        searchJob = null
        // The index owner closes after any synchronized IO search has released its cursor.
        partsIndex = null
        localIndexError = null

        _b = null
    }
}
