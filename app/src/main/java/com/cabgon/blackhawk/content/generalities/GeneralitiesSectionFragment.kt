package com.cabgon.blackhawk.content.generalities

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.databinding.FragmentGeneralitySectionBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class GeneralitiesSectionFragment : Fragment() {

    private var _b: FragmentGeneralitySectionBinding? = null
    private val b get() = _b!!

    private val adapter = GeneralitiesBlocksAdapter()

    private enum class SourceUsed { OTA }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentGeneralitySectionBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter
        //b.btnBack.setOnClickListener { parentFragmentManager.popBackStack() }

        b.progress.visibility = View.VISIBLE
        b.txtSource.text = "Origen: cargando…"
        //b.txtSummary.text = "Preparando tablas y referencias…"

        val sectionId = requireArguments().getString(ARG_SECTION_ID).orEmpty()

        viewLifecycleOwner.lifecycleScope.launch {
            val ctx = requireContext().applicationContext
            val outFile = GeneralitiesUpdateManager.generalitiesFile(ctx)
            val loaded = loadSectionFromOta(outFile, sectionId)
            val binding = _b ?: return@launch

            binding.progress.visibility = View.GONE

            if (loaded == null) {
                binding.txtTitle.text = "Sección no disponible"
                binding.txtSource.text = "Origen: —"
               // binding.txtSummary.text = "No se encontró información para esta sección."
                adapter.submit(emptyList())
                return@launch
            }

            val (section, _) = loaded
            val tables = section.blocks.filterIsInstance<GeneralitiesTableBlock>()
            val rows = tables.sumOf { it.rows.size }

            binding.txtTitle.text = section.title
            binding.txtSource.text = "Origen: OTA"
            //binding.txtSummary.text = "${tables.size} tablas · $rows filas disponibles"

            adapter.submit(GeneralitiesBlocksAdapter.buildItems(section))
        }
    }

    private suspend fun loadSectionFromOta(
        otaFile: File,
        sectionId: String
    ): Pair<GeneralitiesSection, SourceUsed>? = withContext(Dispatchers.IO) {

        if (otaFile.exists() && otaFile.length() > 50) {
            val parsed = runCatching { GeneralitiesJson.parse(otaFile.readText()) }.getOrNull()
            val sec = parsed?.sections?.firstOrNull { it.id == sectionId }
            if (sec != null) return@withContext sec to SourceUsed.OTA
        }

        null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        private const val ARG_SECTION_ID = "section_id"

        fun newInstance(sectionId: String) = GeneralitiesSectionFragment().apply {
            arguments = Bundle().apply { putString(ARG_SECTION_ID, sectionId) }
        }
    }
}
