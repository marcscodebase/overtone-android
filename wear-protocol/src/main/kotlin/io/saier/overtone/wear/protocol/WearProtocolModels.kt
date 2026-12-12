package io.saier.overtone.wear.protocol

import kotlinx.serialization.Serializable

@Serializable
enum class WearRepeatMode {
    OFF,
    ALL,
    ONE,
}

@Serializable
enum class WearStreamQuality {
    AUTO,
    HIGH,
    MP3_320,
    MP3_256,
    MP3_192,
    MP3_128,
}

@Serializable
enum class WearPlaybackAction {
    TOGGLE_PLAY_PAUSE,
    NEXT,
    PREVIOUS,
    SEEK,
    TOGGLE_SHUFFLE,
    CYCLE_REPEAT,
}

@Serializable
enum class WearBrowseKind {
    FAVORITES,
    DOWNLOADED,
    PLAYLIST,
    PLAYLIST_FOLDER,
    ALBUM,
    ARTIST,
    DAYLIST,
    SMART_MIX,
    TRACK,
    LIBRARY_SHUFFLE,
    CATALOG_SHUFFLE,
}

@Serializable
data class WearPlaybackState(
    val trackId: String? = null,
    val title: String = "",
    val artistName: String = "",
    val albumName: String = "",
    val albumId: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val positionUpdatedAtEpochMs: Long = 0L,
    val isFavorite: Boolean = false,
    val inAnyPlaylist: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: WearRepeatMode = WearRepeatMode.OFF,
    val artworkKey: String? = null,
    val artworkUrl: String? = null,
    val audioQualityLabel: String? = null,
    val streamQuality: WearStreamQuality = WearStreamQuality.AUTO,
    val queueContextLabel: String? = null,
) {
    val hasActiveTrack: Boolean
        get() = !trackId.isNullOrBlank()

    /**
     * Matches Overtone's 2-step save button semantics:
     * - false: first tap immediately adds the song to Favorites
     * - true: subsequent tap opens the Playlist & Favorites picker
     */
    val isSaved: Boolean
        get() = isFavorite || inAnyPlaylist

    /**
     * Smoothly interpolates playback position locally on the watch without requiring 1Hz Bluetooth
     * traffic from the phone.
     */
    fun interpolatedPositionMs(nowEpochMs: Long): Long {
        if (!hasActiveTrack) return 0L
        val base = positionMs.coerceAtLeast(0L)
        val raw = if (isPlaying && !isBuffering && positionUpdatedAtEpochMs > 0L) {
            base + (nowEpochMs - positionUpdatedAtEpochMs).coerceAtLeast(0L)
        } else {
            base
        }
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw
    }

    fun progressFraction(nowEpochMs: Long): Float {
        if (durationMs <= 0L || !hasActiveTrack) return 0f
        return (interpolatedPositionMs(nowEpochMs).toFloat() / durationMs.toFloat())
            .coerceIn(0f, 1f)
    }
}

@Serializable
data class WearVolumeState(
    val current: Int = 8,
    val max: Int = 15,
) {
    val fraction: Float
        get() = if (max > 0) (current.toFloat() / max.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class WearBrowseItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val kind: WearBrowseKind,
    val trackCount: Int = 0,
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val hasDownloadedContent: Boolean = false,
    val artworkUrl: String? = null,
    val folderName: String? = null,
)

@Serializable
data class WearHomeSnapshot(
    val quickAccess: List<WearBrowseItem> = emptyList(),
    val mixes: List<WearBrowseItem> = emptyList(),
    val recentlyAddedAlbums: List<WearBrowseItem> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = quickAccess.isEmpty() && mixes.isEmpty() && recentlyAddedAlbums.isEmpty()
}

@Serializable
data class WearLibrarySnapshot(
    val recentPlaylists: List<WearBrowseItem> = emptyList(),
    val builtInCollections: List<WearBrowseItem> = emptyList(),
    val playlists: List<WearBrowseItem> = emptyList(),
    val albums: List<WearBrowseItem> = emptyList(),
    val artists: List<WearBrowseItem> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = recentPlaylists.isEmpty() &&
            builtInCollections.isEmpty() &&
            playlists.isEmpty() &&
            albums.isEmpty() &&
            artists.isEmpty()
}

@Serializable
data class WearCatalogSnapshot(
    val albums: List<WearBrowseItem> = emptyList(),
    val artists: List<WearBrowseItem> = emptyList(),
    val playlists: List<WearBrowseItem> = emptyList(),
    val tracks: List<WearBrowseItem> = emptyList(),
    val updatedAtEpochMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = albums.isEmpty() && artists.isEmpty() && playlists.isEmpty() && tracks.isEmpty()
}

@Serializable
data class WearTrackItem(
    val id: String,
    val title: String,
    val artistName: String,
    val albumName: String = "",
    val durationMs: Long = 0L,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val artworkUrl: String? = null,
)

@Serializable
data class WearPlaylistOption(
    val id: String,
    val name: String,
    val folderName: String? = null,
    val trackCount: Int = 0,
    val isSelected: Boolean = false,
)

@Serializable
data class WearPlaylistPickerSnapshot(
    val requestId: String = "",
    val trackId: String,
    val trackTitle: String,
    val artistName: String,
    val isFavorite: Boolean,
    val playlists: List<WearPlaylistOption> = emptyList(),
)

@Serializable
data class WearPlaybackCommand(
    val action: WearPlaybackAction,
    val seekPositionMs: Long? = null,
)

@Serializable
data class WearVolumeStepCommand(
    val delta: Int,
)

@Serializable
data class WearQuickFavoriteCommand(
    val trackId: String,
)

@Serializable
data class WearPlaylistPickerRequest(
    val requestId: String,
    val trackId: String,
)

@Serializable
data class WearApplySaveSelectionCommand(
    val trackId: String,
    val targetFavorite: Boolean,
    val targetPlaylistIds: List<String>,
)

@Serializable
data class WearCollectionTracksRequest(
    val requestId: String,
    val kind: WearBrowseKind,
    val itemId: String,
    val title: String,
)

@Serializable
data class WearCollectionTracksResponse(
    val requestId: String,
    val kind: WearBrowseKind,
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    val tracks: List<WearTrackItem> = emptyList(),
)

@Serializable
data class WearPlayItemCommand(
    val kind: WearBrowseKind,
    val itemId: String,
    val startTrackId: String? = null,
    val shuffle: Boolean = false,
)

@Serializable
data class WearSetQualityCommand(
    val quality: WearStreamQuality,
)

@Serializable
data class WearFeedbackMessage(
    val text: String,
    val isError: Boolean = false,
)
