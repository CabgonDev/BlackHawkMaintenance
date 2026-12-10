package com.cabgon.blackhawk.ui

import android.os.SystemClock
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.frequencies.FrequenciesUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AboutFragmentTest {
    @Test
    fun displaysInstalledVersionAndBothOfflinePackages() {
        checkAbout { activity, cards ->
            val version = activity.findViewById<TextView>(R.id.appVersion)
            assertTrue(version.text.contains(BuildConfig.VERSION_NAME))
            val ready = cards.keys.any { it.startsWith("IADS") } && cards.keys.any { it.startsWith("SIKORSKY") }
            if (ready) {
                assertTrue("The frequencies catalog must have its own card",
                    activity.getString(R.string.frecuencias) in cards)
            }
            ready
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
            checkAbout(captureSection = context.getString(R.string.frecuencias)) { activity, cards ->
                val detail = cards[activity.getString(R.string.frecuencias)] ?: return@checkAbout false
                assertEquals(mapOf(
                    activity.getString(R.string.about_ota_version) to "42",
                    activity.getString(R.string.about_available_frequencies) to "6",
                    activity.getString(R.string.about_distinct_airports) to "3"
                ), detail)
                true
            }
        } finally {
            catalog.delete()
            val editor = preferences.edit()
            if (oldVersion == null) editor.remove("freq_version") else editor.putLong("freq_version", oldVersion)
            editor.commit()
        }
    }

    private fun checkAbout(
        captureSection: String? = null,
        assertContent: (RegisterActivity, Map<String, Map<String, String>>) -> Boolean
    ) {
        ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContentView(R.layout.activity_main)
                activity.supportFragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainer, AboutFragment())
                    .commitNow()
            }
            val deadline = SystemClock.uptimeMillis() + 15_000L
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                scenario.onActivity { activity ->
                    val cards = activity.findViewById<ViewGroup>(R.id.aboutCards)
                    val details = (0 until cards.childCount).associate { index ->
                        val card = cards.getChildAt(index)
                        val rows = card.findViewById<ViewGroup>(R.id.aboutCardRows)
                        val values = (0 until rows.childCount).associate { rowIndex ->
                            val row = rows.getChildAt(rowIndex)
                            row.findViewById<TextView>(R.id.aboutRowLabel).text.toString() to
                                row.findViewById<TextView>(R.id.aboutRowValue).text.toString()
                        }
                        card.findViewById<TextView>(R.id.aboutCardTitle).text.toString() to values
                    }
                    ready = assertContent(activity, details)
                }
                if (ready) {
                    val capture = InstrumentationRegistry.getArguments().getString("captureAbout") == "true"
                    if (capture && captureSection != null) {
                        scenario.onActivity { activity ->
                            val cards = activity.findViewById<ViewGroup>(R.id.aboutCards)
                            for (index in 0 until cards.childCount) {
                                val card = cards.getChildAt(index)
                                val title = card.findViewById<TextView>(R.id.aboutCardTitle)
                                if (title.text.toString() == captureSection) {
                                    val bounds = android.graphics.Rect(0, 0, card.width, card.height)
                                    card.requestRectangleOnScreen(bounds, true)
                                    break
                                }
                            }
                        }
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
                    return
                }
                SystemClock.sleep(100)
            }
            throw AssertionError("The requested About content did not load")
        }
    }
}
