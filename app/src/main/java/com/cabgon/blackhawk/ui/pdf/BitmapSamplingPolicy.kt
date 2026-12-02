package com.cabgon.blackhawk.ui.pdf

/** Pixel bounds for PDF artwork; PDF drawing rectangles determine physical size. */
internal object BitmapSamplingPolicy {
    // The largest destination is the 357pt watermark. Keep roughly 2 pixels per point.
    private const val MAX_DIMENSION = 720

    data class Plan(val inSampleSize: Int, val inScaled: Boolean = false)

    fun plan(sourceWidth: Int, sourceHeight: Int): Plan? {
        if (sourceWidth <= 0 || sourceHeight <= 0) return null
        var sample = 1
        while (sourceWidth / sample > MAX_DIMENSION || sourceHeight / sample > MAX_DIMENSION) {
            sample *= 2
        }
        return Plan(sample)
    }
}
