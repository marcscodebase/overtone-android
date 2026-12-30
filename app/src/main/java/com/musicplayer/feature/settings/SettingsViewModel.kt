package com.musicplayer.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.core.common.AppResult
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.datastore.WireGuardConfigStore
import com.musicplayer.core.model.AppThemeMode
import com.musicplayer.core.model.AuthSession
import com.musicplayer.core.model.BitPerfectStatus
import com.musicplayer.core.model.CellularBitrateCap
import com.musicplayer.core.model.DownloadQuality
import com.musicplayer.core.model.LyricsIndexProgress
import com.musicplayer.core.model.Mp3Bitrate
import com.musicplayer.core.model.ReplayGainMode
import com.musicplayer.core.model.UserPreferences
import com.musicplayer.core.model.WireGuardConfig
import com.musicplayer.core.model.WireGuardRuntimeStatus
import com.musicplayer.core.network.wireguard.WireGuardTunnelManager
import com.musicplayer.data.repository.AuthRepository
import com.musicplayer.data.repository.DownloadRepository
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.LyricsIndexer
import com.musicplayer.data.repository.SyncRepository
import com.musicplayer.data.worker.OfflineSyncScheduler
import com.musicplayer.data.worker.PlaylistSyncScheduler
import com.musicplayer.player.PlaybackController
import com.musicplayer.player.engine.UsbBitPerfectController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val session: AuthSession? = null,
    val preferences: UserPreferences = UserPreferences(),
    val bitPerfectStatus: BitPerfectStatus = BitPerfectStatus(),
    val wireGuardConfig: WireGuardConfig? = null,
    val wireGuardStatus: WireGuardRuntimeStatus = WireGuardRuntimeStatus(),
    val downloadedCount: Int = 0,
    val downloadedBytes: Long = 0L,
    val pendingSyncCount: Int = 0,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val lyricsIndexProgress: LyricsIndexProgress = LyricsIndexProgress(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val libraryRepository: LibraryRepository,
    downloadRepository: DownloadRepository,
    private val syncRepository: SyncRepository,
    private val offlineSyncScheduler: OfflineSyncScheduler,
    private val playlistDao: PlaylistDao,
    private val playlistSyncScheduler: PlaylistSyncScheduler,
    private val preferencesDataStore: UserPreferencesDataStore,
    wireGuardConfigStore: WireGuardConfigStore,
    wireGuardTunnelManager: WireGuardTunnelManager,
    usbBitPerfectController: UsbBitPerfectController,
    private val playbackController: PlaybackController,
    private val lyricsIndexer: LyricsIndexer,
) : ViewModel() {

    private val isSyncing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val syncMeta = combine(
        syncRepository.observePendingSyncCount(),
        isSyncing,
        statusMessage,
    ) { pending, syncing, status ->
        Triple(pending, syncing, status)
    }

    private val wireGuardAndBitPerfectMeta = combine(
        wireGuardConfigStore.config,
        wireGuardTunnelManager.status,
        usbBitPerfectController.status,
    ) { cfg, runtime, bitPerfect -> Triple(cfg, runtime, bitPerfect) }

    private val syncMetaAndLyricsProgress = combine(
        syncMeta,
        lyricsIndexer.progress,
    ) { sync, lyricsProgress -> sync to lyricsProgress }

    val uiState: StateFlow<SettingsUiState> = combine(
        authRepository.session,
        preferencesDataStore.userPreferences,
        downloadRepository.observeStorageSummary(),
        syncMetaAndLyricsProgress,
        wireGuardAndBitPerfectMeta,
    ) { session, prefs, storage, (sync, lyricsProgress), (wgConfig, wgStatus, bitPerfect) ->
        val (pendingCount, syncing, status) = sync
        SettingsUiState(
            session = session,
            preferences = prefs,
            bitPerfectStatus = bitPerfect,
            wireGuardConfig = wgConfig,
            wireGuardStatus = wgStatus,
            downloadedCount = storage.completedCount,
            downloadedBytes = storage.totalBytes,
            pendingSyncCount = pendingCount,
            isSyncing = syncing,
            statusMessage = status,
            lyricsIndexProgress = lyricsProgress,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            bitPerfectStatus = BitPerfectStatus(isSupportedByOs = usbBitPerfectController.isSupportedByOs),
        ),
    )

    init {
        lyricsIndexer.refreshCounts()
    }

    fun onToggleOfflineMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setOfflineModeEnabled(enabled)
            if (!enabled) {
                offlineSyncScheduler.scheduleFlush()
            }
        }
    }

    fun onToggleLeftHandedMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setLeftHandedMode(enabled)
        }
    }

    fun onToggleAutoplay(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAutoplayEnabled(enabled)
        }
    }

    fun onSelectAppearanceMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesDataStore.setAppearanceMode(mode)
        }
    }

    fun onFlushPendingSync() {
        viewModelScope.launch {
            val flushed = syncRepository.flushPendingSyncActions()
            statusMessage.value = if (flushed > 0) {
                "Synced $flushed offline change${if (flushed == 1) "" else "s"} to Jellyfin"
            } else {
                "Scheduled offline sync when connected"
            }
            if (flushed == 0) {
                offlineSyncScheduler.scheduleFlush()
            }
        }
    }

    fun onSelectCellularBitrateCap(cap: CellularBitrateCap) {
        viewModelScope.launch {
            preferencesDataStore.setCellularBitrateCap(cap)
        }
    }

    fun onSelectLowQualityBitrate(bitrate: Mp3Bitrate) {
        viewModelScope.launch {
            preferencesDataStore.setLowQualityBitrate(bitrate)
        }
    }

    fun onToggleAutoMatchOutputQuality(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAutoMatchOutputQuality(enabled)
        }
    }

    fun onToggleBitPerfectUsbAudio(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setBitPerfectUsbAudio(enabled)
        }
    }

    fun onSelectDefaultDownloadQuality(quality: DownloadQuality) {
        viewModelScope.launch {
            preferencesDataStore.setDefaultDownloadQuality(quality)
        }
    }

    fun onToggleWifiOnlyDownloads(wifiOnly: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setWifiOnlyDownloads(wifiOnly)
            if (playlistDao.getAutoSyncPlaylists().isNotEmpty()) {
                playlistSyncScheduler.ensurePeriodicSyncScheduled(wifiOnly)
            }
        }
    }

    fun onToggleAskDownloadQuality(askEachTime: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAskDownloadQualityEachTime(askEachTime)
        }
    }

    fun onSelectReplayGainMode(mode: ReplayGainMode) {
        viewModelScope.launch {
            preferencesDataStore.setReplayGainMode(mode)
        }
    }

    fun onSetReplayGainPreampDb(preampDb: Float) {
        viewModelScope.launch {
            preferencesDataStore.setReplayGainPreampDb(preampDb)
        }
    }

    fun onSyncLibrary() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            statusMessage.value = null
            statusMessage.value = when (val result = libraryRepository.syncLibrary()) {
                is AppResult.Success -> "Library synced successfully"
                is AppResult.Error -> result.error.message
            }
            isSyncing.value = false
        }
    }

    fun onToggleBackgroundLyricsIndexing(enabled: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setBackgroundLyricsIndexingEnabled(enabled)
            if (enabled) {
                lyricsIndexer.start()
            } else {
                lyricsIndexer.pause()
            }
        }
    }

    fun onToggleLyricsIndexer() {
        if (lyricsIndexer.progress.value.isRunning) {
            lyricsIndexer.pause()
        } else {
            lyricsIndexer.start()
        }
    }

    fun onClearLyricsIndex() {
        lyricsIndexer.clearIndex()
    }

    fun onSignOut() {
        viewModelScope.launch {
            lyricsIndexer.stop()
            playbackController.stopAndClear()
            authRepository.logout()
        }
    }
}
