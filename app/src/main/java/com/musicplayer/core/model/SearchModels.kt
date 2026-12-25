package com.musicplayer.core.model

enum class SearchFilterScope {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
    LYRICS,
    DOWNLOADED,
}

enum class SearchMatchField {
    TITLE,
    ARTIST,
    ALBUM,
    GENRE,
    YEAR,
    FOLDER,
    LYRICS,
}

sealed interface SearchTopResult {
    data class TrackResult(val track: Track) : SearchTopResult
    data class AlbumResult(val album: Album) : SearchTopResult
    data class ArtistResult(val artist: Artist) : SearchTopResult
    data class PlaylistResult(val playlist: Playlist) : SearchTopResult
}

data class LyricSearchMatch(
    val track: Track,
    val snippet: String,
    val score: Double,
)

data class SearchMatchInfo(
    val matchedFields: Set<SearchMatchField>,
    val lyricSnippet: String? = null,
    val score: Double = 0.0,
)

data class LyricsIndexProgress(
    val indexedCount: Int = 0,
    val eligibleCount: Int = 0,
    val isRunning: Boolean = false,
    val isPausedForNetwork: Boolean = false,
    val lastError: String? = null,
)
