package com.cabgon.blackhawk.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ActivityMainBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerLayoutTest {
    @Test
    fun drawerHighlightsOneDestinationAcrossGroupsAndLeavesActionsUnselected() {
        ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
            lateinit var binding: ActivityMainBinding
            val clicked = mutableListOf<Int>()
            scenario.onActivity { activity ->
                binding = ActivityMainBinding.inflate(activity.layoutInflater)
                activity.setContentView(binding.root)
                binding.mainContent.applySafeAreaPadding(includeIme = true)
                binding.navView.applySystemBarMargins()
                val drawer = binding.navView
                drawer.setNavigationItemSelectedListener {
                    clicked.add(it.itemId)
                    if (it.isCheckable) drawer.setCheckedItem(it.itemId)
                    true
                }

                drawer.setCheckedItem(R.id.nav_manuals)
            }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val drawer = binding.navView
                val menu = drawer.menu
                assertFalse(menu.findItem(R.id.nav_admin_panel).isVisible)
                assertTrue(menu.findItem(R.id.nav_manuals).isChecked)
                assertTrue(menu.performIdentifierAction(R.id.nav_preflight, 0))
                assertTrue(menu.findItem(R.id.nav_preflight).isChecked)
                assertFalse(menu.findItem(R.id.nav_manuals).isChecked)
                assertTrue(menu.performIdentifierAction(R.id.nav_switch_pkg, 0))
                assertTrue(menu.findItem(R.id.nav_preflight).isChecked)
                assertFalse(menu.findItem(R.id.nav_switch_pkg).isChecked)
                assertEquals(listOf(R.id.nav_preflight, R.id.nav_switch_pkg), clicked)
                binding.drawerLayout.openDrawer(Gravity.START, false)
                assertTrue(binding.drawerLayout.isDrawerVisible(drawer))
            }

            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val drawer = binding.navView
                val header = drawer.getHeaderView(0)
                assertTrue("The drawer header must leave room for destinations", header.height in 1 until drawer.height / 2)
                assertTrue("The drawer should show at least the first destination", drawer.findViewById<View>(R.id.nav_ai)?.isShown == true)
            }

            if (InstrumentationRegistry.getArguments().getString("captureDrawer") == "true") {
                SystemClock.sleep(400)
                instrumentation.waitForIdleSync()
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                try {
                    instrumentation.targetContext.cacheDir.resolve("drawer-qa.png")
                        .outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } finally {
                    screenshot.recycle()
                }
            }
        }
    }
}
