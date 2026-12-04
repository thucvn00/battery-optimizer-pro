package com.example.batteryoptimizer

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Independent Media3 ExoPlayer instance for background MP3 audio playback.
 * Continues running independently even if video windows are toggled or changed.
 */
class AudioPlayerManager(private val context: Context) {

    private var player: ExoPlayer? = null

    fun start(uri: Uri) {
        stop()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(audioAttributes, false)
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 1.0f
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
        player = exoPlayer
    }

    fun setMuted(muted: Boolean) {
        player?.volume = if (muted) 0f else 1.0f
    }

    fun isPlaying(): Boolean = player?.isPlaying == true

    fun stop() {
        player?.let {
            it.stop()
            it.release()
        }
        player = null
    }
}
