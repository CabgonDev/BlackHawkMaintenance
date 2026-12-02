package com.cabgon.blackhawk.ui.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryImagePreparationTest {
    @Test fun transparentGifIsActuallyConvertedToPngWithoutLosingAlpha() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = File.createTempFile("gallery-transparent-", ".gif", context.cacheDir)
        try {
            // A real one-pixel transparent GIF89a with an explicit LZW end code.
            file.writeBytes(Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAICRAEAOw==", Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            assertEquals("image/gif", context.contentResolver.getType(uri))
            val prepared = GalleryMediaValidator.prepareImageFromUri(context, uri)
            assertEquals("image/png", prepared.mimeType)
            assertEquals("png", prepared.extension)
            assertTrue(prepared.displayName.endsWith(".png"))
            assertNull(prepared.uri)
            val bytes = requireNotNull(prepared.imageBytes)
            assertEquals(bytes.size.toLong(), prepared.sizeBytes)
            val options = BitmapFactory.Options()
            val decoded = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            try {
                assertEquals("image/png", options.outMimeType)
                assertTrue(decoded.hasAlpha())
                assertEquals(0, Color.alpha(decoded.getPixel(0, 0)))
            } finally { decoded.recycle() }
        } finally { file.delete() }
    }

    @Test fun nativeTransparentPngKeepsItsOriginalAndOpaqueBitmapUsesJpeg() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = File.createTempFile("gallery-native-", ".png", context.cacheDir)
        val transparent = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.TRANSPARENT) }
        val opaque = Bitmap.createBitmap(2, 2, Bitmap.Config.RGB_565).apply { eraseColor(Color.RED) }
        try {
            file.outputStream().use { assertTrue(transparent.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val native = GalleryMediaValidator.prepareImageFromUri(context, uri)
            assertEquals("image/png", native.mimeType)
            assertEquals("png", native.extension)
            assertEquals(uri, native.uri)
            assertNull(native.imageBytes)
            val converted = GalleryMediaValidator.prepareImageFromBitmap(opaque)
            assertEquals("image/jpeg", converted.mimeType)
            assertEquals("jpg", converted.extension)
            assertFalse(opaque.isRecycled)
            val bytes = requireNotNull(converted.imageBytes)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            assertEquals("image/jpeg", options.outMimeType)
        } finally {
            transparent.recycle()
            opaque.recycle()
            file.delete()
        }
    }
}
