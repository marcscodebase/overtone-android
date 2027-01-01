package com.musicplayer.player.queue

import com.musicplayer.core.model.Track
import com.musicplayer.player.QueueContextKind
import com.musicplayer.player.RepeatMode
import kotlin.random.Random

/**
 * Pure decision and filtering logic for autoplay continuation ("keep playing similar tracks when
 * the queue runs out"). Kept free of Android and player dependencies so it is JVM-testable.
 */
object AutoplayContinuationPolicy {
    const val REFILL_THRESHOLD = 3
    const val BATCH_SIZE = 18

    /**
     * Autoplay is only allowed when the setting is on, autoplay was not explicitly dismissed for
     * the current queue, repeat is OFF, and the context is not a single track.
     */
    fun canAutoplay(
        autoplayEnabled: Boolean,
        repeatMode: RepeatMode,
        contextKind: QueueContextKind,
        dismissed: Boolean = false,
    ): Boolean =
        autoplayEnabled &&
            !dismissed &&
            repeatMode == RepeatMode.OFF &&
            contextKind != QueueContextKind.SINGLE

    fun shouldRefillAutoplay(
        autoplayEnabled: Boolean,
        repeatMode: RepeatMode,
        contextKind: QueueContextKind,
        remainingTracks: Int,
        threshold: Int = REFILL_THRESHOLD,
        dismissed: Boolean = false,
    ): Boolean =
        canAutoplay(autoplayEnabled, repeatMode, contextKind, dismissed) &&
            remainingTracks <= threshold

    /**
     * Deduplicates candidates, removes excluded ids (current context, existing autoplay, manual
     * queue, recently played), drops non-local tracks when offline, and caps to [limit].
     */
    fun sanitizeCandidates(
        candidates: List<Track>,
        excludeIds: Set<String>,
        limit: Int,
        downloadedOnly: Boolean = false,
    ): List<Track> {
        if (limit <= 0 || candidates.isEmpty()) return emptyList()
        val seen = HashSet<String>(excludeIds.size + candidates.size)
        seen.addAll(excludeIds)
        val accepted = ArrayList<Track>(minOf(limit, candidates.size))
        for (track in candidates) {
            if (!seen.add(track.id)) continue
            if (downloadedOnly && !track.isLocalPlayable()) continue
            accepted += track
            if (accepted.size >= limit) break
        }
        return accepted
    }

    fun shuffleCandidates(
        tracks: List<Track>,
        random: Random = Random.Default,
    ): List<Track> = if (tracks.size <= 1) tracks else tracks.shuffled(random)

    private fun Track.isLocalPlayable(): Boolean =
        isDownloaded || isLocalOnly || !localUri.isNullOrBlank()
}
