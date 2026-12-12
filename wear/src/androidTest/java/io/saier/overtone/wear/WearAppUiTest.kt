package io.saier.overtone.wear

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import io.saier.overtone.wear.ui.OvertoneWearApp
import io.saier.overtone.wear.ui.WearAppViewModel
import io.saier.overtone.wear.ui.theme.OvertoneWearTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearAppUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun full2DNavigationAndTwoStageSaveFlowWorksWithoutBugs() {
        val fakeRepo = InstrumentedFakeWearRepository()
        val viewModel = WearAppViewModel(fakeRepo)

        // Control Compose frame clock explicitly so the continuous vinyl rotation animation
        // and marquee text never stall Compose's default waitForIdle().
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            OvertoneWearTheme {
                OvertoneWearApp(viewModel = viewModel)
            }
        }
        composeRule.mainClock.advanceTimeBy(400)

        // 1. Starts on Retro Vinyl Startscreen; direct tap pauses playback (tonearm parks) & second tap resumes!
        composeRule.onNodeWithTag("vinyl_start_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("vinyl_start_screen").performClick()
        composeRule.mainClock.advanceTimeBy(550)
        assertEquals(1, fakeRepo.playPauseCalls)
        assertEquals(false, fakeRepo.playbackState.value.isPlaying)

        composeRule.onNodeWithTag("vinyl_start_screen").performClick()
        composeRule.mainClock.advanceTimeBy(550)
        assertEquals(2, fakeRepo.playPauseCalls)
        assertEquals(true, fakeRepo.playbackState.value.isPlaying)

        // 2. Swipe up (navigate downward) to View 2: Player Controls
        composeRule.onNodeWithTag("vinyl_start_screen").performTouchInput { swipeUp() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("player_controls_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(200)
        assertEquals(3, fakeRepo.playPauseCalls)

        // Tap quality badge -> opens Quality Picker -> select 320 kbps
        composeRule.onNodeWithTag("player_quality_badge").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("quality_picker_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("quality_option_mp3_320").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        assertEquals(WearStreamQuality.MP3_320, fakeRepo.selectedQuality)

        // 2-stage Save Button: 1st tap adds to Favorites, 2nd tap opens Playlist Picker
        composeRule.onNodeWithTag("player_save_button").performClick()
        composeRule.mainClock.advanceTimeBy(250)
        assertTrue(fakeRepo.playbackState.value.isFavorite)

        composeRule.onNodeWithTag("player_save_button").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("playlist_picker_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_picker_list").performTouchInput { swipeUp() }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("picker_playlist_pl-2").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeBy(150)
        composeRule.onNodeWithTag("picker_save_button").performClick()
        composeRule.mainClock.advanceTimeBy(400)
        assertEquals(setOf("pl-1", "pl-2"), fakeRepo.appliedPlaylists)

        // 3. Swipe up (navigate downward) to View 3: Browse Hub (starts on Center = Library!)
        composeRule.onNodeWithTag("player_controls_screen").performTouchInput { swipeUp() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("browse_hub_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("library_browse_page").assertIsDisplayed()
        composeRule.onNodeWithTag("library_shuffle_button").assertIsDisplayed()
        composeRule.onNodeWithText("Late Night Vibes").assertIsDisplayed()

        // Swipe right -> Left page: Startseite (Home — pure Discovery, no Jump Back In)
        composeRule.onNodeWithTag("browse_hub_screen").performTouchInput { swipeRight() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("home_browse_page").assertIsDisplayed()
        composeRule.onNodeWithText("Evening Daylist").assertIsDisplayed()

        // Swipe left twice -> Center (Library) -> Right page: Katalog (with Shuffle at top)
        composeRule.onNodeWithTag("browse_hub_screen").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("browse_hub_screen").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("catalog_browse_page").assertIsDisplayed()
        composeRule.onNodeWithTag("catalog_shuffle_button").assertIsDisplayed()
    }

    private class InstrumentedFakeWearRepository : WearCompanionRepository {
        override val connectionMode = MutableStateFlow(WearConnectionMode.MOCK_JELLYFIN)
        override val playbackState = MutableStateFlow(
            WearPlaybackState(
                trackId = "tr-1",
                title = "Harmonic Drift",
                artistName = "Klara Lindholm",
                albumName = "Northern Resonance",
                isPlaying = true,
                positionMs = 20_000L,
                durationMs = 198_000L,
                positionUpdatedAtEpochMs = System.currentTimeMillis(),
                isFavorite = false,
                inAnyPlaylist = false,
                audioQualityLabel = "FLAC · 24-bit/96 kHz",
            ),
        )
        override val artworkBitmap = MutableStateFlow<android.graphics.Bitmap?>(null)
        override val volumeState = MutableStateFlow(WearVolumeState(10, 15))
        override val homeSnapshot = MutableStateFlow(
            WearHomeSnapshot(
                quickAccess = listOf(
                    WearBrowseItem("al-1", "Northern Resonance", "Klara Lindholm", WearBrowseKind.ALBUM),
                ),
                mixes = listOf(
                    WearBrowseItem("daylist", "Evening Daylist", "Ambient", WearBrowseKind.DAYLIST),
                ),
            ),
        )
        override val librarySnapshot = MutableStateFlow(
            WearLibrarySnapshot(
                recentPlaylists = listOf(
                    WearBrowseItem("pl-1", "Late Night Vibes", "5 Titel", WearBrowseKind.PLAYLIST, trackCount = 5),
                ),
                builtInCollections = listOf(
                    WearBrowseItem("favorites", "Favoriten", "6 Titel", WearBrowseKind.FAVORITES, trackCount = 6),
                ),
            ),
        )
        override val catalogSnapshot = MutableStateFlow(
            WearCatalogSnapshot(
                albums = listOf(
                    WearBrowseItem("al-1", "Northern Resonance", "Klara Lindholm", WearBrowseKind.ALBUM),
                ),
                artists = listOf(
                    WearBrowseItem("ar-1", "Klara Lindholm", "2 Alben", WearBrowseKind.ARTIST),
                ),
            ),
        )
        override val feedbackMessages = MutableSharedFlow<WearFeedbackMessage>(extraBufferCapacity = 4)

        var playPauseCalls = 0
        var nextCalls = 0
        var lastSeekPositionMs: Long? = null
        var appliedPlaylists: Set<String> = emptySet()
        var selectedQuality: WearStreamQuality = WearStreamQuality.AUTO

        override fun start() = Unit
        override fun stop() = Unit
        override suspend fun requestSync() = Unit
        override suspend fun togglePlayPause() {
            playPauseCalls++
            playbackState.value = playbackState.value.copy(isPlaying = !playbackState.value.isPlaying)
        }
        override suspend fun skipNext() { nextCalls++ }
        override suspend fun skipPrevious() = Unit
        override suspend fun seekTo(positionMs: Long) {
            lastSeekPositionMs = positionMs
            playbackState.value = playbackState.value.copy(
                positionMs = positionMs,
                positionUpdatedAtEpochMs = System.currentTimeMillis(),
            )
        }
        override suspend fun toggleShuffle() = Unit
        override suspend fun cycleRepeat() = Unit
        override suspend fun adjustVolume(delta: Int) = Unit
        override suspend fun setStreamQuality(quality: WearStreamQuality) {
            selectedQuality = quality
            playbackState.value = playbackState.value.copy(
                streamQuality = quality,
                audioQualityLabel = if (quality == WearStreamQuality.MP3_320) "MP3 · 320 kbps" else "FLAC · 24-bit/96 kHz",
            )
        }
        override suspend fun quickAddToFavorites() {
            playbackState.value = playbackState.value.copy(isFavorite = true)
        }

        override suspend fun loadPlaylistPicker(trackId: String) = WearPlaylistPickerSnapshot(
            requestId = "r1",
            trackId = trackId,
            trackTitle = "Harmonic Drift",
            artistName = "Klara Lindholm",
            isFavorite = playbackState.value.isFavorite,
            playlists = listOf(
                WearPlaylistOption("pl-1", "Late Night Vibes", null, 5, isSelected = true),
                WearPlaylistOption("pl-2", "Vinyl Sessions", "Chill", 5, isSelected = false),
            ),
        )

        override suspend fun applySaveSelection(
            trackId: String,
            targetFavorite: Boolean,
            targetPlaylistIds: Set<String>,
        ) {
            appliedPlaylists = targetPlaylistIds
            playbackState.value = playbackState.value.copy(
                isFavorite = targetFavorite,
                inAnyPlaylist = targetPlaylistIds.isNotEmpty(),
            )
        }

        override suspend fun loadCollectionTracks(
            kind: WearBrowseKind,
            itemId: String,
            title: String,
        ) = WearCollectionTracksResponse(
            requestId = "c1",
            kind = kind,
            itemId = itemId,
            title = title,
            tracks = listOf(WearTrackItem("tr-1", "Harmonic Drift", "Klara Lindholm")),
        )

        override suspend fun playItem(
            kind: WearBrowseKind,
            itemId: String,
            startTrackId: String?,
            shuffle: Boolean,
        ) = Unit
    }
}
