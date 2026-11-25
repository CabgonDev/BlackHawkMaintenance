package com.cabgon.blackhawk.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class StorageOtaPolicyTest {

    @Test
    fun acceptsStableApkMetadataWithRequiredFields() {
        val metadata = StorageOtaPolicy.readApkMetadata(
            mapOf(
                "appApkVersionCode" to 540L,
                "appApkPath" to "ai/stable/apk/app-540.apk",
                "appApkSha256" to "A".repeat(64),
                "appApkBytes" to 1234L,
                "appApkUrl" to "https://example.invalid/app-540.apk"
            )
        )

        val validated = StorageOtaPolicy.validateApkMetadata(metadata)

        assertEquals(540L, validated.versionCode)
        assertEquals("ai/stable/apk/app-540.apk", validated.storagePath)
        assertEquals("a".repeat(64), validated.sha256)
        assertEquals(1234L, validated.bytes)
    }

    @Test
    fun appApkUrlAloneCannotProvideAnExternalDownload() {
        val metadata = StorageOtaPolicy.readApkMetadata(
            mapOf("appApkUrl" to "https://example.invalid/app.apk")
        )

        assertNull(metadata.versionCode)
        assertNull(metadata.storagePath)
        assertThrows(IllegalArgumentException::class.java) {
            StorageOtaPolicy.validateApkMetadata(metadata)
        }
    }

    @Test
    fun rejectsMissingOrInvalidMetadata() {
        val valid = StorageOtaPolicy.ApkMetadata(
            versionCode = 540L,
            storagePath = "ai/stable/apk/app-540.apk",
            sha256 = "a".repeat(64),
            bytes = 1234L
        )

        listOf(
            valid.copy(versionCode = null),
            valid.copy(storagePath = null),
            valid.copy(sha256 = null),
            valid.copy(bytes = null),
            valid.copy(versionCode = 0L),
            valid.copy(bytes = 0L),
            valid.copy(sha256 = "z".repeat(64)),
            valid.copy(sha256 = "a".repeat(63))
        ).forEach { metadata ->
            assertThrows(IllegalArgumentException::class.java) {
                StorageOtaPolicy.validateApkMetadata(metadata)
            }
        }
    }

    @Test
    fun rejectsTraversalBackslashesEmptySegmentsAndUnapprovedPrefixes() {
        val invalidPaths = listOf(
            "ai/stable/apk/../app.apk",
            "ai/stable/apk/folder/../../app.apk",
            "ai\\stable\\apk\\app.apk",
            "ai/stable/apk//app.apk",
            "ai/stable/apk/",
            "other/stable/apk/app.apk",
            "ai/stable/apk-archive/app.apk"
        )

        invalidPaths.forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                StorageOtaPolicy.validateStoragePath(path)
            }
        }
    }
}
