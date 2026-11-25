package com.cabgon.blackhawk.ai.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.CancellationException

class ApkIdentityPolicyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun pendingApkRequiresExactSizeAndHashOnEveryAttempt() {
        val file = folder.newFile().apply { writeText("APK") }
        assertTrue(ApkIdentityPolicy.matchesPayload(file, 3L, "digest") { "digest" })
        assertFalse(ApkIdentityPolicy.matchesPayload(file, 3L, "digest") { "different" })
        file.writeText("AP")
        assertFalse(ApkIdentityPolicy.matchesPayload(file, 3L, "digest") { "digest" })
    }

    @Test fun reportsInstallerErrorAndPropagatesCancellation() {
        val error = IllegalStateException("installer unavailable")
        assertSame(error, ApkIdentityPolicy.tryLaunchInstaller { throw error }.exceptionOrNull())
        assertThrows(CancellationException::class.java) {
            ApkIdentityPolicy.tryLaunchInstaller { throw CancellationException() }
        }
    }

    @Test fun truncatedArchiveDoesNotMatch() {
        assertFalse(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = "com.cabgon.blackhawk",
                expectedVersion = 540L,
                expectedCerts = setOf("release"),
                archivePackage = null,
                archiveVersion = null,
                archiveCerts = emptySet()
            )
        )
    }

    @Test fun packageVersionAndCertificateMustMatch() {
        assertFalse(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = "com.cabgon.blackhawk",
                expectedVersion = 540L,
                expectedCerts = setOf("release"),
                archivePackage = "com.example.other",
                archiveVersion = 540L,
                archiveCerts = setOf("release")
            )
        )
        assertFalse(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = "com.cabgon.blackhawk",
                expectedVersion = 540L,
                expectedCerts = setOf("release"),
                archivePackage = "com.cabgon.blackhawk",
                archiveVersion = 539L,
                archiveCerts = setOf("release")
            )
        )
        assertFalse(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = "com.cabgon.blackhawk",
                expectedVersion = 540L,
                expectedCerts = setOf("release"),
                archivePackage = "com.cabgon.blackhawk",
                archiveVersion = 540L,
                archiveCerts = setOf("different")
            )
        )
    }

    @Test fun matchingCertificateLineageIsAccepted() {
        assertTrue(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = "com.cabgon.blackhawk",
                expectedVersion = 540L,
                expectedCerts = setOf("release"),
                archivePackage = "com.cabgon.blackhawk",
                archiveVersion = 540L,
                archiveCerts = setOf("old", "release")
            )
        )
    }
}
