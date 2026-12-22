package com.cabgon.blackhawk.admin.frequencies

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class AdminAuditLogRowRobolectricTest {
    @Test
    fun normalAndRollbackRows() {
        capture(
            name = "normalAndRollbackRows_01_normal_api35_w360dp",
            title = "publish_frequencies · v42",
            subtitle = "2026-12-21 10:30 · sha=abcdef12… · bytes=2048",
            path = "stable/frequencies/v42.json",
            showRollback = false
        )
        capture(
            name = "normalAndRollbackRows_02_rollback_capable_api35_w360dp",
            title = "publish_frequencies · v43",
            subtitle = "2026-12-21 10:31 · sha=12345678… · bytes=4096",
            path = "releases/frequencies/v43.json",
            showRollback = true
        )
    }

    @Test
    fun multilinePathRow() {
        capture(
            name = "multilinePathRow_01_multiline_path_api35_w360dp",
            title = "rollback · v44",
            subtitle = "2026-12-21 10:32 · sha=deadbeef… · bytes=8192",
            path = "releases/frequencies/v44.json\narchive/stable/frequencies/v44.json",
            showRollback = false
        )
    }

    private fun capture(
        name: String,
        title: String,
        subtitle: String,
        path: String,
        showRollback: Boolean
    ) {
        val appContext = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(appContext, R.style.Theme_BlackHawk)
        val row = LayoutInflater.from(themed).inflate(R.layout.item_admin_audit_log, null, false)
        row.findViewById<TextView>(R.id.txtTitle).text = title
        row.findViewById<TextView>(R.id.txtSub).text = subtitle
        row.findViewById<TextView>(R.id.txtPath).text = path
        row.findViewById<TextView>(R.id.btnDetails).text = themed.getString(R.string.detalle)
        row.findViewById<TextView>(R.id.btnRollback).text = themed.getString(R.string.layout_rollback)
        row.findViewById<View>(R.id.btnRollback).visibility = if (showRollback) View.VISIBLE else View.GONE

        val widthPx = themed.resources.displayMetrics.density.times(360).toInt()
        row.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        ShadowLooper.idleMainLooper()

        assertEquals(title, row.findViewById<TextView>(R.id.txtTitle).text.toString())
        assertEquals(subtitle, row.findViewById<TextView>(R.id.txtSub).text.toString())
        assertEquals(path, row.findViewById<TextView>(R.id.txtPath).text.toString())
        assertEquals(if (showRollback) View.VISIBLE else View.GONE, row.findViewById<View>(R.id.btnRollback).visibility)
        assertEquals(View.VISIBLE, row.findViewById<View>(R.id.btnDetails).visibility)
        if (showRollback) {
            assertEquals(View.VISIBLE, row.findViewById<View>(R.id.btnRollback).visibility)
        } else {
            assertEquals(View.GONE, row.findViewById<View>(R.id.btnRollback).visibility)
        }

        val bitmap = Bitmap.createBitmap(row.measuredWidth, row.measuredHeight, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                row.draw(this)
            }
            saveScreenshot(bitmap, name)
        } finally {
            bitmap.recycle()
        }
    }

    private fun saveScreenshot(bitmap: Bitmap, name: String) {
        val output = File("build/outputs/screenshots/${this::class.java.simpleName}")
        check(output.isDirectory || output.mkdirs()) { "Could not create ${output}" }
        File(output, "${name}.png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Failed to encode ${name}" }
        }
    }
}
