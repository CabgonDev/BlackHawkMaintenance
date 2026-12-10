package com.cabgon.blackhawk.ui

import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ui.widgets.BackgroundSlideshow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackgroundSlideshowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun crossfadeKeepsBottomOpaqueAndPausesWithTheScreen() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        lateinit var screen: TestScreen
        lateinit var bottom: ImageView
        lateinit var top: ImageView
        lateinit var firstImage: Drawable
        lateinit var panStart: FloatArray
        lateinit var zoomStart: FloatArray
        instrumentation.runOnMainSync {
            val theme = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_BlackHawk)
            val login = LayoutInflater.from(theme).inflate(R.layout.activity_login, null)
            login.measure(
                View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY)
            )
            login.layout(0, 0, 840, 1440)
            bottom = login.findViewById(R.id.slideA)
            top = login.findViewById(R.id.slideB)
            screen = TestScreen()
            screen.lifecycle.addObserver(BackgroundSlideshow(bottom, top))
            screen.lifecycle.currentState = Lifecycle.State.RESUMED
            firstImage = requireNotNull(bottom.drawable)
            panStart = matrixValues(bottom)
            zoomStart = matrixValues(top)
        }
        try {
            assertTrue("Expected a crossfade within seven seconds", await(timeoutMs = 7_000) {
                assertEquals(1f, bottom.alpha, 0f)
                top.alpha > 0.1f && top.alpha < 0.9f
            })
            instrumentation.runOnMainSync {
                val pan = matrixValues(bottom)
                assertEquals(panStart[Matrix.MSCALE_X], pan[Matrix.MSCALE_X], 0.001f)
                assertEquals(panStart[Matrix.MTRANS_Y], pan[Matrix.MTRANS_Y], 0.1f)
                assertTrue(kotlin.math.abs(pan[Matrix.MTRANS_X] - panStart[Matrix.MTRANS_X]) > 200f)
            }
            instrumentation.runOnMainSync {
                screen.lifecycle.currentState = Lifecycle.State.STARTED
            }
            var pausedAlpha = 0f
            instrumentation.runOnMainSync { pausedAlpha = top.alpha }
            SystemClock.sleep(450)
            instrumentation.runOnMainSync {
                assertEquals(pausedAlpha, top.alpha, 0f)
                screen.lifecycle.currentState = Lifecycle.State.RESUMED
            }
            assertTrue("Expected the transition to finish after resuming", await {
                top.alpha == 1f && bottom.drawable !== firstImage
            })
            instrumentation.runOnMainSync { assertNotSame(firstImage, top.drawable) }
            assertTrue("Expected diagonal movement while zooming on the second photo", await {
                val zoom = matrixValues(top)
                zoom[Matrix.MSCALE_X] > zoomStart[Matrix.MSCALE_X] * 1.03f &&
                    kotlin.math.abs(zoom[Matrix.MTRANS_X] - zoomStart[Matrix.MTRANS_X]) > 8f &&
                    kotlin.math.abs(zoom[Matrix.MTRANS_Y] - zoomStart[Matrix.MTRANS_Y]) > 8f
            })
        } finally {
            instrumentation.runOnMainSync { screen.lifecycle.currentState = Lifecycle.State.DESTROYED }
        }
    }

    @Test
    fun keepsTheInitialImageWhenAndroidAnimationsAreDisabled() {
        val settings = instrumentation.targetContext.contentResolver
        assumeTrue(Settings.Global.getFloat(settings, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f)
        ActivityScenario.launch(RegisterActivity::class.java).use {
            assertTrue("Android did not apply the animator setting", await { !ValueAnimator.areAnimatorsEnabled() })
            verifyStillImage()
        }
    }

    private fun verifyStillImage() {
        lateinit var screen: TestScreen
        lateinit var bottom: ImageView
        lateinit var top: ImageView
        lateinit var firstImage: Drawable
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            bottom = ImageView(context).apply { layout(0, 0, 720, 1280) }
            top = ImageView(context).apply { layout(0, 0, 720, 1280) }
            screen = TestScreen()
            screen.lifecycle.addObserver(BackgroundSlideshow(bottom, top))
            screen.lifecycle.currentState = Lifecycle.State.RESUMED
            firstImage = requireNotNull(bottom.drawable)
        }
        try {
            SystemClock.sleep(850)
            instrumentation.runOnMainSync {
                assertTrue(bottom.drawable === firstImage)
                assertEquals(ImageView.ScaleType.CENTER_CROP, bottom.scaleType)
                assertEquals(0f, top.alpha, 0f)
                assertEquals(null, top.drawable)
            }
        } finally {
            instrumentation.runOnMainSync { screen.lifecycle.currentState = Lifecycle.State.DESTROYED }
        }
    }

    private fun matrixValues(view: ImageView): FloatArray =
        FloatArray(9).also { view.imageMatrix.getValues(it) }

    private fun await(timeoutMs: Long = 15_000, predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            var result = false
            instrumentation.runOnMainSync { result = predicate() }
            if (result) return true
            SystemClock.sleep(25)
        }
        return false
    }

    private class TestScreen : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
}
