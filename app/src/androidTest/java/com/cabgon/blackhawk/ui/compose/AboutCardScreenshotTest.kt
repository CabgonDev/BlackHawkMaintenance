package com.cabgon.blackhawk.ui.compose

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
class AboutCardScreenshotTest {
    @get:Rule val activityRule = ActivityScenarioRule(AboutRowScreenshotActivity::class.java)
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val testName = TestName()

    @Test
    fun account() {
        capture(
            "01_noteOnly", "Mi cuenta", AboutCardIconKey.ACCOUNT,
            note = "No se pudo consultar la información de tu perfil."
        )
    }

    @Test
    fun frequencies() {
        capture(
            "01_threeRows", "Frecuencias", AboutCardIconKey.FREQUENCIES,
            rows = listOf(
                AboutInfoRowUiState("Versión OTA", "42"),
                AboutInfoRowUiState("Frecuencias disponibles", "6"),
                AboutInfoRowUiState("Aeropuertos distintos", "3")
            )
        )
    }

    @Test
    fun storage() {
        capture(
            "01_oneRow", "Paquetes", AboutCardIconKey.PACKAGES,
            rows = listOf(AboutInfoRowUiState("Espacio libre", "32 GB"))
        )
    }

    @Test
    fun generalities() {
        capture(
            "01_wrapping200", "Información de generalidades", AboutCardIconKey.GENERALITIES,
            rows = listOf(AboutInfoRowUiState("Catálogo", "Versión pendiente de verificar o reparar")),
            scale = 2f
        )
    }

    @Test
    fun packageProgress() {
        fun pack(state: String, count: Int, note: String? = null) {
            capture(
                state, "SIKORSKY", AboutCardIconKey.MANUALS, note = note,
                rows = listOf(AboutInfoRowUiState("Manuales", "$count de 10")),
                available = count, total = 10
            )
        }
        pack("01_empty", 0)
        pack("02_halfSelected", 5, "Paquete seleccionado")
        pack("03_complete", 10)
    }

    private fun capture(
        state: String,
        title: String,
        iconKey: AboutCardIconKey,
        note: String? = null,
        rows: List<AboutInfoRowUiState> = emptyList(),
        available: Int = 0,
        total: Int? = null,
        scale: Float = 1f
    ) {
        val name = "${testName.methodName}_$state"
        val ready = CountDownLatch(1)
        lateinit var viewport: LinearLayout
        val hostId = View.generateViewId()
        val uiState = AboutCardUiState(title, iconKey, note, rows, available, total)
        activityRule.scenario.onActivity { activity ->
            val context = ContextThemeWrapper(activity, R.style.Theme_AboutRowScreenshot).apply {
                applyOverrideConfiguration(Configuration().apply {
                    fontScale = scale
                    uiMode = Configuration.UI_MODE_NIGHT_NO
                    setLocale(Locale.forLanguageTag("es-MX"))
                })
            }
            val density = context.resources.displayMetrics.density
            val inset = (16 * density).roundToInt()
            viewport = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(inset, 0, inset, 0)
                setBackgroundResource(R.color.bhm_surface)
                doOnPreDraw { ready.countDown() }
            }
            val host = ComposeView(context).apply {
                id = hostId
                setContent { BhmTheme { AboutCard(uiState, hostId) } }
            }
            viewport.addView(host, MATCH_PARENT, WRAP_CONTENT)
            activity.setContentView(FrameLayout(context).apply {
                setBackgroundResource(R.color.bhm_surface)
                addView(viewport, FrameLayout.LayoutParams((320 * density).roundToInt(), WRAP_CONTENT, Gravity.CENTER))
            })
        }
        assertTrue("$name layout", ready.await(10, TimeUnit.SECONDS))
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val bounds = Rect()
        activityRule.scenario.onActivity { activity ->
            assertEquals(scale, viewport.resources.configuration.fontScale, 0f)
            val location = IntArray(2)
            viewport.getLocationOnScreen(location)
            bounds.set(location[0], location[1], location[0] + viewport.width, location[1] + viewport.height)
            val decor = activity.window.decorView
            val insets = requireNotNull(ViewCompat.getRootWindowInsets(decor)).getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            decor.getLocationOnScreen(location)
            val safe = Rect(
                location[0] + insets.left, location[1] + insets.top,
                location[0] + decor.width - insets.right, location[1] + decor.height - insets.bottom
            )
            assertTrue("$name bounds $bounds outside $safe", safe.contains(bounds))
        }
        fun node(part: String) = compose.onNodeWithTag("about-$part-$hostId", useUnmergedTree = true)
        node("card").assertIsDisplayed()
        val heading = node("title").assertIsDisplayed().assertTextEquals(title)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        if (scale == 2f) {
            val layouts = mutableListOf<TextLayoutResult>()
            heading.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                assertTrue(getLayout(layouts))
            }
            assertTrue(layouts.single().lineCount > 1)
        }
        if (note == null) node("note").assertDoesNotExist()
        else node("note").assertIsDisplayed().assertTextEquals(note)
        if (rows.isEmpty()) node("rows").assertDoesNotExist()
        else node("rows").assertIsDisplayed().onChildren().assertCountEquals(rows.size)
        if (total != null && total > 0) {
            node("progress").assertIsDisplayed()
                .assertRangeInfoEquals(ProgressBarRangeInfo(available.toFloat() / total, 0f..1f))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        } else {
            node("progress").assertDoesNotExist()
        }
        rows.forEach {
            compose.onNodeWithText(it.label).assertIsDisplayed()
            compose.onNodeWithText(it.value).assertIsDisplayed()
        }
        val image = stableCapture(viewport, bounds)
        try {
            val path = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
                ?: instrumentation.targetContext.getExternalFilesDir("screenshots")?.absolutePath
                ?: error("Missing test output directory")
            val dir = File(path)
            check(dir.isDirectory || dir.mkdirs())
            File(dir, "$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }

    // The window can still be fading in after Compose has gone idle.
    private fun stableCapture(viewport: View, bounds: Rect): Bitmap {
        fun nextFrame(): Bitmap {
            val drawn = CountDownLatch(1)
            viewport.postOnAnimation { viewport.postOnAnimation { drawn.countDown() } }
            assertTrue("Timed out waiting for window frames", drawn.await(5, TimeUnit.SECONDS))
            val frame = takeScreenshot()
            try {
                return Bitmap.createBitmap(frame, bounds.left, bounds.top, bounds.width(), bounds.height())
            } finally {
                frame.recycle()
            }
        }

        var previous = nextFrame()
        try {
            repeat(10) {
                val current = nextFrame()
                if (previous.sameAs(current)) return current
                previous.recycle()
                previous = current
            }
            error("About card did not stabilize within 10 frames")
        } finally {
            previous.recycle()
        }
    }
}
