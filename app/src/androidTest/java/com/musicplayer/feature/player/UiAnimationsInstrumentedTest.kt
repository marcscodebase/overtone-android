package com.musicplayer.feature.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.musicplayer.core.designsystem.component.LocalIsPlaybackPlaying
import com.musicplayer.core.designsystem.component.SquigglyProgressSlider
import com.musicplayer.core.designsystem.component.TrackRow
import com.musicplayer.core.designsystem.theme.MusicPlayerTheme
import com.musicplayer.core.model.AudioOutputState
import com.musicplayer.core.model.LyricLine
import com.musicplayer.core.model.LyricsSource
import com.musicplayer.core.model.Track
import com.musicplayer.core.model.TrackLyrics
import com.musicplayer.player.PlaybackState
import com.musicplayer.player.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiAnimationsInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String = "Daft Punk",
        album: String = "Random Access Memories",
    ) = Track(
        id = id,
        title = title,
        artistId = "artist-1",
        artistName = artist,
        albumId = "album-1",
        albumName = album,
        trackNumber = 1,
        discNumber = 1,
        durationMs = 240_000L,
        container = "flac",
        codec = "flac",
        bitrate = 1045_000,
        sampleRate = 96_000,
        bitDepth = 24,
        isFavorite = false,
        playCount = 12,
        lastPlayedAt = null,
        hasLyrics = true,
        artworkUrl = null,
        isDownloaded = true,
    )

    @Test
    fun nowPlayingSheet_animatesSquigglySliderTransportAndBufferingA11y() {
        val track1 = sampleTrack("t1", "Instant Crush")
        val track2 = sampleTrack("t2", "Touch", album = "Random Access Memories")
        var currentTrack by mutableStateOf(track1)
        var isPlaying by mutableStateOf(true)
        var isBuffering by mutableStateOf(false)
        var positionMs by mutableLongStateOf(112_000L)
        var shuffleEnabled by mutableStateOf(false)
        var repeatMode by mutableStateOf(RepeatMode.OFF)
        var isSaved by mutableStateOf(false)

        val lyrics = TrackLyrics(
            lines = listOf(
                LyricLine(text = "I didn't want to be the one to forget", startTimeMs = 0L),
                LyricLine(text = "I thought of everything I'd never regret", startTimeMs = 90_000L),
                LyricLine(text = "A little time with you is all that I get", startTimeMs = 140_000L),
            ),
            isSynced = true,
            source = LyricsSource.JELLYFIN,
        )

        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            MusicPlayerTheme {
                NowPlayingSheet(
                    state = PlaybackState(
                        currentTrack = currentTrack,
                        queue = listOf(track1, track2),
                        currentIndex = if (currentTrack.id == track1.id) 0 else 1,
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        positionMs = positionMs,
                        durationMs = 240_000L,
                        shuffleEnabled = shuffleEnabled,
                        repeatMode = repeatMode,
                        isLocalPlayback = true,
                    ),
                    lyricsState = LyricsUiState(
                        trackId = currentTrack.id,
                        isLoading = false,
                        lyrics = lyrics,
                    ),
                    audioOutputState = AudioOutputState(),
                    hiResBluetoothDevices = emptySet(),
                    downloadRecord = null,
                    isTrackSaved = isSaved,
                    isOffline = false,
                    onDismiss = {},
                    onPlayingFromAlbumClick = {},
                    onTrackTitleOrArtistClick = {},
                    onTogglePlayPause = { isPlaying = !isPlaying },
                    onSaveOrAddToPlaylist = { isSaved = !isSaved },
                    onToggleDownload = {},
                    onSelectStreamQuality = {},
                    onSkipNext = { currentTrack = track2 },
                    onSkipPrevious = { currentTrack = track1 },
                    onSeekTo = { positionMs = it },
                    onToggleShuffle = { shuffleEnabled = !shuffleEnabled },
                    onCycleRepeatMode = { repeatMode = repeatMode.next() },
                    onOpenAudioOutput = {},
                    onOpenQueue = {},
                    onOpenLyrics = {},
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.onNodeWithText("Instant Crush").assertIsDisplayed()

        // Dragging the progress slider inside NowPlayingSheet must seek without skipping tracks
        composeRule.onNodeWithContentDescription("Playback progress").performTouchInput {
            down(centerLeft.copy(x = left + width * 0.25f))
            moveTo(centerLeft.copy(x = left + width * 0.80f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(300L)
        assertEquals("t1", currentTrack.id)
        assertTrue("Expected seek to advance positionMs, got $positionMs", positionMs > 150_000L)

        // Rapid Save -> Unsave toggle must not stall or crash
        composeRule.onNodeWithContentDescription("Save to Favorites & Playlists").performClick()
        composeRule.mainClock.advanceTimeBy(80L)
        assertTrue(isSaved)
        composeRule.onNodeWithContentDescription("Save to Favorites & Playlists").performClick()
        composeRule.mainClock.advanceTimeBy(350L)
        assertFalse(isSaved)

        // Toggle shuffle & repeat
        composeRule.onNodeWithContentDescription("Toggle shuffle").performClick()
        composeRule.onNodeWithContentDescription("Cycle repeat mode").performClick()
        composeRule.mainClock.advanceTimeBy(250L)
        assertTrue(shuffleEnabled)
        assertEquals(RepeatMode.ALL, repeatMode)

        // Buffering state must preserve Play or pause accessibility description
        isBuffering = true
        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.onNodeWithContentDescription("Play or pause").assertIsDisplayed()
        isBuffering = false
        composeRule.mainClock.advanceTimeBy(250L)

        composeRule.onNodeWithContentDescription("Play or pause").performClick()
        composeRule.mainClock.advanceTimeBy(450L)
        assertFalse(isPlaying)

        composeRule.onNodeWithContentDescription("Next track").performClick()
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.onNodeWithText("Touch").assertIsDisplayed()
    }

    @Test
    fun miniPlayerAndTrackRows_respondToTapsAndSwipes() {
        val track1 = sampleTrack("t1", "Giorgio by Moroder")
        val track2 = sampleTrack("t2", "Within")
        var currentTrack by mutableStateOf(track1)
        var isPlaying by mutableStateOf(true)
        var isSaved by mutableStateOf(false)
        var sliderValue by mutableStateOf(0.55f)

        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            MusicPlayerTheme {
                CompositionLocalProvider(LocalIsPlaybackPlaying provides isPlaying) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.padding(top = 64.dp)) {
                            TrackRow(
                                track = track1,
                                isPlaying = currentTrack.id == track1.id,
                                isTrackSaved = isSaved,
                                onClick = { currentTrack = track1 },
                                onSaveOrAddToPlaylist = { isSaved = !isSaved },
                            )
                            TrackRow(
                                track = track2,
                                isPlaying = currentTrack.id == track2.id,
                                isTrackSaved = false,
                                onClick = { currentTrack = track2 },
                            )
                            Spacer(modifier = Modifier.height(28.dp))
                            SquigglyProgressSlider(
                                value = sliderValue,
                                isPlaying = isPlaying,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { sliderValue = it },
                                formatTooltipTime = { "2:12" },
                                modifier = Modifier
                                    .padding(horizontal = 24.dp)
                                    .testTag("preview_slider"),
                            )
                            Spacer(modifier = Modifier.height(28.dp))
                            MiniPlayer(
                                state = PlaybackState(
                                    currentTrack = currentTrack,
                                    isPlaying = isPlaying,
                                    positionMs = 132_000L,
                                    durationMs = 240_000L,
                                ),
                                isTrackSaved = isSaved,
                                onExpand = {},
                                onTogglePlayPause = { isPlaying = !isPlaying },
                                onSaveOrAddToPlaylist = { isSaved = !isSaved },
                                onSkipNext = { currentTrack = track2 },
                                onSkipPrevious = { currentTrack = track1 },
                                modifier = Modifier.testTag("mini_player"),
                            )
                        }
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(600L)

        composeRule.onNodeWithTag("mini_player").performTouchInput {
            swipeLeft(startX = centerRight.x - 40f, endX = centerLeft.x + 40f)
        }
        composeRule.mainClock.advanceTimeBy(450L)
        assertEquals("t2", currentTrack.id)

        composeRule.onNodeWithContentDescription("Play or pause").performClick()
        composeRule.mainClock.advanceTimeBy(300L)
        assertFalse(isPlaying)
    }

    @Test
    fun squigglySlider_handlesDragCancelTooltipAndSemanticsSetProgress() {
        var progress by mutableStateOf(0.2f)
        var finishedCalls = 0
        var cancelCalls = 0

        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            MusicPlayerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.padding(top = 120.dp)) {
                        SquigglyProgressSlider(
                            value = progress,
                            isPlaying = true,
                            onValueChange = { progress = it },
                            onValueChangeFinished = {
                                progress = it
                                finishedCalls += 1
                            },
                            onDragCancel = { cancelCalls += 1 },
                            formatTooltipTime = { "SCRUB_TIME" },
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .testTag("squiggly_slider"),
                        )
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(350L)

        // Drag cancel must fire onDragCancel and NOT onValueChangeFinished
        composeRule.onNodeWithTag("squiggly_slider").performTouchInput {
            down(centerLeft.copy(x = left + width * 0.25f))
            moveTo(centerLeft.copy(x = left + width * 0.72f))
        }
        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.onNodeWithText("SCRUB_TIME").assertIsDisplayed()
        composeRule.onNodeWithTag("squiggly_slider").performTouchInput {
            cancel()
        }
        composeRule.mainClock.advanceTimeBy(250L)
        assertEquals(0, finishedCalls)
        assertEquals(1, cancelCalls)

        // Accessibility setProgress must commit cleanly
        composeRule.onNodeWithTag("squiggly_slider").performSemanticsAction(SemanticsActions.SetProgress) {
            it(0.65f)
        }
        composeRule.mainClock.advanceTimeBy(150L)
        assertEquals(0.65f, progress, 0.01f)
        assertEquals(1, finishedCalls)

        // Completed swipe commits finished callback
        composeRule.onNodeWithTag("squiggly_slider").performTouchInput {
            swipeLeft(startX = right - 40f, endX = left + 40f)
        }
        composeRule.mainClock.advanceTimeBy(250L)
        assertTrue("Expected progress to decrease after left swipe, got $progress", progress < 0.4f)
        assertTrue("Expected finishedCalls >= 2, got $finishedCalls", finishedCalls >= 2)
    }
}
