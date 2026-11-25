package com.cabgon.blackhawk.manuals

import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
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
}
