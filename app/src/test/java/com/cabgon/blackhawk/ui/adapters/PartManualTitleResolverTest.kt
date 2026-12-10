package com.cabgon.blackhawk.ui.adapters

import com.cabgon.blackhawk.data.SikorskyPartHit
import org.junit.Assert.assertEquals
import org.junit.Test

class PartManualTitleResolverTest {
    @Test fun catalogTitleFillsNewSikorskyRowsButKeepsExistingIadsLabel() {
        val hits = listOf(
            hit("sikorsky/manuals/New Repair Manual.pdf"),
            hit("iads/manuals/WP2560.pdf", manualTitle = "WP 2560 · Repair Parts")
        )
        val titled = addCatalogManualTitles(hits, mapOf(
            "sikorsky/manuals/New Repair Manual.pdf" to "New Repair Parts and Special Tools"
        ))
        assertEquals("New Repair Parts and Special Tools", titled[0].manualTitle)
        assertEquals("WP 2560 · Repair Parts", titled[1].manualTitle)
        assertEquals(hits.map { it.assetPath }, titled.map { it.assetPath })
    }

    private fun hit(path: String, manualTitle: String? = null) = SikorskyPartHit(
        manualKey = path,
        assetPath = path,
        page = 4,
        fig = 1,
        cagec = null,
        partNumber = "PN-2560",
        nsn = null,
        description = "Fixture",
        manualTitle = manualTitle
    )
}
