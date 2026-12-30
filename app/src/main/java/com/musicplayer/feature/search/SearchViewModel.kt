package com.musicplayer.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.core.common.AppResult
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.SearchFilterScope
import com.musicplayer.core.model.SearchResults
import com.musicplayer.core.model.SearchTopResult
import com.musicplayer.core.model.Track
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.core.network.OfflineStatus
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.SyncRepository
import com.musicplayer.player.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.musicplayer.player.QueueContextKind

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: SearchResults = SearchResults(),
    val activeTrackId: String? = null,
    val offlineStatus: OfflineStatus = OfflineStatus(),
    val errorMessage: String? = null,
    val recentSearches: List<String> = emptyList(),
    val selectedFilter: SearchFilterScope = SearchFilterScope.ALL,
) {
    val isOffline: Boolean get() = offlineStatus.isOffline
}

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val syncRepository: SyncRepository,
    private val playbackController: PlaybackController,
    private val offlineStateProvider: OfflineStateProvider,
    private val preferencesDataStore: UserPreferencesDataStore,
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")
    private val searchTrigger = MutableStateFlow(0)
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            offlineStateProvider.offlineStatus.collectLatest { status ->
                val wasOffline = _uiState.value.offlineStatus.isOffline
                _uiState.update { it.copy(offlineStatus = status) }
                if (wasOffline != status.isOffline && _uiState.value.query.isNotBlank()) {
                    searchTrigger.update { it + 1 }
                }
            }
        }
        viewModelScope.launch {
            playbackController.playbackState
                .map { it.currentTrack?.id }
                .distinctUntilChanged()
                .collectLatest { trackId ->
                    _uiState.update { it.copy(activeTrackId = trackId) }
                }
        }
        viewModelScope.launch {
            preferencesDataStore.userPreferences
                .map { it.recentSearches }
                .distinctUntilChanged()
                .collectLatest { recent ->
                    _uiState.update { it.copy(recentSearches = recent) }
                }
        }

        val debouncedQuery = queryFlow
            .debounce(80L)
            .distinctUntilChanged()
        val manualSearchRequests = searchTrigger
            .drop(1)
            .map { queryFlow.value }
        viewModelScope.launch {
            merge(debouncedQuery, manualSearchRequests)
                .collectLatest { query -> performSearch(query) }
        }
    }

    private suspend fun performSearch(query: String) {
        if (query.isBlank()) {
            _uiState.update {
                it.copy(
                    isSearching = false,
                    results = SearchResults(),
                    errorMessage = null,
                )
            }
            return
        }

        _uiState.update { it.copy(isSearching = true, errorMessage = null) }
        when (val result = libraryRepository.search(query)) {
            is AppResult.Success -> {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        results = result.data,
                        errorMessage = null,
                    )
                }
            }

            is AppResult.Error -> {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        errorMessage = result.error.message,
                    )
                }
            }
        }
    }

    fun onQueryChanged(value: String) {
        _uiState.update { it.copy(query = value) }
        queryFlow.value = value
    }

    fun onClearQuery() {
        onQueryChanged("")
    }

    fun onFilterSelected(scope: SearchFilterScope) {
        _uiState.update { it.copy(selectedFilter = scope) }
    }

    fun onSearchSubmitted() {
        rememberCurrentQuery()
    }

    fun onSearchResultOpened() {
        rememberCurrentQuery()
    }

    fun onRecentSearchSelected(query: String) {
        onQueryChanged(query)
        viewModelScope.launch { preferencesDataStore.addRecentSearch(query) }
    }

    fun onRemoveRecentSearch(query: String) {
        viewModelScope.launch { preferencesDataStore.removeRecentSearch(query) }
    }

    fun onClearRecentSearches() {
        viewModelScope.launch { preferencesDataStore.clearRecentSearches() }
    }

    private fun rememberCurrentQuery() {
        val query = uiState.value.query
        if (query.isBlank()) return
        viewModelScope.launch { preferencesDataStore.addRecentSearch(query) }
    }

    fun onPlayTrack(tracks: List<Track>, index: Int) {
        val tapped = tracks.getOrNull(index) ?: return
        rememberCurrentQuery()
        val isOffline = uiState.value.isOffline
        if (isOffline && !tapped.isDownloaded) return
        val playable = if (isOffline) tracks.filter { it.isDownloaded } else tracks
        val resolvedIndex = playable.indexOfFirst { it.id == tapped.id }.coerceAtLeast(0)
        if (playable.isNotEmpty()) {
            playbackController.playTracks(tracks = playable, startIndex = resolvedIndex)
        }
    }

    fun onPlayNext(track: Track) = playbackController.playNext(track)

    fun onPlayTopResult(result: SearchTopResult) {
        rememberCurrentQuery()
        when (result) {
            is SearchTopResult.TrackResult -> onPlayTrack(listOf(result.track), 0)
            is SearchTopResult.AlbumResult -> viewModelScope.launch {
                val isOffline = uiState.value.isOffline
                val tracks = libraryRepository.getPlayableTracksForAlbum(result.album.id)
                val playable = if (isOffline) tracks.filter { it.isDownloaded } else tracks
                if (playable.isNotEmpty()) {
                    playbackController.playTracks(
                        tracks = playable,
                        startIndex = 0,
                        contextLabel = result.album.title,
                        contextKind = QueueContextKind.ALBUM,
                        contextId = result.album.id,
                    )
                }
            }

            is SearchTopResult.PlaylistResult -> viewModelScope.launch {
                val isOffline = uiState.value.isOffline
                val tracks = libraryRepository.getPlayableTracksForPlaylist(result.playlist.id)
                val playable = if (isOffline) tracks.filter { it.isDownloaded } else tracks
                if (playable.isNotEmpty()) {
                    playbackController.playTracks(
                        tracks = playable,
                        startIndex = 0,
                        contextLabel = result.playlist.name,
                        contextKind = QueueContextKind.PLAYLIST,
                        contextId = result.playlist.id,
                    )
                }
            }

            is SearchTopResult.ArtistResult -> Unit
        }
    }

    fun onAddToQueue(track: Track) = playbackController.addToQueue(track)

    fun onToggleFavorite(track: Track) {
        val target = !track.isFavorite
        playbackController.updateTrackFavorite(track.id, target)
        _uiState.update { state ->
            state.copy(
                results = state.results.copy(
                    tracks = state.results.tracks.map {
                        if (it.id == track.id) it.copy(isFavorite = target) else it
                    },
                ),
            )
        }
        viewModelScope.launch {
            syncRepository.setTrackFavorite(track.id, target)
        }
    }
}
