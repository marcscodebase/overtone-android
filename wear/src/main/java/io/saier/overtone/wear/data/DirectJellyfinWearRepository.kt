package io.saier.overtone.wear.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import io.saier.overtone.wear.protocol.WearBrowseItem
import io.saier.overtone.wear.protocol.WearBrowseKind
import io.saier.overtone.wear.protocol.WearCatalogSnapshot
import io.saier.overtone.wear.protocol.WearCollectionTracksResponse
import io.saier.overtone.wear.protocol.WearFeedbackMessage
import io.saier.overtone.wear.protocol.WearHomeSnapshot
import io.saier.overtone.wear.protocol.WearLibrarySnapshot
import io.saier.overtone.wear.protocol.WearPlaybackState
import io.saier.overtone.wear.protocol.WearPlaylistOption
import io.saier.overtone.wear.protocol.WearPlaylistPickerSnapshot
import io.saier.overtone.wear.protocol.WearRepeatMode
import io.saier.overtone.wear.protocol.WearStreamQuality
import io.saier.overtone.wear.protocol.WearTrackItem
import io.saier.overtone.wear.protocol.WearVolumeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Direct Jellyfin HTTP repository for Wear OS emulator testing & mocked Jellyfin server simulation.
 * Talks to real Jellyfin-compatible endpoints (`/System/Info/Public`, `/Users/{userId}/Items`,
 * `/Playlists/{id}/Items`, `/Users/{userId}/FavoriteItems/{id}`, `/Items/{id}/Images/Primary`)
 * and runs a smooth local playback state simulation so every Wear OS screen and gesture can be
 * exercised end-to-end against a mocked Jellyfin backend.
 */
class DirectJellyfinWearRepository(
    private val baseUrl: String,
    private val userId: String = "overtone-demo-user",
) : WearCompanionRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val normalizedBaseUrl = baseUrl.trimEnd('/')

    private val _connectionMode = MutableStateFlow(WearConnectionMode.MOCK_JELLYFIN)
    override val connectionMode: StateFlow<WearConnectionMode> = _connectionMode.asStateFlow()

    private val _playbackState = MutableStateFlow(WearPlaybackState())
    override val playbackState: StateFlow<WearPlaybackState> = _playbackState.asStateFlow()

    private val _artworkBitmap = MutableStateFlow<Bitmap?>(null)
    override val artworkBitmap: StateFlow<Bitmap?> = _artworkBitmap.asStateFlow()

    private val _volumeState = MutableStateFlow(WearVolumeState(current = 10, max = 15))
    override val volumeState: StateFlow<WearVolumeState> = _volumeState.asStateFlow()

    private val _homeSnapshot = MutableStateFlow(WearHomeSnapshot())
    override val homeSnapshot: StateFlow<WearHomeSnapshot> = _homeSnapshot.asStateFlow()

    private val _librarySnapshot = MutableStateFlow(WearLibrarySnapshot())
    override val librarySnapshot: StateFlow<WearLibrarySnapshot> = _librarySnapshot.asStateFlow()

    private val _catalogSnapshot = MutableStateFlow(WearCatalogSnapshot())
    override val catalogSnapshot: StateFlow<WearCatalogSnapshot> = _catalogSnapshot.asStateFlow()

    private val _feedbackMessages = MutableSharedFlow<WearFeedbackMessage>(extraBufferCapacity = 8)
    override val feedbackMessages: SharedFlow<WearFeedbackMessage> = _feedbackMessages.asSharedFlow()

    private var allTracks: List<JellyfinItemDto> = emptyList()
    private var allAlbums: List<JellyfinItemDto> = emptyList()
    private var allArtists: List<JellyfinItemDto> = emptyList()
    private var allPlaylists: List<JellyfinItemDto> = emptyList()
    private val playlistMembership = mutableMapOf<String, MutableList<String>>()
    private val recentPlaylistOrder = mutableListOf<String>()

    private var queue: List<JellyfinItemDto> = emptyList()
    private var queueIndex: Int = 0
    private var queueContextLabel: String? = null
    private var selectedQuality: WearStreamQuality = WearStreamQuality.AUTO
    private var tickerJob: Job? = null
    private var lastLoadedArtworkId: String? = null

    override fun start() {
        scope.launch {
            requestSync()
            startTicker()
        }
    }

    override fun stop() {
        tickerJob?.cancel()
        tickerJob = null
    }

    suspend fun pingServer(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$normalizedBaseUrl/System/Info/Public")
                .get()
                .build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    override suspend fun requestSync() {
        withContext(Dispatchers.IO) {
            runCatching {
                allAlbums = fetchItems("MusicAlbum")
                allArtists = fetchItems("MusicArtist")
                allPlaylists = fetchItems("Playlist")
                allTracks = fetchItems("Audio")

                playlistMembership.clear()
                for (playlist in allPlaylists) {
                    val items = fetchPlaylistItems(playlist.id)
                    playlistMembership[playlist.id] = items.map { it.id }.toMutableList()
                }
                if (recentPlaylistOrder.isEmpty()) {
                    recentPlaylistOrder.addAll(allPlaylists.map { it.id })
                }

                rebuildBrowseSnapshots()

                if (queue.isEmpty() && allTracks.isNotEmpty()) {
                    queue = allTracks
                    queueIndex = 0
                    queueContextLabel = allAlbums.firstOrNull()?.name ?: "Library"
                    publishCurrentTrack(isPlaying = true, positionMs = 28_000L)
                } else {
                    refreshActiveTrackMetadata()
                }
                _connectionMode.value = WearConnectionMode.MOCK_JELLYFIN
            }.onFailure { err ->
                Log.w(TAG, "Mock Jellyfin sync failed", err)
                _feedbackMessages.tryEmit(WearFeedbackMessage("Server nicht erreichbar", isError = true))
            }
        }
    }

    override suspend fun togglePlayPause() {
        val current = _playbackState.value
        if (!current.hasActiveTrack && allTracks.isNotEmpty()) {
            queue = allTracks
            queueIndex = 0
            publishCurrentTrack(isPlaying = true, positionMs = 0L)
            return
        }
        val now = System.currentTimeMillis()
        val pos = current.interpolatedPositionMs(now)
        _playbackState.value = current.copy(
            isPlaying = !current.isPlaying,
            positionMs = pos,
            positionUpdatedAtEpochMs = now,
        )
    }

    override suspend fun skipNext() {
        if (queue.isEmpty()) return
        queueIndex = (queueIndex + 1) % queue.size
        publishCurrentTrack(isPlaying = true, positionMs = 0L)
    }

    override suspend fun skipPrevious() {
        if (queue.isEmpty()) return
        val now = System.currentTimeMillis()
        if (_playbackState.value.interpolatedPositionMs(now) > 4_000L) {
            _playbackState.value = _playbackState.value.copy(
                positionMs = 0L,
                positionUpdatedAtEpochMs = now,
            )
            return
        }
        queueIndex = if (queueIndex > 0) queueIndex - 1 else queue.lastIndex
        publishCurrentTrack(isPlaying = true, positionMs = 0L)
    }

    override suspend fun seekTo(positionMs: Long) {
        val current = _playbackState.value
        if (!current.hasActiveTrack) return
        val clamped = if (current.durationMs > 0L) {
            positionMs.coerceIn(0L, current.durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        _playbackState.value = current.copy(
            positionMs = clamped,
            positionUpdatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    override suspend fun toggleShuffle() {
        val current = _playbackState.value
        val nextShuffle = !current.shuffleEnabled
        if (nextShuffle && queue.size > 1) {
            val active = queue.getOrNull(queueIndex)
            val rest = queue.filterIndexed { idx, _ -> idx != queueIndex }.shuffled()
            queue = listOfNotNull(active) + rest
            queueIndex = 0
        }
        _playbackState.value = current.copy(shuffleEnabled = nextShuffle)
    }

    override suspend fun cycleRepeat() {
        val current = _playbackState.value
        val next = when (current.repeatMode) {
            WearRepeatMode.OFF -> WearRepeatMode.ALL
            WearRepeatMode.ALL -> WearRepeatMode.ONE
            WearRepeatMode.ONE -> WearRepeatMode.OFF
        }
        _playbackState.value = current.copy(repeatMode = next)
    }

    override suspend fun adjustVolume(delta: Int) {
        val cur = _volumeState.value
        val next = (cur.current + delta).coerceIn(0, cur.max)
        _volumeState.value = cur.copy(current = next)
    }

    override suspend fun setStreamQuality(quality: WearStreamQuality) {
        selectedQuality = quality
        val currentTrack = queue.getOrNull(queueIndex)
        val newBadge = resolveQualityBadge(currentTrack, quality)
        _playbackState.value = _playbackState.value.copy(
            streamQuality = quality,
            audioQualityLabel = newBadge,
        )
        val toastLabel = when (quality) {
            WearStreamQuality.AUTO -> "Auto ($newBadge)"
            WearStreamQuality.HIGH -> "Original (Lossless)"
            WearStreamQuality.MP3_320 -> "MP3 · 320 kbps"
            WearStreamQuality.MP3_256 -> "MP3 · 256 kbps"
            WearStreamQuality.MP3_192 -> "MP3 · 192 kbps"
            WearStreamQuality.MP3_128 -> "MP3 · 128 kbps"
        }
        _feedbackMessages.tryEmit(WearFeedbackMessage("Qualität: $toastLabel"))
    }

    private fun resolveQualityBadge(
        track: JellyfinItemDto?,
        quality: WearStreamQuality,
    ): String {
        val losslessLabel = track?.audioQualityLabel ?: "FLAC · 24-bit/96 kHz"
        return when (quality) {
            WearStreamQuality.AUTO,
            WearStreamQuality.HIGH,
            -> losslessLabel
            WearStreamQuality.MP3_320 -> "MP3 · 320 kbps"
            WearStreamQuality.MP3_256 -> "MP3 · 256 kbps"
            WearStreamQuality.MP3_192 -> "MP3 · 192 kbps"
            WearStreamQuality.MP3_128 -> "MP3 · 128 kbps"
        }
    }

    override suspend fun quickAddToFavorites() = withContext(Dispatchers.IO) {
        val track = queue.getOrNull(queueIndex) ?: return@withContext
        setRemoteFavorite(track.id, true)
        updateLocalTrackFavorite(track.id, true)
        rebuildBrowseSnapshots()
        refreshActiveTrackMetadata()
        _feedbackMessages.tryEmit(WearFeedbackMessage("\"${track.name}\" zu Favoriten"))
    }

    override suspend fun loadPlaylistPicker(trackId: String): WearPlaylistPickerSnapshot? =
        withContext(Dispatchers.IO) {
            val track = allTracks.firstOrNull { it.id == trackId } ?: queue.getOrNull(queueIndex)
                ?: return@withContext null
            val selectedIds = playlistMembership.entries
                .filter { track.id in it.value }
                .map { it.key }
                .toSet()
            val sortedPlaylists = allPlaylists.sortedWith(
                compareByDescending<JellyfinItemDto> { it.id in selectedIds }
                    .thenBy { it.name.lowercase() },
            )
            WearPlaylistPickerSnapshot(
                requestId = "direct",
                trackId = track.id,
                trackTitle = track.name,
                artistName = track.resolvedArtistName(),
                isFavorite = track.userData?.isFavorite == true,
                playlists = sortedPlaylists.map { pl ->
                    WearPlaylistOption(
                        id = pl.id,
                        name = pl.name,
                        folderName = pl.folderName,
                        trackCount = playlistMembership[pl.id]?.size ?: pl.childCount,
                        isSelected = pl.id in selectedIds,
                    )
                },
            )
        }

    override suspend fun applySaveSelection(
        trackId: String,
        targetFavorite: Boolean,
        targetPlaylistIds: Set<String>,
    ) {
        withContext(Dispatchers.IO) {
            val currentTrack = allTracks.firstOrNull { it.id == trackId }
            val wasFavorite = currentTrack?.userData?.isFavorite == true
            if (wasFavorite != targetFavorite) {
                setRemoteFavorite(trackId, targetFavorite)
                updateLocalTrackFavorite(trackId, targetFavorite)
            }

            for (playlist in allPlaylists) {
                val members = playlistMembership.getOrPut(playlist.id) { mutableListOf() }
                val wasIn = trackId in members
                val shouldBeIn = playlist.id in targetPlaylistIds
                if (!wasIn && shouldBeIn) {
                    modifyRemotePlaylist(playlist.id, trackId, add = true)
                    members.add(trackId)
                } else if (wasIn && !shouldBeIn) {
                    modifyRemotePlaylist(playlist.id, trackId, add = false)
                    members.removeAll { it == trackId }
                }
            }
            rebuildBrowseSnapshots()
            refreshActiveTrackMetadata()
            _feedbackMessages.tryEmit(WearFeedbackMessage("Gespeichert"))
        }
    }

    override suspend fun loadCollectionTracks(
        kind: WearBrowseKind,
        itemId: String,
        title: String,
    ): WearCollectionTracksResponse = withContext(Dispatchers.IO) {
        val items = resolveTracksFor(kind, itemId)
        WearCollectionTracksResponse(
            requestId = "direct",
            kind = kind,
            itemId = itemId,
            title = title,
            subtitle = "${items.size} Titel",
            tracks = items.map { it.toWearTrackItem(normalizedBaseUrl) },
        )
    }

    override suspend fun playItem(
        kind: WearBrowseKind,
        itemId: String,
        startTrackId: String?,
        shuffle: Boolean,
    ) = withContext(Dispatchers.IO) {
        if (kind == WearBrowseKind.LIBRARY_SHUFFLE) {
            val playlistTrackIds = playlistMembership.values.flatten().toSet()
            val favAlbumIds = allAlbums.filter { it.userData?.isFavorite == true }.map { it.id }.toSet()
            val libraryTracks = allTracks.filter { track ->
                track.userData?.isFavorite == true ||
                    track.id in playlistTrackIds ||
                    track.albumId in favAlbumIds
            }.ifEmpty { allTracks }
            if (libraryTracks.isEmpty()) {
                _feedbackMessages.tryEmit(WearFeedbackMessage("Library ist leer", isError = true))
                return@withContext
            }
            queue = libraryTracks.shuffled()
            queueIndex = 0
            queueContextLabel = "Library Shuffle"
            publishCurrentTrack(isPlaying = true, positionMs = 0L)
            _playbackState.value = _playbackState.value.copy(shuffleEnabled = true)
            _feedbackMessages.tryEmit(WearFeedbackMessage("Library Shuffle"))
            return@withContext
        }
        if (kind == WearBrowseKind.CATALOG_SHUFFLE) {
            if (allTracks.isEmpty()) {
                _feedbackMessages.tryEmit(WearFeedbackMessage("Katalog ist leer", isError = true))
                return@withContext
            }
            queue = allTracks.shuffled()
            queueIndex = 0
            queueContextLabel = "Katalog Shuffle"
            publishCurrentTrack(isPlaying = true, positionMs = 0L)
            _playbackState.value = _playbackState.value.copy(shuffleEnabled = true)
            _feedbackMessages.tryEmit(WearFeedbackMessage("Katalog Shuffle"))
            return@withContext
        }
        if (kind == WearBrowseKind.PLAYLIST) {
            recentPlaylistOrder.remove(itemId)
            recentPlaylistOrder.add(0, itemId)
            rebuildBrowseSnapshots()
        }
        val resolved = if (kind == WearBrowseKind.TRACK) {
            allTracks
        } else {
            resolveTracksFor(kind, itemId)
        }
        if (resolved.isEmpty()) {
            _feedbackMessages.tryEmit(WearFeedbackMessage("Keine Titel gefunden", isError = true))
            return@withContext
        }

        val targetStartId = if (kind == WearBrowseKind.TRACK) itemId else startTrackId
        val startIdx = targetStartId?.let { id ->
            resolved.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        } ?: 0

        queue = if (shuffle) {
            val first = resolved[startIdx]
            listOf(first) + resolved.filterIndexed { idx, _ -> idx != startIdx }.shuffled()
        } else {
            resolved
        }
        queueIndex = if (shuffle) 0 else startIdx
        queueContextLabel = when (kind) {
            WearBrowseKind.PLAYLIST -> allPlaylists.firstOrNull { it.id == itemId }?.name
            WearBrowseKind.ALBUM -> allAlbums.firstOrNull { it.id == itemId }?.name
            WearBrowseKind.ARTIST -> allArtists.firstOrNull { it.id == itemId }?.name
            WearBrowseKind.FAVORITES -> "Favoriten"
            WearBrowseKind.DOWNLOADED -> "Downloads"
            WearBrowseKind.DAYLIST -> "Daylist"
            WearBrowseKind.SMART_MIX -> "On Repeat"
            else -> "Katalog"
        }
        publishCurrentTrack(isPlaying = true, positionMs = 0L)
        if (shuffle) {
            _playbackState.value = _playbackState.value.copy(shuffleEnabled = true)
        }
    }

    private fun resolveTracksFor(kind: WearBrowseKind, itemId: String): List<JellyfinItemDto> =
        when (kind) {
            WearBrowseKind.FAVORITES -> allTracks.filter { it.userData?.isFavorite == true }
            WearBrowseKind.DOWNLOADED -> allTracks.take(6)
            WearBrowseKind.PLAYLIST -> {
                val ids = playlistMembership[itemId].orEmpty()
                ids.mapNotNull { id -> allTracks.firstOrNull { it.id == id } }
            }
            WearBrowseKind.ALBUM -> allTracks.filter { it.albumId == itemId }
            WearBrowseKind.ARTIST -> allTracks.filter {
                it.artistItems.any { a -> a.id == itemId } || it.albumArtist == allArtists.firstOrNull { a -> a.id == itemId }?.name
            }
            WearBrowseKind.DAYLIST -> allTracks.take(8)
            WearBrowseKind.SMART_MIX -> allTracks.sortedByDescending { it.userData?.playCount ?: 0 }.take(8)
            WearBrowseKind.TRACK -> allTracks.filter { it.id == itemId }
            WearBrowseKind.PLAYLIST_FOLDER,
            WearBrowseKind.LIBRARY_SHUFFLE,
            WearBrowseKind.CATALOG_SHUFFLE,
            -> emptyList()
        }

    private fun rebuildBrowseSnapshots() {
        val now = System.currentTimeMillis()
        val recentPlaylists = recentPlaylistOrder
            .mapNotNull { id -> allPlaylists.firstOrNull { it.id == id } }
            .ifEmpty { allPlaylists }
            .map { pl ->
                val count = playlistMembership[pl.id]?.size ?: pl.childCount
                WearBrowseItem(
                    id = pl.id,
                    title = pl.name,
                    subtitle = "$count Titel",
                    kind = WearBrowseKind.PLAYLIST,
                    trackCount = count,
                    artworkUrl = imageUrl(pl.id),
                    folderName = pl.folderName,
                )
            }

        val favCount = allTracks.count { it.userData?.isFavorite == true }
        val builtIn = listOf(
            WearBrowseItem(
                id = "favorites",
                title = "Favoriten",
                subtitle = "$favCount Titel",
                kind = WearBrowseKind.FAVORITES,
                trackCount = favCount,
                isFavorite = true,
            ),
            WearBrowseItem(
                id = "downloaded",
                title = "Downloads",
                subtitle = "${allTracks.take(6).size} Titel",
                kind = WearBrowseKind.DOWNLOADED,
                trackCount = allTracks.take(6).size,
                hasDownloadedContent = true,
            ),
        )

        val albumItems = allAlbums.map { album ->
            WearBrowseItem(
                id = album.id,
                title = album.name,
                subtitle = album.resolvedArtistName(),
                kind = WearBrowseKind.ALBUM,
                trackCount = album.childCount,
                isFavorite = album.userData?.isFavorite == true,
                artworkUrl = imageUrl(album.id),
            )
        }

        val artistItems = allArtists.map { artist ->
            WearBrowseItem(
                id = artist.id,
                title = artist.name,
                subtitle = "${artist.albumCount.coerceAtLeast(1)} Alben",
                kind = WearBrowseKind.ARTIST,
                trackCount = artist.albumCount.coerceAtLeast(1),
                isFavorite = artist.userData?.isFavorite == true,
                artworkUrl = imageUrl(artist.id),
            )
        }

        val trackItems = allTracks.map { track ->
            WearBrowseItem(
                id = track.id,
                title = track.name,
                subtitle = track.resolvedArtistName(),
                kind = WearBrowseKind.TRACK,
                isFavorite = track.userData?.isFavorite == true,
                artworkUrl = imageUrl(track.albumId ?: track.id),
            )
        }

        // Startseite (Home) focuses purely on Discovery (Smart Mixes + Discover Albums),
        // keeping recently played items cleanly separated in the Library view.
        _homeSnapshot.value = WearHomeSnapshot(
            quickAccess = emptyList(),
            mixes = listOf(
                WearBrowseItem(
                    id = "daylist",
                    title = "Evening Daylist",
                    subtitle = "Ambient · Modern Classical",
                    kind = WearBrowseKind.DAYLIST,
                    trackCount = allTracks.take(8).size,
                    artworkUrl = allAlbums.firstOrNull()?.let { imageUrl(it.id) },
                ),
                WearBrowseItem(
                    id = "on_repeat",
                    title = "On Repeat",
                    subtitle = "Deine meistgehörten Songs",
                    kind = WearBrowseKind.SMART_MIX,
                    trackCount = allTracks.take(8).size,
                    artworkUrl = allAlbums.getOrNull(1)?.let { imageUrl(it.id) },
                ),
                WearBrowseItem(
                    id = "deep_cuts",
                    title = "Deep Cuts",
                    subtitle = "Selten gespielte Perlen",
                    kind = WearBrowseKind.SMART_MIX,
                    trackCount = allTracks.takeLast(6).size,
                    artworkUrl = allAlbums.getOrNull(2)?.let { imageUrl(it.id) },
                ),
                WearBrowseItem(
                    id = "time_capsule",
                    title = "Time Capsule",
                    subtitle = "Wiederentdeckte Favoriten",
                    kind = WearBrowseKind.SMART_MIX,
                    trackCount = allTracks.take(6).size,
                    artworkUrl = allAlbums.getOrNull(3)?.let { imageUrl(it.id) },
                ),
            ),
            recentlyAddedAlbums = albumItems.reversed(),
            updatedAtEpochMs = now,
        )

        _librarySnapshot.value = WearLibrarySnapshot(
            recentPlaylists = recentPlaylists,
            builtInCollections = builtIn,
            playlists = recentPlaylists.sortedBy { it.title.lowercase() },
            albums = albumItems.filter { it.isFavorite }.ifEmpty { albumItems.take(3) },
            artists = artistItems.take(4),
            updatedAtEpochMs = now,
        )

        _catalogSnapshot.value = WearCatalogSnapshot(
            albums = albumItems,
            artists = artistItems,
            playlists = recentPlaylists.sortedBy { it.title.lowercase() },
            tracks = trackItems,
            updatedAtEpochMs = now,
        )
    }

    private suspend fun publishCurrentTrack(isPlaying: Boolean, positionMs: Long) {
        val track = queue.getOrNull(queueIndex) ?: return
        val inAnyPlaylist = playlistMembership.values.any { track.id in it }
        val artId = track.albumId ?: track.id
        val artUrl = imageUrl(artId)
        val durationMs = (track.runTimeTicks / 10_000L).coerceAtLeast(60_000L)
        val now = System.currentTimeMillis()
        _playbackState.value = WearPlaybackState(
            trackId = track.id,
            title = track.name,
            artistName = track.resolvedArtistName(),
            albumName = track.album.orEmpty(),
            albumId = track.albumId,
            isPlaying = isPlaying,
            isBuffering = false,
            positionMs = positionMs,
            durationMs = durationMs,
            positionUpdatedAtEpochMs = now,
            isFavorite = track.userData?.isFavorite == true,
            inAnyPlaylist = inAnyPlaylist,
            shuffleEnabled = _playbackState.value.shuffleEnabled,
            repeatMode = _playbackState.value.repeatMode,
            artworkKey = artId,
            artworkUrl = artUrl,
            audioQualityLabel = resolveQualityBadge(track, selectedQuality),
            streamQuality = selectedQuality,
            queueContextLabel = queueContextLabel,
        )
        loadArtworkBitmap(artId, artUrl)
    }

    private fun refreshActiveTrackMetadata() {
        val current = _playbackState.value
        val trackId = current.trackId ?: return
        val track = allTracks.firstOrNull { it.id == trackId } ?: return
        val inAnyPlaylist = playlistMembership.values.any { trackId in it }
        _playbackState.value = current.copy(
            isFavorite = track.userData?.isFavorite == true,
            inAnyPlaylist = inAnyPlaylist,
        )
    }

    private suspend fun loadArtworkBitmap(artId: String, url: String) = withContext(Dispatchers.IO) {
        if (artId == lastLoadedArtworkId && _artworkBitmap.value != null) return@withContext
        runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val bytes = resp.body?.bytes() ?: return@use
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    lastLoadedArtworkId = artId
                    _artworkBitmap.value = bmp
                }
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val state = _playbackState.value
                if (state.isPlaying && state.hasActiveTrack && state.durationMs > 0L) {
                    val now = System.currentTimeMillis()
                    val pos = state.interpolatedPositionMs(now)
                    if (pos >= state.durationMs) {
                        when (state.repeatMode) {
                            WearRepeatMode.ONE -> publishCurrentTrack(isPlaying = true, positionMs = 0L)
                            WearRepeatMode.ALL,
                            WearRepeatMode.OFF,
                            -> skipNext()
                        }
                    }
                }
            }
        }
    }

    private fun updateLocalTrackFavorite(trackId: String, isFavorite: Boolean) {
        allTracks = allTracks.map { item ->
            if (item.id == trackId) {
                item.copy(userData = (item.userData ?: JellyfinUserDataDto()).copy(isFavorite = isFavorite))
            } else {
                item
            }
        }
        queue = queue.map { item ->
            if (item.id == trackId) {
                item.copy(userData = (item.userData ?: JellyfinUserDataDto()).copy(isFavorite = isFavorite))
            } else {
                item
            }
        }
    }

    private fun fetchItems(includeItemType: String): List<JellyfinItemDto> {
        val url = "$normalizedBaseUrl/Users/$userId/Items?IncludeItemTypes=$includeItemType&Recursive=true"
        val req = Request.Builder().url(url).get().build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            runCatching { json.decodeFromString<JellyfinItemsResponse>(body).items }
                .getOrDefault(emptyList())
        }
    }

    private fun fetchPlaylistItems(playlistId: String): List<JellyfinItemDto> {
        val url = "$normalizedBaseUrl/Playlists/$playlistId/Items?UserId=$userId"
        val req = Request.Builder().url(url).get().build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            runCatching { json.decodeFromString<JellyfinItemsResponse>(body).items }
                .getOrDefault(emptyList())
        }
    }

    private fun setRemoteFavorite(itemId: String, favorite: Boolean) {
        val url = "$normalizedBaseUrl/Users/$userId/FavoriteItems/$itemId"
        val req = Request.Builder()
            .url(url)
            .apply {
                if (favorite) post(ByteArray(0).toRequestBody(null)) else delete()
            }
            .build()
        runCatching { httpClient.newCall(req).execute().close() }
    }

    private fun modifyRemotePlaylist(playlistId: String, trackId: String, add: Boolean) {
        val url = if (add) {
            "$normalizedBaseUrl/Playlists/$playlistId/Items?Ids=$trackId&UserId=$userId"
        } else {
            "$normalizedBaseUrl/Playlists/$playlistId/Items?EntryIds=$trackId"
        }
        val req = Request.Builder()
            .url(url)
            .apply {
                if (add) post(ByteArray(0).toRequestBody(null)) else delete()
            }
            .build()
        runCatching { httpClient.newCall(req).execute().close() }
    }

    private fun imageUrl(itemId: String): String =
        "$normalizedBaseUrl/Items/$itemId/Images/Primary?maxWidth=420"

    @Serializable
    private data class JellyfinItemsResponse(
        @SerialName("Items") val items: List<JellyfinItemDto> = emptyList(),
    )

    @Serializable
    private data class JellyfinUserDataDto(
        @SerialName("IsFavorite") val isFavorite: Boolean = false,
        @SerialName("PlayCount") val playCount: Int = 0,
    )

    @Serializable
    private data class JellyfinArtistRefDto(
        @SerialName("Id") val id: String = "",
        @SerialName("Name") val name: String = "",
    )

    @Serializable
    private data class JellyfinItemDto(
        @SerialName("Id") val id: String,
        @SerialName("Name") val name: String,
        @SerialName("Album") val album: String? = null,
        @SerialName("AlbumId") val albumId: String? = null,
        @SerialName("AlbumArtist") val albumArtist: String? = null,
        @SerialName("Artists") val artists: List<String> = emptyList(),
        @SerialName("ArtistItems") val artistItems: List<JellyfinArtistRefDto> = emptyList(),
        @SerialName("RunTimeTicks") val runTimeTicks: Long = 180_000_000_0L,
        @SerialName("ChildCount") val childCount: Int = 0,
        @SerialName("AlbumCount") val albumCount: Int = 0,
        @SerialName("UserData") val userData: JellyfinUserDataDto? = null,
        @SerialName("FolderName") val folderName: String? = null,
        @SerialName("AudioQualityLabel") val audioQualityLabel: String? = null,
    ) {
        fun resolvedArtistName(): String =
            artists.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: albumArtist?.takeIf { it.isNotBlank() }
                ?: artistItems.firstOrNull()?.name.orEmpty()

        fun toWearTrackItem(baseUrl: String): WearTrackItem = WearTrackItem(
            id = id,
            title = name,
            artistName = resolvedArtistName(),
            albumName = album.orEmpty(),
            durationMs = (runTimeTicks / 10_000L).coerceAtLeast(0L),
            isFavorite = userData?.isFavorite == true,
            isDownloaded = false,
            artworkUrl = "$baseUrl/Items/${albumId ?: id}/Images/Primary?maxWidth=200",
        )
    }

    companion object {
        private const val TAG = "DirectJellyfinWearRepo"
        const val EMULATOR_DEFAULT_MOCK_URL = "http://10.0.2.2:8096"
    }
}
