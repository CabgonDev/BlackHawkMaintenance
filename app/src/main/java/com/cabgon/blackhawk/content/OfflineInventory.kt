package com.cabgon.blackhawk.content

import android.content.Context
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.content.releases.ContentReleaseStore
import com.cabgon.blackhawk.content.releases.ContentReleaseUpdater
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.util.ManualCache
import java.io.File
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class OfflineSource { DOWNLOADED, BUNDLED, MISSING, REPAIR }
internal data class OfflineArtifact(val source: OfflineSource, val bytes: Long = 0)

internal data class PackageInventory(
    val pkg: Pkg,
    val releaseVersion: Long?,
    val releaseVerified: Boolean,
    val pendingReleaseVersion: Long?,
    val catalogVersion: Long?,
    val indexVersion: Long?,
    val queryIndex: OfflineArtifact,
    val partsIndex: OfflineArtifact,
    val manualTotal: Int?,
    val manualAvailable: Int,
    val pendingBytes: Long?,
    val localBytes: Long
)

internal object OfflineInventory {
    fun isComplete(
        context: Context,
        pkg: Pkg
    ): Boolean = runCatching {
        ContentReleaseStore(context.filesDir).active(pkg)?.let { release ->
            return@runCatching release.catalog.manuals.isNotEmpty() && release.catalog.manuals.all { manual ->
                ManualCache.getLocalIfExists(context, manual.id, manual.localRelativePath) != null
            }
        }

        val indexFile = AiUpdateManager.cachedIndexFile(context, PackageManager.indexAssetPath(pkg))
        if (!indexFile.isFile || indexFile.length() <= 0L) return@runCatching false
        if (RAGIndex.openFromFilesOrNull(context, PackageManager.indexAssetPath(pkg))?.use { true } != true) {
            return@runCatching false
        }

        val manuals = ManualCatalogStore.resolveManuals(context, pkg)
        manuals.isNotEmpty() && manuals.all { manual ->
            ManualCache.getLocalIfExists(
                context,
                manual.id,
                manual.localRelativePath
            ) != null
        }
    }.getOrDefault(false)

    suspend fun read(context: Context, pkg: Pkg, plan: ContentReleaseUpdater.Plan? = null): PackageInventory {
        val store = ContentReleaseStore(context.filesDir)
        val identityResult = runCatching { store.activeIdentity(pkg) }
        val identity = identityResult.getOrNull()
        val active = if (identity != null) runCatching { store.active(pkg) }.getOrNull() else null
        val metadata = if (identity != null && active == null) runCatching { store.inventory(pkg, identity) }.getOrNull() else null
        val isRelease = identity != null || identityResult.isFailure
        val legacyCatalog = if (!isRelease) runCatching { ManualCatalogStore.resolveCatalog(context, pkg) }.getOrNull() else null
        val pendingPlan = plan?.takeIf { it.pkg == pkg && it.version != active?.version }
        val catalog = active?.catalog ?: metadata?.catalog ?: pendingPlan?.catalog ?: legacyCatalog
        val manuals = catalog?.manuals ?: PackageManager.manuals(pkg).takeIf { !isRelease && pendingPlan == null }
        val folder = pkg.name.lowercase(Locale.ROOT)
        val queryAsset = PackageManager.indexAssetPath(pkg)
        val partsName = "${folder}_parts_index.db"
        val legacyQuery = AiUpdateManager.cachedIndexFile(context, queryAsset)
        val legacyParts = File(context.filesDir, partsName)
        val queryIndex = when {
            active != null -> artifact(active.queryIndex, true)
            isRelease -> artifact(metadata?.queryIndex, false)
            else -> artifact(legacyQuery, legacyQuery.isFile &&
                runCatching { RAGIndex.openFromFilesOrNull(context, queryAsset)?.use { true } == true }.getOrDefault(false),
                bundled(context, queryAsset))
        }
        val partsIndex = when {
            active != null -> artifact(active.partsIndex, true)
            isRelease -> artifact(metadata?.partsIndex, false)
            else -> artifact(legacyParts, true, bundled(context, "$folder/index/$partsName"))
        }
        val missing = linkedMapOf<String, Long?>()
        var available = 0
        for (manual in manuals.orEmpty()) {
            currentCoroutineContext().ensureActive()
            val file = runCatching {
                ManualCache.getLocalIfExists(context, manual.id, manual.localRelativePath)
            }.getOrNull()
            val valid = file != null && when {
                active != null -> true
                metadata != null || pendingPlan != null -> runCatching {
                    ContentReleaseUpdater.isVerifiedCachedPdf(context, file, requireNotNull(manual.sha256),
                        requireNotNull(manual.bytes), requireNotNull(manual.pages))
                }.getOrDefault(false)
                else -> manual.bytes == null || file.length() == manual.bytes
            }
            if (valid) {
                available++
            } else {
                missing[manual.localRelativePath] = manual.bytes
            }
        }
        val missingBytes = if (manuals != null && missing.values.all { it != null }) {
            missing.values.sumOf { requireNotNull(it) }
        } else null
        val localBytes = legacyQuery.length() + legacyParts.length() +
            diskBytes(File(context.filesDir, "manual_cache/$folder")) +
            diskBytes(File(context.filesDir, "content_releases/$folder")) +
            File(context.filesDir, "manual_catalog/${folder}_manifest.json").length()
        return PackageInventory(
            pkg, identity?.version, active != null, pendingPlan?.version, catalog?.version,
            AiUpdateManager.installedVersion(context, pkg).takeIf { !isRelease && it > 0 && queryIndex.source == OfflineSource.DOWNLOADED },
            queryIndex, partsIndex, manuals?.size, available, missingBytes, localBytes
        )
    }

    private fun artifact(file: File?, verified: Boolean, bundled: Boolean = false): OfflineArtifact {
        val size = file?.takeIf { it.isFile }?.length() ?: 0L
        return when {
            size > 0 && verified -> OfflineArtifact(OfflineSource.DOWNLOADED, size)
            size > 0 -> OfflineArtifact(OfflineSource.REPAIR, size)
            bundled -> OfflineArtifact(OfflineSource.BUNDLED)
            else -> OfflineArtifact(OfflineSource.MISSING)
        }
    }

    private fun bundled(context: Context, path: String): Boolean =
        runCatching { context.assets.open(path).use { true } }.getOrDefault(false)

    private suspend fun diskBytes(directory: File): Long {
        var total = 0L
        for (file in directory.walkTopDown()) {
            currentCoroutineContext().ensureActive()
            if (file.isFile) total += file.length()
        }
        return total
    }
}
