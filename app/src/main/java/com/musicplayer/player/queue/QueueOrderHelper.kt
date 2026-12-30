package com.musicplayer.player.queue

import com.musicplayer.core.model.Track
import kotlin.random.Random

data class QueueMutationResult(
    val queue: List<Track>,
    val currentIndex: Int,
    val manualQueueCount: Int = 0,
    val autoplayStartIndex: Int = -1,
)

/**
 * Pure Spotify-style queue ordering operations shared between UI, controller state, and tests.
 *
 * Queue layout:
 * - `0 until currentIndex`: history
 * - `currentIndex`: Now Playing
 * - `(currentIndex + 1)..(currentIndex + manualQueueCount)`: "Next in Queue" (manual priority)
 * - manual end until autoplayStartIndex (or queue end): "Next from <context>"
 * - `autoplayStartIndex until queue.size`: "Autoplay" (continuation tail, never shuffled with context)
 */
object QueueOrderHelper {

    fun insertNext(
        queue: List<Track>,
        currentIndex: Int,
        track: Track,
        manualQueueCount: Int = 0,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return QueueMutationResult(queue = listOf(track), currentIndex = 0, manualQueueCount = 0)
        }
        val insertIndex = (currentIndex + 1).coerceAtMost(queue.size)
        val updated = queue.toMutableList().apply { add(insertIndex, track) }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val shiftedAutoplay = if (safeAutoplay >= insertIndex) safeAutoplay + 1 else safeAutoplay
        return QueueMutationResult(
            queue = updated,
            currentIndex = currentIndex,
            manualQueueCount = clampedManual + 1,
            autoplayStartIndex = normalizeAutoplayStart(shiftedAutoplay, updated.size),
        )
    }

    /**
     * Spotify-style "Add to Queue": appends tracks to the end of the manual "Next in Queue"
     * section (immediately before "Next from <context>").
     */
    fun enqueueManual(
        queue: List<Track>,
        currentIndex: Int,
        manualQueueCount: Int,
        tracks: List<Track>,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (tracks.isEmpty()) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = safeAutoplay,
            )
        }
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return QueueMutationResult(queue = tracks, currentIndex = 0, manualQueueCount = 0)
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val insertIndex = (currentIndex + 1 + clampedManual).coerceAtMost(queue.size)
        val updated = queue.toMutableList().apply { addAll(insertIndex, tracks) }
        val shiftedAutoplay = if (safeAutoplay >= insertIndex) safeAutoplay + tracks.size else safeAutoplay
        return QueueMutationResult(
            queue = updated,
            currentIndex = currentIndex,
            manualQueueCount = clampedManual + tracks.size,
            autoplayStartIndex = normalizeAutoplayStart(shiftedAutoplay, updated.size),
        )
    }

    fun append(
        queue: List<Track>,
        currentIndex: Int,
        tracks: List<Track>,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (tracks.isEmpty()) return QueueMutationResult(queue, currentIndex, autoplayStartIndex = safeAutoplay)
        if (queue.isEmpty()) {
            return QueueMutationResult(queue = tracks, currentIndex = 0)
        }
        return QueueMutationResult(
            queue = queue + tracks,
            currentIndex = currentIndex.coerceIn(0, (queue.size + tracks.size - 1)),
            autoplayStartIndex = safeAutoplay,
        )
    }

    fun removeAt(
        queue: List<Track>,
        currentIndex: Int,
        removeIndex: Int,
        manualQueueCount: Int = 0,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (removeIndex !in queue.indices) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = safeAutoplay,
            )
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val wasInManual = removeIndex in (currentIndex + 1)..(currentIndex + clampedManual)
        val updated = queue.toMutableList().apply { removeAt(removeIndex) }
        if (updated.isEmpty()) {
            return QueueMutationResult(queue = emptyList(), currentIndex = -1, manualQueueCount = 0)
        }
        val newCurrent = when {
            removeIndex < currentIndex -> currentIndex - 1
            removeIndex == currentIndex -> currentIndex.coerceAtMost(updated.lastIndex)
            else -> currentIndex
        }
        val newManual = when {
            wasInManual -> (clampedManual - 1).coerceAtLeast(0)
            removeIndex == currentIndex -> (clampedManual - 1).coerceAtLeast(0)
            else -> clampedManual
        }
        val newAutoplay = if (safeAutoplay >= 0 && removeIndex < safeAutoplay) {
            safeAutoplay - 1
        } else {
            safeAutoplay
        }
        return QueueMutationResult(
            queue = updated,
            currentIndex = newCurrent,
            manualQueueCount = clampManualCount(newManual, newCurrent, updated.size),
            autoplayStartIndex = normalizeAutoplayStart(newAutoplay, updated.size),
        )
    }

    fun move(
        queue: List<Track>,
        currentIndex: Int,
        fromIndex: Int,
        toIndex: Int,
        manualQueueCount: Int = 0,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = safeAutoplay,
            )
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val manualStart = currentIndex + 1
        val manualEndInclusive = currentIndex + clampedManual
        val fromInManual = clampedManual > 0 && fromIndex in manualStart..manualEndInclusive

        val updated = queue.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)

        val newCurrent = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }

        val newManual = if (fromIndex > currentIndex && toIndex > currentIndex) {
            when {
                // Moved from manual section into context section
                fromInManual && toIndex > manualEndInclusive -> (clampedManual - 1).coerceAtLeast(0)
                // Moved from context section into manual section
                !fromInManual && clampedManual > 0 && toIndex <= manualEndInclusive -> clampedManual + 1
                else -> clampedManual
            }
        } else {
            clampedManual
        }

        val newAutoplay = when {
            safeAutoplay < 0 -> -1
            // Moving an item across the autoplay boundary keeps the tail anchored at the end.
            fromIndex < safeAutoplay && toIndex >= safeAutoplay -> safeAutoplay - 1
            fromIndex >= safeAutoplay && toIndex < safeAutoplay -> safeAutoplay + 1
            else -> safeAutoplay
        }

        return QueueMutationResult(
            queue = updated,
            currentIndex = newCurrent,
            manualQueueCount = clampManualCount(newManual, newCurrent, updated.size),
            autoplayStartIndex = normalizeAutoplayStart(newAutoplay, updated.size),
        )
    }

    fun clearManualQueue(
        queue: List<Track>,
        currentIndex: Int,
        manualQueueCount: Int,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        if (clampedManual <= 0 || currentIndex !in queue.indices) {
            return QueueMutationResult(queue, currentIndex, 0, safeAutoplay)
        }
        val start = currentIndex + 1
        val endExclusive = (start + clampedManual).coerceAtMost(queue.size)
        val removedCount = (endExclusive - start).coerceAtLeast(0)
        val updated = queue.toMutableList().apply {
            subList(start, endExclusive).clear()
        }
        val newAutoplay = if (safeAutoplay >= endExclusive) safeAutoplay - removedCount else safeAutoplay
        return QueueMutationResult(
            queue = updated,
            currentIndex = currentIndex,
            manualQueueCount = 0,
            autoplayStartIndex = normalizeAutoplayStart(newAutoplay, updated.size),
        )
    }

    fun adjustManualCountOnIndexChange(
        oldIndex: Int,
        newIndex: Int,
        manualQueueCount: Int,
        queueSize: Int,
    ): Int {
        if (manualQueueCount <= 0 || newIndex !in 0 until queueSize) return 0
        val adjusted = when {
            newIndex == oldIndex -> manualQueueCount
            newIndex > oldIndex -> (manualQueueCount - (newIndex - oldIndex)).coerceAtLeast(0)
            else -> 0
        }
        return clampManualCount(adjusted, newIndex, queueSize)
    }

    /**
     * Shuffles a collection for playback so shuffle mode never gets stuck starting on track #1.
     * When [avoidFirstTrackId] is provided and there is another distinct track available, ensures
     * the new first track differs from [avoidFirstTrackId] so tapping Shuffle again immediately
     * plays a fresh song and builds a new shuffled queue.
     */
    fun shuffleForPlayback(
        tracks: List<Track>,
        avoidFirstTrackId: String? = null,
        random: Random = Random.Default,
    ): List<Track> {
        if (tracks.size <= 1) return tracks
        val shuffled = tracks.shuffled(random).toMutableList()
        if (avoidFirstTrackId != null && shuffled.first().id == avoidFirstTrackId) {
            val candidateIndices = shuffled.indices.filter { it > 0 && shuffled[it].id != avoidFirstTrackId }
            if (candidateIndices.isNotEmpty()) {
                val swapIndex = candidateIndices[random.nextInt(candidateIndices.size)]
                val first = shuffled[0]
                shuffled[0] = shuffled[swapIndex]
                shuffled[swapIndex] = first
            }
        }
        return shuffled
    }

    /**
     * Reshuffles ONLY the upcoming user context tracks without touching the currently playing
     * track, playback history, manual "Next in Queue" tracks, or the autoplay tail. Preserves
     * manual tracks when context tracks are available to shuffle; if only manual tracks exist
     * (size >= 2), shuffles those instead.
     */
    fun reshuffleUpcoming(
        queue: List<Track>,
        currentIndex: Int,
        manualQueueCount: Int,
        autoplayStartIndex: Int = -1,
        random: Random = Random.Default,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = safeAutoplay,
            )
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val manualStart = currentIndex + 1
        val contextStart = (manualStart + clampedManual).coerceAtMost(queue.size)
        val autoplayTailStart = autoplayTailStart(queue.size, contextStart, safeAutoplay)
        val contextTracks = queue.subList(contextStart, autoplayTailStart)
        val autoplayTail = queue.subList(autoplayTailStart, queue.size)
        val tailIndex = if (autoplayTail.isNotEmpty()) autoplayTailStart else -1

        if (contextTracks.size >= 2) {
            val reshuffledContext = shuffleDistinctOrder(contextTracks, random)
            val updated = buildList(queue.size) {
                addAll(queue.subList(0, contextStart))
                addAll(reshuffledContext)
                addAll(autoplayTail)
            }
            return QueueMutationResult(
                queue = updated,
                currentIndex = currentIndex,
                manualQueueCount = clampedManual,
                autoplayStartIndex = tailIndex,
            )
        }

        val manualTracks = queue.subList(manualStart, contextStart)
        if (manualTracks.size >= 2) {
            val reshuffledManual = shuffleDistinctOrder(manualTracks, random)
            val updated = buildList(queue.size) {
                addAll(queue.subList(0, manualStart))
                addAll(reshuffledManual)
                addAll(contextTracks)
                addAll(autoplayTail)
            }
            return QueueMutationResult(
                queue = updated,
                currentIndex = currentIndex,
                manualQueueCount = clampedManual,
                autoplayStartIndex = tailIndex,
            )
        }

        return QueueMutationResult(
            queue = queue,
            currentIndex = currentIndex,
            manualQueueCount = clampedManual,
            autoplayStartIndex = safeAutoplay,
        )
    }

    /**
     * Restores upcoming context tracks back to their original unshuffled order (when toggling
     * shuffle off), leaving the active track, manual "Next in Queue" tracks, and the autoplay
     * tail untouched (autoplay tracks are never treated as part of the original context).
     */
    fun restoreContextOrder(
        queue: List<Track>,
        currentIndex: Int,
        manualQueueCount: Int,
        originalContextTrackIds: List<String>,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (queue.isEmpty() || currentIndex !in queue.indices || originalContextTrackIds.isEmpty()) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = safeAutoplay,
            )
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val contextStart = (currentIndex + 1 + clampedManual).coerceAtMost(queue.size)
        val autoplayTailStart = autoplayTailStart(queue.size, contextStart, safeAutoplay)
        val contextTracks = queue.subList(contextStart, autoplayTailStart)
        val autoplayTail = queue.subList(autoplayTailStart, queue.size)
        if (contextTracks.size < 2) {
            return QueueMutationResult(queue, currentIndex, clampedManual, safeAutoplay)
        }

        val orderIndexById = HashMap<String, Int>(originalContextTrackIds.size)
        originalContextTrackIds.forEachIndexed { idx, id ->
            orderIndexById.putIfAbsent(id, idx)
        }
        val restoredContext = contextTracks.sortedBy { orderIndexById[it.id] ?: Int.MAX_VALUE }
        val updated = buildList(queue.size) {
            addAll(queue.subList(0, contextStart))
            addAll(restoredContext)
            addAll(autoplayTail)
        }
        return QueueMutationResult(
            queue = updated,
            currentIndex = currentIndex,
            manualQueueCount = clampedManual,
            autoplayStartIndex = if (autoplayTail.isNotEmpty()) autoplayTailStart else -1,
        )
    }

    /**
     * Appends autoplay tracks at the end of the queue. The first autoplay append records the
     * tail start index; subsequent refills keep the existing boundary.
     */
    fun appendAutoplay(
        queue: List<Track>,
        currentIndex: Int,
        tracks: List<Track>,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        if (queue.isEmpty()) return QueueMutationResult(queue, currentIndex, autoplayStartIndex = -1)
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        val tailStart = if (safeAutoplay >= 0) safeAutoplay else queue.size
        if (tracks.isEmpty()) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                autoplayStartIndex = if (safeAutoplay >= 0) tailStart else -1,
            )
        }
        return QueueMutationResult(
            queue = queue + tracks,
            currentIndex = currentIndex,
            autoplayStartIndex = tailStart,
        )
    }

    /** Removes only the autoplay tail, keeping history, current, manual, and context tracks. */
    fun clearAutoplay(
        queue: List<Track>,
        currentIndex: Int,
        manualQueueCount: Int = 0,
        autoplayStartIndex: Int = -1,
    ): QueueMutationResult {
        val safeAutoplay = normalizeAutoplayStart(autoplayStartIndex, queue.size)
        if (safeAutoplay < 0) {
            return QueueMutationResult(
                queue = queue,
                currentIndex = currentIndex,
                manualQueueCount = clampManualCount(manualQueueCount, currentIndex, queue.size),
                autoplayStartIndex = -1,
            )
        }
        val clampedManual = clampManualCount(manualQueueCount, currentIndex, queue.size)
        val upcomingStart = if (currentIndex in queue.indices) {
            (currentIndex + 1 + clampedManual).coerceAtMost(queue.size)
        } else {
            queue.size
        }
        val removeStart = maxOf(safeAutoplay, upcomingStart)
        val updated = if (removeStart < queue.size) queue.subList(0, removeStart).toList() else queue
        return QueueMutationResult(
            queue = updated,
            currentIndex = currentIndex.coerceAtMost(updated.lastIndex).coerceAtLeast(0),
            manualQueueCount = clampManualCount(clampedManual, currentIndex, updated.size),
            autoplayStartIndex = -1,
        )
    }

    /**
     * Clears "Next in Queue" (manual), context up-next, and autoplay, keeping only history and
     * the currently playing track.
     */
    fun clearUpNext(
        queue: List<Track>,
        currentIndex: Int,
    ): QueueMutationResult {
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return QueueMutationResult(queue, currentIndex)
        }
        val trimmed = queue.subList(0, currentIndex + 1).toList()
        return QueueMutationResult(
            queue = trimmed,
            currentIndex = currentIndex,
            manualQueueCount = 0,
            autoplayStartIndex = -1,
        )
    }

    private fun autoplayTailStart(queueSize: Int, contextStart: Int, autoplayStartIndex: Int): Int {
        if (autoplayStartIndex !in 0 until queueSize) return queueSize
        // When playback has already advanced into the autoplay tail, every upcoming track is
        // still part of that tail (never context) and the boundary must be preserved.
        return maxOf(autoplayStartIndex, contextStart)
    }

    private fun normalizeAutoplayStart(index: Int, queueSize: Int): Int =
        if (index in 0 until queueSize) index else -1

    private fun shuffleDistinctOrder(tracks: List<Track>, random: Random): List<Track> {
        if (tracks.size < 2) return tracks
        val originalIds = tracks.map { it.id }
        if (originalIds.toSet().size < 2) return tracks
        repeat(5) {
            val candidate = tracks.shuffled(random)
            if (candidate.map { it.id } != originalIds) {
                return candidate
            }
        }
        // Fallback guarantee: rotate by 1 if random kept identical order
        return tracks.drop(1) + tracks.first()
    }

    private fun clampManualCount(count: Int, currentIndex: Int, queueSize: Int): Int {
        if (currentIndex !in 0 until queueSize) return 0
        val remainingAfterCurrent = (queueSize - 1 - currentIndex).coerceAtLeast(0)
        return count.coerceIn(0, remainingAfterCurrent)
    }
}
