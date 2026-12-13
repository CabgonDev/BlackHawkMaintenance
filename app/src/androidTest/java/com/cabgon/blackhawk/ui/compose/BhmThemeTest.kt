package com.cabgon.blackhawk.ui.compose

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.ViewGroupCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ActivityMainBinding
import com.cabgon.blackhawk.ui.applyBrandSystemBars
import com.cabgon.blackhawk.ui.applySafeAreaPadding
import com.cabgon.blackhawk.ui.applySystemBarMargins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BhmThemeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun usesXmlColors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var colors = emptyList<Int>()
        compose.setContent {
            BhmTheme {
                val scheme = MaterialTheme.colorScheme
                SideEffect {
                    colors = listOf(scheme.primary, scheme.surface, scheme.onSurface, scheme.outline)
                        .map { it.toArgb() }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(
                listOf(R.color.primary, R.color.bhm_panel, R.color.bhm_text, R.color.bhm_outline)
                    .map(context::getColor),
                colors
            )
        }
    }

    @Test
    fun previewFitsInsideMainContentAndReceivesOneTap() {
        var clicks = 0
        val activity = compose.activity
        val binding = compose.runOnUiThread {
            activity.setTheme(R.style.Theme_BlackHawk)
            val host = ActivityMainBinding.inflate(activity.layoutInflater)
            WindowCompat.enableEdgeToEdge(activity.window)
            activity.applyBrandSystemBars()
            ViewGroupCompat.installCompatInsetsDispatch(host.root)
            activity.setContentView(host.root)
            host.mainContent.applySafeAreaPadding(includeIme = true)
            host.navView.applySystemBarMargins()
            host.fragmentContainer.addView(ComposeView(activity).apply {
                setContent { BhmThemeSample { clicks++ } }
            })
            host
        }
        compose.onNodeWithText(activity.getString(R.string.frecuencias)).assertIsDisplayed()
        val button = compose.onNodeWithText(activity.getString(android.R.string.ok)).assertIsDisplayed()
        val node = button.fetchSemanticsNode()
        compose.runOnIdle {
            // Material can extend the touch target beyond the button's painted bounds.
            val touch = node.touchBoundsInRoot
            val minimum = with(node.layoutInfo.density) { 48.dp.roundToPx() }
            assertTrue("Touch bounds $touch must be at least $minimum px per side",
                touch.width >= minimum && touch.height >= minimum)
            val window = activity.window.decorView
            val safe = requireNotNull(ViewCompat.getRootWindowInsets(window)).getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val origin = IntArray(2)
            val content = binding.fragmentContainer
            content.getLocationInWindow(origin)
            assertEquals(safe.left, origin[0])
            assertEquals(safe.top + binding.toolbar.height, origin[1])
            assertEquals(window.width - safe.right, origin[0] + content.width)
            assertEquals(window.height - safe.bottom, origin[1] + content.height)
        }
        if (InstrumentationRegistry.getArguments().getString("captureTheme") == "true") {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                instrumentation.targetContext.cacheDir.resolve("theme-qa.png")
                    .outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                image.recycle()
            }
        }
        button.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun flagsUseOnlyTheSurfacesConfiguredForThisBuild() {
        val surfaces = BuildConfig.COMPOSE_SURFACES.split(',').filter(String::isNotEmpty)
        for (surface in surfaces) {
            assertEquals(true, ComposeSurfaceFlags.isEnabled(surface))
            assertFalse(ComposeSurfaceFlags.isEnabled("$surface/child"))
        }
        assertFalse(ComposeSurfaceFlags.isEnabled(""))
        assertFalse(ComposeSurfaceFlags.isEnabled("not a surface id"))
    }
}
