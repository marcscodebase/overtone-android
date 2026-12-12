package com.musicplayer.player.engine

import com.musicplayer.core.model.AudioOutputDevice
import com.musicplayer.core.model.AudioOutputType

/**
 * Emitted when an active external audio output (car Bluetooth, headphones, USB DAC, Android Auto,
 * etc.) disconnects and Android falls back to the built-in phone speaker.
 */
data class AudioOutputDisconnectEvent(
    val disconnectedDevice: AudioOutputDevice,
    val fallbackDevice: AudioOutputDevice,
)

/**
 * Tracks audio output route transitions to distinguish involuntary external-output disconnects
 * falling back to [AudioOutputType.PHONE_SPEAKER] from intentional manual output switches
 * (e.g. picking "This phone" in Android's Media Output Switcher while Bluetooth stays connected).
 *
 * Also handles two-step Android teardowns where `MediaRouter2` switches the active route to
 * [AudioOutputType.PHONE_SPEAKER] slightly before `AudioDeviceCallback.onAudioDevicesRemoved`
 * removes the disconnected external device.
 */
class AudioOutputDisconnectDetector(
    private val twoStepTeardownWindowMs: Long = DEFAULT_TWO_STEP_TEARDOWN_WINDOW_MS,
) {
    private data class PendingSpeakerFallback(
        val previousExternalDevice: AudioOutputDevice,
        val switchedToSpeakerAtMs: Long,
    )

    private var lastActiveDevice: AudioOutputDevice? = null
    private var pendingSpeakerFallback: PendingSpeakerFallback? = null

    fun onOutputUpdated(
        activeDevice: AudioOutputDevice,
        availableDevices: List<AudioOutputDevice>,
        removedDeviceIds: Set<Int> = emptySet(),
        nowMs: Long,
    ): AudioOutputDisconnectEvent? {
        val previous = lastActiveDevice
        lastActiveDevice = activeDevice

        if (previous == null) {
            return null
        }

        if (activeDevice.type != AudioOutputType.PHONE_SPEAKER) {
            pendingSpeakerFallback = null
            return null
        }

        if (previous.type != AudioOutputType.PHONE_SPEAKER) {
            val wasDisconnected = isDeviceDisconnected(
                device = previous,
                availableDevices = availableDevices,
                removedDeviceIds = removedDeviceIds,
            )
            return if (wasDisconnected) {
                pendingSpeakerFallback = null
                AudioOutputDisconnectEvent(
                    disconnectedDevice = previous,
                    fallbackDevice = activeDevice,
                )
            } else {
                // Previous external device still appears connected: either an intentional switch
                // in Android's Media Output Switcher, or step 1 of a two-step disconnect teardown.
                pendingSpeakerFallback = PendingSpeakerFallback(
                    previousExternalDevice = previous,
                    switchedToSpeakerAtMs = nowMs,
                )
                null
            }
        }

        // Still on PHONE_SPEAKER: check if a recent external -> speaker switch just finished
        // disconnecting in step 2 (AudioDeviceCallback.onAudioDevicesRemoved).
        val pending = pendingSpeakerFallback ?: return null
        val elapsedMs = nowMs - pending.switchedToSpeakerAtMs
        if (elapsedMs > twoStepTeardownWindowMs) {
            pendingSpeakerFallback = null
            return null
        }

        val wasDisconnected = isDeviceDisconnected(
            device = pending.previousExternalDevice,
            availableDevices = availableDevices,
            removedDeviceIds = removedDeviceIds,
        )
        if (wasDisconnected) {
            pendingSpeakerFallback = null
            return AudioOutputDisconnectEvent(
                disconnectedDevice = pending.previousExternalDevice,
                fallbackDevice = activeDevice,
            )
        }
        return null
    }

    private fun isDeviceDisconnected(
        device: AudioOutputDevice,
        availableDevices: List<AudioOutputDevice>,
        removedDeviceIds: Set<Int>,
    ): Boolean {
        if (device.id != 0 && device.id in removedDeviceIds) {
            return true
        }
        val stillAvailable = availableDevices.any { candidate ->
            (device.id != 0 && candidate.id == device.id) ||
                candidate.preferenceKey == device.preferenceKey
        }
        return !stillAvailable
    }

    companion object {
        const val DEFAULT_TWO_STEP_TEARDOWN_WINDOW_MS = 3_000L
    }
}

/**
 * Pure playback auto-play / recovery guard rules that prevent background stream-quality refreshes
 * or network/WireGuard route recoveries from accidentally resuming audio onto the phone speaker
 * after an external output disconnects or `ACTION_AUDIO_BECOMING_NOISY` fires.
 */
object PlaybackAutoResumePolicy {

    const val NOISY_PAUSE_GUARD_WINDOW_MS = 3_000L
    const val SPEAKER_FALLBACK_SETTLE_MS = 600L

    fun isWithinNoisyPauseGuard(
        lastNoisyPauseElapsedMs: Long,
        nowElapsedMs: Long,
        guardWindowMs: Long = NOISY_PAUSE_GUARD_WINDOW_MS,
    ): Boolean {
        if (lastNoisyPauseElapsedMs <= 0L) return false
        val elapsed = nowElapsedMs - lastNoisyPauseElapsedMs
        return elapsed in 0L..guardWindowMs
    }

    fun shouldDebounceOutputQualitySync(
        previousOutputType: AudioOutputType?,
        newOutputType: AudioOutputType,
    ): Boolean = previousOutputType != null &&
        previousOutputType != AudioOutputType.PHONE_SPEAKER &&
        newOutputType == AudioOutputType.PHONE_SPEAKER

    fun shouldAllowStreamReloadAutoPlay(
        showFeedback: Boolean,
        forceAutoPlay: Boolean,
        controllerPlayWhenReady: Boolean,
        lastNoisyPauseElapsedMs: Long,
        nowElapsedMs: Long,
        guardWindowMs: Long = NOISY_PAUSE_GUARD_WINDOW_MS,
    ): Boolean {
        if (showFeedback) {
            return controllerPlayWhenReady
        }
        if (isWithinNoisyPauseGuard(lastNoisyPauseElapsedMs, nowElapsedMs, guardWindowMs)) {
            return false
        }
        return forceAutoPlay || controllerPlayWhenReady
    }

    fun shouldAutoResumeAfterRouteRecovery(
        isActivelyPlayingOrReady: Boolean,
        pendingAutoResumeAfterRouteDrop: Boolean,
        routeDropTimestampMs: Long,
        routeDropOutputType: AudioOutputType?,
        currentOutputType: AudioOutputType,
        lastNoisyPauseElapsedMs: Long,
        nowWallMs: Long,
        nowElapsedMs: Long,
        autoResumeWindowMs: Long,
        noisyGuardWindowMs: Long = NOISY_PAUSE_GUARD_WINDOW_MS,
    ): Boolean {
        if (isWithinNoisyPauseGuard(lastNoisyPauseElapsedMs, nowElapsedMs, noisyGuardWindowMs)) {
            return false
        }
        if (isActivelyPlayingOrReady) {
            return true
        }
        val droppedFromExternalToSpeaker = routeDropOutputType != null &&
            routeDropOutputType != AudioOutputType.PHONE_SPEAKER &&
            currentOutputType == AudioOutputType.PHONE_SPEAKER
        if (droppedFromExternalToSpeaker) {
            return false
        }
        return pendingAutoResumeAfterRouteDrop &&
            (nowWallMs - routeDropTimestampMs) in 0L..autoResumeWindowMs
    }
}
