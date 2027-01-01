package com.musicplayer.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistFolderCodec
import com.musicplayer.core.model.PlaylistFolderGroup
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.core.network.OfflineStatus
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.PlaylistRepository
import com.musicplayer.data.worker.OfflineSyncScheduler
import com.musicplayer.player.PlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.musicplayer.player.QueueContextKind

data class LibraryUiState(
    val selectedFilter: LibraryFilter? = null,
    val selectedSort: LibrarySort = LibrarySort.ALPHABETICAL,
    val selectedPlaylistFolder: String? = null,
    val items: List<LibraryListItem> = emptyList(),
    val playlistFolders: List<PlaylistFolderGroup> = emptyList(),
    val offlineStatus: OfflineStatus = OfflineStatus(),
    val isRefreshing: Boolean = false,
) {
    val isOffline: Boolean get() = offlineStatus.isOffline

    val activeFolderGroup: PlaylistFolderGroup?
        get() = selectedPlaylistFolder?.let { name ->
            playlistFolders.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val playbackController: PlaybackController,
    private val offlineStateProvider: OfflineStateProvider,
    private val offlineSyncScheduler: OfflineSyncScheduler,
) : ViewModel() {

    private var shuffleLibraryJob: Job? = null

    val offlineStatus: StateFlow<OfflineStatus> = offlineStateProvider.offlineStatus

    val existingPlaylistFolders: StateFlow<List<String>> = libraryRepository.observeAllPlaylists()
        .map(PlaylistFolderCodec::distinctFolderNames)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private data class SelectionState(
        val filter: LibraryFilter? = null,
        val sort: LibrarySort = LibrarySort.ALPHABETICAL,
        val playlistFolder: String? = null,
    )

    private val selectionState = MutableStateFlow(SelectionState())

    private val pinnedKeysFlow = preferencesDataStore.userPreferences
        .map { it.pinnedLibraryKeys }
        .distinctUntilChanged()

    private val collectionCountsFlow = combine(
        libraryRepository.observeFavoriteTracks().map { it.size }.distinctUntilChanged(),
        libraryRepository.observeDownloadedTracks().map { tracks ->
            tracks.size to tracks.mapNotNull { it.albumId }.toSet()
        }.distinctUntilChanged(),
    ) { favCount, (dlCount, dlAlbumIds) ->
        Triple(favCount, dlCount, dlAlbumIds)
    }

    private val curatedSourcesFlow = combine(
        collectionCountsFlow,
        libraryRepository.observeAllPlaylists(),
        libraryRepository.observeAllAlbums(),
        libraryRepository.observeAllArtists(),
    ) { counts, playlists, albums, artists ->
        CuratedSources(
            favoriteTrackCount = counts.first,
            downloadedTrackCount = counts.second,
            downloadedAlbumIds = counts.third,
            playlists = playlists,
            albums = albums,
            artists = artists,
        )
    }

    private val controlsFlow = combine(
        selectionState,
        pinnedKeysFlow,
        offlineStateProvider.offlineStatus,
    ) { selection, pinnedKeys, offline ->
        LibraryControls(
            filter = selection.filter,
            sort = selection.sort,
            folder = selection.playlistFolder,
            pinnedKeys = pinnedKeys,
            offlineStatus = offline,
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        curatedSourcesFlow,
        controlsFlow,
        libraryRepository.isSyncing,
    ) { sources, controls, syncing ->
        val (folders, rootPlaylists) = PlaylistFolderCodec.groupPlaylists(sources.playlists)
        val builtItems = LibraryListBuilder.build(
            favoriteTrackCount = sources.favoriteTrackCount,
            downloadedTrackCount = sources.downloadedTrackCount,
            downloadedAlbumIds = sources.downloadedAlbumIds,
            playlistFolders = folders,
            rootPlaylists = rootPlaylists,
            allAlbums = sources.albums,
            allArtists = sources.artists,
            activeFilter = controls.filter,
            sort = controls.sort,
            pinnedKeys = controls.pinnedKeys,
        )
        val resolvedFolder = controls.folder?.takeIf { target ->
            (controls.filter == null || controls.filter == LibraryFilter.PLAYLISTS) &&
                folders.any { it.name.equals(target, ignoreCase = true) }
        }
        LibraryUiState(
            selectedFilter = controls.filter,
            selectedSort = controls.sort,
            selectedPlaylistFolder = resolvedFolder,
            items = builtItems,
            playlistFolders = folders,
            offlineStatus = controls.offlineStatus,
            isRefreshing = syncing,
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LibraryUiState(),
        )

    private data class CuratedSources(
        val favoriteTrackCount: Int,
        val downloadedTrackCount: Int,
        val downloadedAlbumIds: Set<String>,
        val playlists: List<Playlist>,
        val albums: List<Album>,
        val artists: List<Artist>,
    )

    private data class LibraryControls(
        val filter: LibraryFilter?,
        val sort: LibrarySort,
        val folder: String?,
        val pinnedKeys: List<String>,
        val offlineStatus: OfflineStatus,
    )

    fun refreshLibrary() {
        viewModelScope.launch {
            libraryRepository.syncLibrary()
        }
    }

    fun onToggleOfflineMode() {
        val target = !offlineStateProvider.offlineStatus.value.manualOfflineMode
        if (target) {
            selectionState.update { it.copy(filter = LibraryFilter.DOWNLOADED, playlistFolder = null) }
        }
        viewModelScope.launch {
            offlineStateProvider.setManualOfflineMode(target)
            if (!target) {
                offlineSyncScheduler.scheduleFlush()
            }
        }
    }

    fun onDisableManualOfflineMode() {
        viewModelScope.launch {
            offlineStateProvider.setManualOfflineMode(false)
            offlineSyncScheduler.scheduleFlush()
        }
    }

    /**
     * Spotify-style toggleable filter chip: tapping an active filter clears it back to the
     * unified list. Passing `forceSelect = true` (e.g., from Home -> Show all playlists) always
     * selects the chip cleanly without toggling it off.
     */
    fun onFilterSelected(filter: LibraryFilter?, forceSelect: Boolean = false) {
        selectionState.update { current ->
            val next = if (!forceSelect && filter != null && current.filter == filter) {
                null
            } else {
                filter
            }
            val nextFolder = if (next != null && next != LibraryFilter.PLAYLISTS) {
                null
            } else {
                current.playlistFolder
            }
            current.copy(filter = next, playlistFolder = nextFolder)
        }
    }

    fun onClearFilter() {
        selectionState.update { it.copy(filter = null, playlistFolder = null) }
    }

    fun onSortSelected(sort: LibrarySort) {
        selectionState.update { it.copy(sort = sort) }
    }

    fun onTogglePin(pinKey: String) {
        viewModelScope.launch {
            preferencesDataStore.toggleLibraryPin(pinKey)
        }
    }

    fun onOpenPlaylistFolder(folderName: String) {
        selectionState.update { it.copy(playlistFolder = folderName) }
    }

    fun onClosePlaylistFolder() {
        selectionState.update { it.copy(playlistFolder = null) }
    }

    fun onShuffleLibrary() {
        val state = uiState.value
        val activeFolder = state.activeFolderGroup
        val useDownloadedOnly = state.isOffline || state.selectedFilter == LibraryFilter.DOWNLOADED

        var includeFavorites = false
        var includeDownloaded = false
        val playlistIds = LinkedHashSet<String>()
        val albumIds = LinkedHashSet<String>()
        val artistIds = LinkedHashSet<String>()

        if (activeFolder != null) {
            activeFolder.playlists.forEach { playlistIds += it.id }
        } else {
            state.items.forEach { item ->
                when (item) {
                    is LibraryListItem.BuiltInCollection -> when (item.section) {
                        LibraryCollectionSection.FAVORITES -> includeFavorites = true
                        LibraryCollectionSection.DOWNLOADED -> includeDownloaded = true
                    }
                    is LibraryListItem.PlaylistFolderItem -> {
                        item.folder.playlists.forEach { playlistIds += it.id }
                    }
                    is LibraryListItem.PlaylistItem -> {
                        playlistIds += item.playlist.id
                    }
                    is LibraryListItem.AlbumItem -> {
                        albumIds += item.album.id
                    }
                    is LibraryListItem.ArtistItem -> {
                        artistIds += item.artist.id
                    }
                }
            }
        }

        val contextLabel = when {
            activeFolder != null -> activeFolder.name
            state.selectedFilter == LibraryFilter.DOWNLOADED -> "Downloaded"
            state.selectedFilter == LibraryFilter.PLAYLISTS -> "Playlists"
            state.selectedFilter == LibraryFilter.ALBUMS -> "Library Albums"
            state.selectedFilter == LibraryFilter.ARTISTS -> "Library Artists"
            else -> "Your Library"
        }

        shuffleLibraryJob?.cancel()
        shuffleLibraryJob = viewModelScope.launch {
            val tracks = libraryRepository.getLibraryTracksForItems(
                includeFavorites = includeFavorites,
                includeDownloaded = includeDownloaded,
                playlistIds = playlistIds,
                albumIds = albumIds,
                artistIds = artistIds,
                downloadedOnly = useDownloadedOnly,
            )
            if (tracks.isNotEmpty()) {
                playbackController.playTracks(
                    tracks = tracks,
                    startIndex = 0,
                    shuffle = true,
                    contextLabel = contextLabel,
                    contextKind = QueueContextKind.LIBRARY,
                )
            }
        }
    }

    fun onCreatePlaylist(name: String, folderName: String? = null) {
        viewModelScope.launch {
            playlistRepository.createPlaylist(name = name, folderName = folderName)
        }
    }

    fun onMovePlaylistToFolder(playlistId: String, folderName: String?) {
        viewModelScope.launch {
            playlistRepository.movePlaylistToFolder(playlistId, folderName)
        }
    }

    fun onRenameFolder(oldFolderName: String, newFolderName: String) {
        val normalizedNew = PlaylistFolderCodec.normalizeFolderName(newFolderName) ?: return
        selectionState.update { current ->
            if (current.playlistFolder?.equals(oldFolderName, ignoreCase = true) == true) {
                current.copy(playlistFolder = normalizedNew)
            } else {
                current
            }
        }
        viewModelScope.launch {
            playlistRepository.renameFolder(oldFolderName, normalizedNew)
        }
    }

    fun onUngroupFolder(folderName: String) {
        selectionState.update { current ->
            if (current.playlistFolder?.equals(folderName, ignoreCase = true) == true) {
                current.copy(playlistFolder = null)
            } else {
                current
            }
        }
        viewModelScope.launch {
            playlistRepository.renameFolder(folderName, null)
        }
    }
}
