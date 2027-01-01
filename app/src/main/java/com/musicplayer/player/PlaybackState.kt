package com.musicplayer.player

import com.musicplayer.core.model.StreamQualitySelection
import com.musicplayer.core.model.Track

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
    ;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

/**
 * Describes where the user's queue content came from. Used by autoplay continuation to decide
 * whether similar tracks may be appended once the context has been played through.
 */
enum class QueueContextKind {
    ALBUM,
    PLAYLIST,
    ARTIST,
    SMART_MIX,
    LIBRARY,
    SINGLE,
    MANUAL,
    ;

    companion object {
        fun fromNameOrDefault(name: String?): QueueContextKind =
            entries.firstOrNull { it.name == name } ?: MANUAL
    }
}

data class PlaybackState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val manualQueueCount: Int = 0,
    val queueContextLabel: String? = null,
    val contextKind: QueueContextKind = QueueContextKind.MANUAL,
    val contextId: String? = null,
    /** Index in [queue] where the autoplay-appended tail starts, or -1 when there is none. */
    val autoplayStartIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isLocalPlayback: Boolean = false,
    val transcodedBitrateKbps: Int? = null,
    val streamQualitySelection: StreamQualitySelection = StreamQualitySelection.AUTO,
    val errorMessage: String? = null,
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    private val hasAutoplayTail: Boolean
        get() = autoplayStartIndex in queue.indices

    private val upcomingStartExclusive: Int
        get() = if (currentIndex in queue.indices) {
            (currentIndex + 1 + manualQueueCount.coerceAtLeast(0)).coerceAtMost(queue.size)
        } else {
            queue.size
        }

    val manualQueueTracks: List<Track>
        get() {
            if (currentIndex !in queue.indices || manualQueueCount <= 0) return emptyList()
            val start = (currentIndex + 1).coerceAtMost(queue.size)
            val end = (start + manualQueueCount).coerceAtMost(queue.size)
            return if (start < end) queue.subList(start, end) else emptyList()
        }

    val contextUpNextTracks: List<Track>
        get() {
            if (currentIndex !in queue.indices) return emptyList()
            val start = upcomingStartExclusive
            val end = if (hasAutoplayTail) autoplayStartIndex else queue.size
            return if (start < end) queue.subList(start, end) else emptyList()
        }

    val autoplayUpNextTracks: List<Track>
        get() {
            if (currentIndex !in queue.indices || !hasAutoplayTail) return emptyList()
            val start = maxOf(upcomingStartExclusive, autoplayStartIndex)
            return if (start < queue.size) queue.subList(start, queue.size) else emptyList()
        }
}
