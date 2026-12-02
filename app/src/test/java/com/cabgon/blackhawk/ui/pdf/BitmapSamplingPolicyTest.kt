package com.cabgon.blackhawk.ui.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BitmapSamplingPolicyTest {
    @Test fun largeResourceIsBoundedBeforeAllocationWithoutDensityUpscaling() {
        val plan = BitmapSamplingPolicy.plan(6000, 4000)!!

        assertEquals(16, plan.inSampleSize)
        assertFalse(plan.inScaled)
        assertEquals(375, 6000 / plan.inSampleSize)
        assertEquals(250, 4000 / plan.inSampleSize)
    }

    @Test fun panoramicAndPortraitResourcesAreBoundedByTheirLongestSide() {
        assertEquals(16, BitmapSamplingPolicy.plan(8000, 80)!!.inSampleSize)
        assertEquals(16, BitmapSamplingPolicy.plan(80, 8000)!!.inSampleSize)
    }

    @Test fun smallResourcesRetainTheirOriginalPixels() {
        assertEquals(1, BitmapSamplingPolicy.plan(130, 80)!!.inSampleSize)
        assertEquals(1, BitmapSamplingPolicy.plan(720, 720)!!.inSampleSize)
        assertEquals(2, BitmapSamplingPolicy.plan(721, 720)!!.inSampleSize)
    }

    @Test fun invalidBoundsDoNotProceedToPixelDecode() {
        assertNull(BitmapSamplingPolicy.plan(0, 100))
        assertNull(BitmapSamplingPolicy.plan(100, -1))
    }

    @Test fun hugeDimensionsCannotOverflowTheSamplingLoop() {
        assertEquals(4194304, BitmapSamplingPolicy.plan(Int.MAX_VALUE, Int.MAX_VALUE)!!.inSampleSize)
    }
}
