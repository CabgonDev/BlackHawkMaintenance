package com.cabgon.blackhawk.ui

import com.cabgon.blackhawk.ai.update.AiUpdateManager.PendingIndex
import com.cabgon.blackhawk.data.PackageManager.Pkg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ManualStartupTest {
    @Test fun unavailableEstimatesAreNotEvidenceOfAPendingIadsDownload() {
        for (index in listOf(null, 0L)) {
            for (manuals in listOf(null, 0L)) {
                assertFalse("index=$index, manuals=$manuals",
                    DownloadPlan(index, manuals).needsIadsConsent)
            }
        }
    }

    @Test fun knownPendingContentRequiresConsentEvenIfTheOtherEstimateIsUnknown() {
        assertTrue(DownloadPlan(80L, null).needsIadsConsent)
        assertTrue(DownloadPlan(null, 100L).needsIadsConsent)
        assertTrue(DownloadPlan(0L, 0L, 17L).needsIadsConsent)
    }

    @Test fun completeIadsIsVerifiedOnceAndNeverAsksForDownload() = runBlocking {
        var checks = 0
        val plan = DownloadPlan.verifiedIads(null) { checks++; 0L }
        assertFalse(plan.needsIadsConsent)
        assertEquals(0L, plan.totalBytes)
        assertEquals(1, checks)
    }

    @Test fun iadsRequiresConsentForMissingIndexOrManualEvenWithoutASize() = runBlocking {
        val indexOnly = DownloadPlan.verifiedIads(PendingIndex(null)) { 0L }
        val manualOnly = DownloadPlan.verifiedIads(null) { null }
        for (plan in listOf(indexOnly, manualOnly)) {
            assertTrue(plan.needsIadsConsent)
            assertNull(plan.totalBytes)
        }
        val both = DownloadPlan.verifiedIads(PendingIndex(200L)) { 300L }
        assertTrue(both.needsIadsConsent)
        assertEquals(500L, both.totalBytes)
    }

    @Test fun iadsVerificationFailureDoesNotBecomeAnUnknownSizeTransfer() = runBlocking {
        for (failure in listOf(CancellationException(), IllegalStateException())) {
            val result = runCatching { DownloadPlan.verifiedIads(null) { throw failure } }
            assertSame(failure, result.exceptionOrNull())
        }
    }

    @Test fun currentFilesDoNotRequestATransferEvenAfterAnEstimateTimeout() = runBlocking {
        for (estimate in listOf(0L, null)) {
            var checks = 0
            val action = ManualStartup.resolve(estimate, false, { checks++; 0L }, { true })
            assertEquals(1, checks)
            assertEquals(ManualStartup.Ready, action)
        }
    }

    @Test fun failedOrMissingIndexesDoNotQualifyForFastEntry() = runBlocking {
        assertEquals(ManualStartup.Incomplete, ManualStartup.resolve(0L, true, { 0L }, { true }))
        assertEquals(ManualStartup.Incomplete, ManualStartup.resolve(null, false, { 0L }, { false }))
    }

    @Test fun missingFilesAfterEstimationRequireDownloadEvenWithoutAKnownSize() = runBlocking {
        for (estimate in listOf(0L, null)) {
            for (pending in listOf(100L, null)) {
                assertEquals(ManualStartup.Download(pending),
                    ManualStartup.resolve(estimate, false, { pending }, { error("Still incomplete") }))
            }
        }
    }

    @Test fun positiveEstimateKeepsTheNormalDownloadPath() = runBlocking {
        assertEquals(ManualStartup.Download(42L), ManualStartup.resolve(
            42L, false, { error("No extra check") }, { error("Still incomplete") }
        ))
    }

    @Test fun cancellationAndVerificationErrorsPropagate() = runBlocking {
        for (cause in listOf(CancellationException(), IllegalStateException())) {
            val result = runCatching { ManualStartup.resolve(0L, false, { throw cause }, { true }) }
            assertSame(cause, result.exceptionOrNull())
        }
    }

    @Test fun onlyLiveTransfersWithProgressShowDownloadControls() {
        val transfer = ManualTransfer("test", ManualDownloadWork.Legacy(
            Pkg.SIKORSKY, null, indexesFailed = false, indexUpdated = false, allowCellular = false
        ), keepPreviousRelease = false)
        assertFalse(transfer.state.value.downloading)
        val progress = ManualDownloadState(title = "Test", itemPercent = 0)
        transfer.report(progress)
        assertTrue(transfer.state.value.downloading)
        transfer.requestCancellation()
        transfer.report(progress.copy(itemPercent = 5))
        assertFalse(transfer.state.value.downloading)
        assertTrue(transfer.state.value.cancelRequested)
        assertFalse(progress.copy(success = true).downloading)
        assertFalse(progress.copy(success = false).downloading)
        assertTrue(ManualDownloadState(transferred = 0L, total = 10L).downloading)
    }
}
