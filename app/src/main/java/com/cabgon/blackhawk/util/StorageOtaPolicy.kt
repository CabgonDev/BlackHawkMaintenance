package com.cabgon.blackhawk.util

/**
 * Validates the metadata used to resolve OTA objects in Firebase Storage.
 *
 * APK metadata is read from the stable channel document. Only the Storage path
 * is part of the client contract. A URL field, when present remotely, is
 * intentionally ignored.
 */
object StorageOtaPolicy {

    const val STABLE_APK_PREFIX = "ai/stable/apk/"

    private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")

    data class ApkMetadata(
        val versionCode: Long?,
        val storagePath: String?,
        val sha256: String?,
        val bytes: Long?
    )

    fun readApkMetadata(config: Map<*, *>): ApkMetadata = ApkMetadata(
        versionCode = positiveInteger(config["appApkVersionCode"]),
        storagePath = (config["appApkPath"] as? String)?.trim()?.ifBlank { null },
        sha256 = (config["appApkSha256"] as? String)?.trim()?.ifBlank { null },
        bytes = positiveInteger(config["appApkBytes"])
    )

    fun positiveInteger(value: Any?): Long? = when (value) {
        is Long -> value
        is Int -> value.toLong()
        else -> null
    }?.takeIf { it > 0L }

    fun validateApkMetadata(metadata: ApkMetadata): ApkMetadata {
        val versionCode = requireNotNull(metadata.versionCode) {
            "appApkVersionCode is required"
        }
        require(versionCode > 0L) { "appApkVersionCode must be positive" }

        val storagePath = requireNotNull(metadata.storagePath) {
            "appApkPath is required"
        }
        validateStoragePath(storagePath)

        val sha256 = requireNotNull(metadata.sha256) {
            "appApkSha256 is required"
        }
        require(SHA256_PATTERN.matches(sha256)) {
            "appApkSha256 must be a 64-character hexadecimal SHA-256"
        }

        val bytes = requireNotNull(metadata.bytes) {
            "appApkBytes is required"
        }
        require(bytes > 0L) { "appApkBytes must be positive" }

        return metadata.copy(
            versionCode = versionCode,
            storagePath = storagePath,
            sha256 = sha256.lowercase(),
            bytes = bytes
        )
    }

    fun validateStoragePath(path: String, approvedPrefix: String = STABLE_APK_PREFIX): String {
        require(approvedPrefix.isNotEmpty() && approvedPrefix.endsWith('/')) {
            "The approved Storage prefix must end with /"
        }
        require(path.startsWith(approvedPrefix)) {
            "Storage path is outside the approved prefix"
        }
        require(path == path.trim() && path.none { it in "\\%?#:" || it.isISOControl() }) {
            "Storage path contains an invalid character"
        }

        val segments = path.split('/')
        require(segments.none { it.isEmpty() }) { "Storage path contains an empty segment" }
        require(segments.none { it == "." || it == ".." }) {
            "Storage path contains a traversal segment"
        }
        require(path.length > approvedPrefix.length) {
            "Storage path must identify an object"
        }
        return path
    }
}
