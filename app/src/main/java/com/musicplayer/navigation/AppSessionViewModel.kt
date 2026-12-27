package com.musicplayer.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.AuthSession
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.core.network.wireguard.WireGuardTunnelManager
import com.musicplayer.data.repository.AuthRepository
import com.musicplayer.data.repository.DownloadRepository
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.SyncRepository
import com.musicplayer.data.worker.LibrarySyncScheduler
import com.musicplayer.data.worker.OfflineSyncScheduler
import com.musicplayer.data.worker.PlaylistSyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppSessionState {
    data object Loading : AppSessionState
    data object Unauthenticated : AppSessionState
    data class Authenticated(val session: AuthSession) : AppSessionState
}

@HiltViewModel
class AppSessionViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val downloadRepository: DownloadRepository,
    private val libraryRepository: LibraryRepository,
    private val syncRepository: SyncRepository,
    private val playlistDao: PlaylistDao,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val offlineStateProvider: OfflineStateProvider,
    private val wireGuardTunnelManager: WireGuardTunnelManager,
    private val offlineSyncScheduler: OfflineSyncScheduler,
    private val playlistSyncScheduler: PlaylistSyncScheduler,
    private val librarySyncScheduler: LibrarySyncScheduler,
) : ViewModel() {

    private val _sessionState = MutableStateFlow<AppSessionState>(AppSessionState.Loading)
    val sessionState: StateFlow<AppSessionState> = _sessionState.asStateFlow()

    private val _artworkRetrySignal = MutableStateFlow(0)
    val artworkRetrySignal: StateFlow<Int> = _artworkRetrySignal.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                authRepository.restoreSession()
                authRepository.session.collectLatest { session ->
                    if (session != null) {
                        _sessionState.value = AppSessionState.Authenticated(session)
                        try {
                            librarySyncScheduler.ensurePeriodicSyncScheduled()
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Throwable) {
                            // Periodic sync scheduling is best-effort.
                        }
                        launch {
                            try {
                                downloadRepository.reconcileDownloads()
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Throwable) {
                                // Local media reconciliation is best-effort.
                            }
                        }
                        // Ensure the catalog is authoritative before local-only Music/ import runs.
                        if (libraryRepository.lastFullSyncTimeMs.value == 0L) {
                            launch {
                                try {
                                    libraryRepository.syncLibrary()
                                } catch (cancellation: CancellationException) {
                                    throw cancellation
                                } catch (_: Throwable) {
                                    // Sync failures are surfaced through the UI state.
                                }
                            }
                        }

                        // React to offline -> online transitions with an immediate flush + fast/full sync
                        launch {
                            try {
                                var wasOffline = false
                                offlineStateProvider.offlineStatus
                                    .map { it.isOffline }
                                    .distinctUntilChanged()
                                    .collect { isOffline ->
                                        try {
                                            if (!isOffline) {
                                                if (wasOffline) {
                                                    _artworkRetrySignal.value += 1
                                                }
                                                offlineSyncScheduler.scheduleFlush()
                                                val autoSyncPlaylists = playlistDao.getAutoSyncPlaylists()
                                                if (autoSyncPlaylists.isNotEmpty()) {
                                                    val wifiOnly = preferencesDataStore.userPreferences.first().wifiOnlyDownloads
                                                    playlistSyncScheduler.ensurePeriodicSyncScheduled(wifiOnly)
                                                    playlistSyncScheduler.syncAllAutoSyncPlaylistsNow()
                                                }
                                                if (wasOffline) {
                                                    launch { syncOnConnectivityOrRouteReady() }
                                                }
                                            }
                                            wasOffline = isOffline
                                        } catch (cancellation: CancellationException) {
                                            throw cancellation
                                        } catch (_: Throwable) {
                                            // Keep observing connectivity even if one transition fails.
                                        }
                                    }
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Throwable) {
                                // Connectivity observation must never crash the app.
                            }
                        }

                        // React whenever WireGuard or Direct-LAN routing settles (especially critical
                        // on mobile networks after app launch or Wi-Fi <-> Cellular handoff).
                        launch {
                            try {
                                wireGuardTunnelManager.routingReadyGeneration
                                    .drop(1)
                                    .collect {
                                        _artworkRetrySignal.value += 1
                                        if (!offlineStateProvider.offlineStatus.value.isOffline) {
                                            launch { syncOnConnectivityOrRouteReady() }
                                        }
                                    }
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Throwable) {
                                // Routing observation must never crash the app.
                            }
                        }
                    } else {
                        _sessionState.value = AppSessionState.Unauthenticated
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Fall back to the unauthenticated screen instead of terminating the process.
                _sessionState.value = AppSessionState.Unauthenticated
            }
        }
    }

    /**
     * Triggered whenever the app returns to the foreground (`ON_RESUME`).
     * Runs a fast playlists/favorites/recents sync (throttled to 20s), or a full authoritative
     * library sync when the last full sync is older than 15 minutes.
     */
    fun onAppForegrounded() {
        if (_sessionState.value !is AppSessionState.Authenticated) return
        if (offlineStateProvider.offlineStatus.value.isOffline) return

        viewModelScope.launch {
            try {
                val lastFull = libraryRepository.lastFullSyncTimeMs.value
                // The very first foreground pass must perform a full sync; otherwise the catalog
                // stays partial and local Music/ import cannot safely run.
                val isFullStale = lastFull == 0L ||
                    (System.currentTimeMillis() - lastFull) >= FULL_SYNC_STALE_MS
                if (isFullStale) {
                    libraryRepository.syncLibrary()
                } else {
                    libraryRepository.syncQuick(force = false)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Foreground sync is best-effort; errors are surfaced by the UI flows.
            }
        }
    }

    private suspend fun syncOnConnectivityOrRouteReady() {
        try {
            syncRepository.flushPendingSyncActions()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // Outbox flush is retried on the next transition.
        }
        try {
            val lastFull = libraryRepository.lastFullSyncTimeMs.value
            val needsFull = lastFull == 0L ||
                (System.currentTimeMillis() - lastFull) >= FULL_SYNC_STALE_MS
            if (needsFull) {
                libraryRepository.syncLibrary()
            } else {
                libraryRepository.syncQuick(force = true)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // Sync failures are surfaced through the UI state.
        }
    }

    companion object {
        private const val FULL_SYNC_STALE_MS = 15L * 60L * 1000L // 15 minutes
    }
}
