package com.musicplayer.wear

import android.content.Context
import android.media.AudioManager
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.StreamQualitySelection
import com.musicplayer.core.model.Track
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.PlaylistRepository
import com.musicplayer.data.repository.SyncRepository
import com.musicplayer.feature.home.DaylistSlot
import com.musicplayer.feature.home.HomeDiscoveryEngine
import com.musicplayer.feature.home.SmartMixType
import com.musicplayer.feature.library.playlist.PlaylistMembershipDiff
import com.musicplayer.player.PlaybackController
import dagger.hilt.android.qualifiers.ApplicationContext
import io.saier.overtone.wear.protocol.WearApplySaveSelectionCommand
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCollectionTracksRequest
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearPlayItemCommand
import io.saier.overtone.wear.protocol.WearPlaybackAction
import io.saier.overtone.wear.protocol.WearPlaybackCommand
import io.saier.overtone.wear.protocol.WearPlaylistPickerRequest
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearQuickFavoriteCommand
import io.saier.overtone.wear.protocol.WearSetQualityCommand
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearVolumeState
import io.saier.overtone.wear.protocol.WearVolumeStepCommand
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure phone-side Wear OS command processor that bridges watch actions onto Overtone's existing
 * PlaybackController, LibraryRepository, PlaylistRepository, and SyncRepository.
 */
@Singleton
class WearCommandProcessor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val syncRepository: SyncRepository,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val preferencesDataStore: UserPreferencesDataStore,
) {

    fun currentVolumeState(): WearVolumeState {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return WearVolumeState()
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return WearVolumeState(current = current, max = max)
    }

    fun handlePlaybackCommand(command: WearPlaybackCommand) {
        when (command.action) {
            WearPlaybackAction.TOGGLE_PLAY_PAUSE -> playbackController.togglePlayPause()
            WearPlaybackAction.NEXT -> playbackController.skipToNext()
            WearPlaybackAction.PREVIOUS -> playbackController.skipToPrevious()
            WearPlaybackAction.SEEK -> Unit
            WearPlaybackAction.TOGGLE_SHUFFLE -> playbackController.toggleShuffle()
            WearPlaybackAction.CYCLE_REPEAT -> playbackController.cycleRepeatMode()
        }
        command.seekPositionMs?.let { pos ->
            playbackController.seekTo(pos.coerceAtLeast(0L))
        }
    }

    fun handleSetQuality(command: WearSetQualityCommand): WearFeedbackMessage {
        val selection = when (command.quality) {
            WearStreamQuality.AUTO -> StreamQualitySelection.AUTO
            WearStreamQuality.HIGH -> StreamQualitySelection.HIGH
            WearStreamQuality.MP3_320 -> StreamQualitySelection.MP3_320
            WearStreamQuality.MP3_256 -> StreamQualitySelection.MP3_256
            WearStreamQuality.MP3_192 -> StreamQualitySelection.MP3_192
            WearStreamQuality.MP3_128 -> StreamQualitySelection.MP3_128
        }
        playbackController.setStreamQuality(selection)
        val label = when (command.quality) {
            WearStreamQuality.AUTO -> "Auto"
            WearStreamQuality.HIGH -> "Original (Lossless)"
            WearStreamQuality.MP3_320 -> "320 kbps MP3"
            WearStreamQuality.MP3_256 -> "256 kbps MP3"
            WearStreamQuality.MP3_192 -> "192 kbps MP3"
            WearStreamQuality.MP3_128 -> "128 kbps MP3"
        }
        return WearFeedbackMessage("Qualität: $label")
    }

    fun handleVolumeStep(command: WearVolumeStepCommand): WearVolumeState {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return WearVolumeState()
        val direction = when {
            command.delta > 0 -> AudioManager.ADJUST_RAISE
            command.delta < 0 -> AudioManager.ADJUST_LOWER
            else -> AudioManager.ADJUST_SAME
        }
        if (direction != AudioManager.ADJUST_SAME) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        }
        return currentVolumeState()
    }

    suspend fun handleQuickFavorite(command: WearQuickFavoriteCommand): WearFeedbackMessage {
        val trackId = command.trackId.takeIf { it.isNotBlank() }
            ?: playbackController.playbackState.value.currentTrack?.id
            ?: return WearFeedbackMessage("Kein aktiver Song", isError = true)
        playbackController.updateTrackFavorite(trackId, true)
        syncRepository.setTrackFavorite(trackId, true)
        val title = playbackController.playbackState.value.currentTrack?.title ?: "Song"
        return WearFeedbackMessage("\"$title\" zu Favoriten hinzugefügt")
    }

    suspend fun buildPlaylistPickerSnapshot(
        request: WearPlaylistPickerRequest,
    ): WearPlaylistPickerSnapshot? {
        val currentTrack = playbackController.playbackState.value.currentTrack
        val targetId = request.trackId.takeIf { it.isNotBlank() } ?: currentTrack?.id ?: return null
        val track = if (currentTrack?.id == targetId) {
            currentTrack
        } else {
            libraryRepository.observeAllTracks().first().firstOrNull { it.id == targetId }
        } ?: return null

        val playlists = libraryRepository.observeAllPlaylists().first()
        val refs = playlistDao.observeRefsForTrack(targetId).first()
        val selectedIds = refs.map { it.playlistId }.toSet()
        val latestFavorite = trackDao.observeIsFavorite(targetId).first() ?: track.isFavorite
        return WearSnapshotMapper.toWearPlaylistPickerSnapshot(
            requestId = request.requestId,
            track = track.copy(isFavorite = latestFavorite),
            playlists = playlists,
            selectedPlaylistIds = selectedIds,
        )
    }

    suspend fun handleApplySaveSelection(
        command: WearApplySaveSelectionCommand,
    ): WearFeedbackMessage {
        val trackId = command.trackId.takeIf { it.isNotBlank() }
            ?: playbackController.playbackState.value.currentTrack?.id
            ?: return WearFeedbackMessage("Kein Song ausgewählt", isError = true)

        val currentFavorite = trackDao.observeIsFavorite(trackId).first() == true
        if (command.targetFavorite != currentFavorite) {
            playbackController.updateTrackFavorite(trackId, command.targetFavorite)
            syncRepository.setTrackFavorite(trackId, command.targetFavorite)
        }

        val initialRefs = playlistDao.observeRefsForTrack(trackId).first()
            .associate { it.playlistId to it.playlistItemId }
        val diff = PlaylistMembershipDiff.calculate(
            initial = initialRefs.keys,
            target = command.targetPlaylistIds.toSet(),
        )
        diff.playlistIdsToAdd.forEach { playlistId ->
            playlistRepository.addTracksToPlaylist(playlistId, listOf(trackId))
        }
        diff.playlistIdsToRemove.forEach { playlistId ->
            val itemId = initialRefs[playlistId] ?: return@forEach
            playlistRepository.removeTrackFromPlaylist(playlistId, itemId)
        }
        return WearFeedbackMessage("Gespeichert")
    }

    suspend fun buildCollectionTracks(
        request: WearCollectionTracksRequest,
    ): WearCollectionTracksResponse {
        val tracks = resolveTracksForItem(request.kind, request.itemId)
        return WearCollectionTracksResponse(
            requestId = request.requestId,
            kind = request.kind,
            itemId = request.itemId,
            title = request.title,
            subtitle = "${tracks.size} Titel",
            tracks = tracks.take(80).map(WearSnapshotMapper::toWearTrackItem),
        )
    }

    suspend fun handlePlayItem(command: WearPlayItemCommand): WearFeedbackMessage {
        if (command.kind == WearBrowseKind.LIBRARY_SHUFFLE) {
            playbackController.playLibraryShuffle(downloadedOnly = false)
            return WearFeedbackMessage("Library Shuffle gestartet")
        }
        if (command.kind == WearBrowseKind.CATALOG_SHUFFLE) {
            val allTracks = libraryRepository.observeAllTracks().first()
            if (allTracks.isEmpty()) {
                return WearFeedbackMessage("Keine Titel im Katalog", isError = true)
            }
            playbackController.playTracks(
                tracks = allTracks,
                startIndex = 0,
                shuffle = true,
                contextLabel = "Katalog",
            )
            return WearFeedbackMessage("Katalog Shuffle gestartet")
        }
        if (command.kind == WearBrowseKind.TRACK) {
            val allTracks = libraryRepository.observeAllTracks().first()
            val index = allTracks.indexOfFirst { it.id == command.itemId }
            if (index >= 0) {
                playbackController.playTracks(
                    tracks = allTracks,
                    startIndex = index,
                    shuffle = command.shuffle,
                    contextLabel = "Katalog",
                )
                return WearFeedbackMessage("Wiedergabe gestartet")
            }
            return WearFeedbackMessage("Song nicht gefunden", isError = true)
        }

        val tracks = resolveTracksForItem(command.kind, command.itemId)
        if (tracks.isEmpty()) {
            return WearFeedbackMessage("Keine Titel gefunden", isError = true)
        }
        val startIndex = command.startTrackId?.let { target ->
            tracks.indexOfFirst { it.id == target }.takeIf { it >= 0 }
        } ?: 0
        playbackController.playTracks(
            tracks = tracks,
            startIndex = startIndex,
            shuffle = command.shuffle,
            contextLabel = null,
        )
        return WearFeedbackMessage("Wiedergabe gestartet")
    }

    private suspend fun resolveTracksForItem(kind: WearBrowseKind, itemId: String): List<Track> =
        when (kind) {
            WearBrowseKind.FAVORITES -> libraryRepository.observeFavoriteTracks().first()
            WearBrowseKind.DOWNLOADED -> libraryRepository.observeDownloadedTracks().first()
            WearBrowseKind.PLAYLIST -> libraryRepository.observePlaylistTracks(itemId).first()
            WearBrowseKind.ALBUM -> libraryRepository.observeAlbumTracks(itemId).first()
            WearBrowseKind.ARTIST -> libraryRepository.observeArtistTracks(itemId).first()
            WearBrowseKind.DAYLIST,
            WearBrowseKind.SMART_MIX,
            -> resolveSmartMixTracks(itemId)
            WearBrowseKind.PLAYLIST_FOLDER,
            WearBrowseKind.TRACK,
            WearBrowseKind.LIBRARY_SHUFFLE,
            WearBrowseKind.CATALOG_SHUFFLE,
            -> emptyList()
        }

    private suspend fun resolveSmartMixTracks(routeKey: String): List<Track> {
        val allTracks = libraryRepository.observeAllTracks().first()
        val allAlbums = libraryRepository.observeAllAlbums().first()
        val allArtists = libraryRepository.observeAllArtists().first()
        val playlists = libraryRepository.observeAllPlaylists().first()
        val prefs = preferencesDataStore.userPreferences.first()
        val feed = HomeDiscoveryEngine.buildHomeFeed(
            allTracks = allTracks,
            allAlbums = allAlbums,
            allArtists = allArtists,
            playlists = playlists,
            pinnedKeys = prefs.pinnedLibraryKeys,
            slot = DaylistSlot.current(),
            daylistRefreshNonce = 0L,
            isOffline = false,
            jellyfinInstantMixTracks = emptyList(),
            jellyfinInstantMixFromServer = false,
        )
        val mixType = SmartMixType.fromRouteKey(routeKey)
        if (mixType == SmartMixType.DAYLIST) {
            return feed.daylist?.tracks.orEmpty()
        }
        return feed.smartMixes.firstOrNull { it.type == mixType }?.tracks.orEmpty()
    }
}
