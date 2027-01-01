package com.musicplayer.player.queue

import com.musicplayer.core.model.Track
import com.musicplayer.player.PlaybackState
import com.musicplayer.player.QueueContextKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueAutoplayOrderTest {

    private fun track(id: String) = Track(
        id = id,
        title = "Track $id",
        artistId = null,
        artistName = "Artist",
        albumId = null,
        albumName = "Album",
        trackNumber = null,
        discNumber = null,
        durationMs = 180_000L,
        container = "flac",
        codec = "flac",
        bitrate = null,
        sampleRate = 44_100,
        bitDepth = 16,
        isFavorite = false,
        playCount = 0,
        lastPlayedAt = null,
        hasLyrics = false,
        artworkUrl = null,
    )

    private fun tracks(vararg ids: String) = ids.map { track(it) }

    @Test
    fun appendAutoplayRecordsStartIndexOnceAndKeepsTail() {
        val context = tracks("c1", "c2", "c3")
        val first = QueueOrderHelper.appendAutoplay(context, currentIndex = 0, tracks = tracks("a1", "a2"))
        assertEquals(listOf("c1", "c2", "c3", "a1", "a2"), first.queue.map { it.id })
        assertEquals(3, first.autoplayStartIndex)

        val second = QueueOrderHelper.appendAutoplay(
            queue = first.queue,
            currentIndex = 0,
            tracks = tracks("a3"),
            autoplayStartIndex = first.autoplayStartIndex,
        )
        assertEquals(listOf("c1", "c2", "c3", "a1", "a2", "a3"), second.queue.map { it.id })
        assertEquals(3, second.autoplayStartIndex)
    }

    @Test
    fun playbackStateSeparatesManualContextAndAutoplaySections() {
        val state = PlaybackState(
            queue = tracks("history", "now", "m1", "c1", "c2", "a1", "a2"),
            currentIndex = 1,
            manualQueueCount = 1,
            contextKind = QueueContextKind.ALBUM,
            contextId = "album-1",
            autoplayStartIndex = 5,
        )
        assertEquals(listOf("m1"), state.manualQueueTracks.map { it.id })
        assertEquals(listOf("c1", "c2"), state.contextUpNextTracks.map { it.id })
        assertEquals(listOf("a1", "a2"), state.autoplayUpNextTracks.map { it.id })
    }

    @Test
    fun playbackStateContextIsEmptyWhenCurrentTrackIsInAutoplay() {
        val state = PlaybackState(
            queue = tracks("history", "now", "c1", "a1", "a2"),
            currentIndex = 3,
            contextKind = QueueContextKind.ALBUM,
            autoplayStartIndex = 3,
        )
        assertTrue(state.contextUpNextTracks.isEmpty())
        assertEquals(listOf("a2"), state.autoplayUpNextTracks.map { it.id })
    }

    @Test
    fun manualPriorityBeforeContextAndAutoplayIsPreserved() {
        val base = tracks("now", "c1", "c2", "a1", "a2")
        val withNext = QueueOrderHelper.insertNext(
            queue = base,
            currentIndex = 0,
            track = track("p1"),
            manualQueueCount = 0,
            autoplayStartIndex = 3,
        )
        assertEquals(listOf("now", "p1", "c1", "c2", "a1", "a2"), withNext.queue.map { it.id })
        assertEquals(1, withNext.manualQueueCount)
        assertEquals(4, withNext.autoplayStartIndex)

        val withQueue = QueueOrderHelper.enqueueManual(
            queue = withNext.queue,
            currentIndex = 0,
            manualQueueCount = withNext.manualQueueCount,
            tracks = listOf(track("q1")),
            autoplayStartIndex = withNext.autoplayStartIndex,
        )
        assertEquals(listOf("now", "p1", "q1", "c1", "c2", "a1", "a2"), withQueue.queue.map { it.id })
        assertEquals(2, withQueue.manualQueueCount)
        assertEquals(5, withQueue.autoplayStartIndex)

        val clearedManual = QueueOrderHelper.clearManualQueue(
            queue = withQueue.queue,
            currentIndex = 0,
            manualQueueCount = withQueue.manualQueueCount,
            autoplayStartIndex = withQueue.autoplayStartIndex,
        )
        assertEquals(listOf("now", "c1", "c2", "a1", "a2"), clearedManual.queue.map { it.id })
        assertEquals(3, clearedManual.autoplayStartIndex)
    }

    @Test
    fun removingContextTrackShiftsAutoplayStartWhileRemovingAutoplayKeepsIt() {
        val queue = tracks("c1", "c2", "a1", "a2")
        val removeContext = QueueOrderHelper.removeAt(
            queue = queue,
            currentIndex = 0,
            removeIndex = 1,
            autoplayStartIndex = 2,
        )
        assertEquals(listOf("c1", "a1", "a2"), removeContext.queue.map { it.id })
        assertEquals(1, removeContext.autoplayStartIndex)

        val removeAutoplay = QueueOrderHelper.removeAt(
            queue = queue,
            currentIndex = 0,
            removeIndex = 2,
            autoplayStartIndex = 2,
        )
        assertEquals(listOf("c1", "c2", "a2"), removeAutoplay.queue.map { it.id })
        assertEquals(2, removeAutoplay.autoplayStartIndex)

        val removeLastAutoplay = QueueOrderHelper.removeAt(
            queue = tracks("c1", "a1"),
            currentIndex = 0,
            removeIndex = 1,
            autoplayStartIndex = 1,
        )
        assertEquals(listOf("c1"), removeLastAutoplay.queue.map { it.id })
        assertEquals(-1, removeLastAutoplay.autoplayStartIndex)
    }

    @Test
    fun clearAutoplayRemovesOnlyTailWhileClearUpNextRemovesEverythingAfterCurrent() {
        val queue = tracks("history", "now", "m1", "c1", "a1", "a2")
        val stopAutoplay = QueueOrderHelper.clearAutoplay(
            queue = queue,
            currentIndex = 1,
            manualQueueCount = 1,
            autoplayStartIndex = 4,
        )
        assertEquals(listOf("history", "now", "m1", "c1"), stopAutoplay.queue.map { it.id })
        assertEquals(1, stopAutoplay.manualQueueCount)
        assertEquals(-1, stopAutoplay.autoplayStartIndex)

        val cleared = QueueOrderHelper.clearUpNext(queue = queue, currentIndex = 1)
        assertEquals(listOf("history", "now"), cleared.queue.map { it.id })
        assertEquals(0, cleared.manualQueueCount)
        assertEquals(-1, cleared.autoplayStartIndex)
    }

    @Test
    fun shufflePreservesAutoplayTailAndDoesNotMixItWithContext() {
        val queue = tracks("now", "c1", "c2", "c3", "c4", "a1", "a2", "a3")
        val result = QueueOrderHelper.reshuffleUpcoming(
            queue = queue,
            currentIndex = 0,
            manualQueueCount = 0,
            autoplayStartIndex = 5,
            random = Random(11),
        )
        assertEquals("now", result.queue.first().id)
        assertEquals(listOf("a1", "a2", "a3"), result.queue.drop(5).map { it.id })
        assertEquals(setOf("c1", "c2", "c3", "c4"), result.queue.subList(1, 5).map { it.id }.toSet())
        assertEquals(5, result.autoplayStartIndex)
        assertTrue(result.queue.subList(1, 5).map { it.id } != listOf("c1", "c2", "c3", "c4"))
    }

    @Test
    fun restoreContextOrderRestoresContextButKeepsAutoplayTailUntouched() {
        val originalIds = listOf("now", "c1", "c2", "c3")
        val shuffledQueue = tracks("now", "m1", "c3", "c1", "a2", "a1")
        val restored = QueueOrderHelper.restoreContextOrder(
            queue = shuffledQueue,
            currentIndex = 0,
            manualQueueCount = 1,
            originalContextTrackIds = originalIds,
            autoplayStartIndex = 4,
        )
        assertEquals(listOf("now", "m1", "c1", "c3", "a2", "a1"), restored.queue.map { it.id })
        assertEquals(1, restored.manualQueueCount)
        assertEquals(4, restored.autoplayStartIndex)
    }

    @Test
    fun shuffleAndRestoreInsideAutoplayTailKeepTailMarkedAsAutoplay() {
        val queue = tracks("history", "context", "a1", "a2", "a3", "a4")
        val shuffled = QueueOrderHelper.reshuffleUpcoming(
            queue = queue,
            currentIndex = 2,
            manualQueueCount = 0,
            autoplayStartIndex = 2,
            random = Random(21),
        )
        assertEquals(listOf("history", "context", "a1"), shuffled.queue.take(3).map { it.id })
        assertEquals(setOf("a2", "a3", "a4"), shuffled.queue.drop(3).map { it.id }.toSet())
        assertEquals(2, shuffled.autoplayStartIndex)

        val restored = QueueOrderHelper.restoreContextOrder(
            queue = shuffled.queue,
            currentIndex = 2,
            manualQueueCount = 0,
            originalContextTrackIds = listOf("history", "context", "a1"),
            autoplayStartIndex = shuffled.autoplayStartIndex,
        )
        assertEquals(2, restored.autoplayStartIndex)
        assertEquals(setOf("a2", "a3", "a4"), restored.queue.drop(3).map { it.id }.toSet())
        assertEquals(shuffled.queue.map { it.id }, restored.queue.map { it.id })
    }

    @Test
    fun moveKeepsAutoplayTailAnchoredAndShiftsBoundaryWhenNeeded() {
        val queue = tracks("now", "m1", "c1", "c2", "a1", "a2")
        val moved = QueueOrderHelper.move(
            queue = queue,
            currentIndex = 0,
            fromIndex = 1,
            toIndex = 3,
            manualQueueCount = 1,
            autoplayStartIndex = 4,
        )
        assertEquals(listOf("now", "c1", "c2", "m1", "a1", "a2"), moved.queue.map { it.id })
        assertEquals(4, moved.autoplayStartIndex)
        assertEquals(listOf("a1", "a2"), moved.queue.drop(4).map { it.id })
    }
}
