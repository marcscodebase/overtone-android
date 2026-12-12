package com.musicplayer.wear

/**
 * Abstraction for syncing Overtone playback and library state with a paired Wear OS companion app.
 *
 * - `foss` flavor provides a no-op implementation with zero Google Play Services dependencies.
 * - `gms` flavor bridges state and commands over Google Play Services Wearable Data Layer.
 */
interface WearSyncController {
    fun start()
    fun syncAllNow()
}
