package com.cabgon.blackhawk.ui.gallery

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.databinding.BottomsheetGalleryUploadBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch

class GalleryUploadBottomSheet : BottomSheetDialogFragment() {

    private var _b: BottomsheetGalleryUploadBinding? = null
    private val b get() = _b!!

    private val viewModel: GalleryUploadViewModel by viewModels()
    private var displayedPreview: GalleryMediaValidator.PreparedUpload? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.select(it, isVideo = false) }
    }

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.select(it, isVideo = true) }
    }

    private val capturePhoto = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        bitmap?.let(viewModel::selectPhoto)
    }

    private val captureVideo = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        viewModel.finishVideoCapture(res.resultCode == Activity.RESULT_OK, res.data?.data)
    }

    override fun getTheme(): Int = R.style.App_BottomSheetTheme

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = BottomsheetGalleryUploadBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bottomPadding = view.paddingBottom
        val bottomInsets = WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.navigationBars() or
            WindowInsetsCompat.Type.displayCutout()
        ViewCompat.setOnApplyWindowInsetsListener(view) { content, insets ->
            content.updatePadding(bottom = bottomPadding + insets.getInsets(bottomInsets).bottom)
            insets
        }
        view.doOnAttach { ViewCompat.requestApplyInsets(it) }
        b.btnPickImage.setOnClickListener { pickImage.launch("image/*") }
        b.btnTakePhoto.setOnClickListener { capturePhoto.launch(null) }
        b.btnPickVideo.setOnClickListener { pickVideo.launch("video/*") }
        b.btnRecordVideo.setOnClickListener { launchVideoCapture() }
        b.btnUpload.setOnClickListener { uploadNow() }
        b.btnCloseSheet.setOnClickListener { dismissAllowingStateLoss() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect(::render)
            }
        }
    }

    @Suppress("DEPRECATION") // adjustResize provides IME inset dispatch on API 28 and 29.
    override fun onStart() {
        super.onStart()
        val dialog = dialog as? BottomSheetDialog ?: return
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        bottomSheet.layoutParams = bottomSheet.layoutParams.apply {
            height = ViewGroup.LayoutParams.MATCH_PARENT
        }
        BottomSheetBehavior.from(bottomSheet).apply {
            isFitToContents = true
            skipCollapsed = true
            expandedOffset = 0
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun launchVideoCapture() {
        try {
            val uri = viewModel.createVideoOutput()
            val intent = Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_DURATION_LIMIT, 30)
                putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0)
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                clipData = ClipData.newRawUri("video", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            captureVideo.launch(intent)
        } catch (error: Exception) {
            viewModel.finishVideoCapture(success = false)
            showError(error.localizedMessage ?: "No se pudo abrir la cámara.")
        }
    }

    private fun render(state: GalleryUploadViewModel.State) {
        b.progress.isVisible = state.progress != null
        b.btnUpload.isEnabled = state.canSelect && state.prepared != null
        b.btnPickImage.isEnabled = state.canSelect
        b.btnTakePhoto.isEnabled = state.canSelect
        b.btnPickVideo.isEnabled = state.canSelect
        b.btnRecordVideo.isEnabled = state.canSelect
        b.btnCloseSheet.isEnabled = !state.uploading && !state.completed
        isCancelable = !state.uploading && !state.completed

        val prepared = state.prepared
        if (displayedPreview !== prepared) {
            displayedPreview = prepared
            renderPreview(prepared)
        }
        b.txtSelected.text = state.progress ?: prepared?.let(::selectionLabel)
            ?: getString(R.string.sin_archivo_seleccionado)

        state.message?.let { message ->
            viewModel.consumeMessage()
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            if (state.completed) {
                parentFragmentManager.setFragmentResult(REQUEST_KEY, Bundle.EMPTY)
                dismissAllowingStateLoss()
            }
        }
    }

    private fun renderPreview(prepared: GalleryMediaValidator.PreparedUpload?) {
        val isVideo = prepared?.mediaType == GalleryItem.TYPE_VIDEO
        val defaultTint = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.primary))
        val bitmap = prepared?.thumbBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (bitmap != null) {
            b.previewIcon.imageTintList = null
            b.previewIcon.setImageBitmap(bitmap)
        } else {
            b.previewIcon.imageTintList = defaultTint
            b.previewIcon.setImageResource(
                if (isVideo) R.drawable.ic_gallery_video else R.drawable.ic_gallery_image
            )
        }
    }

    private fun selectionLabel(prepared: GalleryMediaValidator.PreparedUpload): String = buildString {
        val isVideo = prepared.mediaType == GalleryItem.TYPE_VIDEO
        append(if (isVideo) "Video listo" else "Imagen lista")
        if (prepared.displayName.isNotBlank()) append(" • ${prepared.displayName}")
        if (isVideo && prepared.durationSec > 0) append(" • ${prepared.durationSec}s")
        if (prepared.sizeBytes > 0L) append(" • ${"%.1f".format(prepared.sizeBytes / 1024f / 1024f)} MB")
    }

    private fun uploadNow() {
        val profile = UserSessionStore(requireContext()).getProfile()
            ?: return showError("No se encontro la sesion del usuario.")

        val location = b.edtTitle.text?.toString().orEmpty().trim()
        val activityDescription = b.edtDescription.text?.toString().orEmpty().trim()
        val aircraftMatricula = b.edtMatricula.text?.toString().orEmpty().trim()

        if (location.isBlank()) {
            b.edtTitle.requestFocus()
            return showError("La ubicacion es obligatoria.")
        }

        if (activityDescription.isBlank()) {
            b.edtDescription.requestFocus()
            return showError("La descripcion o actividad es obligatoria.")
        }

        viewModel.upload(location, activityDescription, aircraftMatricula, profile)
    }

    private fun showError(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroyView() {
        displayedPreview = null
        _b = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "GalleryUploadBottomSheet"
        const val REQUEST_KEY = "gallery_upload_done"
    }
}
