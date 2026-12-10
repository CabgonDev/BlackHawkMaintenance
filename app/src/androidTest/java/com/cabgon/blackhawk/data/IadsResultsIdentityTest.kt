package com.cabgon.blackhawk.data

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.fragments.ResultsAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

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

    @Test fun bundledTitleAppearsInHeaderAndExpandedReferenceWithoutChangingTheOpenedPdf() {
        val path = "iads/manuals/G00030-1-1520-237.pdf"
        val title = "Advisory Warning System Description and Data"
        val hit = RAGIndex.Hit(path, 7, "[Advisory] warning system", -1.0)
        val manualTitles = bundledManualTitles()
        var openedHit: RAGIndex.Hit? = null

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val context = ContextThemeWrapper(
                ApplicationProvider.getApplicationContext<Context>(), R.style.Theme_BlackHawk
            )
            val parent = FrameLayout(context)
            val adapter = ResultsAdapter(
                initialExpandedManuals = setOf(path.lowercase(Locale.US)),
                onOpenManual = { openedHit = it }
            )
            val rows = adapter.mapHits(listOf(hit), manualTitles = manualTitles)
            val header = rows.filterIsInstance<ResultsAdapter.Row.Header>().single()
            assertEquals(title, header.manualTitle)
            assertTrue(header.expanded)
            assertEquals(2, rows.size)
            adapter.submitList(rows)

            val headerHolder = adapter.createViewHolder(parent, adapter.getItemViewType(0))
            adapter.bindViewHolder(headerHolder, 0)
            assertEquals(title, headerHolder.itemView.findViewById<TextView>(R.id.txtManualTitle).text.toString())

            val hitHolder = adapter.createViewHolder(parent, adapter.getItemViewType(1)) as ResultsAdapter.HitVH
            adapter.bindViewHolder(hitHolder, 1)
            assertEquals("$title, pág. 7", hitHolder.b.tvSource.text.toString())
            assertTrue(hitHolder.b.btnOpen.performClick())
        }

        assertEquals(hit, openedHit)
        assertEquals(path, openedHit?.manual)
        assertEquals(7, openedHit?.page)
    }

    @Test fun releasedSikorskyTitleAppearsInTheQueryHeaderAndReference() {
        val path = "sikorsky/manuals/Repair New.pdf"
        val catalog = ManualCatalogStore.parseManifest(
            """{"version":22,"package":"SIKORSKY","manuals":[{"remotePath":"$path","title":"New SIKORSKY RPSTL Manual"}]}"""
                .toByteArray(),
            PackageManager.Pkg.SIKORSKY
        )
        val hit = RAGIndex.Hit(path, 4, "The repaired item description", -1.0)
        val titles = ManualCatalogStore.manualTitleMap(catalog)
        val rows = ResultsAdapter(initialExpandedManuals = setOf(path.lowercase(Locale.US)))
            .mapHits(listOf(hit), manualTitles = titles)
        val header = rows.filterIsInstance<ResultsAdapter.Row.Header>().single()
        assertEquals("New SIKORSKY RPSTL Manual", header.manualTitle)
        assertEquals("sikorsky/manuals/repair new.pdf", header.manualKey)
        assertEquals("New SIKORSKY RPSTL Manual", rows.filterIsInstance<ResultsAdapter.Row.HitRow>().single().manualTitle)
    }

    @Test fun identicalReleasedSikorskyTitlesKeepEachLogicalPdfSeparate() {
        val paths = listOf("sikorsky/manuals/WP2560.pdf", "sikorsky/manuals/WP3810.pdf")
        val sameTitle = paths.associateWith { "Repair Parts and Special Tools" }
        val rows = ResultsAdapter(initialExpandedManuals = paths.map { it.lowercase(Locale.US) }.toSet()).mapHits(
            paths.map { RAGIndex.Hit(it, 8, "Illustrated part listing", -1.0) },
            manualTitles = sameTitle
        )
        val headers = rows.filterIsInstance<ResultsAdapter.Row.Header>()
        assertEquals(2, headers.size)
        assertEquals(paths.map { it.lowercase(Locale.US) }.toSet(), headers.map { it.manualKey }.toSet())
        assertEquals(setOf("Repair Parts and Special Tools"), headers.map { it.manualTitle }.toSet())
    }

    @Test fun equalBundledTitlesKeepSeparateWorkPackageKeysAndStableIds() {
        val paths = listOf(
            "iads/manuals/G00024-1-1520-237.pdf",
            "iads/manuals/G00025-1-1520-237.pdf"
        )
        val rows = ResultsAdapter(
            initialExpandedManuals = paths.map { it.lowercase(Locale.US) }.toSet()
        ).mapHits(
            paths.map { RAGIndex.Hit(it, 2, "Instrument display", -1.0) },
            manualTitles = bundledManualTitles()
        )
        val headers = rows.filterIsInstance<ResultsAdapter.Row.Header>()
        val hits = rows.filterIsInstance<ResultsAdapter.Row.HitRow>()

        assertEquals(2, headers.size)
        assertEquals(
            listOf("Instrument Display System Description and Data", "Instrument Display System Description and Data"),
            headers.map { it.manualTitle }
        )
        assertNotEquals(headers[0].manualKey, headers[1].manualKey)
        assertNotEquals(headers[0].stableId, headers[1].stableId)
        assertEquals(2, hits.size)
        assertNotEquals(hits[0].stableId, hits[1].stableId)
        assertEquals(paths.toSet(), hits.map { it.hit.manual }.toSet())
    }

    @Test fun missingOrBlankCatalogTitlesFallBackToTheWorkPackageFileName() {
        val path = "iads/manuals/G00030-1-1520-237.pdf"
        val hit = RAGIndex.Hit(path, 1, "Advisory warning system", -1.0)

        for (manualTitles in listOf(
            emptyMap(),
            mapOf(path to ""),
            mapOf(path to " \t\n "),
            mapOf("iads/manuals/G00031-1-1520-237.pdf" to "Another manual")
        )) {
            val rows = ResultsAdapter().mapHits(listOf(hit), manualTitles = manualTitles)
            val header = rows.filterIsInstance<ResultsAdapter.Row.Header>().single()
            assertEquals("G00030-1-1520-237", header.manualTitle)
        }
    }

    private fun bundledManualTitles(): Map<String, String> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = context.assets.open("iads/iads_manuals_manifest.json").use { it.readBytes() }
        return ManualCatalogStore.parseManifest(bytes, PackageManager.Pkg.IADS)
            .manuals.associate { it.remotePath to it.title }
    }
}
