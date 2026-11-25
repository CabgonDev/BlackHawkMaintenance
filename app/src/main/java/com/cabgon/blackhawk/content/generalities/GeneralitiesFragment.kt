package com.cabgon.blackhawk.content.generalities

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.FragmentGeneralitiesBinding
import com.cabgon.blackhawk.util.NetworkGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

class GeneralitiesFragment : Fragment() {

    private var _b: FragmentGeneralitiesBinding? = null
    private val b get() = _b!!

    private val adapter = GeneralitiesSectionsAdapter { section ->
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, GeneralitiesSectionFragment.newInstance(section.id))
            .addToBackStack("generalities_section")
            .commit()
    }

    private var refreshJob: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentGeneralitiesBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        b.swipeRefresh.setOnRefreshListener {
            refresh(forceUser = true)
        }

        refresh(forceUser = false)
    }

    private fun refresh(forceUser: Boolean) {
        if (refreshJob?.isActive == true) return
        val ctx = requireContext().applicationContext
        val binding = b

        refreshJob = viewLifecycleOwner.lifecycleScope.launch {
            val online = NetworkGate.hasValidatedConnection(ctx)
            binding.progress.visibility = View.VISIBLE
            binding.txtStatus.setText(
                if (forceUser && online) R.string.generalities_refreshing
                else R.string.generalities_loading
            )

            val result = if (online) {
                try {
                    GeneralitiesUpdateManager.checkAndUpdate(ctx)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            val manifest = GeneralitiesUpdateManager.loadLocalManifest(ctx)
            val channel = result?.channelUsed?.uppercase(Locale.ROOT)
            binding.progress.visibility = View.GONE
            binding.swipeRefresh.isRefreshing = false
            binding.txtChannelChip.visibility = if (channel == null) View.GONE else View.VISIBLE
            binding.txtChannelChip.text = channel.orEmpty()

            adapter.submitList(manifest?.sections.orEmpty())
            if (manifest == null) {
                binding.txtSourceChip.setText(R.string.generalities_no_data_source)
                binding.txtStatus.setText(R.string.generalities_no_data)
                return@launch
            }

            val usingLocalData = result?.events.orEmpty().none {
                it is GeneralitiesUpdateManager.Event.Applied ||
                    it is GeneralitiesUpdateManager.Event.UpToDate
            }
            binding.txtSourceChip.setText(
                if (usingLocalData) R.string.generalities_local_source else R.string.generalities_ota_source
            )
            binding.txtStatus.text = getString(
                if (usingLocalData) R.string.generalities_using_local else R.string.generalities_up_to_date,
                GeneralitiesUpdateManager.localVersion(ctx)
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
