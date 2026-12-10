package com.cabgon.blackhawk.ui

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class SignatureDialogLayoutTest {
    @Test
    fun saveUsesFullWidthBelowTheOtherActionsEvenWithLargeText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val target = instrumentation.targetContext
            val configuration = Configuration(target.resources.configuration).apply {
                fontScale = 2f
                setLocale(Locale.forLanguageTag("es-MX"))
            }
            val context = ContextThemeWrapper(
                target.createConfigurationContext(configuration),
                R.style.Theme_BlackHawk
            )
            val density = context.resources.displayMetrics.density
            val width = (280 * density).roundToInt()
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_signature, null)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, width, view.measuredHeight)

            val clear = view.findViewById<Button>(R.id.btnClear)
            val cancel = view.findViewById<Button>(R.id.btnCancel)
            val save = view.findViewById<Button>(R.id.btnSave)
            assertTrue(save.top >= (clear.parent as View).bottom)
            assertEquals(clear.parent, cancel.parent)
            assertEquals(view.width - view.paddingLeft - view.paddingRight, save.width)
            assertTrue(save.height >= (48 * density).roundToInt())
            assertEquals(context.getString(R.string.guardar), save.text.toString())
            for (button in listOf(clear, cancel, save)) {
                val layout = requireNotNull(button.layout)
                assertTrue((0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
            }
        }
    }
}
