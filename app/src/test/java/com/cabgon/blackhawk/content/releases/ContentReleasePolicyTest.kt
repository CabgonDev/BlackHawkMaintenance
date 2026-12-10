package com.cabgon.blackhawk.content.releases

import com.cabgon.blackhawk.data.PackageManager.Pkg
import org.junit.Assert.*
import org.junit.Test

class ContentReleasePolicyTest {
    private val hash = "a".repeat(64)
    private fun pointer() = ReleasePointer(20, "content/releases/sikorsky/20/release.json", 500, hash)
    private fun pointerFor(bytes: ByteArray) = pointer().copy(bytes = bytes.size.toLong(), sha256 = ContentReleasePolicy.sha256(bytes))
    private fun manifest(
        pkg: String = "SIKORSKY", version: Long = 20, schema: Int = 1, minApp: Long = 5101,
        queryPath: String = "content/releases/sikorsky/20/query.db"
    ) = """{"schemaVersion":$schema,"package":"$pkg","version":$version,"minAppVersionCode":$minApp,
        "catalog":{"storagePath":"content/releases/sikorsky/20/catalog.json","bytes":30,"sha256":"$hash"},
        "queryIndex":{"storagePath":"$queryPath","bytes":30,"sha256":"$hash"},
        "partsIndex":{"storagePath":"content/releases/sikorsky/20/parts.db","bytes":30,"sha256":"$hash"}}""".toByteArray()

    @Test fun supportedReleaseKeepsAllArtifactsUnderOneVersion() {
        val bytes = manifest()
        val release = ContentReleasePolicy.parseManifest(bytes, pointerFor(bytes), Pkg.SIKORSKY, 5101)
        assertEquals(20L, release.version)
        assertEquals("content/releases/sikorsky/20/parts.db", release.partsIndex.storagePath)
    }

    @Test fun incompatibleOrMixedReleaseIsRejected() {
        for (bytes in listOf(manifest(pkg="IADS"), manifest(version=21), manifest(schema=2),
            manifest(minApp=5102), manifest(queryPath="content/releases/iads/20/query.db"),
            manifest(queryPath="content/releases/sikorsky/19/query.db"))) {
            assertThrows(IllegalArgumentException::class.java) {
                ContentReleasePolicy.parseManifest(bytes, pointerFor(bytes), Pkg.SIKORSKY, 5101)
            }
        }
    }

    @Test fun pointerRejectsMissingIntegrityAndInvalidVersionOrPath() {
        val valid = mapOf("version" to 20L,"storagePath" to pointer().storagePath,"bytes" to 500L,"sha256" to hash,"downloadBytes" to 500L)
        assertEquals(pointer(), ContentReleasePolicy.parsePointer(valid, Pkg.SIKORSKY))
        for (bad in listOf(valid - "sha256", valid + ("version" to 0L), valid + ("bytes" to -1L),
            valid + ("sha256" to "broken"), valid - "downloadBytes", valid + ("storagePath" to "content/releases/sikorsky/../bad"),
            valid + ("storagePath" to "content/releases/iads/20/release.json"))) {
            assertThrows(IllegalArgumentException::class.java) { ContentReleasePolicy.parsePointer(bad, Pkg.SIKORSKY) }
        }
    }

    @Test fun catalogRequiresImmutablePdfObjectsAndPageCounts() {
        val manifest = manifest()
        val release = ContentReleasePolicy.parseManifest(manifest, pointerFor(manifest), Pkg.SIKORSKY, 5101)
        val entry = """{"remotePath":"sikorsky/manuals/New.pdf","title":"New title","bytes":10,
            "sha256":"$hash","pages":2,"storagePath":"sikorsky/manuals/objects/$hash.pdf",
            "localRelativePath":"sikorsky/objects/$hash.pdf"}"""
        val bytes = """{"version":20,"package":"SIKORSKY","manuals":[$entry]}""".toByteArray()
        val catalog = ContentReleasePolicy.parseCatalog(bytes, release, Pkg.SIKORSKY)
        assertEquals("sikorsky/manuals/New.pdf", catalog.manuals.single().remotePath)
        assertEquals(2, catalog.manuals.single().pages)
        for (bad in listOf(String(bytes).replace("\"pages\":2", "\"pages\":0"),
            String(bytes).replace("sikorsky/manuals/objects/", "sikorsky/manuals/mutable/"),
            String(bytes).replace("sikorsky/objects/", "other/"),
            String(bytes).replace("\"version\":20", "\"version\":19"))) {
            assertThrows(IllegalArgumentException::class.java) {
                ContentReleasePolicy.parseCatalog(bad.toByteArray(), release, Pkg.SIKORSKY)
            }
        }
    }
}
