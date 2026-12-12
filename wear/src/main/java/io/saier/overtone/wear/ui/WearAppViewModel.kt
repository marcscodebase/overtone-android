package io.saier.overtone.wear.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.saier.overtone.wear.data.WearCompanionRepository
import io.saier.overtone.wear.data.WearConnectionMode
import io.saier.overtone.wear.protocol.WearBrowseItem
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearVolumeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CatalogCategoryTab(val label: String) {
    ALBUMS("Alben"),
    ARTISTS("Künstler"),
    PLAYLISTS("Playlists"),
    TRACKS("Titel"),
}

data class PlaylistPickerOverlayState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val snapshot: WearPlaylistPickerSnapshot? = null,
    val selectedFavorite: Boolean = false,
    val selectedPlaylistIds: Set<String> = emptySet(),
)

data class CollectionDetailOverlayState(
    val isLoading: Boolean = false,
    val kind: WearBrowseKind,
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val response: WearCollectionTracksResponse? = null,
)

data class WearAppUiState(
    val connectionMode: WearConnectionMode = WearConnectionMode.SEARCHING_PHONE,
    val playback: WearPlaybackState = WearPlaybackState(),
    val artworkBitmap: Bitmap? = null,
    val volume: WearVolumeState = WearVolumeState(),
    val showVolumeOverlay: Boolean = false,
    val home: WearHomeSnapshot = WearHomeSnapshot(),
    val library: WearLibrarySnapshot = WearLibrarySnapshot(),
    val catalog: WearCatalogSnapshot = WearCatalogSnapshot(),
    val selectedCatalogTab: CatalogCategoryTab = CatalogCategoryTab.ALBUMS,
    val playlistPicker: PlaylistPickerOverlayState? = null,
    val collectionDetail: CollectionDetailOverlayState? = null,
    val showQualityPicker: Boolean = false,
    val feedbackBanner: String? = null,
)

sealed interface WearNavigationEvent {
    data object ScrollToVinylStart : WearNavigationEvent
}

class WearAppViewModel(
    private val repository: WearCompanionRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WearAppUiState())
    val uiState: StateFlow<WearAppUiState> = _uiState.asStateFlow()

    private val _navigationEvents = MutableSharedFlow<WearNavigationEvent>(extraBufferCapacity = 4)
    val navigationEvents: SharedFlow<WearNavigationEvent> = _navigationEvents.asSharedFlow()

    private var feedbackClearJob: Job? = null
    private var volumeHideJob: Job? = null

    init {
        repository.start()

        viewModelScope.launch {
            combine(
                repository.connectionMode,
                repository.playbackState,
                repository.artworkBitmap,
                repository.volumeState,
            ) { mode, playback, artwork, volume ->
                CoreStreamBundle(mode, playback, artwork, volume)
            }.collect { core ->
                _uiState.update { current ->
                    current.copy(
                        connectionMode = core.mode,
                        playback = core.playback,
                        artworkBitmap = core.artwork,
                        volume = core.volume,
                    )
                }
            }
        }

        viewModelScope.launch {
            combine(
                repository.homeSnapshot,
                repository.librarySnapshot,
                repository.catalogSnapshot,
            ) { home, library, catalog ->
                Triple(home, library, catalog)
            }.collect { (home, library, catalog) ->
                _uiState.update { current ->
                    current.copy(
                        home = home,
                        library = library,
                        catalog = catalog,
                    )
                }
            }
        }

        viewModelScope.launch {
            repository.feedbackMessages.collect { msg ->
                showFeedback(msg.text)
            }
        }
    }

    fun requestSync() {
        viewModelScope.launch { repository.requestSync() }
    }

    fun togglePlayPause() {
        viewModelScope.launch { repository.togglePlayPause() }
    }

    fun skipNext() {
        viewModelScope.launch { repository.skipNext() }
    }

    fun skipPrevious() {
        viewModelScope.launch { repository.skipPrevious() }
    }

    fun seekTo(positionMs: Long) {
        viewModelScope.launch { repository.seekTo(positionMs) }
    }

    fun toggleShuffle() {
        viewModelScope.launch { repository.toggleShuffle() }
    }

    fun cycleRepeat() {
        viewModelScope.launch { repository.cycleRepeat() }
    }

    fun adjustVolume(delta: Int) {
        if (delta == 0) return
        _uiState.update { it.copy(showVolumeOverlay = true) }
        volumeHideJob?.cancel()
        volumeHideJob = viewModelScope.launch {
            delay(VOLUME_OVERLAY_MS)
            _uiState.update { it.copy(showVolumeOverlay = false) }
        }
        viewModelScope.launch {
            repository.adjustVolume(delta)
        }
    }

    /**
     * Implements Issue #5's 2-step save button interaction:
     * - First tap on an unsaved song immediately adds it to Favorites.
     * - Pressing the save button again opens the Playlist & Favorites selector.
     */
    fun onSaveButtonClicked() {
        val playback = _uiState.value.playback
        val trackId = playback.trackId ?: return
        if (!playback.isSaved) {
            viewModelScope.launch {
                repository.quickAddToFavorites()
            }
        } else {
            openPlaylistPicker(trackId)
        }
    }

    fun openPlaylistPicker(trackId: String) {
        _uiState.update {
            it.copy(playlistPicker = PlaylistPickerOverlayState(isLoading = true))
        }
        viewModelScope.launch {
            val snapshot = repository.loadPlaylistPicker(trackId)
            if (snapshot == null) {
                _uiState.update { it.copy(playlistPicker = null) }
                showFeedback("Playlists nicht verfügbar")
            } else {
                _uiState.update {
                    it.copy(
                        playlistPicker = PlaylistPickerOverlayState(
                            isLoading = false,
                            snapshot = snapshot,
                            selectedFavorite = snapshot.isFavorite,
                            selectedPlaylistIds = snapshot.playlists
                                .filter { pl -> pl.isSelected }
                                .map { pl -> pl.id }
                                .toSet(),
                        ),
                    )
                }
            }
        }
    }

    fun togglePickerFavorite() {
        _uiState.update { state ->
            val picker = state.playlistPicker ?: return@update state
            state.copy(playlistPicker = picker.copy(selectedFavorite = !picker.selectedFavorite))
        }
    }

    fun togglePickerPlaylist(playlistId: String) {
        _uiState.update { state ->
            val picker = state.playlistPicker ?: return@update state
            val next = if (playlistId in picker.selectedPlaylistIds) {
                picker.selectedPlaylistIds - playlistId
            } else {
                picker.selectedPlaylistIds + playlistId
            }
            state.copy(playlistPicker = picker.copy(selectedPlaylistIds = next))
        }
    }

    fun commitPlaylistPicker() {
        val picker = _uiState.value.playlistPicker ?: return
        val snapshot = picker.snapshot ?: return
        _uiState.update { it.copy(playlistPicker = picker.copy(isSaving = true)) }
        viewModelScope.launch {
            repository.applySaveSelection(
                trackId = snapshot.trackId,
                targetFavorite = picker.selectedFavorite,
                targetPlaylistIds = picker.selectedPlaylistIds,
            )
            _uiState.update { it.copy(playlistPicker = null) }
        }
    }

    fun openQualityPicker() {
        _uiState.update { it.copy(showQualityPicker = true) }
    }

    fun dismissQualityPicker() {
        _uiState.update { it.copy(showQualityPicker = false) }
    }

    fun selectStreamQuality(quality: WearStreamQuality) {
        _uiState.update { it.copy(showQualityPicker = false) }
        viewModelScope.launch {
            repository.setStreamQuality(quality)
        }
    }

    fun dismissPlaylistPicker() {
        _uiState.update { it.copy(playlistPicker = null) }
    }

    fun selectCatalogTab(tab: CatalogCategoryTab) {
        _uiState.update { it.copy(selectedCatalogTab = tab) }
    }

    fun onBrowseItemClicked(item: WearBrowseItem) {
        if (item.kind == WearBrowseKind.TRACK) {
            playItemAndReturnToVinyl(
                kind = WearBrowseKind.TRACK,
                itemId = item.id,
                startTrackId = item.id,
                shuffle = false,
            )
            return
        }
        _uiState.update {
            it.copy(
                collectionDetail = CollectionDetailOverlayState(
                    isLoading = true,
                    kind = item.kind,
                    itemId = item.id,
                    title = item.title,
                    subtitle = item.subtitle,
                    artworkUrl = item.artworkUrl,
                ),
            )
        }
        viewModelScope.launch {
            val response = repository.loadCollectionTracks(item.kind, item.id, item.title)
            _uiState.update { current ->
                val detail = current.collectionDetail ?: return@update current
                if (detail.itemId != item.id || detail.kind != item.kind) return@update current
                current.copy(
                    collectionDetail = detail.copy(
                        isLoading = false,
                        subtitle = response.subtitle.ifBlank { detail.subtitle },
                        response = response,
                    ),
                )
            }
        }
    }

    fun dismissCollectionDetail() {
        _uiState.update { it.copy(collectionDetail = null) }
    }

    fun playLibraryShuffle() {
        playItemAndReturnToVinyl(
            kind = WearBrowseKind.LIBRARY_SHUFFLE,
            itemId = "library",
            startTrackId = null,
            shuffle = true,
        )
    }

    fun playCatalogShuffle() {
        playItemAndReturnToVinyl(
            kind = WearBrowseKind.CATALOG_SHUFFLE,
            itemId = "catalog",
            startTrackId = null,
            shuffle = true,
        )
    }

    fun playItemAndReturnToVinyl(
        kind: WearBrowseKind,
        itemId: String,
        startTrackId: String? = null,
        shuffle: Boolean = false,
    ) {
        viewModelScope.launch {
            repository.playItem(kind, itemId, startTrackId, shuffle)
            _uiState.update { it.copy(collectionDetail = null) }
            _navigationEvents.tryEmit(WearNavigationEvent.ScrollToVinylStart)
        }
    }

    private fun showFeedback(message: String) {
        _uiState.update { it.copy(feedbackBanner = message) }
        feedbackClearJob?.cancel()
        feedbackClearJob = viewModelScope.launch {
            delay(FEEDBACK_BANNER_MS)
            _uiState.update { it.copy(feedbackBanner = null) }
        }
    }

    override fun onCleared() {
        repository.stop()
        super.onCleared()
    }

    private data class CoreStreamBundle(
        val mode: WearConnectionMode,
        val playback: WearPlaybackState,
        val artwork: Bitmap?,
        val volume: WearVolumeState,
    )

    companion object {
        private const val FEEDBACK_BANNER_MS = 2_200L
        private const val VOLUME_OVERLAY_MS = 1_600L

        fun factory(repository: WearCompanionRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    WearAppViewModel(repository) as T
            }
    }
}
