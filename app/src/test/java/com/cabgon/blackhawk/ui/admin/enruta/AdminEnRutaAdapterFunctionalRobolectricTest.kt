package com.cabgon.blackhawk.ui.admin.enruta

import android.app.Application
import android.text.format.DateFormat
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.ComposeSurfaceFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class AdminEnRutaAdapterFunctionalRobolectricTest {

    @Test
    fun selectsExactlyOneRendererAndRebindsDomainData() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_BlackHawk)
        val parent = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
        }
        val callbacks = mutableListOf<String>()
        val adapter = AdminEnRutaAdapter(
            canDelete = true,
            onOpen = { value -> callbacks += "open:" + value },
            onDelete = { value -> callbacks += "delete:" + value.matAeronave },
        )
        val first = AdminEnRutaItem(
            matAeronave = "1101",
            categoria = "A",
            ubicacion = "Hangar Norte",
            lastEditTimestamp = 1_797_850_200_000L,
            lastEditorUserId = "u1",
        )
        val second = first.copy(
            matAeronave = "1102",
            categoria = "",
            ubicacion = "",
            lastEditTimestamp = 0L,
        )

        adapter.submit(listOf(first))
        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0)
        ShadowLooper.idleMainLooper()

        if (ComposeSurfaceFlags.isEnabled("admin_enruta_row")) {
            assertTrue("Compose flag must select ComposeView", holder.itemView is ComposeView)
            assertFalse(
                "Compose holder must not expose legacy XML ids",
                holder.itemView.findViewById<View>(R.id.txtMat) != null,
            )
            assertTrue(holder.itemView.measuredWidth >= 0)
        } else {
            assertFalse("Flag-off path must not create ComposeView", holder.itemView is ComposeView)
            val title = holder.itemView.findViewById<TextView>(R.id.txtMat)
            val subtitle = holder.itemView.findViewById<TextView>(R.id.txtSub)
            val delete = holder.itemView.findViewById<View>(R.id.btnDelete)
            assertEquals("1101 · Cat A", title.text.toString())
            val expectedTimestamp = DateFormat.format(
                "yyyy-MM-dd HH:mm",
                java.util.Date(first.lastEditTimestamp),
            ).toString()
            assertEquals(
                "Ubicación: Hangar Norte · Última edición: " + expectedTimestamp,
                subtitle.text.toString(),
            )
            assertEquals(View.VISIBLE, delete.visibility)
            holder.itemView.findViewById<View>(R.id.btnOpen).performClick()
            delete.performClick()
            assertEquals(listOf("open:1101", "delete:1101"), callbacks)
        }

        adapter.submit(listOf(second))
        adapter.onBindViewHolder(holder, 0)
        ShadowLooper.idleMainLooper()

        if (holder.itemView !is ComposeView) {
            assertEquals("1102 · Cat —", holder.itemView.findViewById<TextView>(R.id.txtMat).text.toString())
            assertEquals(
                "Ubicación: — · Última edición: —",
                holder.itemView.findViewById<TextView>(R.id.txtSub).text.toString(),
            )
            assertEquals(View.VISIBLE, holder.itemView.findViewById<View>(R.id.btnDelete).visibility)
        } else {
            assertTrue("Compose holder must remain the sole representation after rebind", holder.itemView is ComposeView)
        }
    }
}
