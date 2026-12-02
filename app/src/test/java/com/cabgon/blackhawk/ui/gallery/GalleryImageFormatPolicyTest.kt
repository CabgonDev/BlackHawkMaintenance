package com.cabgon.blackhawk.ui.gallery

import org.junit.Assert.*
import org.junit.Test

class GalleryImageFormatPolicyTest {
    @Test fun nativeImagesUseMatchingCanonicalMimeAndExtension() {
        assertEquals(GalleryImageFormatPolicy.Format("image/jpeg", "jpg"), GalleryImageFormatPolicy.supportedSource(" IMAGE/JPG ; charset=binary"))
        assertEquals(GalleryImageFormatPolicy.Format("image/png", "png"), GalleryImageFormatPolicy.supportedSource("image/png"))
        assertEquals(GalleryImageFormatPolicy.Format("image/webp", "webp"), GalleryImageFormatPolicy.supportedSource("image/webp"))
    }

    @Test fun additionalPickerFormatsRequireConversionRatherThanRelabeling() {
        for (mime in listOf("image/gif", "image/heic", "image/heif", "image/avif")) {
            assertNull(mime, GalleryImageFormatPolicy.supportedSource(mime))
        }
        assertThrows(IllegalArgumentException::class.java) { GalleryImageFormatPolicy.supportedSource("video/mp4") }
        assertThrows(IllegalArgumentException::class.java) { GalleryImageFormatPolicy.supportedSource("") }
    }

    @Test fun transparentBitmapConversionUsesALosslessAlphaCapableFormat() {
        assertEquals(GalleryImageFormatPolicy.Format("image/png", "png"), GalleryImageFormatPolicy.encodedBitmap(true))
        assertEquals(GalleryImageFormatPolicy.Format("image/jpeg", "jpg"), GalleryImageFormatPolicy.encodedBitmap(false))
    }
}
