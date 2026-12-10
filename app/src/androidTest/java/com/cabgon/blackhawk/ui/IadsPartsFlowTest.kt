package com.cabgon.blackhawk.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.pdf.PdfViewerActivity
import com.cabgon.blackhawk.ui.widgets.PartsFlowTestActivity
import com.cabgon.blackhawk.ui.widgets.RecyclerContentLayout
import com.cabgon.blackhawk.util.Prefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference
import java.io.File

/** Exercises the production fragment/adapter and intercepts its viewer intent; no login or cloud writes. */
@RunWith(AndroidJUnit4::class)
class IadsPartsFlowTest {
    @Test fun iadsSearchExpandsItsOwnWorkPackageAndPassesThePhysicalPageToTheViewer() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalPackage = Prefs.getPackage(context)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val opened = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className == PdfViewerActivity::class.java.name) {
                    opened.set(Intent(intent))
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            Prefs.setPackage(context, "IADS")
            ActivityScenario.launch(PartsFlowTestActivity::class.java).use { scenario ->
                repeat(2) { round ->
                    await(scenario, "Local index must enable search") {
                        it.findViewById<Button>(R.id.btnSearchPart)?.isEnabled == true
                    }
                    scenario.onActivity { activity ->
                        activity.findViewById<EditText>(R.id.edtPart).setText("SG9PC128SME1I")
                        assertTrue(activity.findViewById<Button>(R.id.btnSearchPart).performClick())
                    }
                    await(scenario, "IADS must render the actual WP2561 group") { activity ->
                        val list = recycler(activity.window.decorView)
                        list?.adapter?.itemCount?.let { it >= 2 } == true &&
                            activity.findViewById<TextView>(R.id.txtLocalTitle)?.text.toString().contains("coincidencias")
                    }
                    val headerPosition = AtomicReference<Int>()
                    scenario.onActivity { activity ->
                        val list = requireNotNull(recycler(activity.window.decorView))
                        // RecyclerContentLayout contributes one form/header row before local results.
                        val position = 1
                        headerPosition.set(position)
                        list.scrollToPosition(position)
                    }
                    await(scenario, "WP2561 group header must be visible") { activity ->
                        recycler(activity.window.decorView)?.findViewHolderForAdapterPosition(headerPosition.get()) != null
                    }
                    scenario.onActivity { activity ->
                        val list = requireNotNull(recycler(activity.window.decorView))
                        val row = requireNotNull(list.findViewHolderForAdapterPosition(headerPosition.get())).itemView
                        assertTrue(row.findViewById<TextView>(R.id.txtManualTitle).text.contains("2561"))
                        assertTrue(row.performClick())
                    }
                    await(scenario, "Expanding WP must expose its real part row") {
                        recycler(it.window.decorView)?.adapter?.itemCount?.let { count -> count >= 3 } == true
                    }
                    scenario.onActivity { recycler(it.window.decorView)!!.scrollToPosition(2) }
                    await(scenario, "Part row must be visible") {
                        recycler(it.window.decorView)?.findViewHolderForAdapterPosition(2) != null
                    }
                    if (round == 0) {
                        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                            File(context.cacheDir, "iads-parts-flow.png").outputStream().use {
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                            bitmap.recycle()
                        }
                    }
                    scenario.onActivity { activity ->
                        val row = recycler(activity.window.decorView)!!.findViewHolderForAdapterPosition(2)!!.itemView
                        assertEquals("SG9PC128SME1I", row.findViewById<TextView>(R.id.txtLine1).text.toString())
                        assertTrue(row.performClick())
                    }
                    val intent = requireNotNull(opened.getAndSet(null))
                    assertEquals("iads/manuals/R00006-1-1520-237.pdf", intent.getStringExtra(PdfViewerActivity.EXTRA_ASSET_PATH))
                    assertEquals(2, intent.getIntExtra(PdfViewerActivity.EXTRA_PAGE, -1))
                    assertEquals("SG9PC128SME1I", intent.getStringExtra(PdfViewerActivity.EXTRA_PART_DESCRIPTION_NUMBER))
                    assertEquals("7025-01-590-8759", intent.getStringExtra(PdfViewerActivity.EXTRA_PART_DESCRIPTION_NSN))
                    assertTrue(intent.getStringArrayListExtra(PdfViewerActivity.EXTRA_HIGHLIGHT_QUERIES).orEmpty().contains("SG9PC128SME1I"))
                    if (round == 0) scenario.recreate()
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            if (originalPackage == null) Prefs.clearPackage(context) else Prefs.setPackage(context, originalPackage)
        }
    }

    private fun recycler(view: View): RecyclerView? {
        if (view is RecyclerContentLayout) {
            return (0 until view.childCount).mapNotNull { view.getChildAt(it) as? RecyclerView }
                .firstOrNull { it.adapter != null }
        }
        if (view is ViewGroup) for (index in 0 until view.childCount) recycler(view.getChildAt(index))?.let { return it }
        return null
    }

    private fun await(scenario: ActivityScenario<PartsFlowTestActivity>, message: String, predicate: (PartsFlowTestActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            scenario.onActivity { ready = predicate(it) }
            if (ready) return
            SystemClock.sleep(50)
        }
        fail(message)
    }
}
