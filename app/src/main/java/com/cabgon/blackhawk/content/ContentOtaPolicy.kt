package com.cabgon.blackhawk.content

import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.cabgon.blackhawk.util.StorageOtaPolicy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.File
import java.security.MessageDigest

/** Shared validation for AI indexes and content OTA artifacts. */
object ContentOtaPolicy {
    /** Existing publisher paths for AI index artifacts. */
    val AI_INDEX_PREFIXES = listOf("ai/stable/indexes/")
    /** Existing publisher path for Generalidades artifacts. */
    const val GENERALITIES_PREFIX = "content/stable/generalities/"
    /** Existing publisher path for Frecuencias artifacts. */
    const val FREQUENCIES_PREFIX = "content/stable/frequencies/"

    private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")

    data class ArtifactMetadata(
        val version: Long?,
        val storagePath: String?,
        val bytes: Long?,
        val sha256: String?
    )

    data class ValidArtifact(
        val version: Long,
        val storagePath: String,
        val bytes: Long?,
        val sha256: String?
    )

    /** Version and path are required. Verify integrity fields independently when supplied. */
    fun validate(metadata: ArtifactMetadata, approvedPrefixes: Collection<String>): ValidArtifact? {
        val version = metadata.version?.takeIf { it > 0L } ?: return null
        val bytes = metadata.bytes
        val sha256 = metadata.sha256?.trim()?.lowercase()
        if ((bytes != null && bytes <= 0L) || (sha256 != null && !SHA256_PATTERN.matches(sha256))) {
            return null
        }
        val path = metadata.storagePath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!isValidStoragePath(path, approvedPrefixes)) return null
        return ValidArtifact(version, path, bytes, sha256)
    }

    fun isValidStoragePath(path: String, approvedPrefixes: Collection<String>): Boolean {
        return approvedPrefixes.any { prefix ->
            runCatching { StorageOtaPolicy.validateStoragePath(path, prefix) }.isSuccess
        }
    }

    /** A remote version may only advance or equal the local version. */
    fun isDowngrade(localVersion: Long, remoteVersion: Long): Boolean = remoteVersion < localVersion

    /** A current copy must exist and match any published integrity fields. */
    fun isCurrent(
        file: File,
        localVersion: Long,
        remoteVersion: Long,
        expectedBytes: Long?,
        expectedSha256: String?
    ): Boolean {
        return localVersion == remoteVersion && isVerifiedDownload(file, expectedBytes, expectedSha256)
    }

    /** Pure pre-commit check used to keep a failed download away from the final file. */
    fun isVerifiedDownload(file: File, expectedBytes: Long?, expectedSha256: String?): Boolean {
        if (!file.isFile) return false
        val length = file.length()
        if (length <= 0L || (expectedBytes != null && length != expectedBytes)) return false
        if (expectedSha256 == null) return true
        return runCatching { sha256(file).equals(expectedSha256, ignoreCase = true) }.getOrDefault(false)
    }

    internal suspend fun downloadAndCommit(
        destination: File,
        expectedBytes: Long?,
        expectedSha256: String?,
        download: suspend (File) -> Unit,
        journal: DownloadedFileCommit.ReplacementJournal? = null,
        onCommitted: () -> Unit
    ) {
        val part = File.createTempFile(destination.name + ".", ".part", destination.parentFile)
        try {
            download(part)
            if (!isVerifiedDownload(part, expectedBytes, expectedSha256)) {
                throw IOException("El archivo descargado no coincide con el tamaño o SHA-256 esperado")
            }
            currentCoroutineContext().ensureActive()
            DownloadedFileCommit.commit(part, destination, journal, onCommitted)
        } finally {
            part.delete()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
