package com.musicplayer.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.musicplayer.core.common.AppResult
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.network.JellyfinClientProvider
import com.musicplayer.data.repository.AuthRepository
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.data.repository.SyncRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface LibrarySyncScheduler {
    fun ensurePeriodicSyncScheduled()
    fun cancelPeriodicSync()
}

@Singleton
class WorkManagerLibrarySyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : LibrarySyncScheduler {

    override fun ensurePeriodicSyncScheduled() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<LibrarySyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .addTag(LibrarySyncWorker.TAG_LIBRARY_SYNC)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            LibrarySyncWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    override fun cancelPeriodicSync() {
        WorkManager.getInstance(context).cancelUniqueWork(LibrarySyncWorker.PERIODIC_WORK_NAME)
    }
}

@HiltWorker
class LibrarySyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val authRepository: AuthRepository,
    private val clientProvider: JellyfinClientProvider,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val syncRepository: SyncRepository,
    private val libraryRepository: LibraryRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (preferencesDataStore.userPreferences.first().offlineModeEnabled) {
            return Result.success()
        }

        if (clientProvider.getClient().accessToken.isNullOrBlank()) {
            authRepository.restoreSession()
        }
        if (clientProvider.getClient().accessToken.isNullOrBlank()) {
            return Result.success()
        }

        syncRepository.flushPendingSyncActions()

        val lastFullSync = libraryRepository.lastFullSyncTimeMs.value
        val needsFullSync = lastFullSync == 0L ||
            (System.currentTimeMillis() - lastFullSync) >= FULL_SYNC_INTERVAL_MS

        val result = if (needsFullSync) {
            libraryRepository.syncLibrary()
        } else {
            libraryRepository.syncQuick(force = true)
        }

        return when (result) {
            is AppResult.Success -> Result.success()
            is AppResult.Error -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "library_periodic_sync"
        const val TAG_LIBRARY_SYNC = "music_player_library_sync"
        private const val FULL_SYNC_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val MAX_RETRIES = 2
    }
}
