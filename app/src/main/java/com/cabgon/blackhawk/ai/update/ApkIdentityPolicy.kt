package com.cabgon.blackhawk.ai.update

import java.io.File
import kotlinx.coroutines.CancellationException

/** Pure comparison for an APK archive identity before opening the installer. */
object ApkIdentityPolicy {
    fun matchesPayload(file: File, bytes: Long?, sha256: String?, digest: (File) -> String): Boolean {
        return bytes != null && bytes > 0L && sha256 != null && file.isFile &&
            file.length() == bytes && digest(file).equals(sha256, ignoreCase = true)
    }

    fun tryLaunchInstaller(launch: () -> Unit): Result<Unit> = try {
        launch()
        Result.success(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }


    fun isCompatible(
        expectedPackage: String,
        expectedVersion: Long,
        expectedCerts: Set<String>,
        archivePackage: String?,
        archiveVersion: Long?,
        archiveCerts: Set<String>
    ): Boolean {
        return archivePackage == expectedPackage &&
            archiveVersion == expectedVersion &&
            expectedCerts.intersect(archiveCerts).isNotEmpty()
    }
}
