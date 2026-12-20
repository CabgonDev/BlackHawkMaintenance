package com.cabgon.blackhawk.ui.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryImagePreparationTest {
    @Test fun nativeWebpRetainsItsRealOriginalAndProducesJpegThumbnail() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = File.createTempFile("gallery-native-", ".webp", context.cacheDir)
        val bitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        try {
            val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.valueOf("WEBP")
            }
            file.outputStream().use { assertTrue(bitmap.compress(webpFormat, 90, it)) }
            val header = file.inputStream().use { input -> ByteArray(12).also { assertEquals(12, input.read(it)) } }
            assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(header, 8, 4, Charsets.US_ASCII))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            assertEquals("image/webp", context.contentResolver.getType(uri))
            val prepared = GalleryMediaValidator.prepareImageFromUri(context, uri)
            assertEquals("image/webp", prepared.mimeType)
            assertEquals("webp", prepared.extension)
            assertEquals(uri, prepared.uri)
            assertNull(prepared.imageBytes)
            assertEquals(file.length(), prepared.sizeBytes)
            val thumb = requireNotNull(prepared.thumbBytes)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(thumb, 0, thumb.size, bounds)
            assertEquals("image/jpeg", bounds.outMimeType)
            assertEquals(320, bounds.outWidth)
            assertEquals(320, bounds.outHeight)
        } finally { bitmap.recycle(); file.delete() }
    }

    @Test fun realHeicIsDecodedAndReencodedToAnAllowedImageFormat() {
        val context: Context = ApplicationProvider.getApplicationContext()
        // A real ContentProvider supplies the declared image MIME independently
        // of Android 28's incomplete file-extension table; encoded bytes stay HEIC.
        val directory = File(context.cacheDir, "gallery_heic_fixture").apply { mkdirs() }
        val file = File(directory, "${UUID.randomUUID()}.heic")
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("gallery/qa-color-bars.heic").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            val sourceBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, sourceBounds)
            assertEquals(128, sourceBounds.outWidth)
            assertEquals(96, sourceBounds.outHeight)
            assertTrue(sourceBounds.outMimeType in setOf("image/heif", "image/heic"))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.qaheicprovider", file)
            assertTrue("FileProvider MIME: ${context.contentResolver.getType(uri)}",
                context.contentResolver.getType(uri) in setOf("image/heif", "image/heic"))
            val prepared = GalleryMediaValidator.prepareImageFromUri(context, uri)
            assertNull(prepared.uri)
            assertTrue(prepared.mimeType in setOf("image/jpeg", "image/png"))
            assertTrue(prepared.extension in setOf("jpg", "png"))
            assertTrue(prepared.displayName.endsWith(".${prepared.extension}"))
            val bytes = requireNotNull(prepared.imageBytes)
            val outputBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, outputBounds)
            assertEquals(prepared.mimeType, outputBounds.outMimeType)
            assertEquals(128, outputBounds.outWidth)
            assertEquals(96, outputBounds.outHeight)
            assertEquals(bytes.size.toLong(), prepared.sizeBytes)
            assertNotNull(prepared.thumbBytes)
        } finally { file.delete() }
    }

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
