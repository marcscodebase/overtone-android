package com.musicplayer.wear

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.model.Playlist
import com.musicplayer.core.model.Track
import com.musicplayer.player.PlaybackState
import com.musicplayer.player.RepeatMode
import io.saier.overtone.wear.protocol.WearRepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WearSnapshotMapperTest {

    @Test
    fun `toWearPlaybackState maps quality label and save flags accurately`() {
        val track = sampleTrack(
            id = "t1",
            title = "Harmonic Drift",
            artist = "Klara Lindholm",
            album = "Northern Resonance",
            isFavorite = false,
            codec = "flac",
            bitDepth = 24,
            sampleRate = 96000,
        )
        val state = PlaybackState(
            currentTrack = track,
            isPlaying = true,
            positionMs = 13_000L,
            durationMs = 90_000L,
            repeatMode = RepeatMode.ALL,
            shuffleEnabled = true,
        )

        val mapped = WearSnapshotMapper.toWearPlaybackState(
            state = state,
            isFavoriteOverride = true,
            inAnyPlaylist = false,
            nowEpochMs = 42_000L,
        )

        assertEquals("t1", mapped.trackId)
        assertEquals("Harmonic Drift", mapped.title)
        assertEquals("Klara Lindholm", mapped.artistName)
        assertEquals("FLAC · 24-bit/96 kHz", mapped.audioQualityLabel)
        assertTrue(mapped.isFavorite)
        assertTrue(mapped.isSaved)
        assertEquals(WearRepeatMode.ALL, mapped.repeatMode)
        assertEquals(42_000L, mapped.positionUpdatedAtEpochMs)
    }

    @Test
    fun `toWearLibrarySnapshot prioritizes recently played playlists at top`() {
        val playlists = listOf(
            Playlist(id = "pl-old", name = "Alpha Chill", trackCount = 10, isAutoSyncDownloaded = false, artworkUrl = null),
            Playlist(id = "pl-newest", name = "Zeta Vinyl", trackCount = 18, isAutoSyncDownloaded = true, artworkUrl = null),
            Playlist(id = "pl-mid", name = "Late Night Vibes", trackCount = 12, isAutoSyncDownloaded = false, artworkUrl = null),
        )
        val snapshot = WearSnapshotMapper.toWearLibrarySnapshot(
            allTracks = listOf(sampleTrack("t1", "Song", "Artist", "Album", isFavorite = true)),
            allAlbums = listOf(Album("a1", "Northern Resonance", "ar1", "Klara Lindholm", 2025, 10, true, 100L, null)),
            allArtists = listOf(Artist("ar1", "Klara Lindholm", 2, true, null)),
            playlists = playlists,
            playlistRecentTimestamps = mapOf(
                "pl-old" to 100L,
                "pl-newest" to 900L,
                "pl-mid" to 500L,
            ),
            pinnedKeys = emptyList(),
            nowEpochMs = 1_000L,
        )

        assertEquals(
            listOf("pl-newest", "pl-mid", "pl-old"),
            snapshot.recentPlaylists.map { it.id },
        )
        assertTrue(snapshot.builtInCollections.any { it.title == "Favoriten" })
    }

    @Test
    fun `toWearPlaylistPickerSnapshot pins selected playlists to top`() {
        val track = sampleTrack("t1", "Harmonic Drift", "Klara Lindholm", "Northern Resonance", isFavorite = true)
        val playlists = listOf(
            Playlist("p1", "Ambient", 10, false, null),
            Playlist("p2", "Vinyl Sessions", 8, false, null),
            Playlist("p3", "Night Drive", 14, false, null),
        )
        val picker = WearSnapshotMapper.toWearPlaylistPickerSnapshot(
            requestId = "req-1",
            track = track,
            playlists = playlists,
            selectedPlaylistIds = setOf("p2"),
        )

        assertEquals("p2", picker.playlists.first().id)
        assertTrue(picker.playlists.first().isSelected)
    }

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String,
        album: String,
        isFavorite: Boolean = false,
        codec: String? = "flac",
        bitDepth: Int? = 16,
        sampleRate: Int? = 44100,
    ) = Track(
        id = id,
        title = title,
        artistId = "ar-1",
        artistName = artist,
        albumId = "al-1",
        albumName = album,
        trackNumber = 1,
        discNumber = 1,
        durationMs = 210_000L,
        container = codec,
        codec = codec,
        bitrate = 1_411_000,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        isFavorite = isFavorite,
        playCount = 3,
        lastPlayedAt = 5_000L,
        hasLyrics = false,
        artworkUrl = null,
    )
}
