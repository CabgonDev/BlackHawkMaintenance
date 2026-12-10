package com.cabgon.blackhawk.ui.fragments

import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualsFilterTest {
    private val manuals = listOf(
        ManualMeta("Aircraft General", "iads/manuals/G00001-1.pdf"),
        ManualMeta("Repair Parts and Special Tools", "iads/manuals/WP2560.pdf"),
        ManualMeta("Electrical System", "iads/manuals/WP3810.pdf"),
    )

    @Test fun filterMatchesManualTitleAndLogicalPdfPathWithoutChangingOrder() {
        assertEquals(listOf(manuals[1]), ManualsFilter.filter(manuals, "special tools"))
        assertEquals(listOf(manuals[2]), ManualsFilter.filter(manuals, "wp3810"))
    }

    @Test fun blankFilterReturnsAllManualsAndUnmatchedQueryReturnsNone() {
        assertEquals(manuals, ManualsFilter.filter(manuals, "  "))
        assertEquals(emptyList<ManualMeta>(), ManualsFilter.filter(manuals, "absent manual"))
    }
}
