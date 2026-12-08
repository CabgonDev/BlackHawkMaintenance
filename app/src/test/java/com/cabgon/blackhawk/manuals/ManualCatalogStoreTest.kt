package com.cabgon.blackhawk.manuals

import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.util.ManualCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ManualCatalogStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun manifestMustBeVersionedAndStayInItsPackage() {
        for (path in listOf("iads/manuals/../x.pdf", "sikorsky/manuals/x.pdf", "iads/manuals//x.pdf")) {
            assertThrows(IllegalArgumentException::class.java) {
                ManualCatalogStore.parseManifest(
                    """{"version":2,"manuals":[{"path":"$path"}]}""".toByteArray(),
                    Pkg.IADS
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManualCatalogStore.parseManifest("""{"manuals":[]}""".toByteArray(), Pkg.IADS)
        }
    }

    @Test fun savedCatalogPreservesIntegrityAndRejectsRollback() {
        val destination = File(folder.root, "catalog.json")
        val hash = "a".repeat(64)
        val catalog = ManualCatalogStore.parseManifest(
            """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf","bytes":10,"sha256":"$hash"}]}"""
                .toByteArray(),
            Pkg.IADS
        )
        ManualCatalogStore.saveCatalog(destination, Pkg.IADS, catalog)
        val older = catalog.copy(version = 1)
        assertThrows(IllegalArgumentException::class.java) {
            ManualCatalogStore.saveCatalog(destination, Pkg.IADS, older)
        }
        val recovered = File(destination.path + ".bak")
        assertFalse(recovered.exists())
        check(destination.renameTo(recovered))
        assertEquals(catalog, ManualCatalogStore.readCatalog(destination, Pkg.IADS))
        assertEquals(hash, catalog.manuals.single().sha256)
    }

    @Test fun manifestEntryAcceptsEachOptionalIntegrityFieldIndependently() {
        val legacy = """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf"}]}"""
        val legacyEntry = ManualCatalogStore.parseManifest(legacy.toByteArray(), Pkg.IADS).manuals.single()
        assertNull(legacyEntry.bytes)
        assertNull(legacyEntry.sha256)

        val sizeOnly = """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf","bytes":3}]}"""
        val sizedEntry = ManualCatalogStore.parseManifest(sizeOnly.toByteArray(), Pkg.IADS).manuals.single()
        assertEquals(3L, sizedEntry.bytes)
        assertNull(sizedEntry.sha256)

        val hash = "a".repeat(64)
        val hashOnly = """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf","sha256":"$hash"}]}"""
        val hashedEntry = ManualCatalogStore.parseManifest(hashOnly.toByteArray(), Pkg.IADS).manuals.single()
        assertNull(hashedEntry.bytes)
        assertEquals(hash, hashedEntry.sha256)

        for (integrity in listOf(""""bytes":0""", """"sha256":"invalid"""")) {
            val invalid = """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf",$integrity}]}"""
            assertThrows(IllegalArgumentException::class.java) {
                ManualCatalogStore.parseManifest(invalid.toByteArray(), Pkg.IADS)
            }
        }
    }

    @Test fun explicitJsonNullHashStaysAbsent() {
        val catalog = ManualCatalogStore.parseManifest(
            """{"version":2,"manuals":[{"path":"iads/manuals/A.pdf","sha256":null}]}""".toByteArray(),
            Pkg.IADS
        )
        assertNull(catalog.manuals.single().sha256)
    }

    @Test fun bundledIadsCatalogReplacesLegacyChapters() {
        val bundled = ManualCatalogStore.ManifestCatalog(20, listOf(
            ManualMeta("WP 0001", "iads/manuals/G00001.pdf"),
            ManualMeta("WP 0002", "iads/manuals/G00002.pdf")
        ))
        val legacy = ManualCatalogStore.ManifestCatalog(19, listOf(
            ManualMeta("Old chapter", "iads/manuals/Capitulo 1.pdf")
        ))

        val resolved = requireNotNull(ManualCatalogStore.mergeCatalogs(Pkg.IADS, bundled, legacy))

        assertEquals(20L, resolved.version)
        assertEquals(listOf("iads/manuals/G00001.pdf", "iads/manuals/G00002.pdf"), resolved.manuals.map { it.remotePath })
    }

    @Test fun newerOtaOverridesMatchingWpWithoutLosingBundledPackages() {
        val bundled = ManualCatalogStore.ManifestCatalog(20, listOf(
            ManualMeta("WP 0001", "iads/manuals/G00001.pdf", bytes = 3, sha256 = "a".repeat(64)),
            ManualMeta("WP 0002", "iads/manuals/G00002.pdf", bytes = 4, sha256 = "b".repeat(64))
        ))
        val override = ManualMeta("Revised WP", "iads/manuals/G00001.pdf", bytes = 5, sha256 = "c".repeat(64))

        val resolved = requireNotNull(ManualCatalogStore.mergeCatalogs(
            Pkg.IADS, bundled, ManualCatalogStore.ManifestCatalog(21, listOf(override))
        ))

        assertEquals(21L, resolved.version)
        assertEquals(listOf("Revised WP", "WP 0002"), resolved.manuals.map { it.title })
        assertEquals(5L, resolved.manuals.first().bytes)
        assertEquals("c".repeat(64), resolved.manuals.first().sha256)
    }

    @Test fun absentOtaKeepsTheBundledCatalog() {
        val bundled = ManualCatalogStore.ManifestCatalog(20, listOf(ManualMeta("WP", "iads/manuals/A.pdf")))
        assertEquals(bundled, ManualCatalogStore.mergeCatalogs(Pkg.IADS, bundled, null))
    }

    @Test fun sikorskyStillCombinesInstalledOtaWithStaticChapters() {
        val ota = ManualCatalogStore.ManifestCatalog(8, listOf(ManualMeta("OTA", "sikorsky/manuals/Extra.pdf")))
        val resolved = requireNotNull(ManualCatalogStore.mergeCatalogs(Pkg.SIKORSKY, null, ota))
        assertEquals(8L, resolved.version)
        assertEquals("OTA", resolved.manuals.first().title)
        assertEquals(30, resolved.manuals.size)
        assertNull(ManualCatalogStore.mergeCatalogs(Pkg.SIKORSKY, null, null))
    }

    @Test fun iadsUsesDedicatedManifestEndpointAndLargerBound() {
        assertEquals("iads/manuals/workpackages_manifest.json", ManualCatalogStore.remoteManifestPath(Pkg.IADS))
        assertEquals("sikorsky/manuals/manifest.json", ManualCatalogStore.remoteManifestPath(Pkg.SIKORSKY))
        assertEquals(4L * 1024 * 1024, ManualCatalogStore.maxManifestBytes(Pkg.IADS))
        assertEquals(50_000L, ManualCatalogStore.maxManifestBytes(Pkg.SIKORSKY))
    }

    @Test fun otaCannotAliasAnotherBundledWpCacheFile() {
        val bundled = ManualCatalogStore.ManifestCatalog(20, listOf(ManualMeta("WP", "iads/manuals/A.pdf")))
        val ota = ManualCatalogStore.ManifestCatalog(21, listOf(ManualMeta(
            "Other WP", "iads/manuals/B.pdf", localRelativePath = "iads/manuals/A.pdf"
        )))
        assertThrows(IllegalArgumentException::class.java) {
            ManualCatalogStore.mergeCatalogs(Pkg.IADS, bundled, ota)
        }
    }

    @Test fun downloadWithoutPublishedIntegrityMustStillBeNonEmpty() {
        val destination = folder.newFile("manual.pdf").apply { writeText("previous") }
        val integrity = ManualCache.integrityFrom(null, null)
        assertThrows(IOException::class.java) {
            runBlocking { ManualCache.downloadVerified(destination, integrity) {} }
        }
        assertEquals("previous", destination.readText())

        runBlocking { ManualCache.downloadVerified(destination, integrity) { it.writeText("downloaded") } }
        assertEquals("downloaded", destination.readText())
        assertEquals("previous", File(destination.path + ".bak").readText())
    }

    @Test fun rejectedOrCancelledDownloadRetainsPreviousCache() {
        val destination = folder.newFile("manual.pdf").apply { writeText("previous") }
        val expected = ManualCache.Integrity(
            3L,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        )
        for (content in listOf("ab", "xyz")) {
            assertThrows(IOException::class.java) {
                runBlocking { ManualCache.downloadVerified(destination, expected) { it.writeText(content) } }
            }
            assertEquals("previous", destination.readText())
        }
        assertThrows(CancellationException::class.java) {
            runBlocking {
                ManualCache.downloadVerified(destination, expected) {
                    it.writeText("abc")
                    throw CancellationException("cancelled")
                }
            }
        }
        assertEquals("previous", destination.readText())
        assertEquals(listOf("manual.pdf"), folder.root.list()?.toList())
        runBlocking { ManualCache.downloadVerified(destination, expected) { it.writeText("abc") } }
        assertEquals("abc", destination.readText())
        assertEquals("previous", File(destination.path + ".bak").readText())
    }

    @Test fun interruptedCatalogUpdateRecoversPdfMatchingInstalledCatalog() {
        val destination = folder.newFile("manual.pdf").apply { writeText("new-revision") }
        File(destination.path + ".bak").writeText("abc")
        val installed = ManualCache.integrityFrom(
            3L, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        )

        assertEquals(destination, ManualCache.recoverVerifiedFile(destination, installed))
        assertEquals("abc", destination.readText())
        assertEquals("abc", File(destination.path + ".bak").readText())
    }
}
