package com.example.batteryoptimizer

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector

/**
 * Manages a single Media3 ExoPlayer instance attached to a TextureView.
 */
class VideoPlayerManager(
    private val context: Context,
    private val label: String,
    private val onDecoderError: (String) -> Unit
) {
    private var player: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    fun start(uri: Uri, textureView: TextureView, lowResolution: Boolean) {
        stop()

        val trackSelector = DefaultTrackSelector(context).apply {
            if (lowResolution) {
                setParameters(
                    buildUponParameters()
                        .setMaxVideoSize(640, 360)
                        .setMaxVideoBitrate(800_000)
                )
            }
        }

        val exoPlayer = ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .build()

        exoPlayer.repeatMode = Player.REPEAT_MODE_ALL
        exoPlayer.volume = 0.7f
        exoPlayer.setVideoTextureView(textureView)
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                onDecoderError(
                    "Lỗi giải mã $label (${error.errorCodeName}). " +
                        "Thiết bị có thể không đủ bộ giải mã phần cứng cho 2 video đồng thời; hãy bật chế độ 'Giảm độ phân giải video'."
                )
            }
        })

        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        player = exoPlayer
    }

    fun stop() {
        player?.let {
            it.stop()
            it.clearVideoSurface()
            it.release()
        }
        player = null
    }
}
