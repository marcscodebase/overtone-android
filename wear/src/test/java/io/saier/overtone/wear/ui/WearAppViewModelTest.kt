package io.saier.overtone.wear.ui

import android.graphics.Bitmap
import io.saier.overtone.wear.data.WearCompanionRepository
import io.saier.overtone.wear.data.WearConnectionMode
import io.saier.overtone.wear.protocol.WearBrowseItem
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistOption
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearTrackItem
import io.saier.overtone.wear.protocol.WearVolumeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WearAppViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `two-stage save button quick-favorites unsaved song then opens playlist picker on second tap`() = runTest {
        val repo = FakeWearRepository()
        val vm = WearAppViewModel(repo)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.playback.isSaved)

        // 1st tap: immediately adds to Favorites
        vm.onSaveButtonClicked()
        advanceUntilIdle()
        assertEquals(1, repo.quickFavoriteCalls)
        assertTrue(vm.uiState.value.playback.isFavorite)
        assertNull(vm.uiState.value.playlistPicker)

        // 2nd tap on already-saved song: opens Playlist Picker
        vm.onSaveButtonClicked()
        advanceUntilIdle()
        val picker = vm.uiState.value.playlistPicker
        assertNotNull(picker)
        assertTrue(picker!!.selectedFavorite)
        assertEquals(setOf("pl-1"), picker.selectedPlaylistIds)

        // Toggle second playlist and commit
        vm.togglePickerPlaylist("pl-2")
        vm.commitPlaylistPicker()
        advanceUntilIdle()

        assertNull(vm.uiState.value.playlistPicker)
        assertEquals(setOf("pl-1", "pl-2"), repo.lastAppliedPlaylistIds)
        assertEquals(true, repo.lastAppliedFavorite)
    }

    @Test
    fun `clicking playlist opens collection detail and playing a track returns to vinyl start`() = runTest {
        val repo = FakeWearRepository()
        val vm = WearAppViewModel(repo)
        advanceUntilIdle()

        val playlistItem = WearBrowseItem(
            id = "pl-1",
            title = "Late Night Vibes",
            subtitle = "2 Titel",
            kind = WearBrowseKind.PLAYLIST,
            trackCount = 2,
        )
        vm.onBrowseItemClicked(playlistItem)
        advanceUntilIdle()

        val detail = vm.uiState.value.collectionDetail
        assertNotNull(detail)
        assertFalse(detail!!.isLoading)
        assertEquals(2, detail.response?.tracks?.size)

        vm.playItemAndReturnToVinyl(
            kind = WearBrowseKind.PLAYLIST,
            itemId = "pl-1",
            startTrackId = "t-2",
            shuffle = false,
        )
        advanceUntilIdle()

        assertNull(vm.uiState.value.collectionDetail)
        assertEquals("pl-1", repo.lastPlayedItemId)
        assertEquals("t-2", repo.lastPlayedStartTrackId)
    }

    @Test
    fun `catalog tab selection switches active category`() = runTest {
        val repo = FakeWearRepository()
        val vm = WearAppViewModel(repo)
        advanceUntilIdle()

        assertEquals(CatalogCategoryTab.ALBUMS, vm.uiState.value.selectedCatalogTab)
        vm.selectCatalogTab(CatalogCategoryTab.ARTISTS)
        assertEquals(CatalogCategoryTab.ARTISTS, vm.uiState.value.selectedCatalogTab)
    }

    @Test
    fun `library and catalog shuffle buttons dispatch respective shuffle kinds`() = runTest {
        val repo = FakeWearRepository()
        val vm = WearAppViewModel(repo)
        advanceUntilIdle()

        vm.playLibraryShuffle()
        advanceUntilIdle()
        assertEquals(WearBrowseKind.LIBRARY_SHUFFLE, repo.lastPlayedKind)
        assertTrue(repo.lastPlayedShuffle)

        vm.playCatalogShuffle()
        advanceUntilIdle()
        assertEquals(WearBrowseKind.CATALOG_SHUFFLE, repo.lastPlayedKind)
        assertTrue(repo.lastPlayedShuffle)
    }

    @Test
    fun `quality picker opens and applies selected stream quality`() = runTest {
        val repo = FakeWearRepository()
        val vm = WearAppViewModel(repo)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showQualityPicker)
        vm.openQualityPicker()
        assertTrue(vm.uiState.value.showQualityPicker)

        vm.selectStreamQuality(WearStreamQuality.MP3_320)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showQualityPicker)
        assertEquals(WearStreamQuality.MP3_320, repo.lastSelectedQuality)
    }

    private class FakeWearRepository : WearCompanionRepository {
        override val connectionMode = MutableStateFlow(WearConnectionMode.MOCK_JELLYFIN)
        override val playbackState = MutableStateFlow(
            WearPlaybackState(
                trackId = "t-1",
                title = "Harmonic Drift",
                artistName = "Klara Lindholm",
                albumName = "Northern Resonance",
                isPlaying = true,
                durationMs = 180_000L,
                isFavorite = false,
                inAnyPlaylist = false,
            ),
        )
        override val artworkBitmap = MutableStateFlow<Bitmap?>(null)
        override val volumeState = MutableStateFlow(WearVolumeState(current = 8, max = 15))
        override val homeSnapshot = MutableStateFlow(WearHomeSnapshot())
        override val librarySnapshot = MutableStateFlow(WearLibrarySnapshot())
        override val catalogSnapshot = MutableStateFlow(WearCatalogSnapshot())
        override val feedbackMessages = MutableSharedFlow<WearFeedbackMessage>(extraBufferCapacity = 4)

        var quickFavoriteCalls = 0
        var lastAppliedFavorite: Boolean? = null
        var lastAppliedPlaylistIds: Set<String> = emptySet()
        var lastPlayedKind: WearBrowseKind? = null
        var lastPlayedItemId: String? = null
        var lastPlayedStartTrackId: String? = null
        var lastPlayedShuffle: Boolean = false
        var lastSelectedQuality: WearStreamQuality? = null
        var lastSeekPositionMs: Long? = null

        override fun start() = Unit
        override fun stop() = Unit
        override suspend fun requestSync() = Unit
        override suspend fun togglePlayPause() {
            playbackState.value = playbackState.value.copy(isPlaying = !playbackState.value.isPlaying)
        }
        override suspend fun skipNext() = Unit
        override suspend fun skipPrevious() = Unit
        override suspend fun seekTo(positionMs: Long) {
            lastSeekPositionMs = positionMs
            playbackState.value = playbackState.value.copy(positionMs = positionMs)
        }
        override suspend fun toggleShuffle() = Unit
        override suspend fun cycleRepeat() = Unit
        override suspend fun adjustVolume(delta: Int) {
            volumeState.value = volumeState.value.copy(
                current = (volumeState.value.current + delta).coerceIn(0, volumeState.value.max),
            )
        }

        override suspend fun setStreamQuality(quality: WearStreamQuality) {
            lastSelectedQuality = quality
            playbackState.value = playbackState.value.copy(streamQuality = quality)
        }

        override suspend fun quickAddToFavorites() {
            quickFavoriteCalls++
            playbackState.value = playbackState.value.copy(isFavorite = true)
        }

        override suspend fun loadPlaylistPicker(trackId: String): WearPlaylistPickerSnapshot =
            WearPlaylistPickerSnapshot(
                requestId = "req-1",
                trackId = trackId,
                trackTitle = "Harmonic Drift",
                artistName = "Klara Lindholm",
                isFavorite = playbackState.value.isFavorite,
                playlists = listOf(
                    WearPlaylistOption("pl-1", "Late Night Vibes", null, 12, isSelected = true),
                    WearPlaylistOption("pl-2", "Vinyl Sessions", "Chill", 8, isSelected = false),
                ),
            )

        override suspend fun applySaveSelection(
            trackId: String,
            targetFavorite: Boolean,
            targetPlaylistIds: Set<String>,
        ) {
            lastAppliedFavorite = targetFavorite
            lastAppliedPlaylistIds = targetPlaylistIds
            playbackState.value = playbackState.value.copy(
                isFavorite = targetFavorite,
                inAnyPlaylist = targetPlaylistIds.isNotEmpty(),
            )
        }

        override suspend fun loadCollectionTracks(
            kind: WearBrowseKind,
            itemId: String,
            title: String,
        ): WearCollectionTracksResponse = WearCollectionTracksResponse(
            requestId = "req-col",
            kind = kind,
            itemId = itemId,
            title = title,
            subtitle = "2 Titel",
            tracks = listOf(
                WearTrackItem("t-1", "Harmonic Drift", "Klara Lindholm"),
                WearTrackItem("t-2", "Glass Horizon", "Klara Lindholm"),
            ),
        )

        override suspend fun playItem(
            kind: WearBrowseKind,
            itemId: String,
            startTrackId: String?,
            shuffle: Boolean,
        ) {
            lastPlayedKind = kind
            lastPlayedItemId = itemId
            lastPlayedStartTrackId = startTrackId
            lastPlayedShuffle = shuffle
        }
    }
}
