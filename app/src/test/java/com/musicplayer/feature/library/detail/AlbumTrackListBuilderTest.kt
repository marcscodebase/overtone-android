package com.musicplayer.feature.library.detail

import com.musicplayer.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTrackListBuilderTest {

    private fun track(
        id: String,
        title: String = id,
        trackNumber: Int? = null,
        discNumber: Int? = 1,
    ) = Track(
        id = id,
        title = title,
        artistId = "artist-1",
        artistName = "Artist",
        albumId = "album-1",
        albumName = "Album",
        trackNumber = trackNumber,
        discNumber = discNumber,
        durationMs = 200_000L,
        container = "flac",
        codec = "flac",
        bitrate = null,
        sampleRate = 44_100,
        bitDepth = 16,
        isFavorite = false,
        playCount = 0,
        lastPlayedAt = null,
        hasLyrics = false,
        artworkUrl = null,
    )

    @Test
    fun `empty album produces no items`() {
        assertTrue(AlbumTrackListBuilder.build(emptyList()).isEmpty())
    }

    @Test
    fun `single disc album has no headers and preserves order and numbers`() {
        val tracks = listOf(
            track(id = "t1", trackNumber = 1),
            track(id = "t2", trackNumber = 2),
            track(id = "t3", trackNumber = 3),
        )

        val items = AlbumTrackListBuilder.build(tracks)

        assertEquals(tracks.map { it.id }, items.map { it.key })
        assertTrue(items.all { it is AlbumTrackListItem.TrackItem })
        assertEquals(listOf(1, 2, 3), items.map { (it as AlbumTrackListItem.TrackItem).displayNumber })
        assertEquals(listOf(0, 1, 2), items.map { (it as AlbumTrackListItem.TrackItem).trackIndex })
    }

    @Test
    fun `multi disc album inserts disc headers and restarts numbering per disc`() {
        val tracks = listOf(
            track(id = "d1t1", trackNumber = 1, discNumber = 1),
            track(id = "d1t2", trackNumber = 2, discNumber = 1),
            track(id = "d2t1", trackNumber = 1, discNumber = 2),
            track(id = "d2t2", trackNumber = 2, discNumber = 2),
        )

        val items = AlbumTrackListBuilder.build(tracks)

        assertEquals(
            listOf(
                AlbumTrackListItem.DiscHeader(discNumber = 1),
                AlbumTrackListItem.TrackItem(tracks[0], trackIndex = 0, displayNumber = 1),
                AlbumTrackListItem.TrackItem(tracks[1], trackIndex = 1, displayNumber = 2),
                AlbumTrackListItem.DiscHeader(discNumber = 2),
                AlbumTrackListItem.TrackItem(tracks[2], trackIndex = 2, displayNumber = 1),
                AlbumTrackListItem.TrackItem(tracks[3], trackIndex = 3, displayNumber = 2),
            ),
            items,
        )
    }

    @Test
    fun `missing track numbers fall back to per disc positions instead of a global index`() {
        val tracks = listOf(
            track(id = "d1a", trackNumber = 1, discNumber = 1),
            track(id = "d1b", trackNumber = null, discNumber = 1),
            track(id = "d2a", trackNumber = null, discNumber = 2),
            track(id = "d2b", trackNumber = null, discNumber = 2),
        )

        val items = AlbumTrackListBuilder.build(tracks).filterIsInstance<AlbumTrackListItem.TrackItem>()

        assertEquals(listOf(1, 2, 1, 2), items.map { it.displayNumber })
        assertEquals(listOf(0, 1, 2, 3), items.map { it.trackIndex })
    }

    @Test
    fun `null and zero disc numbers are grouped with disc one`() {
        val tracks = listOf(
            track(id = "a", trackNumber = 1, discNumber = null),
            track(id = "b", trackNumber = 2, discNumber = 0),
            track(id = "c", trackNumber = 1, discNumber = 2),
        )

        val items = AlbumTrackListBuilder.build(tracks)

        assertEquals(
            listOf(
                AlbumTrackListItem.DiscHeader(discNumber = 1),
                AlbumTrackListItem.TrackItem(tracks[0], trackIndex = 0, displayNumber = 1),
                AlbumTrackListItem.TrackItem(tracks[1], trackIndex = 1, displayNumber = 2),
                AlbumTrackListItem.DiscHeader(discNumber = 2),
                AlbumTrackListItem.TrackItem(tracks[2], trackIndex = 2, displayNumber = 1),
            ),
            items,
        )
    }

    @Test
    fun `album containing only one disc number gets no header`() {
        val tracks = listOf(
            track(id = "a", trackNumber = 1, discNumber = 2),
            track(id = "b", trackNumber = 2, discNumber = 2),
        )

        val items = AlbumTrackListBuilder.build(tracks)

        assertTrue(items.all { it is AlbumTrackListItem.TrackItem })
        assertEquals(listOf(1, 2), items.map { (it as AlbumTrackListItem.TrackItem).displayNumber })
    }
}
