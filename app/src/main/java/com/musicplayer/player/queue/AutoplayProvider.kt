package com.musicplayer.player.queue

import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.InstantMixSeedKind
import com.musicplayer.core.model.Track
import com.musicplayer.core.network.NetworkMonitor
import com.musicplayer.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Seed information describing the finished queue context and its last played track. */
data class AutoplaySeed(
    val contextKind: com.musicplayer.player.QueueContextKind,
    val contextId: String?,
    val seedTrackId: String?,
    val seedGenre: String? = null,
)

interface AutoplayProvider {
    /**
     * Returns up to [limit] shuffled candidate tracks for autoplay continuation, excluding
     * [excludeIds] and recently played history. Returns an empty list when nothing suitable is
     * available.
     */
    suspend fun refill(
        seed: AutoplaySeed,
        excludeIds: Set<String>,
        limit: Int,
    ): List<Track>
}

/**
 * Resolves autoplay candidates using a strict source priority:
 * 1. Jellyfin Instant Mix seeded by the queue context (album/playlist/artist),
 * 2. Instant Mix seeded by the last played track / genre (includes local artist/genre fallback
 *    inside [LibraryRepository.getInstantMix]),
 * 3. Random library tracks.
 *
 * When [AutoplayMixLoader] runs offline only downloaded/local tracks pass the filter.
 */
@Singleton
class DefaultAutoplayProvider @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val networkMonitor: NetworkMonitor,
    private val preferencesDataStore: UserPreferencesDataStore,
) : AutoplayProvider {

    override suspend fun refill(
        seed: AutoplaySeed,
        excludeIds: Set<String>,
        limit: Int,
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val prefs = preferencesDataStore.userPreferences.first()
        val offline = prefs.offlineModeEnabled || !networkMonitor.networkState.value.isConnected
        val recentIds = try {
            libraryRepository.observeRecentlyPlayedTracks(RECENT_HISTORY_EXCLUSION_LIMIT)
                .first()
                .map { it.id }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            emptyList()
        }
        val combinedExclusions = excludeIds + recentIds

        val loader = AutoplayMixLoader(
            fetchInstantMix = { kind, seedId, genreName, fetchLimit ->
                libraryRepository.getInstantMix(
                    seedKind = kind,
                    seedId = seedId,
                    genreName = genreName,
                    limit = fetchLimit,
                ).tracks
            },
            fetchRandomTracks = { fetchLimit, excluded ->
                libraryRepository.getRandomTracks(
                    limit = fetchLimit,
                    downloadedOnly = offline,
                    excludeTrackIds = excluded,
                )
            },
        )
        return loader.load(
            seed = seed,
            excludeIds = combinedExclusions,
            limit = limit,
            offlineOnly = offline,
        )
    }

    companion object {
        const val RECENT_HISTORY_EXCLUSION_LIMIT = 50
    }
}

/**
 * Testable source-priority and fallback pipeline. Each source is queried in order, filtered
 * through [AutoplayContinuationPolicy.sanitizeCandidates], and the first non-empty result is
 * shuffled before returning. Never mutates playlists or albums.
 */
class AutoplayMixLoader(
    private val fetchInstantMix: suspend (InstantMixSeedKind, String?, String?, Int) -> List<Track>,
    private val fetchRandomTracks: suspend (Int, Set<String>) -> List<Track>,
    private val random: Random = Random.Default,
) {
    suspend fun load(
        seed: AutoplaySeed,
        excludeIds: Set<String>,
        limit: Int,
        offlineOnly: Boolean,
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val fetchLimit = (limit + excludeIds.size.coerceAtMost(MAX_EXCLUSION_OVERSAMPLE)).coerceAtLeast(limit)

        for (attempt in mixAttempts(seed)) {
            val candidates = try {
                fetchInstantMix(attempt.kind, attempt.seedId, attempt.genreName, fetchLimit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptyList()
            }
            val filtered = AutoplayContinuationPolicy.sanitizeCandidates(
                candidates = candidates,
                excludeIds = excludeIds,
                limit = limit,
                downloadedOnly = offlineOnly,
            )
            if (filtered.isNotEmpty()) {
                return AutoplayContinuationPolicy.shuffleCandidates(filtered, random)
            }
        }

        val randomCandidates = try {
            fetchRandomTracks(fetchLimit, excludeIds)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            emptyList()
        }
        val filteredRandom = AutoplayContinuationPolicy.sanitizeCandidates(
            candidates = randomCandidates,
            excludeIds = excludeIds,
            limit = limit,
            downloadedOnly = offlineOnly,
        )
        return AutoplayContinuationPolicy.shuffleCandidates(filteredRandom, random)
    }

    private fun mixAttempts(seed: AutoplaySeed): List<MixAttempt> = buildList {
        val contextSeedKind = when (seed.contextKind) {
            com.musicplayer.player.QueueContextKind.ALBUM -> InstantMixSeedKind.ALBUM
            com.musicplayer.player.QueueContextKind.PLAYLIST -> InstantMixSeedKind.PLAYLIST
            com.musicplayer.player.QueueContextKind.ARTIST -> InstantMixSeedKind.ARTIST
            else -> null
        }
        if (contextSeedKind != null && !seed.contextId.isNullOrBlank()) {
            add(MixAttempt(contextSeedKind, seed.contextId, null))
        }
        if (!seed.seedTrackId.isNullOrBlank()) {
            add(MixAttempt(InstantMixSeedKind.TRACK, seed.seedTrackId, null))
        }
        val genre = seed.seedGenre?.trim()?.takeIf { it.isNotEmpty() }
        if (genre != null) {
            add(MixAttempt(InstantMixSeedKind.GENRE, null, genre))
        }
    }

    private data class MixAttempt(
        val kind: InstantMixSeedKind,
        val seedId: String?,
        val genreName: String?,
    )

    companion object {
        private const val MAX_EXCLUSION_OVERSAMPLE = 100
    }
}
