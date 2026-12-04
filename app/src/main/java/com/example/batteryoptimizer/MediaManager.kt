package com.example.batteryoptimizer

import android.content.Context
import android.net.Uri
import android.view.TextureView

/**
 * Coordinates simultaneous playback of:
 * - video.mp4 (VideoPlayerManager #1)
 * - video1.mp4 (VideoPlayerManager #2)
 * - audio.mp3 (AudioPlayerManager)
 */
class MediaManager(
    private val context: Context,
    private val onDecoderError: (String) -> Unit
) {
    private val video1Manager = VideoPlayerManager(context, "video.mp4", onDecoderError)
    private val video2Manager = VideoPlayerManager(context, "video1.mp4", onDecoderError)
    private val audioManager = AudioPlayerManager(context)

    var customVideo1Uri: Uri? = null
    var customVideo2Uri: Uri? = null
    var customAudioUri: Uri? = null

    fun defaultRawUri(rawResId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$rawResId")

    fun startAll(
        texture1: TextureView,
        texture2: TextureView,
        lowResolution: Boolean,
        enableAudio: Boolean
    ) {
        val v1Uri = customVideo1Uri ?: defaultRawUri(R.raw.video)
        val v2Uri = customVideo2Uri ?: defaultRawUri(R.raw.video1)
        val audioUri = customAudioUri ?: defaultRawUri(R.raw.audio)

        video1Manager.start(v1Uri, texture1, lowResolution)
        video2Manager.start(v2Uri, texture2, lowResolution)

        if (enableAudio) {
            audioManager.start(audioUri)
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        if (enabled) {
            if (!audioManager.isPlaying()) {
                val audioUri = customAudioUri ?: defaultRawUri(R.raw.audio)
                audioManager.start(audioUri)
            } else {
                audioManager.setMuted(false)
            }
        } else {
            audioManager.stop()
        }
    }

    fun stopVideo1() = video1Manager.stop()

    fun stopVideo2() = video2Manager.stop()

    fun stopAudio() = audioManager.stop()

    fun releaseAll() {
        video1Manager.stop()
        video2Manager.stop()
        audioManager.stop()
    }
}
