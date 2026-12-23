package com.cabgon.blackhawk.ui.admin.enruta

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
class AdminEnRutaRowRobolectricTest {

    @Test
    fun legacyRowStates() {
        capture("legacyRowStates_01_delete_hidden", "1101", "A", "Hangar Norte", 1_797_850_200_000L, false)
        capture("legacyRowStates_02_delete_visible", "1102", "B", "Plataforma 3", 1_797_853_800_000L, true)
        capture("legacyRowStates_03_blank_and_long_values", "MATRICULA-EXTREMADAMENTE-LARGA-2026", "", "", 0L, false)
    }

    private fun capture(
        name: String,
        mat: String,
        category: String,
        location: String,
        timestamp: Long,
        showDelete: Boolean,
    ) {
        val appContext = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(appContext, R.style.Theme_BlackHawk)
        val row = LayoutInflater.from(themed).inflate(R.layout.item_admin_enruta, null, false)

        val title = themed.getString(
            R.string.admin_en_ruta_aircraft,
            mat,
            category.ifBlank { "—" },
        )
        val formattedTimestamp = if (timestamp > 0L) {
            android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", java.util.Date(timestamp)).toString()
        } else {
            "—"
        }
        val subtitle = themed.getString(
            R.string.admin_en_ruta_row_detail,
            location.ifBlank { "—" },
            formattedTimestamp,
        )

        row.findViewById<TextView>(R.id.txtMat).text = title
        row.findViewById<TextView>(R.id.txtSub).text = subtitle
        row.findViewById<TextView>(R.id.btnOpen).text = themed.getString(R.string.admin_enruta_open)
        row.findViewById<TextView>(R.id.btnDelete).text = themed.getString(R.string.admin_enruta_delete)
        row.findViewById<View>(R.id.btnDelete).visibility = if (showDelete) View.VISIBLE else View.GONE

        val widthPx = (themed.resources.displayMetrics.density * 360f).toInt()
        row.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        ShadowLooper.idleMainLooper()

        assertEquals(title, row.findViewById<TextView>(R.id.txtMat).text.toString())
        assertEquals(subtitle, row.findViewById<TextView>(R.id.txtSub).text.toString())
        assertEquals(View.VISIBLE, row.findViewById<View>(R.id.btnOpen).visibility)
        assertEquals(if (showDelete) View.VISIBLE else View.GONE, row.findViewById<View>(R.id.btnDelete).visibility)
        assertTrue(row.measuredWidth > 0)
        assertTrue(row.measuredHeight > 0)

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
        val output = File("build/outputs/screenshots/" + this::class.java.simpleName)
        check(output.isDirectory || output.mkdirs()) { "Could not create " + output }
        File(output, name + ".png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                "Failed to encode " + name
            }
        }
    }
}
