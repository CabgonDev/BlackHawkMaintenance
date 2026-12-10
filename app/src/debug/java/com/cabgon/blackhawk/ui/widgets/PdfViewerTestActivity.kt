package com.cabgon.blackhawk.ui.widgets

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.pdf.view.PdfView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.pdf.AndroidXPdfViewerFragment
import java.io.File

/** Debug-only host for the production PDF fragment without authentication or network fixtures. */
class PdfViewerTestActivity : AppCompatActivity() {
    private val viewerFragment: AndroidXPdfViewerFragment?
        get() = supportFragmentManager.findFragmentByTag(FRAGMENT_TAG) as? AndroidXPdfViewerFragment

    val pdfView: PdfView?
        get() = viewerFragment?.view?.findPdfView()

    val hasRenderedContent: Boolean
        get() = viewerFragment?.hasRenderedContent == true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this).apply { id = R.id.pdfFragmentContainer })
        if (savedInstanceState == null) {
            val file = File(requireNotNull(intent.getStringExtra(EXTRA_FILE_PATH)))
            require(file.isFile) { "PDF fixture is missing: ${file.name}" }
            val query = intent.getStringExtra(EXTRA_QUERY)
            val fragment = AndroidXPdfViewerFragment.newInstance(
                pdfFile = file,
                startPage1 = intent.getIntExtra(EXTRA_START_PAGE, 1),
                highlightQueries = query?.let { arrayOf(it) } ?: emptyArray()
            )
            supportFragmentManager.beginTransaction()
                .replace(R.id.pdfFragmentContainer, fragment, FRAGMENT_TAG)
                .commitNow()
        }
    }

    private fun View.findPdfView(): PdfView? {
        if (this is PdfView) return this
        if (this is ViewGroup) {
            for (index in 0 until childCount) getChildAt(index).findPdfView()?.let { return it }
        }
        return null
    }

    companion object {
        const val EXTRA_FILE_PATH = "pdf_test_file_path"
        const val EXTRA_START_PAGE = "pdf_test_start_page"
        const val EXTRA_QUERY = "pdf_test_query"
        private const val FRAGMENT_TAG = "pdf_viewer_test_fragment"
    }
}
