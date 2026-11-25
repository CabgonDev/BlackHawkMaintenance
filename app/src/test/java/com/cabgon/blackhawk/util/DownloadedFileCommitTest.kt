package com.cabgon.blackhawk.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DownloadedFileCommitTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun commitReplacesPreviousFileOnlyAfterDownloadExists() {
        val final = folder.newFile("manual.pdf").apply { writeText("previous") }
        val temp = folder.newFile("download.part").apply { writeText("downloaded") }
        DownloadedFileCommit.commit(temp, final)
        assertEquals("downloaded", final.readText())
        assertFalse(temp.exists())
        assertTrue(File(final.path + ".bak").isFile)
        assertEquals("previous", File(final.path + ".bak").readText())
    }

    @Test fun invalidDownloadPreservesPreviousFile() {
        val final = folder.newFile("index.db").apply { writeText("previous") }
        val empty = folder.newFile("download.part")
        try { DownloadedFileCommit.commit(empty, final) } catch (_: IOException) { }
        assertEquals("previous", final.readText())
    }

    @Test fun processInterruptionRecoversBackupWhenFinalIsMissing() {
        val final = File(folder.root, "manual.pdf")
        File(final.path + ".bak").writeText("previous")
        DownloadedFileCommit.recover(final)
        assertEquals("previous", final.readText())
    }

    @Test fun failedReplacementRestoresPreviousFile() {
        val final = folder.newFile("manual.pdf").apply { writeText("previous") }
        val temp = File(folder.root, "missing.part")

        try {
            DownloadedFileCommit.commit(temp, final)
        } catch (_: IOException) {
            // Expected because the temporary file is missing.
        }

        assertEquals("previous", final.readText())
    }

    @Test fun cleanupRemovesOrphanedPartsAndOnlyStaleBackups() {
        val validFinal = folder.newFile("valid.pdf").apply { writeText("current") }
        val validBackup = File(validFinal.path + ".bak").apply { writeText("old") }
        val missingFinal = File(folder.root, "missing.pdf")
        val retainedBackup = File(missingFinal.path + ".bak").apply { writeText("recoverable") }
        val orphanPart = File(folder.root, "orphan.part").apply { writeText("partial") }

        val result = DownloadedFileCommit.cleanupOrphans(folder.root)

        assertEquals(1, result.removedParts)
        assertEquals(1, result.removedBackups)
        assertTrue(validFinal.isFile)
        assertFalse(validBackup.exists())
        assertTrue(retainedBackup.isFile)
        assertFalse(orphanPart.exists())
    }

    @Test fun cleanupFiltersFilesByArtifactPrefix() {
        val matching = File(folder.root, "index.db.abandoned.part").apply { writeText("partial") }
        val other = File(folder.root, "manual.pdf.abandoned.part").apply { writeText("partial") }

        val result = DownloadedFileCommit.cleanupOrphans(
            folder.root,
            namePrefix = "index.db."
        )

        assertEquals(1, result.removedParts)
        assertFalse(matching.exists())
        assertTrue(other.exists())
    }

    @Test fun metadataWriteFailureRestoresPreviousFile() {
        val final = folder.newFile("content.json").apply { writeText("previous") }
        val temp = folder.newFile("content.part").apply { writeText("received") }
        org.junit.Assert.assertThrows(IOException::class.java) {
            DownloadedFileCommit.commit(temp, final) { throw IOException("metadata write failed") }
        }
        assertEquals("previous", final.readText())
    }

    @Test fun processDeathAfterReplacementRestoresPriorVersionEvenWhenVersionNumbersMatch() {
        val final = folder.newFile("same-version.json").apply { writeText("previous contents") }
        val temp = folder.newFile("same-version.part").apply { writeText("new contents") }
        val journal = TestReplacementJournal()

        assertThrows(SimulatedProcessDeath::class.java) {
            DownloadedFileCommit.commit(temp, final, journal) { throw SimulatedProcessDeath() }
        }
        assertEquals("new contents", final.readText())
        assertEquals(true, journal.hadPreviousFile())

        DownloadedFileCommit.recover(final, journal)
        DownloadedFileCommit.recover(final, journal)
        assertEquals("previous contents", final.readText())
        assertNull(journal.hadPreviousFile())
    }

    @Test fun processDeathDuringFirstInstallRemovesUnacknowledgedFile() {
        val final = File(folder.root, "first-install.json")
        val temp = folder.newFile("first-install.part").apply { writeText("unacknowledged") }
        val journal = TestReplacementJournal()

        assertThrows(SimulatedProcessDeath::class.java) {
            DownloadedFileCommit.commit(temp, final, journal) { throw SimulatedProcessDeath() }
        }
        assertTrue(final.isFile)
        assertEquals(false, journal.hadPreviousFile())

        DownloadedFileCommit.recover(final, journal)
        DownloadedFileCommit.recover(final, journal)
        assertFalse(final.exists())
        assertNull(journal.hadPreviousFile())
    }

    @Test fun processDeathBeforeReplacementLeavesPriorFileAndRecoverableBackup() {
        val final = folder.newFile("before.json").apply { writeText("previous") }
        val temp = folder.newFile("before.part").apply { writeText("new contents") }
        val journal = TestReplacementJournal(dieWhenStarting = true)

        assertThrows(SimulatedProcessDeath::class.java) {
            DownloadedFileCommit.commit(temp, final, journal) {}
        }
        assertEquals("previous", final.readText())
        assertTrue(temp.isFile)

        DownloadedFileCommit.recover(final, journal)
        assertEquals("previous", final.readText())
        assertNull(journal.hadPreviousFile())
    }

    @Test fun processDeathAfterAcknowledgementKeepsNewVersion() {
        val final = folder.newFile("acknowledged.json").apply { writeText("previous") }
        val temp = folder.newFile("acknowledged.part").apply { writeText("new contents") }
        val journal = TestReplacementJournal()

        assertThrows(SimulatedProcessDeath::class.java) {
            DownloadedFileCommit.commit(temp, final, journal) {
                journal.clear()
                throw SimulatedProcessDeath()
            }
        }

        DownloadedFileCommit.recover(final, journal)
        assertEquals("new contents", final.readText())
        assertNull(journal.hadPreviousFile())
    }

    @Test fun repeatedRecoveryWorksWhenClearingTheMarkerFails() {
        val final = folder.newFile("retry-recovery.json").apply { writeText("previous") }
        val temp = folder.newFile("retry-recovery.part").apply { writeText("new contents") }
        val journal = TestReplacementJournal()
        assertThrows(SimulatedProcessDeath::class.java) {
            DownloadedFileCommit.commit(temp, final, journal) { throw SimulatedProcessDeath() }
        }

        journal.failToClear = true
        assertThrows(IOException::class.java) { DownloadedFileCommit.recover(final, journal) }
        assertEquals("previous", final.readText())
        assertEquals(true, journal.hadPreviousFile())

        journal.failToClear = false
        DownloadedFileCommit.recover(final, journal)
        assertEquals("previous", final.readText())
        assertNull(journal.hadPreviousFile())
    }

    // The production operation catches ordinary I/O exceptions, but process death skips that path.
    private class SimulatedProcessDeath : Error()

    private class TestReplacementJournal(
        private val dieWhenStarting: Boolean = false
    ) : DownloadedFileCommit.ReplacementJournal {
        private var hadPrevious: Boolean? = null
        var failToClear = false

        override fun hadPreviousFile() = hadPrevious

        override fun begin(hadPreviousFile: Boolean) {
            hadPrevious = hadPreviousFile
            if (dieWhenStarting) throw SimulatedProcessDeath()
        }

        override fun clear() {
            if (failToClear) throw IOException("Could not clear pending replacement")
            hadPrevious = null
        }
    }
}
