package com.cabgon.blackhawk.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.ui.fragments.ResultsAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IadsResultsIdentityTest {
    @Test fun workPackagesDoNotCollapseIntoOneMaintenanceManual() {
        val rows = ResultsAdapter().mapHits(listOf(
            RAGIndex.Hit("iads/manuals/R00829-1-1520-237.pdf", 1, "Quadrant installation", -1.0),
            RAGIndex.Hit("iads/manuals/G00001-1-1520-237.pdf", 2, "General inspection", -2.0)
        ))
        val headers = rows.filterIsInstance<ResultsAdapter.Row.Header>()
        assertEquals(2, headers.size)
        assertNotEquals(headers[0].manualKey, headers[1].manualKey)
        assertEquals(setOf("R00829-1-1520-237", "G00001-1-1520-237"), headers.map { it.manualTitle }.toSet())
    }
}
