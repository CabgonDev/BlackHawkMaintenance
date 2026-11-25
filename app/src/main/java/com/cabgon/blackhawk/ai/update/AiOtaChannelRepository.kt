package com.cabgon.blackhawk.ai.update

import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.content.ContentOtaPolicy.ArtifactMetadata
import com.cabgon.blackhawk.content.ota.toOtaMetadata
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Lee la estructura:
 * collection: ai_ota
 * document: channels
 * fields: stable, beta, etc (cada uno es un Map con: config, indexes, minAppVersionCode)
 */
object AiOtaChannelRepository {

    private const val TAG = "AiOtaRepo"

    /** A configured index can contain invalid metadata independent of the other package. */
    data class Artifact(val metadata: ArtifactMetadata?)

    data class Indexes(
        val iads: Artifact?,
        val sikorsky: Artifact?
    )

    data class ChannelSpec(
        val channelName: String,
        val minAppVersionCode: Long?,
        val indexes: Indexes?
    )

    suspend fun loadChannelSpec(channelName: String): ChannelSpec? {
        return try {
            val db = FirebaseFirestore.getInstance()
            val snap = db.collection("ai_ota")
                .document("channels")
                .get(Source.SERVER)
                .await()

            if (!snap.exists()) {
                AppLog.w(TAG, "Document ai_ota/channels no existe")
                return null
            }

            val channelMap = snap.get(channelName) as? Map<*, *>
            if (channelMap == null) {
                AppLog.w(TAG, "Requested AI channel is missing")
                return null
            }

            val minAppVersionCode = (channelMap["minAppVersionCode"] as? Number)?.toLong()

            val indexesMap = channelMap["indexes"] as? Map<*, *>
            val iadsMap = indexesMap?.get("IADS") as? Map<*, *>
            val sikorskyMap = indexesMap?.get("SIKORSKY") as? Map<*, *>

            val indexes = Indexes(
                iads = iadsMap?.let { Artifact(it.toOtaMetadata()) },
                sikorsky = sikorskyMap?.let { Artifact(it.toOtaMetadata()) }
            )

            ChannelSpec(
                channelName = channelName,
                minAppVersionCode = minAppVersionCode,
                indexes = indexes
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "AI channel configuration read failed", e)
            null
        }
    }

}
