package com.cabgon.blackhawk.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutInfoRowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun preservesDuplicateOrderAndLabelValueSemantics() {
        val longLabel = "Estado de la actualización del catálogo local"
        val longValue = "Versión OTA 42 pendiente de verificar o reparar sin truncamiento"
        val rows = listOf(
            AboutInfoRowUiState("Frecuencia", "118.1 MHz"),
            AboutInfoRowUiState("Frecuencia", "118.1 MHz"),
            AboutInfoRowUiState(longLabel, longValue)
        )

        compose.setContent {
            BhmTheme {
                AboutInfoRows(rows, Modifier.testTag("about-rows-component"))
            }
        }

        compose.onNodeWithTag(
            "about-rows-component",
            useUnmergedTree = true
        ).onChildren().assertCountEquals(rows.size)

        rows.forEachIndexed { index, expected ->
            val row = compose.onNodeWithTag(
                "about-row-$index",
                useUnmergedTree = true
            ).assertHasNoClickAction()
            val children = row.assertAboutRowFields(index)
            children[0]
                .assertTextEquals(expected.label)
                .assertHasNoClickAction()
            children[1]
                .assertTextEquals(expected.value)
                .assertHasNoClickAction()
        }
    }

    @Test
    fun wrapsLongLabelAndValueWithoutClippingAtCompactWidth() {
        val row = AboutInfoRowUiState(
            "Estado de la actualización del contenido sin conexión",
            "La versión pendiente necesita espacio libre para descargar y verificar todos los archivos"
        )
        compose.setContent {
            BhmTheme {
                AboutInfoRows(listOf(row), Modifier.width(180.dp))
            }
        }

        val fields = compose.onNodeWithTag("about-row-0", useUnmergedTree = true)
            .assertAboutRowFields(0)
        listOf(row.label, row.value).forEachIndexed { index, text ->
            val results = mutableListOf<TextLayoutResult>()
            fields[index].assertTextEquals(text).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                    assertTrue(getLayout(results))
                }
            val layout = results.single()
            assertTrue(layout.lineCount > 1)
            assertFalse(layout.hasVisualOverflow)
            assertFalse((0 until layout.lineCount).any(layout::isLineEllipsized))
            assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        }
    }
}

internal fun SemanticsNodeInteraction.assertAboutRowFields(index: Int): SemanticsNodeInteractionCollection {
    val children = onChildren().assertCountEquals(if (index == 0) 2 else 3)
    if (index > 0) {
        val divider = children[0].assertHasNoClickAction()
        divider.onChildren().assertCountEquals(0)
        val config = divider.fetchSemanticsNode().config
        assertEquals(
            setOf(SemanticsProperties.Shape, SemanticsProperties.BackgroundColor),
            config.map { it.key }.toSet()
        )
        assertEquals(RectangleShape, config[SemanticsProperties.Shape])
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(Color(context.getColor(R.color.bhm_border)), config[SemanticsProperties.BackgroundColor]())
    }
    return children.filter(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).assertCountEquals(2)
}
