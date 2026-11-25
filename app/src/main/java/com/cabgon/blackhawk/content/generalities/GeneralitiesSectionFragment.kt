package com.cabgon.blackhawk.content.generalities

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.FragmentGeneralitySectionBinding
import kotlinx.coroutines.launch

class GeneralitiesSectionFragment : Fragment() {

    private var _b: FragmentGeneralitySectionBinding? = null
    private val b get() = _b!!

    private val adapter = GeneralitiesBlocksAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentGeneralitySectionBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        b.progress.visibility = View.VISIBLE
        b.txtSource.setText(R.string.generalities_source_loading)
        val sectionId = requireArguments().getString(ARG_SECTION_ID).orEmpty()

        viewLifecycleOwner.lifecycleScope.launch {
            val ctx = requireContext().applicationContext
            val section = GeneralitiesUpdateManager.loadLocalManifest(ctx)
                ?.sections?.firstOrNull { it.id == sectionId }
            val binding = _b ?: return@launch

            binding.progress.visibility = View.GONE
            if (section == null) {
                binding.txtTitle.setText(R.string.generalities_section_missing)
                binding.txtSource.setText(R.string.generalities_source_unavailable)
                adapter.submit(emptyList())
                return@launch
            }

            binding.txtTitle.text = section.title
            binding.txtSource.text = getString(
                R.string.generalities_using_local,
                GeneralitiesUpdateManager.localVersion(ctx)
            )
            adapter.submit(GeneralitiesBlocksAdapter.buildItems(section))
        }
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
