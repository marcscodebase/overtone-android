package com.musicplayer.data.repository

import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.DownloadDao
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.database.entity.LyricsCacheEntity
import com.musicplayer.core.model.DownloadStatus
import com.musicplayer.core.model.TrackOrigin
import com.musicplayer.core.model.LyricLine
import com.musicplayer.core.model.LyricsParser
import com.musicplayer.core.model.LyricsSource
import com.musicplayer.core.model.TrackLyrics
import com.musicplayer.core.network.JellyfinClientProvider
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.data.local.EmbeddedLyricsReader
import com.musicplayer.player.PlaybackOkHttpClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

interface LyricsRepository {
    suspend fun getLyrics(trackId: String): TrackLyrics?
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

    private val cacheLock = Any()
    private val memoryCache = object : LinkedHashMap<String, TrackLyrics?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackLyrics?>?): Boolean {
            return size > MAX_MEMORY_CACHE_ENTRIES
        }
    }

    override suspend fun clearCache() {
        synchronized(cacheLock) {
            memoryCache.clear()
        }
        withContext(ioDispatcher) {
            lyricsCacheDao.clearAll()
        }
    }

    override suspend fun getLyrics(trackId: String): TrackLyrics? = withContext(ioDispatcher) {
        synchronized(cacheLock) {
            if (memoryCache.containsKey(trackId)) {
                return@withContext memoryCache[trackId]
            }
        }

        val now = System.currentTimeMillis()
        val isOffline = offlineStateProvider.offlineStatus.value.isOffline
        val persisted = lyricsCacheDao.getByTrackId(trackId)
        if (persisted != null) {
            val decoded = decodeCached(persisted)
            val ttl = if (decoded != null) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS
            val isFresh = (now - persisted.cachedAt) < ttl
            if (isOffline || isFresh) {
                val resolved = decoded ?: fetchFromLocalFile(trackId)
                synchronized(cacheLock) {
                    memoryCache[trackId] = resolved
                }
                return@withContext resolved
            }
        }

        // 1. Prefer Jellyfin Lyrics API when online. Local-only tracks have no server item.
        val isLocalOnly = trackDao.getById(trackId)?.origin == TrackOrigin.LOCAL
        val fromRemote = if (!isOffline && !isLocalOnly) {
            fetchFromJellyfin(trackId)
        } else {
            null
        }

        // 2. Fall back to embedded tags in local MediaStore file
        val resolved = fromRemote ?: fetchFromLocalFile(trackId)

        if (resolved != null || !isOffline) {
            synchronized(cacheLock) {
                memoryCache[trackId] = resolved
            }
            lyricsCacheDao.upsert(encodeCached(trackId, resolved, now))
        }
        resolved
    }

    private fun encodeCached(trackId: String, lyrics: TrackLyrics?, cachedAt: Long): LyricsCacheEntity {
        if (lyrics == null) {
            return LyricsCacheEntity(
                trackId = trackId,
                lyricsJson = null,
                isSynced = false,
                source = LyricsSource.JELLYFIN.name,
                cachedAt = cachedAt,
            )
        }
        val payload = lyrics.lines.map { CachedLyricLineDto(it.text, it.startTimeMs) }
        return LyricsCacheEntity(
            trackId = trackId,
            lyricsJson = json.encodeToString(payload),
            isSynced = lyrics.isSynced,
            source = lyrics.source.name,
            cachedAt = cachedAt,
        )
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

    private fun fetchFromJellyfin(trackId: String): TrackLyrics? {
        val baseUrl = clientProvider.getClient().baseUrl?.trimEnd('/') ?: return null
        val request = Request.Builder()
            .url("$baseUrl/Audio/$trackId/Lyrics")
            .get()
            .build()

        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string()?.takeIf { it.isNotBlank() } ?: return@use null
                val dto = json.decodeFromString<JellyfinLyricsResponseDto>(body)
                JellyfinLyricsMapper.map(dto)
            }
        }.getOrNull()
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
    }
}
