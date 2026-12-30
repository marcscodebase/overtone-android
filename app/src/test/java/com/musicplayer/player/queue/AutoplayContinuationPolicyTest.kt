package com.musicplayer.player.queue

import com.musicplayer.core.model.Track
import com.musicplayer.player.QueueContextKind
import com.musicplayer.player.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutoplayContinuationPolicyTest {

    private fun track(
        id: String,
        isDownloaded: Boolean = false,
        localUri: String? = null,
    ) = Track(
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
        isDownloaded = isDownloaded,
        localUri = localUri,
    )

    @Test
    fun autoplayAllowedOnlyWhenEnabledRepeatOffAndNotSingle() {
        assertTrue(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = false,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.ALL,
                contextKind = QueueContextKind.ALBUM,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.ONE,
                contextKind = QueueContextKind.ALBUM,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.SINGLE,
            ),
        )
        assertTrue(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.PLAYLIST,
            ),
        )
        assertTrue(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.MANUAL,
            ),
        )
    }

    @Test
    fun dismissedAutoplayIsNotAllowed() {
        assertFalse(
            AutoplayContinuationPolicy.canAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
                dismissed = true,
            ),
        )
    }

    @Test
    fun refillTriggersNearQueueEndOnlyWhenAllowed() {
        assertTrue(
            AutoplayContinuationPolicy.shouldRefillAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
                remainingTracks = 3,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.shouldRefillAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
                remainingTracks = 4,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.shouldRefillAutoplay(
                autoplayEnabled = true,
                repeatMode = RepeatMode.ALL,
                contextKind = QueueContextKind.ALBUM,
                remainingTracks = 0,
            ),
        )
        assertFalse(
            AutoplayContinuationPolicy.shouldRefillAutoplay(
                autoplayEnabled = false,
                repeatMode = RepeatMode.OFF,
                contextKind = QueueContextKind.ALBUM,
                remainingTracks = 0,
            ),
        )
    }

    @Test
    fun sanitizeCandidatesExcludesDedupesAndLimits() {
        val candidates = listOf(
            track("a"),
            track("b"),
            track("c"),
            track("b"),
            track("a"),
            track("d"),
            track("e"),
        )
        val result = AutoplayContinuationPolicy.sanitizeCandidates(
            candidates = candidates,
            excludeIds = setOf("b", "d"),
            limit = 2,
        )
        assertEquals(listOf("a", "c"), result.map { it.id })
    }

    @Test
    fun sanitizeCandidatesOfflineKeepsOnlyLocalPlayableTracks() {
        val candidates = listOf(
            track("remote"),
            track("downloaded", isDownloaded = true),
            track("local", localUri = "content://music/1"),
        )
        val result = AutoplayContinuationPolicy.sanitizeCandidates(
            candidates = candidates,
            excludeIds = emptySet(),
            limit = 10,
            downloadedOnly = true,
        )
        assertEquals(listOf("downloaded", "local"), result.map { it.id })
    }

    @Test
    fun shuffleCandidatesKeepsAllIdsAndShufflesOrder() {
        val candidates = (1..12).map { track("t$it") }
        val shuffled = AutoplayContinuationPolicy.shuffleCandidates(candidates, Random(42))
        assertEquals(candidates.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
        assertEquals(candidates.size, shuffled.size)
        assertNotEquals(candidates.map { it.id }, shuffled.map { it.id })
    }
}
