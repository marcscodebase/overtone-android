package com.musicplayer.data.repository

import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.LyricsCacheDao
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.model.LyricsIndexProgress
import com.musicplayer.core.network.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opt-in, Wi-Fi-only background lyrics indexer. Fetches missing lyrics in throttled batches and
 * keeps the persistent `lyrics_fts` index and the observable [progress] up to date.
 */
@Singleton
class LyricsIndexer @Inject constructor(
    private val lyricsCacheDao: LyricsCacheDao,
    private val lyricsRepository: LyricsRepository,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val networkMonitor: NetworkMonitor,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val workerLock = Any()
    private val lifecycleGeneration = AtomicLong(0L)
    private var pendingStartJob: Job? = null
    private var workerJob: Job? = null

    @Volatile
    private var userPaused = false

    @Volatile
    private var manualStartRequested = false

    private val _progress = MutableStateFlow(LyricsIndexProgress())
    val progress: StateFlow<LyricsIndexProgress> = _progress.asStateFlow()

    init {
        // Ensure upgraded v7 cached lyrics are indexed locally regardless of opt-in/network.
        scope.launch {
            try {
                lyricsRepository.backfillLegacyPlainText()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Best-effort legacy backfill.
            }
        }
        scope.launch {
            try {
                combine(
                    lyricsCacheDao.observeIndexedCount(),
                    lyricsCacheDao.observeEligibleLyricsCount(),
                ) { indexed, eligible -> indexed to eligible }
                    .collect { (indexed, eligible) ->
                        _progress.update { it.copy(indexedCount = indexed, eligibleCount = eligible) }
                    }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Progress observation must never crash the app.
            }
        }
        scope.launch {
            try {
                combine(
                    preferencesDataStore.userPreferences
                        .map { it.backgroundLyricsIndexingEnabled to it.offlineModeEnabled }
                        .distinctUntilChanged(),
                    networkMonitor.networkState,
                ) { (enabled, offlineMode), network -> Triple(enabled, offlineMode, network) }
                    .collect { (enabled, offlineMode, network) ->
                        val canUseNetwork = !offlineMode && network.isConnected && !network.isMetered
                        var shouldShowNetworkPaused = false
                        synchronized(workerLock) {
                            if (!enabled && !manualStartRequested) return@collect
                            if (userPaused) return@collect
                            if (canUseNetwork) {
                                startWorkerLocked()
                            } else {
                                cancelWorkerLocked()
                                shouldShowNetworkPaused = true
                            }
                        }
                        if (shouldShowNetworkPaused) {
                            _progress.update {
                                it.copy(isRunning = false, isPausedForNetwork = true)
                            }
                        }
                    }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Auto-indexing observation must never crash the app.
            }
        }
    }

    fun start() {
        scheduleStart(isManual = true)
    }

    /**
     * Resumes indexing only if `backgroundLyricsIndexingEnabled` is enabled, without pinning
     * `manualStartRequested = true`.
     */
    fun resumeIfEnabled() {
        scheduleStart(isManual = false)
    }

    private fun scheduleStart(isManual: Boolean) {
        val token: Long
        synchronized(workerLock) {
            token = lifecycleGeneration.incrementAndGet()
            pendingStartJob?.cancel()
            if (isManual) {
                userPaused = false
                manualStartRequested = true
            } else {
                userPaused = false
            }
            _progress.update { it.copy(lastError = null) }
            pendingStartJob = scope.launch {
                try {
                    val prefs = preferencesDataStore.userPreferences.first()
                    if (!isManual && !prefs.backgroundLyricsIndexingEnabled) {
                        return@launch
                    }
                    val network = networkMonitor.networkState.value
                    val canUseNetwork = !prefs.offlineModeEnabled &&
                        network.isConnected &&
                        !network.isMetered
                    synchronized(workerLock) {
                        if (lifecycleGeneration.get() != token ||
                            userPaused ||
                            (isManual && !manualStartRequested)
                        ) {
                            return@launch
                        }
                        if (!canUseNetwork) {
                            _progress.update {
                                it.copy(isRunning = false, isPausedForNetwork = true)
                            }
                            return@launch
                        }
                        startWorkerLocked()
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    _progress.update {
                        it.copy(isRunning = false, lastError = "Lyrics indexing failed")
                    }
                }
            }
        }
    }

    fun pause() {
        synchronized(workerLock) {
            lifecycleGeneration.incrementAndGet()
            userPaused = true
            manualStartRequested = false
            pendingStartJob?.cancel()
            pendingStartJob = null
            workerJob?.cancel()
            workerJob = null
        }
        _progress.update { it.copy(isRunning = false, isPausedForNetwork = false) }
    }

    fun stop() {
        pause()
    }

    /** Cancels pending start/worker jobs and waits for them to finish before returning. */
    suspend fun stopAndAwait() {
        val jobsToJoin: List<Job>
        synchronized(workerLock) {
            lifecycleGeneration.incrementAndGet()
            userPaused = true
            manualStartRequested = false
            jobsToJoin = listOfNotNull(pendingStartJob, workerJob)
            pendingStartJob?.cancel()
            pendingStartJob = null
            workerJob?.cancel()
            workerJob = null
        }
        _progress.update { it.copy(isRunning = false, isPausedForNetwork = false) }
        for (job in jobsToJoin) {
            job.join()
        }
    }

    fun clearIndex() {
        val clearToken: Long
        val jobsToJoin: List<Job>
        synchronized(workerLock) {
            clearToken = lifecycleGeneration.incrementAndGet()
            userPaused = true
            manualStartRequested = false
            jobsToJoin = listOfNotNull(pendingStartJob, workerJob)
            pendingStartJob?.cancel()
            pendingStartJob = null
            workerJob?.cancel()
            workerJob = null
        }
        _progress.update {
            it.copy(
                isRunning = false,
                isPausedForNetwork = false,
                lastError = null,
            )
        }
        scope.launch {
            for (job in jobsToJoin) {
                job.join()
            }
            try {
                lyricsRepository.clearCache()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                _progress.update { it.copy(lastError = "Could not clear lyrics index") }
            } finally {
                refreshCounts()
                try {
                    val shouldResume = synchronized(workerLock) {
                        lifecycleGeneration.get() == clearToken
                    }
                    if (shouldResume) {
                        val prefs = preferencesDataStore.userPreferences.first()
                        if (prefs.backgroundLyricsIndexingEnabled &&
                            synchronized(workerLock) { lifecycleGeneration.get() == clearToken }
                        ) {
                            resumeIfEnabled()
                        }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Keep the cleared index; auto-resume will retry on next app start.
                }
            }
        }
    }

    fun refreshCounts() {
        scope.launch {
            try {
                val indexed = lyricsCacheDao.observeIndexedCount().first()
                val eligible = lyricsCacheDao.observeEligibleLyricsCount().first()
                _progress.update {
                    it.copy(indexedCount = indexed, eligibleCount = eligible)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Keep the last known counts.
            }
        }
    }

    private fun startWorker() {
        synchronized(workerLock) {
            startWorkerLocked()
        }
    }

    private fun startWorkerLocked() {
        if (userPaused) return
        if (workerJob?.isActive == true) {
            _progress.update { it.copy(isRunning = true, isPausedForNetwork = false) }
            return
        }
        _progress.update {
            it.copy(
                isRunning = true,
                isPausedForNetwork = false,
                lastError = null,
            )
        }
        workerJob = scope.launch {
            runWorkerLoop()
        }
    }

    private fun cancelWorkerLocked() {
        lifecycleGeneration.incrementAndGet()
        pendingStartJob?.cancel()
        pendingStartJob = null
        workerJob?.cancel()
        workerJob = null
    }

    private suspend fun runWorkerLoop() {
        val myJob = currentCoroutineContext()[Job]
        val failedTrackIds = HashSet<String>()
        try {
            while (currentCoroutineContext().isActive) {
                if (userPaused) return
                val prefs = preferencesDataStore.userPreferences.first()
                if (!prefs.backgroundLyricsIndexingEnabled && !manualStartRequested) return
                val network = networkMonitor.networkState.value
                if (prefs.offlineModeEnabled || !network.isConnected || network.isMetered) {
                    _progress.update {
                        it.copy(isRunning = false, isPausedForNetwork = true)
                    }
                    return
                }

                try {
                    lyricsRepository.backfillLegacyPlainText()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Best effort; fetching still proceeds.
                }

                val staleBefore = System.currentTimeMillis() - NEGATIVE_CACHE_RETRY_MS
                val fetchLimit = (50 + failedTrackIds.size).coerceAtMost(MAX_BATCH_FETCH_LIMIT)
                val pending = lyricsCacheDao.getTrackIdsNeedingLyricsIndex(
                    limit = fetchLimit,
                    staleBefore = staleBefore,
                ).filterNot { it in failedTrackIds }.take(50)
                if (pending.isEmpty()) {
                    manualStartRequested = false
                    _progress.update {
                        it.copy(isRunning = false, isPausedForNetwork = false)
                    }
                    return
                }

                var successCount = 0
                for (trackId in pending) {
                    if (!currentCoroutineContext().isActive || userPaused) return
                    val currentPrefs = preferencesDataStore.userPreferences.first()
                    if (!currentPrefs.backgroundLyricsIndexingEnabled && !manualStartRequested) return
                    val currentNetwork = networkMonitor.networkState.value
                    if (currentPrefs.offlineModeEnabled ||
                        !currentNetwork.isConnected ||
                        currentNetwork.isMetered
                    ) {
                        _progress.update {
                            it.copy(isRunning = false, isPausedForNetwork = true)
                        }
                        return
                    }

                    val success = try {
                        lyricsRepository.fetchAndIndexLyrics(trackId)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (t: Throwable) {
                        _progress.update {
                            it.copy(lastError = t.message ?: "Failed to index lyrics")
                        }
                        false
                    }

                    if (success) {
                        successCount++
                        _progress.update { it.copy(lastError = null) }
                    } else {
                        failedTrackIds += trackId
                    }
                    delay(FETCH_THROTTLE_MS)
                }

                if (successCount == 0) {
                    manualStartRequested = false
                    _progress.update {
                        it.copy(
                            isRunning = false,
                            isPausedForNetwork = false,
                            lastError = it.lastError ?: "Could not index lyrics for some tracks",
                        )
                    }
                    return
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            _progress.update {
                it.copy(
                    isRunning = false,
                    lastError = t.message ?: "Lyrics indexing failed",
                )
            }
        } finally {
            synchronized(workerLock) {
                if (workerJob === myJob) {
                    workerJob = null
                    _progress.update { it.copy(isRunning = false) }
                }
            }
        }
    }

    companion object {
        private const val FETCH_THROTTLE_MS = 250L
        private const val NEGATIVE_CACHE_RETRY_MS = 24L * 60L * 60L * 1000L
        private const val MAX_BATCH_FETCH_LIMIT = 500
    }
}
