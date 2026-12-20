package com.cabgon.blackhawk.ui.compose

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(UnstableApi::class)
@Composable
internal fun IntroAnimationScreen(
    onFinished: () -> Unit,
    onError: (PlaybackException) -> Unit,
) {
    val finishCallback by rememberUpdatedState(onFinished)
    val errorCallback by rememberUpdatedState(onError)
    val completionGate = remember { AtomicBoolean(false) }
    val context = LocalContext.current
    val player = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED &&
                    completionGate.compareAndSet(false, true)
                ) {
                    finishCallback()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (completionGate.compareAndSet(false, true)) {
                    errorCallback(error)
                }
            }
        }

        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri("asset:///animacion_inicio.mp4"))
        player.volume = 0f
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.prepare()
        player.playWhenReady = true

        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        ContentFrame(
            player = player,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            shutter = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                )
            },
        )
    }
}
