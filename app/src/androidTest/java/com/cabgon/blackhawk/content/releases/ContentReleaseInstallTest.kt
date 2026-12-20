package com.cabgon.blackhawk.content.releases

import android.content.Context
import android.content.ContextWrapper
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.content.ContentOtaPolicy
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.data.SikorskyPartsIndex
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real coordinator, SQLite and PDF validation with local transport, never production. */
@RunWith(AndroidJUnit4::class)
class ContentReleaseInstallTest {
    @Test fun newManualIsInstalledAsOneOfflineSnapshotAndCanBeResolvedAfterRestart() = fixture { f ->
        runBlocking {
            val cachedPdf = File(f.context.filesDir, "manual_cache/sikorsky/objects/${f.source.pdfHash}.pdf")
            cachedPdf.parentFile!!.mkdirs()
            cachedPdf.writeBytes(ByteArray(f.source.files.getValue(f.source.pdfObjectPath).length().toInt()) { 0x5a })
            val offer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertTrue(f.source.downloadedPaths.isEmpty())
            val expectedOfferBytes = f.source.files.values.distinct().sumOf { it.length() }
            assertEquals(expectedOfferBytes, offer.downloadBytes)
            val plan = requireNotNull(ContentReleaseUpdater.prepare(f.context, offer))
            val expectedTransfer = f.source.files.getValue("content/releases/sikorsky/21/query.db").length() +
                f.source.files.getValue("content/releases/sikorsky/21/parts.db").length() +
                f.source.files.getValue(f.source.pdfObjectPath).length()
            assertEquals("Only post-confirmation artifacts count as pending", expectedTransfer, plan.pendingBytes)
            assertNull(ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY))
            val progress = mutableListOf<Pair<Long, Long>>()
            val release = ContentReleaseUpdater.install(f.context, plan) { _, transferred, total -> progress += transferred to total }
            assertTrue(progress.isNotEmpty())
            assertTrue(progress.all { it.second == expectedTransfer })
            assertTrue(progress.zipWithNext().all { (a, b) -> b.first >= a.first })
            assertEquals(21L, release.version)
            assertEquals(listOf("sikorsky/manuals/New.pdf"), release.catalog.manuals.map { it.remotePath })
            assertEquals(21L, ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY)?.version)
            val queryHits = requireNotNull(RAGIndex.openFromFilesOrNull(f.context, PackageManager.indexAssetPath(Pkg.SIKORSKY)))
                .use { it.searchEnglish("hydraulic") }
            assertTrue(queryHits.any { it.manual == "sikorsky/manuals/New.pdf" && it.page == 2 })
            SikorskyPartsIndex.openFromAssets(f.context, Pkg.SIKORSKY).use { parts ->
                assertTrue(parts.search("PN-123").any { it.assetPath == "sikorsky/manuals/New.pdf" && it.page == 2 })
            }
            assertNull(ContentReleaseStore(f.context.filesDir).active(Pkg.IADS))
            val again = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertEquals(0L, again.downloadBytes)
        }
    }

    @Test fun badHashOrCanceledDownloadDoesNotPublishAPartialSnapshot() = fixture { f ->
        runBlocking {
            val firstPlan = requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101))
            val partsPath = "content/releases/sikorsky/21/parts.db"
            val original = requireNotNull(f.source.files[partsPath])
            f.source.files[partsPath] = File(f.directory, "bad.db").apply { writeText("corrupt") }
            assertTrue(runCatching { ContentReleaseUpdater.install(f.context, firstPlan) { _, _, _ -> } }.isFailure)
            assertNull(ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY))
            f.source.files[partsPath] = original
            f.source.cancelPath = partsPath
            f.source.downloadedPaths.clear()
            assertTrue(runCatching { ContentReleaseUpdater.install(f.context, firstPlan) { _, _, _ -> } }
                .exceptionOrNull() is CancellationException)
            assertNull(ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY))
            assertFalse("Retry must reuse the already verified staged query index",
                f.source.downloadedPaths.contains("content/releases/sikorsky/21/query.db"))
            f.source.cancelPath = null
            assertEquals(21L, ContentReleaseUpdater.install(f.context, firstPlan) { _, _, _ -> }.version)
        }
    }

    @Test fun invalidPhysicalPageAndUnsupportedDatabasePreventActivation() = fixture { f ->
        runBlocking {
            // Rebuild the manifest hashes after introducing a semantically invalid reference.
            SQLiteDatabase.openDatabase(f.source.files.getValue("content/releases/sikorsky/21/query.db").path,
                null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE pages_fts SET page=3") }
            f.source.republish()
            val plan = requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertTrue(runCatching { ContentReleaseUpdater.install(f.context, plan) { _, _, _ -> } }.isFailure)
            assertNull(ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY))
        }
    }

    @Test fun failedNewReleasePreservesTheEntirePreviouslyInstalledRelease() = fixture { f ->
        runBlocking {
            val installed = ContentReleaseUpdater.install(f.context,
                requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101)))
            val nextSource = FakeSource(File(f.directory, "v22").apply { mkdirs() }, 22)
            val next = requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, nextSource, 5101))
            nextSource.files["content/releases/sikorsky/22/parts.db"] = File(f.directory, "broken-v22.db").apply { writeText("incomplete") }
            assertTrue(runCatching { ContentReleaseUpdater.install(f.context, next) }.isFailure)
            val active = requireNotNull(ContentReleaseStore(f.context.filesDir).active(Pkg.SIKORSKY))
            assertEquals(installed.releaseId, active.releaseId)
            assertEquals(21L, active.version)
            assertEquals(listOf("New manual title"), active.catalog.manuals.map { it.title })
            requireNotNull(RAGIndex.openFromFilesOrNull(f.context, PackageManager.indexAssetPath(Pkg.SIKORSKY))).use {
                assertTrue(it.searchEnglish("hydraulic").any { hit -> hit.page == 2 && hit.manual == "sikorsky/manuals/New.pdf" })
            }
            SikorskyPartsIndex.openFromAssets(f.context, Pkg.SIKORSKY).use {
                assertTrue(it.search("PN-123").any { hit -> hit.page == 2 })
            }
        }
    }

    @Test fun unchangedReleaseCanRepairMissingPdfWithoutLosingTheVersionFloor() = fixture { f ->
        runBlocking {
            val installed = ContentReleaseUpdater.install(f.context,
                requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101)))
            val pdf = File(f.context.filesDir, "manual_cache/${installed.catalog.manuals.single().localRelativePath}")
            assertTrue(pdf.delete())
            val store = ContentReleaseStore(f.context.filesDir)
            assertTrue(runCatching { store.active(Pkg.SIKORSKY) }.isFailure)
            assertEquals(21L, store.activeIdentity(Pkg.SIKORSKY)?.version)
            f.source.downloadedPaths.clear()
            val offer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertTrue(offer.downloadBytes > 0)
            assertTrue(f.source.downloadedPaths.isEmpty())
            val repair = requireNotNull(ContentReleaseUpdater.prepare(f.context, offer))
            assertEquals(f.source.files.getValue(f.source.pdfObjectPath).length(), repair.pendingBytes)
            val healed = ContentReleaseUpdater.install(f.context, repair)
            assertEquals(installed.releaseId, healed.releaseId)
            assertTrue(pdf.isFile)
            assertEquals(0L, ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101)?.downloadBytes)
            // Metadata damage is repairable too; the intact durable pointer still pins its hash.
            File(healed.queryIndex.parentFile, "release.json").writeText("damaged manifest")
            assertTrue(runCatching { store.active(Pkg.SIKORSKY) }.isFailure)
            val metadataOffer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            val metadataRepair = requireNotNull(ContentReleaseUpdater.prepare(f.context, metadataOffer))
            assertEquals(0L, metadataRepair.pendingBytes)
            f.source.downloadedPaths.clear()
            val restored = ContentReleaseUpdater.install(f.context, metadataRepair) { _, _, _ ->
                fail("A metadata repair should not report download progress")
            }
            assertEquals(installed.releaseId, restored.releaseId)
            assertTrue(f.source.downloadedPaths.isEmpty())
            assertTrue(OfflineInventory.isComplete(f.context, Pkg.SIKORSKY))
        }
    }

    @Test fun unchangedReleaseRepairsPdfAndIndexWhenMtimeIsRestored() = fixture { f ->
        runBlocking {
            val store = ContentReleaseStore(f.context.filesDir)
            val installed = ContentReleaseUpdater.install(f.context,
                requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101)))
            val pdf = File(f.context.filesDir, "manual_cache/${installed.catalog.manuals.single().localRelativePath}")
            assertNotNull(store.active(Pkg.SIKORSKY)) // Populate the successful-activation cache.
            val pdfMtime = pdf.lastModified()
            flipFinalByte(pdf)
            assertTrue(pdf.setLastModified(pdfMtime))
            assertEquals(pdfMtime, pdf.lastModified())

            val pdfOffer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertTrue("Same-sized PDF damage must request a repair", pdfOffer.downloadBytes > 0)
            val pdfPlan = requireNotNull(ContentReleaseUpdater.prepare(f.context, pdfOffer))
            assertEquals(f.source.files.getValue(f.source.pdfObjectPath).length(), pdfPlan.pendingBytes)
            val pdfRepair = ContentReleaseUpdater.install(f.context, pdfPlan)
            assertEquals(installed.releaseId, pdfRepair.releaseId)
            assertTrue(ContentOtaPolicy.sha256(pdf).equals(f.source.pdfHash, true))

            val queryPath = "content/releases/sikorsky/21/query.db"
            val query = File(installed.queryIndex.path)
            val queryMtime = query.lastModified()
            flipFinalByte(query)
            assertTrue(query.setLastModified(queryMtime))
            assertEquals(queryMtime, query.lastModified())
            assertTrue("Modified query index must fail the active integrity check",
                runCatching { store.active(Pkg.SIKORSKY) }.isFailure)
            f.source.downloadedPaths.clear()
            val indexOffer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101))
            assertTrue(indexOffer.downloadBytes > 0)
            val indexPlan = requireNotNull(ContentReleaseUpdater.prepare(f.context, indexOffer))
            assertEquals(f.source.files.getValue(queryPath).length(), indexPlan.pendingBytes)
            val indexRepair = ContentReleaseUpdater.install(f.context, indexPlan)
            assertEquals(installed.releaseId, indexRepair.releaseId)
            assertNotNull(store.active(Pkg.SIKORSKY))
        }
    }

    private fun flipFinalByte(file: File) {
        RandomAccessFile(file, "rw").use { randomAccess ->
            val lastByte = randomAccess.length() - 1
            randomAccess.seek(lastByte)
            val changed = randomAccess.read() xor 0x01
            randomAccess.seek(lastByte)
            randomAccess.write(changed)
        }
    }

    @Test fun downgradeAndSameVersionReplacementAreRejectedEvenWhenPayloadNeedsRepair() = fixture { f ->
        runBlocking {
            val installed = ContentReleaseUpdater.install(f.context,
                requireNotNull(ContentReleaseUpdater.prepare(f.context, Pkg.SIKORSKY, f.source, 5101)))
            val pdf = File(f.context.filesDir, "manual_cache/${installed.catalog.manuals.single().localRelativePath}")
            assertTrue(pdf.delete())
            val previous = FakeSource(File(f.directory, "v20").apply { mkdirs() }, 20)
            assertTrue(runCatching { ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, previous, 5101) }.isFailure)
            assertTrue(previous.downloadedPaths.isEmpty())
            SQLiteDatabase.openDatabase(f.source.files.getValue("content/releases/sikorsky/21/query.db").path,
                null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE pages_fts SET text='changed' ") }
            f.source.republish()
            f.source.downloadedPaths.clear()
            assertTrue(runCatching { ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, f.source, 5101) }.isFailure)
            assertTrue(f.source.downloadedPaths.isEmpty())
            assertEquals(installed.releaseId, ContentReleaseStore(f.context.filesDir).activeIdentity(Pkg.SIKORSKY)?.releaseId)
        }
    }

    @Test fun underreportedBudgetIsRejectedBeforeDownloadingTheCatalog() = fixture { f ->
        runBlocking {
            val pointer = requireNotNull(f.source.pointer(Pkg.SIKORSKY))
            val lowBudgetSource = object : ContentReleaseSource {
                override suspend fun pointer(pkg: Pkg) = pointer.copy(downloadBytes = pointer.bytes)
                override suspend fun download(storagePath: String, destination: File, onProgress: (Long, Long) -> Unit) =
                    f.source.download(storagePath, destination, onProgress)
            }
            val offer = requireNotNull(ContentReleaseUpdater.offer(f.context, Pkg.SIKORSKY, lowBudgetSource, 5101))
            assertTrue(runCatching { ContentReleaseUpdater.prepare(f.context, offer) }.isFailure)
            assertEquals(listOf("content/releases/sikorsky/21/release.json"), f.source.downloadedPaths)
            assertNull(ContentReleaseStore(f.context.filesDir).activeIdentity(Pkg.SIKORSKY))
        }
    }

    private fun fixture(test: (Fixture) -> Unit) {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(base.cacheDir, "release-test-${UUID.randomUUID()}").apply { mkdirs() }
        val files = File(directory, "installed").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = files }
        try {
            val source = FakeSource(directory)
            test(Fixture(directory, context, source))
        } finally { directory.deleteRecursively() }
    }

    private data class Fixture(val directory: File, val context: Context, val source: FakeSource)

    private class FakeSource(private val root: File, private val version: Long = 21) : ContentReleaseSource {
        val files = linkedMapOf<String, File>()
        val downloadedPaths = mutableListOf<String>()
        var cancelPath: String? = null
        lateinit var pdfObjectPath: String
        lateinit var pdfHash: String
        private lateinit var published: ReleasePointer
        init {
            val pdf = File(root, "New.pdf")
            val document = PdfDocument()
            try {
                repeat(2) { n ->
                    val page = document.startPage(PdfDocument.PageInfo.Builder(300, 400, n + 1).create())
                    document.finishPage(page)
                }
                pdf.outputStream().use(document::writeTo)
            } finally { document.close() }
            val hash = ContentOtaPolicy.sha256(pdf)
            pdfHash = hash
            pdfObjectPath = "sikorsky/manuals/objects/$hash.pdf"
            files[pdfObjectPath] = pdf
            val query = File(root, "query.db")
            SQLiteDatabase.openOrCreateDatabase(query, null).use { db ->
                db.execSQL("CREATE VIRTUAL TABLE pages_fts USING fts5(text,page UNINDEXED,manual UNINDEXED)")
                db.execSQL("INSERT INTO pages_fts VALUES('fixture hydraulic',2,'sikorsky/manuals/New.pdf')")
            }
            files["content/releases/sikorsky/$version/query.db"] = query
            val parts = File(root, "parts.db")
            SQLiteDatabase.openOrCreateDatabase(parts, null).use { db ->
                db.execSQL("CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT)")
                db.execSQL("INSERT INTO parts VALUES(1,'sikorsky/manuals/New.pdf',2,1,'CAGE','PN-123','PN123','NSN','fixture')")
                db.execSQL("CREATE VIRTUAL TABLE parts_fts USING fts5(pn_raw,pn_norm,nsn,desc,cagec,content='parts',content_rowid='id')")
                db.execSQL("INSERT INTO parts_fts(parts_fts) VALUES('rebuild')")
            }
            files["content/releases/sikorsky/$version/parts.db"] = parts
            val catalog = File(root, "catalog.json")
            catalog.writeText("""{"version":$version,"package":"SIKORSKY","manuals":[{"remotePath":"sikorsky/manuals/New.pdf",
                "title":"New manual title","bytes":${pdf.length()},"sha256":"$hash","pages":2,
                "storagePath":"sikorsky/manuals/objects/$hash.pdf","localRelativePath":"sikorsky/objects/$hash.pdf"}]}""")
            files["content/releases/sikorsky/$version/catalog.json"] = catalog
            republish()
        }
        fun republish() {
            fun artifact(name: String): String {
                val path = "content/releases/sikorsky/$version/$name"
                val file = files.getValue(path)
                return """{"storagePath":"$path","bytes":${file.length()},"sha256":"${ContentOtaPolicy.sha256(file)}"}"""
            }
            val manifest = File(root, "release.json")
            manifest.writeText("""{"schemaVersion":1,"package":"SIKORSKY","version":$version,"minAppVersionCode":5101,
                "catalog":${artifact("catalog.json")},"queryIndex":${artifact("query.db")},"partsIndex":${artifact("parts.db")}}""")
            val path = "content/releases/sikorsky/$version/release.json"
            files[path] = manifest
            val uniqueObjects = files.values.distinct().sumOf { it.length() }
            published = ReleasePointer(version, path, manifest.length(), ContentOtaPolicy.sha256(manifest), uniqueObjects)
        }
        override suspend fun pointer(pkg: Pkg): ReleasePointer? = published
        override suspend fun download(storagePath: String, destination: File, progress: (Long, Long) -> Unit) {
            downloadedPaths += storagePath
            if (cancelPath == storagePath) throw CancellationException("Fixture cancellation")
            val source = files.getValue(storagePath)
            source.copyTo(destination, overwrite = true)
            progress(source.length(), source.length())
        }
    }
}
