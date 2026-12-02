package com.cabgon.blackhawk.ui.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.preflight.ChecklistStore
import com.cabgon.blackhawk.ui.preflight.PdfExporter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PdfExportMemoryTest {
    @Test fun largeInspectionAndPreflightKeepA4DimensionsAndCallerOwnedSignature() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val context: Context = ApplicationProvider.getApplicationContext()
        val signature = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val id = UUID.randomUUID().toString()
        val uris = mutableListOf<android.net.Uri>()
        try {
            val rows = (0..1000).map { index -> BaseInspectionPdfExporter.TableRow(
                index, listOf("Fixture $index: synthetic maintenance instruction for memory validation", "OK", "QA", "01/01/2026"),
                checked = true, participantLabel = "QA"
            ) }
            val inspection = BaseInspectionPdfExporter.exportInspection(context, "qa-inspection-$id",
                BaseInspectionPdfExporter.InspectionHeader("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "TEST", "100"),
                rows, BaseInspectionPdfExporter.TableConfig(listOf(
                    BaseInspectionPdfExporter.Column("Description", 36f), BaseInspectionPdfExporter.Column("State", 356f),
                    BaseInspectionPdfExporter.Column("Actor", 414f), BaseInspectionPdfExporter.Column("Time", 490f)
                ), descriptionColumnIndex = 0, subfolderName = "QA"), watermarkResId = R.drawable.watermark_logo,
                headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
            assertNotNull(inspection)
            uris += inspection!!
            assertEquals("content", inspection.scheme)
            context.contentResolver.openFileDescriptor(inspection, "r")!!.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    assertTrue(renderer.pageCount > 1)
                    renderer.openPage(0).use { page -> assertEquals(595, page.width); assertEquals(842, page.height) }
                }
            }
            assertFalse(signature.isRecycled)

            val preflight = PdfExporter.exportPreflight(context, "qa-preflight-$id",
                PdfExporter.Header("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "100", "40", "TEST"),
                ChecklistStore.loadPreflight(context), emptyMap(), "QA signature", watermarkResId = R.drawable.watermark_logo,
                headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
            assertNotNull(preflight)
            uris += preflight!!
            assertEquals("content", preflight.scheme)
            context.contentResolver.openFileDescriptor(preflight, "r")!!.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    assertTrue(renderer.pageCount > 0)
                    renderer.openPage(0).use { page -> assertEquals(595, page.width); assertEquals(842, page.height) }
                }
            }
            assertFalse(signature.isRecycled)
        } finally {
            uris.forEach { context.contentResolver.delete(it, null, null) }
            signature.recycle()
        }
    }
}
