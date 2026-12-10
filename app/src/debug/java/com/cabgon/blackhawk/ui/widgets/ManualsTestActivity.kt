package com.cabgon.blackhawk.ui.widgets

import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.fragments.ManualsFragment
import java.io.File

/** Isolated host for catalog/UI tests; redirects cache and captures PDF navigation. */
class ManualsTestActivity : AppCompatActivity() {
    lateinit var qaFilesDir: File
        private set
    var openedPdfIntent: Intent? = null
        private set

    override fun getFilesDir(): File = if (::qaFilesDir.isInitialized) qaFilesDir else super.getFilesDir()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        qaFilesDir = File(requireNotNull(intent.getStringExtra(EXTRA_FILES_DIR))).apply { mkdirs() }
        setContentView(FrameLayout(this).apply { id = R.id.fragmentContainer })
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, ManualsFragment())
                .commitNow()
        }
    }

    override fun startActivity(intent: Intent) {
        openedPdfIntent = Intent(intent)
    }

    companion object {
        const val EXTRA_FILES_DIR = "qa_manuals_files_dir"
    }
}
