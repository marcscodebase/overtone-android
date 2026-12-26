package com.musicplayer.core.search

import com.musicplayer.core.model.Album
import com.musicplayer.core.model.Artist

/**
 * Derives artist album counts from the locally stored albums so search results match
 * the artist overview instead of relying on Jellyfin's unreliable artist count fields.
 */
object ArtistAlbumCountResolver {

    fun resolve(artists: List<Artist>, albums: List<Album>): List<Artist> {
        if (artists.isEmpty()) return artists
        val albumIdsByArtist = HashMap<String, MutableSet<String>>()
        for (album in albums) {
            val artistId = album.artistId?.takeIf { it.isNotBlank() } ?: continue
            albumIdsByArtist.getOrPut(artistId) { mutableSetOf() }.add(album.id)
        }
        return artists.map { artist ->
            val count = albumIdsByArtist[artist.id]?.size ?: 0
            if (artist.albumCount == count) artist else artist.copy(albumCount = count)
        }
    }
}