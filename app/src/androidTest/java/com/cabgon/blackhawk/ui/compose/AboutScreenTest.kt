package com.cabgon.blackhawk.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val cards = listOf(
        AboutCardUiState(
            title = "Cuenta activa",
            iconKey = AboutCardIconKey.ACCOUNT,
            rows = listOf(AboutInfoRowUiState("Nombre", "Tripulación"))
        ),
        AboutCardUiState(
            title = "Contenido sin conexión",
            iconKey = AboutCardIconKey.MANUALS,
            note = "Paquete activo",
            rows = listOf(AboutInfoRowUiState("Catálogo", "Versión OTA 42")),
            available = 1,
            total = 2
        )
    )

    @Test
    fun rendersVersionBuildAndOrderedCards() {
        compose.setContent {
            BhmTheme {
                AboutScreen(
                    uiState = AboutScreenUiState(
                        versionText = "Versión 6.11.11",
                        buildText = "Compilación 61111",
                        cards = cards
                    ),
                    onRefresh = {}
                )
            }
        }

        onTag("about-version").assertTextEquals("Versión 6.11.11").assertIsDisplayed()
        onTag("about-build").assertTextEquals("Compilación 61111").assertIsDisplayed()
        onTag("about-title").assertTextEquals("Acerca de")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onTag("about-title-0").assertTextEquals("Cuenta activa")
        onTag("about-title-1").assertTextEquals("Contenido sin conexión")
        onTag("about-refresh").assertIsEnabled()
    }

    @Test
    fun rendersFetchingStatusAsPoliteLiveRegionAndDisablesRefresh() {
        compose.setContent {
            BhmTheme {
                AboutScreen(
                    uiState = AboutScreenUiState(
                        versionText = "Versión 6.11.11",
                        buildText = "Compilación 61111",
                        cards = cards.take(1),
                        statusMessage = "Consultando el almacenamiento del dispositivo…",
                        statusIsLive = true,
                        isRefreshing = true
                    ),
                    onRefresh = {}
                )
            }
        }

        onTag("about-refresh").assertIsNotEnabled()
        onTag("about-status")
            .assertTextEquals("Consultando el almacenamiento del dispositivo…")
            .assertHasNoClickAction()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite
                )
            )
    }

    @Test
    fun invokesRefreshCallbackWhenEnabled() {
        var callbacks = 0
        compose.setContent {
            BhmTheme {
                AboutScreen(
                    uiState = AboutScreenUiState(
                        versionText = "Versión 6.11.11",
                        buildText = "Compilación 61111"
                    ),
                    onRefresh = { callbacks++ }
                )
            }
        }

        onTag("about-refresh").performClick()
        assertEquals(1, callbacks)
    }

    @Test
    fun rendersErrorStatusWithoutInventingCards() {
        compose.setContent {
            BhmTheme {
                AboutScreen(
                    uiState = AboutScreenUiState(
                        versionText = "Versión 6.11.11",
                        buildText = "Compilación 61111",
                        statusMessage = "No se pudo leer el estado local. Intenta actualizarlo de nuevo.",
                        statusIsLive = true
                    ),
                    onRefresh = {}
                )
            }
        }

        onTag("about-status").assertTextEquals(
            "No se pudo leer el estado local. Intenta actualizarlo de nuevo."
        ).assertIsDisplayed()
        onTag("about-cards").fetchSemanticsNode()
        assertTrue(
            compose.onAllNodesWithTag("about-title-", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    private fun onTag(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
}
