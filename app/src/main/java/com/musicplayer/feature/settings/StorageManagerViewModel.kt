package com.musicplayer.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.data.repository.DownloadRepository
import com.musicplayer.data.repository.LyricsRepository
import com.musicplayer.data.repository.StorageSummary
import com.musicplayer.player.engine.AudioStreamCache
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class CacheSummary(
    val audioStreamCacheBytes: Long = 0L,
    val artworkCacheBytes: Long = 0L,
    val cachedLyricsCount: Int = 0,
) {
    val totalCacheBytes: Long get() = audioStreamCacheBytes + artworkCacheBytes
}

data class StorageManagerUiState(
    val summary: StorageSummary = StorageSummary(),
    val cacheSummary: CacheSummary = CacheSummary(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class StorageManagerViewModel @Inject constructor(
    private val downloadRepository: DownloadRepository,
    private val audioStreamCache: AudioStreamCache,
    private val imageLoader: ImageLoader,
    private val lyricsRepository: LyricsRepository,
    private val lyricsCacheDao: LyricsCacheDao,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val isBusy = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val diskCacheBytes = MutableStateFlow(0L to 0L)

    init {
        refreshCacheSizes()
    }

    private val cacheSummaryFlow = combine(
        diskCacheBytes,
        lyricsCacheDao.observeCachedCount(),
    ) { (audioBytes, artworkBytes), lyricsCount ->
        CacheSummary(
            audioStreamCacheBytes = audioBytes,
            artworkCacheBytes = artworkBytes,
            cachedLyricsCount = lyricsCount,
        )
    }

    val uiState: StateFlow<StorageManagerUiState> = combine(
        downloadRepository.observeStorageSummary(),
        cacheSummaryFlow,
        isBusy,
        statusMessage,
    ) { summary, cacheSummary, busy, status ->
        StorageManagerUiState(
            summary = summary,
            cacheSummary = cacheSummary,
            isBusy = busy,
            statusMessage = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StorageManagerUiState(),
    )

    fun refreshCacheSizes() {
        viewModelScope.launch {
            val sizes = withContext(ioDispatcher) {
                val audioBytes = audioStreamCache.getCacheSizeBytes()
                val artworkBytes = runCatching { imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)
                audioBytes to artworkBytes
            }
            diskCacheBytes.value = sizes
        }
    }

    fun onClearAppCache() {
        viewModelScope.launch {
            isBusy.value = true
            withContext(ioDispatcher) {
                audioStreamCache.clearCache()
                runCatching { imageLoader.memoryCache?.clear() }
                runCatching { imageLoader.diskCache?.clear() }
            }
            lyricsRepository.clearCache()
            refreshCacheSizes()
            statusMessage.value = "Cleared streamed audio, artwork, and lyrics cache."
            isBusy.value = false
        }
    }

    fun onReconcile() {
        viewModelScope.launch {
            isBusy.value = true
            val result = downloadRepository.reconcileDownloads(forceLocalScan = true)
            val parts = buildList {
                if (result.importedLocalCount > 0) {
                    add(
                        "imported ${result.importedLocalCount} local song${if (result.importedLocalCount == 1) "" else "s"}",
                    )
                }
                if (result.removedLocalCount > 0) {
                    add(
                        "removed ${result.removedLocalCount} local entr${if (result.removedLocalCount == 1) "y" else "ies"}",
                    )
                }
                if (result.adoptedExistingCount > 0) {
                    add(
                        "Found ${result.adoptedExistingCount} existing file${if (result.adoptedExistingCount == 1) "" else "s"}",
                    )
                }
                if (result.deduplicatedCount > 0) {
                    add(
                        "removed ${result.deduplicatedCount} duplicate${if (result.deduplicatedCount == 1) "" else "s"}",
                    )
                }
                if (result.removedMissingCount > 0) {
                    add(
                        "cleaned up ${result.removedMissingCount} missing entry${if (result.removedMissingCount == 1) "" else " entries"}",
                    )
                }
            }
            statusMessage.value = if (parts.isNotEmpty()) {
                parts.joinToString(", ") + "."
            } else {
                "All files verified in Music/."
            }
            isBusy.value = false
        }
    }

    fun onDeleteTrack(trackId: String) {
        viewModelScope.launch {
            downloadRepository.forceDeleteTrackDownload(trackId)
        }
    }

    fun onRetryTrack(trackId: String) {
        viewModelScope.launch {
            downloadRepository.retryTrackDownload(trackId)
        }
    }

    fun onCancelTrack(trackId: String) {
        viewModelScope.launch {
            downloadRepository.cancelTrackDownload(trackId)
        }
    }

    fun onClearAllDownloads() {
        viewModelScope.launch {
            isBusy.value = true
            val removed = downloadRepository.clearAllDownloads()
            statusMessage.value = "Removed $removed downloaded file${if (removed == 1) "" else "s"}."
            isBusy.value = false
        }
    }
}
