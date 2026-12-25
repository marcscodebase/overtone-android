package com.musicplayer.data.repository

import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.DownloadDao
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.database.entity.LyricsCacheEntity
import com.musicplayer.core.model.DownloadStatus
import com.musicplayer.core.model.LyricLine
import com.musicplayer.core.model.LyricsParser
import com.musicplayer.core.model.LyricsSource
import com.musicplayer.core.model.TrackLyrics
import com.musicplayer.core.model.TrackOrigin
import com.musicplayer.core.network.JellyfinClientProvider
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.data.local.EmbeddedLyricsReader
import com.musicplayer.player.PlaybackOkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

interface LyricsRepository {
    suspend fun getLyrics(trackId: String): TrackLyrics?

    /**
     * Zero-cost indexing pass: reads embedded lyrics from a completed local file and stores
     * them unless synced Jellyfin lyrics are already cached.
     */
    suspend fun indexEmbeddedLyrics(trackId: String, contentUri: String) {}

    /**
     * Fetches and persists lyrics for background indexing. Returns `true` when the track was
     * resolved (including a clean negative cache) and `false` on transient failures.
     */
    suspend fun fetchAndIndexLyrics(trackId: String): Boolean = false

    /** Backfills `lyrics_cache.plainText` and `lyrics_fts` for legacy v7 rows. */
    suspend fun backfillLegacyPlainText() {}

    suspend fun clearCache() {}
}

@Serializable
internal data class JellyfinLyricsResponseDto(
    @SerialName("Lyrics") val lyrics: List<JellyfinLyricLineDto> = emptyList(),
)

@Serializable
internal data class JellyfinLyricLineDto(
    @SerialName("Text") val text: String? = null,
    @SerialName("Start") val startTicks: Long? = null,
)

@Serializable
internal data class CachedLyricLineDto(
    val text: String,
    val startTimeMs: Long? = null,
)

object JellyfinLyricsMapper {
    private const val TICKS_PER_MS = 10_000L

    internal fun map(dto: JellyfinLyricsResponseDto): TrackLyrics? {
        val rawItems = dto.lyrics.filter { !it.text.isNullOrBlank() }
        if (rawItems.isEmpty()) return null

        val hasTicks = rawItems.any { it.startTicks != null }
        if (hasTicks) {
            val lines = rawItems.map { item ->
                LyricLine(
                    text = item.text!!.trim(),
                    startTimeMs = item.startTicks?.div(TICKS_PER_MS)?.coerceAtLeast(0L),
                )
            }
            return TrackLyrics(
                lines = lines,
                isSynced = true,
                source = LyricsSource.JELLYFIN,
            )
        }

        // If Jellyfin returned unsynced text blocks, still attempt LRC parsing in case lines carry tags
        val joined = rawItems.joinToString("\n") { it.text!!.trim() }
        return LyricsParser.parse(joined, LyricsSource.JELLYFIN)
    }
}

@Singleton
class JellyfinLyricsRepository @Inject constructor(
    private val clientProvider: JellyfinClientProvider,
    private val offlineStateProvider: OfflineStateProvider,
    private val downloadDao: DownloadDao,
    private val trackDao: TrackDao,
    private val lyricsCacheDao: LyricsCacheDao,
    private val embeddedLyricsReader: EmbeddedLyricsReader,
    @param:PlaybackOkHttpClient private val okHttpClient: OkHttpClient,
    private val json: Json,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : LyricsRepository {

    private sealed interface RemoteFetchOutcome {
        data class Found(val lyrics: TrackLyrics) : RemoteFetchOutcome
        data object NotFound : RemoteFetchOutcome
        data class TransientError(val message: String) : RemoteFetchOutcome
    }

    private val cacheLock = Any()
    private val cacheGeneration = AtomicLong(0L)
    private val legacyBackfillCompleted = AtomicBoolean(false)
    private val persistenceMutex = Mutex()
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()
    private val memoryCache = object : LinkedHashMap<String, TrackLyrics?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackLyrics?>?): Boolean {
            return size > MAX_MEMORY_CACHE_ENTRIES
        }
    }

    override suspend fun clearCache() {
        cacheGeneration.incrementAndGet()
        legacyBackfillCompleted.set(false)
        activeCalls.toList().forEach { it.cancel() }
        synchronized(cacheLock) {
            memoryCache.clear()
        }
        withContext(ioDispatcher) {
            persistenceMutex.withLock {
                lyricsCacheDao.clearAllWithFts()
            }
        }
    }

    private suspend fun persistIfCurrentGeneration(
        expectedGen: Long,
        trackId: String,
        lyrics: TrackLyrics?,
        cachedAt: Long,
    ): Boolean = persistenceMutex.withLock {
        if (cacheGeneration.get() != expectedGen) return@withLock false
        lyricsCacheDao.upsertWithFts(encodeCached(trackId, lyrics, cachedAt))
        synchronized(cacheLock) {
            if (cacheGeneration.get() == expectedGen) {
                memoryCache[trackId] = lyrics
            }
        }
        true
    }

    override suspend fun getLyrics(trackId: String): TrackLyrics? = withContext(ioDispatcher) {
        val gen = cacheGeneration.get()
        synchronized(cacheLock) {
            if (memoryCache.containsKey(trackId)) {
                return@withContext memoryCache[trackId]
            }
        }

        val now = System.currentTimeMillis()
        val isOffline = offlineStateProvider.offlineStatus.value.isOffline
        val persisted = lyricsCacheDao.getByTrackId(trackId)
        val persistedLyrics = persisted?.let { decodeCached(it) }
        if (persisted != null && persistedLyrics != null) {
            backfillLegacyPlainTextForEntity(gen, persisted)
        }
        if (persisted != null) {
            val ttl = if (persistedLyrics != null) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS
            val isFresh = (now - persisted.cachedAt) < ttl
            if (isOffline || isFresh) {
                val resolved = persistedLyrics ?: fetchFromLocalFile(trackId)
                synchronized(cacheLock) {
                    if (cacheGeneration.get() == gen) {
                        memoryCache[trackId] = resolved
                    }
                }
                return@withContext resolved
            }
        }

        // 1. Prefer Jellyfin Lyrics API when online. Local-only tracks have no server item.
        val isLocalOnly = trackDao.getById(trackId)?.origin == TrackOrigin.LOCAL
        val outcome = if (!isOffline && !isLocalOnly) {
            fetchFromJellyfinOutcome(trackId)
        } else {
            RemoteFetchOutcome.NotFound
        }

        // 2. Fall back to embedded tags in local MediaStore file
        val resolved: TrackLyrics? = when (outcome) {
            is RemoteFetchOutcome.Found -> outcome.lyrics
            RemoteFetchOutcome.NotFound -> fetchFromLocalFile(trackId)
            is RemoteFetchOutcome.TransientError -> fetchFromLocalFile(trackId) ?: persistedLyrics
        }

        if (outcome is RemoteFetchOutcome.TransientError && resolved == null) {
            // Do not negative-cache transient failures; a later call should retry.
            return@withContext null
        }

        if (resolved != null || !isOffline) {
            persistIfCurrentGeneration(gen, trackId, resolved, now)
        }
        resolved
    }

    override suspend fun indexEmbeddedLyrics(trackId: String, contentUri: String) =
        withContext(ioDispatcher) {
            val gen = cacheGeneration.get()
            val existing = lyricsCacheDao.getByTrackId(trackId)
            if (existing != null) {
                backfillLegacyPlainTextForEntity(gen, existing)
            }
            if (existing != null && hasSyncedJellyfinLyrics(existing)) return@withContext

            val embedded = embeddedLyricsReader.readFromContentUri(contentUri)
                ?: return@withContext
            val now = System.currentTimeMillis()
            persistenceMutex.withLock {
                if (cacheGeneration.get() != gen) return@withLock
                val latest = lyricsCacheDao.getByTrackId(trackId)
                if (latest != null && hasSyncedJellyfinLyrics(latest)) return@withLock
                lyricsCacheDao.upsertWithFts(encodeCached(trackId, embedded, now))
                synchronized(cacheLock) {
                    if (cacheGeneration.get() == gen) {
                        memoryCache[trackId] = embedded
                    }
                }
            }
        }

    private fun hasSyncedJellyfinLyrics(entity: LyricsCacheEntity): Boolean =
        !entity.lyricsJson.isNullOrBlank() &&
            entity.isSynced &&
            entity.source == LyricsSource.JELLYFIN.name

    override suspend fun fetchAndIndexLyrics(trackId: String): Boolean = withContext(ioDispatcher) {
        val gen = cacheGeneration.get()
        val now = System.currentTimeMillis()
        val existing = lyricsCacheDao.getByTrackId(trackId)
        if (existing != null) {
            val decoded = decodeCached(existing)
            if (decoded != null) {
                backfillLegacyPlainTextForEntity(gen, existing)
                synchronized(cacheLock) {
                    if (cacheGeneration.get() == gen) {
                        memoryCache[trackId] = decoded
                    }
                }
                return@withContext true
            }
            if ((now - existing.cachedAt) < NEGATIVE_CACHE_TTL_MS) {
                synchronized(cacheLock) {
                    if (cacheGeneration.get() == gen) {
                        memoryCache[trackId] = null
                    }
                }
                return@withContext true
            }
        }

        val isOffline = offlineStateProvider.offlineStatus.value.isOffline
        val isLocalOnly = trackDao.getById(trackId)?.origin == TrackOrigin.LOCAL
        if (isOffline) {
            val embedded = fetchFromLocalFile(trackId)
            if (embedded != null) {
                persistIfCurrentGeneration(gen, trackId, embedded, now)
                return@withContext true
            }
            return@withContext false
        }

        val outcome = if (isLocalOnly) {
            RemoteFetchOutcome.NotFound
        } else {
            fetchFromJellyfinOutcome(trackId)
        }
        return@withContext when (outcome) {
            is RemoteFetchOutcome.Found -> {
                persistIfCurrentGeneration(gen, trackId, outcome.lyrics, now)
            }

            RemoteFetchOutcome.NotFound -> {
                val embedded = fetchFromLocalFile(trackId)
                persistIfCurrentGeneration(gen, trackId, embedded, now)
            }

            is RemoteFetchOutcome.TransientError -> {
                val embedded = fetchFromLocalFile(trackId)
                if (embedded != null) {
                    persistIfCurrentGeneration(gen, trackId, embedded, now)
                } else {
                    false
                }
            }
        }
    }

    override suspend fun backfillLegacyPlainText() = withContext(ioDispatcher) {
        if (legacyBackfillCompleted.get()) return@withContext
        val gen = cacheGeneration.get()
        try {
            repeat(MAX_LEGACY_BACKFILL_BATCHES) {
                if (cacheGeneration.get() != gen) return@withContext
                val batch = lyricsCacheDao.getLegacyEntriesMissingPlainText(limit = 100)
                if (batch.isEmpty()) {
                    if (cacheGeneration.get() == gen) {
                        legacyBackfillCompleted.set(true)
                    }
                    return@withContext
                }
                for (entity in batch) {
                    persistenceMutex.withLock {
                        if (cacheGeneration.get() != gen) return@withLock
                        val latest = lyricsCacheDao.getByTrackId(entity.trackId) ?: return@withLock
                        if (!latest.plainText.isNullOrBlank() || latest.lyricsJson.isNullOrBlank()) {
                            return@withLock
                        }
                        val plain = decodeCached(latest)?.let { plainTextFrom(it) }
                        if (plain.isNullOrBlank()) {
                            lyricsCacheDao.deleteWithFts(latest.trackId)
                        } else {
                            lyricsCacheDao.upsertWithFts(latest.copy(plainText = plain))
                        }
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // Best-effort migration backfill; legacy rows will retry on next access.
        }
    }

    private suspend fun backfillLegacyPlainTextForEntity(
        expectedGen: Long,
        entity: LyricsCacheEntity,
    ) {
        if (!entity.plainText.isNullOrBlank() || entity.lyricsJson.isNullOrBlank()) return
        persistenceMutex.withLock {
            if (cacheGeneration.get() != expectedGen) return@withLock
            val latest = lyricsCacheDao.getByTrackId(entity.trackId) ?: return@withLock
            if (!latest.plainText.isNullOrBlank() || latest.lyricsJson.isNullOrBlank()) {
                return@withLock
            }
            val plain = decodeCached(latest)?.let { plainTextFrom(it) } ?: return@withLock
            lyricsCacheDao.upsertWithFts(latest.copy(plainText = plain))
        }
    }

    private fun encodeCached(trackId: String, lyrics: TrackLyrics?, cachedAt: Long): LyricsCacheEntity {
        if (lyrics == null) {
            return LyricsCacheEntity(
                trackId = trackId,
                lyricsJson = null,
                plainText = null,
                isSynced = false,
                source = LyricsSource.JELLYFIN.name,
                cachedAt = cachedAt,
            )
        }
        val payload = lyrics.lines.map { CachedLyricLineDto(it.text, it.startTimeMs) }
        return LyricsCacheEntity(
            trackId = trackId,
            lyricsJson = json.encodeToString(payload),
            plainText = plainTextFrom(lyrics),
            isSynced = lyrics.isSynced,
            source = lyrics.source.name,
            cachedAt = cachedAt,
        )
    }

    private fun plainTextFrom(lyrics: TrackLyrics): String? {
        val joined = lyrics.lines.joinToString("\n") { it.text }
        return joined.takeIf { it.isNotBlank() }?.trim()
    }

    private fun decodeCached(entity: LyricsCacheEntity): TrackLyrics? {
        val raw = entity.lyricsJson?.takeIf { it.isNotBlank() } ?: return null
        val lines = runCatching {
            json.decodeFromString<List<CachedLyricLineDto>>(raw)
                .map { LyricLine(text = it.text, startTimeMs = it.startTimeMs) }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val source = runCatching { LyricsSource.valueOf(entity.source) }.getOrDefault(LyricsSource.JELLYFIN)
        return TrackLyrics(
            lines = lines,
            isSynced = entity.isSynced,
            source = source,
        )
    }

    private suspend fun fetchFromJellyfinOutcome(trackId: String): RemoteFetchOutcome {
        val baseUrl = clientProvider.getClient().baseUrl?.trimEnd('/')
            ?: return RemoteFetchOutcome.TransientError("Server not configured")
        val request = Request.Builder()
            .url("$baseUrl/Audio/$trackId/Lyrics")
            .get()
            .build()

        return suspendCancellableCoroutine { cont ->
            val call = okHttpClient.newCall(request)
            activeCalls.add(call)
            cont.invokeOnCancellation {
                call.cancel()
                activeCalls.remove(call)
            }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        activeCalls.remove(call)
                        if (cont.isActive) {
                            cont.resume(RemoteFetchOutcome.TransientError(e.message ?: "Network error"))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        activeCalls.remove(call)
                        val outcome = try {
                            response.use { res ->
                                if (res.code == 404) return@use RemoteFetchOutcome.NotFound
                                if (!res.isSuccessful) {
                                    return@use RemoteFetchOutcome.TransientError("HTTP ${res.code}")
                                }
                                val body = res.body?.string()?.takeIf { it.isNotBlank() }
                                    ?: return@use RemoteFetchOutcome.NotFound
                                val dto = json.decodeFromString<JellyfinLyricsResponseDto>(body)
                                val mapped = JellyfinLyricsMapper.map(dto)
                                if (mapped != null) {
                                    RemoteFetchOutcome.Found(mapped)
                                } else {
                                    RemoteFetchOutcome.NotFound
                                }
                            }
                        } catch (io: IOException) {
                            RemoteFetchOutcome.TransientError(io.message ?: "Network error")
                        } catch (t: Throwable) {
                            RemoteFetchOutcome.TransientError(t.message ?: "Unexpected error")
                        }
                        if (cont.isActive) {
                            cont.resume(outcome)
                        }
                    }
                },
            )
        }
    }

    private suspend fun fetchFromLocalFile(trackId: String): TrackLyrics? {
        val record = downloadDao.getByTrackId(trackId)
        val contentUri = when {
            record?.status == DownloadStatus.COMPLETED &&
                !record.mediaStoreUri.isNullOrBlank() -> record.mediaStoreUri
            else -> trackDao.getById(trackId)?.localUri
        } ?: return null
        return embeddedLyricsReader.readFromContentUri(contentUri)
    }

    companion object {
        private const val MAX_MEMORY_CACHE_ENTRIES = 64
        private const val POSITIVE_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
        private const val NEGATIVE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L // 24 hours
        private const val MAX_LEGACY_BACKFILL_BATCHES = 20
    }
}
