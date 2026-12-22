package com.cabgon.blackhawk.admin.frequencies

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.doOnPreDraw
import androidx.test.core.app.takeScreenshot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.compose.AboutRowScreenshotActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class AdminAuditLogRowScreenshotTest {
    @get:Rule
    val activityRule = ActivityScenarioRule(AboutRowScreenshotActivity::class.java)

    @get:Rule
    val testName = TestName()

    @Test
    fun normalAndNonRollbackRows() {
        capture(
            step = 1,
            state = "normal",
            title = "publish_frequencies · v42",
            subtitle = "2026-12-21 10:30 · sha=abcdef12… · bytes=2048",
            path = "stable/frequencies/v42.json",
            showRollback = false
        )
        capture(
            step = 2,
            state = "rollback_capable",
            title = "publish_frequencies · v43",
            subtitle = "2026-12-21 10:31 · sha=12345678… · bytes=4096",
            path = "releases/frequencies/v43.json",
            showRollback = true
        )
    }

    @Test
    fun multilinePathRow() {
        capture(
            step = 1,
            state = "multiline_path",
            title = "rollback · v44",
            subtitle = "2026-12-21 10:32 · sha=deadbeef… · bytes=8192",
            path = "releases/frequencies/v44.json\narchive/stable/frequencies/v44.json",
            showRollback = false
        )
    }

    private fun capture(
        step: Int,
        state: String,
        title: String,
        subtitle: String,
        path: String,
        showRollback: Boolean
    ) {
        val name = "${testName.methodName}_0${step}_${state}_api${Build.VERSION.SDK_INT}_w320dp"
        val ready = CountDownLatch(1)
        lateinit var row: View
        activityRule.scenario.onActivity { activity ->
            val density = activity.resources.displayMetrics.density
            val width = (320 * density).roundToInt()
            val host = FrameLayout(activity).apply {
                setBackgroundColor(Color.WHITE)
            }
            row = LayoutInflater.from(activity).inflate(R.layout.item_admin_audit_log, host, false)
            row.findViewById<android.widget.TextView>(R.id.txtTitle).text = title
            row.findViewById<android.widget.TextView>(R.id.txtSub).text = subtitle
            row.findViewById<android.widget.TextView>(R.id.txtPath).text = path
            val rollback = row.findViewById<View>(R.id.btnRollback)
            rollback.visibility = if (showRollback) View.VISIBLE else View.GONE
            row.findViewById<android.widget.TextView>(R.id.btnDetails).text = activity.getString(R.string.detalle)
            row.findViewById<android.widget.TextView>(R.id.btnRollback).text = activity.getString(R.string.layout_rollback)
            row.doOnPreDraw { ready.countDown() }
            host.addView(
                row,
                FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )
            activity.setContentView(host)
        }

        assertTrue("${name}: row did not lay out", ready.await(10, TimeUnit.SECONDS))
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        activityRule.scenario.onActivity {
            val titleView = row.findViewById<android.widget.TextView>(R.id.txtTitle)
            val subtitleView = row.findViewById<android.widget.TextView>(R.id.txtSub)
            val pathView = row.findViewById<android.widget.TextView>(R.id.txtPath)
            assertEquals(title, titleView.text.toString())
            assertEquals(subtitle, subtitleView.text.toString())
            assertEquals(path, pathView.text.toString())
            assertEquals(if (showRollback) View.VISIBLE else View.GONE, row.findViewById<View>(R.id.btnRollback).visibility)
            assertTrue(row.findViewById<View>(R.id.btnDetails).isShown)
            if (showRollback) {
                assertTrue(row.findViewById<View>(R.id.btnRollback).isShown)
            } else {
                assertFalse(row.findViewById<View>(R.id.btnRollback).isShown)
            }
        }

        val screen = takeScreenshot()
        try {
            val bounds = Rect()
            activityRule.scenario.onActivity {
                val origin = IntArray(2)
                row.getLocationOnScreen(origin)
                bounds.set(origin[0], origin[1], origin[0] + row.width, origin[1] + row.height)
            }
            assertTrue("${name}: screenshot does not contain row", Rect(0, 0, screen.width, screen.height).contains(bounds))
            val image = Bitmap.createBitmap(screen, bounds.left, bounds.top, bounds.width(), bounds.height())
            try {
                saveToStorage(image, name)
            } finally {
                image.recycle()
            }
        } finally {
            screen.recycle()
        }
    }

    private fun saveToStorage(bitmap: Bitmap, fileName: String) {
        val outputDir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?: InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("screenshots")?.absolutePath
            ?: error("No screenshot output directory available")
        val folder = File(outputDir)
        check(folder.isDirectory || folder.mkdirs()) { "Could not create $folder" }
        File(folder, "${fileName}.png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Failed to encode ${fileName}" }
        }
    }
}
