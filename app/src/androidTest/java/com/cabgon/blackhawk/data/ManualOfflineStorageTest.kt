package com.cabgon.blackhawk.data

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.manuals.update.ManualUpdateManager
import com.cabgon.blackhawk.testutil.EmulatorStorageFixture
import com.cabgon.blackhawk.util.ManualCache
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in two-phase acceptance using an authorized real PDF staged in this disposable app's cache. */
@RunWith(AndroidJUnit4::class)
class ManualOfflineStorageTest {
    @Test fun realManualDownloadsAndReopensOfflineAfterARealProcessRestart(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val stage = args.getString("manualFixtureStage")
        assumeTrue("Run explicitly with manualFixtureStage=download, then restart the process and use verify", stage in setOf("download", "verify"))
        check(BuildConfig.FIREBASE_ENVIRONMENT in setOf("dev", "staging"))
        check(FirebaseApp.getInstance().options.projectId?.startsWith("demo-") == true)
        val target: Context = ApplicationProvider.getApplicationContext()
        val caseId = args.getString("manualFixtureCase") ?: "v5100-real-manual"
        require(caseId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val root = File(target.filesDir, "qa-offline-manual-$caseId").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = root
        }
        val receipt = File(root, "receipt.json")
        if (stage == "download") {
            check(!receipt.exists()) { "Use a new manualFixtureCase or clear only this test's previous fixture directory" }
            val sourceName = requireNotNull(args.getString("manualFixtureFile")) { "Stage an authorized real PDF in target cache and pass manualFixtureFile=<basename>" }
            require(sourceName.matches(Regex("[A-Za-z0-9_.-]+[.]pdf", RegexOption.IGNORE_CASE)))
            val source = File(target.cacheDir, sourceName).canonicalFile
            check(source.parentFile == target.cacheDir.canonicalFile && source.isFile && source.length() > 0L)
            val sourceHash = withContext(Dispatchers.IO) { sha256(source) }
            val sourcePages = renderAndCount(source)
            val fixture = EmulatorStorageFixture()
            val path = "sikorsky/manuals/qa-${fixture.id}.pdf"
            val localPath = "sikorsky/manuals/qa-$caseId.pdf"
            val manualId = "qa-$caseId"
            val local = ManualCache.localFileFor(context, manualId, localPath)
            check(!local.exists()) { "Download phase must begin without this manual in cache" }
            val retained = File(root, "prior-installation-data.sentinel").apply { writeText("retained-$caseId") }
            try {
                fixture.signIn()
                withContext(Dispatchers.IO) { fixture.upload(path, source.length(), sourceHash, "application/pdf", source::inputStream) }
                val downloaded = withTimeout(120_000) {
                    ManualUpdateManager.ensureManualCached(context, manualId, path, localPath, "QA authorized real manual")
                }
                assertEquals(local.canonicalPath, downloaded.canonicalPath)
                assertEquals(source.length(), downloaded.length())
                assertEquals(sourceHash, withContext(Dispatchers.IO) { sha256(downloaded) })
                assertEquals(sourcePages, renderAndCount(downloaded))
                assertEquals("retained-$caseId", retained.readText())
                receipt.writeText(JSONObject().put("manualId", manualId).put("remotePath", path)
                    .put("localPath", localPath).put("bytes", source.length()).put("sha256", sourceHash)
                    .put("pages", sourcePages).put("downloadProcessId", Process.myPid())
                    .put("downloadProcessStartedElapsedMs", Process.getStartElapsedRealtime())
                    .put("downloadedWithStorageSdk", true).put("verifiedAfterProcessRestart", false).toString(2))
            } finally {
                // The remote object and account disappear here: verify cannot silently redownload either one.
                withContext(Dispatchers.IO) { fixture.close() }
            }
        } else {
            check(receipt.isFile) { "Run the download phase first" }
            val saved = JSONObject(receipt.readText())
            assertNotEquals("Stop the application process between download and verify phases",
                saved.getLong("downloadProcessStartedElapsedMs"), Process.getStartElapsedRealtime())
            assertNull("Verify phase must run signed out; no remote fallback is authorized", FirebaseAuth.getInstance().currentUser)
            val connectivity = requireNotNull(target.getSystemService(ConnectivityManager::class.java))
            val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
            assertFalse("Disable device/emulator network before verify phase",
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            val manualId = saved.getString("manualId")
            val localPath = saved.getString("localPath")
            val cached = requireNotNull(ManualCache.getLocalIfExists(context, manualId, localPath))
            val opened = withTimeout(5_000) {
                ManualUpdateManager.ensureManualCached(context, manualId, saved.getString("remotePath"), localPath)
            }
            assertEquals(cached.canonicalPath, opened.canonicalPath)
            assertEquals(saved.getLong("bytes"), opened.length())
            assertEquals(saved.getString("sha256"), withContext(Dispatchers.IO) { sha256(opened) })
            assertEquals(saved.getInt("pages"), renderAndCount(opened))
            assertEquals("retained-$caseId", File(root, "prior-installation-data.sentinel").readText())
            assertFalse(root.walkTopDown().any { it.isFile && it.extension == "part" })
            saved.put("verifyProcessId", Process.myPid()).put("verifyProcessStartedElapsedMs", Process.getStartElapsedRealtime())
                .put("verifiedAfterProcessRestart", true).put("verifiedWithoutValidatedNetwork", true)
            receipt.writeText(saved.toString(2))
        }
        Unit
    }

    private fun renderAndCount(file: File): Int = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            assertTrue("Manual must contain a real PDF page", renderer.pageCount > 0)
            renderer.openPage(0).use { page ->
                assertTrue(page.width > 0 && page.height > 0)
                val bitmap = Bitmap.createBitmap(320, (320L * page.height / page.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    assertFalse(bitmap.isRecycled)
                } finally {
                    bitmap.recycle()
                }
            }
            renderer.pageCount
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
