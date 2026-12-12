package io.saier.overtone.wear.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearProtocolModelsTest {

    @Test
    fun `interpolatedPositionMs advances only while playing and clamps to duration`() {
        val state = WearPlaybackState(
            trackId = "track-1",
            title = "Harmonic Drift",
            artistName = "Klara Lindholm",
            isPlaying = true,
            isBuffering = false,
            positionMs = 15_000L,
            durationMs = 90_000L,
            positionUpdatedAtEpochMs = 1_000_000L,
        )

        assertEquals(25_000L, state.interpolatedPositionMs(1_010_000L))
        assertEquals(90_000L, state.interpolatedPositionMs(2_000_000L))
        assertEquals(25_000f / 90_000f, state.progressFraction(1_010_000L), 0.0001f)
    }

    @Test
    fun `interpolatedPositionMs freezes when paused or buffering`() {
        val paused = WearPlaybackState(
            trackId = "track-1",
            isPlaying = false,
            positionMs = 30_000L,
            durationMs = 90_000L,
            positionUpdatedAtEpochMs = 1_000_000L,
        )
        assertEquals(30_000L, paused.interpolatedPositionMs(1_050_000L))

        val buffering = paused.copy(isPlaying = true, isBuffering = true)
        assertEquals(30_000L, buffering.interpolatedPositionMs(1_050_000L))
    }

    @Test
    fun `isSaved reflects either favorite or playlist membership`() {
        val unsaved = WearPlaybackState(trackId = "t1", isFavorite = false, inAnyPlaylist = false)
        assertFalse(unsaved.isSaved)

        assertTrue(unsaved.copy(isFavorite = true).isSaved)
        assertTrue(unsaved.copy(inAnyPlaylist = true).isSaved)
    }

    @Test
    fun `protocol json round-trips playback state and browse snapshots`() {
        val playback = WearPlaybackState(
            trackId = "track-42",
            title = "Northern Resonance",
            artistName = "Klara Lindholm",
            albumName = "Northern Resonance",
            isPlaying = true,
            positionMs = 12_345L,
            durationMs = 180_000L,
            positionUpdatedAtEpochMs = 5_000L,
            isFavorite = true,
            inAnyPlaylist = true,
            repeatMode = WearRepeatMode.ALL,
            artworkKey = "album-7",
        )
        val encoded = WearProtocolJson.encodeToBytes(playback)
        val decoded = WearProtocolJson.decodeBytesOrNull<WearPlaybackState>(encoded)
        assertNotNull(decoded)
        assertEquals(playback, decoded)

        val library = WearLibrarySnapshot(
            recentPlaylists = listOf(
                WearBrowseItem(
                    id = "pl-1",
                    title = "Late Night Vibes",
                    subtitle = "14 Songs",
                    kind = WearBrowseKind.PLAYLIST,
                    trackCount = 14,
                ),
            ),
            updatedAtEpochMs = 999L,
        )
        val libDecoded = WearProtocolJson.decodeOrNull<WearLibrarySnapshot>(
            WearProtocolJson.encode(library),
        )
        assertEquals(library, libDecoded)
    }
}
