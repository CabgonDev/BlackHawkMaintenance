package com.cabgon.blackhawk.admin.frequencies

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.BhmTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class AdminAuditLogRowComposeRobolectricTest {

    @Test
    fun normalAndRollbackRows_compose() {
        capture(
            name = "normalAndRollbackRows_01_normal_api35_w360dp",
            title = "publish_frequencies · v42",
            subtitle = "2026-12-21 10:30 · sha=abcdef12… · bytes=2048",
            path = "stable/frequencies/v42.json",
            showRollback = false,
        )
        capture(
            name = "normalAndRollbackRows_02_rollback_capable_api35_w360dp",
            title = "publish_frequencies · v43",
            subtitle = "2026-12-21 10:31 · sha=12345678… · bytes=4096",
            path = "releases/frequencies/v43.json",
            showRollback = true,
        )
    }

    @Test
    fun multilinePathRow_compose() {
        capture(
            name = "multilinePathRow_01_multiline_path_api35_w360dp",
            title = "rollback · v44",
            subtitle = "2026-12-21 10:32 · sha=deadbeef… · bytes=8192",
            path = "releases/frequencies/v44.json\narchive/stable/frequencies/v44.json",
            showRollback = false,
        )
    }

    private fun capture(
        name: String,
        title: String,
        subtitle: String,
        path: String,
        showRollback: Boolean,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_BlackHawk)

        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        }
        activity.setContentView(composeView)
        composeView.setContent {
            BhmTheme {
                AdminAuditLogRow(
                    uiState = AdminAuditLogRowUiState(
                        title = title,
                        subtitle = subtitle,
                        path = path,
                        detailsLabel = activity.getString(R.string.detalle),
                        rollbackLabel = activity.getString(R.string.layout_rollback),
                        showRollback = showRollback,
                    ),
                    onDetails = {},
                    onRollback = {},
                )
            }
        }

        ShadowLooper.idleMainLooper()
        val widthPx = activity.resources.displayMetrics.density.times(360).toInt()
        composeView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(widthPx, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        )
        composeView.layout(0, 0, composeView.measuredWidth, composeView.measuredHeight)
        ShadowLooper.idleMainLooper()

        check(composeView.measuredWidth > 0) { "Compose row did not measure" }
        check(composeView.measuredHeight > 0) { "Compose row did not measure height" }

        val bitmap = Bitmap.createBitmap(composeView.measuredWidth, composeView.measuredHeight, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                composeView.draw(this)
            }
            saveScreenshot(bitmap, name)
        } finally {
            bitmap.recycle()
            controller.close()
        }
    }

    private fun saveScreenshot(bitmap: Bitmap, name: String) {
        val output = File("build/outputs/screenshots/ComposeAuditLog")
        check(output.isDirectory || output.mkdirs()) { "Could not create $output" }
        File(output, name + ".png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
