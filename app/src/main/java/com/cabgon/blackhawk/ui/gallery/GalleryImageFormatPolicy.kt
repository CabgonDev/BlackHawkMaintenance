package com.cabgon.blackhawk.ui.gallery

import java.util.Locale

/** Formats accepted for immutable Gallery originals; other images require decoding first. */
internal object GalleryImageFormatPolicy {
    data class Format(val mimeType: String, val extension: String)

    fun supportedSource(value: String): Format? {
        val mime = value.substringBefore(';').trim().lowercase(Locale.ROOT)
        require(mime.startsWith("image/")) { "Solo se permiten imágenes." }
        return when (mime) {
            "image/jpeg", "image/jpg" -> Format("image/jpeg", "jpg")
            "image/png" -> Format("image/png", "png")
            "image/webp" -> Format("image/webp", "webp")
            else -> null
        }
    }

    fun encodedBitmap(hasAlpha: Boolean): Format =
        if (hasAlpha) Format("image/png", "png") else Format("image/jpeg", "jpg")
}
