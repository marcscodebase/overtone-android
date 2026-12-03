package com.musicplayer.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(UnstableApi::class)
class ReconfigurableAudioSinkTest {

    private data class ConfigureCall(
        val format: Format,
        val bufferSize: Int,
        val outputChannels: IntArray?,
    )

    private class RecordingAudioSinkHarness {
        val events = mutableListOf<String>()
        val configureCalls = mutableListOf<ConfigureCall>()

        val sink: AudioSink = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader,
            arrayOf(AudioSink::class.java),
        ) { _, method, args ->
            when (method.name) {
                "configure" -> {
                    events += "configure"
                    configureCalls += ConfigureCall(
                        format = args[0] as Format,
                        bufferSize = args[1] as Int,
                        outputChannels = (args[2] as IntArray?)?.copyOf(),
                    )
                    null
                }
                "flush" -> {
                    events += "flush"
                    null
                }
                "reset" -> {
                    events += "reset"
                    null
                }
                "release" -> {
                    events += "release"
                    null
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as AudioSink
    }

    @Test
    fun reconfigureFlushesAndReappliesLastConfiguration() {
        val harness = RecordingAudioSinkHarness()
        val wrapper = ReconfigurableAudioSink(harness.sink)
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(96_000)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_24BIT)
            .build()
        val channels = intArrayOf(0, 1)

        wrapper.configure(format, 4096, channels)
        // Mutating caller array afterwards must not corrupt cached config
        channels[0] = 99

        wrapper.reconfigureForAudioPathSwitch()

        assertEquals(listOf("configure", "flush", "configure"), harness.events)
        assertEquals(2, harness.configureCalls.size)
        val reapplied = harness.configureCalls[1]
        assertEquals(format, reapplied.format)
        assertEquals(4096, reapplied.bufferSize)
        assertArrayEquals(intArrayOf(0, 1), reapplied.outputChannels)
    }

    @Test
    fun reconfigureAfterResetOrReleaseOnlyFlushesWithoutStaleReconfigure() {
        val harness = RecordingAudioSinkHarness()
        val wrapper = ReconfigurableAudioSink(harness.sink)
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(44_100)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()

        wrapper.configure(format, 0, null)
        wrapper.reset()
        wrapper.reconfigureForAudioPathSwitch()

        assertEquals(listOf("configure", "reset", "flush"), harness.events)
        assertEquals(1, harness.configureCalls.size)

        wrapper.configure(format, 0, null)
        wrapper.release()
        wrapper.reconfigureForAudioPathSwitch()

        assertEquals(
            listOf("configure", "reset", "flush", "configure", "release", "flush"),
            harness.events,
        )
        assertEquals(2, harness.configureCalls.size)
    }
}
