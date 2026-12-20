package com.cabgon.blackhawk.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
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
import kotlin.math.roundToInt

class AboutFragmentTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun displaysInstalledVersionAndBothOfflinePackages() {
        withAbout { scenario, _ ->
            val cards = awaitCards(scenario)
            scenario.onActivity { activity ->
                val version = activity.findViewById<TextView>(R.id.appVersion)
                assertTrue(version.text.contains(BuildConfig.VERSION_NAME))
                assertTrue("The frequencies catalog must have its own card",
                    activity.getString(R.string.frecuencias) in cards)
            }
            assertTrue(cards.getValue("IADS").hasRows)
            assertTrue(cards.getValue("SIKORSKY").hasRows)
        }
    }

    @Test
    fun showsSelectedPackageFirstWithNoteAndRows() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previous = Prefs.getPackage(context)
        try {
            Prefs.setPackage(context, "SIKORSKY")
            withAbout { scenario, _ ->
                val cards = awaitCards(scenario)
                assertEquals(
                    listOf(
                        context.getString(R.string.about_account),
                        context.getString(R.string.generalidades),
                        context.getString(R.string.frecuencias),
                        context.getString(R.string.about_packages),
                        "SIKORSKY", "IADS"
                    ),
                    cards.keys.toList()
                )
                val selected = cards.getValue("SIKORSKY")
                assertTrue(selected.hasRows)
                cardNode("note", selected.host.id)
                    .assertTextEquals(context.getString(R.string.about_selected_package))
                    .assertHasNoClickAction()
                cardNode("note", cards.getValue("IADS").host.id).assertDoesNotExist()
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
            catalog.writeText("""
                {"schema":1,"items":[
                    {"airportName":"Aeropuerto Alfa","city":"Ciudad Alfa","state":"Estado A","icao":" MMAA ","freqMHz":118.1},
                    {"airportName":"Aeropuerto Alfa","city":"Ciudad Alfa","state":"Estado A","icao":"mmaa","freqKhz":300},
                    {"airportName":"aeropuerto  alfa","city":"ciudad alfa","state":"estado a","freqMHz":119.1},
                    {"airportName":"Aeropuerto Beta","city":"Ciudad Beta","state":"Estado B","freqMHz":121.1},
                    {"airportName":"Aeropuerto Beta","city":"Ciudad Gamma","state":"Estado B","freqMHz":126.1},
                    {"airportName":"Aeropuerto Delta","icao":"MMDD","freqMHz":0},
                    {"freqMHz":122.1}
                ]}
            """.trimIndent())
            assertTrue(preferences.edit().putLong("freq_version", 42L).commit())
            withAbout { scenario, _ ->
                val title = context.getString(R.string.frecuencias)
                val card = awaitCards(scenario).getValue(title)
                assertTrue(card.hasRows)
                cardNode("note", card.host.id).assertDoesNotExist()
                val expected = listOf(
                    context.getString(R.string.about_ota_version) to "42",
                    context.getString(R.string.about_available_frequencies) to "6",
                    context.getString(R.string.about_distinct_airports) to "3"
                )
                val actual = assertOrderedRows(card.host.id, expected)
                assertEquals(expected, actual)
                assertEquals(expected.toMap(), actual.toMap())
                captureIfRequested(scenario, card.host)
            }
        } finally {
            catalog.delete()
            val editor = preferences.edit()
            if (oldVersion == null) editor.remove("freq_version") else editor.putLong("freq_version", oldVersion)
            editor.commit()
        }
    }

    @Test
    fun ignoresRepeatedRefreshAndDisposesHostsOnRefreshAndViewRecreation() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT == "dev")
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeTrue(!FrequenciesUpdateManager.frequenciesFile(context).exists())
        val packages = setOf("IADS", "SIKORSKY")
        val requiredHosts = packages + context.getString(R.string.about_packages)
        val frequencies = context.getString(R.string.frecuencias)
        val expectedTitles = requiredHosts + setOf(
            context.getString(R.string.about_account), context.getString(R.string.generalidades), frequencies
        )
        val seenIds = mutableSetOf<Int>()

        withAbout { scenario, about ->
            fun Map<String, AboutCardSnapshot>.populatedTitles() = filterValues { it.hasRows }.keys

            fun settledCards(): Map<String, AboutCardSnapshot> {
                val cards = awaitCards(scenario)
                assertEquals(expectedTitles, cards.keys)
                val missing = cards.getValue(frequencies)
                assertFalse(missing.hasRows)
                cardNode("note", missing.host.id)
                    .assertTextEquals(context.getString(R.string.about_frequencies_missing))
                requiredHosts.forEach { title -> assertTrue(title, cards.getValue(title).hasRows) }
                seenIds.forEach { id ->
                    cardNode("card", id).assertDoesNotExist()
                    cardNode("rows", id).assertDoesNotExist()
                }
                cards.values.forEach { card ->
                    val id = card.host.id
                    assertTrue("Reused About host ID $id", seenIds.add(id))
                }
                return cards
            }

            val initial = settledCards()
            val populated = initial.populatedTitles()
            scenario.onActivity { activity ->
                val refresh = activity.findViewById<View>(R.id.refreshAbout)
                val cards = activity.findViewById<ViewGroup>(R.id.aboutCards)
                assertTrue(refresh.performClick())
                assertFalse(refresh.isEnabled)
                val status = activity.findViewById<TextView>(R.id.aboutStatus)
                assertTrue(status.isShown)
                assertEquals(activity.getString(R.string.about_fetching), status.text.toString())
                val loading = cards.children.toList()
                assertTrue(loading.isNotEmpty())
                assertTrue(refresh.performClick())
                assertFalse(refresh.isEnabled)
                assertEquals(loading, cards.children.toList())
                initial.values.forEach { assertFalse(it.host.hasComposition) }
            }

            val refreshed = settledCards()
            assertEquals(populated, refreshed.populatedTitles())
            val packageTitle = refreshed.keys.last { it in packages }
            val host = refreshed.getValue(packageTitle).host
            val title = cardNode("title", host.id).assertTextEquals(packageTitle)
            val firstField = cardNode("rows", host.id).onChildren()[0].assertAboutRowFields(0)[0]
            val headingBounds = title.fetchSemanticsNode().boundsInRoot
            val fieldBottom = firstField.fetchSemanticsNode().boundsInRoot.bottom.roundToInt()
            scenario.onActivity {
                val scroll = about.requireView() as NestedScrollView
                val viewport = Rect()
                assertTrue(scroll.getLocalVisibleRect(viewport))
                // Both semantics nodes use the same ComposeView's coordinate system.
                val top = headingBounds.top.roundToInt()
                val target = Rect(0, top, host.width, minOf(fieldBottom, top + viewport.height()))
                val inScroll = Rect(target)
                scroll.offsetDescendantRectToMyCoords(host, inScroll)
                val belowViewport = inScroll.bottom > viewport.bottom
                val start = scroll.scrollY
                host.requestRectangleOnScreen(target, true)
                if (belowViewport) assertTrue("Expected scroll to $packageTitle", scroll.scrollY > start)
                assertTrue(host.isShown && host.getGlobalVisibleRect(Rect()))
            }
            title.assertIsDisplayed()
            firstField
                .assertTextEquals(context.getString(R.string.about_catalog))
                .assertIsDisplayed()

            scenario.onActivity { activity ->
                val manager = activity.supportFragmentManager
                val oldView = about.requireView()
                manager.beginTransaction().detach(about).commitNow()
                assertNull(about.view)
                refreshed.values.forEach { assertFalse(it.host.hasComposition) }
                manager.beginTransaction().attach(about).commitNow()
                assertNotSame(oldView, about.requireView())
            }
            assertEquals(populated, settledCards().populatedTitles())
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

    private fun captureIfRequested(scenario: ActivityScenario<RegisterActivity>, host: ComposeView) {
        if (InstrumentationRegistry.getArguments().getString("captureAbout") == "true") {
            scenario.onActivity { host.scrollIntoView() }
            SystemClock.sleep(400L)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                instrumentation.targetContext.cacheDir.resolve("about-qa.png")
                    .outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                screenshot.recycle()
            }
        }
    }

    private fun View.scrollIntoView() {
        requestRectangleOnScreen(Rect(0, 0, width, height), true)
    }

    private fun awaitCards(scenario: ActivityScenario<RegisterActivity>): Map<String, AboutCardSnapshot> {
        compose.waitUntil(timeoutMillis = 15_000L) {
            var ready = false
            scenario.onActivity { activity ->
                ready = activity.findViewById<View>(R.id.refreshAbout).isEnabled
            }
            ready
        }
        compose.waitForIdle()
        lateinit var hosts: List<ComposeView>
        scenario.onActivity { activity ->
            assertEquals(View.GONE, activity.findViewById<View>(R.id.aboutStatus).visibility)
            val cards = activity.findViewById<ViewGroup>(R.id.aboutCards)
            hosts = cards.children.map { child ->
                val host = child as ComposeView
                assertTrue(host.id != View.NO_ID && host.isAttachedToWindow && host.isShown && host.hasComposition)
                host
            }.toList()
            assertEquals(cards.childCount, hosts.size)
        }
        val snapshot = hosts.associate { host ->
            val id = host.id
            cardNode("card", id).assertHasNoClickAction()
            val title = nodeText(cardNode("title", id)
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                .assertHasNoClickAction())
            assertTrue(title.isNotBlank())
            val rows = compose.onAllNodesWithTag("about-rows-$id", useUnmergedTree = true)
                .fetchSemanticsNodes()
            if (rows.isEmpty()) {
                val note = cardNode("note", id).assertHasNoClickAction()
                assertTrue(title, nodeText(note).isNotBlank())
            } else {
                assertEquals(title, 1, rows.size)
                assertTrue(title, rows.single().children.isNotEmpty())
            }
            title to AboutCardSnapshot(host, rows.isNotEmpty())
        }
        assertEquals("Duplicate About card", hosts.size, snapshot.size)
        return snapshot
    }

    private fun cardNode(part: String, id: Int) =
        compose.onNodeWithTag("about-$part-$id", useUnmergedTree = true)

    private fun assertOrderedRows(
        hostId: Int,
        expected: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val rows = compose.onNodeWithTag(
            "about-rows-$hostId",
            useUnmergedTree = true
        ).onChildren().assertCountEquals(expected.size)
        return expected.indices.map { index ->
            val row = rows[index].assertHasNoClickAction()
            assertEquals(
                "about-row-$index",
                row.fetchSemanticsNode().config[SemanticsProperties.TestTag]
            )
            val children = row.assertAboutRowFields(index)
            children[0]
                .assertTextEquals(expected[index].first)
                .assertHasNoClickAction()
            children[1]
                .assertTextEquals(expected[index].second)
                .assertHasNoClickAction()
            nodeText(children[0]) to nodeText(children[1])
        }
    }

    private fun nodeText(node: SemanticsNodeInteraction): String =
        node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

    private class AboutCardSnapshot(val host: ComposeView, val hasRows: Boolean)
}
