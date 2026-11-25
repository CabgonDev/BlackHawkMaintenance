package com.cabgon.blackhawk.ui.gallery

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryDeletionPolicyTest {
    private val paths = GalleryDeletionPolicy.Paths(
        "gallery/originals/item.png", "gallery/thumbs/item.jpg", "gallery/display/item.jpg"
    )

    @Test fun partialFailureThenRetryHandlesAbsentOriginal() {
        val objects = mutableSetOf(paths.original, paths.thumbnail!!, paths.display!!)
        var finished = false
        assertThrows(IOException::class.java) {
            runBlocking {
                GalleryDeletionPolicy.complete("item", paths, { path ->
                    if (path == paths.thumbnail) throw IOException("Network interrupted")
                    objects.remove(path)
                }, { finished = true })
            }
        }
        assertFalse(finished)
        assertFalse(objects.contains(paths.original))
        val alreadyAbsent = mutableListOf<String>()
        runBlocking {
            GalleryDeletionPolicy.complete("item", paths, { path ->
                if (!objects.remove(path)) alreadyAbsent.add(path)
            }, { finished = true })
        }
        assertEquals(listOf(paths.original), alreadyAbsent)
        assertTrue(finished)
        assertTrue(objects.isEmpty())
    }

    @Test fun permissionFailureAndCancellationPreserveTombstone() {
        for (error in listOf(SecurityException("Denied"), CancellationException("Closed"))) {
            var finished = false
            val thrown = assertThrows(error.javaClass) {
                runBlocking {
                    GalleryDeletionPolicy.complete("item", paths, { throw error }, { finished = true })
                }
            }
            assertTrue(thrown === error)
            assertFalse(finished)
        }
    }

    @Test fun aForeignOrMalformedPathPreventsEveryDelete() {
        for (bad in listOf("gallery/display/other.jpg", "gallery/display/item.jpg/other", "gallery/display/item../x")) {
            var calls = 0
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    GalleryDeletionPolicy.complete("item", paths.copy(display = bad), { calls++ }, { calls++ })
                }
            }
            assertEquals(0, calls)
        }
    }

    @Test fun legacyOriginalOnlyIsSupported() = runBlocking {
        val deleted = mutableListOf<String>()
        GalleryDeletionPolicy.complete("item", paths.copy(thumbnail = null, display = ""), { deleted.add(it) }, {})
        assertEquals(listOf(paths.original), deleted)
    }
}
