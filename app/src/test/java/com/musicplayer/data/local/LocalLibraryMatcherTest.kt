package com.musicplayer.data.local

import com.musicplayer.core.database.entity.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocalLibraryMatcherTest {

    private fun scanned(
        relativePath: String = "Music/Pink Floyd/The Dark Side of the Moon/",
        displayName: String = "Time.flac",
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        durationMs: Long = 413_000L,
    ) = ScannedMediaStoreAudio(
        id = 1L,
        contentUri = "content://media/external/audio/media/1",
        relativePath = relativePath,
        displayName = displayName,
        sizeBytes = 24_000_000L,
        durationMs = durationMs,
        title = title,
        artist = artist,
        album = album,
        dateModifiedSeconds = 1_700_000_000L,
        trackNumber = trackNumber,
        discNumber = discNumber,
    )

    private fun track(
        title: String = "Time",
        artist: String = "Pink Floyd",
        album: String = "The Dark Side of the Moon",
        durationMs: Long = 413_500L,
    ) = TrackEntity(
        id = "11111111-2222-3333-4444-555555555555",
        title = title,
        artistId = "artist-1",
        artistName = artist,
        albumId = "album-1",
        albumName = album,
        trackNumber = 4,
        discNumber = 1,
        durationMs = durationMs,
        container = "flac",
        codec = "flac",
        bitrate = 1_000_000,
        sampleRate = 44_100,
        bitDepth = 16,
        replayGainTrack = null,
        replayGainAlbum = null,
    )

    @Test
    fun parsesArtistAlbumTitleAndTrackNumberFromPathAndFileName() {
        val metadata = LocalTrackMetadataParser.from(
            scanned(displayName = "04 - Time.flac"),
        )

        assertEquals("Pink Floyd", metadata.artistName)
        assertEquals("The Dark Side of the Moon", metadata.albumName)
        assertEquals("Time", metadata.title)
        assertEquals(4, metadata.trackNumber)
    }

    @Test
    fun parsesLegacyOvertoneFolderAndMediaStoreDiscNumber() {
        val metadata = LocalTrackMetadataParser.from(
            scanned(
                relativePath = "Music/Overtone/Pink Floyd/The Dark Side of the Moon/",
                displayName = "2-04 - Time.flac",
                trackNumber = 4,
                discNumber = 2,
            ),
        )

        assertEquals("Pink Floyd", metadata.artistName)
        assertEquals("The Dark Side of the Moon", metadata.albumName)
        assertEquals("Time", metadata.title)
        assertEquals(4, metadata.trackNumber)
        assertEquals(2, metadata.discNumber)
    }

    @Test
    fun prefersMediaStoreTagsOverFileNames() {
        val metadata = LocalTrackMetadataParser.from(
            scanned(
                relativePath = "Music/Unknown Folder/Unknown Album/",
                displayName = "track01.flac",
                title = "Real Title",
                artist = "Real Artist",
                album = "Real Album",
                trackNumber = 7,
            ),
        )

        assertEquals("Real Artist", metadata.artistName)
        assertEquals("Real Album", metadata.albumName)
        assertEquals("Real Title", metadata.title)
        assertEquals(7, metadata.trackNumber)
    }

    @Test
    fun matchesExistingJellyfinTrackByLooseMetadata() {
        val file = scanned(title = "Time", artist = "Pink Floyd", album = "The Dark Side of the Moon")
        val metadata = LocalTrackMetadataParser.from(file)
        val match = LocalLibraryMatcher.findLooseMatch(
            file = file,
            metadata = metadata,
            candidates = listOf(track()),
        )

        assertNotNull(match)
    }

    @Test
    fun rejectsDifferentArtistOrLargeDurationDifference() {
        val file = scanned(title = "Time", artist = "Pink Floyd", album = "The Dark Side of the Moon")
        val metadata = LocalTrackMetadataParser.from(file)
        assertNull(
            LocalLibraryMatcher.findLooseMatch(
                file = file,
                metadata = metadata,
                candidates = listOf(track(artist = "Another Band")),
            ),
        )
        assertNull(
            LocalLibraryMatcher.findLooseMatch(
                file = file.copy(durationMs = 100_000L),
                metadata = metadata,
                candidates = listOf(track()),
            ),
        )
    }

    @Test
    fun legacyRootStillProducesTheOldFolderLayout() {
        val target = MediaStorePathBuilder.build(
            artistName = "Pink Floyd",
            albumName = "The Dark Side of the Moon",
            title = "Time",
            trackNumber = 4,
            discNumber = 1,
            extension = "flac",
            rootRelativePath = MediaStorePathBuilder.LEGACY_ROOT_RELATIVE_PATH,
        )

        assertEquals("Music/Overtone/Pink Floyd/The Dark Side of the Moon/", target.relativePath)
    }
}
