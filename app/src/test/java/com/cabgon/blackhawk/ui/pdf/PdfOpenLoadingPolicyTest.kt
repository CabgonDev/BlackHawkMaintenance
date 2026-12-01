package com.cabgon.blackhawk.ui.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfOpenLoadingPolicyTest {
    @Test
    fun queryAndPartSearchOpeningsShowThePdfLoadingFlow() {
        assertTrue(PdfOpenLoadingPolicy.shouldShowLoading(PdfOpenOrigin.AI_QUERY))
        assertTrue(PdfOpenLoadingPolicy.shouldShowLoading(PdfOpenOrigin.PART_SEARCH))
    }

    @Test
    fun directManualOpenDoesNotShowSearchLoadingFlow() {
        assertFalse(PdfOpenLoadingPolicy.shouldShowLoading(PdfOpenOrigin.MANUAL))
    }
}
