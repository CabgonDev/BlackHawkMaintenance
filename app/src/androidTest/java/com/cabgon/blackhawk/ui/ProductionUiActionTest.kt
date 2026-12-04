package com.cabgon.blackhawk.ui

import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in QA controller for a control on the already authenticated production app. */
@RunWith(AndroidJUnit4::class)
class ProductionUiActionTest {
    @Test fun activateExplicitProductionControl() {
        check(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val args = InstrumentationRegistry.getArguments()
        val resourceId = args.getString("productionControlId")
        val description = args.getString("productionControlDescription")
        val text = args.getString("productionControlText")
        val action = args.getString("productionAction", "click")
        require(action in setOf("click", "scrollForward", "scrollBackward"))
        assumeTrue("Opt in for one explicit BHM UI action", resourceId != null || description != null || text != null)
        require(resourceId == null || resourceId.startsWith("com.cabgon.blackhawk:id/"))
        require(description == null || description == "BlackHawk Maintenance")
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
        SystemClock.sleep(500)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        automation.rootInActiveWindow?.let(queue::add)
        var activated = false
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() == "com.cabgon.blackhawk" &&
                ((resourceId != null && node.viewIdResourceName == resourceId) ||
                 (description != null && node.contentDescription?.toString() == description) ||
                 (text != null && node.text?.toString() == text))) {
                if (action != "click") {
                    activated = node.performAction(if (action == "scrollForward") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    break
                }
                var control: AccessibilityNodeInfo? = node
                while (control != null && !control.isClickable) control = control.parent
                activated = control?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                break
            }
            repeat(node.childCount) { node.getChild(it)?.let(queue::add) }
        }
        assertTrue("Requested production control must be present and accept accessibility action", activated)
    }
}
