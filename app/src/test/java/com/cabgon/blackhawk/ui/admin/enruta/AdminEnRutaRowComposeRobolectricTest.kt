package com.cabgon.blackhawk.ui.admin.enruta

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.BhmTheme
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class AdminEnRutaRowComposeRobolectricTest {

    @Test
    fun legacyRowStates_compose() {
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
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_BlackHawk)
        val themed = ContextThemeWrapper(activity, R.style.Theme_BlackHawk)
        val timestampText = if (timestamp > 0L) {
            android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", java.util.Date(timestamp)).toString()
        } else {
            "—"
        }
        val composeView = ComposeView(activity).apply {
            setContent {
                BhmTheme {
                    AdminEnRutaRow(
                        uiState = AdminEnRutaRowUiState(
                            title = themed.getString(
                                R.string.admin_en_ruta_aircraft,
                                mat,
                                category.ifBlank { "—" },
                            ),
                            subtitle = themed.getString(
                                R.string.admin_en_ruta_row_detail,
                                location.ifBlank { "—" },
                                timestampText,
                            ),
                            openLabel = themed.getString(R.string.admin_enruta_open),
                            deleteLabel = themed.getString(R.string.admin_enruta_delete),
                            showDelete = showDelete,
                        ),
                        onOpen = {},
                        onDelete = {},
                    )
                }
            }
        }

        val parent = FrameLayout(activity).apply {
            addView(composeView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        activity.setContentView(parent)
        ShadowLooper.idleMainLooper()

        assertTrue(composeView.measuredWidth > 0)
        assertTrue(composeView.measuredHeight > 0)

        val bitmap = Bitmap.createBitmap(composeView.measuredWidth, composeView.measuredHeight, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                composeView.draw(this)
            }
            saveScreenshot(bitmap, name)
        } finally {
            bitmap.recycle()
            composeView.disposeComposition()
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
