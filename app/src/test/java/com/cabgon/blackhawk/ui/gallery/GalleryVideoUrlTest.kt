package com.cabgon.blackhawk.ui.gallery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryVideoUrlTest {
    private val bucket = "test-gallery.firebasestorage.app"

    @Test
    fun acceptsTheConfiguredBucketOverHttps() {
        val url = "https://firebasestorage.googleapis.com/v0/b/$bucket/o/gallery%2Fclip.mp4?alt=media&token=test"

        assertTrue(isGalleryVideoUrlAllowed(url, bucket))
    }

    @Test
    fun rejectsOtherHostsBucketsAndSchemes() {
        listOf(
            "https://example.com/v0/b/$bucket/o/gallery%2Fclip.mp4",
            "https://firebasestorage.googleapis.com/v0/b/another-bucket/o/gallery%2Fclip.mp4",
            "https://firebasestorage.googleapis.com:444/v0/b/$bucket/o/gallery%2Fclip.mp4",
            "https://firebasestorage.googleapis.com/v0/b/$bucket/o/",
            "http://firebasestorage.googleapis.com/v0/b/$bucket/o/gallery%2Fclip.mp4",
            "file:///clip.mp4"
        ).forEach { url -> assertFalse(url, isGalleryVideoUrlAllowed(url, bucket)) }
    }
}
