package io.saier.overtone.wear.data

import android.content.Context
import android.graphics.Bitmap
import io.saier.overtone.wear.BuildConfig
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearVolumeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Smart Wear OS repository that automatically uses Google Wearable Data Layer when paired with
 * the Overtone phone app, and in debug builds (or when launched with an explicit `mock_jellyfin_url`
 * intent extra) seamlessly falls back to a local mocked Jellyfin server (`http://10.0.2.2:8096`)
 * for standalone Pixel Watch emulator testing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HybridWearRepository(
    context: Context,
    private val explicitMockServerUrl: String? = null,
) : WearCompanionRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataLayerRepo = DataLayerWearRepository(context.applicationContext)
    private var directRepo: DirectJellyfinWearRepository? = null

    private val activeRepoFlow = MutableStateFlow<WearCompanionRepository>(dataLayerRepo)

    override val connectionMode: StateFlow<WearConnectionMode> =
        activeRepoFlow.flatMapLatest { it.connectionMode }
            .stateIn(scope, SharingStarted.Eagerly, WearConnectionMode.SEARCHING_PHONE)

    override val playbackState: StateFlow<WearPlaybackState> =
        activeRepoFlow.flatMapLatest { it.playbackState }
            .stateIn(scope, SharingStarted.Eagerly, WearPlaybackState())

    override val artworkBitmap: StateFlow<Bitmap?> =
        activeRepoFlow.flatMapLatest { it.artworkBitmap }
            .stateIn(scope, SharingStarted.Eagerly, null)

    override val volumeState: StateFlow<WearVolumeState> =
        activeRepoFlow.flatMapLatest { it.volumeState }
            .stateIn(scope, SharingStarted.Eagerly, WearVolumeState())

    override val homeSnapshot: StateFlow<WearHomeSnapshot> =
        activeRepoFlow.flatMapLatest { it.homeSnapshot }
            .stateIn(scope, SharingStarted.Eagerly, WearHomeSnapshot())

    override val librarySnapshot: StateFlow<WearLibrarySnapshot> =
        activeRepoFlow.flatMapLatest { it.librarySnapshot }
            .stateIn(scope, SharingStarted.Eagerly, WearLibrarySnapshot())

    override val catalogSnapshot: StateFlow<WearCatalogSnapshot> =
        activeRepoFlow.flatMapLatest { it.catalogSnapshot }
            .stateIn(scope, SharingStarted.Eagerly, WearCatalogSnapshot())

    override val feedbackMessages: SharedFlow<WearFeedbackMessage> =
        activeRepoFlow.flatMapLatest { it.feedbackMessages }
            .shareIn(scope, SharingStarted.Eagerly, replay = 0)

    override fun start() {
        scope.launch {
            val forcedUrl = explicitMockServerUrl?.takeIf { it.isNotBlank() }
            if (forcedUrl != null) {
                activateDirectMock(forcedUrl)
                return@launch
            }

            dataLayerRepo.start()
            val hasPhone = dataLayerRepo.hasConnectedPhoneNode()
            if (!hasPhone && BuildConfig.DEBUG) {
                val candidate = DirectJellyfinWearRepository(
                    DirectJellyfinWearRepository.EMULATOR_DEFAULT_MOCK_URL,
                )
                if (candidate.pingServer()) {
                    dataLayerRepo.stop()
                    directRepo = candidate
                    activeRepoFlow.value = candidate
                    candidate.start()
                }
            }
        }
    }

    private fun activateDirectMock(url: String) {
        dataLayerRepo.stop()
        val repo = DirectJellyfinWearRepository(url)
        directRepo = repo
        activeRepoFlow.value = repo
        repo.start()
    }

    override fun stop() {
        dataLayerRepo.stop()
        directRepo?.stop()
    }

    override suspend fun requestSync() = activeRepoFlow.value.requestSync()
    override suspend fun togglePlayPause() = activeRepoFlow.value.togglePlayPause()
    override suspend fun skipNext() = activeRepoFlow.value.skipNext()
    override suspend fun skipPrevious() = activeRepoFlow.value.skipPrevious()
    override suspend fun seekTo(positionMs: Long) = activeRepoFlow.value.seekTo(positionMs)
    override suspend fun toggleShuffle() = activeRepoFlow.value.toggleShuffle()
    override suspend fun cycleRepeat() = activeRepoFlow.value.cycleRepeat()
    override suspend fun adjustVolume(delta: Int) = activeRepoFlow.value.adjustVolume(delta)
    override suspend fun setStreamQuality(quality: WearStreamQuality) =
        activeRepoFlow.value.setStreamQuality(quality)
    override suspend fun quickAddToFavorites() = activeRepoFlow.value.quickAddToFavorites()
    override suspend fun loadPlaylistPicker(trackId: String) = activeRepoFlow.value.loadPlaylistPicker(trackId)
    override suspend fun applySaveSelection(
        trackId: String,
        targetFavorite: Boolean,
        targetPlaylistIds: Set<String>,
    ) = activeRepoFlow.value.applySaveSelection(trackId, targetFavorite, targetPlaylistIds)

    override suspend fun loadCollectionTracks(
        kind: WearBrowseKind,
        itemId: String,
        title: String,
    ) = activeRepoFlow.value.loadCollectionTracks(kind, itemId, title)

    override suspend fun playItem(
        kind: WearBrowseKind,
        itemId: String,
        startTrackId: String?,
        shuffle: Boolean,
    ) = activeRepoFlow.value.playItem(kind, itemId, startTrackId, shuffle)
}
