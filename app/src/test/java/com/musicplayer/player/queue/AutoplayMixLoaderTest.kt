package com.musicplayer.player.queue

import com.musicplayer.core.model.InstantMixSeedKind
import com.musicplayer.core.model.Track
import com.musicplayer.player.QueueContextKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutoplayMixLoaderTest {

    private fun track(
        id: String,
        isDownloaded: Boolean = true,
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
    )

    @Test
    fun prefersContextInstantMixAndFiltersExcludedIds() = runTest {
        val calls = mutableListOf<Triple<InstantMixSeedKind, String?, String?>>()
        val loader = AutoplayMixLoader(
            fetchInstantMix = { kind, seedId, genre, _ ->
                calls += Triple(kind, seedId, genre)
                listOf(track("x"), track("mix1"), track("mix2"), track("mix1"))
            },
            fetchRandomTracks = { _, _ -> listOf(track("random")) },
            random = Random(1),
        )
        val result = loader.load(
            seed = AutoplaySeed(
                contextKind = QueueContextKind.ALBUM,
                contextId = "album-1",
                seedTrackId = "track-1",
            ),
            excludeIds = setOf("x", "existing"),
            limit = 5,
            offlineOnly = false,
        )
        assertEquals(setOf("mix1", "mix2"), result.map { it.id }.toSet())
        assertEquals(InstantMixSeedKind.ALBUM, calls.first().first)
        assertEquals("album-1", calls.first().second)
    }

    @Test
    fun fallsBackToTrackMixThenGenreThenRandomWhenSourcesEmptyOrFiltered() = runTest {
        val calls = mutableListOf<InstantMixSeedKind>()
        val loader = AutoplayMixLoader(
            fetchInstantMix = { kind, _, _, _ ->
                calls += kind
                when (kind) {
                    InstantMixSeedKind.ALBUM -> emptyList()
                    InstantMixSeedKind.TRACK -> listOf(track("excluded"))
                    InstantMixSeedKind.GENRE -> emptyList()
                    else -> emptyList()
                }
            },
            fetchRandomTracks = { _, excluded ->
                assertTrue("existing" in excluded)
                listOf(track("excluded"), track("r1"), track("r2"))
            },
            random = Random(2),
        )
        val result = loader.load(
            seed = AutoplaySeed(
                contextKind = QueueContextKind.ALBUM,
                contextId = "album-1",
                seedTrackId = "track-1",
                seedGenre = "Rock",
            ),
            excludeIds = setOf("existing", "excluded"),
            limit = 5,
            offlineOnly = false,
        )
        assertEquals(listOf("r1", "r2"), result.map { it.id }.sorted())
        assertEquals(
            listOf(InstantMixSeedKind.ALBUM, InstantMixSeedKind.TRACK, InstantMixSeedKind.GENRE),
            calls,
        )
    }

    @Test
    fun offlineModeDropsRemoteCandidatesAndUsesRandomFallback() = runTest {
        val loader = AutoplayMixLoader(
            fetchInstantMix = { _, _, _, _ ->
                listOf(track("remote", isDownloaded = false), track("downloaded", isDownloaded = true))
            },
            fetchRandomTracks = { _, _ -> listOf(track("random", isDownloaded = true)) },
            random = Random(3),
        )
        val fromMix = loader.load(
            seed = AutoplaySeed(QueueContextKind.PLAYLIST, "pl-1", "track-1"),
            excludeIds = emptySet(),
            limit = 20,
            offlineOnly = true,
        )
        assertEquals(listOf("downloaded"), fromMix.map { it.id })

        val onlyRemoteLoader = AutoplayMixLoader(
            fetchInstantMix = { _, _, _, _ -> listOf(track("remote", isDownloaded = false)) },
            fetchRandomTracks = { _, _ -> listOf(track("localRandom", isDownloaded = true)) },
            random = Random(4),
        )
        val fromRandom = onlyRemoteLoader.load(
            seed = AutoplaySeed(QueueContextKind.PLAYLIST, "pl-1", "track-1"),
            excludeIds = emptySet(),
            limit = 20,
            offlineOnly = true,
        )
        assertEquals(listOf("localRandom"), fromRandom.map { it.id })
    }

    @Test
    fun neverReturnsExcludedOrDuplicateTracksAndRespectsLimit() = runTest {
        val loader = AutoplayMixLoader(
            fetchInstantMix = { _, _, _, _ ->
                listOf(track("a"), track("b"), track("a"), track("c"), track("d"))
            },
            fetchRandomTracks = { _, _ -> emptyList() },
            random = Random(5),
        )
        val result = loader.load(
            seed = AutoplaySeed(QueueContextKind.ARTIST, "artist-1", "track-1"),
            excludeIds = setOf("b"),
            limit = 2,
            offlineOnly = false,
        )
        assertEquals(2, result.size)
        assertEquals(2, result.map { it.id }.toSet().size)
        assertTrue(result.none { it.id == "b" })
    }

    @Test
    fun returnsEmptyWhenAllSourcesFailOrAreExcluded() = runTest {
        val loader = AutoplayMixLoader(
            fetchInstantMix = { _, _, _, _ -> throw IllegalStateException("network down") },
            fetchRandomTracks = { _, _ -> listOf(track("excluded")) },
            random = Random(6),
        )
        val result = loader.load(
            seed = AutoplaySeed(QueueContextKind.SMART_MIX, null, "track-1"),
            excludeIds = setOf("excluded"),
            limit = 10,
            offlineOnly = false,
        )
        assertTrue(result.isEmpty())
    }
}
