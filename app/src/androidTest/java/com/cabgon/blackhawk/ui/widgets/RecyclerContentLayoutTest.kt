package com.cabgon.blackhawk.ui.widgets

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecyclerContentLayoutTest {
    @Test fun hundredsOfRowsRecycleAndRespectTheOriginalVisibility() {
        ActivityScenario.launch(RecyclerContentTestActivity::class.java).use { scenario ->
            Thread.sleep(300)
            scenario.onActivity { activity ->
                val actual = activity.content.getChildAt(0) as RecyclerView
                assertEquals(802, actual.adapter!!.itemCount)
                assertTrue(actual.childCount < 50)
                activity.placeholder.visibility = View.GONE
                activity.content.invalidate()
            }
            Thread.sleep(150)
            scenario.onActivity { activity ->
                val actual = activity.content.getChildAt(0) as RecyclerView
                assertEquals(2, actual.adapter!!.itemCount)
                activity.placeholder.visibility = View.VISIBLE
                activity.content.invalidate()
            }
            Thread.sleep(150)
            scenario.onActivity { activity ->
                val actual = activity.content.getChildAt(0) as RecyclerView
                assertEquals(802, actual.adapter!!.itemCount)
                actual.scrollToPosition(801)
            }
            Thread.sleep(150)
            scenario.onActivity { activity ->
                val actual = activity.content.getChildAt(0) as RecyclerView
                assertTrue(actual.childCount < 50)
                assertNotNull(actual.findViewHolderForAdapterPosition(801))
            }
        }
    }
}

