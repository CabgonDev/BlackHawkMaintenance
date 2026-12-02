package com.cabgon.blackhawk.ui.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.preflight.ChecklistStore
import com.cabgon.blackhawk.ui.preflight.PdfExporter
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Measured allocations, not an estimated density multiplier or a simulated OOM. */
@RunWith(AndroidJUnit4::class)
class BitmapDecodeMemoryTest {
    @Test fun recordsOriginalAndSampledArtworkMemoryAndCurrentPdfExportTimes() {
        assumeTrue(BuildConfig.FIREBASE_ENVIRONMENT != "prod")
        val context: Context = ApplicationProvider.getApplicationContext()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val samples = JSONArray()
        val report = JSONObject().apply {
            put("baselineRevision", "712e83f")
            put("baselineAssetSha256", "0a06c4cd74f715dbfac9e07c848d9f95d3181dba18c237dbe6db41862b083e55")
            put("baselineDimensions", "2239x2257")
            put("deviceModel", Build.MODEL)
            put("api", Build.VERSION.SDK_INT)
            put("densityDpi", context.resources.displayMetrics.densityDpi)
            put("versionCode", BuildConfig.VERSION_CODE)
            put("scope", "Actual bitmap allocations before/after sampling; PDF timings describe current exporters only. " +
                "The original asset is decoded at source size without the historical drawable density upscale. " +
                "PSS snapshots are process observations, not peak allocation measurements. No OOM is induced.")
            put("samples", samples)
        }
        try {
            repeat(3) { iteration ->
                val original = measureBitmap(samples, "original_asset_full", iteration) {
                    instrumentation.context.assets.open(BASELINE_ASSET).use { input ->
                        requireNotNull(BitmapFactory.decodeStream(input))
                    }
                }
                val sampled = measureBitmap(samples, "original_asset_sampled", iteration) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
                    instrumentation.context.assets.open(BASELINE_ASSET).use { BitmapFactory.decodeStream(it, null, bounds) }
                    val plan = requireNotNull(BitmapSamplingPolicy.plan(bounds.outWidth, bounds.outHeight))
                    instrumentation.context.assets.open(BASELINE_ASSET).use { input ->
                        requireNotNull(BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                            inSampleSize = plan.inSampleSize; inScaled = plan.inScaled
                        }))
                    }
                }
                val shipped = measureBitmap(samples, "current_resource_sampled", iteration) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
                    BitmapFactory.decodeResource(context.resources, R.drawable.watermark_logo, bounds)
                    val plan = requireNotNull(BitmapSamplingPolicy.plan(bounds.outWidth, bounds.outHeight))
                    requireNotNull(BitmapFactory.decodeResource(context.resources, R.drawable.watermark_logo,
                        BitmapFactory.Options().apply { inSampleSize = plan.inSampleSize; inScaled = plan.inScaled }))
                }
                assertTrue("Sampling the original artwork must reduce live pixel allocation", sampled < original)
                assertTrue("The shipped artwork must stay below the original allocation", shipped < original)
            }

            val checklist = ChecklistStore.loadPreflight(context)
            val rows = (0..1000).map { index -> BaseInspectionPdfExporter.TableRow(index,
                listOf("Fixture $index: synthetic maintenance instruction for memory validation", "OK", "QA", "01/01/2026"),
                checked = true, participantLabel = "QA") }
            val header = BaseInspectionPdfExporter.InspectionHeader("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "TEST", "100")
            val config = BaseInspectionPdfExporter.TableConfig(listOf(
                BaseInspectionPdfExporter.Column("Description", 36f), BaseInspectionPdfExporter.Column("State", 356f),
                BaseInspectionPdfExporter.Column("Actor", 414f), BaseInspectionPdfExporter.Column("Time", 490f)
            ), descriptionColumnIndex = 0, subfolderName = "QA")
            repeat(3) { iteration ->
                measurePdf(context, samples, "current_inspection_1001_rows", iteration) { name ->
                    BaseInspectionPdfExporter.exportInspection(context, name, header, rows, config,
                        watermarkResId = R.drawable.watermark_logo, headerLogoResId = R.drawable.uh60_header)
                }
                measurePdf(context, samples, "current_preflight", iteration) { name ->
                    PdfExporter.exportPreflight(context, name,
                        PdfExporter.Header("QA", "01/01/2026", "12:00", "FIXTURE", "TECH", "QA", "Fixture", "100", "40", "TEST"),
                        checklist, emptyMap(), "QA signature", watermarkResId = R.drawable.watermark_logo,
                        headerLogoResId = R.drawable.uh60_header)
                }
            }
        } finally {
            val output = File(context.cacheDir, "pdf-memory-benchmark.json")
            output.writeText(report.toString(2))
            Log.i("BhmPdfMemory", "report=${output.name}; samples=${samples.length()}")
        }
    }

    private fun measureBitmap(samples: JSONArray, label: String, iteration: Int, decode: () -> Bitmap): Int {
        requestGc()
        val before = memory()
        val started = SystemClock.elapsedRealtimeNanos()
        val cpuStarted = Debug.threadCpuTimeNanos()
        val bitmap = decode()
        val elapsed = SystemClock.elapsedRealtimeNanos() - started
        val cpu = Debug.threadCpuTimeNanos() - cpuStarted
        try {
            val allocation = bitmap.allocationByteCount
            samples.put(JSONObject().apply {
                put("flow", label); put("iteration", iteration)
                put("elapsedNanos", elapsed); put("cpuNanos", cpu)
                put("width", bitmap.width); put("height", bitmap.height)
                put("allocationBytes", allocation)
                put("before", before); put("whileBitmapLive", memory())
            })
            if (label != "original_asset_full") assertTrue(bitmap.width <= 720 && bitmap.height <= 720)
            return allocation
        } finally { bitmap.recycle(); requestGc() }
    }

    private fun measurePdf(context: Context, samples: JSONArray, label: String, iteration: Int, export: (String) -> Uri?) {
        requestGc()
        val before = memory()
        val started = SystemClock.elapsedRealtimeNanos()
        val cpuStarted = Debug.threadCpuTimeNanos()
        val uri = requireNotNull(export("qa-benchmark-${UUID.randomUUID()}"))
        val elapsed = SystemClock.elapsedRealtimeNanos() - started
        val cpu = Debug.threadCpuTimeNanos() - cpuStarted
        try {
            val sample = JSONObject().apply {
                put("flow", label); put("iteration", iteration)
                put("elapsedNanos", elapsed); put("cpuNanos", cpu)
                put("before", before); put("afterExport", memory())
            }
            context.contentResolver.openFileDescriptor(uri, "r")!!.use { descriptor ->
                sample.put("fileBytes", descriptor.statSize)
                PdfRenderer(descriptor).use { renderer ->
                    sample.put("pageCount", renderer.pageCount)
                    assertTrue(renderer.pageCount > 0)
                    renderer.openPage(0).use { page -> assertEquals(595, page.width); assertEquals(842, page.height) }
                }
            }
            samples.put(sample)
        } finally { context.contentResolver.delete(uri, null, null); requestGc() }
    }

    private fun memory(): JSONObject {
        val details = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return JSONObject().apply {
            put("javaUsedBytes", runtime.totalMemory() - runtime.freeMemory())
            put("nativeAllocatedBytes", Debug.getNativeHeapAllocatedSize())
            put("dalvikPssKb", details.dalvikPss)
            put("nativePssKb", details.nativePss)
            put("totalPssKb", details.totalPss)
        }
    }

    private fun requestGc() { System.gc(); System.runFinalization(); System.gc() }

    companion object { private const val BASELINE_ASSET = "perfbaseline/watermark_logo_head712e83f.png" }
}
