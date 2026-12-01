package com.cabgon.blackhawk.ui.pdf

internal enum class PdfOpenOrigin {
    MANUAL,
    PART_SEARCH,
    AI_QUERY,
}

internal object PdfOpenLoadingPolicy {
    fun shouldShowLoading(origin: PdfOpenOrigin): Boolean =
        origin == PdfOpenOrigin.PART_SEARCH || origin == PdfOpenOrigin.AI_QUERY
}
