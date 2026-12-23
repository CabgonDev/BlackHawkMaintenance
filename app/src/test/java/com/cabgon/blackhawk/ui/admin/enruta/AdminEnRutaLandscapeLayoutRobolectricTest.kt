package com.cabgon.blackhawk.ui.admin.enruta

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import androidx.activity.ComponentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w640dp-h360dp-land-xxhdpi")
class AdminEnRutaLandscapeLayoutRobolectricTest {

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xxhdpi")
    fun portraitInflatesWithDescription() = withScreen { root ->
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.txtHeaderDescription).visibility)
    }

    @Test
    fun recyclerKeepsAViewportInLandscape() = withScreen { root ->
        assertEquals(View.GONE, root.findViewById<View>(R.id.txtHeaderDescription).visibility)
        root.findViewById<View>(R.id.btnCreate).visibility = View.VISIBLE
        val recycler = root.findViewById<RecyclerView>(R.id.recycler)
        val manager = LinearLayoutManager(root.context)
        recycler.layoutManager = manager
        recycler.adapter = AdminEnRutaAdapter(canDelete = true, onOpen = {}, onDelete = {}).apply {
            submit(List(12) { AdminEnRutaItem("TEST-$it", "A", "Hangar", 0L, null) })
        }

        val metrics = root.resources.displayMetrics
        // Reserve space for the toolbar and system bars.
        val height = (metrics.density * 264).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)

        assertEquals(height, root.height)
        assertTrue(recycler.height > recycler.paddingBottom)
        assertEquals(0, manager.findFirstVisibleItemPosition())
        assertTrue(recycler.canScrollVertically(1))
        recycler.scrollBy(0, height)
        assertTrue(manager.findFirstVisibleItemPosition() > 0)
        assertTrue(recycler.canScrollVertically(-1))
    }

    private fun withScreen(check: (View) -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            activity.setTheme(R.style.Theme_BlackHawk)
            val root = AdminEnRutaFragment().onCreateView(LayoutInflater.from(activity), null, null)
            activity.setContentView(root)
            check(root)
        }
    }
}
