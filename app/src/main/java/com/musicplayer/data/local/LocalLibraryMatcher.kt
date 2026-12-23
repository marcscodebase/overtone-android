package com.musicplayer.data.local

import com.musicplayer.core.database.entity.TrackEntity
import java.util.Locale
import kotlin.math.abs

/**
 * Metadata extracted from a MediaStore audio row. Embedded tags are intentionally not parsed for
 * the whole Music/ tree (that would be far too expensive); MediaStore already indexes title,
 * artist, album, duration, and track number for us.
 */
data class LocalTrackMetadata(
    val title: String,
    val artistName: String,
    val albumName: String,
    val trackNumber: Int?,
    val discNumber: Int?,
    val extension: String,
)

object LocalTrackMetadataParser {

    private val DISC_TRACK_PREFIX =
        Regex("^([0-9]{1,2})-([0-9]{1,3})\\s*[-._)]\\s*(.+)$")
    private val TRACK_PREFIX =
        Regex("^([0-9]{1,3})\\s*[-._)]\\s*(.+)$")

    fun from(file: ScannedMediaStoreAudio): LocalTrackMetadata {
        val stem = file.displayName.substringBeforeLast('.', file.displayName).trim()
        val parsedFileName = parseFileName(stem)
        val segments = pathSegments(file.relativePath)

        val pathArtist = when {
            segments.size >= 2 -> segments[segments.size - 2]
            segments.size == 1 -> segments[0]
            else -> null
        }
        val pathAlbum = when {
            segments.size >= 2 -> segments[segments.size - 1]
            else -> null
        }

        val artistName = cleanTag(file.artist) ?: cleanSegment(pathArtist) ?: "Unknown Artist"
        val albumName = cleanTag(file.album) ?: cleanSegment(pathAlbum) ?: "Unknown Album"
        val mediaTitle = cleanTag(file.title)
        // Some scanners store the raw display name in TITLE for untagged files.
        val titleLooksLikeFileName = mediaTitle != null &&
            (mediaTitle.equals(stem, ignoreCase = true) ||
                mediaTitle.equals(file.displayName, ignoreCase = true) ||
                mediaTitle.equals(parsedFileName.title, ignoreCase = true))
        val title = when {
            titleLooksLikeFileName -> parsedFileName.title ?: mediaTitle
            mediaTitle != null -> mediaTitle
            else -> parsedFileName.title ?: stem.ifBlank { "Untitled" }
        }
        val trackNumber = file.trackNumber?.takeIf { it > 0 }
            ?: parsedFileName.trackNumber
        val discNumber = file.discNumber ?: parsedFileName.discNumber

        return LocalTrackMetadata(
            title = title,
            artistName = artistName,
            albumName = albumName,
            trackNumber = trackNumber,
            discNumber = discNumber,
            extension = file.extension.ifEmpty { "flac" },
        )
    }

    private fun pathSegments(relativePath: String): List<String> {
        val all = relativePath.trimEnd('/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val withoutRoot = when {
            all.firstOrNull()?.equals("Music", ignoreCase = true) == true -> all.drop(1)
            else -> all
        }
        return when {
            withoutRoot.firstOrNull()?.equals("Overtone", ignoreCase = true) == true ->
                withoutRoot.drop(1)
            else -> withoutRoot
        }
    }

    private fun parseFileName(stem: String): ParsedFileName {
        DISC_TRACK_PREFIX.matchEntire(stem)?.let { match ->
            val disc = match.groupValues[1].toIntOrNull()
            val track = match.groupValues[2].toIntOrNull()
            val title = match.groupValues[3].trim().ifEmpty { null }
            if (title != null) return ParsedFileName(title, track, disc)
        }
        TRACK_PREFIX.matchEntire(stem)?.let { match ->
            return ParsedFileName(
                title = match.groupValues[2].trim().ifEmpty { null },
                trackNumber = match.groupValues[1].toIntOrNull(),
                discNumber = null,
            )
        }
        return ParsedFileName(stem.trim().ifEmpty { null }, null, null)
    }

    private fun cleanTag(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.equals("<unknown>", ignoreCase = true)) return null
        if (value.equals("unknown", ignoreCase = true)) return null
        return value
    }

    private fun cleanSegment(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }

    private data class ParsedFileName(
        val title: String?,
        val trackNumber: Int?,
        val discNumber: Int?,
    )
}

object LocalLibraryMatcher {

    private const val DURATION_TOLERANCE_MS = 5_000L
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(value: String?): String = value
        .orEmpty()
        .lowercase(Locale.US)
        .replace(NON_WORD, " ")
        .trim()

    fun findLooseMatch(
        file: ScannedMediaStoreAudio,
        metadata: LocalTrackMetadata,
        candidates: List<TrackEntity>,
    ): TrackEntity? {
        if (candidates.isEmpty()) return null
        val normalizedArtist = normalize(metadata.artistName)
        val normalizedAlbum = normalize(metadata.albumName)

        return candidates
            .asSequence()
            .filter { track ->
                !normalizedAlbum.isBlank() &&
                    !normalizedArtist.isBlank() &&
                    (normalize(track.albumName) == normalizedAlbum ||
                        normalize(track.albumName).isBlank())
            }
            .filter { track ->
                val trackArtist = normalize(track.artistName)
                trackArtist == normalizedArtist ||
                    (trackArtist.isNotBlank() &&
                        (trackArtist.contains(normalizedArtist) ||
                            normalizedArtist.contains(trackArtist)))
            }
            .filter { track ->
                track.durationMs <= 0L ||
                    file.durationMs <= 0L ||
                    abs(track.durationMs - file.durationMs) <= DURATION_TOLERANCE_MS
            }
            .minByOrNull { track ->
                if (track.durationMs > 0L && file.durationMs > 0L) {
                    abs(track.durationMs - file.durationMs)
                } else {
                    Long.MAX_VALUE
                }
            }
    }
}
