package com.cabgon.blackhawk.admin.frequencies

import android.app.Application
import android.view.View
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.recyclerview.widget.RecyclerView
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
class AdminAuditLogAdapterFunctionalRobolectricTest {

    @Test
    fun hostUsesExactlyOneRepresentationAndRebindsTheEntry() {
        val activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        activity.setTheme(com.cabgon.blackhawk.R.style.Theme_BlackHawk)
        val parent = RecyclerView(activity).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(activity)
        }
        val callbacks = mutableListOf<String>()
        val adapter = AdminAuditLogAdapter(
            canRollback = true,
            onDetails = { callbacks += "details:" + it.id },
            onRollback = { callbacks += "rollback:" + it.id },
        )
        val first = auditEntry(
            id = "first",
            action = "publish_frequencies",
            releasePath = "releases/frequencies/v42.json",
        )
        val second = auditEntry(
            id = "second",
            action = "rollback",
            stablePath = "stable/frequencies/v41.json",
        )

        adapter.submit(listOf(first))
        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0)
        ShadowLooper.idleMainLooper()

        if (holder.itemView is ComposeView) {
            assertTrue("Compose flag should select ComposeView",
                com.cabgon.blackhawk.ui.compose.ComposeSurfaceFlags.isEnabled("admin_audit_log_row"))
        } else {
            assertFalse("XML path must remain active when the flag is absent",
                com.cabgon.blackhawk.ui.compose.ComposeSurfaceFlags.isEnabled("admin_audit_log_row"))
            val title = holder.itemView.findViewById<TextView>(com.cabgon.blackhawk.R.id.txtTitle)
            val rollback = holder.itemView.findViewById<View>(com.cabgon.blackhawk.R.id.btnRollback)
            assertEquals("publish_frequencies · v42", title.text.toString())
            assertEquals(View.VISIBLE, rollback.visibility)
            rollback.performClick()
            assertEquals(listOf("rollback:first"), callbacks)
        }

        adapter.submit(listOf(second))
        adapter.onBindViewHolder(holder, 0)
        ShadowLooper.idleMainLooper()

        if (holder.itemView !is ComposeView) {
            val title = holder.itemView.findViewById<TextView>(com.cabgon.blackhawk.R.id.txtTitle)
            val rollback = holder.itemView.findViewById<View>(com.cabgon.blackhawk.R.id.btnRollback)
            assertEquals("rollback · v41", title.text.toString())
            assertEquals(View.GONE, rollback.visibility)
            holder.itemView.findViewById<View>(com.cabgon.blackhawk.R.id.btnDetails).performClick()
            assertEquals(listOf("rollback:first", "details:second"), callbacks)
        }
    }

    private fun auditEntry(
        id: String,
        action: String,
        releasePath: String? = null,
        stablePath: String? = null,
    ): AdminFrequenciesRepository.AuditEntry =
        AdminFrequenciesRepository.AuditEntry(
            id = id,
            ts = 1_797_850_200_000,
            action = action,
            channel = "stable",
            version = if (id == "first") 42 else 41,
            bytes = 2048,
            sha256 = "abcdef1234567890",
            stablePath = stablePath,
            releasePath = releasePath,
            itemsCount = 2,
            baseCount = 1,
            draftCount = 1,
        )
}
