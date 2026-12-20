package com.cabgon.blackhawk.perf

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.DisplayMetrics
import android.util.TypedValue
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.preflight.ChecklistStore
import com.cabgon.blackhawk.perf.baseline562.BaseInspectionPdfExporter as LegacyInspection
import com.cabgon.blackhawk.perf.baseline562.PdfExporter as LegacyPreflight
import com.cabgon.blackhawk.ui.pdf.BaseInspectionPdfExporter as CurrentInspection
import com.cabgon.blackhawk.ui.preflight.PdfExporter as CurrentPreflight
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Full render and PDF serialization from verified historical source and current production exporters. */
@RunWith(AndroidJUnit4::class)
class HistoricalPdfPerformanceTest {
    @Test fun comparesHistoricalAndCurrentFullPdfPipelinesWithEquivalentFixtures() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val target: Context = ApplicationProvider.getApplicationContext()
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val captureVisualPdf = InstrumentationRegistry.getArguments().getString("captureVisualPdf") == "true"
        val provenance = JSONObject(testContext.assets.open(PROVENANCE).bufferedReader().use { it.readText() })
        val expected = provenance.getJSONArray("records")
        for (index in 0 until expected.length()) {
            val record = expected.getJSONObject(index)
            val path = record.getString("path")
            if (path.endsWith(".kt")) {
                testContext.assets.open("perfbaseline/equivalence562/${path.substringAfterLast('/')}.original.txt").use {
                    assertEquals(record.getString("originalSha256"), sha256(it))
                }
            }
        }
        testContext.assets.open(BASELINE_WATERMARK).use {
            assertEquals("0a06c4cd74f715dbfac9e07c848d9f95d3181dba18c237dbe6db41862b083e55", sha256(it))
        }
        // Source-size mdpi is explicit: this does not silently recreate a potentially huge historical density upscale.
        val mdpi = target.createConfigurationContext(Configuration(target.resources.configuration).apply { densityDpi = 160 })
        val currentContext = object : ContextWrapper(target) {
            override fun getResources() = mdpi.resources
        }
        // This constructor is intentional: the test emulates the historical resource implementation.
        @Suppress("DEPRECATION")
        val legacyResources = object : Resources(mdpi.assets, mdpi.resources.displayMetrics, mdpi.resources.configuration) {
            override fun openRawResource(id: Int, value: TypedValue): InputStream {
                if (id != R.drawable.watermark_logo) return mdpi.resources.openRawResource(id, value)
                value.type = TypedValue.TYPE_STRING
                value.density = DisplayMetrics.DENSITY_DEFAULT
                value.string = "perfbaseline/watermark_logo.png"
                return testContext.assets.open(BASELINE_WATERMARK)
            }
        }
        val legacyContext = object : ContextWrapper(target) {
            override fun getResources() = legacyResources
        }
        val originalBitmap = requireNotNull(BitmapFactory.decodeResource(legacyResources, R.drawable.watermark_logo))
        try {
            assertEquals(2239, originalBitmap.width)
            assertEquals(2257, originalBitmap.height)
        } finally { originalBitmap.recycle() }
        val report = PerformanceMeasurements.report("full_pdf", provenance).apply {
            put("densityDpi", 160)
            put("fixture", "1001 inspection rows; shipped Preflight checklist; same header, signature and output policy")
            put("scope", "Complete render and serialization of verified 562 source versus current exporters; " +
                "historical API28 output path adapted to the current private Documents/FileProvider policy only. " +
                "Historical watermark decoded at original source dimensions at mdpi; density upscale is excluded.")
        }
        val samples = report.getJSONArray("samples")
        val checklist = ChecklistStore.loadPreflight(target)
        val signature = Bitmap.createBitmap(96, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val currentRows = (0..1000).map { index -> CurrentInspection.TableRow(index,
            listOf("Fixture $index: synthetic maintenance instruction for equivalent full PDF measurement", "OK", "QA", "01/01/2026"), true, "QA") }
        val legacyRows = currentRows.map { LegacyInspection.TableRow(it.index, it.cells, it.checked, it.participantLabel) }
        val currentHeader = CurrentInspection.InspectionHeader("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "TEST", "100")
        val legacyHeader = LegacyInspection.InspectionHeader("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "TEST", "100")
        val currentConfig = CurrentInspection.TableConfig(listOf(CurrentInspection.Column("Description", 36f), CurrentInspection.Column("State", 356f),
            CurrentInspection.Column("Actor", 414f), CurrentInspection.Column("Time", 490f)), descriptionColumnIndex = 0, subfolderName = "QA")
        val legacyConfig = LegacyInspection.TableConfig(currentConfig.columns.map { LegacyInspection.Column(it.title, it.x) }, descriptionColumnIndex = 0, subfolderName = "QA")
        val pageCounts = mutableMapOf<String, Int>()
        try {
            repeat(4) { iteration ->
                val order = if (iteration % 2 == 0) listOf("562", "5100") else listOf("5100", "562")
                for (implementation in order) {
                    for (flow in listOf("inspection", "preflight")) {
                        val name = "qa-equivalence-$implementation-$flow-${UUID.randomUUID()}"
                        var result: Uri? = null
                        val sample = PerformanceMeasurements.measure("$implementation-$flow", iteration) {
                            result = if (flow == "inspection") {
                                if (implementation == "562") LegacyInspection.exportInspection(legacyContext, name, legacyHeader, legacyRows, legacyConfig,
                                    R.drawable.watermark_logo, headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
                                else CurrentInspection.exportInspection(currentContext, name, currentHeader, currentRows, currentConfig,
                                    R.drawable.watermark_logo, headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
                            } else {
                                if (implementation == "562") LegacyPreflight.exportPreflight(legacyContext, name,
                                    LegacyPreflight.Header("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "100", "40", "TEST"),
                                    checklist, emptyMap(), "QA signature", R.drawable.watermark_logo, headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
                                else CurrentPreflight.exportPreflight(currentContext, name,
                                    CurrentPreflight.Header("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "100", "40", "TEST"),
                                    checklist, emptyMap(), "QA signature", R.drawable.watermark_logo, headerLogoResId = R.drawable.uh60_header, signatureBitmap = signature)
                            }
                        }
                        assertNotNull("$implementation/$flow failed to export", result)
                        val uri = requireNotNull(result)
                        try {
                            target.contentResolver.openFileDescriptor(uri, "r")!!.use { descriptor ->
                                sample.put("fileBytes", descriptor.statSize)
                                PdfRenderer(descriptor).use { renderer ->
                                    assertTrue(renderer.pageCount > 0)
                                    sample.put("pageCount", renderer.pageCount)
                                    pageCounts[flow]?.let { assertEquals("Equivalent pagination required", it, renderer.pageCount) }
                                    pageCounts[flow] = renderer.pageCount
                                    for (pageIndex in listOf(0, renderer.pageCount - 1).distinct()) {
                                        renderer.openPage(pageIndex).use { page ->
                                            assertEquals(595, page.width)
                                            assertEquals(842, page.height)
                                            val preview = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888)
                                            try { page.render(preview, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                                            finally { preview.recycle() }
                                        }
                                    }
                                }
                            }
                            assertFalse("The caller owns the signature", signature.isRecycled)
                            if (captureVisualPdf && implementation == "5100" && iteration == 1) {
                                val visual = File(target.filesDir, "qavisual/current-$flow.pdf").apply { parentFile!!.mkdirs() }
                                target.contentResolver.openInputStream(uri)!!.use { input -> visual.outputStream().use { input.copyTo(it) } }
                                File(visual.parentFile, "current-$flow-receipt.json").writeText(JSONObject().put("implementation", implementation).put("flow", flow)
                                    .put("iteration", iteration).put("outsideMeasurement", true).put("file", visual.name).put("bytes", visual.length())
                                    .put("sha256", visual.inputStream().use(::sha256)).put("pageCount", sample.getInt("pageCount")).toString(2))
                            }
                            samples.put(sample)
                        } finally { target.contentResolver.delete(uri, null, null) }
                    }
                }
            }
            assertEquals(16, samples.length())
            report.put("completed", true)
        } finally {
            signature.recycle()
            PerformanceMeasurements.save(target, "perf-equivalence-pdf.json", report)
        }
    }

    private fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        private const val BASELINE_WATERMARK = "perfbaseline/watermark_logo_head712e83f.png"
        private const val PROVENANCE = "perfbaseline/equivalence562/provenance.json"
    }
}
