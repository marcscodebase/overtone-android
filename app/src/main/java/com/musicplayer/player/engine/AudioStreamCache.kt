package com.musicplayer.player.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bounded LRU disk cache for streamed Jellyfin audio (both direct-play tracks and HLS segments).
 *
 * Keeps recently streamed tracks hot across replays, seeks, and brief cellular drops without
 * duplicating files already saved in `Music/Overtone/` (local `content://` URIs bypass HTTP
 * `CacheDataSource` automatically via `DefaultDataSource`).
 */
@OptIn(UnstableApi::class)
@Singleton
class AudioStreamCache @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val cacheDir: File = File(context.cacheDir, CACHE_DIR_NAME)

    val cache: SimpleCache by lazy {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            StandaloneDatabaseProvider(context),
        )
    }

    fun getCacheSizeBytes(): Long {
        if (!cacheDir.exists()) return 0L
        return runCatching { cache.cacheSpace }.getOrElse { directorySizeBytes(cacheDir) }
    }

    fun clearCache() {
        runCatching {
            val keys = cache.keys.toList()
            for (key in keys) {
                cache.removeResource(key)
            }
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    companion object {
        private const val CACHE_DIR_NAME = "audio_stream_cache"
        const val MAX_CACHE_BYTES = 300L * 1024L * 1024L // 300 MB LRU stream cache
    }
}
