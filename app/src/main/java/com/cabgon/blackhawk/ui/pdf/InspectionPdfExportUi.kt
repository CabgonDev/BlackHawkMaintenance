package com.cabgon.blackhawk.ui.pdf

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cabgon.blackhawk.databinding.DialogPdfProgressBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

internal fun Fragment.observeInspectionPdfExport(viewModel: InspectionPdfExportViewModel) {
    val owner = viewLifecycleOwner
    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var dialog: AlertDialog? = null
            var binding: DialogPdfProgressBinding? = null

            fun dismissProgress() {
                binding?.lottieLoading?.cancelAnimation()
                dialog?.dismiss()
                binding = null
                dialog = null
            }

            try {
                viewModel.state.collect { state ->
                    when (state) {
                        InspectionPdfExportViewModel.State.Idle -> dismissProgress()
                        is InspectionPdfExportViewModel.State.Exporting -> {
                            val progressBinding = binding ?: DialogPdfProgressBinding.inflate(layoutInflater).also { views ->
                                binding = views
                                dialog = MaterialAlertDialogBuilder(requireContext())
                                    .setView(views.root)
                                    .setCancelable(false)
                                    .show()
                            }
                            val percent = state.percent
                            val message = when {
                                percent < 20 -> "Preparando encabezado…"
                                percent < 50 -> "Generando checklist…"
                                percent < 80 -> "Aplicando firma…"
                                percent < 98 -> "Guardando en Documentos…"
                                else -> "Completando…"
                            }
                            progressBinding.progressLinear.progress = percent
                            progressBinding.txtMsg.text = "$message\n$percent%"
                        }
                        is InspectionPdfExportViewModel.State.Complete -> {
                            dismissProgress()
                            if (canDeliverPdfResult(owner.lifecycle) && viewModel.consumeResult(state)) {
                                val screenContext = requireContext()
                                try {
                                    BaseInspectionPdfExporter.openPdf(screenContext, state.uri)
                                } catch (_: Exception) {
                                    Toast.makeText(screenContext, "PDF guardado en Documentos.", Toast.LENGTH_LONG).show()
                                }
                                if (state.returnToList && !parentFragmentManager.isStateSaved) {
                                    parentFragmentManager.popBackStack()
                                }
                            }
                        }
                        InspectionPdfExportViewModel.State.Failed -> {
                            dismissProgress()
                            if (canDeliverPdfResult(owner.lifecycle) && viewModel.consumeResult(state)) {
                                Toast.makeText(requireContext(), "No se pudo exportar el PDF", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } finally {
                dismissProgress()
            }
        }
    }
}

private fun Fragment.canDeliverPdfResult(lifecycle: Lifecycle): Boolean =
    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        isVisible && !isRemoving && !parentFragmentManager.isStateSaved
