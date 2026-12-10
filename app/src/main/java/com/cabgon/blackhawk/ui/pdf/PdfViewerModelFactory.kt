package com.cabgon.blackhawk.ui.pdf

import android.annotation.SuppressLint
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.pdf.viewer.fragment.PdfDocumentViewModel

/**
 * AndroidX beta01 hardcodes its loader in the default factory. Keep this compatibility bridge
 * isolated until AndroidX publishes cancellation-safe bindings through the public fragment API.
 */
@SuppressLint("RestrictedApi")
internal object PdfViewerModelFactory : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        require(modelClass.isAssignableFrom(PdfDocumentViewModel::class.java))
        val application = requireNotNull(extras[APPLICATION_KEY])
        return PdfDocumentViewModel(extras.createSavedStateHandle(), ReliablePdfLoader(application)) as T
    }
}
