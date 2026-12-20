package com.cabgon.blackhawk.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutCardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val card = AboutCardUiState(
        title = "Documentación de mantenimiento",
        icon = R.drawable.ic_manual,
        note = "Paquete seleccionado",
        rows = listOf(AboutInfoRowUiState("Manuales", "3 de 4")),
        available = 3,
        total = 4
    )

    private fun node(part: String) = compose.onNodeWithTag("about-$part-1", useUnmergedTree = true)

    @Test
    fun wrapsCompactHeadingAndPreservesContentOrder() {
        compose.setContent { BhmTheme { AboutCard(card, hostId = 1, modifier = Modifier.width(260.dp)) } }

        val layouts = mutableListOf<TextLayoutResult>()
        node("title").assertTextEquals(card.title)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                assertTrue(getLayout(layouts))
            }
        assertTrue(layouts.single().lineCount > 1)
        assertFalse(layouts.single().hasVisualOverflow)
        node("note").assertTextEquals(requireNotNull(card.note))
        val fields = node("rows").onChildren().assertCountEquals(1)[0].assertAboutRowFields(0)
        fields[0].assertTextEquals("Manuales")
        fields[1].assertTextEquals("3 de 4")
        node("progress").assertRangeInfoEquals(ProgressBarRangeInfo(0.75f, 0f..1f))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))

        val bounds = listOf("title", "note", "rows", "progress").map { part ->
            node(part).assertIsDisplayed().assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        }
        bounds.zipWithNext().forEach { pair ->
            assertTrue(pair.first.bottom <= pair.second.top)
        }
    }

    @Test
    fun removesOptionalSectionsAsCardDataChanges() {
        val state = mutableStateOf(card)
        compose.setContent { BhmTheme { AboutCard(state.value, hostId = 1) } }
        node("progress").assertIsDisplayed()
        node("note").assertIsDisplayed()
        node("rows").assertIsDisplayed()

        compose.runOnIdle { state.value = card.copy(note = null, total = 0) }
        node("progress").assertDoesNotExist()
        node("note").assertDoesNotExist()
        node("rows").assertIsDisplayed()

        compose.runOnIdle { state.value = card.copy(note = "Sin datos", rows = emptyList(), total = null) }
        node("title").assertTextEquals(card.title)
        node("note").assertIsDisplayed().assertTextEquals("Sin datos")
        node("rows").assertDoesNotExist()
        node("progress").assertDoesNotExist()
    }
}
