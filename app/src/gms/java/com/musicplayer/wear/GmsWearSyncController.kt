package com.musicplayer.wear

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.musicplayer.core.common.AppDispatcher
import com.musicplayer.core.common.ApplicationScope
import com.musicplayer.core.common.Dispatcher
import com.musicplayer.core.database.dao.PlaylistDao
import com.musicplayer.core.database.dao.TrackDao
import com.musicplayer.core.datastore.UserPreferencesDataStore
import com.musicplayer.core.network.OfflineStateProvider
import com.musicplayer.data.repository.LibraryRepository
import com.musicplayer.player.PlaybackController
import dagger.hilt.android.qualifiers.ApplicationContext
import io.saier.overtone.wear.protocol.WearProtocolJson
import io.saier.overtone.wear.protocol.WearProtocolPaths
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@Singleton
class GmsWearSyncController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val offlineStateProvider: OfflineStateProvider,
    private val imageLoader: ImageLoader,
    private val commandProcessor: WearCommandProcessor,
) : WearSyncController {

    private val started = AtomicBoolean(false)
    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }

    @Volatile
    private var lastPublishedArtworkKey: String? = null

    @Volatile
    private var lastPublishedHomeJson: String? = null

    @Volatile
    private var lastPublishedLibraryJson: String? = null

    @Volatile
    private var lastPublishedCatalogJson: String? = null

    @Volatile
    private var lastPlayingState: Boolean = false

    @Volatile
    private var lastAutoLaunchSentAtMs: Long = 0L

    override fun start() {
        if (!started.compareAndSet(false, true)) return

        observePlaybackChanges()
        observeBrowseChanges()
    }

    override fun syncAllNow() {
        appScope.launch(ioDispatcher) {
            pushPlaybackSnapshotNow(forceArtwork = true)
            pushVolumeSnapshotNow()
            pushBrowseSnapshotsNow()
        }
    }

    private fun observePlaybackChanges() {
        val currentTrackIdFlow = playbackController.playbackState
            .map { it.currentTrack?.id }
            .distinctUntilChanged()

        val favoriteFlow = currentTrackIdFlow.flatMapLatest { trackId ->
            if (trackId.isNullOrBlank()) flowOf(false)
            else trackDao.observeIsFavorite(trackId).map { it == true }
        }.distinctUntilChanged()

        val inPlaylistFlow = combine(
            currentTrackIdFlow,
            playlistDao.observeAllTrackIdsInPlaylists().map { it.toSet() },
        ) { trackId, ids ->
            !trackId.isNullOrBlank() && trackId in ids
        }.distinctUntilChanged()

        appScope.launch(ioDispatcher) {
            var lastPushEpochMs = 0L
            var lastPushPosMs = 0L
            combine(
                playbackController.playbackState,
                favoriteFlow,
                inPlaylistFlow,
            ) { state, isFavorite, inAnyPlaylist ->
                Triple(state, isFavorite, inAnyPlaylist)
            }
                .distinctUntilChanged { old, new ->
                    val sameMetadata = old.second == new.second &&
                        old.third == new.third &&
                        old.first.currentTrack?.id == new.first.currentTrack?.id &&
                        old.first.isPlaying == new.first.isPlaying &&
                        old.first.isBuffering == new.first.isBuffering &&
                        old.first.shuffleEnabled == new.first.shuffleEnabled &&
                        old.first.repeatMode == new.first.repeatMode &&
                        old.first.streamQualitySelection == new.first.streamQualitySelection &&
                        old.first.durationMs == new.first.durationMs
                    if (!sameMetadata) return@distinctUntilChanged false

                    val nowMs = System.currentTimeMillis()
                    val elapsedMs = (nowMs - lastPushEpochMs).coerceAtLeast(0L)
                    val expectedPosMs = if (new.first.isPlaying) lastPushPosMs + elapsedMs else lastPushPosMs
                    val seekDeltaMs = kotlin.math.abs(new.first.positionMs - expectedPosMs)
                    // Only push on real seek (>2s jump) or 15s drift-correction heartbeat
                    seekDeltaMs < 2_000L && elapsedMs < 15_000L
                }
                .collect { (state, isFavorite, inAnyPlaylist) ->
                    lastPushEpochMs = System.currentTimeMillis()
                    lastPushPosMs = state.positionMs
                    val wearState = WearSnapshotMapper.toWearPlaybackState(
                        state = state,
                        isFavoriteOverride = isFavorite,
                        inAnyPlaylist = inAnyPlaylist,
                    )
                    val encoded = WearProtocolJson.encode(wearState)
                    putJsonDataItem(
                        path = WearProtocolPaths.DATA_PLAYBACK_STATE,
                        jsonPayload = encoded,
                        urgent = true,
                    )
                    // Instant low-latency message push directly to connected watch(es)
                    sendFastMessageToWatches(
                        path = WearProtocolPaths.DATA_PLAYBACK_STATE,
                        payload = encoded.encodeToByteArray(),
                    )

                    val becamePlaying = !lastPlayingState && state.isPlaying && state.currentTrack != null
                    lastPlayingState = state.isPlaying
                    if (becamePlaying) {
                        val now = System.currentTimeMillis()
                        if (now - lastAutoLaunchSentAtMs > AUTO_LAUNCH_COOLDOWN_MS) {
                            lastAutoLaunchSentAtMs = now
                            sendFastMessageToWatches(
                                path = WearProtocolPaths.CMD_AUTO_LAUNCH,
                                payload = encoded.encodeToByteArray(),
                            )
                        }
                    }

                    maybePublishArtwork(
                        artworkKey = wearState.artworkKey,
                        artworkUrl = wearState.artworkUrl,
                        force = false,
                    )
                    pushVolumeSnapshotNow()
                }
        }
    }

    private fun observeBrowseChanges() {
        appScope.launch(ioDispatcher) {
            combine(
                libraryRepository.observeAllTracks(),
                libraryRepository.observeAllAlbums(),
                libraryRepository.observeAllArtists(),
                libraryRepository.observeAllPlaylists(),
                preferencesDataStore.userPreferences.map { it.pinnedLibraryKeys }.distinctUntilChanged(),
            ) { tracks, albums, artists, playlists, pinnedKeys ->
                BrowseInput(tracks, albums, artists, playlists, pinnedKeys)
            }
                // Debounce Room churn (e.g. playCount updates) so large browse payloads never
                // clog the Bluetooth link during interactive playback control!
                .debounce(BROWSE_SYNC_DEBOUNCE_MS)
                .collect { input ->
                    publishBrowseSnapshotsIfChanged(input, force = false)
                }
        }
    }

    private suspend fun publishBrowseSnapshotsIfChanged(input: BrowseInput, force: Boolean) {
        val isOffline = offlineStateProvider.offlineStatus.value.isOffline
        val recentTimestamps = computeRecentPlaylistTimestamps(input.playlists)

        val homeJson = WearProtocolJson.encode(
            WearSnapshotMapper.toWearHomeSnapshot(
                allTracks = input.tracks,
                allAlbums = input.albums,
                allArtists = input.artists,
                playlists = input.playlists,
                pinnedKeys = input.pinnedKeys,
                isOffline = isOffline,
                nowEpochMs = 0L,
            ),
        )
        val libraryJson = WearProtocolJson.encode(
            WearSnapshotMapper.toWearLibrarySnapshot(
                allTracks = input.tracks,
                allAlbums = input.albums,
                allArtists = input.artists,
                playlists = input.playlists,
                playlistRecentTimestamps = recentTimestamps,
                pinnedKeys = input.pinnedKeys,
                nowEpochMs = 0L,
            ),
        )
        val catalogJson = WearProtocolJson.encode(
            WearSnapshotMapper.toWearCatalogSnapshot(
                allAlbums = input.albums,
                allArtists = input.artists,
                playlists = input.playlists,
                allTracks = input.tracks,
                nowEpochMs = 0L,
            ),
        )

        if (force || homeJson != lastPublishedHomeJson) {
            lastPublishedHomeJson = homeJson
            putJsonDataItem(WearProtocolPaths.DATA_HOME_SNAPSHOT, homeJson, urgent = false)
        }
        if (force || libraryJson != lastPublishedLibraryJson) {
            lastPublishedLibraryJson = libraryJson
            putJsonDataItem(WearProtocolPaths.DATA_LIBRARY_SNAPSHOT, libraryJson, urgent = false)
        }
        if (force || catalogJson != lastPublishedCatalogJson) {
            lastPublishedCatalogJson = catalogJson
            putJsonDataItem(WearProtocolPaths.DATA_CATALOG_SNAPSHOT, catalogJson, urgent = false)
        }
    }

    private suspend fun pushPlaybackSnapshotNow(forceArtwork: Boolean) {
        val state = playbackController.playbackState.value
        val trackId = state.currentTrack?.id
        val isFavorite = if (trackId.isNullOrBlank()) {
            false
        } else {
            trackDao.observeIsFavorite(trackId).first() == true
        }
        val inAnyPlaylist = if (trackId.isNullOrBlank()) {
            false
        } else {
            trackId in playlistDao.observeAllTrackIdsInPlaylists().first()
        }
        val wearState = WearSnapshotMapper.toWearPlaybackState(
            state = state,
            isFavoriteOverride = isFavorite,
            inAnyPlaylist = inAnyPlaylist,
        )
        putJsonDataItem(
            path = WearProtocolPaths.DATA_PLAYBACK_STATE,
            jsonPayload = WearProtocolJson.encode(wearState),
        )
        maybePublishArtwork(wearState.artworkKey, wearState.artworkUrl, force = forceArtwork)
    }

    private suspend fun pushVolumeSnapshotNow() {
        val volume = commandProcessor.currentVolumeState()
        putJsonDataItem(
            path = WearProtocolPaths.DATA_VOLUME_STATE,
            jsonPayload = WearProtocolJson.encode(volume),
        )
    }

    private suspend fun pushBrowseSnapshotsNow() {
        val tracks = libraryRepository.observeAllTracks().first()
        val albums = libraryRepository.observeAllAlbums().first()
        val artists = libraryRepository.observeAllArtists().first()
        val playlists = libraryRepository.observeAllPlaylists().first()
        val pinnedKeys = preferencesDataStore.userPreferences.first().pinnedLibraryKeys
        publishBrowseSnapshotsIfChanged(
            BrowseInput(tracks, albums, artists, playlists, pinnedKeys),
            force = true,
        )
    }

    private suspend fun computeRecentPlaylistTimestamps(
        playlists: List<com.musicplayer.core.model.Playlist>,
    ): Map<String, Long> {
        val map = mutableMapOf<String, Long>()
        for (playlist in playlists) {
            val tracks = libraryRepository.observePlaylistTracks(playlist.id).first()
            val maxPlayed = tracks.maxOfOrNull { it.lastPlayedAt ?: 0L } ?: 0L
            if (maxPlayed > 0L) {
                map[playlist.id] = maxPlayed
            }
        }
        return map
    }

    private suspend fun maybePublishArtwork(
        artworkKey: String?,
        artworkUrl: String?,
        force: Boolean,
    ) {
        if (artworkKey.isNullOrBlank() || artworkUrl.isNullOrBlank()) return
        if (!force && artworkKey == lastPublishedArtworkKey) return

        val bytes = loadCompressedArtworkJpeg(artworkUrl) ?: return
        runCatching {
            val request = PutDataMapRequest.create(WearProtocolPaths.DATA_PLAYBACK_ARTWORK).apply {
                dataMap.putString(WearProtocolPaths.KEY_ARTWORK_KEY, artworkKey)
                dataMap.putAsset(WearProtocolPaths.KEY_ARTWORK_ASSET, Asset.createFromBytes(bytes))
                dataMap.putLong(WearProtocolPaths.KEY_UPDATED_AT, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            dataClient.putDataItem(request).await()
            lastPublishedArtworkKey = artworkKey
        }.onFailure { err ->
            Log.w(TAG, "Failed to publish Wear artwork", err)
        }
    }

    private suspend fun loadCompressedArtworkJpeg(url: String): ByteArray? = withContext(ioDispatcher) {
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(ARTWORK_MAX_PX, ARTWORK_MAX_PX)
                .build()
            val result = imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
            val bitmap = result.image.toBitmap()
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            }
        }.getOrNull()
    }

    private suspend fun putJsonDataItem(
        path: String,
        jsonPayload: String,
        urgent: Boolean = true,
    ) {
        runCatching {
            val request = PutDataMapRequest.create(path).apply {
                dataMap.putString(WearProtocolPaths.KEY_PAYLOAD_JSON, jsonPayload)
                dataMap.putLong(WearProtocolPaths.KEY_UPDATED_AT, System.currentTimeMillis())
            }.asPutDataRequest().apply {
                if (urgent) setUrgent()
            }
            dataClient.putDataItem(request).await()
        }.onFailure { err ->
            Log.d(TAG, "Wear Data Layer sync skipped for $path: ${err.message}")
        }
    }

    private suspend fun sendFastMessageToWatches(path: String, payload: ByteArray) {
        runCatching {
            val nodes = nodeClient.connectedNodes.await()
            for (node in nodes) {
                runCatching { messageClient.sendMessage(node.id, path, payload).await() }
            }
        }
    }

    private data class BrowseInput(
        val tracks: List<com.musicplayer.core.model.Track>,
        val albums: List<com.musicplayer.core.model.Album>,
        val artists: List<com.musicplayer.core.model.Artist>,
        val playlists: List<com.musicplayer.core.model.Playlist>,
        val pinnedKeys: List<String>,
    )

    companion object {
        private const val TAG = "GmsWearSyncController"
        private const val ARTWORK_MAX_PX = 360
        private const val BROWSE_SYNC_DEBOUNCE_MS = 3_000L
        private const val AUTO_LAUNCH_COOLDOWN_MS = 12_000L
    }
}
