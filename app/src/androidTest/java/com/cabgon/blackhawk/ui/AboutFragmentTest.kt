package com.cabgon.blackhawk.ui

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.frequencies.FrequenciesUpdateManager
import com.cabgon.blackhawk.ui.compose.assertAboutRowFields
import com.cabgon.blackhawk.util.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class AboutFragmentTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun displaysInstalledVersionAndBothOfflinePackages() {
        withAbout { _, _ ->
            awaitSettled()
            val context = ApplicationProvider.getApplicationContext<Context>()
            onTag("about-version").assertTextEquals(
                context.getString(R.string.about_version, BuildConfig.VERSION_NAME)
            )
            onTag("about-build").assertTextEquals(
                context.getString(R.string.about_build, BuildConfig.VERSION_CODE)
            )
            val titles = cardTitles()
            assertTrue("The frequencies catalog must have its own card", context.getString(R.string.frecuencias) in titles)
            assertTrue("IADS card must have rows", hasRows(4))
            assertTrue("SIKORSKY card must have rows", hasRows(5))
        }
    }

    @Test
    fun showsSelectedPackageFirstWithNoteAndRows() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previous = Prefs.getPackage(context)
        try {
            Prefs.setPackage(context, "SIKORSKY")
            withAbout { _, _ ->
                awaitSettled()
                assertEquals(
                    listOf(
                        context.getString(R.string.about_account),
                        context.getString(R.string.generalidades),
                        context.getString(R.string.frecuencias),
                        context.getString(R.string.about_packages),
                        "SIKORSKY",
                        "IADS"
                    ),
                    cardTitles()
                )
                onTag("about-note-4").assertTextEquals(
                    context.getString(R.string.about_selected_package)
                ).assertHasNoClickAction()
                onTag("about-note-5").assertDoesNotExist()
                assertTrue(hasRows(4))
            }
        } finally {
            if (previous == null) Prefs.clearPackage(context) else Prefs.setPackage(context, previous)
        }
    }

    @Test
    fun displaysLocalCatalogVersionValidFrequenciesAndUniqueAirports() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = FrequenciesUpdateManager.frequenciesFile(context)
        assumeTrue(!catalog.exists())
        val preferences = context.getSharedPreferences("content_ota_prefs", Context.MODE_PRIVATE)
        val oldVersion = preferences.all["freq_version"] as? Long
        try {
            catalog.writeText(
                """
                {"schema":1,"items":[
                    {"airportName":"Aeropuerto Alfa","city":"Ciudad Alfa","state":"Estado A","icao":" MMAA ","freqMHz":118.1},
                    {"airportName":"Aeropuerto Alfa","city":"Ciudad Alfa","state":"Estado A","icao":"mmaa","freqKhz":300},
                    {"airportName":"aeropuerto  alfa","city":"ciudad alfa","state":"estado a","freqMHz":119.1},
                    {"airportName":"Aeropuerto Beta","city":"Ciudad Beta","state":"Estado B","freqMHz":121.1},
                    {"airportName":"Aeropuerto Beta","city":"Ciudad Gamma","state":"Estado B","freqMHz":126.1},
                    {"airportName":"Aeropuerto Delta","icao":"MMDD","freqMHz":0},
                    {"freqMHz":122.1}
                ]}
                """.trimIndent()
            )
            assertTrue(preferences.edit().putLong("freq_version", 42L).commit())
            withAbout { _, _ ->
                awaitSettled()
                val cardId = 2
                assertTrue(hasRows(cardId))
                onTag("about-note-$cardId").assertDoesNotExist()
                val expected = listOf(
                    context.getString(R.string.about_ota_version) to "42",
                    context.getString(R.string.about_available_frequencies) to "6",
                    context.getString(R.string.about_distinct_airports) to "3"
                )
                assertEquals(expected, assertOrderedRows(cardId, expected))
            }
        } finally {
            catalog.delete()
            val editor = preferences.edit()
            if (oldVersion == null) editor.remove("freq_version") else editor.putLong("freq_version", oldVersion)
            assertTrue(editor.commit())
        }
    }

    @Test
    fun ignoresRepeatedRefreshAndDisposesCompositionOnViewRecreation() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeTrue(!FrequenciesUpdateManager.frequenciesFile(context).exists())
        withAbout { scenario, about ->
            awaitSettled()
            val initialTitles = cardTitles()
            val refresh = onTag("about-refresh")
            refresh.assertIsEnabled().performClick()
            refresh.assertIsNotEnabled()
            onTag("about-status")
                .assertTextEquals(context.getString(R.string.about_fetching))
                .assertHasNoClickAction()
            awaitSettled()
            assertEquals(initialTitles, cardTitles())

            onTag("about-screen").performScrollToNode(hasTestTag("about-title-5"))
            onTag("about-title-5").assertIsDisplayed()

            scenario.onActivity { activity ->
                val oldView = about.requireView() as ComposeView
                val manager = activity.supportFragmentManager
                manager.beginTransaction().detach(about).commitNow()
                assertNull(about.view)
                assertFalse(oldView.hasComposition)
                manager.beginTransaction().attach(about).commitNow()
                assertNotSame(oldView, about.requireView())
            }
            awaitSettled()
            assertEquals(initialTitles, cardTitles())
        }
    }

    private fun withAbout(test: (ActivityScenario<RegisterActivity>, AboutFragment) -> Unit) {
        ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
            lateinit var about: AboutFragment
            scenario.onActivity { activity ->
                activity.setContentView(R.layout.activity_main)
                about = AboutFragment()
                activity.supportFragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainer, about)
                    .commitNow()
            }
            test(scenario, about)
        }
    }

    private fun awaitSettled() {
        compose.waitUntil(timeoutMillis = 15_000L) {
            try {
                onTag("about-refresh").assertIsEnabled()
                onTag("about-status").assertDoesNotExist()
                onTag("about-title-5").fetchSemanticsNode()
                true
            } catch (_: Throwable) {
                false
            }
        }
        compose.waitForIdle()
    }

    private fun cardTitles(): List<String> = (0..5).map { id ->
        nodeText(onTag("about-title-$id"))
    }

    private fun hasRows(id: Int): Boolean = try {
        onTag("about-rows-$id").fetchSemanticsNode()
        true
    } catch (_: Throwable) {
        false
    }

    private fun assertOrderedRows(
        hostId: Int,
        expected: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val rows = onTag("about-rows-$hostId").onChildren().assertCountEquals(expected.size)
        return expected.indices.map { index ->
            val row = rows[index].assertHasNoClickAction()
            assertEquals(
                "about-row-$index",
                row.fetchSemanticsNode().config[SemanticsProperties.TestTag]
            )
            val children = row.assertAboutRowFields(index)
            children[0].assertTextEquals(expected[index].first).assertHasNoClickAction()
            children[1].assertTextEquals(expected[index].second).assertHasNoClickAction()
            nodeText(children[0]) to nodeText(children[1])
        }
    }

    private fun onTag(tag: String): SemanticsNodeInteraction =
        compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun nodeText(node: SemanticsNodeInteraction): String =
        node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
}
