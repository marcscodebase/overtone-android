package com.musicplayer.feature.library

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.musicplayer.core.common.AppResult
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.PlaylistTrackEntry
import com.musicplayer.core.model.SearchResults
import com.musicplayer.core.model.Track
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.core.network.OfflineStatus
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.PlaylistRepository
import com.musicplayer.player.PlaybackController
import com.musicplayer.player.PlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createPrefsStore(fileName: String, scope: TestScope): UserPreferencesDataStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempFolder.newFile(fileName) },
        )
        return UserPreferencesDataStore(dataStore)
    }

    @Test
    fun togglesFiltersSortingAndPinningInUnifiedLibrary() = runTest(testDispatcher) {
        val albums = listOf(
            Album("a1", "Zebra", null, "Artist A", 2020, 10, isFavorite = true, dateAdded = 200L, artworkUrl = null),
            Album("a2", "Alpha", null, "Artist B", 2021, 8, isFavorite = true, dateAdded = 100L, artworkUrl = null),
        )
        val prefsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefsStore = createPrefsStore("lib_vm_1.preferences_pb", prefsScope)
        val viewModel = LibraryViewModel(
            libraryRepository = FakeLibraryRepository(albums),
            playlistRepository = FakePlaylistRepository(),
            preferencesDataStore = prefsStore,
            playbackController = FakePlaybackController(),
            offlineStateProvider = FakeOfflineStateProvider(),
            offlineSyncScheduler = object : com.musicplayer.data.worker.OfflineSyncScheduler {
                override fun scheduleFlush() = Unit
            },
        )

        try {
            viewModel.uiState.test {
                skipItems(1) // initial empty state
                val unified = awaitItem()
                assertNull(unified.selectedFilter)
                assertTrue(unified.items.any { it.pinKey == LibraryListItem.albumPinKey("a1") })

                viewModel.onFilterSelected(LibraryFilter.ALBUMS)
                val albumsAlpha = awaitItem()
                assertEquals(LibraryFilter.ALBUMS, albumsAlpha.selectedFilter)
                assertEquals(listOf("Alpha", "Zebra"), albumsAlpha.items.map { it.title })

                viewModel.onSortSelected(LibrarySort.RECENTLY_ADDED)
                val albumsRecent = awaitItem()
                assertEquals(listOf("Zebra", "Alpha"), albumsRecent.items.map { it.title })

                // Tapping active chip again clears filter back to unified view
                viewModel.onFilterSelected(LibraryFilter.ALBUMS)
                val backToUnified = awaitItem()
                assertNull(backToUnified.selectedFilter)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            viewModel.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
            prefsScope.cancel()
            advanceUntilIdle()
        }
    }

    @Test
    fun shuffleLibraryPlaysOnlyCuratedLibraryItemsAndRespectsFiltersAndOffline() = runTest(testDispatcher) {
        val fakePlayer = FakePlaybackController()
        val offlineProvider = FakeOfflineStateProvider()
        val prefsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefsStore = createPrefsStore("lib_vm_2.preferences_pb", prefsScope)

        val favTrack = testTrack("t_fav", albumId = "a_other", artistId = "ar_other", isFavorite = true)
        val dlTrack = testTrack("t_dl", albumId = "a_dl", artistId = "ar_other", isDownloaded = true)
        val playlistTrack = testTrack("t_pl", albumId = "a_other", artistId = "ar_other")
        val folderPlaylistTrack = testTrack("t_folder_pl", albumId = "a_other", artistId = "ar_other")
        val favAlbumTrack = testTrack("t_fav_album", albumId = "a_fav", artistId = "ar_other")
        val favArtistTrack = testTrack("t_fav_artist", albumId = "a_other", artistId = "ar_fav")
        val catalogOnlyTrack = testTrack("t_catalog_only", albumId = "a_catalog", artistId = "ar_catalog")

        val albums = listOf(
            Album("a_fav", "Fav Album", null, "Artist", 2020, 5, isFavorite = true, dateAdded = 200L, artworkUrl = null),
            Album("a_dl", "Downloaded Album", null, "Artist", 2021, 5, isFavorite = false, dateAdded = 150L, artworkUrl = null),
            Album("a_catalog", "Catalog Only Album", null, "Other", 2022, 5, isFavorite = false, dateAdded = 100L, artworkUrl = null),
        )
        val artists = listOf(
            Artist("ar_fav", "Fav Artist", 1, isFavorite = true, artworkUrl = null),
            Artist("ar_catalog", "Catalog Only Artist", 1, isFavorite = false, artworkUrl = null),
        )
        val playlists = listOf(
            Playlist("p1", "Root Playlist", 1, false, null, folderName = null),
            Playlist("p2", "Workout Mix", 1, false, null, folderName = "Workout"),
        )
        val repo = FakeLibraryRepository(
            albums = albums,
            artists = artists,
            playlists = playlists,
            favoriteTracks = listOf(favTrack),
            downloadedTracks = listOf(dlTrack),
            playlistTracksById = mapOf(
                "p1" to listOf(playlistTrack),
                "p2" to listOf(folderPlaylistTrack),
            ),
            allTracks = listOf(
                favTrack,
                dlTrack,
                playlistTrack,
                folderPlaylistTrack,
                favAlbumTrack,
                favArtistTrack,
                catalogOnlyTrack,
            ),
        )

        val viewModel = LibraryViewModel(
            libraryRepository = repo,
            playlistRepository = FakePlaylistRepository(),
            preferencesDataStore = prefsStore,
            playbackController = fakePlayer,
            offlineStateProvider = offlineProvider,
            offlineSyncScheduler = object : com.musicplayer.data.worker.OfflineSyncScheduler {
                override fun scheduleFlush() = Unit
            },
        )

        try {
            viewModel.uiState.test {
                skipItems(1) // initial empty state
                val initial = awaitItem()
                assertNull(initial.selectedFilter)

                // 1. Unified Library shuffles ONLY curated Library tracks, never full catalog
                viewModel.onShuffleLibrary()
                advanceUntilIdle()
                assertTrue(fakePlayer.libraryShuffleCalls.isEmpty())
                assertEquals(1, fakePlayer.playTracksCalls.size)
                val unifiedCall = fakePlayer.playTracksCalls.last()
                assertTrue(unifiedCall.shuffle)
                assertEquals("Your Library", unifiedCall.contextLabel)
                assertEquals(
                    setOf("t_fav", "t_dl", "t_pl", "t_folder_pl", "t_fav_album", "t_fav_artist"),
                    unifiedCall.tracks.map { it.id }.toSet(),
                )

                // 2. Playlist filter shuffles only playlist tracks
                viewModel.onFilterSelected(LibraryFilter.PLAYLISTS)
                awaitItem()
                viewModel.onShuffleLibrary()
                advanceUntilIdle()
                val playlistsCall = fakePlayer.playTracksCalls.last()
                assertEquals("Playlists", playlistsCall.contextLabel)
                assertEquals(setOf("t_pl", "t_folder_pl"), playlistsCall.tracks.map { it.id }.toSet())

                // 3. Opening a playlist folder shuffles only playlists inside that folder
                viewModel.onOpenPlaylistFolder("Workout")
                awaitItem()
                viewModel.onShuffleLibrary()
                advanceUntilIdle()
                val folderCall = fakePlayer.playTracksCalls.last()
                assertEquals("Workout", folderCall.contextLabel)
                assertEquals(setOf("t_folder_pl"), folderCall.tracks.map { it.id }.toSet())

                // 4. Downloaded filter shuffles only downloaded tracks
                viewModel.onFilterSelected(LibraryFilter.DOWNLOADED)
                awaitItem()
                viewModel.onShuffleLibrary()
                advanceUntilIdle()
                val dlCall = fakePlayer.playTracksCalls.last()
                assertEquals("Downloaded", dlCall.contextLabel)
                assertEquals(setOf("t_dl"), dlCall.tracks.map { it.id }.toSet())

                // 5. Offline mode in unified Library restricts shuffle to downloaded tracks only
                viewModel.onClearFilter()
                awaitItem()
                offlineProvider.setManualOfflineMode(true)
                awaitItem()
                viewModel.onShuffleLibrary()
                advanceUntilIdle()
                val offlineCall = fakePlayer.playTracksCalls.last()
                assertEquals(setOf("t_dl"), offlineCall.tracks.map { it.id }.toSet())
                assertTrue(fakePlayer.libraryShuffleCalls.isEmpty())

                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            viewModel.viewModelScope.coroutineContext[Job]?.cancelAndJoin()
            prefsScope.cancel()
            advanceUntilIdle()
        }
    }

    private fun testTrack(
        id: String,
        albumId: String?,
        artistId: String?,
        isFavorite: Boolean = false,
        isDownloaded: Boolean = false,
    ): Track = Track(
        id = id,
        title = "Track $id",
        artistId = artistId,
        artistName = "Artist",
        albumId = albumId,
        albumName = "Album",
        trackNumber = 1,
        discNumber = 1,
        durationMs = 180_000L,
        container = "flac",
        codec = "flac",
        bitrate = 900_000,
        sampleRate = 44_100,
        bitDepth = 16,
        isFavorite = isFavorite,
        playCount = 0,
        lastPlayedAt = null,
        hasLyrics = false,
        artworkUrl = null,
        isDownloaded = isDownloaded,
        localUri = if (isDownloaded) "content://downloads/$id" else null,
    )

    private class FakeLibraryRepository(
        private val albums: List<Album>,
        private val artists: List<Artist> = emptyList(),
        private val playlists: List<Playlist> = emptyList(),
        private val favoriteTracks: List<Track> = emptyList(),
        private val downloadedTracks: List<Track> = emptyList(),
        private val playlistTracksById: Map<String, List<Track>> = emptyMap(),
        private val allTracks: List<Track> = emptyList(),
    ) : LibraryRepository {
        override val isSyncing: StateFlow<Boolean> = MutableStateFlow(false)
        override val lastFullSyncTimeMs: StateFlow<Long> = MutableStateFlow(0L)
        override fun observeRecentlyAddedAlbums(limit: Int): Flow<List<Album>> = flowOf(albums)
        override fun observeRecentlyPlayedTracks(limit: Int): Flow<List<Track>> = flowOf(emptyList())
        override fun observeFavoriteTracks(): Flow<List<Track>> = flowOf(favoriteTracks)
        override fun observeAllAlbums(): Flow<List<Album>> = flowOf(albums)
        override fun observeAllArtists(): Flow<List<Artist>> = flowOf(artists)
        override fun observeAllTracks(): Flow<List<Track>> = flowOf(allTracks)
        override fun observeAllPlaylists(): Flow<List<Playlist>> = flowOf(playlists)
        override fun observeDownloadedTracks(): Flow<List<Track>> = flowOf(downloadedTracks)
        override fun observeAlbum(albumId: String): Flow<Album?> = flowOf(null)
        override fun observeAlbumTracks(albumId: String): Flow<List<Track>> = flowOf(emptyList())
        override fun observeArtist(artistId: String): Flow<Artist?> = flowOf(null)
        override fun observeArtistAlbums(artistId: String): Flow<List<Album>> = flowOf(emptyList())
        override fun observeArtistTracks(artistId: String): Flow<List<Track>> = flowOf(emptyList())
        override fun observePlaylist(playlistId: String): Flow<Playlist?> = flowOf(null)
        override fun observePlaylistTracks(playlistId: String): Flow<List<Track>> = flowOf(emptyList())
        override suspend fun getRandomTracks(
            limit: Int,
            downloadedOnly: Boolean,
            excludeTrackIds: Set<String>,
        ): List<Track> = emptyList()
        override suspend fun getLibraryTracksForItems(
            includeFavorites: Boolean,
            includeDownloaded: Boolean,
            playlistIds: Set<String>,
            albumIds: Set<String>,
            artistIds: Set<String>,
            downloadedOnly: Boolean,
        ): List<Track> {
            val collected = LinkedHashMap<String, Track>()
            if (includeDownloaded) downloadedTracks.forEach { collected.putIfAbsent(it.id, it) }
            if (includeFavorites) favoriteTracks.forEach { collected.putIfAbsent(it.id, it) }
            playlistIds.forEach { pid ->
                playlistTracksById[pid].orEmpty().forEach { collected.putIfAbsent(it.id, it) }
            }
            if (albumIds.isNotEmpty()) {
                allTracks.filter { it.albumId in albumIds }.forEach { collected.putIfAbsent(it.id, it) }
            }
            if (artistIds.isNotEmpty()) {
                allTracks.filter { it.artistId in artistIds }.forEach { collected.putIfAbsent(it.id, it) }
            }
            return collected.values.filter { !downloadedOnly || it.isDownloaded }
        }
        override suspend fun getInstantMix(
            seedKind: com.musicplayer.core.model.InstantMixSeedKind,
            seedId: String?,
            genreName: String?,
            limit: Int,
        ): com.musicplayer.core.model.InstantMixResult =
            com.musicplayer.core.model.InstantMixResult(emptyList(), fromJellyfinServer = false)
        override suspend fun syncLibrary(): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun syncPlaylistTracks(playlistId: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun search(query: String): AppResult<SearchResults> = AppResult.Success(SearchResults())
    }

    private class FakePlaylistRepository : PlaylistRepository {
        override fun observePlaylistTrackEntries(playlistId: String): Flow<List<PlaylistTrackEntry>> = flowOf(emptyList())
        override suspend fun createPlaylist(
            name: String,
            folderName: String?,
            initialTrackIds: List<String>,
        ): AppResult<Playlist> =
            AppResult.Success(Playlist("p1", name, initialTrackIds.size, false, null, folderName))
        override suspend fun renamePlaylist(playlistId: String, newName: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun movePlaylistToFolder(playlistId: String, folderName: String?): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun renameFolder(oldFolderName: String, newFolderName: String?): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun deletePlaylist(playlistId: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun removeTrackFromPlaylist(playlistId: String, playlistItemId: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun moveTrackInPlaylist(playlistId: String, playlistItemId: String, fromIndex: Int, toIndex: Int): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun setAutoSyncDownloaded(playlistId: String, enabled: Boolean) = Unit
        override fun triggerPlaylistDownloadSync(playlistId: String) = Unit
    }

    private data class PlayTracksCall(
        val tracks: List<Track>,
        val startIndex: Int,
        val shuffle: Boolean,
        val contextLabel: String?,
    )

    private class FakePlaybackController : PlaybackController {
        val libraryShuffleCalls = mutableListOf<Boolean>()
        val playTracksCalls = mutableListOf<PlayTracksCall>()
        override val playbackState: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
        override val feedbackMessages: SharedFlow<String> = MutableSharedFlow()
        override fun restorePersistedQueue() = Unit
        override fun playTracks(
            tracks: List<Track>,
            startIndex: Int,
            shuffle: Boolean,
            contextLabel: String?,
            contextKind: com.musicplayer.player.QueueContextKind?,
            contextId: String?,
        ) {
            playTracksCalls += PlayTracksCall(tracks, startIndex, shuffle, contextLabel)
        }
        override fun playLibraryShuffle(downloadedOnly: Boolean) {
            libraryShuffleCalls += downloadedOnly
        }
        override fun playNext(track: Track) = Unit
        override fun addToQueue(track: Track) = Unit
        override fun addToQueue(tracks: List<Track>) = Unit
        override fun skipToQueueIndex(index: Int) = Unit
        override fun removeFromQueue(index: Int) = Unit
        override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
        override fun clearManualQueue() = Unit
        override fun clearUpNext() = Unit
        override fun clearAutoplay() = Unit
        override fun reshuffleQueue() = Unit
        override fun updateTrackFavorite(trackId: String, isFavorite: Boolean) = Unit
        override fun togglePlayPause() = Unit
        override fun skipToNext() = Unit
        override fun skipToPrevious() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun toggleShuffle() = Unit
        override fun cycleRepeatMode() = Unit
        override fun setStreamQuality(selection: com.musicplayer.core.model.StreamQualitySelection) = Unit
        override fun stopAndClear() = Unit
        override fun clearError() = Unit
    }

    private class FakeOfflineStateProvider : OfflineStateProvider {
        private val state = MutableStateFlow(OfflineStatus())
        override val offlineStatus: StateFlow<OfflineStatus> = state
        override suspend fun setManualOfflineMode(enabled: Boolean) {
            state.value = state.value.copy(manualOfflineMode = enabled)
        }
    }
}
