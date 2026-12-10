package com.cabgon.blackhawk.manuals

import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.squareup.moshi.Moshi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Detect loss or aliasing of a release PDF's immutable source while retaining its logical identity. */
class ReleaseManualMetadataTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun immutableObjectAndPageCountSurviveCatalogPersistence() {
        val catalog = ManualCatalogStore.parseManifest(manifest().toByteArray(), Pkg.SIKORSKY)
        val manual = catalog.manuals.first { it.remotePath == "sikorsky/manuals/Extra.pdf" }
        assertEquals("sikorsky/manuals/Extra.pdf", manual.remotePath)
        assertEquals("new-manual", manual.id)
        assertEquals("sikorsky/objects/$HASH.pdf", manual.localRelativePath)

        val persisted = java.io.File(folder.root, "catalog.json")
        ManualCatalogStore.saveCatalog(persisted, Pkg.SIKORSKY, catalog)
        val json = requireNotNull(Moshi.Builder().build().adapter(Map::class.java).fromJson(persisted.readText()))
        val entry = (json["manuals"] as List<*>).map { it as Map<*, *> }
            .first { it["remotePath"] == "sikorsky/manuals/Extra.pdf" }
        assertEquals("sikorsky/manuals/objects/$HASH.pdf", entry["storagePath"])
        assertEquals(2.0, entry["pages"])
        val reloaded = requireNotNull(ManualCatalogStore.readCatalog(persisted, Pkg.SIKORSKY))
        val restoredManual = reloaded.manuals.first { it.remotePath == manual.remotePath }
        assertEquals("sikorsky/manuals/objects/$HASH.pdf", restoredManual.storagePath)
        assertEquals(2, restoredManual.pages)
    }

    @Test fun objectSourceCannotUseAnotherPackageOrEscapeTheManualPrefix() {
        listOf(
            "iads/manuals/objects/$HASH.pdf",
            "sikorsky/manuals/../outside.pdf",
            "content/other.pdf",
            "",
        ).forEach { path ->
            assertThrows("Invalid object source must be rejected: $path", IllegalArgumentException::class.java) {
                ManualCatalogStore.parseManifest(manifest(storagePath = path).toByteArray(), Pkg.SIKORSKY)
            }
        }
    }

    @Test fun physicalPageCountMustBePositiveWhenPublished() {
        listOf(0, -1).forEach { count ->
            assertThrows(IllegalArgumentException::class.java) {
                ManualCatalogStore.parseManifest(manifest(pages = count).toByteArray(), Pkg.SIKORSKY)
            }
        }
    }

    @Test fun resolvedTitleMapUsesLogicalRouteForIadsAndSikorskyCatalogs() {
        val sikorsky = ManualCatalogStore.parseManifest(manifest().toByteArray(), Pkg.SIKORSKY)
        assertEquals("New technical manual",
            ManualCatalogStore.manualTitleMap(sikorsky)["sikorsky/manuals/Extra.pdf"])
    }

    private fun manifest(
        storagePath: String = "sikorsky/manuals/objects/$HASH.pdf",
        pages: Int = 2,
    ) = """{
        "version":22,"package":"SIKORSKY","manuals":[{
            "remotePath":"sikorsky/manuals/Extra.pdf","id":"new-manual","title":"New technical manual",
            "storagePath":"$storagePath","localRelativePath":"sikorsky/objects/$HASH.pdf",
            "bytes":3,"sha256":"$HASH","pages":$pages
        }]
    }"""

    private companion object {
        const val HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }
}
