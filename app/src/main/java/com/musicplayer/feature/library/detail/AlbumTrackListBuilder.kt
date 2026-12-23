package com.musicplayer.feature.library.detail

import com.musicplayer.core.model.Track

sealed interface AlbumTrackListItem {
    val key: String

    data class DiscHeader(
        val discNumber: Int,
    ) : AlbumTrackListItem {
        override val key: String get() = "disc_header_$discNumber"
    }

    data class TrackItem(
        val track: Track,
        val trackIndex: Int,
        val displayNumber: Int,
    ) : AlbumTrackListItem {
        override val key: String get() = track.id
    }
}

/**
 * Flattens an album's ordered track list into LazyColumn items. Multi-disc albums get a disc
 * header before each disc's track group; single-disc albums render exactly as before. Track
 * numbers without metadata fall back to the position within their disc so numbering restarts
 * on every disc.
 */
object AlbumTrackListBuilder {

    fun build(tracks: List<Track>): List<AlbumTrackListItem> {
        if (tracks.isEmpty()) return emptyList()

        val discNumbers = tracks.map { it.effectiveDiscNumber() }
        val showDiscHeaders = discNumbers.distinct().size > 1
        val items = ArrayList<AlbumTrackListItem>(tracks.size + discNumbers.distinct().size)

        var currentDisc: Int? = null
        var positionInDisc = 0
        tracks.forEachIndexed { index, track ->
            val discNumber = discNumbers[index]
            if (discNumber != currentDisc) {
                if (showDiscHeaders) {
                    items += AlbumTrackListItem.DiscHeader(discNumber = discNumber)
                }
                currentDisc = discNumber
                positionInDisc = 0
            }
            positionInDisc += 1
            items += AlbumTrackListItem.TrackItem(
                track = track,
                trackIndex = index,
                displayNumber = track.trackNumber ?: positionInDisc,
            )
        }
        return items
    }

    private fun Track.effectiveDiscNumber(): Int = discNumber?.takeIf { it > 0 } ?: 1
}
