package com.cabgon.blackhawk.perf

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.os.Trace
import com.cabgon.blackhawk.BuildConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

/** Instrumentation-only observations: sampled heaps are not exact allocation peaks. */
internal object PerformanceMeasurements {
    fun report(flow: String, provenance: JSONObject): JSONObject = JSONObject().apply {
        put("flow", flow)
        put("baselineRevision", "712e83f57c99ff40d5dc9ec25219405a65199bda")
        put("versionCode", BuildConfig.VERSION_CODE)
        put("variant", BuildConfig.FIREBASE_ENVIRONMENT)
        put("deviceModel", Build.MODEL)
        put("api", Build.VERSION.SDK_INT)
        put("capturedAtEpochMillis", System.currentTimeMillis())
        put("provenance", provenance)
        put("warmupPairs", 1)
        put("measuredPairs", 3)
        put("completed", false)
        put("samples", JSONArray())
        put("limits", "Same process, device, dependencies and fixture; one warmup per implementation, " +
            "alternating order, GC requested before each sample. Sampled heap maxima are observations at " +
            "10ms intervals, not guaranteed peaks or leak evidence. No timing assertion is used.")
    }

    fun measure(label: String, iteration: Int, action: () -> Unit): JSONObject {
        System.gc()
        System.runFinalization()
        System.gc()
        val before = memory()
        val sampling = AtomicBoolean(true)
        val peakJava = AtomicLong(before.getLong("javaUsedBytes"))
        val peakNative = AtomicLong(before.getLong("nativeAllocatedBytes"))
        val sampler = Thread({
            while (sampling.get()) {
                val runtime = Runtime.getRuntime()
                peakJava.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory()) { prior, next -> maxOf(prior, next) }
                peakNative.accumulateAndGet(Debug.getNativeHeapAllocatedSize()) { prior, next -> maxOf(prior, next) }
                try { Thread.sleep(10) } catch (_: InterruptedException) { break }
            }
        }, "bhm-perf-heap-sampler").apply { isDaemon = true; start() }
        val start = SystemClock.elapsedRealtimeNanos()
        val cpuStart = android.os.Process.getElapsedCpuTime()
        var end: Long
        var cpuEnd: Long
        Trace.beginSection("BHM-perf-$label")
        try {
            action()
        } finally {
            end = SystemClock.elapsedRealtimeNanos()
            cpuEnd = android.os.Process.getElapsedCpuTime()
            Trace.endSection()
            sampling.set(false)
            sampler.interrupt()
            sampler.join(1000)
        }
        val elapsed = end - start
        val cpuMs = cpuEnd - cpuStart
        val after = memory()
        return JSONObject().apply {
            put("implementation", label)
            put("iteration", iteration)
            put("warmup", iteration == 0)
            put("elapsedNanos", elapsed)
            put("processCpuMillis", cpuMs)
            put("before", before)
            put("after", after)
            put("sampledPeakJavaUsedBytes", maxOf(peakJava.get(), after.getLong("javaUsedBytes")))
            put("sampledPeakNativeAllocatedBytes", maxOf(peakNative.get(), after.getLong("nativeAllocatedBytes")))
        }
    }

    fun save(context: Context, name: String, report: JSONObject) {
        File(context.cacheDir, name).writeText(report.toString(2))
    }

    private fun memory(): JSONObject {
        val info = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return JSONObject().apply {
            put("javaUsedBytes", runtime.totalMemory() - runtime.freeMemory())
            put("nativeAllocatedBytes", Debug.getNativeHeapAllocatedSize())
            put("totalPssKb", info.totalPss)
            put("nativePssKb", info.nativePss)
            put("dalvikPssKb", info.dalvikPss)
        }
    }
}
