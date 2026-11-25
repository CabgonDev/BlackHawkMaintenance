package com.cabgon.blackhawk.ui.gallery

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.google.firebase.FirebaseApp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun isGalleryVideoUrlAllowed(value: String, bucket: String?): Boolean {
    val url = value.toHttpUrlOrNull() ?: return false
    if (!url.isHttps || url.host != "firebasestorage.googleapis.com" || url.port != 443 ||
        url.username.isNotEmpty() || url.password.isNotEmpty() || bucket.isNullOrBlank()
    ) return false

    val segments = url.pathSegments
    return segments.size == 5 && segments[0] == "v0" && segments[1] == "b" &&
        segments[2] == bucket && segments[3] == "o" && segments[4].isNotBlank()
}

internal fun isGalleryVideoUrlAllowed(value: String): Boolean =
    isGalleryVideoUrlAllowed(value, FirebaseApp.getInstance().options.storageBucket)

@OptIn(UnstableApi::class)
internal fun createGalleryVideoPlayer(context: Context): ExoPlayer {
    val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(8_000)
        .setAllowCrossProtocolRedirects(false)

    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
}
