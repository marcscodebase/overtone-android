package com.musicplayer.data.remote

import com.musicplayer.core.database.entity.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinArtworkUrlBuilderTest {

    private fun createBuilder(): JellyfinArtworkUrlBuilder =
        JellyfinArtworkUrlBuilder { "https://music.example.com" }

    @Test
    fun tracksWithoutOwnArtworkShareCanonicalAlbumUrl() {
        val builder = createBuilder()
        val albumId = "album-123"
        val albumTag = "album-tag-abc"

        val albumUrl = builder.buildItemImageUrl(albumId, albumTag)
        val track1Url = builder.buildTrackArtworkUrl(
            trackId = "track-1",
            albumId = albumId,
            imageTag = albumTag,
            albumImageTag = albumTag,
            hasOwnPrimaryImage = false,
        )
        val track2Url = builder.buildTrackArtworkUrl(
            trackId = "track-2",
            albumId = albumId,
            imageTag = null,
            albumImageTag = albumTag,
            hasOwnPrimaryImage = false,
        )

        assertEquals(albumUrl, track1Url)
        assertEquals(albumUrl, track2Url)
        assertEquals(
            "https://music.example.com/Items/album-123/Images/Primary?maxWidth=512&quality=85&tag=album-tag-abc",
            albumUrl,
        )
    }

    @Test
    fun trackWithOwnDistinctArtworkUsesTrackId() {
        val builder = createBuilder()
        val entity = TrackEntity(
            id = "track-99",
            title = "Single",
            artistId = "artist-1",
            artistName = "Artist",
            albumId = "album-123",
            albumName = "Album",
            trackNumber = 1,
            discNumber = 1,
            durationMs = 200_000L,
            container = "flac",
            codec = "flac",
            bitrate = 1_000_000,
            sampleRate = 44_100,
            bitDepth = 16,
            replayGainTrack = null,
            replayGainAlbum = null,
            primaryImageTag = "track-own-tag",
            albumPrimaryImageTag = "album-tag",
            hasOwnPrimaryImage = true,
        )

        assertEquals(
            "https://music.example.com/Items/track-99/Images/Primary?maxWidth=512&quality=85&tag=track-own-tag",
            builder.buildTrackArtworkUrl(entity),
        )
    }

    @Test
    fun sizeTiersShareSingleCanonicalWidth() {
        assertEquals(JellyfinArtworkUrlBuilder.CANONICAL_MAX_WIDTH, JellyfinArtworkUrlBuilder.THUMBNAIL_MAX_WIDTH)
        assertEquals(JellyfinArtworkUrlBuilder.CANONICAL_MAX_WIDTH, JellyfinArtworkUrlBuilder.CARD_MAX_WIDTH)
        assertEquals(JellyfinArtworkUrlBuilder.CANONICAL_MAX_WIDTH, JellyfinArtworkUrlBuilder.LARGE_MAX_WIDTH)
    }
}
