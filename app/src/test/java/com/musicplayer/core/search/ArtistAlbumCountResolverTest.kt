package com.musicplayer.core.search

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist
import com.musicplayer.core.search.ArtistAlbumCountResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistAlbumCountResolverTest {

    @Test
    fun `derives album counts from local albums instead of stored artist count`() {
        val daftPunk = artist(id = "artist-1", name = "Daft Punk", albumCount = 0)
        val aurora = artist(id = "artist-2", name = "Aurora", albumCount = 0)
        val albums = listOf(
            album(id = "album-1", artistId = "artist-1", title = "Discovery"),
            album(id = "album-2", artistId = "artist-1", title = "Homework"),
            album(id = "album-3", artistId = "artist-2", title = "All My Demons"),
        )

        val resolved = ArtistAlbumCountResolver.resolve(
            artists = listOf(daftPunk, aurora),
            albums = albums,
        )

        assertEquals(2, resolved[0].albumCount)
        assertEquals(1, resolved[1].albumCount)
    }

    @Test
    fun `ignores missing artist ids and counts each album once`() {
        val artist = artist(id = "artist-1", name = "Artist", albumCount = 5)
        val albums = listOf(
            album(id = "album-1", artistId = "artist-1", title = "One"),
            album(id = "album-1", artistId = "artist-1", title = "One"),
            album(id = "album-2", artistId = null, title = "No Artist"),
            album(id = "album-3", artistId = "   ", title = "Blank Artist"),
        )

        val resolved = ArtistAlbumCountResolver.resolve(listOf(artist), albums)

        assertEquals(1, resolved.single().albumCount)
    }

    @Test
    fun `sets zero for artists without local albums and preserves metadata`() {
        val artist = Artist(
            id = "artist-1",
            name = "Artist",
            albumCount = 7,
            isFavorite = true,
            artworkUrl = "https://example.test/artist.jpg",
            isLocalOnly = true,
        )

        val resolved = ArtistAlbumCountResolver.resolve(listOf(artist), emptyList()).single()

        assertEquals(0, resolved.albumCount)
        assertEquals(artist.id, resolved.id)
        assertEquals(artist.name, resolved.name)
        assertTrue(resolved.isFavorite)
        assertEquals(artist.artworkUrl, resolved.artworkUrl)
        assertTrue(resolved.isLocalOnly)
        assertFalse(resolved == artist)
    }

    private fun artist(id: String, name: String, albumCount: Int): Artist = Artist(
        id = id,
        name = name,
        albumCount = albumCount,
        isFavorite = false,
        artworkUrl = null,
    )

    private fun album(id: String, artistId: String?, title: String): Album = Album(
        id = id,
        title = title,
        artistId = artistId,
        artistName = "Artist",
        year = null,
        trackCount = 10,
        isFavorite = false,
        dateAdded = 0L,
        artworkUrl = null,
    )
}