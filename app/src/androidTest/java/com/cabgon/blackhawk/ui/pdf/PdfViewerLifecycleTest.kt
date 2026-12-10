package com.cabgon.blackhawk.ui.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.pdf.ExperimentalPdfApi
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.ui.widgets.PdfViewerTestActivity
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Real AndroidX fragment/service rendering, independent of authentication and downloaded manuals. */
@OptIn(ExperimentalPdfApi::class)
@RunWith(AndroidJUnit4::class)
class PdfViewerLifecycleTest {
    @Test fun sikorskyFilenameWithSpacesRendersRequestedPageAfterRecreation() = withFixtures { files ->
        ActivityScenario.launch<PdfViewerTestActivity>(viewerIntent(files[0], page1 = 2)).use { scenario ->
            awaitRenderedPage(scenario, files[0], page1 = 2, fixtureIndex = 0)
            var oldView: Any? = null
            scenario.onActivity { oldView = it.pdfView }
            scenario.recreate()
            awaitRenderedPage(scenario, files[0], page1 = 2, fixtureIndex = 0)
            scenario.onActivity { assertNotSame("Recreation must render through a new PdfView", oldView, it.pdfView) }
        }
    }

    @Test fun alternatingSikorskyAndIadsDocumentsRenderAcrossRepeatedOpenClose() = withFixtures { files ->
        repeat(3) {
            files.forEachIndexed { fixtureIndex, file ->
                val page1 = fixtureIndex + 2
                ActivityScenario.launch<PdfViewerTestActivity>(viewerIntent(file, page1)).use { scenario ->
                    awaitRenderedPage(scenario, file, page1, fixtureIndex)
                }
            }
        }
    }

    @Test fun rapidOpenCloseDoesNotPreventNextViewerFromRendering() = withFixtures { files ->
        repeat(10) { index ->
            // Close as soon as launch reaches RESUMED, without waiting for the asynchronous PDF load.
            ActivityScenario.launch<PdfViewerTestActivity>(viewerIntent(files[index % files.size], 2)).close()
        }
        ActivityScenario.launch<PdfViewerTestActivity>(viewerIntent(files[1], page1 = 3)).use { scenario ->
            awaitRenderedPage(scenario, files[1], page1 = 3, fixtureIndex = 1)
        }
    }

    private fun awaitRenderedPage(
        scenario: ActivityScenario<PdfViewerTestActivity>,
        file: File,
        page1: Int,
        fixtureIndex: Int
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val deadline = SystemClock.uptimeMillis() + 30_000L
        var lastState = "PdfView not created"
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            scenario.onActivity { activity ->
                val view = activity.pdfView ?: return@onActivity
                val document = view.pdfDocument
                val firstPage = view.firstVisiblePage
                val visibleCount = view.visiblePagesCount
                val targetVisible = page1 - 1 in firstPage until firstPage + visibleCount
                lastState = "uri=${document?.uri}, pages=${document?.pageCount}, firstContent=${activity.hasRenderedContent}, " +
                    "visible=$firstPage+$visibleCount, size=${view.width}x${view.height}"
                if (document != null && document.uri == expectedUri && activity.hasRenderedContent && targetVisible &&
                    view.isShown && view.width > 0 && view.height > 0
                ) {
                    assertEquals("The actual fragment must load all fixture pages", 3, document.pageCount)
                    // A populated page count/viewport can still display a blank PDF. Verify pixels
                    // drawn by the actual PdfView against a marker unique to this document/page.
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                        view.draw(canvas)
                        ready = containsMarker(bitmap, markerColor(fixtureIndex, page1))
                    } finally {
                        bitmap.recycle()
                    }
                    if (!ready) lastState += ", target page marker not painted"
                }
            }
            if (ready) return
            SystemClock.sleep(50)
        }
        fail("PDF must render visible page $page1 of ${file.name}; $lastState")
    }

    private fun containsMarker(bitmap: Bitmap, color: Int): Boolean {
        var matches = 0
        for (y in 0 until bitmap.height step 8) {
            for (x in 0 until bitmap.width step 8) {
                val pixel = bitmap.getPixel(x, y)
                if (abs(Color.red(pixel) - Color.red(color)) <= 12 &&
                    abs(Color.green(pixel) - Color.green(color)) <= 12 &&
                    abs(Color.blue(pixel) - Color.blue(color)) <= 12
                ) {
                    if (++matches >= 30) return true
                }
            }
        }
        return false
    }

    private fun viewerIntent(file: File, page1: Int): Intent =
        Intent(ApplicationProvider.getApplicationContext(), PdfViewerTestActivity::class.java).apply {
            putExtra(PdfViewerTestActivity.EXTRA_FILE_PATH, file.absolutePath)
            putExtra(PdfViewerTestActivity.EXTRA_START_PAGE, page1)
            putExtra(PdfViewerTestActivity.EXTRA_QUERY, "PN-70070-20001")
        }

    private fun withFixtures(block: (List<File>) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "pdf-viewer-lifecycle-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val files = listOf("Capitulo 1 Seccion II.pdf", "R00006-1-1520-237.pdf")
                .mapIndexed { index, name -> File(directory, name).also { createPdf(it, index) } }
            block(files)
        } finally {
            check(directory.deleteRecursively())
        }
    }

    private fun createPdf(file: File, fixtureIndex: Int) {
        val document = PdfDocument()
        try {
            for (page1 in 1..3) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(612, 792, page1).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawText("PN-70070-20001 | ${file.name} | page $page1", 30f, 65f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 14f })
                page.canvas.drawRect(60f, 130f, 552f, 650f,
                    Paint().apply { color = markerColor(fixtureIndex, page1) })
                document.finishPage(page)
            }
            file.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
    }

    private fun markerColor(fixtureIndex: Int, page1: Int): Int =
        if (fixtureIndex == 0) Color.rgb(150 + page1 * 20, 28, 180 - page1 * 15)
        else Color.rgb(22, 100 + page1 * 25, 30 + page1 * 15)
}
