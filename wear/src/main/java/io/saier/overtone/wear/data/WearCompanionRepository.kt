package io.saier.overtone.wear.data

import android.graphics.Bitmap
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearVolumeState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class WearConnectionMode {
    SEARCHING_PHONE,
    PHONE_CONNECTED,
    MOCK_JELLYFIN,
}

interface WearCompanionRepository {
    val connectionMode: StateFlow<WearConnectionMode>
    val playbackState: StateFlow<WearPlaybackState>
    val artworkBitmap: StateFlow<Bitmap?>
    val volumeState: StateFlow<WearVolumeState>
    val homeSnapshot: StateFlow<WearHomeSnapshot>
    val librarySnapshot: StateFlow<WearLibrarySnapshot>
    val catalogSnapshot: StateFlow<WearCatalogSnapshot>
    val feedbackMessages: SharedFlow<WearFeedbackMessage>

    fun start()
    fun stop()
    suspend fun requestSync()

    suspend fun togglePlayPause()
    suspend fun skipNext()
    suspend fun skipPrevious()
    suspend fun seekTo(positionMs: Long)
    suspend fun toggleShuffle()
    suspend fun cycleRepeat()
    suspend fun adjustVolume(delta: Int)
    suspend fun setStreamQuality(quality: WearStreamQuality)

    suspend fun quickAddToFavorites()
    suspend fun loadPlaylistPicker(trackId: String): WearPlaylistPickerSnapshot?
    suspend fun applySaveSelection(
        trackId: String,
        targetFavorite: Boolean,
        targetPlaylistIds: Set<String>,
    )

    suspend fun loadCollectionTracks(
        kind: WearBrowseKind,
        itemId: String,
        title: String,
    ): WearCollectionTracksResponse

    suspend fun playItem(
        kind: WearBrowseKind,
        itemId: String,
        startTrackId: String? = null,
        shuffle: Boolean = false,
    )
}
