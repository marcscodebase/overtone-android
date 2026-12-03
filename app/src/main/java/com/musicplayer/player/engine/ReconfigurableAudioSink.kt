package com.musicplayer.player.engine

import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink

/**
 * Delegating [AudioSink] wrapper that remembers the active PCM [configure] parameters so the
 * underlying [AudioSink] (and its [android.media.AudioTrack] + audio processor pipeline) can be
 * flushed and reconfigured seamlessly on ExoPlayer's playback thread when switching Android 14+
 * bit-perfect USB audio on or off — without calling `player.stop()`, resetting playback position,
 * or tearing down the active `MediaSource` / `SeekMap`.
 */
@UnstableApi
class ReconfigurableAudioSink(
    private val delegate: AudioSink,
) : AudioSink by delegate {

    private data class CachedConfig(
        val inputFormat: Format,
        val specifiedBufferSize: Int,
        val outputChannels: IntArray?,
    )

    private var lastConfig: CachedConfig? = null

    override fun configure(
        inputFormat: Format,
        specifiedBufferSize: Int,
        outputChannels: IntArray?,
    ) {
        lastConfig = CachedConfig(
            inputFormat = inputFormat,
            specifiedBufferSize = specifiedBufferSize,
            outputChannels = outputChannels?.copyOf(),
        )
        delegate.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun reset() {
        lastConfig = null
        delegate.reset()
    }

    override fun release() {
        lastConfig = null
        delegate.release()
    }

    /**
     * Must be invoked on ExoPlayer's playback thread (e.g. via [androidx.media3.exoplayer.PlayerMessage]).
     * Releases the active AudioTrack via [flush] and reapplies the last [configure] call so
     * audio processors (such as ReplayGain bypass) and the next AudioTrack pick up updated
     * bit-perfect USB mixer settings at the current playback position.
     */
    fun reconfigureForAudioPathSwitch() {
        delegate.flush()
        val cfg = lastConfig ?: return
        runCatching {
            delegate.configure(
                cfg.inputFormat,
                cfg.specifiedBufferSize,
                cfg.outputChannels?.copyOf(),
            )
        }
    }
}
