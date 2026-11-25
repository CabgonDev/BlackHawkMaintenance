package com.cabgon.blackhawk.content.ota

import com.cabgon.blackhawk.content.ContentOtaPolicy.ArtifactMetadata
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.StorageOtaPolicy
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import com.google.firebase.firestore.FirebaseFirestore

object ContentOtaRepository {

    private const val TAG = "ContentOtaRepo"

    suspend fun loadGeneralitiesSpec(channel: String): ArtifactMetadata? {
        return try {
            val doc = FirebaseFirestore.getInstance()
                .collection("content_ota")
                .document("channels")
                .get(Source.SERVER)
                .await()

            val channelMap = doc.get(channel) as? Map<*, *> ?: run {
                AppLog.w(TAG, "Content channel configuration is missing")
                return null
            }

            val genMap = channelMap["generalities"] as? Map<*, *> ?: run {
                AppLog.w(TAG, "Generalidades configuration is missing")
                return null
            }

            genMap.toOtaMetadata()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "Generalidades configuration read failed", e)
            null
        }
    }


    suspend fun loadFrequenciesSpec(channel: String): ArtifactMetadata? {
        return try {
            val doc = FirebaseFirestore.getInstance()
                .collection("content_ota")
                .document("channels")
                .get(Source.SERVER)
                .await()

            // Estructura: { stable: { frequencies: {...} }, beta: { frequencies: {...} } }
            val channelMap = doc.get(channel) as? Map<*, *> ?: run {
                AppLog.w(TAG, "Content channel configuration is missing")
                return null
            }

            val freqMap = channelMap["frequencies"] as? Map<*, *> ?: run {
                AppLog.w(TAG, "Frequencies configuration is missing")
                return null
            }

            freqMap.toOtaMetadata()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "Frequencies configuration read failed", e)
            null
        }
    }
}

/** Missing integrity fields are optional. Malformed published values invalidate this artifact. */
internal fun Map<*, *>.toOtaMetadata(): ArtifactMetadata? {
    val bytes = this["bytes"]?.let { StorageOtaPolicy.positiveInteger(it) ?: return null }
    val hash = this["sha256"]?.let { (it as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return null }
    return ArtifactMetadata(
        version = StorageOtaPolicy.positiveInteger(this["version"]),
        storagePath = this["storagePath"] as? String,
        bytes = bytes,
        sha256 = hash
    )
}
