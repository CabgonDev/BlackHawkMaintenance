package com.cabgon.blackhawk.ui.fragments

import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.ui.fragments.IadsManualTree.Document
import com.cabgon.blackhawk.ui.fragments.IadsManualTree.Folder
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class IadsManualTreeTest {
    private val first = ManualMeta("Data", "iads/manuals/A.pdf")
    private val second = ManualMeta("Data", "iads/manuals/B.pdf")
    private val extra = ManualMeta("Additional", "iads/manuals/C.pdf")
    private val source = listOf(
        "0\tTM",
        "1\tSection",
        "2\tBranch",
        "3\t0001\tiads/manuals/A.pdf\tData\tDescription/Data",
        "1\tSection",
        "2\t0002\tiads/manuals/B.pdf"
    ).joinToString("\n")

    private fun read(vararg docs: ManualMeta) =
        IadsManualTree.read(source.reader().buffered(), docs.toList(), "Other")

    @Test fun nestedExpansionUsesBranchIdentityAndPreservesDuplicateTitles() {
        val tree = read(second, first)
        val collapsed = tree.visible(emptySet()).single() as Folder
        assertEquals(2, collapsed.count)
        val folders = tree.visible(setOf(0)).filterIsInstance<Folder>()
        assertEquals(listOf("TM", "Section", "Section"), folders.map { it.name })
        val partial = tree.visible(setOf(0, 1, 2))
        assertEquals(listOf(0, 1, 2, 3, 1), partial.map { it.depth })
        assertSame(first, (partial[3] as Document).manual)
        assertEquals(listOf(second), tree.visible(setOf(0, 2, 4)).filterIsInstance<Document>().map { it.manual })
    }

    @Test fun searchFindsCollapsedManualsByWpPathOrFullTitleAndRespectsRevisions() {
        val tree = read(second, first)
        assertSame(first, tree.search(" wp 0001 ").single().manual)
        assertSame(second, tree.search("WP0002").single().manual)
        assertEquals("Description/Data", tree.search("description/").single().title)
        assertSame(second, tree.search("b.pdf").single().manual)
        assertEquals(listOf(second, first), tree.search("Data").map { it.manual })
        val renamed = first.copy(title = "Revised title")
        assertEquals(renamed.title, read(renamed).search("WP 0001").single().title)
        assertTrue(read(renamed).search("Description/Data").isEmpty())
    }

    @Test fun missingManualsPruneBranchesAndUnmappedReleasesRemainReachable() {
        val tree = read(second, extra)
        val rows = tree.visible(setOf(0, 4, -1))
        assertEquals(listOf("TM", "Section", "Other"), rows.filterIsInstance<Folder>().map { it.name })
        assertEquals(listOf(second, extra), rows.filterIsInstance<Document>().map { it.manual })
        assertTrue(tree.search("WP 0001").isEmpty())
        assertSame(extra, (read(extra).visible(emptySet()).single() as Document).manual)
        assertTrue(read().visible(emptySet()).isEmpty())
    }

    @Test fun bundledTreeListsEveryCatalogDocumentExactlyOnceInSourceOrder() {
        val assets = File("src/main/assets")
        val catalog = ManualCatalogStore.parseManifest(
            File(assets, "iads/iads_manuals_manifest.json").readBytes(), Pkg.IADS
        ).manuals
        val file = File(assets, IadsManualTree.ASSET)
        val tree = file.bufferedReader().use { IadsManualTree.read(it, catalog, "Other") }
        val root = tree.visible(emptySet()).single() as Folder
        assertEquals(catalog.size, root.count)
        val all = tree.visible(file.useLines { (0 until it.count()).toSet() })
        assertEquals(383, all.filterIsInstance<Folder>().size)
        val docs = all.filterIsInstance<Document>()
        assertEquals(catalog.map { it.remotePath }, docs.map { it.manual.remotePath })
        assertEquals(catalog.size, docs.mapNotNull { it.wp }.distinct().size)
        assertEquals("0001", docs.first().wp)
        assertEquals("4610", docs.last().wp)
    }
}
