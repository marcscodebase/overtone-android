package com.musicplayer.player.engine

import com.musicplayer.core.model.AudioOutputDevice
import com.musicplayer.core.model.AudioOutputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputDisconnectDetectorTest {

    private val phoneSpeaker = AudioOutputDevice(
        id = 1,
        name = "Phone Speaker",
        type = AudioOutputType.PHONE_SPEAKER,
    )
    private val carBluetooth = AudioOutputDevice(
        id = 42,
        name = "VW MIB Car",
        type = AudioOutputType.BLUETOOTH_A2DP,
    )
    private val earbudsBluetooth = AudioOutputDevice(
        id = 43,
        name = "Pixel Buds Pro",
        type = AudioOutputType.BLUETOOTH_LE_AUDIO,
    )
    private val usbDac = AudioOutputDevice(
        id = 50,
        name = "FiiO KA13",
        type = AudioOutputType.USB_AUDIO,
    )
    private val androidAutoSubmix = AudioOutputDevice(
        id = 60,
        name = "External Audio",
        type = AudioOutputType.OTHER,
    )

    @Test
    fun emitsDisconnectWhenCarBluetoothDropsToPhoneSpeaker() {
        val detector = AudioOutputDisconnectDetector()

        // Initial active state in the car
        assertNull(
            detector.onOutputUpdated(
                activeDevice = carBluetooth,
                availableDevices = listOf(carBluetooth, phoneSpeaker),
                nowMs = 1_000L,
            ),
        )

        // Car Bluetooth disconnects and Android falls back to phone speaker
        val event = detector.onOutputUpdated(
            activeDevice = phoneSpeaker,
            availableDevices = listOf(phoneSpeaker),
            removedDeviceIds = setOf(carBluetooth.id),
            nowMs = 2_000L,
        )

        assertNotNull(event)
        assertEquals(carBluetooth, event!!.disconnectedDevice)
        assertEquals(phoneSpeaker, event.fallbackDevice)
    }

    @Test
    fun emitsDisconnectOnTwoStepBluetoothTeardownWithinWindow() {
        val detector = AudioOutputDisconnectDetector(twoStepTeardownWindowMs = 3_000L)

        // Playing in the car
        assertNull(
            detector.onOutputUpdated(
                activeDevice = carBluetooth,
                availableDevices = listOf(carBluetooth, phoneSpeaker),
                nowMs = 1_000L,
            ),
        )

        // Step 1: MediaRouter2 switches route to phone speaker before AudioManager removes BT sink
        assertNull(
            detector.onOutputUpdated(
                activeDevice = phoneSpeaker,
                availableDevices = listOf(phoneSpeaker, carBluetooth),
                nowMs = 2_000L,
            ),
        )

        // Step 2: 250 ms later AudioDeviceCallback removes the car Bluetooth sink
        val event = detector.onOutputUpdated(
            activeDevice = phoneSpeaker,
            availableDevices = listOf(phoneSpeaker),
            removedDeviceIds = setOf(carBluetooth.id),
            nowMs = 2_250L,
        )

        assertNotNull(event)
        assertEquals(carBluetooth, event!!.disconnectedDevice)
        assertEquals(phoneSpeaker, event.fallbackDevice)
    }

    @Test
    fun doesNotPauseOnManualSwitchToSpeakerWhileBluetoothStaysConnected() {
        val detector = AudioOutputDisconnectDetector(twoStepTeardownWindowMs = 3_000L)

        assertNull(
            detector.onOutputUpdated(
                activeDevice = carBluetooth,
                availableDevices = listOf(carBluetooth, phoneSpeaker),
                nowMs = 1_000L,
            ),
        )

        // User explicitly selects "This phone" in Android Media Output Switcher; car BT stays connected
        assertNull(
            detector.onOutputUpdated(
                activeDevice = phoneSpeaker,
                availableDevices = listOf(phoneSpeaker, carBluetooth),
                nowMs = 2_000L,
            ),
        )

        // Minutes later the user leaves the car while already intentionally playing on speaker
        assertNull(
            detector.onOutputUpdated(
                activeDevice = phoneSpeaker,
                availableDevices = listOf(phoneSpeaker),
                removedDeviceIds = setOf(carBluetooth.id),
                nowMs = 60_000L,
            ),
        )
    }

    @Test
    fun doesNotPauseWhenSwitchingBetweenExternalDevicesOrConnectingExternalDevice() {
        val detector = AudioOutputDisconnectDetector()

        // Start on speaker -> connect car Bluetooth
        assertNull(
            detector.onOutputUpdated(
                activeDevice = phoneSpeaker,
                availableDevices = listOf(phoneSpeaker),
                nowMs = 1_000L,
            ),
        )
        assertNull(
            detector.onOutputUpdated(
                activeDevice = carBluetooth,
                availableDevices = listOf(carBluetooth, phoneSpeaker),
                nowMs = 2_000L,
            ),
        )

        // Car BT drops while earbuds are connected -> routes to earbuds (external), should keep playing
        assertNull(
            detector.onOutputUpdated(
                activeDevice = earbudsBluetooth,
                availableDevices = listOf(earbudsBluetooth, phoneSpeaker),
                removedDeviceIds = setOf(carBluetooth.id),
                nowMs = 3_000L,
            ),
        )

        // Plug in USB DAC -> external to external
        assertNull(
            detector.onOutputUpdated(
                activeDevice = usbDac,
                availableDevices = listOf(usbDac, earbudsBluetooth, phoneSpeaker),
                nowMs = 4_000L,
            ),
        )
    }

    @Test
    fun emitsDisconnectForUsbDacAndAndroidAutoRemoteSubmix() {
        val detector = AudioOutputDisconnectDetector()

        assertNull(
            detector.onOutputUpdated(
                activeDevice = usbDac,
                availableDevices = listOf(usbDac, phoneSpeaker),
                nowMs = 1_000L,
            ),
        )
        val usbEvent = detector.onOutputUpdated(
            activeDevice = phoneSpeaker,
            availableDevices = listOf(phoneSpeaker),
            removedDeviceIds = setOf(usbDac.id),
            nowMs = 2_000L,
        )
        assertNotNull(usbEvent)
        assertEquals(usbDac, usbEvent!!.disconnectedDevice)

        // Connect Android Auto remote submix, then disconnect to speaker
        assertNull(
            detector.onOutputUpdated(
                activeDevice = androidAutoSubmix,
                availableDevices = listOf(androidAutoSubmix, phoneSpeaker),
                nowMs = 3_000L,
            ),
        )
        val aaEvent = detector.onOutputUpdated(
            activeDevice = phoneSpeaker,
            availableDevices = listOf(phoneSpeaker),
            nowMs = 4_000L,
        )
        assertNotNull(aaEvent)
        assertEquals(androidAutoSubmix, aaEvent!!.disconnectedDevice)
    }

    @Test
    fun autoResumePolicyBlocksBackgroundReloadPlayAfterNoisyPause() {
        // Automatic background quality sync (showFeedback = false) right after noisy pause must NOT play
        assertFalse(
            PlaybackAutoResumePolicy.shouldAllowStreamReloadAutoPlay(
                showFeedback = false,
                forceAutoPlay = true,
                controllerPlayWhenReady = true,
                lastNoisyPauseElapsedMs = 10_000L,
                nowElapsedMs = 10_500L,
            ),
        )

        // Explicit user quality switch (showFeedback = true) follows controllerPlayWhenReady
        assertTrue(
            PlaybackAutoResumePolicy.shouldAllowStreamReloadAutoPlay(
                showFeedback = true,
                forceAutoPlay = false,
                controllerPlayWhenReady = true,
                lastNoisyPauseElapsedMs = 10_000L,
                nowElapsedMs = 10_500L,
            ),
        )

        // Normal background sync without a recent noisy pause preserves play state
        assertTrue(
            PlaybackAutoResumePolicy.shouldAllowStreamReloadAutoPlay(
                showFeedback = false,
                forceAutoPlay = false,
                controllerPlayWhenReady = true,
                lastNoisyPauseElapsedMs = 0L,
                nowElapsedMs = 10_500L,
            ),
        )
    }

    @Test
    fun routeRecoveryNeverAutoResumesOntoSpeakerAfterCarDisconnect() {
        // Error happened while connected to car Bluetooth, now output is Phone Speaker -> MUST NOT resume
        assertFalse(
            PlaybackAutoResumePolicy.shouldAutoResumeAfterRouteRecovery(
                isActivelyPlayingOrReady = false,
                pendingAutoResumeAfterRouteDrop = true,
                routeDropTimestampMs = 100_000L,
                routeDropOutputType = AudioOutputType.BLUETOOTH_A2DP,
                currentOutputType = AudioOutputType.PHONE_SPEAKER,
                lastNoisyPauseElapsedMs = 0L,
                nowWallMs = 105_000L,
                nowElapsedMs = 50_000L,
                autoResumeWindowMs = 120_000L,
            ),
        )

        // Even if controller still looks ready momentarily, a recent noisy pause blocks recovery auto-resume
        assertFalse(
            PlaybackAutoResumePolicy.shouldAutoResumeAfterRouteRecovery(
                isActivelyPlayingOrReady = true,
                pendingAutoResumeAfterRouteDrop = true,
                routeDropTimestampMs = 100_000L,
                routeDropOutputType = AudioOutputType.BLUETOOTH_A2DP,
                currentOutputType = AudioOutputType.PHONE_SPEAKER,
                lastNoisyPauseElapsedMs = 49_500L,
                nowWallMs = 105_000L,
                nowElapsedMs = 50_000L,
                autoResumeWindowMs = 120_000L,
            ),
        )

        // Still in the car on Bluetooth -> route recovery seamlessly resumes
        assertTrue(
            PlaybackAutoResumePolicy.shouldAutoResumeAfterRouteRecovery(
                isActivelyPlayingOrReady = false,
                pendingAutoResumeAfterRouteDrop = true,
                routeDropTimestampMs = 100_000L,
                routeDropOutputType = AudioOutputType.BLUETOOTH_A2DP,
                currentOutputType = AudioOutputType.BLUETOOTH_A2DP,
                lastNoisyPauseElapsedMs = 0L,
                nowWallMs = 105_000L,
                nowElapsedMs = 50_000L,
                autoResumeWindowMs = 120_000L,
            ),
        )

        // Intentionally listening on Phone Speaker before and after network drop -> resumes seamlessly
        assertTrue(
            PlaybackAutoResumePolicy.shouldAutoResumeAfterRouteRecovery(
                isActivelyPlayingOrReady = false,
                pendingAutoResumeAfterRouteDrop = true,
                routeDropTimestampMs = 100_000L,
                routeDropOutputType = AudioOutputType.PHONE_SPEAKER,
                currentOutputType = AudioOutputType.PHONE_SPEAKER,
                lastNoisyPauseElapsedMs = 0L,
                nowWallMs = 105_000L,
                nowElapsedMs = 50_000L,
                autoResumeWindowMs = 120_000L,
            ),
        )
    }

    @Test
    fun debouncesAutoQualitySyncOnlyWhenFallingBackFromExternalToSpeaker() {
        assertTrue(
            PlaybackAutoResumePolicy.shouldDebounceOutputQualitySync(
                previousOutputType = AudioOutputType.BLUETOOTH_A2DP,
                newOutputType = AudioOutputType.PHONE_SPEAKER,
            ),
        )
        assertTrue(
            PlaybackAutoResumePolicy.shouldDebounceOutputQualitySync(
                previousOutputType = AudioOutputType.USB_AUDIO,
                newOutputType = AudioOutputType.PHONE_SPEAKER,
            ),
        )
        assertFalse(
            PlaybackAutoResumePolicy.shouldDebounceOutputQualitySync(
                previousOutputType = AudioOutputType.PHONE_SPEAKER,
                newOutputType = AudioOutputType.BLUETOOTH_A2DP,
            ),
        )
        assertFalse(
            PlaybackAutoResumePolicy.shouldDebounceOutputQualitySync(
                previousOutputType = AudioOutputType.BLUETOOTH_A2DP,
                newOutputType = AudioOutputType.USB_AUDIO,
            ),
        )
        assertFalse(
            PlaybackAutoResumePolicy.shouldDebounceOutputQualitySync(
                previousOutputType = null,
                newOutputType = AudioOutputType.PHONE_SPEAKER,
            ),
        )
    }
}
