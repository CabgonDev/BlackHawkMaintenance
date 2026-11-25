package com.cabgon.blackhawk.content

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContentOtaPolicyTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val payload = "verified OTA payload".toByteArray()
    private val hash = java.security.MessageDigest.getInstance("SHA-256")
        .digest(payload).joinToString("") { "%02x".format(it) }

    @Test
    fun acceptsCompleteMetadataOnlyUnderApprovedPrefixes() {
        val artifact = ContentOtaPolicy.validate(
            ContentOtaPolicy.ArtifactMetadata(7L, "content/stable/generalities/generalities.json", payload.size.toLong(), hash),
            listOf(ContentOtaPolicy.GENERALITIES_PREFIX)
        )

        assertNotNull(artifact)
        assertTrue(ContentOtaPolicy.validate(
            ContentOtaPolicy.ArtifactMetadata(null, "content/stable/generalities/generalities.json", payload.size.toLong(), hash),
            listOf(ContentOtaPolicy.GENERALITIES_PREFIX)
        ) == null)
    }

    @Test
    fun rejectsInvalidPathsAndMalformedIntegrityMetadata() {
        val invalidPaths = listOf(
            "other/stable/generalities/file.json",
            "content/stable/generalities/../frequencies/file.json",
            "content\\stable\\generalities\\file.json",
            "content/stable/generalities//file.json"
        )
        invalidPaths.forEach { path ->
            assertFalse(ContentOtaPolicy.isValidStoragePath(path, listOf(ContentOtaPolicy.GENERALITIES_PREFIX)))
        }

        val malformed = ContentOtaPolicy.ArtifactMetadata(7L, "content/stable/generalities/file.json", 0L, "invalid")
        assertTrue(ContentOtaPolicy.validate(malformed, listOf(ContentOtaPolicy.GENERALITIES_PREFIX)) == null)
    }

    @Test
    fun acceptsLegacyContentAndCommitsWithoutSizeOrHash() = runBlocking {
        val metadata = ContentOtaPolicy.ArtifactMetadata(7L, "content/stable/generalities/file.json", null, null)
        val artifact = requireNotNull(ContentOtaPolicy.validate(metadata, listOf(ContentOtaPolicy.GENERALITIES_PREFIX)))
        val destination = folder.newFile("legacy.json").apply { writeText("previous") }
        ContentOtaPolicy.downloadAndCommit(destination, artifact.bytes, artifact.sha256,
            download = { it.writeBytes(payload) }, onCommitted = {})
        assertTrue(destination.readBytes().contentEquals(payload))
        assertTrue(ContentOtaPolicy.isVerifiedDownload(destination, null, hash))
        assertTrue(ContentOtaPolicy.isVerifiedDownload(destination, payload.size.toLong(), null))
        assertFalse(ContentOtaPolicy.isVerifiedDownload(destination, 1L, null))
        assertFalse(ContentOtaPolicy.isVerifiedDownload(destination, null, "0".repeat(64)))
        assertFalse(ContentOtaPolicy.isVerifiedDownload(folder.newFile("empty.json"), null, null))
    }

    @Test
    fun requiresExactSizeAndHashAndRejectsDowngrades() {
        val file = folder.newFile("generalities.json")
        file.writeBytes(payload)
        assertTrue(ContentOtaPolicy.isCurrent(file, 7L, 7L, payload.size.toLong(), hash))

        file.writeBytes(payload.copyOf(payload.size - 1))
        assertFalse(ContentOtaPolicy.isCurrent(file, 7L, 7L, payload.size.toLong(), hash))
        assertFalse(ContentOtaPolicy.isCurrent(file, 7L, 7L, payload.size.toLong() - 1, hash))
        assertTrue(ContentOtaPolicy.isDowngrade(7L, 6L))
        assertFalse(ContentOtaPolicy.isDowngrade(7L, 7L))
    }

    @Test
    fun allowsOnlyPublishedAiIndexPrefix() {
        assertFalse(ContentOtaPolicy.isValidStoragePath("ai/stable/index/iads.db", ContentOtaPolicy.AI_INDEX_PREFIXES))
        assertTrue(ContentOtaPolicy.isValidStoragePath("ai/stable/indexes/sikorsky.db", ContentOtaPolicy.AI_INDEX_PREFIXES))
        assertFalse(ContentOtaPolicy.isValidStoragePath("ai/stable/apk/app.apk", ContentOtaPolicy.AI_INDEX_PREFIXES))
    }

    @Test
    fun interruptedDownloadCleansPartAndKeepsInstalledVersion() {
        verifyFailureLeavesInstalledVersion { part ->
            part.writeBytes(payload.copyOf(3))
            throw IOException("Network disconnected")
        }
    }

    @Test
    fun verificationFailureCleansPartAndKeepsInstalledVersion() {
        verifyFailureLeavesInstalledVersion { part -> part.writeBytes(ByteArray(payload.size)) }
    }

    @Test
    fun commitFailureCleansPartAndKeepsInstalledVersion() {
        val backup = folder.newFolder("content.json.bak")
        File(backup, "occupied").writeText("Prevent backup replacement")
        verifyFailureLeavesInstalledVersion { part -> part.writeBytes(payload) }
    }

    private fun verifyFailureLeavesInstalledVersion(download: (File) -> Unit) {
        val destination = folder.newFile("content.json").apply { writeText("previous") }
        var savedVersion = 7
        assertThrows(IOException::class.java) {
            runBlocking {
                ContentOtaPolicy.downloadAndCommit(destination, payload.size.toLong(), hash,
                    download = { part -> download(part) },
                    onCommitted = { savedVersion = 8 })
            }
        }

        assertEquals("previous", destination.readText())
        assertEquals(7, savedVersion)
        assertTrue(folder.root.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun successfulCommitUpdatesPreferencesAfterReplacement() = runBlocking {
        val destination = folder.newFile("content.json").apply { writeText("previous") }
        var savedVersion = 7
        ContentOtaPolicy.downloadAndCommit(destination, payload.size.toLong(), hash,
            download = { part -> part.writeBytes(payload) },
            onCommitted = {
                assertTrue(destination.readBytes().contentEquals(payload))
                savedVersion = 8
            })
        assertEquals(8, savedVersion)
    }
}
