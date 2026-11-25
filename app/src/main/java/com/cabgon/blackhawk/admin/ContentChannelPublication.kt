package com.cabgon.blackhawk.admin

import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.util.StorageOtaPolicy
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.tasks.await

internal fun nextPublicationVersion(current: Any?, minimum: Long = 0L): Long {
    val version = if (current == null) 0L else requireNotNull(StorageOtaPolicy.positiveInteger(current))
    return Math.addExact(maxOf(version, minimum), 1L)
}

/** The release content is historical, while the channel's publication version always advances. */
internal suspend fun restoreContentRelease(
    channel: DocumentReference,
    field: String,
    prefix: String,
    metadata: ContentOtaPolicy.ArtifactMetadata,
    audit: DocumentReference,
    auditFields: Map<String, Any>
): Long {
    val release = requireNotNull(ContentOtaPolicy.validate(metadata, listOf(prefix)))
    return channel.firestore.runTransaction { tx ->
        val current = tx.get(channel).get("$field.version")
        val next = nextPublicationVersion(current, release.version)
        tx.update(channel, mapOf(
            "$field.version" to next,
            "$field.storagePath" to release.storagePath,
            "$field.bytes" to (release.bytes ?: FieldValue.delete()),
            "$field.sha256" to (release.sha256 ?: FieldValue.delete())
        ))
        tx.set(audit, auditFields + mapOf("version" to next, "sourceVersion" to release.version))
        next
    }.await()
}
