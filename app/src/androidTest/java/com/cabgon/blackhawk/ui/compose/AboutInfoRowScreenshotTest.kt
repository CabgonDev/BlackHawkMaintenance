package com.cabgon.blackhawk.ui.compose

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.filterToOne
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.test.core.app.takeScreenshot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class AboutInfoRowScreenshotTest {
    @get:Rule val activityRule = ActivityScenarioRule(AboutRowScreenshotActivity::class.java)
    @get:Rule val composeTestRule = createEmptyComposeRule()
    @get:Rule val testName = TestName()

    private val version = "Versión OTA" to "42"

    @Test
    fun single() {
        val rows = listOf(version)
        capture(rows, step = 1, scale = 1f)
        capture(rows, step = 2, scale = 2f)
    }

    @Test
    fun multiple() {
        val rows = listOf(version, "Frecuencias disponibles" to "6", version)
        capture(rows, step = 1, scale = 1f)
        capture(rows, step = 2, scale = 2f)
        capture(rows, step = 3, scale = 1f, night = true)
    }

    @Test
    fun longText() {
        val rows = listOf(
            "Estado de la actualización del catálogo local" to
                "Versión OTA 42 pendiente de verificar o reparar"
        )
        capture(rows, step = 1, scale = 1f)
        capture(rows, step = 2, scale = 2f)
    }

    private fun capture(
        rows: List<Pair<String, String>>,
        step: Int,
        scale: Float,
        night: Boolean = false
    ) {
        val mode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val locale = Locale.forLanguageTag("es-MX")
        val state = if (night) "night" else "day"
        val name = "${testName.methodName}_0${step}_${state}${(scale * 100).toInt()}_api${Build.VERSION.SDK_INT}_w320dp"
        val ready = CountDownLatch(1)
        lateinit var group: ComposeView
        activityRule.scenario.onActivity { activity ->
            val context = ContextThemeWrapper(activity, R.style.Theme_AboutRowScreenshot).apply {
                applyOverrideConfiguration(Configuration().apply {
                    fontScale = scale
                    uiMode = mode
                    setLocale(locale)
                })
            }
            val density = context.resources.displayMetrics.density
            val innerWidth = (320 * density).roundToInt() - 2 * (
                (16 * density).roundToInt() + (18 * density).roundToInt()
            )
            val host = FrameLayout(context).apply {
                setBackgroundResource(R.color.bhm_panel)
            }
            group = ComposeView(context).apply {
                id = View.generateViewId()
                setBackgroundResource(R.color.bhm_panel)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    BhmTheme {
                        AboutInfoRows(rows.map { (label, value) ->
                            AboutInfoRowUiState(label = label, value = value)
                        })
                    }
                }
                doOnPreDraw { ready.countDown() }
            }
            host.addView(
                group,
                FrameLayout.LayoutParams(innerWidth, WRAP_CONTENT, Gravity.CENTER)
            )
            activity.setContentView(host)
        }
        assertTrue("$name: no layout", ready.await(10, TimeUnit.SECONDS))
        composeTestRule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val bounds = Rect()
        activityRule.scenario.onActivity { activity ->
            val config = group.resources.configuration
            val metrics = group.resources.displayMetrics
            assertEquals(scale, config.fontScale, 0f)
            assertEquals(mode, config.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            assertEquals(locale, config.locales[0])
            assertEquals(Color.WHITE, group.context.getColor(R.color.bhm_panel))
            val density = metrics.density
            val innerWidth = (320 * density).roundToInt() - 2 * (
                (16 * density).roundToInt() + (18 * density).roundToInt()
            )
            assertEquals("$name: 252 dp inner width", innerWidth, group.width)
            val origin = IntArray(2)
            group.getLocationOnScreen(origin)
            bounds.set(origin[0], origin[1], origin[0] + group.width, origin[1] + group.height)
            val decor = activity.window.decorView
            val insets = requireNotNull(ViewCompat.getRootWindowInsets(decor)).getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            decor.getLocationOnScreen(origin)
            val safe = Rect(
                origin[0] + insets.left,
                origin[1] + insets.top,
                origin[0] + decor.width - insets.right,
                origin[1] + decor.height - insets.bottom
            )
            assertTrue("$name: $bounds outside $safe", safe.contains(bounds))
            Log.i(
                "ScreenshotTest",
                "$name ${Build.MODEL} ${metrics.densityDpi}dpi ${config.locales[0]} " +
                    "scale=${config.fontScale} mode=$state rows=${bounds.width()}x${bounds.height()}"
            )
        }
        assertRows(rows)
        val screen = takeScreenshot()
        try {
            assertTrue("$name: screen too small", Rect(0, 0, screen.width, screen.height).contains(bounds))
            val image = Bitmap.createBitmap(screen, bounds.left, bounds.top, bounds.width(), bounds.height())
            try {
                Log.i("ScreenshotTest", "$name display=${screen.width}x${screen.height}")
                saveToStorage(image, name)
            } finally {
                image.recycle()
            }
        } finally {
            screen.recycle()
        }
    }

    private fun assertRows(rows: List<Pair<String, String>>) {
        rows.forEachIndexed { index, (label, value) ->
            val row = composeTestRule.onNodeWithTag("about-row-$index", useUnmergedTree = true)
            row.assertIsDisplayed()
            row.onChildren().filterToOne(hasText(label, substring = false)).assertIsDisplayed()
            row.onChildren().filterToOne(hasText(value, substring = false)).assertIsDisplayed()
        }
    }

    private fun saveToStorage(bitmap: Bitmap, fileName: String) {
        val outputDir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?: InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("screenshots")?.absolutePath
            ?: error("No screenshot output directory available")
        val folder = File(outputDir)
        check(folder.isDirectory || folder.mkdirs()) { "Could not create $folder" }
        File(folder, "$fileName.png").outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Failed to encode $fileName" }
        }
        Log.i("ScreenshotTest", "SCREENSHOT_DIR: ${folder.absolutePath}")
    }
}
