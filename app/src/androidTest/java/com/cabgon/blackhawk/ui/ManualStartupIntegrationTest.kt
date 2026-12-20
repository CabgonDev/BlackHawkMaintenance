package com.cabgon.blackhawk.ui

import android.content.Context
import android.content.ContextWrapper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.databinding.ActivityStartupBinding
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore.ManifestCatalog
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.util.ManualCache
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManualStartupIntegrationTest {
    private val pkg = Pkg.SIKORSKY
    private val payload = byteArrayOf(1, 2, 3, 4)

    @Test fun installedIadsNeedsNoConsentUntilAFileIsDamagedOrMissing() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(base.cacheDir, "iads-startup-" + UUID.randomUUID()).apply { mkdirs() }
        val ctx = object : ContextWrapper(base) { override fun getFilesDir() = dir }
        val iads = Pkg.IADS
        try {
            val index = AiUpdateManager.cachedIndexFile(ctx, PackageManager.indexAssetPath(iads))
            SQLiteDatabase.openOrCreateDatabase(index, null).use {
                it.execSQL("CREATE VIRTUAL TABLE pages_fts USING fts5(text,page UNINDEXED,manual UNINDEXED)")
            }
            // Exercise the entire shipped catalog with small, isolated payloads.
            val bundled = requireNotNull(ManualCatalogStore.loadBundledCatalog(ctx, iads))
            val catalog = bundled.copy(manuals = bundled.manuals.map { manual ->
                val file = ManualCache.localFileFor(ctx, manual.id, manual.localRelativePath)
                file.writeBytes(payload)
                manual.copy(bytes = file.length(), sha256 = ContentOtaPolicy.sha256(file))
            })
            fun checkPlan() = runBlocking {
                DownloadPlan.verifiedIads(pendingIndex = null) {
                    ManualUpdateManager.inspectCatalog(ctx, iads, catalog, commitIfCurrent = true) {
                        ManualCache.integrityFrom(it.bytes, it.sha256)
                    }
                }
            }

            assertFalse(checkPlan().needsIadsConsent)
            assertTrue(OfflineInventory.isComplete(ctx, iads))
            assertFalse(checkPlan().needsIadsConsent)
            val last = catalog.manuals.last()
            val file = ManualCache.localFileFor(ctx, last.id, last.localRelativePath)
            file.writeBytes(payload.reversedArray())
            // A presence check alone cannot detect same-size corruption.
            assertTrue(OfflineInventory.isComplete(ctx, iads))
            val repair = checkPlan()
            assertTrue(repair.needsIadsConsent)
            assertEquals(4L, repair.totalBytes)
            assertTrue(file.delete())
            assertTrue(checkPlan().needsIadsConsent)
            file.writeBytes(payload)
            assertFalse(checkPlan().needsIadsConsent)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun consentMessageReflectsOnlyVerifiedIadsWork() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        fun message(plan: DownloadPlan) = plan.iadsConfirmationMessage(ctx) { "$it B" }

        assertNull(message(DownloadPlan(null, null)))
        assertNull(message(DownloadPlan.verifiedIads(null) { 0L }))
        assertEquals(ctx.getString(R.string.startup_iads_offline_index_unknown),
            message(DownloadPlan.verifiedIads(AiUpdateManager.PendingIndex(null)) { 0L }))
        assertEquals(ctx.getString(R.string.startup_iads_offline_index_message, "36 B"),
            message(DownloadPlan.verifiedIads(AiUpdateManager.PendingIndex(36L)) { 0L }))
        assertEquals(ctx.getString(R.string.startup_iads_offline_download_unknown),
            message(DownloadPlan.verifiedIads(null) { null }))
        assertEquals(ctx.getString(R.string.startup_iads_offline_download_message, "64 B"),
            message(DownloadPlan(0L, 0L, contentReleaseBytes = 64L)))
    }

    @Test fun repeatedEntryAndMetadataUpdatesNeedNoTransfer() = withCache { ctx, catalog ->
        assertEquals(0L, inspect(ctx, catalog, commit = false))
        assertNull(ManualCatalogStore.loadCatalog(ctx, pkg))
        assertEquals(ManualStartup.Ready, resolve(ctx, catalog, 0L))
        assertEquals(ManualStartup.Ready, resolve(ctx, catalog, null))
        val next = catalog.copy(version = 2L, manuals = catalog.manuals.map { it.copy(title = "New " + it.title) })
        assertEquals(ManualStartup.Ready, resolve(ctx, next, 0L))
        assertEquals(next, ManualCatalogStore.loadCatalog(ctx, pkg))
        assertTrue(AiUpdateManager.cachedIndexFile(ctx, PackageManager.indexAssetPath(pkg)).delete())
        assertEquals(ManualStartup.Incomplete, resolve(ctx, next, 0L))
    }

    @Test fun missingOrCorruptFileRequiresRepairBeforeCatalogPublication() = withCache { ctx, catalog ->
        assertEquals(ManualStartup.Ready, resolve(ctx, catalog, 0L))
        val next = catalog.copy(version = 2L)
        val manual = next.manuals.last()
        val file = ManualCache.localFileFor(ctx, manual.id, manual.localRelativePath)
        assertTrue(file.delete())
        assertEquals(ManualStartup.Download(4L), resolve(ctx, next, 0L))
        file.writeBytes(byteArrayOf(4, 3, 2, 1))
        assertEquals(ManualStartup.Download(4L), resolve(ctx, next, null))
        assertEquals(catalog, ManualCatalogStore.loadCatalog(ctx, pkg))
        val integrity = ManualCache.integrityFrom(manual.bytes, manual.sha256)
        ManualCache.downloadVerified(file, integrity) { it.writeBytes(payload) }
        assertEquals(ManualStartup.Ready, resolve(ctx, next, 0L))
        assertEquals(next, ManualCatalogStore.loadCatalog(ctx, pkg))
    }

    @Test fun verificationHidesBothButtonsAndProgressUntilTransferBegins() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val ctx = ContextThemeWrapper(base, R.style.Theme_BlackHawk)
            val b = ActivityStartupBinding.inflate(LayoutInflater.from(ctx))
            val controls = listOf(b.btnDownloadInBackground, b.btnCancelManualDownload, b.manualProgressBlock)
            b.renderManualTransfer(ManualDownloadState()) { it.toString() }
            assertTrue(controls.all { it.visibility == View.GONE })
            assertEquals(ctx.getString(R.string.startup_checking_updates), b.txtOtaStatus.text.toString())
            val active = ManualDownloadState("Test", percent = 0, itemPercent = 0)
            b.renderManualTransfer(active) { it.toString() }
            assertTrue(controls.all { it.visibility == View.VISIBLE })
            assertEquals(View.GONE, b.pbOta.visibility)
            b.renderManualTransfer(active.copy(percent = null, itemPercent = 12)) { it.toString() }
            assertEquals(View.GONE, b.txtManualTotalProgress.visibility)
            assertEquals(View.VISIBLE, b.progressManualItem.visibility)
            b.renderManualTransfer(active.copy(cancelRequested = true)) { it.toString() }
            assertTrue(controls.all { it.visibility == View.GONE })
            assertEquals(ctx.getString(R.string.manual_background_cancelling), b.txtOtaStatus.text.toString())
        }
    }

    @Test fun missingFileWithNoSizeDoesNotPublishAnIncompleteCatalog() = withCache { ctx, catalog ->
        val manual = catalog.manuals.first()
        assertTrue(ManualCache.localFileFor(ctx, manual.id, manual.localRelativePath).delete())
        val unknown = catalog.copy(manuals = catalog.manuals.map { it.copy(bytes = null, sha256 = null) })
        assertEquals(ManualStartup.Download(null), resolve(ctx, unknown, null))
        assertNull(ManualCatalogStore.loadCatalog(ctx, pkg))
    }

    private suspend fun resolve(ctx: Context, catalog: ManifestCatalog, estimate: Long?) =
        ManualStartup.resolve(estimate, false, { inspect(ctx, catalog, commit = true) },
            { OfflineInventory.isComplete(ctx, pkg) })

    private suspend fun inspect(ctx: Context, catalog: ManifestCatalog, commit: Boolean) =
        ManualUpdateManager.inspectCatalog(ctx, pkg, catalog, commit) {
            ManualCache.integrityFrom(it.bytes, it.sha256)
        }

    private fun withCache(test: suspend (Context, ManifestCatalog) -> Unit) {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(base.cacheDir, "startup-test-" + UUID.randomUUID()).apply { mkdirs() }
        val ctx = object : ContextWrapper(base) { override fun getFilesDir() = dir }
        try {
            val index = AiUpdateManager.cachedIndexFile(ctx, PackageManager.indexAssetPath(pkg))
            SQLiteDatabase.openOrCreateDatabase(index, null).use {
                it.execSQL("CREATE VIRTUAL TABLE pages_fts USING fts5(text,page UNINDEXED,manual UNINDEXED)")
            }
            val manuals = PackageManager.manuals(pkg).map { manual ->
                val file = ManualCache.localFileFor(ctx, manual.id, manual.localRelativePath)
                file.writeBytes(payload)
                manual.copy(bytes = file.length(), sha256 = ContentOtaPolicy.sha256(file))
            }
            runBlocking { test(ctx, ManifestCatalog(1L, manuals)) }
        } finally {
            dir.deleteRecursively()
        }
    }
}
