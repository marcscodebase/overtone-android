package io.saier.overtone.wear.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import io.saier.overtone.wear.protocol.WearApplySaveSelectionCommand
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksRequest
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlayItemCommand
import io.saier.overtone.wear.protocol.WearPlaybackAction
import io.saier.overtone.wear.protocol.WearPlaybackCommand
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistPickerRequest
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearProtocolJson
import io.saier.overtone.wear.protocol.WearProtocolPaths
import io.saier.overtone.wear.protocol.WearQuickFavoriteCommand
import io.saier.overtone.wear.protocol.WearSetQualityCommand
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearVolumeState
import io.saier.overtone.wear.protocol.WearVolumeStepCommand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Production Wear OS companion transport backed by Google Play Services Wearable Data Layer.
 */
class DataLayerWearRepository(
    private val context: Context,
) : WearCompanionRepository,
    DataClient.OnDataChangedListener,
    MessageClient.OnMessageReceivedListener,
    CapabilityClient.OnCapabilityChangedListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }
    private val capabilityClient by lazy { Wearable.getCapabilityClient(context) }

    private val _connectionMode = MutableStateFlow(WearConnectionMode.SEARCHING_PHONE)
    override val connectionMode: StateFlow<WearConnectionMode> = _connectionMode.asStateFlow()

    private val _playbackState = MutableStateFlow(WearPlaybackState())
    override val playbackState: StateFlow<WearPlaybackState> = _playbackState.asStateFlow()

    private val _artworkBitmap = MutableStateFlow<Bitmap?>(null)
    override val artworkBitmap: StateFlow<Bitmap?> = _artworkBitmap.asStateFlow()

    private val _volumeState = MutableStateFlow(WearVolumeState())
    override val volumeState: StateFlow<WearVolumeState> = _volumeState.asStateFlow()

    private val _homeSnapshot = MutableStateFlow(WearHomeSnapshot())
    override val homeSnapshot: StateFlow<WearHomeSnapshot> = _homeSnapshot.asStateFlow()

    private val _librarySnapshot = MutableStateFlow(WearLibrarySnapshot())
    override val librarySnapshot: StateFlow<WearLibrarySnapshot> = _librarySnapshot.asStateFlow()

    private val _catalogSnapshot = MutableStateFlow(WearCatalogSnapshot())
    override val catalogSnapshot: StateFlow<WearCatalogSnapshot> = _catalogSnapshot.asStateFlow()

    private val _feedbackMessages = MutableSharedFlow<WearFeedbackMessage>(extraBufferCapacity = 8)
    override val feedbackMessages: SharedFlow<WearFeedbackMessage> = _feedbackMessages.asSharedFlow()

    private val pendingPlaylistPickers = ConcurrentHashMap<String, CompletableDeferred<WearPlaylistPickerSnapshot>>()
    private val pendingCollectionTracks = ConcurrentHashMap<String, CompletableDeferred<WearCollectionTracksResponse>>()

    @Volatile
    private var lastArtworkKey: String? = null

    @Volatile
    private var isRegistered = false

    override fun start() {
        if (isRegistered) return
        isRegistered = true
        runCatching {
            dataClient.addListener(this)
            messageClient.addListener(this)
            capabilityClient.addListener(this, WearProtocolPaths.CAPABILITY_PHONE_APP)
        }.onFailure { err ->
            Log.w(TAG, "Unable to register Wearable listeners", err)
        }
        scope.launch {
            loadInitialDataItems()
            requestSync()
        }
    }

    override fun stop() {
        if (!isRegistered) return
        isRegistered = false
        runCatching {
            dataClient.removeListener(this)
            messageClient.removeListener(this)
            capabilityClient.removeListener(this, WearProtocolPaths.CAPABILITY_PHONE_APP)
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (capabilityInfo.nodes.isNotEmpty()) {
            scope.launch { requestSync() }
        }
    }

    suspend fun hasConnectedPhoneNode(): Boolean = resolvePhoneNodeId() != null

    override suspend fun requestSync() {
        val nodeId = resolvePhoneNodeId()
        if (nodeId == null) {
            _connectionMode.value = WearConnectionMode.SEARCHING_PHONE
            return
        }
        _connectionMode.value = WearConnectionMode.PHONE_CONNECTED
        sendRawMessage(nodeId, WearProtocolPaths.CMD_SYNC_ALL, ByteArray(0))
    }

    override suspend fun togglePlayPause() {
        val current = _playbackState.value
        if (current.hasActiveTrack) {
            val now = System.currentTimeMillis()
            _playbackState.value = current.copy(
                isPlaying = !current.isPlaying,
                positionMs = current.interpolatedPositionMs(now),
                positionUpdatedAtEpochMs = now,
            )
        }
        sendPlaybackAction(WearPlaybackAction.TOGGLE_PLAY_PAUSE)
    }
    override suspend fun skipNext() = sendPlaybackAction(WearPlaybackAction.NEXT)
    override suspend fun skipPrevious() = sendPlaybackAction(WearPlaybackAction.PREVIOUS)
    override suspend fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _playbackState.value.durationMs.coerceAtLeast(0L))
        _playbackState.value = _playbackState.value.copy(
            positionMs = clamped,
            positionUpdatedAtEpochMs = System.currentTimeMillis(),
        )
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_PLAYBACK,
            WearProtocolJson.encodeToBytes(
                WearPlaybackCommand(action = WearPlaybackAction.SEEK, seekPositionMs = clamped),
            ),
        )
    }
    override suspend fun toggleShuffle() = sendPlaybackAction(WearPlaybackAction.TOGGLE_SHUFFLE)
    override suspend fun cycleRepeat() = sendPlaybackAction(WearPlaybackAction.CYCLE_REPEAT)

    override suspend fun adjustVolume(delta: Int) {
        val nodeId = resolvePhoneNodeId() ?: return
        val current = _volumeState.value
        val next = (current.current + delta).coerceIn(0, current.max)
        _volumeState.value = current.copy(current = next)
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_VOLUME_STEP,
            WearProtocolJson.encodeToBytes(WearVolumeStepCommand(delta)),
        )
    }

    override suspend fun setStreamQuality(quality: WearStreamQuality) {
        _playbackState.value = _playbackState.value.copy(streamQuality = quality)
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_SET_QUALITY,
            WearProtocolJson.encodeToBytes(WearSetQualityCommand(quality)),
        )
    }

    override suspend fun quickAddToFavorites() {
        val trackId = _playbackState.value.trackId ?: return
        _playbackState.value = _playbackState.value.copy(isFavorite = true)
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_QUICK_FAVORITE,
            WearProtocolJson.encodeToBytes(WearQuickFavoriteCommand(trackId)),
        )
    }

    override suspend fun loadPlaylistPicker(trackId: String): WearPlaylistPickerSnapshot? {
        val nodeId = resolvePhoneNodeId() ?: return null
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<WearPlaylistPickerSnapshot>()
        pendingPlaylistPickers[requestId] = deferred
        return try {
            sendRawMessage(
                nodeId,
                WearProtocolPaths.CMD_GET_PLAYLIST_PICKER,
                WearProtocolJson.encodeToBytes(WearPlaylistPickerRequest(requestId, trackId)),
            )
            withTimeoutOrNull(RPC_TIMEOUT_MS) { deferred.await() }
        } finally {
            pendingPlaylistPickers.remove(requestId)
        }
    }

    override suspend fun applySaveSelection(
        trackId: String,
        targetFavorite: Boolean,
        targetPlaylistIds: Set<String>,
    ) {
        _playbackState.value = _playbackState.value.copy(
            isFavorite = targetFavorite,
            inAnyPlaylist = targetPlaylistIds.isNotEmpty(),
        )
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_APPLY_SAVE_SELECTION,
            WearProtocolJson.encodeToBytes(
                WearApplySaveSelectionCommand(
                    trackId = trackId,
                    targetFavorite = targetFavorite,
                    targetPlaylistIds = targetPlaylistIds.toList(),
                ),
            ),
        )
    }

    override suspend fun loadCollectionTracks(
        kind: WearBrowseKind,
        itemId: String,
        title: String,
    ): WearCollectionTracksResponse {
        val nodeId = resolvePhoneNodeId()
            ?: return WearCollectionTracksResponse(
                requestId = "",
                kind = kind,
                itemId = itemId,
                title = title,
            )
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<WearCollectionTracksResponse>()
        pendingCollectionTracks[requestId] = deferred
        return try {
            sendRawMessage(
                nodeId,
                WearProtocolPaths.CMD_GET_COLLECTION_TRACKS,
                WearProtocolJson.encodeToBytes(
                    WearCollectionTracksRequest(requestId, kind, itemId, title),
                ),
            )
            withTimeoutOrNull(RPC_TIMEOUT_MS) { deferred.await() }
                ?: WearCollectionTracksResponse(requestId, kind, itemId, title)
        } finally {
            pendingCollectionTracks.remove(requestId)
        }
    }

    override suspend fun playItem(
        kind: WearBrowseKind,
        itemId: String,
        startTrackId: String?,
        shuffle: Boolean,
    ) {
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_PLAY_ITEM,
            WearProtocolJson.encodeToBytes(WearPlayItemCommand(kind, itemId, startTrackId, shuffle)),
        )
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val items = mutableListOf<DataItem>()
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED) {
                items += event.dataItem.freeze()
            }
        }
        scope.launch {
            items.forEach { processDataItem(it) }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            WearProtocolPaths.DATA_PLAYBACK_STATE -> {
                val state = WearProtocolJson.decodeBytesOrNull<WearPlaybackState>(messageEvent.data)
                    ?: return
                _playbackState.value = state
                _connectionMode.value = WearConnectionMode.PHONE_CONNECTED
            }

            WearProtocolPaths.REPLY_PLAYLIST_PICKER -> {
                val snap = WearProtocolJson.decodeBytesOrNull<WearPlaylistPickerSnapshot>(messageEvent.data)
                    ?: return
                pendingPlaylistPickers.remove(snap.requestId)?.complete(snap)
            }

            WearProtocolPaths.REPLY_COLLECTION_TRACKS -> {
                val resp = WearProtocolJson.decodeBytesOrNull<WearCollectionTracksResponse>(messageEvent.data)
                    ?: return
                pendingCollectionTracks.remove(resp.requestId)?.complete(resp)
            }

            WearProtocolPaths.REPLY_FEEDBACK -> {
                val msg = WearProtocolJson.decodeBytesOrNull<WearFeedbackMessage>(messageEvent.data)
                    ?: return
                _feedbackMessages.tryEmit(msg)
            }
        }
    }

    private suspend fun loadInitialDataItems() {
        runCatching {
            val buffer = dataClient.dataItems.await()
            try {
                val frozen = buffer.map { it.freeze() }
                frozen.forEach { processDataItem(it) }
            } finally {
                buffer.release()
            }
        }.onFailure { err ->
            Log.d(TAG, "Initial Wear DataItems unavailable: ${err.message}")
        }
    }

    private suspend fun processDataItem(item: DataItem) {
        val path = item.uri.path ?: return
        val dataMap = DataMapItem.fromDataItem(item).dataMap
        when (path) {
            WearProtocolPaths.DATA_PLAYBACK_STATE -> {
                val raw = dataMap.getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                WearProtocolJson.decodeOrNull<WearPlaybackState>(raw)?.let { state ->
                    _playbackState.value = state
                    _connectionMode.value = WearConnectionMode.PHONE_CONNECTED
                }
            }

            WearProtocolPaths.DATA_PLAYBACK_ARTWORK -> {
                val key = dataMap.getString(WearProtocolPaths.KEY_ARTWORK_KEY)
                val asset = dataMap.getAsset(WearProtocolPaths.KEY_ARTWORK_ASSET)
                if (asset != null && key != lastArtworkKey) {
                    val bmp = loadBitmapFromAsset(asset)
                    if (bmp != null) {
                        lastArtworkKey = key
                        _artworkBitmap.value = bmp
                    }
                }
            }

            WearProtocolPaths.DATA_VOLUME_STATE -> {
                val raw = dataMap.getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                WearProtocolJson.decodeOrNull<WearVolumeState>(raw)?.let { _volumeState.value = it }
            }

            WearProtocolPaths.DATA_HOME_SNAPSHOT -> {
                val raw = dataMap.getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                WearProtocolJson.decodeOrNull<WearHomeSnapshot>(raw)?.let { _homeSnapshot.value = it }
            }

            WearProtocolPaths.DATA_LIBRARY_SNAPSHOT -> {
                val raw = dataMap.getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                WearProtocolJson.decodeOrNull<WearLibrarySnapshot>(raw)?.let { _librarySnapshot.value = it }
            }

            WearProtocolPaths.DATA_CATALOG_SNAPSHOT -> {
                val raw = dataMap.getString(WearProtocolPaths.KEY_PAYLOAD_JSON)
                WearProtocolJson.decodeOrNull<WearCatalogSnapshot>(raw)?.let { _catalogSnapshot.value = it }
            }
        }
    }

    private suspend fun loadBitmapFromAsset(asset: Asset): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            dataClient.getFdForAsset(asset).await().inputStream.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }

    private suspend fun sendPlaybackAction(action: WearPlaybackAction) {
        val nodeId = resolvePhoneNodeId() ?: return
        sendRawMessage(
            nodeId,
            WearProtocolPaths.CMD_PLAYBACK,
            WearProtocolJson.encodeToBytes(WearPlaybackCommand(action)),
        )
    }

    private suspend fun sendRawMessage(nodeId: String, path: String, payload: ByteArray) {
        runCatching {
            messageClient.sendMessage(nodeId, path, payload).await()
        }.onFailure { err ->
            Log.w(TAG, "Failed sending Wear message $path", err)
        }
    }

    private suspend fun resolvePhoneNodeId(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val capInfo = capabilityClient
                .getCapability(WearProtocolPaths.CAPABILITY_PHONE_APP, CapabilityClient.FILTER_REACHABLE)
                .await()
            val capable = capInfo.nodes.firstOrNull { it.isNearby } ?: capInfo.nodes.firstOrNull()
            if (capable != null) return@runCatching capable.id

            val nodes = nodeClient.connectedNodes.await()
            nodes.firstOrNull { it.isNearby }?.id ?: nodes.firstOrNull()?.id
        }.getOrNull()
    }

    companion object {
        private const val TAG = "DataLayerWearRepo"
        private const val RPC_TIMEOUT_MS = 4_500L
    }
}
