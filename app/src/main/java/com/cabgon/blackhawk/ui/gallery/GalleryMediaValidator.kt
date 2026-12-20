package com.cabgon.blackhawk.ui.gallery

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

object GalleryMediaValidator {

    private const val MAX_IMAGE_BYTES = 12L * 1024L * 1024L
    private const val MAX_VIDEO_BYTES = 40L * 1024L * 1024L
    private const val MAX_VIDEO_SECONDS = 30

    data class PreparedUpload(
        val mediaType: String,
        val mimeType: String,
        val sizeBytes: Long,
        val durationSec: Int,
        val extension: String,
        val uri: Uri? = null,
        val imageBytes: ByteArray? = null,
        val thumbBytes: ByteArray? = null,
        val displayName: String = "",
        val temporaryFile: File? = null
    )

    fun prepareImageFromUri(context: Context, uri: Uri): PreparedUpload {
        val resolver = context.contentResolver
        val mime = (resolver.getType(uri) ?: "").lowercase(Locale.US)
        val format = GalleryImageFormatPolicy.supportedSource(mime)

        val size = querySize(resolver, uri)
        if (size > 0L) {
            require(size <= MAX_IMAGE_BYTES) { "La imagen excede el límite permitido (12 MB)." }
        }

        val displayName = queryDisplayName(resolver, uri)
        if (format == null) {
            val bitmap = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    val largest = maxOf(info.size.width, info.size.height)
                    if (largest > 2048) {
                        decoder.setTargetSize(
                            (info.size.width.toLong() * 2048 / largest).toInt().coerceAtLeast(1),
                            (info.size.height.toLong() * 2048 / largest).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } catch (error: Exception) {
                throw IllegalArgumentException("No se pudo convertir esta imagen. Selecciona una imagen JPEG, PNG o WebP compatible.", error)
            }
            return try {
                prepareEncodedBitmap(bitmap, displayName)
            } finally {
                bitmap.recycle()
            }
        }
        val thumbBytes = GalleryThumbnailGenerator.createImageThumb(context, uri)

        return PreparedUpload(
            mediaType = GalleryItem.TYPE_IMAGE,
            mimeType = format.mimeType,
            sizeBytes = size,
            durationSec = 0,
            extension = format.extension,
            uri = uri,
            imageBytes = null,
            thumbBytes = thumbBytes,
            displayName = displayName
        )
    }

    fun prepareImageFromBitmap(bitmap: Bitmap): PreparedUpload =
        prepareEncodedBitmap(bitmap, "captura_${System.currentTimeMillis()}")

    private fun prepareEncodedBitmap(bitmap: Bitmap, displayName: String): PreparedUpload {
        val format = GalleryImageFormatPolicy.encodedBitmap(bitmap.hasAlpha())
        val out = ByteArrayOutputStream()
        check(bitmap.compress(if (format.extension == "png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, out)) {
            "No se pudo convertir la imagen seleccionada."
        }
        val bytes = out.toByteArray()

        require(bytes.size.toLong() <= MAX_IMAGE_BYTES) {
            "La imagen preparada excede el límite permitido (12 MB)."
        }

        val thumbBytes = GalleryThumbnailGenerator.createImageThumbFromBytes(bytes)

        return PreparedUpload(
            mediaType = GalleryItem.TYPE_IMAGE,
            mimeType = format.mimeType,
            sizeBytes = bytes.size.toLong(),
            durationSec = 0,
            extension = format.extension,
            uri = null,
            imageBytes = bytes,
            thumbBytes = thumbBytes,
            displayName = "${displayName.substringBeforeLast('.', displayName)}.${format.extension}"
        )
    }

    suspend fun prepareVideoFromUri(
        context: Context,
        uri: Uri,
        onProgressText: (String) -> Unit = {}
    ): PreparedUpload {
        val resolver = context.contentResolver
        val mime = (resolver.getType(uri) ?: "").lowercase(Locale.US)
        require(mime.startsWith("video/")) { "Solo se permiten videos." }

        val durationSec = readDurationSeconds(context, uri)
        require(durationSec in 1..MAX_VIDEO_SECONDS) {
            "El video debe durar máximo 30 segundos."
        }

        val originalSize = querySize(resolver, uri)
        val displayName = queryDisplayName(resolver, uri)

        val compressed = if (originalSize in 1..MAX_VIDEO_BYTES) {
            null
        } else {
            onProgressText("Optimizando video…")
            GalleryVideoCompressor.compressToFit(
                context = context,
                sourceUri = uri,
                displayName = displayName,
                onProgress = onProgressText
            )

        }

        try {
            currentCoroutineContext().ensureActive()
            val finalUri = compressed?.file?.let(Uri::fromFile) ?: uri
            val thumbBytes = GalleryThumbnailGenerator.createVideoThumb(context, finalUri)

            return PreparedUpload(
                mediaType = GalleryItem.TYPE_VIDEO,
                mimeType = "video/mp4",
                sizeBytes = compressed?.bytes ?: originalSize,
                durationSec = durationSec,
                extension = "mp4",
                uri = finalUri,
                thumbBytes = thumbBytes,
                displayName = displayName,
                temporaryFile = compressed?.file
            )
        } catch (error: Exception) {
            compressed?.file?.delete()
            throw error
        }
    }

    private fun readDurationSeconds(context: Context, uri: Uri): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val millis = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            ((millis + 999L) / 1000L).toInt()
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String {
        if (uri.scheme == "file") {
            return File(requireNotNull(uri.path)).name
        }

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                return c.getString(0).orEmpty()
            }
        }

        return uri.lastPathSegment.orEmpty()
    }

    private fun querySize(resolver: ContentResolver, uri: Uri): Long {
        if (uri.scheme == "file") {
            return runCatching { File(requireNotNull(uri.path)).length() }.getOrDefault(0L)
        }

        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                return c.getLong(0)
            }
        }

        return try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length.coerceAtLeast(0L)
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

}
